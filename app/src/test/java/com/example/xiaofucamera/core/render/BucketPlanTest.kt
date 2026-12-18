package com.example.xiaofucamera.core.render

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LineType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.PointShape
import com.example.xiaofucamera.domain.model.SymbolSet
import com.example.xiaofucamera.domain.model.SymbolStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * r56c 分桶规划 / 视口裁剪 / 抽样（纯 JVM）。
 *
 * 这些断言对应三类**会画错**的缺陷：
 * 1. 桶键漏字段 → 实线层变虚线、大点小点混画；
 * 2. 子路径串线 → 两个图斑之间连出一条假线（现场最难解释的观感 bug）；
 * 3. 抽样不均 → 只画屏幕一角，看起来像"数据丢了一半"。
 */
class BucketPlanTest {

    // ------------------------------------------------------------ 测试工具

    private fun poly(id: String, lat: Double, lon: Double, n: Int = 3, style: com.example.xiaofucamera.domain.model.FeatureStyle? = null): MapFeature =
        MapFeature(
            id = id,
            name = id,
            type = FeatureType.POLYGON,
            coordinates = (0 until n).map {
                GeoCoordinate(lat + it * 0.001, lon + it * 0.001)
            },
            style = style,
        )

    private fun point(id: String, lat: Double, lon: Double): MapFeature =
        MapFeature(
            id = id,
            name = id,
            type = FeatureType.POINT,
            coordinates = listOf(GeoCoordinate(lat, lon)),
        )

    private fun line(id: String, lat: Double, lon: Double): MapFeature =
        MapFeature(
            id = id,
            name = id,
            type = FeatureType.LINE,
            coordinates = listOf(GeoCoordinate(lat, lon), GeoCoordinate(lat + 0.01, lon + 0.01)),
        )

    /** 线性假投影：1 度 = 100px（规划器不关心投影是否真实，只关心「有没有投影」）。 */
    private val linear = ScreenProjector { lat, lon, out ->
        out[0] = (lon * 100).toFloat()
        out[1] = (lat * 100).toFloat()
    }

    private fun styleSet(style: SymbolStyle) = SymbolSet(defaultStyle = style)

    // ------------------------------------------------------- RenderStyleKey

    @Test
    fun `老图层 - 面与线进合并桶 - 点走点位`() {
        val polygon = legacyOf(poly("p", 29.0, 114.0))
        assertEquals(DrawMode.BUCKET, RenderStyleKey.of(FeatureType.POLYGON, polygon).drawMode)

        val line = legacyOf(
            MapFeature(
                id = "l", name = "l", type = FeatureType.LINE,
                coordinates = listOf(GeoCoordinate(29.0, 114.0), GeoCoordinate(29.1, 114.1)),
            )
        )
        assertEquals(DrawMode.BUCKET, RenderStyleKey.of(FeatureType.LINE, line).drawMode)

        val pt = legacyOf(point("pt", 29.0, 114.0))
        assertEquals(DrawMode.POINT_MARK, RenderStyleKey.of(FeatureType.POINT, pt).drawMode)
    }

    private fun legacyOf(f: MapFeature) =
        com.example.xiaofucamera.core.symbol.SymbolResolver.legacy(f, -43230, 2f)

    @Test
    fun `方点进桶 - 圆点与图标走点位`() {
        val square = com.example.xiaofucamera.core.symbol.SymbolResolver.resolve(
            styleSet(SymbolStyle(pointShape = PointShape.SQUARE)), point("s", 29.0, 114.0), -43230, 2f
        )
        assertEquals(DrawMode.BUCKET, RenderStyleKey.of(FeatureType.POINT, square).drawMode)

        val icon = com.example.xiaofucamera.core.symbol.SymbolResolver.resolve(
            styleSet(SymbolStyle(pointShape = PointShape.ICON, pointIcon = "ic_poi_x")),
            point("i", 29.0, 114.0), -43230, 2f
        )
        assertEquals(DrawMode.POINT_MARK, RenderStyleKey.of(FeatureType.POINT, icon).drawMode)
    }

