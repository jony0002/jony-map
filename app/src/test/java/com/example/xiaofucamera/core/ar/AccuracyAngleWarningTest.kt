package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 定位精度的**角度**判据（v0.2.6 / P0-4）。
 *
 * 用米判一定错：同一个 ±3m，5m 处 31°、50m 处 3.4°。这组测试把三档距离的
 * 角度值钉死，防止有人日后"顺手"把阈值改回米。
 */
class AccuracyAngleWarningTest {

    @Test
    fun `五米处三米精度约三十一度`() {
        // atan(3/5) = 30.96°
        assertEquals(30.96, AccuracyAngleWarning.uncertaintyDeg(3.0, 5.0)!!, 0.02)
        assertTrue(AccuracyAngleWarning.shouldWarn(3.0, 5.0))
    }

    @Test
    fun `二十米处三米精度约八点五度`() {
        assertEquals(8.53, AccuracyAngleWarning.uncertaintyDeg(3.0, 20.0)!!, 0.02)
        assertTrue(AccuracyAngleWarning.shouldWarn(3.0, 20.0))
    }

    @Test
    fun `五十米处三米精度只有三点四度不告警`() {
        // 这条是"不能用米判"的核心证据：50m 处 ±3m 完全够用，
        // 用"精度>3m 就报警"会把这一档也报出来，告警很快被无视
        assertEquals(3.43, AccuracyAngleWarning.uncertaintyDeg(3.0, 50.0)!!, 0.02)
        assertFalse(AccuracyAngleWarning.shouldWarn(3.0, 50.0))
    }

    @Test
    fun `十二米处三米精度超过阈值`() {
        assertEquals(14.04, AccuracyAngleWarning.uncertaintyDeg(3.0, 12.0)!!, 0.02)
        assertTrue(AccuracyAngleWarning.shouldWarn(3.0, 12.0))
    }

    @Test
    fun `精度未提供时不告警也不给角度`() {
        assertNull(AccuracyAngleWarning.uncertaintyDeg(0.0, 12.0))
        assertFalse(AccuracyAngleWarning.shouldWarn(0.0, 12.0))
        assertNull(AccuracyAngleWarning.uncertaintyDeg(-1.0, 12.0))
    }

    @Test
    fun `无距离时不告警`() {
        assertNull(AccuracyAngleWarning.uncertaintyDeg(3.0, null))
        assertNull(AccuracyAngleWarning.uncertaintyDeg(3.0, Double.NaN))
        assertFalse(AccuracyAngleWarning.shouldWarn(3.0, null))
    }

    @Test
    fun `五米以内仍给出角度 只是改由近距提示说`() {
        // v0.2.8 修正：旧实现让本类在 <5m 直接不报，近距提示又要求"精度 > 3m"，
        // 于是 4m / ±3m（37°）两边都不报——第 3 次上桥的 b2 截图就是这个缝。
        // 现在本类只判角度，谁来说由 isNearField 决定。
        assertTrue(AccuracyAngleWarning.shouldWarn(3.0, 4.0))
        assertTrue(AccuracyAngleWarning.shouldWarn(3.0, AccuracyAngleWarning.MIN_DISTANCE_M - 0.01))
        assertTrue(AccuracyAngleWarning.shouldWarn(3.0, AccuracyAngleWarning.MIN_DISTANCE_M + 0.01))
        assertTrue(AccuracyAngleWarning.isNearField(AccuracyAngleWarning.MIN_DISTANCE_M - 0.01))
        assertFalse(AccuracyAngleWarning.isNearField(AccuracyAngleWarning.MIN_DISTANCE_M))
    }

    @Test
    fun `告警与近距提示之间没有缝`() {
        // 完备性：只要角度超阈值，`shouldWarn` 就必须为真——**任何距离都不能有例外**。
        // 这条用例就是 b2 的回归闸门：把"某段距离两边都不管"的写法重新引进来，这里立刻红。
        var warned = 0
        for (d in listOf(0.5, 1.0, 2.0, 3.9, 4.0, 4.99, 5.0, 5.01, 8.0, 12.0, 20.0, 50.0)) {
            for (acc in listOf(0.5, 1.0, 3.0, 5.0, 10.0)) {
                val deg = AccuracyAngleWarning.uncertaintyDeg(acc, d) ?: continue
                if (deg <= AccuracyAngleWarning.THRESHOLD_DEG) continue
                warned++
                assertTrue(
                    "d=${d}m acc=${acc}m 角度 ${"%.1f".format(deg)}° 超阈值，shouldWarn 却为 false",
                    AccuracyAngleWarning.shouldWarn(acc, d)
                )
                // 且必须能落到具体某一行（近距提示 / 角度告警），不能两边都不认领
                val nearField = AccuracyAngleWarning.isNearField(d)
                assertEquals(
                    "d=${d}m 应归近距提示=${d < AccuracyAngleWarning.MIN_DISTANCE_M}",
                    d < AccuracyAngleWarning.MIN_DISTANCE_M,
                    nearField
                )
            }
        }
        assertTrue("这组数据里必须有超阈值的情形，否则用例什么都没验证", warned >= 10)
    }

    @Test
    fun `距离为零时角度饱和到九十度`() {
        assertEquals(90.0, AccuracyAngleWarning.uncertaintyDeg(3.0, 0.0)!!, 1e-9)
    }

    @Test
    fun `文案先给角度再给来源`() {
        val text = AccuracyAngleWarning.text(3.0, 12.0)
        // 现场先要知道"错多少度"，米只是解释来源
        assertTrue(text, text.startsWith("位置误差 ≈14°"))
        assertTrue(text, text.contains("12m 处 ±3m"))
    }

    @Test
    fun `阈值常量就是五度`() {
        assertEquals(5.0, AccuracyAngleWarning.THRESHOLD_DEG, 1e-9)
    }
}
