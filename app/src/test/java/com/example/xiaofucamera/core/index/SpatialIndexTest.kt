package com.example.xiaofucamera.core.index

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.MapFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 两个空间索引的共同契约测试（r56b 夜）。
 *
 * 为什么用「同一组断言跑两个实现」：A/B 的前提是两个候选**语义完全一致**，
 * 否则"网格候选 6 个、树候选 60 个"可能只是口径不同（一个含边界一个不含、
 * 一个按容差外扩一个没扩），选型结论就成了假的。所以这里先用暴力法当裁判，
 * 把两者钉在同一份候选集上，再去比性能。
 */
class SpatialIndexTest {

    // ---------------- 共用夹具 ----------------

    /** 矩形面：以 (lon,lat) 为中心、边长 [sizeDeg] 度。 */
    private fun box(
        lon: Double,
        lat: Double,
        sizeDeg: Double = 0.001,
        name: String = "f",
    ): MapFeature {
        val h = sizeDeg / 2.0
        return MapFeature(
            name = name,
            type = FeatureType.POLYGON,
            coordinates = listOf(
                GeoCoordinate(lat - h, lon - h),
                GeoCoordinate(lat - h, lon + h),
                GeoCoordinate(lat + h, lon + h),
                GeoCoordinate(lat + h, lon - h),
                GeoCoordinate(lat - h, lon - h),
            ),
        )
    }

    private fun point(lon: Double, lat: Double): MapFeature = MapFeature(
        name = "p",
        type = FeatureType.POINT,
        coordinates = listOf(GeoCoordinate(lat, lon)),
    )

    private fun both(): List<Pair<String, SpatialIndex>> = listOf(
        "grid" to GridSpatialIndex(),
        "strtree" to StrTreeSpatialIndex(),
    )

    /** 暴力法：与索引同口径（MBR 与查询矩形相交，含边界）。 */
    private fun brute(features: List<MapFeature>, lat: Double, lon: Double, tol: Double): Set<Int> {
        val rect = QueryRect.of(lat, lon, tol)
        val out = HashSet<Int>()
        features.forEachIndexed { i, f ->
            val b = f.bbox() ?: return@forEachIndexed
            if (QueryRect.intersects(b, rect)) out.add(i)
        }
        return out
    }

    private fun collect(index: SpatialIndex, lat: Double, lon: Double, tol: Double): List<Int> {
        val out = ArrayList<Int>()
        index.forEachCandidate(lat, lon, tol) { out.add(it) }
        return out
    }

    // ---------------- 一致性 ----------------

    @Test
    fun `两个索引的候选集与暴力法逐点一致`() {
        val rnd = Random(20261203)
        val features = ArrayList<MapFeature>()
        // 100 个 0.001° 小面 + 20 个 0.05° 大面（跨格/跨叶）+ 20 个点
        repeat(100) { features.add(box(114.0 + rnd.nextDouble() * 0.5, 29.5 + rnd.nextDouble() * 0.3)) }
        repeat(20) { features.add(box(114.0 + rnd.nextDouble() * 0.5, 29.5 + rnd.nextDouble() * 0.3, 0.05)) }
        repeat(20) { features.add(point(114.0 + rnd.nextDouble() * 0.5, 29.5 + rnd.nextDouble() * 0.3)) }

        for ((name, index) in both()) {
            index.build(features)
            for (k in 0 until 200) {
                val lat = 29.5 + rnd.nextDouble() * 0.3
                val lon = 114.0 + rnd.nextDouble() * 0.5
                val tol = if (k % 2 == 0) 0.0 else 30.0
                val expect = brute(features, lat, lon, tol)
                val actual = collect(index, lat, lon, tol).toSet()
                assertEquals("$name 第 $k 个查询点候选集不一致", expect, actual)
            }
        }
    }

    @Test
    fun `候选下标不重复（跨格要素只回调一次）`() {
        // 0.05° 的面在 0.001° 的要素群里会跨很多格：不去重就会重复回调
        val features = ArrayList<MapFeature>()
        repeat(200) { features.add(box(114.0 + (it % 20) * 0.01, 29.5 + (it / 20) * 0.01)) }
        features.add(box(114.1, 29.55, 0.05, "big"))
        for ((name, index) in both()) {
            index.build(features)
            val hits = collect(index, 29.55, 114.1, 0.0)
            assertEquals("$name 出现重复候选：$hits", hits.size, hits.toSet().size)
            assertTrue("$name 应命中大面", hits.contains(features.lastIndex))
        }
    }

    // ---------------- 边界 ----------------

    @Test
    fun `空图层查询不崩且无候选`() {
        for ((name, index) in both()) {
            index.build(emptyList())
            assertEquals("$name size 应为 0", 0, index.size)
            assertEquals("$name 空图层应有 0 候选", 0, collect(index, 29.5, 114.0, 0.0).size)
        }
    }

    @Test
    fun `空几何要素被过滤，size 与 features 下标不错位`() {
        val features = listOf(
            box(114.0, 29.5),
            MapFeature(name = "empty", type = FeatureType.POLYGON, coordinates = emptyList()),
            box(114.01, 29.5),
        )
        for ((name, index) in both()) {
            index.build(features)
            assertEquals("$name 只应索引 2 个要素", 2, index.size)
            // 第 3 个要素（下标 2）仍要能查到 —— 过滤掉中间那个不能把下标挤掉
            assertEquals("$name 下标错位", listOf(2), collect(index, 29.5, 114.01, 0.0))
        }
    }

