package com.example.xiaofucamera.core.ar

import java.util.Locale

/**
 * 校准提示的**唯一文案表**（纯 JVM，零 Android 依赖）。
 *
 * ## 为什么把文案从对话框里搬出来
 *
 * 参考项目（vSite）的校准提示是"提示组 + 条件触发"：`WALK_CALIBRATION_HINTS_KEY="WalkCalibration"`
 * 取一组文案，`RecalibrationHintsController` 按当前成败状态决定弹哪一条。而本工程原来是
 * 对话框里一个 `when(reason)` 的私有函数——两个后果：
 * 1. **改文案要改 UI 文件**，改漏一条没有编译错误，现场只会看到"原因未知"；
 * 2. **断不了**：文案与拒收原因是否一一对应，纯靠人读。
 *
 * 放进核心层后，单测可以断言「每个 `WalkRejectReason` 都有文案、且都不为空」，
 * 新增一个拒收原因时忘写文案会直接红，而不是等现场。
 *
 * ## 每条都必须带数字或动作
 *
 * 「校准失败，请重试」这种文案在现场等于没说：用户不知道该"别站着"还是该"走直一点"。
 * 所以每条都是「哪个量越界（多少 / 限多少）+ 现在该干什么」。
 */
object CalibrationHintCatalog {

    /**
     * 走线拒收原因 → 现场能照做的一句话。
     *
     * @param report 闸门诊断（可为 null：极少见，仅在采集器还没产出报告时）
     */
    fun walkReject(reason: WalkRejectReason, report: WalkGateReport?): String {
        val r = report
        return when (reason) {
            WalkRejectReason.NO_FIX ->
                "一个定位点都没收到。请确认定位权限已允许，并到空旷处等待定位。"

            WalkRejectReason.TOO_FEW_SAMPLES ->
                String.format(
                    Locale.CHINA,
                    "有效定位点不足（%d/%d）。请走得更久一些（定位约 2 秒一个点）。",
                    r?.acceptedFixes ?: 0,
                    WalkDirectionCalibrator.MIN_SAMPLES
                )

            WalkRejectReason.WINDOW_NOT_FULL ->
                String.format(
                    Locale.CHINA,
                    "采集时长不够（%d 秒）。请继续沿直线走。",
                    (r?.windowMillis ?: 0L) / 1000
                )

            WalkRejectReason.ACCURACY ->
                String.format(
                    Locale.CHINA,
                    "GPS 精度持续差于 10m（已剔除 %d 个点）。请到开阔处重试。",
                    r?.droppedByAccuracy ?: 0
                )

            WalkRejectReason.DISPLACEMENT ->
                String.format(
                    Locale.CHINA,
                    "净位移只有 %.1fm（需 ≥%.0fm）：走得太慢或基本在原地。请迈开步走。",
                    r?.netDisplacementMeters ?: 0.0,
                    WalkDirectionCalibrator.MIN_NET_DISPLACEMENT_M
                )

            WalkRejectReason.STOPS ->
                String.format(
                    Locale.CHINA,
                    "停留点占比 %.0f%%（限 %.0f%%）：走两步停一步。请一口气走完。",
                    (r?.stayFraction ?: 0.0) * 100,
                    WalkDirectionCalibrator.STAY_FRACTION_MAX * 100
                )

            WalkRejectReason.SIDE_MOVES ->
                String.format(
                    Locale.CHINA,
                    "侧移占比 %.0f%%（限 %.0f%%）：不是沿直线走（横挪/折返/绕圈）。请走直。",
                    (r?.sideMoveFraction ?: 0.0) * 100,
                    WalkDirectionCalibrator.SIDE_FRACTION_MAX * 100
                )

            WalkRejectReason.LINEARITY ->
                String.format(
                    Locale.CHINA,
                    "轨迹不够直（残差 %.1fm，限 %.0fm）。请沿一条直线走。",
                    r?.rmsMeters ?: 0.0,
                    WalkDirectionCalibrator.RMS_MAX_M
                )

            WalkRejectReason.LOW_CONFIDENCE ->
                String.format(
                    Locale.CHINA,
                    "方向仍不可信（σ ±%.1f°，限 %.0f°）。请走更长的距离再试。",
                    r?.sigmaDeg ?: Double.NaN,
                    WalkDirectionCalibrator.MAX_SIGMA_DEG
                )

            WalkRejectReason.NO_COMPASS ->
                "罗盘没有有效数据，无法求差。请检查设备磁力计（部分机型需先摇一摇校准）。"
        }
    }

    /**
     * 双程一致性不通过的原因 → 处置建议。
     *
     * 两类病因的处方**相反**，所以文案必须分开（见 [RoundTripEvaluation] 类注释）。
     */
    fun roundTripReject(evaluation: RoundTripEvaluation): String {
        val values = String.format(
            Locale.CHINA,
            "去程 %+.1f°、回程 %+.1f°，差 %.1f°（限 %.1f°）。",
            evaluation.outbound.headingDeg,
            evaluation.inbound.headingDeg,
            evaluation.diffDeg,
            evaluation.thresholdDeg
        )
        return when (evaluation.reject) {
            RoundTripReject.GPS_NOISE -> values +
                "两段各自的波动都大（σ 偏大），是定位精度不够：等 GPS 变好、或走更长的直线再试。"

            else -> values +
                "两段各自都很稳但差得多 —— 这是**环境随朝向变化**（钢结构/桥体/车内最典型）。" +
                "走多少遍都是这个差；请离开干扰源 20m 以上重走，或分别朝两个方向各校准一次。"
        }
    }

    /**
     * 「环境随朝向变化」的常驻提示（差值偏大时显示，即使双程通过了也给）。
     *
     * ⚠️ 口径（用户 12-05 裁定 + 第 8 条实测）：**"掉头后不准"与"掉头后远端上扬"是同一个病**——
     * 朝向相关磁偏差 `Δ` 让水平方向偏一点，远端落点因此在透视下抬高/压低，看起来像"上扬"。
     * 所以文案合并成一档，不再分两条，免得现场以为是两个问题。
     */
    fun directionalEnvironmentHint(diffDeg: Double): String = String.format(
        Locale.CHINA,
        "当前环境（疑似钢结构/磁干扰）的朝向修正随方向变化（两程差 %.1f°）：" +
            "调头方向的平行度、以及远端观感都可能偏差。建议离开干扰源 20m 以上重走，" +
            "或每个方向单独校准。",
        diffDeg
    )

    /** 双程差超过这个值就显示环境提示（度）：低于它属正常噪声，提示只会变噪音。 */
    const val ENVIRONMENT_HINT_DIFF_DEG: Double = 3.0

    /** 近距 GPS 精度提示（任务 5 的 ③：只在"确实会因为近距离放大误差"时提示）。 */
    fun nearFieldAccuracyHint(distanceM: Double, accuracyM: Double): String = String.format(
        Locale.CHINA,
        "近距 %.0fm、定位精度 ±%.0fm：图斑方位会随定位跳动而明显摆动，" +
            "请站定后看读数，不要以此刻画面对齐。",
        distanceM,
        accuracyM
    )
}
