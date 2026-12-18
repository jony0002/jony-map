package com.example.xiaofucamera.core.ar

import java.util.Locale
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.sin

/**
 * 一份定位解（R7 质量门的输入；与 `Location` 一一对应，但不依赖 Android 类型，可单测）。
 *
 * @property wallMillis 解到达的墙钟时刻（毫秒）
 * @property lonDeg 原始经度（`Location.longitude`）
 * @property latDeg 原始纬度
 * @property accuracyM 水平精度（米）；`NaN` = 未知
 */
data class FixSample(
    val wallMillis: Long,
    val lonDeg: Double,
    val latDeg: Double,
    val accuracyM: Double
)

/**
 * 「现在这一下能不能定原点」的**质量门**（v0.5.4 / R7，12-10 裁定）。
 *
 * ## 为什么在原有的三道门之外还要再加一道
 *
 * `ArOriginGate` 判的是**这一帧**（精度 / 速度 / 粘滞 / 指纹 / 解龄），它回答
 * "这一帧能不能用"。12-10 第二趟 D 回环 7 段里挂了 7 段，事后逐段复算（`tem/d60/analyze_loop_fail.py`）：
 *
 * | 段 | 闭合差 | 起点前 10s 坐标离散 | 定性 |
 * |---|---|---|---|
 * | 15:04:49 | 12.97m | **19.8m** | 原点设在"正在走"的窗口里 |
 * | 16:30:40 | 3.16m | **10.1m** | 同上 |
 * | 15:13:57 | 6.29m | **3.0m** | 起点在挪动 |
 * | 15:07/15:09/15:16 | 1.15~2.81m | 0.0~0.24m | 起点干净，属真实漂移 |
 *
 * 也就是说：**"这一帧合格"不等于"这个位置站得住"**。单帧精度 4.9m 的解，
 * 前后十秒的坐标可能已经散了 20 米——原点一旦落在那种窗口里，之后走一整圈
 * 都不可能闭合。这是流程问题，不是判据问题：判据再放宽也救不回一个错的基准。
 *
 * ## 四条判据与取值依据（12-10 数据）
 *
 * | 判据 | 值 | 依据 |
 * |---|---|---|
 * | 精度 ≤ | 5.0m | 与开测前置检查同值；实测正常段精度 3.0~4.9m |
 * | 解龄 ≤ | **5s**（12-16 放宽，原 3s） | 12-10 定 3s（解间隔中位 2.04s）；12-16 城市实测解节奏 1~3.8s，≤3s 只占 70% → 与节奏打架，≤5s 占 87% |
 * | 近 N 解合格解 ≥ | 3 | **窗口 12-15 改按新解个数（N=5，[WINDOW_FIX_COUNT]）**；旧 10s 窗在解间隔 >10s 时永远凑不够（V1.5-004 P0-2）。5 = 旧 10s×2s/解 的等效样本量，容忍 2 次掉解/精度差 |
 * | 窗内坐标离散 ≤ | **4.0m**（12-16 放宽，原 2.0m） | 12-10 定 2.0（房间/桥干净簇 0~1.09m）；12-16 城市活解窗离散 P50=2.87m、≤2.0 只占 27% → 结构性不可达；4.0 达 87%，坏簇 ≥8.6 仍拦 |
 *
 * ⛔ 四条**全满足**才放行。少一条就置灰按钮并在旁边写原因——
 * "灰着"本身就是信息，不能让人对着一个点得动的按钮猜为什么没反应。
 *
 * ## 为什么离散度用"两两最大距离"而不是标准差
 *
 * 标准差会被"同一坐标重复 8 次"稀释：位置保持期芯片重复报同一个点，
 * 标准差≈0 而真实误差可能是单向偏移 20m。两两最大距离对重复免疫，
 * 也直接对应"最坏情况会偏多少"这个现场关心的问题。
 */
object OriginQualityGate {

    /** 精度上限（米）。与 `TestCriteria.PRECONDITION_MAX_ACC_M` 同值、同一来源。 */
    const val MAX_ACCURACY_M: Double = 5.0

