package com.example.xiaofucamera.core.ar

import kotlin.math.abs

/**
 * 四元组指纹（v0.3.9，12-08 晚裁定「方案A」）。
 *
 * ## 它替的是谁：解龄检查（已判死，见 decisions.md §1）
 *
 * v0.3.8 的解龄检查看的是 `Location.time`：解比本进程还老 ⇒ 一定是上一进程缓存解。
 * 现场三天 `STALE_FIX` **0 次**，原因不是阈值定错，而是**观测量选错**——
 * 12-08 下午那批"坐标冻结型"缓存解**带着新时间戳**（15:06:36 那帧
 * `holdFrames=4 / fixAgeMs=128`，解龄只有 128 毫秒，看着比谁都新鲜）。
 * 时间戳是系统给的，我们控制不了它是否被重打；**坐标是我们唯一能自己验的东西**。
 *
 * 所以换一个不依赖时间戳的观测量：**连续 N 帧的解四个字段逐位全同**。
 * 真在出新的解，坐标/精度/速度不可能一帧不差地重复；
 * 一旦连续 3 帧全同，就说明"这一份解被反复端上来"。
 *
 * ## 为什么是四元组而不是只比坐标
 *
 * | 只比坐标 | 四元组 |
 * |---|---|
 * | 位置保持期坐标不变 → 命中 | 也命中 |
 * | 但 acc 从 30.00 变成 4.90（芯片重收敛）也命中 → 把**真的新解**误杀 | acc 一变即视为新解 → 不误杀 |
 *
 * acc 在现场是**离散档位**（30.00×559 / 4.90×156 / 4.70×133…），它与坐标同时逐位不变的
 * 概率远低于坐标单独不变。speed 同理（3 位小数口径）。四个一起全同，才敢说"没更新"。
 *
 * ## ⛔ 最大的坑：真静止会被误杀
 *
 * 站着不动 30 秒，芯片 `speed` 稳定输出 `0.000`、坐标也真的一动不动 → 四元组全同 →
 * 命中。**这与"缓存解被反复端上来"在数据上完全无法区分**，不是阈值问题。
 *
 * 12-08 晚裁定给出的解法是「**只拒首帧**」：
 * - 命中后**只拒绝一次**（第一次点「原点」），拒绝时提示"疑似位置未更新，请走动 1~2 米后重试"；
 * - 用户若走了 1~2 米，坐标变了 → 指纹复位，"已拒一次"的额度也复位，下次命中还能再拒一次；
 * - 用户若真的站着没动，**第二次点就放行**——原点落在他真实所在的位置，精度仍由
 *   精度门把关，日志照样写清。
 *
 * 代价是明确的：**"缓存解恰好被端上来时，用户连点两次就能设上"**。这是有意接受的，
 * 因为反向的代价（真静止的人永远设不上原点）现场更不可接受。
 *
 * ## 为什么不做解龄叠加（裁定原文）
 *
 * "四元组命中 **且** 解龄可见增长"听起来更严谨，但在**形态②**（坐标冻结 + speed 恒 0.000，
 * 15:07:36 那种 75 秒）下解龄**不增长**——缓存解每次被端上来都带新时间戳，
 * 叠加等于把这个判据彻底废掉。所以不叠加。
 *
 * ## 为什么只在设原点动作上启用（不进状态行）
 *
 * 本判据是**一次性**的：命中 → 拒一次 → 放行。而状态行由 1 秒定时器每秒重算，
 * 若它参与状态行，"只拒一次"的额度会被每秒的重算**吃掉**，用户永远看不到提示、
 * 却发现点下去被拒——这比 v0.3.6 那个"两个裁判"更难解释。
 *
 * 因此：`AppViewModel` 的**点击路径**传入真实 [FixFingerprintGate]，
 * **显示路径**传 [FixFingerprintGate.NONE]。状态行行为与 v0.3.8 逐位一致，
 * 点击时多一道一次的关 + 一句明确的指引。
 */
