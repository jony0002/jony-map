package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.7.0（V1.5-001）：行走对齐检测器单测。
 *
 * 判据常量全部钉死（速度区间 / 最短路径 / 直度 / 精度 / 瞬移），
 * 免得将来"对齐突然变宽松"却没人发现——这是 R5 修复的唯一机器锚点。
 */
class WalkAlignmentDetectorTest {

    private val lat0 = 30.0
    private val lon0 = 114.0
    /** 纬度 1e-5 ≈ 1.106m（110540 m/deg）。 */
    private val stepLat = 2.3e-5 // ≈ 2.54m

    private fun fix(
        step: Int,
        timeMs: Long = 1000L,
        speed: Double = 1.2,
        course: Double = Double.NaN,
        acc: Double = 5.0
    ) = WalkAlignmentDetector.Fix(
        latDeg = lat0 + stepLat * step,
        lonDeg = lon0,
        timeMillis = timeMs,
        speedMps = speed,
        courseDeg = course,
        accuracyM = acc
    )

    // 1. 直走 ~8m（4 步）→ 出解，轨迹航向≈0°（正北）
    @Test
    fun straightNorthWalk_decides() {
        val d = WalkAlignmentDetector()
        var decision: WalkAlignmentDetector.Decision? = null
        for (i in 0..4) {
            decision = d.onFix(fix(i, timeMs = 1000L + i * 2000L), gyroRawDeg = 355.0) ?: decision
        }
        assertNotNull(decision)
        decision!!.let {
            assertEquals(0.0, it.gnssHeadingDeg, 1.5)
            // 偏移 = 真北 − 陀螺原始 = 0 − 355 = +5（归一后 (−180,180]）
            assertEquals(5.0, it.offsetDeg, 1.5)
            assertTrue("路程应 ≥8m", it.pathM >= 8.0)
            assertEquals(4, it.samples)
        }
        // 只出一次：再喂同样的点不会重复出解（内部已 reset）
        assertNull(d.onFix(fix(0, timeMs = 20000L), gyroRawDeg = 355.0))
    }

    // 2. 只走 ~5m（2 步）→ 不出解（最短路径 8m）
    @Test
    fun shortWalk_noDecision() {
        val d = WalkAlignmentDetector()
        assertNull(d.onFix(fix(0), gyroRawDeg = 0.0))
        assertNull(d.onFix(fix(1), gyroRawDeg = 0.0))
        assertNull(d.onFix(fix(2), gyroRawDeg = 0.0))
        assertTrue(d.tracking)
        assertTrue(d.currentPathM < 8.0)
    }

    // 3. 站着（速度 0.1）→ 不作数，段清空
    @Test
    fun standingStill_ignored() {
        val d = WalkAlignmentDetector()
        assertNull(d.onFix(fix(0, speed = 0.1), gyroRawDeg = 0.0))
        assertFalse(d.tracking)
        // 走起来后重新开段
        assertNull(d.onFix(fix(0, timeMs = 9000L), gyroRawDeg = 0.0))
        assertTrue(d.tracking)
    }

    // 4. S 形路径：走的总路程远大于首末连线 → 不算（直度 1.5×）
    @Test
    fun zigZagPath_rejected() {
        val d = WalkAlignmentDetector()
        var decision: WalkAlignmentDetector.Decision? = null
        // 前进 3m / 后退 3m 交替 4 次：路程 ~24m，首末连线 3m
        val offsets = listOf(0.0, 3.0, 0.0, 3.0, 0.0, 3.0, 0.0)
        offsets.forEachIndexed { i, m ->
            decision = d.onFix(
                WalkAlignmentDetector.Fix(
                    latDeg = lat0 + m * 9.0e-6,
                    lonDeg = lon0,
                    timeMillis = 1000L + i * 2000L,
                    speedMps = 1.2,
                    courseDeg = Double.NaN,
                    accuracyM = 5.0
                ),
                gyroRawDeg = 10.0
            ) ?: decision
        }
        assertNull("S 形路径不应出解", decision)
    }

    // 5. 坏精度（25m）→ 整段作废
    @Test
    fun badAccuracy_rejected() {
        val d = WalkAlignmentDetector()
        assertNull(d.onFix(fix(0, acc = 25.0), gyroRawDeg = 0.0))
        assertFalse(d.tracking)
    }

    // 6. 瞬移（单步 >50m）→ 作废重开，不出解
    @Test
    fun teleportStep_resets() {
        val d = WalkAlignmentDetector()
        assertNull(d.onFix(fix(0), gyroRawDeg = 0.0))
        // 一步跳到 ~500m 外
        assertNull(
            d.onFix(
                WalkAlignmentDetector.Fix(
                    latDeg = lat0 + 0.0045,
                    lonDeg = lon0,
                    timeMillis = 4000L,
                    speedMps = 1.2,
                    courseDeg = Double.NaN,
                    accuracyM = 5.0
                ),
                gyroRawDeg = 0.0
            )
        )
        assertFalse("瞬移后应整段作废", d.tracking)
    }

    // 7. 跨 0/360 的偏移归一：陀螺 355°、轨迹 10° → 偏移 = +15°（不是 −345°）
    @Test
    fun offsetNormalizedAcrossNorth() {
        val d = WalkAlignmentDetector()
        // 朝东北走：轨迹方位 ≈ 10°（用 course 一致通过）
        var decision: WalkAlignmentDetector.Decision? = null
        for (i in 0..4) {
            decision = d.onFix(
                WalkAlignmentDetector.Fix(
                    latDeg = lat0 + stepLat * i,
                    lonDeg = lon0 + 4.7e-6 * i, // 东分量使轨迹 ≈10°（tan10°=0.176）
                    timeMillis = 1000L + i * 2000L,
                    speedMps = 1.2,
                    courseDeg = 10.0,
                    accuracyM = 5.0
                ),
                gyroRawDeg = 355.0
            ) ?: decision
        }
        assertNotNull(decision)
        val off = decision!!.offsetDeg
        assertTrue("偏移必须在 (−180,180]", off > -180.0 && off <= 180.0)
        // 轨迹≈10°、陀螺 355° → 偏移≈15°（允许 2° 数值误差）
        assertEquals(15.0, off, 2.0)
    }
}
