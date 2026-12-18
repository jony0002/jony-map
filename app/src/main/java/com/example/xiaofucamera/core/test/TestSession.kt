package com.example.xiaofucamera.core.test

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * 一个测试段落里的**一帧证据**（v0.5.0）。
 *
 * 口径与 CSV 严格对齐：`raw*` 是 `lon_deg/lat_deg`，`final*` 是 `final_lon_deg/final_lat_deg`。
 * 判"画面钉住"要看 `final`（那是实际画上去的位置），判"芯片有没有出新解"要看
 * `fixTimeMillis`——两者混用会把"稳定器在工作"误判成"芯片在出解"。
 *
 * @property fixTimeMillis 该帧的 `Location.time`；用于判"这是一份新解"（相同 = 位置保持期）
 * @property frozen 稳定器判定冻结（`StabilizedPosition.frozen`）
 * @property thawHold P1 守卫正在冻结这一帧（本帧根本没进估计器）
 * @property thawJumpM 守卫本帧的跳变量（米）；`NaN` = 本帧没有跳变事件
 * @property ringVisible 图斑环本帧是否在画面里（⑦ 出锥的唯一判据）
 */
data class TestFrame(
    val wallMillis: Long,
    val fixTimeMillis: Long,
    val rawLonDeg: Double,
    val rawLatDeg: Double,
    val finalLonDeg: Double,
    val finalLatDeg: Double,
    val accuracyM: Double = Double.NaN,
    val speedMps: Double = Double.NaN,
    val gateState: String = "",
    val frozen: Boolean = false,
    val thawHold: Boolean = false,
    val thawJumpM: Double = Double.NaN,
    val fixAgeMillis: Long = -1L,
    val locStatus: String = "",
    val originStatus: String = "",
    val ringVisible: Boolean = true,
    val azimuthDeg: Double = Double.NaN
)

/** 段落里的**离散事件**（不是每秒都有的东西）。 */
sealed interface TestMark {
    val wallMillis: Long

    /**
     * 点了一次「原点」。
     *
     * @param accepted 是否设成功
     * @param rejectedBy 被拒时的门（`OriginRejection.name`）；成功时为空
     * @param originKept 被拒时**旧原点是否仍然生效**（R2，v0.5.7）。
     *   只要已有原点且本次被拒，它必然仍生效——但以前这条路**没有任何字段**，
     *   事后只能靠"原点还是旧的"去猜。⛔ 与 [accepted] 不矛盾：
     *   `accepted=false` 说的是"没有写入新原点"，`originKept=true` 说的是"旧的那个还在用"。
     * @param originKeptReason 沿用的原因（即拒因名），人读"位置没移动 → 沿用上次"
     */
    data class OriginTap(
        val accepted: Boolean,
        val rejectedBy: String,
        val thawJumpM: Double,
        val fixAgeMillis: Long,
        override val wallMillis: Long,
        val originKept: Boolean = false,
        val originKeptReason: String = "",
        /**
         * 这一次点击**本来会被哪条门拒**，但被 ⑥ 的豁免放行了（v0.6.0）。
         *
         * ⛔ 豁免不许静默：`accepted=true` 时如果这里非空，说明"证据里有一条本该拦下来的门
         * 被有意免掉了"。没有这一格，事后看到的只是一次干净的 PASS，
         * 读不出"⑥ 的通过率是靠豁免撑起来的"还是"本来就能过"。
         */
        val wouldHaveRejectedBy: String = "",
        /** 这一次点击是**重设**（覆盖已有原点）而不是首次设定（v0.6.0 / R9）。 */
        val originReset: Boolean = false,
        /**
         * 重设的由头：`manual`（人主动点「重设原点」）/ `ageHint`（沿用过久被提示后重设）。
         *
         * v0.6.0 只有 `manual` 会真的出现——`ageHint` 属 R7b 观察项，提示还没上，
         * 但字段先留好：等那条提示上线时，历史数据里"为什么重设"不会混成一种。
         */
        val originResetReason: String = ""
    ) : TestMark

    /** P1 守卫进入冻结（`解冻跳变：距冻结解 x.xm`）。 */
    data class ThawEntered(val jumpM: Double, override val wallMillis: Long) : TestMark

    /** P1 守卫解除冻结。 */
    data class ThawReleased(
        val jumpM: Double,
        val heldMillis: Long,
        val reason: String,
        override val wallMillis: Long
    ) : TestMark

    /** 世界原点被换掉（重设成功）。 */
    data class OriginChanged(
        val lonDeg: Double,
        val latDeg: Double,
        override val wallMillis: Long
    ) : TestMark

    /** 覆盖确认弹窗出现。 */
    data class DialogShown(override val wallMillis: Long) : TestMark

    /** 弹窗上的选择：`true` = 重设，`false` = 取消。 */
    data class DialogAction(val confirmed: Boolean, override val wallMillis: Long) : TestMark

    /** 环的可见性发生切换（⑦ 出锥）。 */
    data class RingToggle(
        val visible: Boolean,
        val azimuthDeg: Double,
        override val wallMillis: Long
    ) : TestMark
}

/**
 * 段落的判定结果。
 *
 * @property headline 一句话结论（写日志、上卡片；**不带**"建议"），例如
 *   `⑧站定：final 1 个 / 路径 0.00m → 过`
 * @property evidence 证据字段（有序，写 FieldLog 时 `k=v` 平铺）
 */
data class TestVerdict(
    val status: TestStatus,
    val headline: String,
    val evidence: List<Pair<String, String>> = emptyList(),
    val frameCount: Int = 0
) {
    /** 落进 `test_result` 行的单行文本（`key=value` 空格分隔，便于 grep）。 */
    fun logText(testId: TestId): String = buildString {
        append("testId=").append(testId.code)
        append(" result=").append(status.name)
        append(" frames=").append(frameCount)
        evidence.forEach { (k, v) -> append(' ').append(k).append('=').append(v) }
        append(" headline=").append(headline.replace(' ', '_'))
    }
}

/**
 * 一个测试段落：累加帧与事件，段结束交给 [TestJudge] 当场判定。
 *
 * ## 为什么段边界由 app 自己掐
 *
 * 12-09 的判读全靠"用户说 15:53~15:55 是 D 回环"，可那段时间里既有走路也有 31 秒
 * 坐标冻结，事后切段切了四遍才对上。段边界一旦由人记，就必然有三类误差：
 * 起点晚了几秒（漏掉坏解）、终点早了几秒（闭合差少算）、中间被打断（切进别的动作）。
 *
 * 这里把 `startedAtMillis` 写死在按下「开始」那一刻，帧只在段内累加，
 * 段结束时立刻判定并落盘——**时间戳不再由人提供**。
 */
