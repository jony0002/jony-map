package com.example.xiaofucamera.core.label

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 缩放级别 ↔ 显示比例换算（r54）。
 *
 * 这些用例的价值：换算错了不会崩，只会让"缩小小于 1:5000"这条设置
 * 提前或滞后生效——现场表现为"标注该出现时不出现"，且极难复现。
 */
class ScaleRatioTest {

    private val eq = 1e-6

    @Test
    fun metersPerPixelGrowsWhenZoomingOut() {
        // zoom 变小 = 视野变大 = 每像素代表更多米
        val z10 = ScaleRatio.metersPerPixel(10.0, 0.0)
        val z16 = ScaleRatio.metersPerPixel(16.0, 0.0)
        assertTrue(z10 > z16)
    }

    @Test
    fun metersPerPixelHalvesPerZoomLevel() {
        val a = ScaleRatio.metersPerPixel(16.0, 29.6)
        val b = ScaleRatio.metersPerPixel(17.0, 29.6)
        assertEquals(2.0, a / b, 1e-6)
    }

    @Test
    fun equatorValueMatchesKnownReference() {
        // zoom 0 赤道：2πR / 256 ≈ 156543.03 m/px（Web Mercator 标准值）
        assertEquals(156543.03392804097, ScaleRatio.metersPerPixel(0.0, 0.0), 1e-3)
    }

    @Test
    fun latitudeShrinksMetersPerPixel() {
        val atEquator = ScaleRatio.metersPerPixel(16.0, 0.0)
        val atThirty = ScaleRatio.metersPerPixel(16.0, 30.0)
        assertTrue(atThirty < atEquator)
        // cos(30°) ≈ 0.866
        assertEquals(0.8660254, atThirty / atEquator, 1e-6)
    }

    @Test
    fun latitudeIsClampedNearPoles() {
        // 超出 ±85° 一律按 85° 算，不许出现 0 或无穷
        val at85 = ScaleRatio.metersPerPixel(16.0, 85.0)
        assertEquals(at85, ScaleRatio.metersPerPixel(16.0, 89.9), eq)
        assertEquals(at85, ScaleRatio.metersPerPixel(16.0, -89.9), eq)
        assertTrue(at85 > 0.0)
    }

    @Test
    fun denominatorIsLargerForSmallerZoom() {
        val small = ScaleRatio.denominator(12.0, 29.6)
        val large = ScaleRatio.denominator(18.0, 29.6)
        assertTrue(small > large)
    }

    @Test
    fun denominatorRoundsToSomethingReadable() {
        // 只为锁住数量级：zoom 16 在 29.6°N 约 1:1.3 万，不应是 1:130 或 1:130 万
        val d = ScaleRatio.denominator(16.0, 29.6)
        assertTrue("分母 $d 不在合理区间", d > 8_000 && d < 20_000)
    }

    @Test
    fun zoomAndDenominatorRoundTrip() {
        listOf(11.0, 14.0, 17.0, 20.5).forEach { zoom ->
            val d = ScaleRatio.denominator(zoom, 29.6)
            assertEquals(zoom, ScaleRatio.zoomForDenominator(d, 29.6), 1e-6)
        }
    }

    @Test
    fun zoomForInvalidDenominatorReturnsZero() {
        assertEquals(0.0, ScaleRatio.zoomForDenominator(0.0, 29.6), 0.0)
        assertEquals(0.0, ScaleRatio.zoomForDenominator(-5.0, 29.6), 0.0)
        assertEquals(0.0, ScaleRatio.zoomForDenominator(Double.NaN, 29.6), 0.0)
        assertEquals(0.0, ScaleRatio.zoomForDenominator(Double.POSITIVE_INFINITY, 29.6), 0.0)
    }

    @Test
    fun labelRoundsLargeDenominatorToHundreds() {
        // 1:13076 这类必须收敛成 1:13100，不给小数
        val text = ScaleRatio.label(16.0, 29.6)
        assertTrue("实际 $text", text.matches(Regex("1:\\d+00")))
        assertFalse(text.contains("."))
    }

    @Test
    fun labelRoundsSmallDenominatorToInteger() {
        val text = ScaleRatio.label(20.0, 29.6)
        assertTrue("实际 $text", text.matches(Regex("1:\\d+")))
        assertTrue("实际 $text", !text.endsWith(":0"))
    }

    @Test
    fun labelOnGlobalZoomUsesYiUnit() {
        // 真机踩过：minZoom=0 直接显示 1:857362100，一行放不下
        val text = ScaleRatio.label(0.0, 29.6)
        assertTrue("实际 $text", text.endsWith("亿"))
        assertTrue("实际 $text", text.length <= 8)
    }

    @Test
    fun labelNeverShowsZeroDenominator() {
        // zoom 30 的分母 < 1，旧实现 toLong() 得到 0 → 显示成 "1:0"
        val text = ScaleRatio.label(30.0, 29.6)
        assertFalse("实际 $text", text.endsWith(":0"))
        assertEquals("1:1", text)
    }

    @Test
    fun labelForDegenerateInputShowsDash() {
        assertEquals("—", ScaleRatio.label(Double.NaN, 29.6))
        assertEquals("—", ScaleRatio.label(16.0, Double.NaN))
    }

    @Test
    fun labelIsMonotonicAcrossZoom() {
        // 放大（zoom 增大）时分母必须单调变小，否则 UI 上会看到"越放大比例越小"的鬼话
        var previous = Double.MAX_VALUE
        var zoom = 10.0
        while (zoom <= 22.0) {
            val d = ScaleRatio.denominator(zoom, 29.6)
            assertTrue(abs(previous - d) > 0.0)
            assertTrue("zoom=$zoom 分母没有变小", d < previous)
            previous = d
            zoom += 1.0
        }
    }
}