    @Test
    fun `虚线线要素走逐要素路径 - 不进合并桶`() {
        // 注意：**面边框恒 SOLID**（r55b 决定，strokePaint 跨要素复用会继承虚线相位），
        // 所以"虚线"只可能出现在 LINE 上。用面来测这条会得到 BUCKET，那是正确行为。
        val dashed = com.example.xiaofucamera.core.symbol.SymbolResolver.resolve(
            styleSet(SymbolStyle(lineType = LineType.DASH_DOT)), line("d", 29.0, 114.0), -43230, 2f
        )
        assertEquals(DrawMode.DASHED, RenderStyleKey.of(FeatureType.LINE, dashed).drawMode)
    }

    @Test
    fun `桶键必须区分线型 - 否则虚线层会整层变实线`() {
        val solid = com.example.xiaofucamera.core.symbol.SymbolResolver.resolve(
            styleSet(SymbolStyle(lineType = LineType.SOLID)), line("a", 29.0, 114.0), -43230, 2f
        )
        val dashed = com.example.xiaofucamera.core.symbol.SymbolResolver.resolve(
            styleSet(SymbolStyle(lineType = LineType.DASHED)), line("a", 29.0, 114.0), -43230, 2f
        )
        assertTrue(RenderStyleKey.of(FeatureType.LINE, solid) != RenderStyleKey.of(FeatureType.LINE, dashed))
    }

    // --------------------------------------------------------- ViewportCuller

    @Test
    fun `裁剪返回原始下标且保持升序`() {
        val features = listOf(
            poly("a", 10.0, 10.0),   // 0 在外
            poly("b", 29.6, 114.5),  // 1 在内
            poly("c", 29.61, 114.51),// 2 在内
            poly("d", 40.0, 120.0),  // 3 在外
        )
        val bounds = GeoBounds(29.0, 114.0, 30.0, 115.0)
        val idx = ViewportCuller.visibleIndices(features, bounds)
        assertEquals(listOf(1, 2), idx.toList())
    }

    @Test
    fun `空几何不参与裁剪`() {
        val empty = MapFeature(
            id = "e", name = "e", type = FeatureType.POLYGON, coordinates = emptyList()
        )
        val idx = ViewportCuller.visibleIndices(listOf(empty, poly("b", 29.6, 114.5)), GeoBounds(29.0, 114.0, 30.0, 115.0))
        assertEquals(listOf(1), idx.toList())
    }

    @Test
    fun `全部在视口外时返回空数组而不是 null`() {
        val idx = ViewportCuller.visibleIndices(listOf(poly("a", 10.0, 10.0)), GeoBounds(29.0, 114.0, 30.0, 115.0))
        assertEquals(0, idx.size)
    }

    // ---------------------------------------------------------- SamplePlanner

    @Test
    fun `未超上限时不抽样`() {
        assertEquals((0 until 10).toList(), SamplePlanner.keepIndices(10, 10).toList())
        assertEquals((0 until 10).toList(), SamplePlanner.keepIndices(10, 100).toList())
        assertEquals((0 until 10).toList(), SamplePlanner.keepIndices(10, 0).toList())
    }

    @Test
    fun `等间隔取样且首尾都留`() {
        val keep = SamplePlanner.keepIndices(100, 4)
        assertEquals(4, keep.size)
        // step = 25 → 12, 37, 62, 87
        assertEquals(listOf(12, 37, 62, 87), keep.toList())
    }

    @Test
    fun `取样下标严格递增且不重复`() {
        val keep = SamplePlanner.keepIndices(997, 37)
        assertEquals(37, keep.size)
        for (i in 1 until keep.size) assertTrue(keep[i] > keep[i - 1])
        assertTrue(keep.last() < 997)
    }

    // ---------------------------------------------------------- VisibleSampler