class TestSession(
    val id: TestId,
    val startedAtMillis: Long,
    /** 段的结束时刻；`null` = 仍在进行。 */
    var finishedAtMillis: Long? = null
) {

    private val frames = ArrayList<TestFrame>()
    private val marks = ArrayList<TestMark>()

    /** 段内帧数（面板实时显示）。 */
    val frameCount: Int get() = frames.size

    /** 段内事件数。 */
    val markCount: Int get() = marks.size

    /** 已跑时长（毫秒）。 */
    fun elapsedMillis(nowMillis: Long): Long =
        (finishedAtMillis ?: nowMillis) - startedAtMillis

    /** 段内是否一帧都没有（前置检查之外的兜底）。 */
    val isEmpty: Boolean get() = frames.isEmpty()

    fun onFrame(frame: TestFrame) {
        if (frame.wallMillis < startedAtMillis) return
        frames += frame
    }

    fun onMark(mark: TestMark) {
        if (mark.wallMillis < startedAtMillis) return
        marks += mark
    }

    /** 当场判定（不修改状态；重复调用结果稳定）。 */
    fun evaluate(): TestVerdict =
        TestJudge.evaluate(id, frames.toList(), marks.toList(), startedAtMillis)

    /** 段内快照（引导页实时指标用）。 */
    fun snapshot(): TestSnapshot = TestSnapshot(
        id = id,
        frames = frames.toList(),
        marks = marks.toList()
    )
}

/** 引导页实时指标（每帧重算，只取需要的几个数）。 */
data class TestSnapshot(
    val id: TestId,
    val frames: List<TestFrame>,
    val marks: List<TestMark>
) {
    val pathM: Double get() = TestJudge.pathLengthM(frames)
    val uniqueFinal: Int get() = TestJudge.uniqueFinalCount(frames)
    val fixCount: Int get() = TestJudge.fixCount(frames)
    val frozenFrames: Int get() = frames.count { it.frozen || it.thawHold }
    val maxFixAgeMillis: Long get() = frames.maxOfOrNull { it.fixAgeMillis } ?: 0L
    val taps: List<TestMark.OriginTap> get() = marks.filterIsInstance<TestMark.OriginTap>()

    /**
     * 段内**帧跨度**（秒）：引导条"已走 xx 秒"用它，与 `evaluateArc` 的口径同源。
     *
     * ⛔ 不能用"此刻 − 段起点"：停摆时墙钟照走、帧不来，那个数会虚涨，
     * 现场看着"已走 40 秒"点结束，判定却按 20 秒算 —— 两个数必须同一个来源。
     */
    val spanSec: Double get() =
        if (frames.size >= 2) (frames.last().wallMillis - frames.first().wallMillis) / 1000.0 else 0.0
}

/**
 * 环可见性切换的**逐帧采样器**（v0.5.5 / R6）。
 *
 * ## 为什么不能再用 `LaunchedEffect(isVisible)`
 *
 * 12-10 16:58 段的实测形态是"`toggles=2`，但两条都是**出现**"：判据要
 * `any{!visible}`，于是判不过——可现场那个人明明转了身。
 *
 * 病根有两处，都在这一个 effect 上：
 * 1. **第一次观察被当成了一次切换**。`lastRingVisible` 初值是 null，段内第一次
 *    采样无论真假都会记一条 `RingToggle` —— 段一开头就先垫了一条假的；
 * 2. **中途状态被合帧吞掉**。effect 以 `isVisible` 为 key，Compose 在同一帧内
 *    只保留最终值：`出现 → 出锥 → 出现` 若挤在一次重组里，就只剩最后那个"出现"。
 *
 * ## 现在的口径
 *
 * - **逐帧观察**（同 `TestFrame` 一路 1Hz 采样），不是"状态一变才跑一次"；
 * - **首次观察只建基线**，不算切换；
 * - 每个**变化**都发一条，不做合并、不做去抖——出锥是瞬时事件，合并一次就没了。
 */
class RingVisibilityTrace(private val onToggle: (visible: Boolean, azimuthDeg: Double, wallMillis: Long) -> Unit) {

    private var last: Boolean? = null

    /** 观察一帧；返回本帧是否产生了**新**的切换（首次观察返回 false）。 */
    fun observe(visible: Boolean, azimuthDeg: Double, wallMillis: Long): Boolean {
        val prev = last
        if (prev == visible) return false
        last = visible
        if (prev == null) return false // 基线不算切换
        onToggle(visible, azimuthDeg, wallMillis)
        return true
    }
}

/**
 * 判据引擎（纯 JVM，无 Android 依赖）。
 *
 * ## 只做初筛，不当终审
 *
 * 手机上的"过"= 当场可以划掉这一项；"不过"与"证据不足"都要回传 CSV 复核：
 * 手机只看到 `final` 与门控事件，看不到"那一帧图斑画在屏幕哪一块"，
 * 也看不到跨天的缓存状态。所以结论一律带证据，人能推翻它。
 */
object TestJudge {

    private const val EARTH_RADIUS_M = 6_371_000.0

    /** 坐标"同一个点"的容差（度，≈11cm）：与 v0.5.0 起的判同阈值同口径。 */
    private const val SAME_POINT_DEG = 1e-6

    fun evaluate(
        id: TestId,
        frames: List<TestFrame>,
        marks: List<TestMark>,
        startedAtMillis: Long
    ): TestVerdict = when (id) {
        TestId.FINGERPRINT -> evaluateFingerprint(frames, marks)
        TestId.FIX_AGE -> evaluateFixAge(frames, marks)
        TestId.THAW_WINDOW -> evaluateThawWindow(frames, marks)
        TestId.STAND_STILL -> evaluateStandStill(frames)
        TestId.WALK -> evaluateWalk(frames)
        TestId.RESET_ORIGIN -> evaluateResetOrigin(frames, marks)
        TestId.LOG_ROW -> evaluateLogRow(frames)
        TestId.LOOP -> evaluateLoop(frames, startedAtMillis)
        TestId.ARC -> evaluateArc(frames)
        TestId.LOOK_AROUND -> evaluateLookAround(frames)
        TestId.OVERWRITE_DIALOG -> evaluateOverwriteDialog(marks)
        TestId.CONE_EXIT -> evaluateConeExit(marks)
        TestId.P1_CAPTURE -> evaluateP1(frames, marks)
    }

    // ---------------------------------------------------------------- ④ 指纹首拒

