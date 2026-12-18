package com.example.xiaofucamera.core.test

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⑥ 解冻信号与事件驱动倒计时的单测（v0.5.7 / R1）。
 *
 * ## 为什么要测"计时起点"
 *
 * 12-10 取证：旧倒计时从**点「下一步」**开始，与真实解冻时刻完全脱钩——
 * 现场看着"还剩 3 秒"，实际解冻已经过去 8 秒（C 段中位 5.5s）。
 * 判定用的是 `按下原点 − 解除`，所以引导条必须从同一个时刻起算，
 * 否则"看着够、判着不够"会一直互相打架。
 */
class TestModeRecorderTest {

    private fun frame(t: Long) = TestFrame(
        wallMillis = t,
        fixTimeMillis = t,
        rawLonDeg = 114.4849716,
        rawLatDeg = 29.6051258,
        finalLonDeg = 114.4849716,
        finalLatDeg = 29.6051258,
        accuracyM = 4.0,
        speedMps = 0.0,
        gateState = "正常",
        fixAgeMillis = 500L,
        ringVisible = true
    )

    private fun startThaw(): Boolean {
        TestModeRecorder.abort()
        TestModeRecorder.select(TestId.THAW_WINDOW)
        return TestModeRecorder.start(TestId.THAW_WINDOW, frame(1_000L), 1_000L)
    }

    @Test
    fun `解冻解除那一刻跳到点原点这一步并开始倒计时`() {
        assertTrue("⑥ 的前置检查不该拦（不要求精度，只要环在）", startThaw())
        TestModeRecorder.onMark(
            TestMark.ThawReleased(jumpM = 3.0, heldMillis = 8_000L, reason = "near", wallMillis = 2_000L)
        )
        val st = TestModeRecorder.state.value
        assertEquals("应当自动跳到「点原点」那一步", TestCatalog.THAW_TAP_STEP_INDEX, st.stepIndex)
        assertEquals(
            "倒计时从解除时刻起跳，长度 = 窗口",
            TestCriteria.THAW_TAP_WITHIN_SEC.toInt(), st.countdownLeft
        )
        assertEquals("大字信号同时开始计时", TestCriteria.THAW_TAP_WITHIN_SEC.toInt(), st.thawSignalLeftSec)

        TestModeRecorder.tick()
        val after = TestModeRecorder.state.value
        assertEquals("倒计时与大字必须同步递减", after.countdownLeft, after.thawSignalLeftSec)
        TestModeRecorder.abort()
    }

    @Test
    fun `解冻信号只在⑥与P1段里响`() {
        // 正常外业每 2 秒一次解冻，乱叫会变成噪音——所以只在自检段里发
        assertFalse("没有段在跑时不该响", TestModeRecorder.shouldSignalThaw())
        startThaw()
        assertTrue("⑥ 段里该响", TestModeRecorder.shouldSignalThaw())
        TestModeRecorder.abort()
        assertFalse("段结束就不响", TestModeRecorder.shouldSignalThaw())
    }

    @Test
    fun `点原点那一步就是引导条里写点原点的那一步`() {
        // ⛔ 下标与脚本顺序脱钩过一次就会"跳到别的一步还倒计时"，
        // 所以这里直接拿文案钉住它。
        val steps = TestCatalog.steps(TestId.THAW_WINDOW)
        val tapStep = steps[TestCatalog.THAW_TAP_STEP_INDEX]
        assertTrue("第 ${TestCatalog.THAW_TAP_STEP_INDEX + 1} 步应当是在讲点「原点」：${tapStep.instruction}",
            tapStep.instruction.contains("点「原点」"))
    }

    @Test
    fun `引导文案不得指导不存在的功能`() {
        // 12-10 查实：旧指令写"听到「解冻」提示音"，而全仓当时**没有任何提示音实现**。
        // 这条闸门拦两件事：① 指导不存在的功能；② markdown 星号被 Compose 原样显示。
        val all = TestId.values().flatMap { TestCatalog.steps(it) }
        val ghosts = all.filter {
            it.instruction.contains("听到") || it.instruction.contains("提示音")
        }
        assertTrue("文案点了不存在的功能：${ghosts.map { it.instruction }}", ghosts.isEmpty())
        val starred = all.filter { it.instruction.contains("**") }
        assertTrue("Compose 会把 ** 原样显示：${starred.map { it.instruction }}", starred.isEmpty())
    }
}
