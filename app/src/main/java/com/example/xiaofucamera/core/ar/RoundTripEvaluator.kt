package com.example.xiaofucamera.core.ar

import java.util.Locale
import kotlin.math.sqrt

/**
 * 一次「双程」（去程 + 原路回程）校准的合成结果（**纯 JVM，零 Android 依赖**）。
 *
 * ## 为什么要有双程（以及它到底买到了什么）
 *
 * 单程解的口径是 `offset = 罗盘 − 行走航向`。设罗盘随朝向变化的系统偏差为 `β(θ)`、
 * GPS 偏置造成的行走航向误差为 `ε`，则：
 *
 * ```
 * 去程: offset_A = β(t)     − ε
 * 回程: offset_B = β(t+180) + ε      （ε 反号，β 取该朝向的值）
 * 平均:            (β(t) + β(t+180)) / 2 = β_mean   （ε 完全抵消）
 * ```
 *
 * 于是残差从「一端 0、另一端 Δ」变成「两端各 Δ/2」，其中 `Δ = β(t) − β(t+180)`。
 *
 * **买到**：`ε`（GPS 横向偏置，40m±3m ≈ ±4.3°）完全抵消；最坏情况从 `Δ+ε` 降到 `Δ/2`；
 *   顺带得到诊断量 `|offset_A − offset_B| ≈ |Δ − 2ε|`。
 * **买不到**：`Δ` 本身（**朝向相关**的磁偏差，钢结构/桥体最典型）。
 *   所以双程**不承诺"掉头后就准"**，只承诺"两端拉平 + GPS 偏置消掉"。
 *   这条口径是用户 12-05 裁定的，界面上不许写成"调头后同样准确"。
 *
 * ## 一致性校验为什么用「误差归一化」而不是固定 5°
 *
 * 固定阈值在两种场景会同时出错：40m/±3m 精度下两段差 4° 属正常噪声（会被误拒），
 * 而 200m/±1m 时差 6° 已经是真异常（会被放过）。参考项目（vSite `BearingQuality`、
 * `SetWalkDirectionBearingErrorLimitDegrees`）全部用相对阈值。这里取：
 *
 * `threshold = min(k × √(σ_A² + σ_B²), FALLBACK_DEG)`，`k = 2`（约 95%），兜底 15°。
 *
 * 兜底的作用：σ 本身可能被低估（解算只算拟合残差，不含 GPS 系统偏置），
 * 兜底防止「σ 很小 → 阈值极小 → 永远拒收」把功能判死。
 *
 * ## 拒收理由为什么必须拆两类
 *
 * 两段差大有两种完全不同的病，处方相反：
 * - **磁环境朝向相关**（`σ` 小、差 `Δ` 大）→ 换地方重走，走多少遍都是这个差；
 * - **GPS 太差**（`σ` 大、随机散）→ 等精度或走更长，换地方没用。
 *
 * 合成一句"漂移过大"会让现场做错决定，所以拆开。
 */
data class RoundTripEvaluation(
    /** 去程解 */
    val outbound: CalibrationSolution,
    /** 回程解 */
    val inbound: CalibrationSolution,
    /** 两段差（度，已归一到 `0..180`） */
    val diffDeg: Double,
    /** 本次生效的拒收阈值（度）＝ min(k×√(σ_A²+σ_B²), 兜底) */
    val thresholdDeg: Double,
    /** 合成后的朝向偏移（度，取两段中点，已归一到 `(-180,180]`） */
    val meanDeg: Double,
    /** 是否通过一致性校验 */
    val accepted: Boolean,
    /** 不通过时的病因；通过时为 `null` */
    val reject: RoundTripReject? = null
) {

    /** 合成解（`accepted` 才有意义）：带 `DUAL_AVERAGED` 档位，σ 取两段联合估计。 */
    fun combinedSolution(): CalibrationSolution = CalibrationSolution(
        headingDeg = meanDeg,
        confidence = ((outbound.confidence + inbound.confidence) / 2.0).coerceIn(0.0, 1.0),
        source = CalibrationSource.WALK_SOLVE,
        sampleCount = outbound.sampleCount + inbound.sampleCount,
        // 平均后的航向不确定度 ≈ σ/√2（两段独立时）；用两段 σ 的合成而不是照抄某一段
        sigmaDeg = sqrt(
            (outbound.sigmaDeg * outbound.sigmaDeg + inbound.sigmaDeg * inbound.sigmaDeg) / 4.0
        ),
        tier = CalibrationTier.DUAL_AVERAGED
    )

    /** 界面/日志一行：`双程：去程+12.3° 回程+14.1° 差1.8°（限2.0°）→ 平均+13.2° 通过`。 */
    fun logText(): String {
        val verdict = if (accepted) {
            "通过"
        } else {
            "拒收(${reject ?: RoundTripReject.MAGNETIC_ENVIRONMENT})"
        }
        return String.format(
            Locale.ROOT,
            "双程：去程%+.1f°(σ±%.1f°) 回程%+.1f°(σ±%.1f°) 差%.1f°(限%.1f°) → 平均%+.1f° %s",
            outbound.headingDeg,
            outbound.sigmaDeg,
            inbound.headingDeg,
            inbound.sigmaDeg,
            diffDeg,
            thresholdDeg,
            meanDeg,
            verdict
        )
    }
}