    /**
     * ④ 指纹首拒：第一次被拒、第二次成功。
     *
     * ⚠️ 12-09 实测的**真实形态**是"MOVING → 指纹 → MOVING → 成功"三次才成，
     * 所以判据只要求"最后一次成功 + 之前至少被拒过一次"，不钉死"第一次必须是指纹门"。
     * 钉死它会把一次合格的取证判成不过——那是判据错，不是现场错。
     */
    private fun evaluateFingerprint(
        frames: List<TestFrame>,
        marks: List<TestMark>
    ): TestVerdict {
        val taps = marks.filterIsInstance<TestMark.OriginTap>()
        val rejects = taps.count { !it.accepted }
        val accepts = taps.count { it.accepted }
        val firstRejected = taps.firstOrNull()?.accepted == false
        val evidence = listOf(
            "taps" to taps.size.toString(),
            "rejects" to rejects.toString(),
            "accepts" to accepts.toString(),
            "firstRejected" to firstRejected.toString(),
            "rejectSeq" to taps.joinToString(">") {
                if (it.accepted) "OK" else it.rejectedBy.ifEmpty { "?" }
            },
            "frames" to frames.size.toString()
        )
        return when {
            accepts == 0 && taps.isEmpty() -> TestVerdict(
                TestStatus.INSUFFICIENT, "④指纹首拒：一次都没点「原点」", evidence, frames.size
            )
            accepts == 0 -> TestVerdict(
                TestStatus.FAIL,
                "④指纹首拒：点了 ${taps.size} 次全部被拒（序列 ${evidence[4].second}）",
                evidence, frames.size
            )
            rejects == 0 -> TestVerdict(
                TestStatus.FAIL, "④指纹首拒：第一次点就成功，没拿到「被拒」的证据", evidence, frames.size
            )
            else -> TestVerdict(
                TestStatus.PASS,
                "④指纹首拒：${rejects} 拒 + ${accepts} 成（序列 ${evidence[4].second}）",
                evidence, frames.size
            )
        }
    }

    // ---------------------------------------------------------------- P3 解龄

    /**
     * P3 解龄硬门：解龄 >30 秒时点「原点」必须被 `FIX_TOO_OLD` 拒。
     *
     * 三种结论要分清（这是 12-09 的教训——`FIX_TOO_OLD=0` 被读成"判据坏了"，
     * 实际是那次压根没等到停摆）：
     * - 段内解龄**从未**超过 30 秒 → 证据不足（白等，不是不过）
     * - 解龄超了、但没点 → 证据不足
     * - 解龄超了、点了、没被 FIX_TOO_OLD 拒 → 不过（真缺陷）
     */
    private fun evaluateFixAge(
        frames: List<TestFrame>,
        marks: List<TestMark>
    ): TestVerdict {
        val maxAge = frames.maxOfOrNull { it.fixAgeMillis } ?: 0L
        val taps = marks.filterIsInstance<TestMark.OriginTap>()
        val tooOldRejects = taps.count { !it.accepted && it.rejectedBy == "FIX_TOO_OLD" }
        val evidence = listOf(
            "maxFixAgeMs" to maxAge.toString(),
            "taps" to taps.size.toString(),
            "fixTooOldRejects" to tooOldRejects.toString(),
            "rejectSeq" to taps.joinToString(">") {
                if (it.accepted) "OK" else it.rejectedBy.ifEmpty { "?" }
            }
        )
        val stallObserved = maxAge > TestCriteria.FIX_AGE_MIN_MS
        // ⚠️ `UNKNOWN_AGE = -1` 不能写成 "0s"：那会被现场读成"解很新"，
        // 而实际是"这一帧没带时间戳"（首帧 / 芯片没给 time）。
        val ageText = if (maxAge < 0L) "未知" else "${maxAge / 1000}s"
        return when {
            !stallObserved -> TestVerdict(
                TestStatus.INSUFFICIENT,
                "P3解龄：段内解龄最大 $ageText，没等到停摆" +
                    "（>${TestCriteria.FIX_AGE_MIN_MS / 1000}s）",
                evidence, frames.size
            )
            tooOldRejects > 0 -> TestVerdict(
                TestStatus.PASS,
                "P3解龄：解龄 $ageText 时点原点被 FIX_TOO_OLD 拒",
                evidence, frames.size
            )
            taps.isEmpty() -> TestVerdict(
                TestStatus.INSUFFICIENT,
                "P3解龄：解龄已到 $ageText，但一次「原点」都没点",
                evidence, frames.size
            )
            else -> TestVerdict(
                TestStatus.FAIL,
                "P3解龄：解龄 $ageText 时点了原点，却没被 FIX_TOO_OLD 拒",
                evidence, frames.size
            )
        }
    }

    // ---------------------------------------------------------------- ⑥ 解冻窗口

