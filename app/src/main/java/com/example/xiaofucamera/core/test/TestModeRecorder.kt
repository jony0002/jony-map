package com.example.xiaofucamera.core.test

import com.example.xiaofucamera.core.log.FieldLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * 外业自检的**运行时单例**（v0.5.0，临时脚手架）。
 *
 * ## 这是脚手架，不是产品功能
 *
 * 目的只有一个：让 ⑥ / E-1 / D 三项能跑通一遍实测，**测过即撤**。
 * 所以刻意不做的事：不持久化（重启即丢，结果看 FieldLog）、不做历史趋势、
 * 不接导出、不进设置页以外任何入口。撤除时删掉 `core/test/` 与
 * `presentation/screen/TestModePanel.kt`，再回滚 4 个接线点即可
 * （清单见 `docs/decisions.md` §1「TestMode 撤除清单」）。
 *
 * ## 为什么用单例而不是 ViewModel
 *
 * 数据源在 `ArSpotOverlay`（每帧的 raw/final/门控），消费方是覆盖在相机页上的
 * 引导层与设置页里的面板——**三者不在同一棵组合树里**，也没有共同的 ViewModel 宿主。
 * 单例是唯一不用改导航与依赖注入的设计。代价是不跟随生命周期：退出 app 即清空，
 * 这正好符合"跑一趟就丢"的用法。
 *
 * ## 判定不在这一层
 *
 * 本类只管"什么时候算一段、段里收到了什么"，判据在 [TestJudge]（纯 JVM，可单测）。
 * 这样现场觉得某一项判得不对时，改的是 `TestCriteria` 的数字，不是这里的流程。
 */
object TestModeRecorder {

