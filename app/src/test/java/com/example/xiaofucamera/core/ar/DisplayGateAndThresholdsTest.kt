package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 显示级口径（V1.5-004 / P0-1，12-15 拍板）。
 *
 * 钉三件事：
 * 1. **只判"还能不能参考地画"**，30m/30s 与 R7 质量门（5m/3s/≥3/2.0）互不引用；
 * 2. **DEGRADED 仍画**（走 P0-3 灰档标注）——不新增"隐藏整层"条件；
 * 3. **NO_FIX 才是不画**。
 */
class DisplayQualityGateTest {

    @Test
    fun `三十米三十秒内_显示合格`() {
        assertEquals(
            DisplayQuality.OK,
            DisplayQualityGate.evaluate(accuracyM = 29.9, fixAgeMillis = 29_999L, hasPosition = true)
        )
        assertEquals(
            DisplayQuality.OK,
            DisplayQualityGate.evaluate(accuracyM = 4.9, fixAgeMillis = 500L, hasPosition = true)
        )
    }

    @Test
    fun `精度超三十米_降级但仍画`() {
        val q = DisplayQualityGate.evaluate(accuracyM = 30.1, fixAgeMillis = 500L, hasPosition = true)
        assertEquals(DisplayQuality.DEGRADED, q)
    }

    @Test
    fun `解龄超三十秒_降级但仍画`() {
        val q = DisplayQualityGate.evaluate(accuracyM = 4.9, fixAgeMillis = 30_001L, hasPosition = true)
        assertEquals(DisplayQuality.DEGRADED, q)
    }

    @Test
    fun `精度未知或非正_降级`() {
        assertEquals(
            DisplayQuality.DEGRADED,
            DisplayQualityGate.evaluate(accuracyM = Double.NaN, fixAgeMillis = 500L, hasPosition = true)
        )
        assertEquals(
            DisplayQuality.DEGRADED,
            DisplayQualityGate.evaluate(accuracyM = 0.0, fixAgeMillis = 500L, hasPosition = true)
        )
    }

    @Test
    fun `解龄未知按超限处理`() {
        assertEquals(
            DisplayQuality.DEGRADED,
            DisplayQualityGate.evaluate(accuracyM = 4.9, fixAgeMillis = -1L, hasPosition = true)
        )
    }

    @Test
    fun `无定位_不画`() {
        assertEquals(
            DisplayQuality.NO_FIX,
            DisplayQualityGate.evaluate(accuracyM = 4.9, fixAgeMillis = 500L, hasPosition = false)
        )
    }

    @Test
    fun `冻结中_降级但仍画`() {
        assertEquals(
            DisplayQuality.DEGRADED,
            DisplayQualityGate.evaluate(accuracyM = 4.9, fixAgeMillis = 500L, hasPosition = true, frozen = true)
        )
    }

    @Test
    fun `显示级常量与R7门互不引用`() {
        // 30m/30s 是显示级自己的数；不许拿 R7 的 5m/3s 来砍可见性（Q8 概念分层）
        assertEquals(30.0, DisplayQualityGate.DISPLAY_MAX_ACCURACY_M, 0.0)
        assertEquals(30_000L, DisplayQualityGate.DISPLAY_MAX_FIX_AGE_MILLIS)
    }
}

/**
 * 屏上不确定度三档（V1.5-004 / P0-3，12-15 拍板定稿：≤3m 绿 / 3~8m 黄 / >8m 灰 + 解龄超限降档）。
 */
class DisplayThresholdsTest {

    @Test
    fun `三档边界_含等于`() {
        val t = DisplayThresholds.DEFAULT
        assertEquals(ConfidenceLevel.GOOD, t.levelFor(3.0))
        assertEquals("3m 是绿档上限（含等于）", ConfidenceLevel.GOOD, t.levelFor(2.9))
        assertEquals(ConfidenceLevel.FAIR, t.levelFor(3.1))
        assertEquals("8m 是黄档上限（含等于）", ConfidenceLevel.FAIR, t.levelFor(8.0))
        assertEquals(ConfidenceLevel.POOR, t.levelFor(8.1))
    }

    @Test
    fun `精度未知_灰档`() {
        val t = DisplayThresholds.DEFAULT
        assertEquals(ConfidenceLevel.POOR, t.levelFor(null))
        assertEquals(ConfidenceLevel.POOR, t.levelFor(Double.NaN))
        assertEquals(ConfidenceLevel.POOR, t.levelFor(0.0))
        assertEquals(ConfidenceLevel.POOR, t.levelFor(-1.0))
    }