    @Test
    fun `边界含——点在 MBR 边上算命中`() {
        // 面中心 (114.0, 29.5)、边长 0.002 → 边在 113.999 / 114.001
        val features = listOf(box(114.0, 29.5, 0.002))
        for ((name, index) in both()) {
            index.build(features)
            assertEquals("$name 左边界", listOf(0), collect(index, 29.5, 113.999, 0.0))
            assertEquals("$name 上边界", listOf(0), collect(index, 29.501, 114.0, 0.0))
            assertEquals("$name 界外", 0, collect(index, 29.5, 114.002, 0.0).size)
        }
    }

    @Test
    fun `容差把查询矩形外扩，24dp 吸附生效`() {
        // 面右上角在 (114.001, 29.501)，点选点在其右侧 20m 处
        val features = listOf(box(114.0, 29.5, 0.002))
        for ((name, index) in both()) {
            index.build(features)
            val lat = 29.5
            val lon = 114.001 + 20.0 / (111_320.0 * Math.cos(Math.toRadians(lat)))
            assertEquals("$name 无容差不应命中", 0, collect(index, lat, lon, 0.0).size)
            assertEquals("$name 30m 容差应命中", listOf(0), collect(index, lat, lon, 30.0))
        }
    }

    @Test
    fun `退化单点图层可建可查`() {
        val features = listOf(point(114.0, 29.5), point(114.0, 29.5))
        for ((name, index) in both()) {
            index.build(features)
            assertEquals("$name 单点图层应命中 2 个", setOf(0, 1), collect(index, 29.5, 114.0, 0.0).toSet())
        }
    }

    // ---------------- 网格专有 ----------------

    @Test
    fun `网格超限表——跨格超过阈值的巨要素仍能命中`() {
        val features = ArrayList<MapFeature>()
        repeat(100) { features.add(box(114.0 + (it % 10) * 0.002, 29.5 + (it / 10) * 0.002, 0.001)) }
        // 巨面：覆盖整个范围，必然跨格远超 16
        features.add(box(114.01, 29.51, 0.2, "giant"))
        val index = GridSpatialIndex(targetPerCell = 4, maxCellsPerFeature = 16)
        index.build(features)
        assertTrue("巨面应进超限表", index.overflowCount >= 1)
        assertTrue("巨面必须能命中", collect(index, 29.51, 114.01, 0.0).contains(features.lastIndex))
    }

    @Test
    fun `网格阈值调大后超限表变小、登记数变大`() {
        val features = ArrayList<MapFeature>()
        repeat(100) { features.add(box(114.0 + (it % 10) * 0.002, 29.5 + (it / 10) * 0.002, 0.001)) }
        features.add(box(114.01, 29.51, 0.2, "giant"))
        val strict = GridSpatialIndex(targetPerCell = 4, maxCellsPerFeature = 4).also { it.build(features) }
        val loose = GridSpatialIndex(targetPerCell = 4, maxCellsPerFeature = 4096).also { it.build(features) }
        assertTrue("阈值收紧后超限表不该变短", strict.overflowCount >= loose.overflowCount)
        assertTrue("阈值放宽后登记数应增加", loose.registrationCount > strict.registrationCount)
        // 两种参数下候选集都必须一致 —— 阈值只影响性能，不影响正确性
        assertEquals(
            collect(strict, 29.51, 114.01, 0.0).toSet(),
            collect(loose, 29.51, 114.01, 0.0).toSet(),
        )
    }

    // ---------------- STRtree 专有 ----------------

    @Test
    fun `STRtree build 后插入抛异常（半静态红线）`() {
        val index = StrTreeSpatialIndex()
        index.build(listOf(box(114.0, 29.5)))
        val thrown = runCatching { index.insert(box(114.1, 29.6)) }.exceptionOrNull()
        assertTrue("应抛 IllegalStateException，实际 $thrown", thrown is IllegalStateException)
    }

    @Test
    fun `STRtree build 前插入的要素参与打包`() {
        val index = StrTreeSpatialIndex()
        index.insert(box(114.2, 29.7))
        index.build(listOf(box(114.0, 29.5)))
        assertEquals("插入的要素应进树", 2, index.size)
        assertEquals("插入的要素应可命中", listOf(1), collect(index, 29.7, 114.2, 0.0))
    }

    @Test
    fun `STRtree 节点容量非法即失败`() {
        val thrown = runCatching { StrTreeSpatialIndex(nodeCapacity = 1) }.exceptionOrNull()
        assertTrue("应抛 IllegalArgumentException，实际 $thrown", thrown is IllegalArgumentException)
    }

    // ---------------- 共同：重建 ----------------

    @Test
    fun `重建覆盖旧结构`() {
        for ((name, index) in both()) {
            index.build(listOf(box(114.0, 29.5)))
            assertEquals("$name 首次命中", listOf(0), collect(index, 29.5, 114.0, 0.0))
            index.build(listOf(box(114.3, 29.8), box(114.4, 29.9)))
            assertEquals("$name 旧要素应消失", 0, collect(index, 29.5, 114.0, 0.0).size)
            assertEquals("$name 新要素应命中", listOf(0), collect(index, 29.8, 114.3, 0.0))
        }
    }

    @Test
    fun `memoryBytes 随要素数增长且非零`() {
        for ((name, index) in both()) {
            index.build(List(50) { box(114.0 + it * 0.001, 29.5) })
            val small = index.memoryBytes
            index.build(List(500) { box(114.0 + it * 0.0001, 29.5) })
            val big = index.memoryBytes
            assertTrue("$name 内存估算应为正", small > 0)
            assertTrue("$name 内存估算应随规模增长：$small → $big", big > small)
        }
    }

    @Test
    fun `size 与可查询要素数一致`() {
        val features = List(37) { box(114.0 + it * 0.001, 29.5) }
        for ((name, index) in both()) {
            index.build(features)
            assertEquals("$name size", 37, index.size)
            assertFalse("$name 不应有额外候选", collect(index, 29.5, 114.0, 0.0).isEmpty())
        }
    }
}