    /**
     * ⑥ 解冻窗口：解冻解除后 [TestCriteria.THAW_TAP_WITHIN_SEC] 秒内点「原点」，看首解有没有被拦。
     *
     * 判据两条同时成立：
     * 1. `点原点时刻 − 解冻解除时刻 ≤ 窗口`（v0.5.7 起 **5s**，原 3s 作废）；
     * 2. 该次点击面对的 `thawJumpM` **有值**且 ≤5m（"没跳"与"没拿到跳变量"是两回事，
     *    v0.5.3 起后者判证据不足，见下）。
     *
     * ## 反应时间算到哪一刻（v0.5.1，12-09 冒烟发现）
     *
     * **有原点时**点「原点」会先弹「重设世界原点？」确认框，门控判定发生在点「重设」之后。
     * 协议写的是"窗口内点**「原点」按钮**"（窗口宽度见 [TestCriteria.THAW_TAP_WITHIN_SEC]，
     * v0.5.7 起 5s）——所以：
     * - 反应时间 = 解冻解除 → **按钮按下那一刻**（有弹窗时取 `DialogShown` 的时刻）；
     * - 弹窗到确认之间的耗时单独记 `dialogLagMs`，**不并进反应时间**（那是 app 开销，
     *   不是人的反应；并进去等于拿弹窗速度惩罚用户）。
     *
     * ⛔ 若哪天去掉覆盖确认弹窗，`press` 分支自然退化成 `press == tap`，逐位等价。
     *
     * ⛔ **`none` 不等于合格**（v0.5.3 修）。12-10 10:00:42 判过一次假 PASS，evidence 是
     * `thawJumpM=none tapAccepted=false`：旧式 `!isFinite() || <= 5` 把"这一帧根本不在解冻
     * 校验窗口"读成了"跳变合格"。现在 `none` → **证据不足**（判定条件没造出来，重跑）。
     *
     * 判定分层（从上到下）：
     * 1. 点晚了（>窗口）→ **不过**：这是操作没做到，不是环境问题；
     * 2. **沿用**（`originKept=true` + `accepted=false`）→ **证据不足**：旧原点没换掉，
     *    "没写进新原点"不能被读成"验过了"（R2，v0.5.7）；
     * 3. `thawJumpM` 无值 → **证据不足**：点了，但这一帧没进解冻校验窗口（守卫早已解除 /
     *    没有可比对的冻结解）——窗口压根没打开，不能算验过；
     * 3. `thawJumpM` 超 5m 却被接受 → **不过**：守卫该拦没拦，这是真缺陷；
     * 4. `thawJumpM` 超 5m 被拒 → **证据不足**：这一趟解冻首解本身太坏，⑥ 的条件没造出来
     *    （守卫拦没拦是 P1 的事，不背在 ⑥ 上）；
     * 5. 窗口内、首解合格，但点击被**别的门**拒了（精度/速度/指纹）→ **证据不足**：
     *    ⑥ 要验的这条门没落下，环境不满足；
     * 6. 以上都不命中 → **过**。
     */
    private fun evaluateThawWindow(
        frames: List<TestFrame>,
        marks: List<TestMark>
    ): TestVerdict {
        val releases = marks.filterIsInstance<TestMark.ThawReleased>()
        val taps = marks.filterIsInstance<TestMark.OriginTap>()
        val dialogs = marks.filterIsInstance<TestMark.DialogShown>()
        val evidence = mutableListOf(
            "thawReleases" to releases.size.toString(),
            "taps" to taps.size.toString(),
            "thawJumps" to releases.joinToString("|") { fmt1(it.jumpM) }
        )
        if (taps.isEmpty()) {
            return TestVerdict(
                TestStatus.INSUFFICIENT, "⑥解冻窗口：一次「原点」都没点", evidence, frames.size
            )
        }
        if (releases.isEmpty()) {
            return TestVerdict(
                TestStatus.INSUFFICIENT,
                "⑥解冻窗口：段内没有发生过解冻（守卫没进入/解除），无法验窗口",
                evidence, frames.size
            )
        }
        // 取"点击之前最近的一次解冻解除"
        var best: Triple<TestMark.OriginTap, TestMark.ThawReleased, Double>? = null
        var bestDialogLagMs = 0L
        taps.forEach { tap ->
            releases.filter { it.wallMillis <= tap.wallMillis }.maxByOrNull { it.wallMillis }
                ?.let { rel ->
                    // 覆盖确认弹窗：取这段窗口内最后打开的那一个，它的时刻 = 用户按下「原点」
                    val press = dialogs
                        .filter { it.wallMillis in rel.wallMillis..tap.wallMillis }
                        .maxByOrNull { it.wallMillis }
                        ?.wallMillis ?: tap.wallMillis
                    val dt = (press - rel.wallMillis) / 1000.0
                    if (best == null || dt < best!!.third) {
                        best = Triple(tap, rel, dt)
                        bestDialogLagMs = tap.wallMillis - press
                    }
                }
        }
        val (tap, release, dtSec) = best ?: return TestVerdict(
            TestStatus.FAIL,
            "⑥解冻窗口：点原点发生在所有解冻之前（顺序不对）",
            evidence, frames.size
        )
        evidence += "tapAfterThawSec" to fmt1(dtSec)
        evidence += "dialogLagMs" to bestDialogLagMs.toString()
        evidence += "tapThawJumpM" to fmtMeters(tap.thawJumpM)
        evidence += "tapAccepted" to tap.accepted.toString()
        // R2（v0.5.7）：沿用 = 没写新原点、旧的那个还在用。⛔ 两种 PASS 必须可区分，
        // 不许静默地把"沿用"读成"设成功"。
        evidence += "originKept" to tap.originKept.toString()
        if (tap.originKept) evidence += "originKeptReason" to tap.originKeptReason
        // v0.6.0（R9）：重设 vs 首次设定必须可区分。"原点换了几次"原来只能靠人回忆，
        // 而这正是 R7b「沿用 955 秒」那类问题的事后取证缺口。
        evidence += "originReset" to tap.originReset.toString()
        if (tap.originReset) evidence += "originResetReason" to tap.originResetReason
        // v0.6.0（⑥ 豁免）：被有意免掉的那条门必须留在证据里，⛔ 豁免不许静默。
        if (tap.wouldHaveRejectedBy.isNotEmpty()) {
            evidence += "wouldHaveRejectedBy" to tap.wouldHaveRejectedBy
        }
        val inWindow = dtSec <= TestCriteria.THAW_TAP_WITHIN_SEC
        // ⛔ v0.5.3：`none`（非有限值）= 这一帧不在解冻校验窗口，**不是**"没跳所以合格"。
        val jumpKnown = tap.thawJumpM.isFinite()
        val jumpOk = jumpKnown && tap.thawJumpM <= TestCriteria.THAW_JUMP_MAX_M
        return when {
            // 1. 点晚了：操作没做到，判不过（12-09"点晚 16 秒等于没测"定的口径，未变）
            !inWindow -> TestVerdict(
                TestStatus.FAIL,
                "⑥解冻窗口：点原点在解冻后 ${fmt1(dtSec)}s（窗口 ${TestCriteria.THAW_TAP_WITHIN_SEC.toInt()}s）",
                evidence, frames.size
            )
            // 2. 沿用：这次点击没写新原点，旧原点保持 —— ⑥ 要验的是"新原点写没写进去"
            //    ⛔ 判证据不足而不是过：把"没动"读成"过了"就是静默发通行证。
            tap.originKept && !tap.accepted -> TestVerdict(
                TestStatus.INSUFFICIENT,
                "⑥解冻窗口：窗口内点了原点，但被 ${tap.rejectedBy} 拒、旧原点沿用" +
                    "（originKept=true，没写进新原点）→ 证据不足，重跑",
                evidence, frames.size
            )
            // 3. 没拿到跳变量：窗口压根没打开 → 证据不足，重跑
            !jumpKnown -> TestVerdict(
                TestStatus.INSUFFICIENT,
                "⑥解冻窗口：点了「原点」，但这一帧不在解冻校验窗口内（thawJumpM=none）" +
                    "→ 判定条件没造出来，重跑",
                evidence, frames.size
            )
            // 4. 首解超阈值却被接受 = 守卫漏拦，真缺陷
            !jumpOk && tap.accepted -> TestVerdict(
                TestStatus.FAIL,
                "⑥解冻窗口：首解距冻结解 ${fmt1(tap.thawJumpM)}m（>${TestCriteria.THAW_JUMP_MAX_M.toInt()}m）" +
                    "却被接受 —— 守卫该拦没拦",
                evidence, frames.size
            )
            // 5. 首解本身太坏被拒：这一趟条件不成立（拦没拦是 P1 的事），证据不足
            !jumpOk -> TestVerdict(
                TestStatus.INSUFFICIENT,
                "⑥解冻窗口：首解距冻结解 ${fmt1(tap.thawJumpM)}m（>${TestCriteria.THAW_JUMP_MAX_M.toInt()}m）" +
                    "，被 rejectedBy=${tap.rejectedBy} 拒了 → 这趟解冻首解太坏，重跑",
                evidence, frames.size
            )
            // 6. 首解合格但被别的门拒了：⑥ 这条门没落下，环境不满足
            !tap.accepted -> TestVerdict(
                TestStatus.INSUFFICIENT,
                "⑥解冻窗口：窗口内点原点、首解合格，但被 rejectedBy=${tap.rejectedBy} 拒了" +
                    "（不是解冻窗口这条门）→ 环境不满足，重跑",
                evidence, frames.size
            )
            else -> TestVerdict(
                TestStatus.PASS,
                "⑥解冻窗口：解冻后 ${fmt1(dtSec)}s 点原点" +
                    (if (bestDialogLagMs > 0) "（弹窗另耗 ${bestDialogLagMs}ms）" else "") +
                    // v0.6.0：豁免撑起来的 PASS 要说出来，否则"通过"这两个字会盖掉一条被免掉的门
                    if (tap.wouldHaveRejectedBy.isNotEmpty()) {
                        "（指纹门豁免 1 次：wouldHaveRejectedBy=${tap.wouldHaveRejectedBy}）"
                    } else {
                        ""
                    } +
                    "，thawJumpM=${fmtMeters(tap.thawJumpM)} → 过",
                evidence, frames.size
            )
        }
    }

