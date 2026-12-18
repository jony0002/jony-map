package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 双程合成（任务 2 的核心断言）。
 *
 * 这份测试要证明的不是"代码能跑"，而是**用户裁定口径里的那三件事**：
 * 1. `ε`（GPS 横向偏置）在双程里**数学抵消**；
 * 2. `Δ`（朝向相关磁偏差）**不会被平均消掉**，只会被摊成两端各 `Δ/2`；
 * 3. 拒收判定用**误差归一化**而不是固定 5°，且兜底 15° 生效。
 */
class RoundTripEvaluatorTest {

    private fun solution(
        heading: Double,
        sigma: Double,
        samples: Int = 20,
        tier: CalibrationTier = CalibrationTier.SINGLE_PASS
    ) = CalibrationSolution(
        headingDeg = heading,
        confidence = 0.8,
        source = CalibrationSource.WALK_SOLVE,
        sampleCount = samples,
        sigmaDeg = sigma,
        tier = tier
    )

    @Test
    fun `恒定横向偏置在双程里抵消——平均等于真实偏移`() {
        // 真实朝向偏移 β=10°，GPS 横向偏置造成行走航向偏高 ε=4°
        // 去程: 10 − 4 = 6；回程: 10 + 4 = 14
        val rt = RoundTripEvaluator.evaluate(solution(6.0, 0.5), solution(14.0, 0.5))
        assertEquals(10.0, rt.meanDeg, 1e-9)
        assertEquals(8.0, rt.diffDeg, 1e-9)
        // σ 各 0.5 → 阈值 min(2×√0.5, 15) = 1.41°；差 8° 远超 → 必须拒收
        assertFalse(rt.accepted)
    }

    @Test
    fun `两段都稳却差得多——判磁环境而不是GPS噪声`() {
        val rt = RoundTripEvaluator.evaluate(solution(6.0, 0.4), solution(14.0, 0.4))
        assertEquals(RoundTripReject.MAGNETIC_ENVIRONMENT, rt.reject)
    }

    @Test
    fun `两段都散——判GPS噪声而不是磁环境`() {
        // σ 各 4° → 合成 5.66°，阈值 11.3°；差 20° 超阈 → 拒收
        // 合成 σ 5.66 > GPS_NOISE_SIGMA_DEG(3) → 病因是定位精度，不是环境
        val rt = RoundTripEvaluator.evaluate(solution(0.0, 4.0), solution(20.0, 4.0))
        assertFalse(rt.accepted)
        assertEquals(RoundTripReject.GPS_NOISE, rt.reject)
    }

    @Test
    fun `误差归一化——σ大时同样的差值可以放过`() {
        // 差 6°，σ 各 3° → 合成 4.24 → 阈值 8.49° → 通过
        val wide = RoundTripEvaluator.evaluate(solution(4.0, 3.0), solution(10.0, 3.0))
        assertTrue(wide.accepted)
        assertNull(wide.reject)
        assertEquals(8.49, wide.thresholdDeg, 0.01)

        // 同样的 6° 差，σ 各 0.5° → 阈值 1.41° → 拒收
        val tight = RoundTripEvaluator.evaluate(solution(4.0, 0.5), solution(10.0, 0.5))
        assertFalse(tight.accepted)
        assertNotNull(tight.reject)
    }

    @Test
    fun `兜底15度——σ极小时阈值不会被压成永远拒收`() {
        // σ 各 0.01° → 2×√(2e-4)×... = 0.028°；若无兜底，任何微小差都拒
        val rt = RoundTripEvaluator.evaluate(solution(10.0, 0.01), solution(11.0, 0.01))
        assertTrue(rt.thresholdDeg <= 15.0 + 1e-9)
        // 差 1° > 归一化阈值 0.028° → 仍会拒；但兜底保证"阈值不会超过 15°"
        assertFalse(rt.accepted)

        // 差 20° 且 σ 很大时，兜底把阈值按在 15°，20 > 15 → 拒
        val huge = RoundTripEvaluator.evaluate(solution(0.0, 40.0), solution(20.0, 40.0))
        assertEquals(RoundTripEvaluator.FALLBACK_DEG, huge.thresholdDeg, 1e-9)
        assertFalse(huge.accepted)
    }

    @Test
    fun `σ未知时不拿未知当很准——直接用兜底阈值`() {
        val rt = RoundTripEvaluator.evaluate(
            solution(10.0, Double.NaN),
            solution(12.0, Double.NaN)
        )
        assertEquals(RoundTripEvaluator.FALLBACK_DEG, rt.thresholdDeg, 1e-9)
        assertTrue(rt.accepted) // 差 2° < 15°
    }

    @Test
    fun `跨180度边界取短弧——179与-179平均成180而不是0`() {
        val rt = RoundTripEvaluator.evaluate(solution(179.0, 5.0), solution(-179.0, 5.0))
        assertEquals(2.0, rt.diffDeg, 1e-9)
        assertEquals(180.0, Math.abs(rt.meanDeg), 1e-9)
    }

    @Test
    fun `合成解带双程档位且样本数相加`() {
        val rt = RoundTripEvaluator.evaluate(solution(5.0, 1.0, 20), solution(5.4, 1.0, 22))
        val combined = rt.combinedSolution()
        assertEquals(CalibrationTier.DUAL_AVERAGED, combined.tier)
        assertEquals(42, combined.sampleCount)
        // 两段 σ 各 1° → 平均后 √((1+1)/4)=0.707°
        assertEquals(0.707, combined.sigmaDeg, 0.01)
    }

    @Test
    fun `日志同时给出两段值与阈值——现场判读要抄的就是这些数`() {
        val text = RoundTripEvaluator.evaluate(solution(6.0, 0.5), solution(14.0, 0.5)).logText()
        assertTrue(text.contains("去程+6.0°"))
        assertTrue(text.contains("回程+14.0°"))
        assertTrue(text.contains("差8.0°"))
        assertTrue(text.contains("平均+10.0°"))
    }
}
