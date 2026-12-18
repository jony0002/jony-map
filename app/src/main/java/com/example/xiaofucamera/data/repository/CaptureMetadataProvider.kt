package com.example.xiaofucamera.data.repository

import android.content.Context
import android.location.LocationManager
import android.view.WindowManager
import com.example.xiaofucamera.core.BarometerAltitude
import com.example.xiaofucamera.core.ExifLocationComment
import com.example.xiaofucamera.core.GnssAltitude
import com.example.xiaofucamera.core.LocationListenerCompat
import com.example.xiaofucamera.core.PermissionManager
import com.example.xiaofucamera.core.SeaLevelPressure
import com.example.xiaofucamera.core.DeviceOrientationSource
import com.example.xiaofucamera.domain.altitude.AltitudeResolver
import com.example.xiaofucamera.domain.location.FixSourcePolicy
import com.example.xiaofucamera.domain.model.AppSettings
import com.example.xiaofucamera.domain.model.DeviceOrientation
import com.example.xiaofucamera.domain.model.PhotoMetadata
import com.example.xiaofucamera.domain.repository.GeocodingRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * 拍照时采集真实元数据：GPS 经纬度/海拔、罗盘方位角、设备旋转角。
 *
 * 对应恢复审计 A1 缺口：反编译产物在拍照前通过传感器/定位服务填充 PhotoMetadata，
 * 早期重建版直接传了空 PhotoMetadata()，导致照片无坐标、水印无位置。
 *
 * 策略：
 * - 位置（0.8.7 / R44 G3 重定）：**只认 GPS/GNSS 新解**——requestSingleUpdate 只挂 GPS，
 *   3s 超时即拒（reason=timeout）；非 GPS 解拒（reason=network）；解龄 >30s 或未知拒
 *   （reason=stale）。⛔ 不再用 getLastKnownLocation 兜底写旧解。provider/age/reason
 *   与坐标同源写进 EXIF UserComment（[ExifLocationComment]）并落 FieldLog；
 *   与位置流共用 [FixSourcePolicy] 的 provider 策略与新鲜度判据，不另起一套；
 *   无定位权限时整段跳过（经纬度留缺省，水印不写坐标行）；
 * - 海拔：策略统一在 [AltitudeResolver]（与预览共用），本类只取拍摄瞬间读数；
 * - 姿态：从 [DeviceOrientationSource] 取拍摄瞬间最新一帧（500ms 超时）；remap 换算不在本类，
 *   避免与预览出现第二份。**姿态与定位权限无关**——见 [collect] 里的说明；
 * - 全程无权限/无传感器时安全降级为空元数据，不阻塞拍照。
 */