data class FixFingerprintGate(
    /** 已连续全同的帧数（含当前帧）；1 = 与上一帧不同。 */
    val sameFrames: Int = 0,
    /** 本轮全同期间是否**已经拒过一次**（只拒首帧的实现载体）。 */
    val alreadyRejected: Boolean = false,
    /**
     * 距上一次"真断点"过了几帧（v0.4.1，P4）。
     *
     * [lastBreak] 自 v0.4.1 起**保留到下一个真断点**（不再被后续的 `NONE` 覆盖），
     * 于是它可能已经是几百帧前的旧信息。本字段就是为了让"这条归因有多旧"可见：
     * `fingerprintBreak=acc fingerprintBreakAgo=412` 读作"412 帧前被精度抖动打断过"，
     * 而不是"这一轮是被 acc 打断的"。两个字段必须一起看。
     */
    val breakFramesAgo: Int = 0,
    /**
     * 最近一次"计数复位"是被哪一项打破的（v0.3.9，12-08 晚裁定 ⑥ 追加要求）。
     *
     * ## 为什么必须记这个
     *
     * 本判据的理论漏洞是：**acc 抖动会让计数复位**。芯片在位置保持期偶尔把 acc
     * 从 4.90 跳到 4.70 再跳回来（两者都是"同一份解"的表现），而四元组要求四项全同，
     * 于是计数永远到不了 3 —— 冻着却没被拦，且**从 `fingerprintFrames` 上看不出来**
     * （只看得到它是 1）。
     *
     * 加了这一项之后，日志里 `fingerprintFrames=1 fingerprintBreak=acc` 就把
     * "为什么没拦"直接指出来了：不是判据没生效，是被精度抖动打破了。
     * 顺着这个线索就能去查 acc 的抖动频率，再决定要不要把 acc 从指纹里摘出去。
     *
     * ## v0.4.1（P4）：保留到下一个真断点
     *
     * 原实现里"继续全同"会把本字段刷回 [FingerprintBreak.NONE]：09:14:22 那次
     * `frames=9 break=none` 的真断因其实在 09:14:14（speed 0.302→0.001），
     * 当场看不到，只能拿 CSV 反查。现在 `NONE` 只表示"**从来没有断过**"，
     * 断因一直留到下一次真断点；有多旧由 [breakFramesAgo] 交代。
     */
    val lastBreak: FingerprintBreak = FingerprintBreak.NONE
) {

    /** 是否已达"疑似位置未更新"门槛。 */
    val hit: Boolean get() = sameFrames >= REQUIRED_FRAMES

    /** 这一次点击要不要拒：命中 **且** 本轮还没拒过。 */
    val shouldReject: Boolean get() = hit && !alreadyRejected

    companion object {

        /**
         * 判定"位置未更新"所需的连续全同帧数。
         *
         * 3 帧的理由与 [PositionHoldTracker.REQUIRED_FRAMES] 同源：芯片正常节奏是
         * "新解一帧 + 重复一帧"交替，**真实走动时连续相同天然会到 2**。用 2 等于对所有人放行。
         * 3 帧才意味着重复超出了一帧交替的常态。
         */
        const val REQUIRED_FRAMES: Int = 3

        /** 未启用（显示路径 / 窗口内 / 无指纹输入）。 */
        val NONE: FixFingerprintGate = FixFingerprintGate()
    }
}

/**
 * 指纹计数被打破的原因（v0.3.9，日志字段 `fingerprintBreak`）。
 *
 * 存在的唯一目的是让"**冻着却没被指纹拦**"可归因：见 [FixFingerprintGate.lastBreak]。
 */
enum class FingerprintBreak(val label: String) {

    /**
     * **从来没有断过**（或输入刚 reset）——不是"这一帧没断"。
     *
     * v0.4.1（P4）起"继续全同"不再把本字段刷成 NONE：否则断因只能活一帧，
     * 现场看到的 `break=none` 到底是"没断过"还是"刚被别的东西断过一次"，无法区分。
     */
    NONE("none"),

    /** 坐标变了（人走了、或芯片重定位）。 */
    COORD("coord"),

    /** 只有精度变了 —— **理论上最危险的一种**：芯片报了同一份解，但 acc 档位抖了。 */
    ACCURACY("acc"),

    /** 只有速度变了（多普勒更新，坐标没动）。 */
    SPEED("speed"),

    /** 首帧（还没有上一帧可比）或输入被 reset。 */
    UNKNOWN("unknown")
}