    // ---------------------------------------------------------------- ⑧ 站定

    /**
     * ⑧ 站定纹丝不动：`final` 唯一值 ≤2、累计路径 <0.5m。
     *
     * 判据看 `final`（画面实际用的位置）而不是 `raw`：**raw 跳而 final 钉住正是
     * "守卫/稳定器在工作"的最佳证据**，反过来会把这套机制判成不合格。
     * raw 的抖动只作证据字段展示，不参与判定。
     */
    private fun evaluateStandStill(frames: List<TestFrame>): TestVerdict {
        if (frames.size < TestCriteria.MIN_FRAMES) {
            return TestVerdict(
                TestStatus.INSUFFICIENT,
                "⑧站定：只有 ${frames.size} 帧（下限 ${TestCriteria.MIN_FRAMES}）",
                emptyList(), frames.size
            )
        }
        val unique = uniqueFinalCount(frames)
        val path = pathLengthM(frames)
        val rawUnique = frames.map { round6(it.rawLonDeg) to round6(it.rawLatDeg) }.distinct().size
        val rawSpread = maxRawSpreadM(frames)
        val frozen = frames.count { it.frozen || it.thawHold }
        val evidence = listOf(
            "uniqueFinal" to unique.toString(),
            "pathM" to fmt2(path),
            "rawUnique" to rawUnique.toString(),
            "rawSpreadM" to fmt2(rawSpread),
            "frozenFrames" to frozen.toString(),
            "frames" to frames.size.toString()
        )
        val pass = unique <= TestCriteria.STAND_STILL_MAX_UNIQUE_FINAL &&
            path < TestCriteria.STAND_STILL_MAX_PATH_M
        val headline = if (pass) {
            "⑧站定：final ${unique} 个 / 路径 ${fmt2(path)}m → 过（raw 抖动 ${fmt2(rawSpread)}m）"
        } else {
            "⑧站定：final ${unique} 个 / 路径 ${fmt2(path)}m → 不过"
        }
        return TestVerdict(if (pass) TestStatus.PASS else TestStatus.FAIL, headline, evidence, frames.size)
    }

    // ---------------------------------------------------------------- ⑨ 走动

    /**
     * ⑨ 走动跟手：单步中位 1.5~4m、无 >10m 单步。
     *
     * 期望值口径：`speed × 定位间隔`。12-09 核对实测**定位间隔 ≈2 秒**（不是 1 秒），
     * 步行 1.4m/s → 期望 **2.8m**。按"1.4m/1s"判会把正常值当成跳变，这条注释就是口径。
     */
    private fun evaluateWalk(frames: List<TestFrame>): TestVerdict {
        val steps = stepDistancesM(frames)
        if (steps.size < TestCriteria.WALK_MIN_STEPS) {
            return TestVerdict(
                TestStatus.INSUFFICIENT,
                "⑨走动：只记到 ${steps.size} 步（下限 ${TestCriteria.WALK_MIN_STEPS}）",
                listOf("steps" to steps.size.toString()), frames.size
            )
        }
        val med = median(steps)
        val max = steps.maxOrNull() ?: 0.0
        val total = steps.sum()
        val evidence = listOf(
            "steps" to steps.size.toString(),
            "stepMedianM" to fmt2(med),
            "stepMaxM" to fmt2(max),
            "totalPathM" to fmt1(total),
            "frames" to frames.size.toString()
        )
        val pass = med in TestCriteria.WALK_STEP_MEDIAN_MIN_M..TestCriteria.WALK_STEP_MEDIAN_MAX_M &&
            max <= TestCriteria.WALK_MAX_STEP_M
        val headline = if (pass) {
            "⑨走动：${steps.size} 步 / 中位 ${fmt2(med)}m / 最大 ${fmt2(max)}m → 过"
        } else {
            "⑨走动：${steps.size} 步 / 中位 ${fmt2(med)}m / 最大 ${fmt2(max)}m → 不过"
        }
        return TestVerdict(if (pass) TestStatus.PASS else TestStatus.FAIL, headline, evidence, frames.size)
    }

    // ---------------------------------------------------------------- ⑩ 重设重排

    /**
     * ⑩ 重设整体重排：原点变更 1 次，且变更后首帧 `final` 与 `raw` 重合（残差归零）。
     *
     * 为什么"重合"是判据：重设 = 换世界系，估计器 `reset()` 后第一帧必须直接采纳
     * 原始测量（没有任何历史修正量），否则说明旧世界的偏差向量被带进了新世界。
     */
    private fun evaluateResetOrigin(
        frames: List<TestFrame>,
        marks: List<TestMark>
    ): TestVerdict {
        val changes = marks.filterIsInstance<TestMark.OriginChanged>()
        if (changes.isEmpty()) {
            return TestVerdict(
                TestStatus.INSUFFICIENT,
                "⑩重设：段内没有发生过原点重设",
                emptyList(), frames.size
            )
        }
        val change = changes.last()
        val after = frames.firstOrNull { it.wallMillis >= change.wallMillis }
        if (after == null) {
            return TestVerdict(
                TestStatus.INSUFFICIENT,
                "⑩重设：重设之后没有采到帧（可能马上退出了 AR 页）",
                listOf("changes" to changes.size.toString()), frames.size
            )
        }
        val gap = distanceM(after.rawLonDeg, after.rawLatDeg, after.finalLonDeg, after.finalLatDeg)
        val evidence = listOf(
            "changes" to changes.size.toString(),
            "firstFrameRawFinalM" to fmt2(gap),
            "gateAfter" to after.gateState,
            "originStatusAfter" to after.originStatus
        )
        val pass = changes.size == 1 && gap < 1.0
        val headline = if (pass) {
            "⑩重设：原点换了 1 次，首帧 final 距 raw ${fmt2(gap)}m → 过"
        } else {
            "⑩重设：换了 ${changes.size} 次，首帧 final 距 raw ${fmt2(gap)}m → 不过"
        }
        return TestVerdict(if (pass) TestStatus.PASS else TestStatus.FAIL, headline, evidence, frames.size)
    }

    // ---------------------------------------------------------------- ⑪ 整行日志

    /**
     * ⑪ 世界系整行：段内 ≥5 帧且状态两列无空值。
     *
     * 这一项**只是初筛**：真正的"整行"要回传 CSV 看 33 列是否全有值、
     * 末两列是否逐秒可回放。手机只知道"这两列当下非空"。
     */
    private fun evaluateLogRow(frames: List<TestFrame>): TestVerdict {
        if (frames.size < TestCriteria.MIN_FRAMES) {
            return TestVerdict(
                TestStatus.INSUFFICIENT,
                "⑪整行：只有 ${frames.size} 帧（下限 ${TestCriteria.MIN_FRAMES}）",
                emptyList(), frames.size
            )
        }
        val emptyOrigin = frames.count { it.originStatus.isBlank() }
        val emptyLoc = frames.count { it.locStatus.isBlank() }
        val evidence = listOf(
            "frames" to frames.size.toString(),
            "emptyOriginStatus" to emptyOrigin.toString(),
            "emptyLocStatus" to emptyLoc.toString()
        )
        val pass = emptyOrigin == 0 && emptyLoc == 0
        val headline = if (pass) {
            "⑪整行：${frames.size} 帧，状态两列无空值 → 初筛过（终审看 CSV）"
        } else {
            "⑪整行：origin 空 $emptyOrigin 帧 / loc 空 $emptyLoc 帧 → 不过"
        }
        return TestVerdict(if (pass) TestStatus.PASS else TestStatus.FAIL, headline, evidence, frames.size)
    }