@Singleton
class CaptureMetadataProvider @Inject constructor(
    @ApplicationContext private val context: Context,
    private val permissionManager: PermissionManager,
    private val geocodingRepository: GeocodingRepository
) {

    /**
     * 采集拍照元数据。
     * @param settings 当前设置：用于判断是否需要解析地址，以及用哪个服务商/Key
     */
    suspend fun collect(settings: AppSettings = AppSettings()): PhotoMetadata =
        withContext(Dispatchers.Main) {
            // 拍摄时刻在采集开头记：快门按下→进入后处理的间隔远小于采集耗时
            // （定位 3s 超时 + 地址解析），这是拿得到的、最接近快门的时刻。
            // EXIF DateTimeOriginal / XMP CreateDate 全部同源于它——绝不能用
            // 「写入文件那一刻」凑合，外业连拍几张时两者的差距会被直接写进照片。
            val capturedAtMillis = System.currentTimeMillis()
            // 定位与姿态**解耦**，各取各的。
            //
            // 这里原先是「无定位权限 → 整个 collect 提前 return」，于是成片的
            // 方位角/俯仰角/横滚角全写 0，而同一时刻预览显示的是真实值 ——
            // 惯性传感器（ROTATION_VECTOR）根本不需要定位权限，角度被定位绑架是逻辑错误，
            // 也是外业最刺眼的一类 WYSIWYG 破洞（拍出来和看到的不一样）。
            val attempt = if (hasLocationPermission()) {
                readFreshLocation()
            } else {
                LocationAttempt()
            }
            val location = attempt.location
            // 0.8.7（R44 G3）：拍照定位尝试同源落 FieldLog（provider/age/acc/接收或拒绝原因）
            if (hasLocationPermission()) {
                val text = String.format(
                    java.util.Locale.ROOT,
                    "拍照定位：provider=%s ageMs=%d acc=%s degraded=false %s",
                    attempt.provider ?: "none",
                    attempt.ageMs,
                    if (location != null && location.hasAccuracy()) {
                        String.format(java.util.Locale.ROOT, "%.1fm", location.accuracy)
                    } else {
                        "none"
                    },
                    if (location != null) "accept" else "reject:${attempt.rejectReason ?: "unknown"}"
                )
                android.util.Log.i("XC_Photo", text)
                com.example.xiaofucamera.core.log.FieldLog.write("XC_Photo", text)
            }
            // 拍到坐标就喂一次 QNH 数据源（内部 6h 节流；预览页没活着时这里是唯一喂点）
            location?.let { SeaLevelPressure.refreshAsync(it.latitude, it.longitude) }
            // 姿态：与定位无关，任何情况下都要取拍摄瞬间的最新一帧。
            // 订阅是引用计数式的（相机页预览活着时监听在跑，直接读最新帧），
            // 未订阅时 awaitSample 会临时订阅等一帧新的；remap 换算只有 DeviceOrientationSource 那一份。
            // 500ms 内拿不到（无传感器/被禁用）→ 空姿态，水印那几个角度行会写 0。
            val attitude = DeviceOrientationSource.awaitSample(500L) ?: DeviceOrientation()
            // 海拔：优先级 / 兜底 / 校准判据统一在 AltitudeResolver（与取景预览共用同一份）。
            // 这里只负责「取拍摄瞬间的读数」——预览取的是实时值，两者是时刻差异，不是策略差异。
            // 注意不要在这里再判 0.5 米门槛，那会把判据又散成两份。
            // 海拔只信 GPS provider（见 core/GnssAltitude）：本类 requestSingleUpdate 同时挂了
            // GPS 与 NETWORK，NETWORK（基站定位）几秒就回、GPS 要等卫星——不加这一道的话
            // 拍照几乎总拿到 NETWORK fix，其海拔在 0 附近抖动（基站定位没有海拔观测量），
            // 成片 EXIF 就写出「0.8 / -1.2 米」这种伪高程。没有 GPS 海拔时 Resolver 自然退回
            // 气压计估算，与预览在同样条件下的取值路径完全一致。
            val altitudeReading = AltitudeResolver.resolve(
                gnssAltitudeMeters = location?.let {
                    GnssAltitude.extract(it.provider, it.hasAltitude(), it.altitude)
                },
                barometricMeters = BarometerAltitude.estimateMeters()
            )
            altitudeReading.calibrateBarometerWith?.let(BarometerAltitude::calibrate)
            // 地址：只有开着「地址信息」水印时才请求，避免无谓的接口调用
            val address = if (settings.watermarkSettings.showAddress && location != null) {
                geocodingRepository.reverseGeocode(location.latitude, location.longitude, settings)
            } else {
                null
            }
            PhotoMetadata(
                latitude = location?.latitude ?: 0.0,
                longitude = location?.longitude ?: 0.0,
                altitude = altitudeReading.meters ?: 0.0,
                hasLocation = location != null,
                // 与预览同一判据（都由 Resolver 给出）：没有可用海拔时标记为「无海拔」，
                // 而不是写一个 0 让水印说出「海拔 0.0 米」
                hasAltitude = altitudeReading.meters != null,
                altitudeEstimated = altitudeReading.estimated,
                orientation = attitude.azimuth,
                pitch = attitude.pitchFromVertical,
                roll = attitude.roll,
                deviceRotation = readDeviceRotation(),
                address = address,
                capturedAtMillis = capturedAtMillis,
                locationProvider = attempt.provider,
                locationAgeMs = attempt.ageMs,
                locationRejectReason = attempt.rejectReason
            )
        }

    /**
     * 定位是否可用。判据（FINE **或** COARSE 任一）收敛在 PermissionManager，
     * 本类不再手写一遍 —— 合并前这里与地图页各写一份，靠「改一处记得改另一处」维持一致。
     */
    private fun hasLocationPermission(): Boolean = permissionManager.isLocationAvailable()

    private fun locationManager(): LocationManager? =
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    /**
     * 一次拍照定位尝试的结果（0.8.7 / R44 G3）。
     * `location == null` 时 [rejectReason] 非空（stale/network/timeout），用于 UserComment。
     */
    private data class LocationAttempt(
        val location: android.location.Location? = null,
        val provider: String? = null,
        val ageMs: Long = FixSourcePolicy.AGE_UNKNOWN,
        val rejectReason: String? = null
    )

    /**
     * 只向 GPS 请求一次最新定位（3s 超时），并按 [FixSourcePolicy] 判定：
     * - 非 GPS/GNSS provider → 拒（reason=network）；
     * - 解龄未知或 > [FixSourcePolicy.MAX_FIX_AGE_MILLIS] → 拒（reason=stale）；
     * - 超时/无 GPS provider → 拒（reason=timeout）。
     *
     * ⛔ 不再回退 lastKnown：旧解就是 G3 静默写偏 10~26m 的源头。
     */
    private suspend fun readFreshLocation(): LocationAttempt {
        val lm = locationManager()
            ?: return LocationAttempt(rejectReason = ExifLocationComment.REASON_TIMEOUT)
        val gpsEnabled = runCatching {
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
        }.getOrDefault(false)
        if (!gpsEnabled) {
            return LocationAttempt(rejectReason = ExifLocationComment.REASON_TIMEOUT)
        }
        val result = withTimeoutOrNull(3000L) {
            suspendCancellableCoroutine<LocationAttempt> { cont ->
                // 0.8.9（R45）：同 LocationRepositoryImpl，走 compat 基类兜住 Android 10
                // 的三个抽象回调（拍照 3s 窗口内用户关定位也不能崩）。
                val listener = object : LocationListenerCompat() {
                    override fun onLocationChanged(location: android.location.Location) {
                        runCatching { lm.removeUpdates(this) }
                        if (!cont.isActive) return
                        val provider = location.provider
                        val ageMs = FixSourcePolicy.ageMillis(
                            location.time,
                            System.currentTimeMillis()
                        )
                        val attempt = when {
                            !FixSourcePolicy.isPrimaryProvider(provider) -> LocationAttempt(
                                location = null,
                                provider = provider,
                                ageMs = ageMs,
                                rejectReason = ExifLocationComment.REASON_NETWORK
                            )
                            !FixSourcePolicy.isFreshForCoordinate(ageMs) -> LocationAttempt(
                                location = null,
                                provider = provider,
                                ageMs = ageMs,
                                rejectReason = ExifLocationComment.REASON_STALE
                            )
                            else -> LocationAttempt(
                                location = location,
                                provider = provider,
                                ageMs = ageMs,
                                rejectReason = null
                            )
                        }
                        cont.resume(attempt)
                    }
                }
                runCatching {
                    lm.requestSingleUpdate(
                        LocationManager.GPS_PROVIDER,
                        listener,
                        context.mainLooper
                    )
                }.onFailure {
                    if (cont.isActive) {
                        cont.resume(
                            LocationAttempt(rejectReason = ExifLocationComment.REASON_TIMEOUT)
                        )
                    }
                }
                cont.invokeOnCancellation {
                    runCatching { lm.removeUpdates(listener) }
                }
            }
        }
        return result ?: LocationAttempt(rejectReason = ExifLocationComment.REASON_TIMEOUT)
    }

    /** 设备旋转角（0/90/180/270），供水印方向等使用。 */
    private fun readDeviceRotation(): Float {
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return 0f
        @Suppress("DEPRECATION")
        val rotation = wm.defaultDisplay?.rotation ?: 0
        return (rotation * 90).toFloat()
    }
}
