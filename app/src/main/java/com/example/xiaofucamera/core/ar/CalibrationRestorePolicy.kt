package com.example.xiaofucamera.core.ar

import java.util.Locale

/**
 * 持久化校准值「能不能直接用」的判定（**纯 JVM，零 Android 依赖**）。
 *
 * ## 为什么需要它（12-05 裁定的"场地作用域 / 失效条件"）
 *
 * 现场实证：同一台设备，原处解出 **+1.5°**，钢桥上解出 **+13.5°**。
 * 这说明持久化的那个数**主要是环境属性，不是设备常量**。若无脑"存了就一直用"，
 * 桥上的 13.5° 会被带到别的场地，表现为"一到这里整层就偏十几度"——比不存更糟。
 *
 * 参考项目（vSite / Trimble）**根本不存**：vSite 靠"走 10m / 扫 2 码"把重做成本压到很低，
 * Trimble 给朝向一个**寿命**（`LifeForOrientationAccuracy` / `IsExpiredOrientationAccuracy`）。
 * 我们选择存（外业开机时间宝贵），门槛就必须补上，且必须**可见**：
 * 不满足条件时**预填但不动管线**，由用户一键确认——这正是用户裁定的"预填需确认"。
 *
 * ## 四道门槛
 *
 * | 门槛 | 阈值 | 理由 |
 * |---|---|---|
 * | 时长 | ≤ [MAX_AGE_MILLIS]（12 小时） | 隔天再用，磁环境、地块、设备姿态都换过一轮 |
 * | 位置 | ≤ [MAX_DISTANCE_M]（200 m） | 钢结构/车辆的影响半径是**米级**；200m 外换的是场地 |
 * | 磁档位 | ≥ [MIN_GRADE]（中） | 当时磁力计都不可靠，解出来的值不该被当基线 |
 * | 位置可得 | 必须能拿到当前定位 | 「不知道自己在哪」就不能声称"同一场地" |
 *
 * 阈值全部是"宁可多确认一次"的口径：误判通过的代价是整层偏十几度，
 * 误判预填的代价只是多点一下。
 */
object CalibrationRestorePolicy {

    /**
     * 无磁模式的恢复判定：**一律不恢复**。
     *
     * 陀螺的偏航零点由启动瞬间的姿态决定，每次启动都变。磁北基准下解出的偏移
     * 套到新零点上就是**随机偏差**（可能 0°，也可能 180°），比不校准更糟。
     * 所以无磁模式每次启动都必须重新做初始对齐，补偿归零并提示"请先对齐"。
     */
    fun forGyroMode(): CalibrationRestoreDecision = CalibrationRestoreDecision(
        prefillDeg = 0.0,
        autoApply = false,
        reason = RestoreReason.GYRO_MODE,
        ageMillis = 0L,
        distanceM = null
    )

    /** 超过此时长视为过期（12 小时）。 */
    const val MAX_AGE_MILLIS: Long = 12L * 60L * 60L * 1000L

    /** 位置作用半径（米）。 */
    const val MAX_DISTANCE_M: Double = 200.0

    /** 允许自动生效的最低磁力计档位（`SensorManager.SENSOR_STATUS_MEDIUM`）。 */
    const val MIN_GRADE: Int = 2

