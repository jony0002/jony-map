package com.example.xiaofucamera.core.geo

import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 点/线命中的距离与"够不够近"判据（r51）。
 *
 * 为什么要单独测 [TapDistance.withinTolerance]：真实几何里"恰好 20.000000m"根本不会出现，
 * 三角函数一算就差 1e-12，集成用例**分不出** `<=` 和 `<`（变异验证实测：把 `<=` 改成 `<`，
 * 12 条点线用例全绿）。把比较收成单函数后，边界才能用精确的 20.0 钉死。
 */
class TapDistanceTest {

    private val metersPerDegLat = 111319.49079327358

    // ---- 边界判据 ----

    @Test
    fun exactlyAtToleranceIsAHit() {
        assertTrue("恰好等于阈值算命中（≤）", TapDistance.withinTolerance(20.0, 20.0))
    }

    @Test
    fun justOverToleranceIsAMiss() {
        assertFalse(TapDistance.withinTolerance(20.000001, 20.0))
    }

    @Test
    fun zeroToleranceDisablesSnapping() {
        // 相机页按当前定位查询：没有手指位置，不该吸附点/线
        assertFalse(TapDistance.withinTolerance(0.0, 0.0))
        assertFalse(TapDistance.withinTolerance(0.5, 0.0))
    }

    @Test
    fun nonFiniteDistanceNeverHits() {
        assertFalse(TapDistance.withinTolerance(Double.NaN, 20.0))
        assertFalse(TapDistance.withinTolerance(Double.POSITIVE_INFINITY, 20.0))
    }

    // ---- 距离本身 ----

    @Test
    fun pointDistanceMatchesDegreeScale() {
        // 1e-3 度纬度 ≈ 111.3m（WGS84 长半轴口径）
        val d = TapDistance.pointToPointMeters(29.6050, 114.4850, 29.6060, 114.4850)
        assertEquals(111.32, d, 0.2)
        // 对称：反过来算必须同一个值
        val back = TapDistance.pointToPointMeters(29.6060, 114.4850, 29.6050, 114.4850)
        assertEquals(d, back, 0.001)
    }

    @Test
    fun lineDistanceIsPerpendicularToSegment() {
        // 水平线 y=29.6040，点击点在其正北 10m → 距离就是 10m（不是到端点的 100m）
        val line = listOf(
            GeoCoordinate(29.6040, 114.4840),
            GeoCoordinate(29.6040, 114.4860),
        )
        val d = TapDistance.pointToLineMeters(29.6040 + 10.0 / metersPerDegLat, 114.4850, line)
        assertEquals(10.0, d, 0.05)
    }

    @Test
    fun lineDistanceClampsBeyondTheSegmentEnds() {
        // 点击点在线段延长线外：最近点是端点，不是无限延长线上的垂足
        val line = listOf(
            GeoCoordinate(29.6040, 114.4840),
            GeoCoordinate(29.6040, 114.4850),
        )
        val dLon = 10.0 / (metersPerDegLat * Math.cos(Math.toRadians(29.6040)))
        val d = TapDistance.pointToLineMeters(29.6040, 114.4850 + dLon, line)
        assertEquals(10.0, d, 0.1)
    }

    @Test
    fun singlePointLineFallsBackToPointDistance() {
        val d = TapDistance.pointToLineMeters(
            29.6050, 114.4850,
            listOf(GeoCoordinate(29.6060, 114.4850))
        )
        assertEquals(111.32, d, 0.2)
    }

    @Test
    fun emptyLineIsFarAway() {
        assertEquals(Double.MAX_VALUE, TapDistance.pointToLineMeters(29.6, 114.4, emptyList()), 0.0)
    }

    @Test
    fun degenerateSegmentWithIdenticalEndpointsDoesNotDivideByZero() {
        val line = listOf(
            GeoCoordinate(29.6040, 114.4850),
            GeoCoordinate(29.6040, 114.4850),
        )
        val d = TapDistance.pointToLineMeters(29.6040 + 5.0 / metersPerDegLat, 114.4850, line)
        assertEquals(5.0, d, 0.05)
    }
}