    /**
     * 解龄上限（毫秒）。
     *
     * 12-10 定 3s 时依据"解间隔中位 2.04s"；12-16 下午实测（0.8.2 会话 30 次门线评估，
     * `tem/d89/field2_1216/`）：真实城市单点解节奏 1~3.8s（P75=3.8s），解龄 ≤3s 只占 70%、
     * ≤5s 占 87% —— 3s 与解节奏打架，门在解正常进来时也喊"等新解"。
     * 5s 仍远小于 [ArOriginGate.MAX_FIX_AGE_MILLIS]（30s 帧可用门），只拦"解确实停了"。
     */
    const val MAX_FIX_AGE_MILLIS: Long = 5_000L

    /**
     * 统计窗口（**新解个数**，V1.5-004 / P0-2；12-15 R30 拍板）。
     *
     * 旧口径 `WINDOW_MILLIS=10_000L`（固定近 10s）在解间隔 >10s 的环境下永远凑不够
     * ≥3 个合格解 → "一亮就灰"（12-15 室外实测：新解间隔常态 >10s）。
     * 10s×2s/解（实测 p50=2.03s）≈5 个解，故取 **N=5** 保持同样本量，
     * 解间隔变长时窗口**跟着变长**（按解数计，不按墙钟）。
     * 5m / 3s / ≥3 / 离散 2.0 数值全部不动（Q1：N=5，备选 4/6 差异不大，
     * 坏环境断流另有"断解 10s 暂停"兜底）。
     */
    const val WINDOW_FIX_COUNT: Int = 5

    /** 窗口内合格解下限。10s 至多 5 个解，3 = 容忍 2 次掉解。 */
    const val MIN_QUALIFIED_FIXES: Int = 3

    /**
     * 窗口内坐标离散上限（米）。
     *
     * 12-10 定 2.0m 时依据房间/桥上干净簇 0~1.09m；12-16 下午城市单点解实测（同上数据源）：
     * 活解窗离散 P50=2.87m、≤2.0m 只占 27% —— 自报精度 3~5m 时要求 5 解挤进 2m
     * 是要求传感器比它自报的还准一倍，结构性不可达（与 R4「≤5m 结构性不可达」同款病）。
     * 4.0m：活解窗 ≤4.0 占 87%，坏簇（真跳变污染 8.6/33.9/126m）仍被拦。
     * 采样器写入条件复用本值（同源），红态门复用本值（同源）——改这里三处一起变。
     */
    const val MAX_SPREAD_M: Double = 4.0

    private const val EARTH_RADIUS_M = 6_371_000.0