    @Test
    fun `解龄超限降一档_只降不升`() {
        val t = DisplayThresholds.DEFAULT
        assertEquals("绿降黄", ConfidenceLevel.FAIR, t.levelFor(2.0, fixAgeMillis = 30_001L))
        assertEquals("黄降灰", ConfidenceLevel.POOR, t.levelFor(5.0, fixAgeMillis = 30_001L))
        assertEquals("灰仍灰", ConfidenceLevel.POOR, t.levelFor(20.0, fixAgeMillis = 30_001L))
        assertEquals("恰好 30s 不超限", ConfidenceLevel.GOOD, t.levelFor(2.0, fixAgeMillis = 30_000L))
        assertEquals("解龄未知(-1)不降档", ConfidenceLevel.GOOD, t.levelFor(2.0, fixAgeMillis = -1L))
    }

    @Test
    fun `冻结中直接灰档`() {
        assertEquals(
            ConfidenceLevel.POOR,
            DisplayThresholds.DEFAULT.levelFor(1.0, fixAgeMillis = 100L, frozen = true)
        )
    }

    @Test
    fun `现场可调_配置覆盖`() {
        val t = DisplayThresholds(greenMaxM = 5.0, yellowMaxM = 10.0, ageLimitMillis = 60_000L)
        assertEquals(ConfidenceLevel.GOOD, t.levelFor(4.9))
        assertEquals(ConfidenceLevel.FAIR, t.levelFor(9.9))
        assertEquals(ConfidenceLevel.POOR, t.levelFor(10.1))
        assertEquals("解龄阈值也可调", ConfidenceLevel.FAIR, t.levelFor(2.0, fixAgeMillis = 60_001L))
    }

    @Test
    fun `规整_green必须小于yellow_越界收敛`() {
        // 现场输入 g ≥ y 时自动把 y 抬到 g+0.5
        val n = DisplayThresholds(greenMaxM = 10.0, yellowMaxM = 5.0).normalized()
        assertTrue("yellow 必须 > green：${n.yellowMaxM}", n.yellowMaxM > n.greenMaxM)
        // 越界值收敛到合法区间
        val low = DisplayThresholds(greenMaxM = 0.1, yellowMaxM = 0.2).normalized()
        assertEquals(DisplayThresholds.MIN_M, low.greenMaxM, 1e-9)
        val huge = DisplayThresholds(greenMaxM = 99.0, yellowMaxM = 199.0).normalized()
        assertEquals(DisplayThresholds.MAX_M, huge.yellowMaxM, 1e-9)
        // NaN 回默认
        val bad = DisplayThresholds(greenMaxM = Double.NaN, yellowMaxM = Double.NaN).normalized()
        assertEquals(DisplayThresholds.DEFAULT_GREEN_MAX_M, bad.greenMaxM, 1e-9)
        assertEquals(DisplayThresholds.DEFAULT_YELLOW_MAX_M, bad.yellowMaxM, 1e-9)
    }

    @Test
    fun `ageExceeded_负值与边界`() {
        val t = DisplayThresholds.DEFAULT
        assertTrue(t.ageExceeded(30_001L))
        assertTrue(!t.ageExceeded(30_000L))
        assertTrue(!t.ageExceeded(-1L))
    }
}

/** 会话级"上个好位置"缓存（V1.5-004 / P0-1 §3.4 自查表）。 */
class GoodPositionCacheTest {

    @Test
    fun `接受后可读_清空后为空`() {
        val c = GoodPositionCache()
        assertTrue(!c.hasFix)
        c.accept(114.485, 29.605, 4.9, 1000L)
        assertTrue(c.hasFix)
        assertEquals(114.485, c.current!!.lonDeg, 1e-9)
        assertEquals(4.9, c.current!!.accuracyM, 1e-9)
        c.clear()
        assertTrue(!c.hasFix)
    }

    @Test
    fun `非有限坐标不入缓存`() {
        val c = GoodPositionCache()
        c.accept(Double.NaN, 29.605, 4.9, 1000L)
        assertTrue(!c.hasFix)
        c.accept(114.485, Double.NaN, 4.9, 1000L)
        assertTrue(!c.hasFix)
    }

    @Test
    fun `后接受的覆盖先前的`() {
        val c = GoodPositionCache()
        c.accept(114.0, 29.0, 4.9, 1000L)
        c.accept(114.1, 29.1, 5.2, 2000L)
        assertEquals(114.1, c.current!!.lonDeg, 1e-9)
        assertEquals(2000L, c.current!!.elapsedMillis)
    }
}
