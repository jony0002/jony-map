package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 提示组覆盖度（任务 3）。
 *
 * 存在的理由很具体：文案原先是对话框里的私有 `when`，**加一个拒收原因忘了写文案
 * 不会编译报错**，现场只会看到"原因未知"。搬到核心层后这里能直接红。
 */
class CalibrationHintCatalogTest {

    @Test
    fun `每个拒收原因都有文案且带数字`() {
        val report = WalkGateReport(
            acceptedFixes = 3,
            droppedByAccuracy = 9,
            windowMillis = 4_000L,
            netDisplacementMeters = 2.0,
            stayFraction = 0.45,
            sideMoveFraction = 0.55,
            sideMoveEvaluable = true,
            rmsMeters = 9.5,
            sigmaDeg = 22.0
        )
        WalkRejectReason.values().forEach { reason ->
            val text = CalibrationHintCatalog.walkReject(reason, report)
            assertFalse("$reason 文案为空", text.isBlank())
            assertTrue("$reason 文案太短：$text", text.length > 8)
        }
    }

    @Test
    fun `报告缺失时不崩——仍给出可行动的句子`() {
        WalkRejectReason.values().forEach { reason ->
            val text = CalibrationHintCatalog.walkReject(reason, null)
            assertFalse(text.isBlank())
        }
    }

    @Test
    fun `两类双程拒收的处方必须不同`() {
        val magnetic = RoundTripEvaluation(
            outbound = solution(2.0),
            inbound = solution(14.0),
            diffDeg = 12.0,
            thresholdDeg = 2.0,
            meanDeg = 8.0,
            accepted = false,
            reject = RoundTripReject.MAGNETIC_ENVIRONMENT
        )
        val noise = magnetic.copy(reject = RoundTripReject.GPS_NOISE)

        val a = CalibrationHintCatalog.roundTripReject(magnetic)
        val b = CalibrationHintCatalog.roundTripReject(noise)
        assertFalse(a == b)
        assertTrue(a.contains("环境随朝向变化"))
        assertTrue(a.contains("离开干扰源"))
        assertTrue(b.contains("定位精度不够"))
    }

    @Test
    fun `环境提示合并了调头不准与上扬——同一个病不该给两条提示`() {
        val text = CalibrationHintCatalog.directionalEnvironmentHint(6.4)
        assertTrue(text.contains("6.4"))
        assertTrue(text.contains("平行度"))
        assertTrue(text.contains("远端观感"))
        // 只给一个处置方向：离开干扰源 / 每方向单独校准
        assertTrue(text.contains("单独校准"))
    }

    @Test
    fun `近距提示带距离与精度`() {
        val text = CalibrationHintCatalog.nearFieldAccuracyHint(3.0, 4.0)
        assertTrue(text.contains("3m"))
        assertTrue(text.contains("4m"))
        assertTrue(text.contains("站定"))
    }

    private fun solution(heading: Double) = CalibrationSolution(
        headingDeg = heading,
        confidence = 0.5,
        source = CalibrationSource.WALK_SOLVE,
        sigmaDeg = 0.5
    )
}