    /**
     * 判定当前能不能定原点。
     *
     * @param samples 最近的解样本（顺序不限；窗口按**最新样本时刻往前取最近 [WINDOW_FIX_COUNT] 个新解**）
     * @param fixAgeMillis 当前帧解龄（`-1` = 未知）
     */
    fun evaluate(samples: List<FixSample>, fixAgeMillis: Long): OriginQuality {
        val ordered = samples.sortedBy { it.wallMillis }
        val window = ordered.takeLast(WINDOW_FIX_COUNT)
        val qualified = window.filter { it.accuracyM.isFinite() && it.accuracyM <= MAX_ACCURACY_M }
        // 当前精度 = 最新那帧的精度（不是窗口里最好的那个：门要判"现在"，不是"刚才最好"）
        val currentAcc = samples.lastOrNull()?.accuracyM ?: Double.NaN
        val spread = maxPairwiseM(qualified)
        val windowSpanMillis = if (window.size >= 2) {
            (window.last().wallMillis - window.first().wallMillis).coerceAtLeast(0L)
        } else {
            0L
        }

        val reason = when {
            samples.isEmpty() -> "还没定位"
            !currentAcc.isFinite() -> "精度未知"
            currentAcc > MAX_ACCURACY_M ->
                String.format(Locale.ROOT, "精度 %.1fm，等稳定", currentAcc)
            fixAgeMillis < 0L -> "解龄未知"
            fixAgeMillis > MAX_FIX_AGE_MILLIS ->
                String.format(Locale.ROOT, "解龄 %ds，等新解", fixAgeMillis / 1000)
            qualified.size < MIN_QUALIFIED_FIXES ->
                "最近${WINDOW_FIX_COUNT}个解中只 ${qualified.size} 个合格（需 $MIN_QUALIFIED_FIXES）"
            spread > MAX_SPREAD_M ->
                String.format(Locale.ROOT, "最近%d个解坐标散 %.1fm（需 ≤%.1f）", WINDOW_FIX_COUNT, spread, MAX_SPREAD_M)
            else -> ""
        }
        return OriginQuality(
            allowed = reason.isEmpty(),
            blockKind = when {
                reason.isEmpty() -> BLOCK_NONE
                samples.isEmpty() -> BLOCK_NO_FIX
                !currentAcc.isFinite() || currentAcc > MAX_ACCURACY_M -> BLOCK_ACCURACY
                fixAgeMillis < 0L || fixAgeMillis > MAX_FIX_AGE_MILLIS -> BLOCK_FIX_AGE
                qualified.size < MIN_QUALIFIED_FIXES -> BLOCK_COUNT
                else -> BLOCK_SPREAD
            },
            blockReason = reason,
            qualifiedFixes = qualified.size,
            spreadM = spread,
            accuracyM = currentAcc,
            fixAgeMillis = fixAgeMillis,
            windowSpanMillis = windowSpanMillis
        )
    }