    /** 面板/引导层看到的一切。 */
    data class State(
        /** 本趟激活的板块；`null` = 什么都没测。 */
        val activeSection: TestSection? = null,
        /**
         * 面板里选中、还没开始的项。
         *
         * 为什么需要它：面板在**设置页**，而数据源在**相机页**。面板里直接 `start()`
         * 一定拿不到帧（前置检查必失败）。所以选中只登记，回相机页由引导条带着帧再开始。
         */
        val pending: TestId? = null,
        /** 正在跑的测试项；`null` = 没有段落在进行。 */
        val running: TestId? = null,
        /** 引导页第几步（0 基）。 */
        val stepIndex: Int = 0,
        /** 该步大字倒计时剩余秒数；0 = 不倒计时/已到点。 */
        val countdownLeft: Int = 0,
        /** 倒计时已到点、可以点「结束并判定」。 */
        val readyToFinish: Boolean = false,
        /**
         * 解冻信号的剩余秒数（v0.5.7 / R1）。
         *
         * `> 0` = 刚刚解冻、正在喊人点原点（大字 + 振动 + 短提示音）。
         * ⛔ 它与 [countdownLeft] 都从**守卫解除那一刻**起算，不是从"点下一步"起算——
         * 12-10 取证：引导条倒计时原本从点「下一步」开始，与真实解冻时刻完全脱钩，
         * 人看着"还剩 3 秒"时其实解冻已经过去 8 秒。
         */
        val thawSignalLeftSec: Int = 0,
        /** 每项最近一次结果（内存，重启即丢）。 */
        val verdicts: Map<TestId, TestVerdict> = emptyMap(),
        /** 引导层实时指标。 */
        val snapshot: TestSnapshot? = null,
        /** 开始被拒的原因（前置检查/图斑缺失）；空 = 没有阻碍。 */
        val blockReason: String = ""
    ) {
        /** 某项的状态：正在跑 = RUNNING；有结果 = 那个结果；否则未测。 */
        fun statusOf(id: TestId): TestStatus = when {
            running == id -> TestStatus.RUNNING
            else -> verdicts[id]?.status ?: TestStatus.NOT_RUN
        }

        /** 当前步骤的倒计时是否在走。 */
        val countingDown: Boolean get() = countdownLeft > 0
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private var session: TestSession? = null

    /**
     * ⑥ 段内的指纹门一次性豁免（v0.6.0，12-10 裁定 ⑥ 候选 ②）。
     *
     * 额度**按段**复位：`select` / `start` / `finish` / `abort` 都清一次。
     * 判据与理由见 [ThawFingerprintExemption]。
     */
    private val thawFingerprintExemption = ThawFingerprintExemption()

    /**
     * 上一次记帧的墙钟毫秒（限频用）。
     *
     * ## 为什么限频按**墙钟**而不是按 `Location.time`
     *
     * 第一版按 `fixTime` 去重，结果现场跑出 `frames=0`：芯片停摆时 `Location.time` 一直
     * 不变，第一帧在段落开始**之前**就被记过（session 还是 null，直接丢了），
     * 之后同一个 time 又被去重掉——整段一帧都没进来。而"停摆"恰恰是 P3 / P1 要测的场景。
     *
     * 正确的切法是两个概念分开：
     * - **帧序列**按墙钟 1Hz 采样（这里限频），代表"现场每秒看到什么"；
     * - **解数**按 `fixTime` 去重（[TestJudge.fixCount]），代表"芯片出了几份新解"。
     */
    private var lastFrameWallMillis = 0L

    /**
     * CSV 打标回调（由 `ArSpotOverlay` 注册：往 `note`/`session` 两列写一行）。
     *
     * 为什么不直接依赖 `ArSyncLogger`：那个对象持有文件句柄与 1Hz 节流，
     * 属于渲染层；让 core/test 反过来依赖它会把脚手架焊进主链路，撤除时更难拆。
     */
    private var _csvMarker: ((note: String, session: String) -> Unit)? = null

    /** CSV 打标回调（只读视图；注册走 [attachCsvMarker]）。 */
    val csvMarker: ((note: String, session: String) -> Unit)? get() = _csvMarker

    /** 注册 CSV 打标回调（`ArSpotOverlay` 组合时注册，离开时传 `null` 注销）。 */
    fun attachCsvMarker(sink: ((note: String, session: String) -> Unit)?) {
        _csvMarker = sink
    }


    /**
     * 面板里选中一项（不开始，只登记）。
     *
     * 回相机页后引导条会带着真实帧再走 [start] 的前置检查——这正是
     * "面板选、相机测"两段式的原因：选的那一刻没有任何定位数据可判。
     */
    fun select(id: TestId) {
        thawFingerprintExemption.reset()
        _state.value = _state.value.copy(
            pending = id,
            activeSection = id.section,
            blockReason = "",
            stepIndex = 0,
            countdownLeft = 0,
            thawSignalLeftSec = 0,
            readyToFinish = false
        )
    }

    /** 放弃当前的 pending / 正在跑的段（引导条上的「×」）。 */
    fun dismiss() {
        if (session != null) {
            abort()
        } else {
            _state.value = _state.value.copy(pending = null, blockReason = "")
        }
    }


    /**
     * 开始一项测试（前置检查不通过则拒绝，并把原因写进 [State.blockReason]）。
     *
     * @param frame 当前帧（判"定位是否正常""环在不在"）；`null` = 还没有帧
     * @return 是否真的开始
     */
    fun start(id: TestId, frame: TestFrame?, nowMillis: Long = System.currentTimeMillis()): Boolean {
        val block = precheck(id, frame)
        if (block != null) {
            _state.value = _state.value.copy(blockReason = block)
            log("startBlocked testId=${id.code} reason=${block.replace(' ', '_')}")
            return false
        }
        val s = TestSession(id = id, startedAtMillis = nowMillis)
        session = s
        // 新的一段：⑥ 的指纹豁免额度重新给一次（每段仅一次）
        thawFingerprintExemption.reset()
        // 段起点重置限频：否则"开始"后第一秒可能因为上一段的最后一帧被吃掉
        lastFrameWallMillis = 0L
        _state.value = _state.value.copy(
            activeSection = id.section,
            pending = null,
            running = id,
            stepIndex = 0,
            countdownLeft = TestCatalog.steps(id).firstOrNull()?.countdownFrom ?: 0,
            readyToFinish = false,
            thawSignalLeftSec = 0,
            blockReason = "",
            snapshot = s.snapshot()
        )
        log("test_event=START testId=${id.code} section=${id.section.name} at=${iso(nowMillis)}")
        csvMarker?.invoke("TEST_START:${id.code}", id.code)
        return true
    }

    /** 喂一帧（由 AR 页每帧调用；本类内部按墙钟 1Hz 限频，调用方不必去重）。 */
    fun onFrame(frame: TestFrame) {
        val s = session ?: return
        if (frame.wallMillis - lastFrameWallMillis < FRAME_MIN_INTERVAL_MILLIS) return
        lastFrameWallMillis = frame.wallMillis
        s.onFrame(frame)
        _state.value = _state.value.copy(snapshot = s.snapshot())
    }

    /** 喂一个事件（点原点 / 守卫进出 / 弹窗 / 环可见性切换）。 */
    fun onMark(mark: TestMark) {
        val s = session ?: return
        s.onMark(mark)
        var st = _state.value.copy(snapshot = s.snapshot())
        // ---- R1（v0.5.7）：解冻解除 = 计时起点 ----
        //
        // 判定窗口是 `按下原点 − 解除`，所以倒计时**必须**从解除那一刻起跳。
        // 这一步同时把引导条推到"点原点"那一步 —— 现场不用再去翻是哪一步。
        if (mark is TestMark.ThawReleased && st.running == TestId.THAW_WINDOW) {
            val sec = TestCriteria.THAW_TAP_WITHIN_SEC.toInt()
            st = st.copy(
                stepIndex = TestCatalog.THAW_TAP_STEP_INDEX,
                countdownLeft = sec,
                thawSignalLeftSec = sec,
                readyToFinish = false
            )
        }
        _state.value = st
    }

    /** 解冻信号是不是该响了（振动 + 短提示音只在自检段里发，别在正常外业里乱叫）。 */
    fun shouldSignalThaw(): Boolean = when (_state.value.running) {
        TestId.THAW_WINDOW, TestId.P1_CAPTURE -> true
        else -> false
    }

    /** 倒计时走一秒；到点后置 `readyToFinish`（不自动跳步，避免把最后一步的数据截断）。 */
    fun tick() {
        val st = _state.value
        if (st.running == null) return
        if (st.countdownLeft > 0) {
            val left = st.countdownLeft - 1
            _state.value = st.copy(
                countdownLeft = left,
                readyToFinish = left == 0,
                thawSignalLeftSec = (st.thawSignalLeftSec - 1).coerceAtLeast(0)
            )
        }
    }

    /** 跳到下一步（点「下一步」或倒计时归零后由人推进）。 */
    fun nextStep() {
        val st = _state.value
        val id = st.running ?: return
        val steps = TestCatalog.steps(id)
        val next = st.stepIndex + 1
        if (next >= steps.size) {
            _state.value = st.copy(readyToFinish = true, countdownLeft = 0)
            return
        }
        _state.value = st.copy(
            stepIndex = next,
            countdownLeft = steps[next].countdownFrom ?: 0,
            readyToFinish = false
        )
    }

    /** 结束并当场判定（写 `test_result`，面板立刻能看到结论）。 */
    fun finish(nowMillis: Long = System.currentTimeMillis()): TestVerdict? {
        val s = session ?: return null
        s.finishedAtMillis = nowMillis
        val verdict = s.evaluate()
        val updated = _state.value.verdicts.toMutableMap()
        updated[s.id] = verdict
        _state.value = _state.value.copy(
            running = null,
            readyToFinish = false,
            countdownLeft = 0,
            thawSignalLeftSec = 0,
            verdicts = updated,
            snapshot = s.snapshot()
        )
        log("test_event=END testId=${s.id.code} at=${iso(nowMillis)}")
        log("test_result ${verdict.logText(s.id)}")
        csvMarker?.invoke("TEST_RESULT:${s.id.code}:${verdict.status.name}", s.id.code)
        session = null
        thawFingerprintExemption.reset()
        return verdict
    }

    /** 中途放弃（不判定，只留痕——"这一段废了"本身是有效信息）。 */
    fun abort(nowMillis: Long = System.currentTimeMillis()) {
        val s = session ?: return
        log("test_event=ABORT testId=${s.id.code} frames=${s.frameCount} at=${iso(nowMillis)}")
        csvMarker?.invoke("TEST_ABORT:${s.id.code}", s.id.code)
        session = null
        thawFingerprintExemption.reset()
        _state.value = _state.value.copy(
            running = null, readyToFinish = false, countdownLeft = 0,
            thawSignalLeftSec = 0, snapshot = null
        )
    }

    /** 清空某一项的结果（重测时用）。 */
    fun clear(id: TestId) {
        val updated = _state.value.verdicts.toMutableMap()
        updated.remove(id)
        _state.value = _state.value.copy(verdicts = updated)
    }

    /** 退出面板时清空阻碍提示（不影响已有结果）。 */
    fun clearBlock() {
        _state.value = _state.value.copy(blockReason = "")
    }

    /** 当前测试项的步骤脚本（UI 直接读）。 */
    fun stepsOf(id: TestId): List<TestStep> = TestCatalog.steps(id)

    /**
     * R7 原点质量门是否**豁免**（v0.5.4）。
     *
     * P3（解龄）与 ⑥（解冻窗口）验的就是"在坏解/停摆上点原点会怎样"：
     * 质量门要求"解龄 ≤3s、近 10 秒 3 个合格解"，这两项**故意**不满足。
     * 门一灰，按钮点不动，这两项就永远测不了 —— 所以自检跑到这两项时放行，
     * 并把 `(自检豁免)` 写进 FieldLog，事后能区分"门没拦住"与"门被豁免"。
     *
     * ⛔ 只豁免这两项。D 回环 / E-1 必须照门走——那正是 R7 要修的流程。
     */
    fun originGateBypassed(): Boolean = originGateBypassedFor(_state.value.running)

    /** [originGateBypassed] 的纯函数版：UI 观察 state 后自己传 `running`。 */
    fun originGateBypassedFor(running: TestId?): Boolean = when (running) {
        TestId.FIX_AGE, TestId.THAW_WINDOW -> true
        else -> false
    }

    /**
     * ⑥ 窗口内这一次点击要不要**豁免指纹门**（v0.6.0）。
     *
     * 只读 `running` 与三条入参，判据在 [ThawFingerprintExemption]（纯 JVM，可单测）。
     * 真的豁免时写一行 FieldLog：`wouldHaveRejectedBy` 必须留痕，⛔ 豁免不许静默。
     *
     * @param rejection 主门链给出的拒因；只有 [com.example.xiaofucamera.core.ar.OriginRejection.FINGERPRINT_HOLD] 才可能被免
     * @param inThawWindow 当前是否在解冻后的校验窗口内（调用方传 `ThawCheck.active`）
     */
    fun tryConsumeThawFingerprintExemption(
        rejection: com.example.xiaofucamera.core.ar.OriginRejection?,
        inThawWindow: Boolean
    ): Boolean {
        val ok = thawFingerprintExemption.tryExempt(_state.value.running, rejection, inThawWindow)
        if (ok) {
            log(
                "test_event=THAW_FP_EXEMPT testId=${TestId.THAW_WINDOW.code}" +
                    " wouldHaveRejectedBy=${rejection?.name ?: "NONE"}"
            )
        }
        return ok
    }

    // ---------------------------------------------------------------- 前置检查（§E⑩）

    /**
     * 段落开始前的**唯一门槛**：从源头杜绝"带着停摆/坏解测出的脏数据"。
     *
     * 12-09 的 D 回环就是这么废掉的：起点那几帧本身就是坏解，走完一圈闭合差 57.2m，
     * 事后既不能证明"走偏了"，也不能证明"GPS 漂了"——**数据从第一帧就不可用**。
     *
     * ⚠️ 三项**故意要停摆**的测试不在门槛内（P3 解龄 / ⑥ 解冻窗口 / P1 取证）：
     * 它们验的就是停摆之后的行为，要求"定位正常"会让它们永远开始不了。
     */
    private fun precheck(id: TestId, frame: TestFrame?): String? {
        if (frame == null) return "还没有定位帧：先在相机页等定位"
        if (TestCatalog.requiresRing(id) && !frame.ringVisible) {
            return "画面里没有图斑环：先选一个图斑（且 AR 开关为开）"
        }
        if (!requiresHealthyFix(id)) return null
        if (frame.fixAgeMillis > 30_000L) return "定位停摆超过 30 秒：先到开阔处等新解"
        if (!frame.accuracyM.isFinite() || frame.accuracyM > TestCriteria.PRECONDITION_MAX_ACC_M) {
            return String.format(
                Locale.ROOT, "定位精度 %.0fm，需要 ≤%.0fm 才能开测",
                frame.accuracyM, TestCriteria.PRECONDITION_MAX_ACC_M
            )
        }
        return null
    }

    /** 这三项验的是停摆之后的行为，不能要求"定位正常"。 */
    private fun requiresHealthyFix(id: TestId): Boolean = when (id) {
        TestId.FIX_AGE, TestId.THAW_WINDOW, TestId.P1_CAPTURE -> false
        else -> true
    }

    private fun log(text: String) {
        FieldLog.write(TAG, text)
    }

    private fun iso(millis: Long): String =
        java.text.SimpleDateFormat("HH:mm:ss.SSS", Locale.ROOT).format(java.util.Date(millis))

    /** 日志 tag：与 `XC_*` 约定一致，采集时 `grep '\[XC_Test\]'` 一把捞全。 */
    const val TAG: String = "XC_Test"

    /** 段的帧采样间隔下限（毫秒）：900 而非 1000，避免 1Hz 采样因抖动被吃掉半帧。 */
    private const val FRAME_MIN_INTERVAL_MILLIS: Long = 900L
}