    // ---------------------------------------------------------------- D 回环

    /**
     * D 回环：首 10 秒与尾 10 秒的"站定中位数"相差 ≤1m。
     *
     * 用**中位数**而不是首尾单帧：单帧会吃到一颗坏解（12-09 的闭合差 57.2m 就是这么来的，
     * 起点那一帧本身是坏的）。中位数对 1~2 颗坏解不敏感，10 秒窗口约 10 帧。
     *
     * 途中出现 >15m 单步 → 判不过：那段轨迹里混了垃圾解，
     * 闭合差算出来是多少都没有意义（要先重测，不是先解释）。
     */
    private fun evaluateLoop(frames: List<TestFrame>, startedAtMillis: Long): TestVerdict {
        val durationSec = frames.lastOrNull()?.let {
            (it.wallMillis - startedAtMillis) / 1000.0
        } ?: 0.0
        if (frames.size < TestCriteria.MIN_FRAMES || durationSec < TestCriteria.LOOP_MIN_DURATION_SEC) {
            return TestVerdict(
                TestStatus.INSUFFICIENT,
                "D回环：${frames.size} 帧 / ${fmt1(durationSec)}s（下限 ${TestCriteria.LOOP_MIN_DURATION_SEC.toInt()}s）",
                emptyList(), frames.size
            )
        }
        val windowMs = (TestCriteria.LOOP_ANCHOR_WINDOW_SEC * 1000).toLong()
        val head = frames.filter { it.wallMillis <= startedAtMillis + windowMs }
        val tail = frames.filter { it.wallMillis >= frames.last().wallMillis - windowMs }
        if (head.size < 3 || tail.size < 3) {
            return TestVerdict(
                TestStatus.INSUFFICIENT,
                "D回环：首尾窗口帧数不足（head=${head.size} tail=${tail.size}）",
                emptyList(), frames.size
            )
        }
        val headLat = median(head.map { it.finalLatDeg })
        val headLon = median(head.map { it.finalLonDeg })
        val tailLat = median(tail.map { it.finalLatDeg })
        val tailLon = median(tail.map { it.finalLonDeg })
        val gap = distanceM(headLon, headLat, tailLon, tailLat)
        val steps = stepDistancesM(frames)
        val maxStep = steps.maxOrNull() ?: 0.0
        val path = steps.sum()
        val unique = uniqueFinalCount(frames)
        val evidence = listOf(
            "headMedian" to "${fmt7(headLon)},${fmt7(headLat)}",
            "tailMedian" to "${fmt7(tailLon)},${fmt7(tailLat)}",
            "closureM" to fmt2(gap),
            "pathM" to fmt1(path),
            "maxStepM" to fmt2(maxStep),
            "uniqueFinal" to unique.toString(),
            "durationSec" to fmt1(durationSec),
            "frames" to frames.size.toString()
        )
        return when {
            // ⛔ 前置必须在 maxStep / 闭合差之前：12-10 16:34:39 那次"刚开始走就点结束"，
            // 坐标 19 秒逐位不变 → 闭合差 0.000 必然判过。没有位移，闭合差这个数就没有含义，
            // 先把它判成"证据不足"，别让后面两个分支去解释一个空轨迹。
            path < TestCriteria.LOOP_MIN_PATH_M -> TestVerdict(
                TestStatus.INSUFFICIENT,
                "D回环：位移不足，判定无效——不是没通过，是没走成圈" +
                    "（路径 ${fmt1(path)}m / 需 ≥${TestCriteria.LOOP_MIN_PATH_M.toInt()}m、" +
                    "${unique} 个唯一坐标 / ${frames.size} 帧）",
                evidence, frames.size
            )
            maxStep > TestCriteria.LOOP_MAX_STEP_M -> TestVerdict(
                TestStatus.FAIL,
                "D回环：途中出现 ${fmt1(maxStep)}m 单步（>${TestCriteria.LOOP_MAX_STEP_M.toInt()}m），轨迹含坏解",
                evidence, frames.size
            )
            gap <= TestCriteria.LOOP_MEDIAN_DIFF_MAX_M -> TestVerdict(
                TestStatus.PASS,
                "D回环：首尾中位差 ${fmt2(gap)}m（路径 ${fmt1(path)}m）→ 过",
                evidence, frames.size
            )
            else -> TestVerdict(
                TestStatus.FAIL,
                "D回环：首尾中位差 ${fmt2(gap)}m（上限 ${TestCriteria.LOOP_MEDIAN_DIFF_MAX_M}m）→ 不过",
                evidence, frames.size
            )
        }
    }

    // ---------------------------------------------------------------- E-1 弧线