/**
 * 四元组指纹的**输入跟踪器**（v0.3.9）。
 *
 * 只数"连续几帧全同"、"这一轮拒过没有"、"上一次是被哪一项打破的"，
 * 不做任何阈值判断（判断在 [FixFingerprintGate]）。
 *
 * ## 为什么由 1 秒定时器喂
 *
 * 与 [ColdStartGuard] / [PositionHoldTracker] 同一条教训：定位回调挂在
 * `LaunchedEffect(currentLocation)` 上，而 `StateFlow` 对**同一个解不重复发射**——
 * 芯片位置保持时连续几十帧逐位相同，回调被去重吞掉，计数器永远停在 1，
 * "连续 3 帧"永远不成立。定时器读"当前定位"是数据流无关的。
 *
 * 代价是"帧"的含义变成"1 秒定时器的连续读数 ≈ 秒"，与另两个跟踪器口径一致。
 */
class FixFingerprintTracker {

    private var lastLon = Double.NaN
    private var lastLat = Double.NaN
    private var lastAcc = Double.NaN
    private var lastSpeed: Double? = null
    private var hasLast = false

    private var same = 0
    private var rejected = false
    private var lastBreak = FingerprintBreak.UNKNOWN
    private var framesSinceBreak = 0

    /** 当前已连续全同的帧数（日志判读用）。 */
    val sameFrames: Int get() = same

    /** 距上一次真断点过了几帧（日志字段 `fingerprintBreakAgo`，v0.4.1）。 */
    val breakFramesAgo: Int get() = framesSinceBreak

    /** 生成给门控的快照。 */
    fun snapshot(): FixFingerprintGate = FixFingerprintGate(
        sameFrames = same,
        alreadyRejected = rejected,
        breakFramesAgo = framesSinceBreak,
        lastBreak = lastBreak
    )

    /**
     * 喂一帧（1 秒定时器调用）。
     *
     * @param accuracyM 该帧水平精度；`NaN`/非有限值按"未知"处理并 [reset]
     *   （未知不能参与"四元组全同"的判定，否则两个 NaN 会被当成相同）
     * @param speedMps 平台速度；`null` 参与比较（`null == null` 视为相同）
     */
    fun onFrame(lonDeg: Double, latDeg: Double, accuracyM: Double, speedMps: Double?) {
        if (!lonDeg.isFinite() || !latDeg.isFinite() || !accuracyM.isFinite()) {
            reset()
            return
        }
        val coordSame = hasLast &&
            abs(lonDeg - lastLon) <= PositionHoldTracker.SAME_POSITION_EPS_DEG &&
            abs(latDeg - lastLat) <= PositionHoldTracker.SAME_POSITION_EPS_DEG
        val accSame = hasLast && lastAcc == accuracyM
        val speedSame = hasLast && lastSpeed == speedMps
        val sameNow = coordSame && accSame && speedSame
        if (sameNow) {
            if (same < Int.MAX_VALUE) same++
            if (framesSinceBreak < Int.MAX_VALUE) framesSinceBreak++
            // ⛔ v0.4.1（P4）：这里**不再**写 `lastBreak = NONE`。
            // 断因要留到下一个真断点，否则只能活一帧——09:14:22 那次
            // `frames=9 break=none` 的真断因在 09:14:14（speed 0.302→0.001），
            // 现场读日志时已经看不到了，只能拿 CSV 反查。
        } else {
            // 指纹变化 = 这份解确实更新过（或第一次见）→ 重新计数，并**恢复"只拒首帧"的额度**
            same = 1
            rejected = false
            framesSinceBreak = 0
            // 分开判是为了让"冻着却没被拦"可归因：`fingerprintBreak=acc` 就说明
            // 判据没生效不是漏了，而是被精度档位抖动打破的（外业按此字段定位）。
            lastBreak = when {
                !hasLast -> FingerprintBreak.UNKNOWN
                !coordSame -> FingerprintBreak.COORD
                !accSame -> FingerprintBreak.ACCURACY
                else -> FingerprintBreak.SPEED
            }
        }
        lastLon = lonDeg
        lastLat = latDeg
        lastAcc = accuracyM
        lastSpeed = speedMps
        hasLast = true
    }

    /**
     * 记一次"已拒绝"：本轮全同期间不再重复拒。
     *
     * 只由**点击被拒**的路径调用（见 [FixFingerprintGate] 类注释"为什么只在设原点动作上启用"）。
     */
    fun markRejected() {
        rejected = true
    }

    /** 清空状态（清原点 / 换场地）。 */
    fun reset() {
        lastLon = Double.NaN
        lastLat = Double.NaN
        lastAcc = Double.NaN
        lastSpeed = null
        hasLast = false
        same = 0
        rejected = false
        lastBreak = FingerprintBreak.UNKNOWN
        framesSinceBreak = 0
    }
}
