package com.example.xiaofucamera.core.ar

/**
 * 显示级口径（V1.5-004 / P0-1；12-15 评审定稿）。
 *
 * 只回答"这帧还能不能参考地画"，**不参与投影/视锥/可见性**，也不参与 R7 质量门
 * （"能不能设原点"）。常量与 R7 四判据互不引用：
 *
 * - `30m`：对齐 mapcore 显示级 >30m 不画（参照项目 R18/R20）；
 * - `30s`：对齐 mapcore 显示级解龄 <30s；
 * - `DEGRADED`（精度差/解龄超长/冻结中）→ **仍画**，走 P0-3 灰档标注，不新增"隐藏整层"条件。
 *
 * 与 [DisplayThresholds]（3/8/30s 三档）的关系：本类是"还能不能画出参考"的兜底线，
 * 三档是"画出来可信到什么程度"的分级；⛔ 不许拿三档阈值去砍可见性。
 */
enum class DisplayQuality {
    /** 显示级合格：精度 ≤30m 且解龄 ≤30s 且非冻结。 */
    OK,

    /** 可参考地画但降级：精度差 / 解龄超长 / 冻结中。 */
    DEGRADED,

    /** 完全无定位。 */
    NO_FIX
}

object DisplayQualityGate {

    /** 显示级精度上限（米）：对齐 mapcore 显示级。 */
    const val DISPLAY_MAX_ACCURACY_M: Double = 30.0

    /** 显示级解龄上限（毫秒）：对齐 mapcore 显示级。 */
    const val DISPLAY_MAX_FIX_AGE_MILLIS: Long = 30_000L

    /**
     * 显示级判定（纯函数）。
     *
     * @param accuracyM 水平精度（米）；NaN/非正按"精度差"处理
     * @param fixAgeMillis 解龄（毫秒）；负数=未知，按超限处理
     * @param hasPosition 是否有定位
     * @param frozen 是否处于冻结中（P0-1 跳变冻结）
     */
    fun evaluate(
        accuracyM: Double,
        fixAgeMillis: Long,
        hasPosition: Boolean,
        frozen: Boolean = false
    ): DisplayQuality {
        if (!hasPosition) return DisplayQuality.NO_FIX
        if (frozen) return DisplayQuality.DEGRADED
        val accOk = accuracyM.isFinite() && accuracyM > 0.0 &&
            accuracyM <= DISPLAY_MAX_ACCURACY_M
        val ageOk = fixAgeMillis >= 0L && fixAgeMillis <= DISPLAY_MAX_FIX_AGE_MILLIS
        return if (accOk && ageOk) DisplayQuality.OK else DisplayQuality.DEGRADED
    }
}
