package com.example.xiaofucamera.core

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.example.xiaofucamera.domain.altitude.AltitudeResolver

/**
 * 气压计海拔（GNSS 无海拔时的兜底）。
 *
 * 背景：`Location.getAltitude()` 只有真正拿到卫星定位（GPS/北斗）时才有值。室内、林下、
 * 峡谷等弱信号场景只有基站/Wi-Fi 定位，华为等机型会给出 `hasAltitude()=true` 但值 0.0
 * （已在 GnssAltitude 处拦截，不会进来）——但手机自带指南针却能显示海拔，因为它读的是
 * **气压计**（本机 Mate 9 上是 `airpress-lps22bh`，LPS22BH）。
 *
 * ## 估算的两条路
 *
 * - **已校准**（拿到过有效卫星海拔）：用「校准时刻的气压 + 卫星海拔」做基准，
 *   之后按气压的**相对变化**推算（[AltitudeResolver.relativeMeters]）。
 *   相对公式对基准气压不敏感，比旧版「offset = GNSS − 绝对高度」更物理正确——
 *   offset 法里 QNH/天气一变，absolute 跟着变，offset 语义就漂移。
 * - **未校准**：按当地海平面气压（QNH，[SeaLevelPressure] 联网取）换算绝对高度；
 *   QNH 不可用时退回国际标准大气 1013.25 hPa（天气高压时会系统性偏低几十米，
 *   2026-10-26 通山 QNH 1023.4 → 偏 85 米，真机「海拔约 -20 米」的元凶）。
 *
 * ## 校准持久化
 *
 * 校准基准（气压 + 卫星海拔 + 时刻）写进 SharedPreferences：外业一天可能多次重启
 * App（省电/切后台被杀），不持久化的话每次重启都要重新等一次 GPS。
 * TTL 仍为 [CALIBRATION_TTL_MS]（3 小时）——天气变化会让气压整体漂移，被误当高度变化，
 * 太久的基准不可信。
 *
 * 只用气压计时上层会把水印写成「海拔约 xx 米」，避免把估算值当精确值使用。
 */
object BarometerAltitude {

    /** 校准有效期：3 小时。 */
    private const val CALIBRATION_TTL_MS = 3 * 60 * 60 * 1000L

    private const val PREFS = "barometer_altitude"

    @Volatile
    private var pressureHpa: Double? = null

    // 校准三元组：气压 + 卫星海拔 + 校准时刻（持久化）
    @Volatile
    private var refPressureHpa: Double = Double.NaN

    @Volatile
    private var refGnssAltitudeMeters: Double = Double.NaN

    @Volatile
    private var refAtMs: Long = 0L

    @Volatile
    private var prefs: android.content.SharedPreferences? = null

    private var registered = false

    /** 应用启动时调用一次即可；重复调用安全。同时初始化 QNH 数据源。 */
    fun start(context: Context) {
        if (prefs == null) {
            prefs = context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            restoreCalibration()
        }
        SeaLevelPressure.start(context)
        if (registered) return
        val sm = context.applicationContext
            .getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return
        val sensor = sm.getDefaultSensor(Sensor.TYPE_PRESSURE) ?: return
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val hpa = event.values.firstOrNull()?.toDouble() ?: return
                // 合理区间之外的值直接丢弃（部分机型上报 0 或异常大值）
                if (hpa in 300.0..1100.0) pressureHpa = hpa
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        registered = runCatching {
            sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
        }.getOrDefault(false)
    }

    /** 从持久化读回校准基准（TTL 在 [isCalibrated] 里统一判）。 */
    private fun restoreCalibration() {
        val p = prefs ?: return
        val refP = p.getFloat("ref_pressure_hpa", Float.NaN)
        val refA = p.getFloat("ref_gnss_altitude", Float.NaN)
        val at = p.getLong("ref_at_ms", 0L)
        if (!refP.isNaN() && !refA.isNaN() && at > 0L) {
            refPressureHpa = refP.toDouble()
            refGnssAltitudeMeters = refA.toDouble()
            refAtMs = at
        }
    }

    /** 本机是否有气压计。 */
    val available: Boolean get() = pressureHpa != null

    /**
     * 用 GNSS 海拔校准气压高度。只应传**有效**卫星海拔（0.5 米门槛已在 AltitudeResolver）。
     * 基准 = 校准那一刻的气压计读数；随后持久化，重启不丢。
     */
    fun calibrate(gnssAltitude: Double) {
        val current = pressureHpa ?: return
        refPressureHpa = current
        refGnssAltitudeMeters = gnssAltitude
        refAtMs = System.currentTimeMillis()
        prefs?.edit()
            ?.putFloat("ref_pressure_hpa", current.toFloat())
            ?.putFloat("ref_gnss_altitude", gnssAltitude.toFloat())
            ?.putLong("ref_at_ms", refAtMs)
            ?.apply()
    }

    /** 是否已有未过期的 GNSS 校准。 */
    fun isCalibrated(): Boolean =
        refAtMs > 0L && System.currentTimeMillis() - refAtMs < CALIBRATION_TTL_MS

    /** 气压高度估算值；无气压计或尚无读数返回 null。 */
    fun estimateMeters(): Double? {
        val current = pressureHpa ?: return null
        return when {
            // 已校准：从「校准时刻的气压+卫星海拔」按气压相对变化推算。
            // 相对公式对海平面基准不敏感，QNH 是否可用、天气怎么变都不影响这条路径。
            isCalibrated() && !refPressureHpa.isNaN() && !refGnssAltitudeMeters.isNaN() ->
                refGnssAltitudeMeters +
                    AltitudeResolver.relativeMeters(pressureNowHpa = current, pressureRefHpa = refPressureHpa)

            // 未校准：按当地 QNH 换算绝对高度；QNH 不可用退回标准大气（有系统性天气偏差）。
            else -> AltitudeResolver.absoluteMeters(
                pressureHpa = current,
                seaLevelPressureHpa = SeaLevelPressure.currentHpa
                    ?: AltitudeResolver.STANDARD_SEA_LEVEL_HPA
            )
        }
    }
}
