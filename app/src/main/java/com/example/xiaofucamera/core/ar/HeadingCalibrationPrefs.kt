package com.example.xiaofucamera.core.ar

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 朝向校准偏移的**持久化**（只存朝向一个轴，高度不存）。
 *
 * ## 为什么朝向可以存、高度不能存
 *
 * [ArCalibrationOffset] 的类注释把偏移拆成三种来源，这里按来源分别对待：
 *
 * | 来源 | 会随地块变吗 | 存不存 |
 * |---|---|---|
 * | 设备级系统偏差（罗盘本身偏、安装角标错） | **不会**——同一台机器到哪都偏同样多 | **存** |
 * | 本地磁异常（钢结构/车辆/矿体） | 会，但只在磁体附近几米内 | 存（可一键归零兜底） |
 * | 几何假设偏差（地块高差） | 会，且换地块必变 | **不存**（高度轴仍只在会话内） |
 *
 * 所以本类只持久化朝向，且**必须配一个显眼的归零入口**：到了新场地发现"整层偏了"，
 * 归零后重走一次 8 字 + 走线，比在旧值上硬拧更快也更可信。
 *
 * ## 为什么不写进 `AppSettings`
 *
 * 那个 data class 的字段顺序有外部契约（反编译还原产物，见其类注释），
 * 而且每个字段都要同步 `SettingsRepository` 接口 + 实现 + 若干测试假件。
 * 一个只被 AR 链路读的标量不值得付这份改动面，按
 * [com.example.xiaofucamera.data.photomark.PhotoMarkLayerPrefs] 的既有形态独立成类。
 */
@Singleton
class HeadingCalibrationPrefs @Inject constructor(
    @ApplicationContext context: Context,
) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _headingDeg = MutableStateFlow(prefs.getFloat(KEY_HEADING_DEG, 0f).toDouble())

    /** 当前持久化的朝向偏移（度）。默认 0 = 未校准过。 */
    val headingDeg: StateFlow<Double> = _headingDeg.asStateFlow()

    /** 上次写入时刻（epoch 毫秒）；0 = 从未写过。用于界面提示"上次校准"与日志追溯。 */
    fun savedAtMillis(): Long = prefs.getLong(KEY_SAVED_AT, 0L)

    /** 上次写入时的纬度；`NaN` = 当时没有定位（老版本写下的值也没有）。 */
    fun savedLatDeg(): Double = prefs.getFloat(KEY_LAT, Float.NaN).toDouble()

    /** 上次写入时的经度；`NaN` = 当时没有定位。 */
    fun savedLonDeg(): Double = prefs.getFloat(KEY_LON, Float.NaN).toDouble()

    /** 上次写入时的磁力计档位；`-1` = 未知。 */
    fun savedMagneticGrade(): Int = prefs.getInt(KEY_GRADE, -1)

    /**
     * 写入朝向偏移。
     *
     * 传 `0.0` 等价于 [clear]（值一致，只是不删时间戳——归零本身也是一次有效操作，
     * 保留时间戳能让日志里看出"什么时候归的零"）。
     *
     * @param latDeg / @param lonDeg 写入时的定位（用于[Judgement]的场地作用域判定）；
     *   缺省 `NaN` = 当时没有定位，恢复时按"换了场地"处理（宁可多确认一次）
     * @param magneticGrade 写入时的磁力计档位（`SensorManager.SENSOR_STATUS_*`），`-1` = 未知
     */
    fun set(
        headingDeg: Double,
        nowMillis: Long = System.currentTimeMillis(),
        latDeg: Double = Double.NaN,
        lonDeg: Double = Double.NaN,
        magneticGrade: Int = -1
    ) {
        val v = if (headingDeg.isFinite()) headingDeg else 0.0
        prefs.edit()
            .putFloat(KEY_HEADING_DEG, v.toFloat())
            .putLong(KEY_SAVED_AT, nowMillis)
            .putFloat(KEY_LAT, if (latDeg.isFinite()) latDeg.toFloat() else Float.NaN)
            .putFloat(KEY_LON, if (lonDeg.isFinite()) lonDeg.toFloat() else Float.NaN)
            .putInt(KEY_GRADE, magneticGrade)
            .apply()
        _headingDeg.value = v
    }

    /** 归零（值清 0，时间戳更新；位置/档位一并清成"未知"）。 */
    fun clear(nowMillis: Long = System.currentTimeMillis()) = set(0.0, nowMillis)

    /**
     * 恢复判定：四道门槛（时长/位置/磁档位/位置可得）全过才自动生效。
     *
     * 判定逻辑在纯 JVM 的 [CalibrationRestorePolicy] 里（可单测），本方法只负责取数。
     */
    fun decision(
        nowMillis: Long = System.currentTimeMillis(),
        currentLatDeg: Double = Double.NaN,
        currentLonDeg: Double = Double.NaN
    ): CalibrationRestoreDecision = CalibrationRestorePolicy.evaluate(
        savedHeadingDeg = _headingDeg.value,
        savedAtMillis = savedAtMillis(),
        savedLatDeg = savedLatDeg(),
        savedLonDeg = savedLonDeg(),
        savedGrade = savedMagneticGrade(),
        nowMillis = nowMillis,
        currentLatDeg = currentLatDeg,
        currentLonDeg = currentLonDeg
    )

    companion object {

        /**
         * SharedPreferences 文件名**不带版本前缀**（存储标识符纪律：它不是版本表述，
         * 改名等于丢老用户既有值）。
         */
        private const val PREFS_NAME = "ar_calibration_prefs"

        private const val KEY_HEADING_DEG = "heading_deg"
        private const val KEY_SAVED_AT = "saved_at_millis"

        /** 写入时的定位（场地作用域判定用；老版本没有这两个键 → 读出 `NaN`）。 */
        private const val KEY_LAT = "saved_lat"
        private const val KEY_LON = "saved_lon"

        /** 写入时的磁力计档位（`-1` = 未知）。 */
        private const val KEY_GRADE = "saved_mag_grade"
    }
}