    @Test
    fun `顶点在预算内一个都不抽`() {
        val features = (0 until 10).map { poly("p$it", 29.6, 114.5, n = 10) }
        val visible = IntArray(10) { it }
        val r = VisibleSampler.sample(visible, features, maxVertices = 1000)
        assertEquals(10, r.indices.size)
        assertEquals(0, r.sampledOut)
        assertEquals(100, r.vertices)
    }

    @Test
    fun `超预算按顶点比例抽样`() {
        // 1000 要素 × 10 顶点 = 10000 顶点，预算 5000 → 保留一半
        val features = (0 until 1000).map { poly("p$it", 29.6, 114.5, n = 10) }
        val visible = IntArray(1000) { it }
        val r = VisibleSampler.sample(visible, features, maxVertices = 5000)
        assertEquals(500, r.indices.size)
        assertEquals(500, r.sampledOut)
        assertEquals(10000, r.vertices)
    }

    @Test
    fun `可见集本身小于下限时不抽样 - 十个要素没有抽的必要`() {
        val features = (0 until 10).map { poly("p$it", 29.6, 114.5, n = 10) }
        val r = VisibleSampler.sample(IntArray(10) { it }, features, maxVertices = 50)
        assertEquals(10, r.indices.size)
        assertEquals(0, r.sampledOut)
    }

    @Test
    fun `抽样保留数不低于下限 - 宁可慢也不能空屏`() {
        val features = (0 until 1000).map { point("p$it", 29.6, 114.5) }
        val visible = IntArray(1000) { it }
        val r = VisibleSampler.sample(visible, features, maxVertices = 1)
        assertEquals(VisibleSampler.MIN_KEEP_FEATURES, r.indices.size)
    }

    @Test
    fun `顶点预算随缩放级递增 - 世界视图最激进`() {
        assertTrue(VisibleSampler.vertexBudget(10.0) < VisibleSampler.vertexBudget(12.0))
        assertTrue(VisibleSampler.vertexBudget(12.0) < VisibleSampler.vertexBudget(14.0))
        assertEquals(VisibleSampler.DEFAULT_MAX_VERTICES, VisibleSampler.vertexBudget(18.0))
        // 世界视图必须压到 10 万顶点量级，否则 1 万图斑全可见时 75ms/帧
        assertEquals(60_000, VisibleSampler.vertexBudget(10.9))
    }

    @Test
    fun `预算为 0 视为不抽样`() {
        val features = (0 until 10).map { poly("p$it", 29.6, 114.5, n = 10) }
        val r = VisibleSampler.sample(IntArray(10) { it }, features, maxVertices = 0)
        assertEquals(10, r.indices.size)
    }

    // --------------------------------------------------------- SnapshotPlanner

    @Test
    fun `同一样式的面合并成一个桶 - 每个要素一个子路径`() {
        val features = listOf(poly("a", 29.0, 114.0, n = 3), poly("b", 29.5, 114.5, n = 3))
        val plan = SnapshotPlanner.plan(
            features, intArrayOf(0, 1), symbol = null, defaultColor = -43230,
            density = 2f, projector = linear,
        )
        assertEquals(1, plan.buckets.size)
        val g = plan.buckets[0]
        assertEquals(2, g.subPathCount)
        assertEquals(2, g.featureCount)
        assertEquals(12, g.coords.size) // 2 要素 × 3 顶点 × 2
        assertEquals(0, g.starts[0])
        assertEquals(6, g.starts[1])
        assertEquals(0, plan.dashed.size)
        assertEquals(0, plan.marks.size)
    }

    @Test
    fun `不同描边色的面必须分成两个桶`() {
        val features = listOf(
            poly("a", 29.0, 114.0, style = com.example.xiaofucamera.domain.model.FeatureStyle(strokeColor = 0xFFFF0000.toInt())),
            poly("b", 29.5, 114.5, style = com.example.xiaofucamera.domain.model.FeatureStyle(strokeColor = 0xFF00FF00.toInt())),
        )
        val plan = SnapshotPlanner.plan(
            features, intArrayOf(0, 1), symbol = null, defaultColor = -43230,
            density = 2f, projector = linear,
        )
        assertEquals(2, plan.buckets.size)
    }

