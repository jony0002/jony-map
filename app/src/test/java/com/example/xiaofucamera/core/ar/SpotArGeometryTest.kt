package com.example.xiaofucamera.core.ar

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 「选中要素 → AR 绘制形态」的展开规则。
 *
 * 历史：r52 为了让点/线也能出 AR，把一切都展开成"顶点数 ≥3 的闭合环"（点→方框、
 * 线→0.7m 细带）。2026-12-04 改成只描边不填充后，细带的填充没了、只剩两条平行边，
 * 现场看到的是**空心走廊**（15m 处约 50px 宽）。所以现在：
 *
 * - 面 / 点 → 闭合环（`closed = true`）；
 * - **线 → 开放折线（`closed = false`）**，顶点原样保留，不做任何横向加宽。
 *
 * 这里断言四件事：**形态（闭合与否）、顶点数、尺度、退化输入**。尺度用米算、
 * 容差 1cm：1.2m 的方框在 30m 外约 30px，误差超标就说明换算系数写错了。
 */
class SpotArGeometryTest {

    private fun g(lat: Double, lon: Double) = GeoCoordinate(latitude = lat, longitude = lon)

    private val metersPerDegLat = 111_320.0

    private fun closed(points: List<GeoCoordinate>): Boolean =
        points.first().latitude == points.last().latitude &&
            points.first().longitude == points.last().longitude

    @Test
    fun pointBecomesClosedSquareWithRequestedSize() {
        val shape = SpotArGeometry.shapeFor(FeatureType.POINT, listOf(g(29.6, 114.4)))!!

        assertTrue(shape.closed)
        assertEquals(5, shape.points.size)
        assertTrue(closed(shape.points))
        val latSpanM =
            (shape.points.maxOf { it.latitude } - shape.points.minOf { it.latitude }) * metersPerDegLat
        // 断言用字面量而不是常量本身：拿被测常量当期望值时，改常量两侧一起变，用例永远绿
        assertEquals(1.2, latSpanM, 0.01)
    }

    @Test
    fun squareIsCenteredOnThePoint() {
        val center = g(29.6, 114.4)
        val ring = SpotArGeometry.squareAround(center)
        val latCenter = (ring.maxOf { it.latitude } + ring.minOf { it.latitude }) / 2.0
        val lonCenter = (ring.maxOf { it.longitude } + ring.minOf { it.longitude }) / 2.0
        assertEquals(center.latitude, latCenter, 1e-9)
        assertEquals(center.longitude, lonCenter, 1e-9)
    }

    @Test
    fun lineStaysOpenPolyline() {
        // 赤道附近 0.001° 经度 ≈ 111.3m 的东西向线段
        val line = listOf(g(0.0, 114.400), g(0.0, 114.401))
        val shape = SpotArGeometry.shapeFor(FeatureType.LINE, line)!!

        assertFalse("线必须是开放折线：闭合后描边会凭空多一条横穿画面的假边", shape.closed)
        // 顶点原样保留：不再展开成"两侧顶点 + 闭合点"
        assertEquals(2, shape.points.size)
        assertEquals(line, shape.points)
    }

    @Test
    fun polylineKeepsEveryVertex() {
        val line = listOf(g(0.0, 114.400), g(0.0005, 114.401), g(0.001, 114.402))
        val shape = SpotArGeometry.shapeFor(FeatureType.LINE, line)!!
        assertEquals(3, shape.points.size)
        assertFalse(shape.closed)
    }

    /**
     * 空心走廊的根因断言：r52 的 `ribbon` 会把每个顶点沿法线推开 ±0.35m，
     * 于是"一条线"变成"两条平行边"。现在线宽只由屏幕上的描边决定，
     * **地理坐标不许有任何横向偏移**。
     */
    @Test
    fun lineIsNotWidenedPerpendicularToItsDirection() {
        val lat = 29.6
        val line = listOf(g(lat, 114.400), g(lat, 114.401))
        val shape = SpotArGeometry.shapeFor(FeatureType.LINE, line)!!
        val maxOffsetM = shape.points.maxOf { abs(it.latitude - lat) } * metersPerDegLat
        assertEquals("线的顶点不许偏离原折线（否则又变成两条边）", 0.0, maxOffsetM, 1e-6)
    }

    @Test
    fun singlePointLineFallsBackToSquare() {
        val shape = SpotArGeometry.shapeFor(FeatureType.LINE, listOf(g(29.6, 114.4)))!!
        // 退化数据（LineString 只有一个坐标）：按点处理，至少能看见
        assertTrue(shape.closed)
        assertEquals(5, shape.points.size)
    }

    @Test
    fun degenerateLineWithRepeatedVertexDoesNotProduceNaN() {
        val line = listOf(g(29.6, 114.4), g(29.6, 114.4))
        val shape = SpotArGeometry.shapeFor(FeatureType.LINE, line)!!
        assertTrue(shape.points.all { it.latitude.isFinite() && it.longitude.isFinite() })
        // 两个点完全重合 → 去掉重复后只剩一个 → 退回点方框
        assertTrue(shape.closed)
        assertEquals(5, shape.points.size)
    }

    @Test
    fun repeatedVerticesInsideLineAreCollapsed() {
        val line = listOf(g(29.6, 114.400), g(29.6, 114.400), g(29.6, 114.401))
        val shape = SpotArGeometry.shapeFor(FeatureType.LINE, line)!!
        assertEquals(2, shape.points.size)
        assertFalse(shape.closed)
    }

    @Test
    fun polygonKeepsItsOwnRule() {
        val triangle = listOf(g(30.0, 100.0), g(30.0, 101.0), g(31.0, 101.0))
        val shape = SpotArGeometry.shapeFor(FeatureType.POLYGON, triangle)!!
        assertTrue(shape.closed)
        assertEquals(triangle, shape.points)
        assertNull(
            SpotArGeometry.shapeFor(
                FeatureType.POLYGON,
                listOf(g(30.0, 100.0), g(31.0, 101.0)),
            )
        )
    }

    @Test
    fun invalidCoordinatesAreDropped() {
        val shape = SpotArGeometry.shapeFor(
            FeatureType.LINE,
            listOf(g(Double.NaN, 114.4), g(29.6, 114.4)),
        )
        // 过滤掉 NaN 后只剩 1 个点 → 按退化点处理，但绝不能是 NaN
        assertNotNull(shape)
        assertTrue(shape!!.points.all { it.latitude.isFinite() })
        assertEquals(5, shape.points.size)
    }

    @Test
    fun emptyInputGivesNothing() {
        assertNull(SpotArGeometry.shapeFor(FeatureType.POINT, emptyList()))
        assertNull(SpotArGeometry.shapeFor(FeatureType.LINE, emptyList()))
        assertNull(SpotArGeometry.shapeFor(FeatureType.POLYGON, emptyList()))
    }

    @Test
    fun renderableThresholdFollowsShape() {
        // 闭合环 3 点起、开放折线 2 点起——这是 ArOverlaySwitch 判据的下限来源
        assertFalse(ArSpotShape(points = listOf(g(1.0, 1.0), g(1.0, 1.1)), closed = true).isRenderable)
        assertTrue(ArSpotShape(points = listOf(g(1.0, 1.0), g(1.0, 1.1)), closed = false).isRenderable)
        assertFalse(ArSpotShape(points = listOf(g(1.0, 1.0)), closed = false).isRenderable)
        assertEquals(3, ArSpotShape(emptyList(), closed = true).minVertices)
        assertEquals(2, ArSpotShape(emptyList(), closed = false).minVertices)
    }
}
