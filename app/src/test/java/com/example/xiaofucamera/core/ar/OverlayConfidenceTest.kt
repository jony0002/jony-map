package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 叠加可信度分级（D3）。
 *
 * 修的是一个**恒真为假**的缺陷：调用方一直传 `headingAccuracyDeg = null`，
 * 评估器按 ±12° 折算，而 GOOD 要求航向 ≤ 8° —— 于是"可靠"档在任何设备、
 * 任何 GPS 条件下都不可达，角标永远停在"仅供参考"。
 *
 * 这里锁两条：
 * 1. **给了真实档位就该升档**（否则修复等于没做）；
 * 2. **没给档位时行为与修复前逐位一致**（不许为了"让 GOOD 可达"而放宽未知分支——
 *    那是用假精度换绿灯）。
 */
class OverlayConfidenceTest {

    private companion object {
        /** 远目标：不触发"近距离降档"。 */
        const val FAR_M = 100.0
    }

    // ------------------------------------------------------------------
    // ① 档位映射（航向不确定度的唯一来源）
    // ------------------------------------------------------------------

    @Test
    fun `传感器档位映射到航向不确定度`() {
        // HIGH / MEDIUM / LOW / UNRELIABLE —— 与 OverlayConfidenceEvaluator 的注释一一对应
        assertEquals(3f, OverlayConfidenceEvaluator.headingAccuracyFromSensorStatus(3), 1e-6f)
        assertEquals(8f, OverlayConfidenceEvaluator.headingAccuracyFromSensorStatus(2), 1e-6f)
        assertEquals(15f, OverlayConfidenceEvaluator.headingAccuracyFromSensorStatus(1), 1e-6f)
        assertEquals(25f, OverlayConfidenceEvaluator.headingAccuracyFromSensorStatus(0), 1e-6f)
        // 越界值（含"未知"哨兵 -1）一律按最保守处理：宁可高估误差，不可低估
        assertEquals(25f, OverlayConfidenceEvaluator.headingAccuracyFromSensorStatus(-1), 1e-6f)
        assertEquals(25f, OverlayConfidenceEvaluator.headingAccuracyFromSensorStatus(99), 1e-6f)
    }

    // ------------------------------------------------------------------
    // ② 修复点：给了档位，GOOD 可达
    // ------------------------------------------------------------------

