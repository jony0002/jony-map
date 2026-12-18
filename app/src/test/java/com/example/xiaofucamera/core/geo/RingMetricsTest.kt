package com.example.xiaofucamera.core.geo

import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** R1 信息卡量测：面积(亩) + 周长(米)。 */
class RingMetricsTest {

    /** 在 lat=29.4° 处造边长 sideMeters 米的正方形环（度换算用同一地球半径常量）。 */
    private fun squareRing(lat: Double, lon: Double, sideMeters: Double): List<GeoCoordinate> {
        val r = 6_371_000.0
        val dLatDeg = Math.toDegrees(sideMeters / r)
        val dLonDeg = Math.toDegrees(sideMeters / (r * kotlin.math.cos(Math.toRadians(lat))))
        return listOf(
            GeoCoordinate(lat, lon),
            GeoCoordinate(lat, lon + dLonDeg),
            GeoCoordinate(lat + dLatDeg, lon + dLonDeg),
            GeoCoordinate(lat + dLatDeg, lon),
        )
    }

    @Test
    fun `百米方环 面积约 15 亩 周长约 400 米`() {
        val ring = squareRing(29.4, 114.5, 100.0)
        val mu = RingMetrics.areaMu(ring)
        val perimeter = RingMetrics.perimeterMeters(ring)
        assertEquals(10_000.0, RingMetrics.areaSqMeters(ring), 10.0) // 0.1% 容差
        assertEquals(15.0, mu, 0.03)
        assertEquals(400.0, perimeter, 1.0)
    }

    @Test
    fun `千分之一度方环量测稳定性`() {
        val ring = listOf(
            GeoCoordinate(29.4, 114.5),
            GeoCoordinate(29.4, 114.501),
            GeoCoordinate(29.401, 114.501),
            GeoCoordinate(29.401, 114.5),
        )
        val area = RingMetrics.areaSqMeters(ring)
        // 0.001° × 0.001° 在 29.4°N ≈ 92.5m × 111.3m ≈ 10,300 m²
        assertTrue("area=$area", area in 9_800.0..10_800.0)
    }

    @Test
    fun `退化环返回 0`() {
        assertEquals(0.0, RingMetrics.areaSqMeters(emptyList()), 0.0)
        assertEquals(0.0, RingMetrics.areaMu(emptyList()), 0.0)
        assertEquals(0.0, RingMetrics.perimeterMeters(emptyList()), 0.0)
    }

    // ---- r29：线长（线图层状态栏只显示长度，不能算闭合段） ----

    @Test
    fun `两点直线 线长等于周长的一半`() {
        // 2 点直线：perimeterMeters 会把「末点→首点」也算一遍，长度翻倍；
        // 线长必须只走一遍
        val line = listOf(GeoCoordinate(29.4, 114.5), GeoCoordinate(29.4, 114.501))
        val length = RingMetrics.lineLengthMeters(line)
        val perimeter = RingMetrics.perimeterMeters(line)
        assertEquals(perimeter / 2.0, length, 0.01)
        assertTrue("约 96 米（0.001 度经差 @29.4°）", length in 90.0..102.0)
    }

    @Test
    fun `折线 线长不含首尾连线`() {
        val line = listOf(
            GeoCoordinate(29.4, 114.5),
            GeoCoordinate(29.4, 114.501),
            GeoCoordinate(29.401, 114.501),
        )
        val length = RingMetrics.lineLengthMeters(line)
        val closed = RingMetrics.perimeterMeters(line)
        // 闭合段（末点→首点）约 0.0014 度的对角线 ≈ 137 米，必须被排除
        assertTrue("折线长度应明显小于闭合周长", length < closed - 100.0)
        assertEquals(0.0, RingMetrics.lineLengthMeters(listOf(GeoCoordinate(29.4, 114.5))), 0.0)
    }

    @Test
    fun `展示格式`() {
        assertEquals("12.3亩", RingMetrics.formatMu(12.3))
        assertEquals("15.0亩", RingMetrics.formatMu(15.01))
        assertEquals("123亩", RingMetrics.formatMu(123.4))
        // v0.2.3 第 1 件：周长统一「米」，不再折 km（信息卡口径）
        assertEquals("890米", RingMetrics.formatPerimeter(890.4))
        assertEquals("1234米", RingMetrics.formatPerimeter(1234.0))
    }
}