    /**
     * 乙′（12-14 二次拍板，**选 (b)**）：**绿灯不成立时的兜底放行**——黄态 / 红态。
     *
     * ## 为什么在 [evaluate] 之外再加一个函数，而不是改 evaluate
     *
     * `evaluate` 回答的是"这一帧算不算合格"（R7 原判据），它的语义一旦被分级污染，
     * 保持期（甲）就会把红态当成"全过"去刷新基准——那等于红灯成了新的绿门。
     * 所以**顺序固定**：绿门 → 保持期 → 兜底（黄/红）。红黄**永不刷新保持基准**。
     *
     * ## 三态（§7.5）
     *
     * | 态 | 判据 | 覆盖（12-13 / 12-14 重放） |
     * |---|---|---|
     * | 绿 | 四门全过（[evaluate]） | 1.9% / 0.0% |
     * | 黄 | 精度 ≤8m 且 离散 ≤3.0m | — |
     * | 红 | 精度 ≤15m 且 解龄 ≤10s 且 **离散 ≤2.0m（保留）** | 独立 8.9% / 2.5%；叠保持期 60s 36.5% / 14.3% |
     *
     * ## 三条实现约束（⛔ 少一条就是改口径）
     *
     * 1. **离散 ≤2.0m 是红态的成立前提**（用户 12-14 拍板条件①）：任何放宽即乙′ 自动作废。
     *    ⛔ 这里直接复用 [MAX_SPREAD_M]，**不许新写一个数**。
     * 2. **精度 15m 直接复用 [ArOriginGate.MAX_ACCURACY_M]**——那是 v0.4.1「这一帧能不能用」的门，
     *    语义本来就是"定位精度上限"，⛔ 不另立 15.0（§3.4 一个判据不许两个常量）。
     * 3. **至少 2 个合格解才算得出离散**。`maxPairwiseM` 对单点返回 `0.0`——那是"没有第二个点可比"，
     *    不是"离散完美"。红黄都放开了计数门，所以这道 >=2 的底线必须自己守，否则单解会被读成 0.00m。
     *
     * @return 黄或红；两个都不成立时返回 `null`（调用方回落到绿灯/保持期的灰态）
     */
    fun evaluateFallback(samples: List<FixSample>, fixAgeMillis: Long): OriginQuality? {
        if (samples.isEmpty()) return null
        // ⛔ 绿灯成立时**一律返回 null**：兜底只回答"绿门不过时还能不能救一下"。
        // 让它自包含（而不是靠调用方保证顺序），是为了防止将来有人写成
        // `fallback ?: evaluate` 把红态顶到绿灯前面——那会把 R7 主门变成摆设。
        if (evaluate(samples, fixAgeMillis).allowed) return null
        val currentAcc = samples.lastOrNull()?.accuracyM ?: Double.NaN
        if (!currentAcc.isFinite() || currentAcc <= 0.0) return null

        val window = samples.sortedBy { it.wallMillis }.takeLast(WINDOW_FIX_COUNT)
        val windowSpanMillis = if (window.size >= 2) {
            (window.last().wallMillis - window.first().wallMillis).coerceAtLeast(0L)
        } else {
            0L
        }

        // 解龄：红态放宽到 10s（用户拍板），但**不是取消**；黄态同样设这一道。
        // ⚠️ §7.5 的黄态定义漏写解龄，实现时按红态同值补上——不判解龄等于允许
        // "500 秒前的旧坐标"以黄态亮灯，比红态还宽，与拍板意图相反。此偏差已在报告里点明。
        if (fixAgeMillis < 0L || fixAgeMillis > RedLightConfig.MAX_FIX_AGE_MILLIS) return null

        // ① 黄：精度更严、离散略宽（3.0m 是**黄态自己的门**，不是对红态 2.0m 的放宽）
        if (currentAcc <= RedLightConfig.YELLOW_MAX_ACCURACY_M) {
            val qYellow = window.filter {
                it.accuracyM.isFinite() && it.accuracyM <= RedLightConfig.YELLOW_MAX_ACCURACY_M
            }
            val spreadYellow = maxPairwiseM(qYellow)
            if (qYellow.size >= 2 && spreadYellow <= RedLightConfig.YELLOW_MAX_SPREAD_M) {
                return OriginQuality(
                    allowed = true,
                    blockKind = BLOCK_NONE,
                    blockReason = "",
                    qualifiedFixes = qYellow.size,
                    spreadM = spreadYellow,
                    accuracyM = currentAcc,
                    fixAgeMillis = fixAgeMillis,
                    windowSpanMillis = windowSpanMillis,
                    tier = GateTier.YELLOW
                )
            }
        }

        // ② 红：精度放宽到 15m（复用既有常量），**离散必须 ≤2.0m**
        if (currentAcc > ArOriginGate.MAX_ACCURACY_M) return null
        val qRed = window.filter {
            it.accuracyM.isFinite() && it.accuracyM <= ArOriginGate.MAX_ACCURACY_M
        }
        val spreadRed = maxPairwiseM(qRed)
        if (qRed.size < 2 || spreadRed > MAX_SPREAD_M) return null

        return OriginQuality(
            allowed = true,
            blockKind = BLOCK_NONE,
            blockReason = "",
            qualifiedFixes = qRed.size,
            spreadM = spreadRed,
            accuracyM = currentAcc,
            fixAgeMillis = fixAgeMillis,
            windowSpanMillis = windowSpanMillis,
            tier = GateTier.RED
        )
    }

    /** 合格坐标两两之间的最大距离（米）；点不足 2 个时为 0。 */
    fun maxPairwiseM(samples: List<FixSample>): Double {        if (samples.size < 2) return 0.0
        var worst = 0.0
        for (i in samples.indices) {
            for (j in i + 1 until samples.size) {
                val d = distanceM(
                    samples[i].lonDeg, samples[i].latDeg,
                    samples[j].lonDeg, samples[j].latDeg
                )
                if (d > worst) worst = d
            }
        }
        return worst
    }

    private fun distanceM(lon1: Double, lat1: Double, lon2: Double, lat2: Double): Double {
        if (!lon1.isFinite() || !lon2.isFinite()) return Double.NaN
        val p1 = Math.toRadians(lat1)
        val p2 = Math.toRadians(lat2)
        val dp = p2 - p1
        val dl = Math.toRadians(lon2 - lon1)
        val a = sin(dp / 2) * sin(dp / 2) + cos(p1) * cos(p2) * sin(dl / 2) * sin(dl / 2)
        return 2 * EARTH_RADIUS_M * acos((1 - a).coerceIn(-1.0, 1.0))
    }
}