    @Test
    fun `投影结果落在子路径起点上 - 防止跨要素连假线`() {
        val features = listOf(poly("a", 29.0, 114.0, n = 2), poly("b", 30.0, 115.0, n = 2))
        val plan = SnapshotPlanner.plan(
            features, intArrayOf(0, 1), symbol = null, defaultColor = -43230,
            density = 2f, projector = linear,
        )
        val g = plan.buckets[0]
        // 第 0 个子路径起点 = 要素 a 的第 0 个顶点（114.0, 29.0）→ (11400, 2900)
        assertEquals(11400f, g.coords[0], 1e-3f)
        assertEquals(2900f, g.coords[1], 1e-3f)
        // 第 1 个子路径起点 = 要素 b 的第 0 个顶点（115.0, 30.0）→ (11500, 3000)
        assertEquals(11500f, g.coords[g.starts[1]], 1e-3f)
        assertEquals(3000f, g.coords[g.starts[1] + 1], 1e-3f)
    }

    @Test
    fun `虚线与实线分到不同集合`() {
        val features = listOf(line("a", 29.0, 114.0), line("b", 29.5, 114.5))
        val plan = SnapshotPlanner.plan(
            features, intArrayOf(0, 1),
            symbol = styleSet(SymbolStyle(lineType = LineType.DASHED)),
            defaultColor = -43230, density = 2f, projector = linear,
        )
        assertEquals(0, plan.buckets.size)
        assertEquals(1, plan.dashed.size)
        assertEquals(2, plan.dashed[0].subPathCount)
    }

    @Test
    fun `点要素进点位集合 - 一个坐标一个子路径`() {
        val multi = MapFeature(
            id = "m", name = "m", type = FeatureType.POINT,
            coordinates = listOf(GeoCoordinate(29.0, 114.0), GeoCoordinate(29.1, 114.1)),
        )
        val plan = SnapshotPlanner.plan(
            listOf(multi), intArrayOf(0), symbol = null, defaultColor = -43230,
            density = 2f, projector = linear,
        )
        assertEquals(1, plan.marks.size)
        assertEquals(2, plan.marks[0].subPathCount)
        assertEquals(2, plan.marks[0].vertexCount)
    }

    @Test
    fun `取消时立即返回且不带任何几何`() {
        val features = (0 until 100).map { poly("p$it", 29.6, 114.5) }
        val plan = SnapshotPlanner.plan(
            features, IntArray(100) { it }, symbol = null, defaultColor = -43230,
            density = 2f, projector = linear, shouldCancel = { true },
        )
        assertTrue(plan.cancelled)
        assertEquals(0, plan.bucketCount)
        assertEquals(0, plan.plannedFeatures)
    }

    @Test
    fun `桶内抽样时如实记账`() {
        val features = (0 until 10).map { poly("p$it", 29.6, 114.5) }
        val plan = SnapshotPlanner.plan(
            features, IntArray(10) { it }, symbol = null, defaultColor = -43230,
            density = 2f, projector = linear, sampleLimit = 4,
        )
        assertEquals(1, plan.buckets.size)
        assertEquals(4, plan.buckets[0].featureCount)
        assertEquals(6, plan.sampledOut)
        assertEquals(4, plan.plannedFeatures)
    }

    @Test
    fun `空下标不产生任何几何`() {
        val plan = SnapshotPlanner.plan(
            emptyList(), IntArray(0), symbol = null, defaultColor = -43230,
            density = 2f, projector = linear,
        )
        assertEquals(0, plan.bucketCount)
        assertFalse(plan.cancelled)
        assertNotNull(plan.buckets)
    }
}
