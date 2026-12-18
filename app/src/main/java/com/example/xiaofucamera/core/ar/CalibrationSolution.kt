package com.example.xiaofucamera.core.ar

import java.util.Locale

/**
 * 一次校准的解（**纯数据，零 Android 依赖**）。
 *
 * ## 为什么单独一个类型，而不是直接产出 [ArCalibrationOffset]
 *
 * 校准有三种来源，将来会共存：
 *
 * | 来源 | 谁产出 | 状态 |
 * |---|---|---|
 * | [CalibrationSource.WALK_SOLVE] | [WalkDirectionCalibrator]（行走求航向） | 本批（D2） |
 * | [CalibrationSource.QR_SOLVE] | 双 QR 标定（D1，挂起等 RTK 测点） | 未做 |
 * | [CalibrationSource.MANUAL] | 现场人眼拧步进器 | 已有 |
 *
 * 三者给出的都是「朝向该修正多少度」这**一个量**，差别只在置信度与来源。
 * 所以解与「怎么用到管线上」解耦：[ArCalibrationOffset] 仍然是唯一的消费点，
 * 本类型只负责把「多少度 + 有多可信 + 谁算的」带到界面与日志里。
 *
 * ## confidence 的口径（刻意不是"百分比精度"）
 *
 * 它是 `0..1` 的**归一化可信度**，由解算残差与样本量推出的航向标准差 σ 折算：
 * `confidence = 1 − σ / MAX_SIGMA_DEG`（夹到 0..1）。也就是说
 * `confidence = 0.6` 的含义是「σ 约为最大可接受值的一半」，**不是**「60% 概率对」。
 * 界面上写「置信度 60%」会让人误以为是概率，所以界面文案用「可信度」并同时给 σ。
 *
 * @property headingDeg 建议的朝向偏移（度，正 = 把环往右拧，语义同
 *   [ArCalibrationOffset.headingDeg]）。已归一到 `(-180, 180]`。
 * @property confidence 归一化可信度 `0..1`（见类注释）
 * @property source 解算来源
 * @property sampleCount 参与解算的有效样本数（行走解 = 通过精度门槛的定位点数）
 * @property sigmaDeg 航向标准差估计（度）；无意义时为 `NaN`
 * @property tier 解的可信档位（单程 / 双程平均），见 [CalibrationTier]
 */
data class CalibrationSolution(
    val headingDeg: Double,
    val confidence: Double,
    val source: CalibrationSource,
    val sampleCount: Int = 0,
    val sigmaDeg: Double = Double.NaN,
    val tier: CalibrationTier = CalibrationTier.SINGLE_PASS
) {

    /** 界面/日志用：`+2.4°（行走解/单程，σ±3.1°，20 点）`。 */
    fun displayText(): String {
        val sigmaText = if (sigmaDeg.isFinite()) {
            String.format(Locale.ROOT, "σ±%.1f°", sigmaDeg)
        } else {
            "σ未知"
        }
        return String.format(
            Locale.ROOT,
            "%+.1f°（%s/%s，%s，%d 点）",
            headingDeg,
            source.label,
            tier.label,
            sigmaText,
            sampleCount
        )
    }

    companion object {

        /** 把任意角度归一化到 `(-180, 180]`；非有限值原样返回（不伪造 0）。 */
        fun normalize180(deg: Double): Double {
            if (!deg.isFinite()) return deg
            var v = deg % 360.0
            if (v > 180.0) v -= 360.0
            if (v <= -180.0) v += 360.0
            return v
        }
    }
}

/** 校准来源。顺序即「可信度从高到低」的直觉序，界面文案见 [label]。 */
enum class CalibrationSource(val label: String) {    /** 双 QR 标定（D1，未做）：已知地理坐标的码 → 反推相机位置与朝向。 */
    QR_SOLVE("扫码解"),

    /** 行走方向校准（D2）：GNSS 轨迹求真北航向，与罗盘求差。 */
    WALK_SOLVE("行走解"),

    /** 人工微调：现场人眼对着地块边界拧出来的偏移。 */
    MANUAL("人工")
}

/**
 * 解的可信档位（12-05 裁定：单程也允许落位，但必须**标低档**）。
 *
 * 为什么要分档而不是"双程才给用"：现场经常只来得及走一趟（下雨、过车、时间紧）。
 * 直接拒收等于把功能判死；但也不能装作和双程一样可信——用户裁定的口径是
 * 「单程能用、但界面与日志都要说明它只是单程」。所以档位跟着解走，
 * 一路进界面文案、应用日志与持久化值。
 */
enum class CalibrationTier(val label: String) {
    /** 去程 + 回程都通过、且两段一致 → 平均后落位。 */
    DUAL_AVERAGED("双程"),

    /** 只有一趟（或双程不一致但用户坚持用去程）→ 落位但标低档。 */
    SINGLE_PASS("单程")
}