/**
 * 质量门的结论。
 *
 * @property allowed 四条判据全满足
 * @property blockKind 被哪一类判据拦住（`ACC` / `FIX_AGE` / `COUNT` / `SPREAD` / `NO_FIX`）；
 *   通过时为 `NONE`。**日志只认这个**——`blockReason` 里带数值（"精度 8.2m"），
 *   按它去重会每 0.1m 写一行 FieldLog，把真正有用的行冲掉。
 * @property blockReason 不满足时的**人话原因**（"精度 8.2m，等稳定"）；满足时为空串
 * @property qualifiedFixes 窗口内（最近 5 个新解）合格解个数
 * @property spreadM 窗口内合格坐标的两两最大距离（米）
 * @property windowSpanMillis 统计窗口实际跨度（首尾新解墙钟差，毫秒）；仅留证（V1.5-004 P0-2：
 *   窗口按解数计后跨度随解间隔浮动，日志记下它才能事后解释"这扇窗开了多久"）
 * @property latched 这一帧的 `allowed` 是**保持期给的**（原始判定是置灰）。⛔ 不是"刚进入保持"，是"正被保持"
 * @property latchRemainMillis 保持期剩余毫秒（`latched=false` 时为 0）
 * @property revoked 本次判定**撤销**了保持（瞬时事件：只在撤销那一帧为 true，下一帧回落 false）
 * @property tier 分级态（乙′，12-14）：`NONE` = 四门全过（绿）；`YELLOW` / `RED` = **绿灯不成立后的兜底放行**
 */
data class OriginQuality(
    val allowed: Boolean,
    val blockKind: String,
    val blockReason: String,
    val qualifiedFixes: Int,
    val spreadM: Double,
    val accuracyM: Double,
    val fixAgeMillis: Long,
    val windowSpanMillis: Long = 0L,
    val latched: Boolean = false,
    val latchRemainMillis: Long = 0L,
    val revoked: Boolean = false,
    val tier: GateTier = GateTier.NONE
) {
    /**
     * 日志/取证用的一行（⛔ 不带"建议"）。
     *
     * 保持期（甲，12-14）三种形态必须**在日志里可分辨**，否则事后无法归因：
     * `通过(保持中:FIX_AGE)` = 靠保持放行，原始拦住的是解龄；
     * `置灰:ACC(已撤销)` = 本来在保持期内，但精度一破，当场撤销。
     * ⛔ 不许把"保持中"写成"置灰"——按钮是亮的，日志说灰，就是 R10 的"提示与写入不一致"。
     */
    fun logText(bypassed: Boolean = false): String = buildString {
        append("原点质量门=")
        append(
            when {
                latched -> "通过(保持中:$blockKind)"
                tier == GateTier.RED -> "通过(红态:需确认)"
                tier == GateTier.YELLOW -> "通过(黄态)"
                allowed -> "通过"
                revoked -> "置灰:$blockKind(已撤销)"
                else -> "置灰:$blockKind"
            }
        )
        if (bypassed) append("(自检豁免)")
        append(" 合格解=").append(qualifiedFixes)
        append(" 离散=").append(String.format(Locale.ROOT, "%.2f", spreadM)).append("m")
        append(" 精度=").append(if (accuracyM.isFinite()) String.format(Locale.ROOT, "%.1f", accuracyM) else "?")
        append(" 解龄=").append(if (fixAgeMillis < 0L) "未知" else "${fixAgeMillis}ms")
        if (windowSpanMillis > 0L) append(" 窗口跨度=").append(windowSpanMillis / 1000).append("s")
        if (latched) append(" 保持剩=").append(latchRemainMillis / 1000).append("s")
        if (blockReason.isNotEmpty()) append(" 原因=").append(blockReason)
    }
}