/**
 * 双程合成的**唯一入口**（常量 + 一致性校验）。
 *
 * 独立成 object 而不是塞进 [RoundTripEvaluation] 的伴生对象：调用方只需要"给我一个判定"，
 * 不该被迫先认识那个数据类；同时常量能从这里直接取，避免阈值散落在 UI 里。
 */
object RoundTripEvaluator {

    /** 误差归一化系数（约 95% 置信）。 */
    const val K_SIGMA: Double = 2.0

    /** 绝对兜底阈值（度）：σ 被低估时防止"永远拒收"。 */
    const val FALLBACK_DEG: Double = 15.0

    /** 判「GPS 太差」而不是「磁环境」的 σ 分界（度）。 */
    const val GPS_NOISE_SIGMA_DEG: Double = 3.0

    /**
     * 合成两段解。
     *
     * @param outbound 去程解
     * @param inbound 回程解（与原路反向走回来的那段）
     */
    fun evaluate(outbound: CalibrationSolution, inbound: CalibrationSolution): RoundTripEvaluation {
        val a = CalibrationSolution.normalize180(outbound.headingDeg)
        val b = CalibrationSolution.normalize180(inbound.headingDeg)
        val delta = CalibrationSolution.normalize180(b - a) // 处理 179 / −179 跨界
        val diff = kotlin.math.abs(delta)

        val sa = outbound.sigmaDeg
        val sb = inbound.sigmaDeg
        val combinedSigma = if (sa.isFinite() && sb.isFinite()) {
            kotlin.math.sqrt(sa * sa + sb * sb)
        } else {
            Double.NaN
        }
        // σ 未知时直接用兜底阈值：不拿"未知"当作"很准"
        val threshold = if (combinedSigma.isFinite()) {
            kotlin.math.min(K_SIGMA * combinedSigma, FALLBACK_DEG)
        } else {
            FALLBACK_DEG
        }

        val accepted = diff <= threshold
        val reject = if (accepted) {
            null
        } else if (combinedSigma.isFinite() && combinedSigma > GPS_NOISE_SIGMA_DEG) {
            RoundTripReject.GPS_NOISE
        } else {
            // σ 小、差却大 → 两段各自都很"稳"，但稳在不同的值上 = 环境随朝向变
            RoundTripReject.MAGNETIC_ENVIRONMENT
        }

        // 中点必须沿"短弧"取，否则 +179 与 −179 会平均成 0
        val mean = CalibrationSolution.normalize180(a + delta / 2.0)

        return RoundTripEvaluation(
            outbound = outbound,
            inbound = inbound,
            diffDeg = diff,
            thresholdDeg = threshold,
            meanDeg = mean,
            accepted = accepted,
            reject = reject
        )
    }
}

/** 双程一致性不通过时的病因（决定现场该怎么处理，见 [RoundTripEvaluation] 类注释）。 */
enum class RoundTripReject {
    /** 磁环境随朝向变化：两段各自稳定但差得多 → 换到无干扰处重走，走多少遍都一样。 */
    MAGNETIC_ENVIRONMENT,

    /** GPS 太差：两段都散 → 等精度变好、走更长，或换个时段。 */
    GPS_NOISE
}