    @Test
    fun `GPS 好且航向 HIGH 时达到可靠档`() {
        // V1.5-004 P0-3：GOOD 的 GPS 上限改读 DisplayThresholds（默认 3m）
        val c = OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = 3f,
            headingAccuracyDeg = OverlayConfidenceEvaluator.headingAccuracyFromSensorStatus(3),
            nearestTargetMeters = FAR_M
        )
        assertEquals(ConfidenceLevel.GOOD, c.level)
        // 航向不确定度要如实带回去（角标/日志都读它）
        assertEquals(3f, c.headingAccuracyDeg!!, 1e-6f)
    }

    @Test
    fun `航向 MEDIUM 恰好卡在 GOOD 边界`() {
        val c = OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = 3f,
            headingAccuracyDeg = 8f,
            nearestTargetMeters = FAR_M
        )
        assertEquals("8° 是 GOOD 的上限（含等于）", ConfidenceLevel.GOOD, c.level)
    }

    @Test
    fun `精度四米默认配置下是黄档`() {
        // V1.5-004 P0-3：4m 落在 3~8m 黄档（仅供参考），与图斑 ±N m 标注同判
        val c = OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = 4f,
            headingAccuracyDeg = 3f,
            nearestTargetMeters = FAR_M
        )
        assertEquals(ConfidenceLevel.FAIR, c.level)
        assertTrue(c.reasons.any { it.contains("定位精度") })
    }

    // ------------------------------------------------------------------
    // ③ 回归：未知档位的行为必须与修复前一致
    // ------------------------------------------------------------------

    @Test
    fun `航向未知时仍按十二度折算 只到仅供参考`() {
        val c = OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = 4f,
            headingAccuracyDeg = null,
            nearestTargetMeters = FAR_M
        )
        assertEquals(
            "未接档位时不许偷偷升档——这正是 D3 之前的状态，必须原样保留",
            ConfidenceLevel.FAIR,
            c.level
        )
        assertEquals(12f, c.headingAccuracyDeg!!, 1e-6f)
        assertTrue("降级原因要能上屏", c.reasons.any { it.contains("航向精度未知") })
    }

    // ------------------------------------------------------------------
    // ④ 其余档位边界
    // ------------------------------------------------------------------

    @Test
    fun `航向 LOW 时只到仅供参考`() {
        val c = OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = 4f,
            headingAccuracyDeg = 15f,
            nearestTargetMeters = FAR_M
        )
        assertEquals(ConfidenceLevel.FAIR, c.level)
        assertTrue("航向降级原因要上屏", c.reasons.any { it.contains("航向精度") })
    }

    @Test
    fun `航向不可靠时降到仅供参照`() {
        val c = OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = 4f,
            headingAccuracyDeg = 25f,
            nearestTargetMeters = FAR_M
        )
        assertEquals(ConfidenceLevel.POOR, c.level)
    }

    @Test
    fun `定位差时即便航向好也只有仅供参照`() {
        val c = OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = 20f,
            headingAccuracyDeg = 3f,
            nearestTargetMeters = FAR_M
        )
        assertEquals(ConfidenceLevel.POOR, c.level)
        assertTrue("定位降级原因要上屏", c.reasons.any { it.contains("定位精度") })
    }

    @Test
    fun `近距离降一档 可靠变仅供参考`() {
        val c = OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = 3f,
            headingAccuracyDeg = 3f,
            nearestTargetMeters = 10.0
        )
        assertEquals(ConfidenceLevel.FAIR, c.level)
        assertTrue("近距离原因要上屏", c.reasons.any { it.contains("目标距离") })
    }

    @Test
    fun `解龄超限降一档`() {
        // V1.5-004 P0-3：解龄 > 30s（默认）绿降黄、黄降灰、灰仍灰
        val fresh = OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = 3f, headingAccuracyDeg = 3f, nearestTargetMeters = FAR_M, fixAgeMillis = 1_000L
        )
        val stale = OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = 3f, headingAccuracyDeg = 3f, nearestTargetMeters = FAR_M, fixAgeMillis = 31_000L
        )
        assertEquals(ConfidenceLevel.GOOD, fresh.level)
        assertEquals("解龄 31s：绿降黄", ConfidenceLevel.FAIR, stale.level)
        assertTrue("降档原因要上屏", stale.reasons.any { it.contains("解龄超限") })

        val staleTwice = OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = 6f, headingAccuracyDeg = 3f, nearestTargetMeters = FAR_M, fixAgeMillis = 31_000L
        )
        assertEquals("解龄 31s：黄降灰", ConfidenceLevel.POOR, staleTwice.level)

        val unknownAge = OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = 3f, headingAccuracyDeg = 3f, nearestTargetMeters = FAR_M, fixAgeMillis = -1L
        )
        assertEquals("解龄未知(-1)不降档", ConfidenceLevel.GOOD, unknownAge.level)
    }

    @Test
    fun `阈值可用现场配置覆盖`() {
        // 现场把绿档放宽到 5m：4m 也算可靠（与图斑标注同一份配置）
        val custom = OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = 4f,
            headingAccuracyDeg = 3f,
            nearestTargetMeters = FAR_M,
            thresholds = DisplayThresholds(greenMaxM = 5.0, yellowMaxM = 10.0)
        )
        assertEquals(ConfidenceLevel.GOOD, custom.level)
    }

    @Test
    fun `无定位直接仅供参照 不看航向`() {
        val c = OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = null,
            headingAccuracyDeg = 3f,
            nearestTargetMeters = FAR_M
        )
        assertEquals(ConfidenceLevel.POOR, c.level)
    }
}
