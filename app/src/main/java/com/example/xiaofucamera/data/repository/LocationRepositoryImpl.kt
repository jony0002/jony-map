package com.example.xiaofucamera.data.repository

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.xiaofucamera.core.GnssAltitude
import com.example.xiaofucamera.core.LocationListenerCompat
import com.example.xiaofucamera.core.SeaLevelPressure
import com.example.xiaofucamera.core.geomag.MagneticDeclination
import com.example.xiaofucamera.core.log.FieldLog
import com.example.xiaofucamera.domain.location.FixSourcePolicy
import com.example.xiaofucamera.domain.model.GeoFix
import com.example.xiaofucamera.domain.repository.LocationRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * [LocationRepository] 的 `LocationManager` 实现。
 *
 * 合并自相机页与地图页两份逐字相同的实现（注册 GPS+NETWORK、2 秒/0.5 米、
 * 最后已知位置回填），现在只有这一处。
 *
 * **为什么每次都 `runCatching`**：平台在无定位权限时不是静默失败，而是抛
 * `SecurityException`（2026-10-24 用 app_process 探针在 API 36 模拟器上实测）。
 * 因此逐个 provider 单独包住——一个 provider 被拒不该连带丢掉另一个。
 *
 * ## 0.8.7 数据卫生 G2（R44）
 *
 * GPS 与 NETWORK 仍注册在同一个 listener，但**每一帧先过 [FixSourcePolicy.admit]**：
 * - 默认只接收 GPS/GNSS 主解；
 * - NETWORK 只有在距上次主解超过 [FixSourcePolicy.MAX_FIX_AGE_MILLIS]（30s）或
 *   会话内从未收到主解时，才作为**降级候选**接收，标记 `degraded=true`；
 *   主解一到立即恢复，网络帧重新丢弃（不再 0.5~1s 交替拉偏 15m）；
 * - PASSIVE 不进流；不再用 lastKnown 兜底点亮界面（陈旧坐标宁缺毋滥）。
 *
 * 降级帧只进 `_location` 供屏显/日志（`degraded`/`provider` 同源落盘），
 * 绝不参与 AR 估计器、NewFixGate、OriginRecordWindow、OriginSampler 与原点合格判定
 * ——这些入口统一判 [FixSourcePolicy.qualifiesForGate]。
 *
 * ## 0.8.10 G1 缓解（R46，用户条件同意）
 *
 * 站定 0.5m 最小位移会让 GPS 芯片停回调；主解超 30s 后收到 NETWORK 帧，0.8.8/0.8.9
 * 会直接降级 → AR 冻结、原点被拒。现在改为：**先强制一次 GPS 单次刷新**（独立
 * listener，3s 上限，10s 冷却），刷新结果必须过 [FixSourcePolicy.isFreshPrimaryRefresh]
 * 判 GPS / 新鲜 / 非缓存；成功走正常主解路径（下游 NewFixGate/cachedSkip 原样生效），
 * 失败（超时/缓存/非 GPS/旧解）才降级发布挂起的 NETWORK 帧。
 *
 * ⛔ 未改：UPDATE_MIN_DISTANCE_M、MAX_FIX_AGE_MILLIS、acc≤5m、离散/速度门与任何位置语义。
 */
@Singleton
class LocationRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : LocationRepository {

    private val _location = MutableStateFlow<GeoFix?>(null)
    override val location: StateFlow<GeoFix?> = _location.asStateFlow()

    private val lock = Any()
    private var subscribers = 0
    private var listener: LocationListener? = null

    /** 上次接收主解的单调时钟（毫秒）；`-1` = 本次会话尚未收到主解。 */
    private var lastPrimaryElapsedMillis: Long = -1L

    /** 上次落日志的源形态（"gps"/"network"）；只在变化时写，避免刷屏。 */
    private var lastLoggedSource: String? = null

    /** 上次接收主解的定位时间戳（`Location.time`，毫秒）；用于强制刷新判"非缓存"。 */
    private var lastPrimaryFixTimeMillis: Long = -1L