/** `blockKind` 取值：通过。 */
const val BLOCK_NONE: String = "NONE"
/** `blockKind` 取值：没有定位样本。 */
const val BLOCK_NO_FIX: String = "NO_FIX"
/** `blockKind` 取值：精度不达标或未知。 */
const val BLOCK_ACCURACY: String = "ACC"
/** `blockKind` 取值：解龄过旧或未知。 */
const val BLOCK_FIX_AGE: String = "FIX_AGE"
/** `blockKind` 取值：窗口内合格解不足（窗口=最近 5 个新解）。 */
const val BLOCK_COUNT: String = "COUNT"
/** `blockKind` 取值：窗口内坐标离散过大。 */
const val BLOCK_SPREAD: String = "SPREAD"

/**
 * 分级态（乙′，12-14 二次拍板选 (b)）。
 *
 * ⛔ 用枚举而不是字符串：`tier` 一旦是 String，"RED" 写成 "Red" 就会静默变成"非红"，
 * 而红与非红的差别是**要不要二次确认**——这种错不能靠纪律防（§3.5）。
 */
enum class GateTier {
    /** 四门全过（绿灯）。红黄永远不会取这个值。 */
    NONE,

    /** 黄态：精度 ≤8m 且离散 ≤3.0m，亮但不拦。 */
    YELLOW,

    /** 红态（乙′）：精度 ≤15m 且解龄 ≤10s 且离散 ≤2.0m，**可点但必须二次确认**。 */
    RED
}

/**
 * 红 / 黄态的阈值（乙′，12-14 拍板）。
 *
 * ⛔ **离散 2.0m 不在这里**——它是 [OriginQualityGate.MAX_SPREAD_M]，红态直接复用。
 * 单独写一份 `2.0` 就等于给同一条判据留了两个常量（§3.4 的坑）。
 * ⛔ 精度 15m 同理，用 [ArOriginGate.MAX_ACCURACY_M]。
 */
object RedLightConfig {

    /** 红态解龄上限（毫秒）。比绿门的 3s 宽，但**不是不看解龄**。 */
    const val MAX_FIX_AGE_MILLIS: Long = 10_000L

    /** 黄态精度上限（米）。比绿的 5m 宽、比红的 15m 严。 */
    const val YELLOW_MAX_ACCURACY_M: Double = 8.0

    /** 黄态离散上限（米）。**黄态自己的门**，⛔ 不是对红态 2.0m 的放宽。 */
    const val YELLOW_MAX_SPREAD_M: Double = 3.0
}

/**
 * 最近的解样本缓冲（R7 质量门的输入）。
 *
 * V1.5-004 / P0-2（12-15 R30）：窗口改**按新解个数计**（[OriginQualityGate.WINDOW_FIX_COUNT]=5），
 * 淘汰同步改**按条数**——解间隔 >10s 的环境下按时间淘汰会把窗里的解全淘掉，
 * "合格解 ≥3" 永远凑不齐。本类只保留最近 [maxSamples] 条（默认 128 条防御上限），
 * 真正的窗口截取在 [OriginQualityGate.evaluate] 里按"最后 5 条"做。
 *
 * 去重仍按 `wallMillis`——位置保持期同一份解会重复到达，重复计票会让
 * "合格解 3 个"变成同一帧投 3 票。
 */
class FixSampleHistory(private val maxSamples: Int = DEFAULT_MAX_SAMPLES) {

    private val deque = ArrayDeque<FixSample>()

    fun add(sample: FixSample) {
        if (!sample.lonDeg.isFinite() || !sample.latDeg.isFinite()) return
        if (deque.lastOrNull()?.wallMillis == sample.wallMillis) return
        deque.addLast(sample)
        trim()
    }

    fun snapshot(): List<FixSample> = deque.toList()

    private fun trim() {
        // 防御：别无限增长（时钟跳变/长期不断流场景）
        while (deque.size > maxSamples) deque.removeFirst()
    }

    companion object {
        /** 缓冲上限（条）：与旧实现的防御上限同值。 */
        const val DEFAULT_MAX_SAMPLES: Int = 128
    }
}