    /**
     * 判定能否自动生效。
     *
     * @param savedHeadingDeg 持久化的朝向偏移（度）；`0` 或非有限值 = 从没存过
     * @param savedAtMillis 写入时刻；`0` = 从没存过
     * @param savedLatDeg 写入时的纬度；`NaN` = 当时没有定位
     * @param savedLonDeg 写入时的纬度
     * @param savedGrade 写入时的磁力计档位（`-1` = 未知）
     * @param nowMillis 当前时刻
     * @param currentLatDeg 当前纬度；`NaN` = 还没有定位
     * @param currentLonDeg 当前经度
     */
    fun evaluate(
        savedHeadingDeg: Double,
        savedAtMillis: Long,
        savedLatDeg: Double,
        savedLonDeg: Double,
        savedGrade: Int,
        nowMillis: Long,
        currentLatDeg: Double,
        currentLonDeg: Double
    ): CalibrationRestoreDecision {
        // `0.0` 与"从没存过"等价：归零入口就是写 0（见 HeadingCalibrationPrefs.clear），
        // 把 0 当有效值恢复，会让"归零过"这件事在下次启动被面板显示成一次有效校准。
        if (!savedHeadingDeg.isFinite() || savedHeadingDeg == 0.0 || savedAtMillis <= 0L) {
            return CalibrationRestoreDecision(
                prefillDeg = 0.0,
                autoApply = false,
                reason = RestoreReason.NONE,
                ageMillis = 0L,
                distanceM = null
            )
        }
        val age = (nowMillis - savedAtMillis).coerceAtLeast(0L)
        val value = savedHeadingDeg

        // ① 时长
        if (age > MAX_AGE_MILLIS) {
            return CalibrationRestoreDecision(
                prefillDeg = value,
                autoApply = false,
                reason = RestoreReason.EXPIRED,
                ageMillis = age,
                distanceM = null
            )
        }
        // ② 磁档位（未知按不合格处理：不拿"没告诉我"当作"很可靠"）
        if (savedGrade != -1 && savedGrade < MIN_GRADE) {
            return CalibrationRestoreDecision(
                prefillDeg = value,
                autoApply = false,
                reason = RestoreReason.LOW_GRADE,
                ageMillis = age,
                distanceM = null
            )
        }
        // ③ 当前定位是否可得
        val hasCurrent = currentLatDeg.isFinite() && currentLonDeg.isFinite()
        if (!hasCurrent) {
            return CalibrationRestoreDecision(
                prefillDeg = value,
                autoApply = false,
                reason = RestoreReason.POSITION_UNKNOWN,
                ageMillis = age,
                distanceM = null
            )
        }
        // ④ 距离（存值时没有定位 → 无法比，按"换了场地"处理，宁可多确认）
        if (!savedLatDeg.isFinite() || !savedLonDeg.isFinite()) {
            return CalibrationRestoreDecision(
                prefillDeg = value,
                autoApply = false,
                reason = RestoreReason.MOVED,
                ageMillis = age,
                distanceM = null
            )
        }
        val distance = GeoMath.horizontalDistanceMeters(
            savedLonDeg,
            savedLatDeg,
            currentLonDeg,
            currentLatDeg
        )
        if (!distance.isFinite() || distance > MAX_DISTANCE_M) {
            return CalibrationRestoreDecision(
                prefillDeg = value,
                autoApply = false,
                reason = RestoreReason.MOVED,
                ageMillis = age,
                distanceM = if (distance.isFinite()) distance else null
            )
        }
        return CalibrationRestoreDecision(
            prefillDeg = value,
            autoApply = true,
            reason = RestoreReason.AUTO,
            ageMillis = age,
            distanceM = distance
        )
    }
}

/**
 * 一次恢复判定的结果。
 *
 * @property prefillDeg 面板上预填的值（即使不自动生效也要显示——用户据此决定要不要"沿用"）
 * @property autoApply 是否直接写进运行时管线
 * @property reason 判定理由（界面文案与日志都靠它）
 * @property ageMillis 距上次写入的时长
 * @property distanceM 与上次写入位置的距离；`null` = 位置缺失（不是 0）
 */
data class CalibrationRestoreDecision(
    val prefillDeg: Double,
    val autoApply: Boolean,
    val reason: RestoreReason,
    val ageMillis: Long,
    val distanceM: Double?
) {

    /** 日志一行：`恢复持久化偏移：自动生效 +13.5°（12min 前，相距 8m）`。 */
    fun logText(): String {
        val ageText = when {
            ageMillis <= 0L -> "时刻未知"
            ageMillis < 60_000L -> "${ageMillis / 1000}s 前"
            ageMillis < 3_600_000L -> "${ageMillis / 60_000}min 前"
            else -> "${ageMillis / 3_600_000L}h 前"
        }
        val distText = distanceM?.let { String.format(Locale.ROOT, "相距 %.0fm", it) } ?: "位置未知"
        return String.format(
            Locale.ROOT,
            "恢复持久化偏移：%s %+.1f°（%s，%s，%s）",
            if (autoApply) "自动生效" else "仅预填待确认",
            prefillDeg,
            ageText,
            distText,
            reason.logLabel
        )
    }
}

/** 恢复判定的理由。 */
enum class RestoreReason(val logLabel: String) {
    /** 从没存过（或存的就是 0）。 */
    NONE("无记录"),

    /** 四道门槛都过 → 直接生效。 */
    AUTO("门槛全过"),

    /** 超过 12 小时。 */
    EXPIRED("过期"),

    /** 与上次位置距离超 200m（或存值时没有定位、无法比对）。 */
    MOVED("换了场地"),

    /** 上次解算时磁力计档位低。 */
    LOW_GRADE("磁档位低"),

    /** 当前还没有定位，无法判断是否同一场地。 */
    POSITION_UNKNOWN("无当前定位"),

    /** 无磁模式：陀螺零点每次启动都变，**不允许**跨启动恢复。 */
    GYRO_MODE("无磁模式不恢复")
}