    /**
     * E-1 小弧线：时长 ≥40s、路径 ≤15m、解数 ≥10、唯一坐标 ≥8、冻结帧 = 0。
     *
     * 五个数各自防一种"白跑"（三数为 12-10 裁定 R4）：
     * - 时长 <40s：没照脚本走完 → **证据不足**（不是不过）；
     * - 路径 >15m：走成了大回环（12-09 那次 83m，数据作废）；
     * - 解数 <10：时间太短，方位序列不足以判漂移（实测 ≈2s/解）；
     * - 唯一坐标 <8：**停摆凑数**——12-10 实测 23 个解只对应 3 个坐标（前 19 秒逐位不变），
     *   解数够但轨迹零信息量 → **证据不足**（换开阔处重跑）。
     *   注意 [TestSession.fixCount] 按 `Location.time` 去重，芯片冻住时 time 照变，
     *   所以"解数"这道门单独用会被骗，必须配唯一坐标；
     * - 冻结帧 >0：弧线段里画面被冻过，那一秒的方位读数不可用。
     */
    private fun evaluateArc(frames: List<TestFrame>): TestVerdict {
        val path = pathLengthM(frames)
        val fixes = fixCount(frames)
        val unique = uniqueFinalCount(frames)
        val frozen = frames.count { it.frozen || it.thawHold }
        val durationSec = if (frames.size >= 2) {
            (frames.last().wallMillis - frames.first().wallMillis) / 1000.0
        } else 0.0
        val evidence = listOf(
            "pathM" to fmt2(path),
            "fixes" to fixes.toString(),
            "uniqueFinal" to unique.toString(),
            "frozenFrames" to frozen.toString(),
            "durationSec" to fmt2(durationSec),
            "frames" to frames.size.toString()
        )
        if (frames.size < TestCriteria.MIN_FRAMES) {
            return TestVerdict(
                TestStatus.INSUFFICIENT,
                "E-1：只有 ${frames.size} 帧（下限 ${TestCriteria.MIN_FRAMES}）",
                evidence, frames.size
            )
        }
        if (durationSec < TestCriteria.ARC_MIN_DURATION_SEC) {
            return TestVerdict(
                TestStatus.INSUFFICIENT,
                "E-1：只走了 ${fmt1(durationSec)}s（需 ≥${TestCriteria.ARC_MIN_DURATION_SEC.toInt()}s）" +
                    "——没走完脚本，不是没通过",
                evidence, frames.size
            )
        }
        // ⛔ 顺序有讲究：先"够不够"，再"是不是凑数"，最后"达不达标"。
        // 解数不足是**明确的不达标**（FAIL，历来如此）；解数够但坐标不动是**凑数**（证据不足）。
        // 反过来排会把"9 个解"这种确定的不达标说成"证据不足"，等于给它留了重判的口子。
        if (fixes < TestCriteria.ARC_MIN_FIXES) {
            return TestVerdict(
                TestStatus.FAIL,
                "E-1：${fmt1(durationSec)}s 内只有 $fixes 个解（少于 ${TestCriteria.ARC_MIN_FIXES}）→ 不过",
                evidence, frames.size
            )
        }
        if (unique < TestCriteria.ARC_MIN_UNIQUE_FINAL) {
            return TestVerdict(
                TestStatus.INSUFFICIENT,
                "E-1：$fixes 个解只对应 $unique 个坐标（需 ≥${TestCriteria.ARC_MIN_UNIQUE_FINAL}）" +
                    "——芯片停摆凑数，换开阔处重跑",
                evidence, frames.size
            )
        }
        val pathOk = path <= TestCriteria.ARC_MAX_PATH_M
        val frozenOk = frozen <= TestCriteria.ARC_MAX_FROZEN_FRAMES
        val pass = pathOk && frozenOk
        val headline = if (pass) {
            "E-1：${fmt1(durationSec)}s / 路径 ${fmt2(path)}m / $fixes 解 / $unique 坐标 / 冻结 $frozen 帧 → 过"
        } else {
            buildString {
                append("E-1：路径 ").append(fmt2(path)).append("m")
                if (!pathOk) append("（超 ${TestCriteria.ARC_MAX_PATH_M.toInt()}m）")
                append(" / ").append(fixes).append(" 解")
                append(" / 冻结 ").append(frozen).append(" 帧")
                if (!frozenOk) append("（应为 0）")
                append(" → 不过")
            }
        }
        return TestVerdict(if (pass) TestStatus.PASS else TestStatus.FAIL, headline, evidence, frames.size)
    }

    // ---------------------------------------------------------------- E-2 环顾

    /**
     * E-2 原地环顾：方位唯一值 ≥30（1° 分箱）、final 唯一值 ≤3。
     *
     * 判"转身时画面有没有跟着漂"：方位走满一圈而 `final` 几乎不动，说明这套链路对
     * 朝向变化是解耦的。12-09 的 E-2 只在 15:57 做过 30 秒，当时确实纹丝不动。
     */
    private fun evaluateLookAround(frames: List<TestFrame>): TestVerdict {
        if (frames.size < TestCriteria.MIN_FRAMES) {
            return TestVerdict(
                TestStatus.INSUFFICIENT,
                "E-2：只有 ${frames.size} 帧（下限 ${TestCriteria.MIN_FRAMES}）",
                emptyList(), frames.size
            )
        }
        val azimuths = frames.map { it.azimuthDeg }.filter { it.isFinite() }
        val bins = azimuths.map { ((it % 360 + 360) % 360).roundToInt() % 360 }.distinct().size
        val unique = uniqueFinalCount(frames)
        val evidence = listOf(
            "azimuthBins" to bins.toString(),
            "uniqueFinal" to unique.toString(),
            "frames" to frames.size.toString()
        )
        val pass = bins >= 30 && unique <= 3
        val headline = if (pass) {
            "E-2：方位 ${bins} 档 / final ${unique} 个 → 过"
        } else {
            "E-2：方位 ${bins} 档（需 ≥30）/ final ${unique} 个（需 ≤3）→ 不过"
        }
        return TestVerdict(if (pass) TestStatus.PASS else TestStatus.FAIL, headline, evidence, frames.size)
    }

    // ---------------------------------------------------------------- ② 覆盖弹窗

    /** ② 覆盖弹窗：出现 ≥1 次，且「取消」与「重设」各一次（两个出口都要留证）。 */
    private fun evaluateOverwriteDialog(marks: List<TestMark>): TestVerdict {
        val shown = marks.count { it is TestMark.DialogShown }
        val actions = marks.filterIsInstance<TestMark.DialogAction>()
        val cancels = actions.count { !it.confirmed }
        val confirms = actions.count { it.confirmed }
        val evidence = listOf(
            "dialogShown" to shown.toString(),
            "cancels" to cancels.toString(),
            "confirms" to confirms.toString()
        )
        return when {
            shown == 0 -> TestVerdict(
                TestStatus.INSUFFICIENT, "②覆盖弹窗：段内弹窗一次都没出现（首次设原点不弹）", evidence, 0
            )
            cancels >= 1 && confirms >= 1 -> TestVerdict(
                TestStatus.PASS, "②覆盖弹窗：弹 ${shown} 次 / 取消 ${cancels} / 重设 ${confirms} → 过", evidence, 0
            )
            else -> TestVerdict(
                TestStatus.FAIL,
                "②覆盖弹窗：弹 ${shown} 次，但取消 ${cancels} / 重设 ${confirms}（两个出口都要各一次）",
                evidence, 0
            )
        }
    }

    // ---------------------------------------------------------------- ⑦ 出锥

    /**
     * ⑦ 出锥：环的可见性发生切换，且切换前后方位差 ≥30°。
     *
     * ⚠️ 这一项在 0.4.1 之前**完全没有证据**：`图斑渲染：段数=0` 只走 `android.util.Log.i`，
     * 不进 FieldLog，因此"出锥"这件事事后不可查。v0.5.0 起：可见性切换进 FieldLog，
     * 且本项由 app 自己算方位差——不再靠人回忆"我当时转了多少度"。
     */
    private fun evaluateConeExit(marks: List<TestMark>): TestVerdict {
        val toggles = marks.filterIsInstance<TestMark.RingToggle>()
        if (toggles.size < 2) {
            return TestVerdict(
                TestStatus.INSUFFICIENT,
                "⑦出锥：可见性只切换了 ${toggles.size} 次（需要转出去一次、再转回来一次）",
                listOf("toggles" to toggles.size.toString()), 0
            )
        }
        val first = toggles.first()
        val last = toggles.last()
        val delta = azimuthDeltaDeg(first.azimuthDeg, last.azimuthDeg)
        val evidence = listOf(
            "toggles" to toggles.size.toString(),
            "azimuthDeltaDeg" to fmt1(delta),
            "firstVisible" to first.visible.toString(),
            "lastVisible" to last.visible.toString()
        )
        val pass = delta >= 30.0 && toggles.any { it.visible } && toggles.any { !it.visible }
        val headline = if (pass) {
            "⑦出锥：可见性切换 ${toggles.size} 次、方位差 ${fmt1(delta)}° → 过"
        } else {
            "⑦出锥：切换 ${toggles.size} 次、方位差 ${fmt1(delta)}°（需 ≥30°）→ 不过"
        }
        return TestVerdict(if (pass) TestStatus.PASS else TestStatus.FAIL, headline, evidence, 0)
    }