    /** 上次发起强制 GPS 刷新的单调时钟；`-1` = 未发起过（参与冷却）。 */
    private var lastForceRefreshElapsedMillis: Long = -1L

    /** 强制刷新进行中（等待 GPS 新解，期间到来的 NETWORK 帧挂起/忽略）。 */
    private var forceRefreshInFlight: Boolean = false

    /** 触发强制刷新、等待失败后要降级发布的 NETWORK 帧。 */
    private var pendingDegradedLocation: Location? = null

    /** 强制刷新监听（独立对象，removeUpdates 只摘它，不碰主监听）。 */
    private var refreshListener: LocationListener? = null

    /** 强制刷新超时任务。 */
    private var refreshTimeout: Runnable? = null

    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }

    override fun isPermitted(): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) == PackageManager.PERMISSION_GRANTED

    override fun acquire() {
        synchronized(lock) {
            subscribers++
            if (subscribers == 1) startListening()
        }
    }

    override fun release() {
        synchronized(lock) {
            if (subscribers == 0) return
            subscribers--
            if (subscribers == 0) stopListening()
        }
    }

    /**
     * 0.8.11（R47）：系统定位总开关状态（点击设原点时用来拒"定位已关闭"的陈旧解）。
     *
     * API 28+ 直接读 [LocationManager.isLocationEnabled]；旧版读 `LOCATION_MODE`。
     * 查不到时返回 false（失败方向 = 拒写，不拿旧解当有效基准）。
     */
    override fun isLocationSourceEnabled(): Boolean {
        val lm = locationManager() ?: return false
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                lm.isLocationEnabled
            } else {
                @Suppress("DEPRECATION")
                val mode = Settings.Secure.getInt(
                    context.contentResolver,
                    Settings.Secure.LOCATION_MODE,
                    Settings.Secure.LOCATION_MODE_OFF
                )
                mode != Settings.Secure.LOCATION_MODE_OFF
            }
        }.getOrDefault(false)
    }

    /**
     * 开始监听。
     *
     * 无权限时直接不注册：虽然 [runCatching] 能兜住 SecurityException，
     * 但每次进页面都抛一次没有意义，且日志会被刷满。等用户授予后由调用方
     * 重新 [acquire]（Compose 侧以「定位权限」为 DisposableEffect 的 key）。
     */
    private fun startListening() {
        if (!isPermitted()) return
        val lm = locationManager() ?: return
        val l = object : LocationListenerCompat() {
            override fun onLocationChanged(location: Location) {
                val nowElapsed = SystemClock.elapsedRealtime()
                val admission = FixSourcePolicy.admit(
                    provider = location.provider,
                    hasFreshPrimary = FixSourcePolicy.hasFreshPrimary(
                        lastPrimaryElapsedMillis,
                        nowElapsed
                    )
                )
                when (admission) {
                    FixSourcePolicy.Admission.DROP -> return
                    FixSourcePolicy.Admission.ACCEPT_PRIMARY -> {
                        // 主解到达：若正等强制刷新，直接取消挂起（主解优先）。
                        cancelForceRefresh(clearPending = true)
                        lastPrimaryElapsedMillis = nowElapsed
                        if (location.time > lastPrimaryFixTimeMillis) {
                            lastPrimaryFixTimeMillis = location.time
                        }
                        publish(location, degraded = false)
                    }
                    FixSourcePolicy.Admission.ACCEPT_DEGRADED -> {
                        // 0.8.10（R46 / G1）：主解超时 + 收到 NETWORK → 先强制一次 GPS
                        // 单次刷新（限频冷却），成功即按主解处理，失败才降级。
                        if (forceRefreshInFlight) return
                        if (FixSourcePolicy.canForcePrimaryRefresh(
                                lastForceRefreshElapsedMillis,
                                nowElapsed
                            )
                        ) {
                            startForceRefresh(location, nowElapsed)
                        } else {
                            publish(location, degraded = true)
                        }
                    }
                }
            }

            // 0.8.9（R45）：Android 10 的 onProviderDisabled/onProviderEnabled 是抽象方法，
            // 必须由 LocationListenerCompat 兜住（0.8.8 首趟关定位即 AbstractMethodError 崩溃）。
            override fun onProviderDisabled(provider: String) {
                val text = "定位源关闭：provider=$provider（监听仍在册，重新打开后新解自动恢复；" +
                    "期间 GPS 无新解超过 30s 会按降级规则接收 NETWORK）"
                Log.i("XC_Location", text)
                FieldLog.write("XC_Location", text)
            }

            override fun onProviderEnabled(provider: String) {
                val text = "定位源打开：provider=$provider（监听始终在册，新解到达即按主解处理）"
                Log.i("XC_Location", text)
                FieldLog.write("XC_Location", text)
            }
        }
        listener = l
        // 0.8.9（R45）：**无条件注册**，不再看 isProviderEnabled——0.8.8 首趟：进页时定位
        // 关着 → 该 provider 未注册 → 之后打开开关也永远收不到回调，只能重启软件。
        // 平台允许对已禁用 provider 注册（不抛错），启用后回调自动恢复。
        PROVIDERS.forEach { provider ->
            runCatching {
                lm.requestLocationUpdates(provider, UPDATE_INTERVAL_MS, UPDATE_MIN_DISTANCE_M, l)
            }
        }
        // 0.8.7（R44 / 用户确认 5）：不再用 lastKnown 兜底点亮界面——
        // 陈旧坐标（且可能来自网络）静默上屏就是 G3 同类误差；等真实回调。
        lastPrimaryElapsedMillis = -1L
        lastPrimaryFixTimeMillis = -1L
        lastForceRefreshElapsedMillis = -1L
        forceRefreshInFlight = false
        pendingDegradedLocation = null
        lastLoggedSource = null
    }

    /**
     * 唯一写入口：已被 [FixSourcePolicy] 准入的一帧。
     *
     * 磁偏角/QNH 只喂**主解**（降级网络解不拿来改参考基准）；
     * 降级/恢复各写一行 FieldLog（状态变化才写），provider/acc/degraded 一并落盘。
     */
    private fun publish(location: Location, degraded: Boolean) {
        val fix = location.toGeoFix(degraded)
        _location.value = fix
        val source = if (degraded) "network-degraded" else (location.provider ?: "unknown")
        if (source != lastLoggedSource) {
            lastLoggedSource = source
            val text = String.format(
                java.util.Locale.ROOT,
                "定位源切换：provider=%s degraded=%s acc=%.1fm（%s）",
                location.provider ?: "unknown",
                degraded,
                if (location.hasAccuracy()) location.accuracy.toDouble() else Double.NaN,
                if (degraded) "NETWORK 降级只供显示，不参与 AR 位姿/原点/采样" else "GPS/GNSS 主解"
            )
            Log.i("XC_Location", text)
            FieldLog.write("XC_Location", text)
        }
        if (!degraded) {
            // 磁偏角基准跟随主解更新（内部 0.01° 网格缓存，高频回调无代价）：
            // 姿态源据此把「磁北方位角」换算成「真北方位角」给显示层用。
            MagneticDeclination.updateReference(
                location.latitude,
                location.longitude,
                if (location.hasAltitude()) location.altitude else 0.0
            )
            // 顺手喂给 QNH 数据源（内部有 6h 节流，高频回调无代价）：
            // 未校准的气压海拔靠它做海平面基准修正，见 core/SeaLevelPressure
            SeaLevelPressure.refreshAsync(location.latitude, location.longitude)
        }
    }

    /**
     * 0.8.10（R46 / G1）：强制一次 GPS 单次刷新。
     *
     * 用**独立 listener**（避免 removeUpdates 误摘主监听）；3s 超时；
     * 回包必须过 [FixSourcePolicy.isFreshPrimaryRefresh]（GPS/新鲜/非缓存）。
     * 成功 → 更新主解状态并 publish(false)，下游 NewFixGate/cachedSkip 照常生效；
     * 失败/超时/缓存/非 GPS → publish 挂起的 NETWORK 帧（degraded=true）。
     *
     * 0.8.12：G1 触发/成功/失败/降级各事件统一走 [logForceRefresh]（logcat + FieldLog 同落），
     * ⛔ 不再只写 logcat（12-18 首趟触发只能由失败行反推）。
     */
    private fun startForceRefresh(networkLocation: Location, nowElapsed: Long) {
        val lm = locationManager() ?: run {
            logForceRefresh("强制刷新无法发起：LocationManager 不可用 → 按降级发布 NETWORK")
            publish(networkLocation, degraded = true)
            return
        }
        forceRefreshInFlight = true
        pendingDegradedLocation = networkLocation
        lastForceRefreshElapsedMillis = nowElapsed
        logForceRefresh(
            "主解超时收到 NETWORK：先强制一次 GPS 单次刷新（上限 ${FixSourcePolicy.FORCE_REFRESH_TIMEOUT_MILLIS}ms，冷却 ${FixSourcePolicy.FORCE_REFRESH_COOLDOWN_MILLIS}ms）"
        )
        val refresh = object : LocationListenerCompat() {
            override fun onLocationChanged(location: Location) {
                if (!forceRefreshInFlight) return
                val pending = pendingDegradedLocation
                val now = SystemClock.elapsedRealtime()
                val usable = FixSourcePolicy.isFreshPrimaryRefresh(
                    provider = location.provider,
                    timeMillis = location.time,
                    lastPrimaryTimeMillis = lastPrimaryFixTimeMillis,
                    nowMillis = System.currentTimeMillis()
                )
                cancelForceRefresh(clearPending = true)
                if (usable) {
                    lastPrimaryElapsedMillis = now
                    if (location.time > lastPrimaryFixTimeMillis) {
                        lastPrimaryFixTimeMillis = location.time
                    }
                    val ageMs = FixSourcePolicy.ageMillis(location.time, System.currentTimeMillis())
                    val text = String.format(
                        java.util.Locale.ROOT,
                        "强制刷新成功：接受 GPS 新解 provider=%s ageMs=%d acc=%s（未降级）",
                        location.provider ?: "unknown",
                        ageMs,
                        if (location.hasAccuracy()) String.format(java.util.Locale.ROOT, "%.1fm", location.accuracy) else "none"
                    )
                    logForceRefresh(text)
                    publish(location, degraded = false)
                } else {
                    logForceRefresh(
                        "强制刷新失败：回包非 GPS/缓存/旧解（provider=${location.provider ?: "unknown"} time=${location.time} lastPrimaryTime=$lastPrimaryFixTimeMillis）→ 按降级发布 NETWORK"
                    )
                    if (pending != null) publish(pending, degraded = true)
                }
            }
        }
        refreshListener = refresh
        refreshTimeout = Runnable {
            if (!forceRefreshInFlight) return@Runnable
            val pending = pendingDegradedLocation
            logForceRefresh(
                "强制刷新超时（${FixSourcePolicy.FORCE_REFRESH_TIMEOUT_MILLIS}ms 无 GPS 新解）→ 按降级发布 NETWORK"
            )
            cancelForceRefresh(clearPending = true)
            if (pending != null) publish(pending, degraded = true)
        }.also { mainHandler.postDelayed(it, FixSourcePolicy.FORCE_REFRESH_TIMEOUT_MILLIS) }
        runCatching {
            // 独立 listener + 0/0 请求：只强制一次 GPS 采样；成功后立刻摘掉该 listener。
            lm.requestLocationUpdates(
                LocationManager.GPS_PROVIDER,
                0L,
                0f,
                refresh,
                Looper.getMainLooper()
            )
        }.onFailure {
            logForceRefresh(
                "强制刷新请求失败：${it.javaClass.simpleName} → 按降级发布 NETWORK"
            )
            val pending = pendingDegradedLocation
            cancelForceRefresh(clearPending = true)
            if (pending != null) publish(pending, degraded = true)
        }
    }

    /** 0.8.12：G1 强制刷新全事件（触发/成功/失败/降级）一行同时落 logcat 与 FieldLog。 */
    private fun logForceRefresh(text: String) {
        Log.i("XC_Location", text)
        FieldLog.write("XC_Location", text)
    }

    /** 取消/结束强制刷新：清超时、摘独立 listener、复位标志。主监听不动。 */
    private fun cancelForceRefresh(clearPending: Boolean) {
        forceRefreshInFlight = false
        refreshTimeout?.let { mainHandler.removeCallbacks(it) }
        refreshTimeout = null
        refreshListener?.let { rl ->
            runCatching { locationManager()?.removeUpdates(rl) }
        }
        refreshListener = null
        if (clearPending) pendingDegradedLocation = null
    }

    private fun stopListening() {
        cancelForceRefresh(clearPending = true)
        val l = listener ?: return
        listener = null
        runCatching { locationManager()?.removeUpdates(l) }
    }

    private fun locationManager(): LocationManager? =
        context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    private fun Location.toGeoFix(degraded: Boolean): GeoFix = GeoFix(
        latitude = latitude,
        longitude = longitude,
        // 海拔只信 GPS provider：NETWORK（基站/Wi-Fi）fix 也会 hasAltitude()=true，
        // 但值在 0 附近抖动（基站定位没有海拔观测量），放行会写出「海拔 0.8 米」这种伪值。
        // 判据只有一份，见 core/GnssAltitude（与 CaptureMetadataProvider 共用）。
        // hasAltitude() 为 false 时 altitude 字段本身也是无意义的 0，同样转成 null。
        altitudeMeters = GnssAltitude.extract(provider, hasAltitude(), altitude),
        accuracyMeters = if (hasAccuracy()) accuracy else 0f,
        // 地面速度只信平台：没有 hasSpeed() 时给 null 而不是 0——
        // 0 会被行走校准判成"静止"，把"不知道"伪装成一个确定的结论（D2）。
        speedMps = if (hasSpeed()) speed.toDouble() else null,
        // 行进方向：`hasBearing()` 为 false 时 bearing 字段是 0（会被误读成"朝正北"），
        // 所以缺失给 null 而不是 0——与 speed 同一条纪律（v0.2.6 / P0-3 CSV 用）。
        bearingDegrees = if (hasBearing()) bearing.toDouble() else null,
        timeMillis = time,
        provider = provider,
        degraded = degraded
    )

    private companion object {
        /**
         * 定位请求间隔（丁，12-14 / R12 · §7-7 A/B）。
         *
         * 2000ms → 1000ms。依据：两趟逐帧重放实测解间隔 **p50 = 2.03s / 2.04s**，
         * 与 2000ms 的请求逐项吻合 ⇒ 请求本身在限速，1Hz 有理论空间。
         *
         * ⚠️ **能不能真出 1s 解取决于设备/环境上限，这正是 §7-7 要验的**：
         * B 组 p50 ≤1.5s 且解龄拦截率降一半才算有效；若 p50 仍 ≈2s（= 设备上限），
         * ⛔ 本行回滚，不留"反正免费"的说法。耗电前后各记一次 `batterystats`。
         *
         * ⛔ 只改间隔，**不动 [UPDATE_MIN_DISTANCE_M]**：调大最小位移会让静止时干脆不上报，
         * 与"要新解"的目标正好相反。
         */
        const val UPDATE_INTERVAL_MS = 1000L

        /** 最小位移（米）。⛔ 丁不改这一项——见 [UPDATE_INTERVAL_MS] 的说明。 */
        const val UPDATE_MIN_DISTANCE_M = 0.5f

        /**
         * 注册监听的 provider：GPS + NETWORK（NETWORK 只作为无新鲜主解时的降级候选，
         * 是否接收由 [FixSourcePolicy.admit] 唯一裁定）。PASSIVE 不进流（R44）。
         */
        val PROVIDERS = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
    }
}
