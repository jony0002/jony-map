package com.example.xiaofucamera.core.ar

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 屏上不确定度三档阈值（V1.5-004 / P0-3；12-15 评审定稿）。
 *
 * | 档 | 精度 | 颜色 | 文案 |
 * |---|---|---|---|
 * | 绿 | `≤ greenMaxM`（初值 3.0m） | 绿 | 可靠 |
 * | 黄 | `greenMaxM < acc ≤ yellowMaxM`（3~8m） | 黄 | 仅供参考 |
 * | 灰 | `> yellowMaxM` 或精度未知 | 灰 | 仅供参照 |
 *
 * - 解龄超过 [ageLimitMillis]（初值 30s）→ **降一档**（绿→黄、黄→灰、灰仍灰）。
 * - 三档阈值**现场可调**（设置页「AR」分组）；初值 3/8/30s，终值等桥上 RTK + 手机 GNSS
 *   对比数据回来校准后锁定（锁定前允许现场调）。
 * - 本类只服务"画出来可信到什么程度"（可信度分级）；"还能不能画"由
 *   [DisplayQualityGate]（30m/30s）单独兜底，两者互不引用常量。
 */
data class DisplayThresholds(
    val greenMaxM: Double = DEFAULT_GREEN_MAX_M,
    val yellowMaxM: Double = DEFAULT_YELLOW_MAX_M,
    val ageLimitMillis: Long = DEFAULT_AGE_LIMIT_MILLIS
) {

    /** 规整到合法区间且保证 `green < yellow`（现场输入/旧配置都走这里）。 */
    fun normalized(): DisplayThresholds {
        val g = greenMaxM.takeIf { it.isFinite() }
            ?.coerceIn(MIN_M, MAX_M) ?: DEFAULT_GREEN_MAX_M
        val y = yellowMaxM.takeIf { it.isFinite() }
            ?.coerceIn(MIN_M, MAX_M) ?: DEFAULT_YELLOW_MAX_M
        val yellow = if (y <= g) (g + 0.5).coerceAtMost(MAX_M) else y
        val age = ageLimitMillis.coerceIn(MIN_AGE_MILLIS, MAX_AGE_MILLIS)
        return DisplayThresholds(g, yellow, age)
    }

    /** 解龄是否超过上限（超限要降一档并标 `解龄超限`）。 */
    fun ageExceeded(fixAgeMillis: Long): Boolean =
        fixAgeMillis >= 0L && fixAgeMillis > ageLimitMillis

    /**
     * 按当前精度/解龄算三档；`frozen` = 冻结中直接灰档（P0-1）。
     * 精度未知（非有限或 ≤0）→ 灰档。
     */
    fun levelFor(
        accuracyM: Double?,
        fixAgeMillis: Long = -1L,
        frozen: Boolean = false
    ): ConfidenceLevel {
        if (frozen) return ConfidenceLevel.POOR
        if (accuracyM == null || !accuracyM.isFinite() || accuracyM <= 0.0) {
            return ConfidenceLevel.POOR
        }
        var level = when {
            accuracyM <= greenMaxM -> ConfidenceLevel.GOOD
            accuracyM <= yellowMaxM -> ConfidenceLevel.FAIR
            else -> ConfidenceLevel.POOR
        }
        // 解龄超限降一档（只降不升）
        if (ageExceeded(fixAgeMillis)) {
            level = when (level) {
                ConfidenceLevel.GOOD -> ConfidenceLevel.FAIR
                ConfidenceLevel.FAIR -> ConfidenceLevel.POOR
                ConfidenceLevel.POOR -> ConfidenceLevel.POOR
            }
        }
        return level
    }

    companion object {
        const val DEFAULT_GREEN_MAX_M: Double = 3.0
        const val DEFAULT_YELLOW_MAX_M: Double = 8.0
        const val DEFAULT_AGE_LIMIT_MILLIS: Long = 30_000L

        const val MIN_M: Double = 1.0
        const val MAX_M: Double = 30.0
        const val MIN_AGE_MILLIS: Long = 5_000L
        const val MAX_AGE_MILLIS: Long = 120_000L

        val DEFAULT = DisplayThresholds()
    }
}

/** 三档阈值的持久化（V1.5-004 / P0-3；键独立，不动其它 prefs 文件）。 */
class DisplayThresholdsPrefs(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _thresholds = MutableStateFlow(load())
    val thresholds: StateFlow<DisplayThresholds> = _thresholds.asStateFlow()

    fun set(next: DisplayThresholds) {
        val t = next.normalized()
        _thresholds.value = t
        prefs.edit()
            .putLong(KEY_GREEN_BITS, t.greenMaxM.toRawBits())
            .putLong(KEY_YELLOW_BITS, t.yellowMaxM.toRawBits())
            .putLong(KEY_AGE, t.ageLimitMillis)
            .apply()
    }

    fun reset() = set(DisplayThresholds.DEFAULT)

    private fun load(): DisplayThresholds {
        if (!prefs.contains(KEY_GREEN_BITS)) return DisplayThresholds.DEFAULT
        val raw = DisplayThresholds(
            greenMaxM = Double.fromBits(prefs.getLong(KEY_GREEN_BITS, DisplayThresholds.DEFAULT_GREEN_MAX_M.toRawBits())),
            yellowMaxM = Double.fromBits(prefs.getLong(KEY_YELLOW_BITS, DisplayThresholds.DEFAULT_YELLOW_MAX_M.toRawBits())),
            ageLimitMillis = prefs.getLong(KEY_AGE, DisplayThresholds.DEFAULT_AGE_LIMIT_MILLIS)
        )
        return raw.normalized()
    }

    private companion object {
        const val PREFS_NAME = "display_thresholds"
        const val KEY_GREEN_BITS = "green_max_m_bits"
        const val KEY_YELLOW_BITS = "yellow_max_m_bits"
        const val KEY_AGE = "age_limit_millis"
    }
}