    // ---------------------------------------------------------------- P1 取证

    /**
     * P1 解冻取证：守卫进入 ≥1 次，且每次进入后画面**没有跟着跳**。
     *
     * "没跟着跳"的量化：进入时刻之后的前 3 帧，`final` 相对进入前最后一帧的位移 <5m。
     * 这正是 12-09 漏掉的那两次（40.3m / 8.6m）会失败的地方。
     */
    private fun evaluateP1(
        frames: List<TestFrame>,
        marks: List<TestMark>
    ): TestVerdict {
        val enters = marks.filterIsInstance<TestMark.ThawEntered>()
        if (enters.isEmpty()) {
            return TestVerdict(
                TestStatus.INSUFFICIENT,
                "P1取证：段内守卫一次都没进入（没有停摆后的大跳变，等于没测）",
                emptyList(), frames.size
            )
        }
        val jumps = mutableListOf<String>()
        var worst = 0.0
        enters.forEach { enter ->
            val before = frames.lastOrNull { it.wallMillis <= enter.wallMillis }
            val after = frames.filter { it.wallMillis > enter.wallMillis }.take(3)
            jumps += fmt1(enter.jumpM)
            if (before != null && after.isNotEmpty()) {
                val d = after.maxOf {
                    distanceM(before.finalLonDeg, before.finalLatDeg, it.finalLonDeg, it.finalLatDeg)
                }
                if (d > worst) worst = d
            }
        }
        val evidence = listOf(
            "guardEnters" to enters.size.toString(),
            "enterJumpsM" to jumps.joinToString("|"),
            "maxScreenJumpM" to fmt2(worst),
            "frames" to frames.size.toString()
        )
        val pass = worst < TestCriteria.THAW_JUMP_MAX_M
        val headline = if (pass) {
            "P1取证：拦 ${enters.size} 次（${jumps.joinToString("/")}m），画面最大跳 ${fmt2(worst)}m → 过"
        } else {
            "P1取证：拦 ${enters.size} 次，但画面最大跳 ${fmt2(worst)}m（>${TestCriteria.THAW_JUMP_MAX_M.toInt()}m）→ 不过"
        }
        return TestVerdict(if (pass) TestStatus.PASS else TestStatus.FAIL, headline, evidence, frames.size)
    }

    // ---------------------------------------------------------------- 公共几何/统计

    /** 段内累计路径（米，按 `final` 逐帧累加）。 */
    fun pathLengthM(frames: List<TestFrame>): Double {
        if (frames.size < 2) return 0.0
        var sum = 0.0
        for (i in 1 until frames.size) {
            val a = frames[i - 1]
            val b = frames[i]
            sum += distanceM(a.finalLonDeg, a.finalLatDeg, b.finalLonDeg, b.finalLatDeg)
        }
        return sum
    }

    /** `final` 唯一坐标数（1e-6 容差聚簇，≈11cm）。 */
    fun uniqueFinalCount(frames: List<TestFrame>): Int =
        frames.map { round6(it.finalLonDeg) to round6(it.finalLatDeg) }.distinct().size

    /**
     * 解数：不同的 `Location.time` 个数。
     *
     * ⛔ 不能用 `final` 变化次数代替——稳定器冻结期 `final` 不变而芯片仍在出解，
     * 两者是"位置有没有动"与"有没有新解"两件事。
     */
    fun fixCount(frames: List<TestFrame>): Int =
        frames.map { it.fixTimeMillis }.filter { it > 0L }.distinct().size

    /** 单步距离（米）：相邻 `final` 位移 > [TestCriteria.WALK_MIN_STEP_RECORDED_M] 的那些。 */
    fun stepDistancesM(frames: List<TestFrame>): List<Double> {
        if (frames.size < 2) return emptyList()
        val out = ArrayList<Double>(frames.size)
        for (i in 1 until frames.size) {
            val a = frames[i - 1]
            val b = frames[i]
            val d = distanceM(a.finalLonDeg, a.finalLatDeg, b.finalLonDeg, b.finalLatDeg)
            if (d > TestCriteria.WALK_MIN_STEP_RECORDED_M) out += d
        }
        return out
    }

    /** 段内 raw 相对首帧的最大水平位移（米）：判"芯片在抖"用，不参与判定。 */
    private fun maxRawSpreadM(frames: List<TestFrame>): Double {
        val first = frames.firstOrNull() ?: return 0.0
        return frames.maxOfOrNull {
            distanceM(first.rawLonDeg, first.rawLatDeg, it.rawLonDeg, it.rawLatDeg)
        } ?: 0.0
    }

    /** 两点水平距离（米，等距圆柱近似，10km 内误差 <0.1%）。 */
    fun distanceM(lon1: Double, lat1: Double, lon2: Double, lat2: Double): Double {
        if (!lon1.isFinite() || !lat1.isFinite() || !lon2.isFinite() || !lat2.isFinite()) {
            return Double.NaN
        }
        val meanLat = Math.toRadians((lat1 + lat2) / 2.0)
        val dx = Math.toRadians(lon2 - lon1) * EARTH_RADIUS_M * Math.cos(meanLat)
        val dy = Math.toRadians(lat2 - lat1) * EARTH_RADIUS_M
        return hypot(dx, dy)
    }

    /** 方位差（度，取 -180~180 的绝对值）。 */
    private fun azimuthDeltaDeg(a: Double, b: Double): Double {
        if (!a.isFinite() || !b.isFinite()) return 0.0
        var d = b - a
        while (d > 180) d -= 360
        while (d < -180) d += 360
        return abs(d)
    }

    /** 中位数（偶数个取中间两个的平均）。 */
    fun median(values: List<Double>): Double {
        if (values.isEmpty()) return Double.NaN
        val sorted = values.sorted()
        val n = sorted.size
        return if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0
    }

    private fun round6(v: Double): Long = if (v.isFinite()) Math.round(v * 1e6) else Long.MIN_VALUE

    private fun fmt1(v: Double): String = if (v.isFinite()) String.format(java.util.Locale.ROOT, "%.1f", v) else "?"
    private fun fmt2(v: Double): String = if (v.isFinite()) String.format(java.util.Locale.ROOT, "%.2f", v) else "?"
    private fun fmt7(v: Double): String = if (v.isFinite()) String.format(java.util.Locale.ROOT, "%.7f", v) else ""
    private fun fmtMeters(v: Double): String = if (v.isFinite()) String.format(java.util.Locale.ROOT, "%.1f", v) else "none"
}
