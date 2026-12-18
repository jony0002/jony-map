package com.example.xiaofucamera.data.spot

import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.roundToInt

/**
 * R1 点选命中判定（MBR 预筛 → 简化环 PIP → 原始环终判）+ 186k 延迟基准。
 *
 * 开工令硬指标：186k 图斑单次点选（含命中判定全链）> 100ms 必须停下报。
 * 本基准在 JVM 上以 186,239 合成图斑实测算法耗时；真机/模拟器以
 * SpotTap 日志（SpotTap tag）复核含 IO 的端到端耗时。
 */
class SpotGeometryStoreHitTestTest {

    /** 合成网格：cols×rows 个 0.001° 方形图斑，左下 (0,0) 起，行优先编号。 */
    private fun buildGridStore(cols: Int, rows: Int): SpotGeometryStore {
        val n = cols * rows
        val rings = ArrayList<FloatArray?>(n)
        val mbrs = ArrayList<FloatArray?>(n)
        val centroids = DoubleArray(n * 2)
        val offsets = IntArray(n)
        val lens = IntArray(n)
        var idx = 0
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val x0 = c * 0.001f
                val y0 = r * 0.001f
                // 方形环：[lon,lat,...] 逆时针，未闭合（PIP 语义允许）
                rings.add(
                    floatArrayOf(
                        x0, y0, x0 + 0.001f, y0, x0 + 0.001f, y0 + 0.001f, x0, y0 + 0.001f
                    )
                )
                mbrs.add(floatArrayOf(x0, y0, x0 + 0.001f, y0 + 0.001f))
                centroids[idx * 2] = (x0 + 0.0005).toDouble()
                centroids[idx * 2 + 1] = (y0 + 0.0005).toDouble()
                offsets[idx] = 100 + idx * 8
                lens[idx] = 100
                idx++
            }
        }
        return SpotGeometryStore(
            featureCount = n,
            rings = rings,
            mbrs = mbrs,
            centroids = centroids,
            recordOffsets = offsets,
            recordContentLens = lens,
            shpPath = null, // 无 .shp：跳过原始环终判，纯简化环结论（fallback 分支）
            prjWkt = null,
        )
    }

    @Test
    fun `hitTest 命中网格内图斑并返回正确下标`() {
        val store = buildGridStore(430, 433) // 186,190
        val col = 215
        val row = 300
        val idx = store.hitTest(row * 0.001 + 0.0005, col * 0.001 + 0.0005)
        assertEquals(row * 430 + col, idx!!)
    }

    @Test
    fun `hitTest 空白处返回 null`() {
        val store = buildGridStore(10, 10)
        assertNull(store.hitTest(5.0, 5.0)) // 网格只有 0.01° 宽
        assertNull(store.hitTest(-1.0, -1.0))
    }

    @Test
    fun `hitTest 网格右缘外紧邻点不误判`() {
        val store = buildGridStore(10, 10)
        // 网格经度 0..0.01，恰在右缘外 1e-6°（所有 MBR 外）
        assertNull(store.hitTest(0.0005, 0.010 + 1e-6))
    }

    /**
     * ⚠️ 开工令 R1 实测项：186k 图斑点选延迟。JVM 上跑 100 次取最大/均值。
     * 阈值 100ms；超阈值断言失败即「停下报」的自动化形态。
     */
    @Test
    fun `基准 186k 图斑点选延迟低于 100ms`() {
        val cols = 431
        val rows = 432 // 186,192 ≈ 验收基准 186,239
        val store = buildGridStore(cols, rows)
        assertEquals(cols * rows, store.featureCount)

        // 预热（JIT）
        repeat(5) { store.hitTest(it * 0.001 + 0.0005, it * 0.001 + 0.0005) }

        val samples = 100
        var maxMs = 0.0
        var sumMs = 0.0
        repeat(samples) { i ->
            val lat = ((i * 7919) % rows) * 0.001 + 0.0005
            val lon = ((i * 104729) % cols) * 0.001 + 0.0005
            val t0 = System.nanoTime()
            store.hitTest(lat, lon)
            val ms = (System.nanoTime() - t0) / 1e6
            maxMs = maxOf(maxMs, ms)
            sumMs += ms
        }
        println(
            "hitTest 186k 延迟：均值 ${"%.2f".format(sumMs / samples)}ms，" +
                "最大 ${"%.2f".format(maxMs)}ms（n=$samples）"
        )
        assert(maxMs < 100.0) { "186k 点选最大延迟 ${maxMs}ms 超 100ms 阈值" }
    }

    @Test
    fun `pipFloat 与 PointInPolygon 语义一致`() {
        val store = buildGridStore(2, 2)
        val ring = store.simplifiedRing(0)!! // (0,0)-(0.001,0.001) 方形
        assertEquals(
            com.example.xiaofucamera.core.PointInPolygon.isInside(
                ring, 0.0005, 0.0005
            ),
            store.hitTest(0.0005, 0.0005) == 0
        )
    }

    // ---- v0.2.1 第 4 件：点要素屏幕容差命中 ----

    /** 点库合成：lons/lats 逐个 Point 要素，MBR 退化 [x,y,x,y]，行优先编号。 */
    private fun buildPointStore(lons: DoubleArray, lats: DoubleArray): SpotGeometryStore {
        val n = lons.size
        val rings = ArrayList<FloatArray?>(n)
        val mbrs = ArrayList<FloatArray?>(n)
        val centroids = DoubleArray(n * 2)
        val offsets = IntArray(n)
        val lens = IntArray(n)
        for (i in 0 until n) {
            val x = lons[i].toFloat()
            val y = lats[i].toFloat()
            rings.add(floatArrayOf(x, y)) // [lon,lat] 单点环
            mbrs.add(floatArrayOf(x, y, x, y))
            centroids[i * 2] = lons[i]
            centroids[i * 2 + 1] = lats[i]
            offsets[i] = 100 + i * 8
            lens[i] = 100
        }
        return SpotGeometryStore(
            featureCount = n,
            rings = rings,
            mbrs = mbrs,
            centroids = centroids,
            recordOffsets = offsets,
            recordContentLens = lens,
            shpPath = null,
            prjWkt = null,
        )
    }

    @Test
    fun `hitTest 点要素容差半径内命中 超容差不命中`() {
        val store = buildPointStore(doubleArrayOf(116.501), doubleArrayOf(40.370))
        // 偏移 0.0002° 纬度 ≈ 22.3m < 30m 容差 → 命中
        assertEquals(0, store.hitTest(40.370 + 0.0002, 116.501, 30.0))
        // 偏移 0.0005° ≈ 55.7m > 30m 容差 → 不命中
        assertNull(store.hitTest(40.370 + 0.0005, 116.501, 30.0))
        // 容差 0 = 保持 v0.2 旧行为（点要素不可点选）
        assertNull(store.hitTest(40.370, 116.501, 0.0))
        assertNull(store.hitTest(40.370, 116.501))
    }

    @Test
    fun `hitTest 点要素多命中取最近`() {
        // 两点相距 0.0008° 经度（≈68m @lat40），点击点更靠近第二个
        val store = buildPointStore(
            doubleArrayOf(116.500, 116.5008),
            doubleArrayOf(40.370, 40.370),
        )
        // 点击在两点之间偏右：距第二点 0.0002°（≈17m），距第一点 0.0006°（≈51m）
        assertEquals(1, store.hitTest(40.370, 116.5006, 30.0))
    }

    @Test
    fun `hitTest 面要素精确包含优先于点要素容差命中`() {
        // 混合库：0=方形面（含点击点），1=面内的点（容差内）
        val n = 2
        val rings = ArrayList<FloatArray?>(n)
        val mbrs = ArrayList<FloatArray?>(n)
        rings.add(floatArrayOf(0f, 0f, 0.001f, 0f, 0.001f, 0.001f, 0f, 0.001f))
        mbrs.add(floatArrayOf(0f, 0f, 0.001f, 0.001f))
        rings.add(floatArrayOf(0.0005f, 0.0005f))
        mbrs.add(floatArrayOf(0.0005f, 0.0005f, 0.0005f, 0.0005f))
        val store = SpotGeometryStore(
            featureCount = n,
            rings = rings,
            mbrs = mbrs,
            centroids = doubleArrayOf(0.0005, 0.0005, 0.0005, 0.0005),
            recordOffsets = intArrayOf(100, 108),
            recordContentLens = intArrayOf(100, 100),
            shpPath = null,
            prjWkt = null,
        )
        // 面心点击：精确包含（面）优先于邻近（点）
        assertEquals(0, store.hitTest(0.0005, 0.0005, 30.0))
    }

    /**
     * ⚠️ v0.2.1 第 4 件验收项：186k 点库容差点选延迟（t1500 量级防劣化）。
     * 约束条款：矩形预筛先行，距离只对预筛候选算，禁止全量逐点距离。
     * 阈值与面库基准一致（100ms）。
     */
    @Test
    fun `基准 186k 点库容差点选延迟低于 100ms`() {
        val cols = 431
        val rows = 432 // 186,192 点，网格间距 0.001°
        val lons = DoubleArray(cols * rows)
        val lats = DoubleArray(cols * rows)
        var idx = 0
        for (r in 0 until rows) {
            for (c in 0 until cols) {
                lons[idx] = c * 0.001
                lats[idx] = r * 0.001
                idx++
            }
        }
        val store = buildPointStore(lons, lats)
        assertEquals(cols * rows, store.featureCount)

        // 预热（JIT）：点库网格索引首次查询时懒建
        repeat(5) { store.hitTest(it * 0.001 + 0.0002, it * 0.001, 30.0) }

        val samples = 100
        var maxMs = 0.0
        var sumMs = 0.0
        repeat(samples) { i ->
            val r = ((i * 7919) % rows).toDouble()
            val c = ((i * 104729) % cols).toDouble()
            val t0 = System.nanoTime()
            store.hitTest(r * 0.001 + 0.0002, c * 0.001, 30.0)
            val ms = (System.nanoTime() - t0) / 1e6
            maxMs = maxOf(maxMs, ms)
            sumMs += ms
        }
        println(
            "hitTest 186k 点库容差延迟：均值 ${"%.2f".format(sumMs / samples)}ms，" +
                "最大 ${"%.2f".format(maxMs)}ms（n=$samples）"
        )
        assert(maxMs < 100.0) { "186k 点库容差点选最大延迟 ${maxMs}ms 超 100ms 阈值" }
    }

    // ---- 边界容差唯一性（v0.2.1 打磨批次真机林场回归） ----

    /** 单个大方形面：MBR (0.05,0.05)-(0.15,0.15)，网格 0..0.2°/256 格。 */
    private fun buildSingleLargeSquareStore(): SpotGeometryStore {
        val rings = ArrayList<FloatArray?>(1)
        val mbrs = ArrayList<FloatArray?>(1)
        rings.add(floatArrayOf(0.05f, 0.05f, 0.15f, 0.05f, 0.15f, 0.15f, 0.05f, 0.15f))
        mbrs.add(floatArrayOf(0.05f, 0.05f, 0.15f, 0.15f))
        return SpotGeometryStore(
            featureCount = 1,
            rings = rings,
            mbrs = mbrs,
            centroids = doubleArrayOf(0.10, 0.10),
            recordOffsets = intArrayOf(100),
            recordContentLens = intArrayOf(100),
            shpPath = null,
            prjWkt = null,
        )
    }

    /**
     * 真机林场 0 候选问题的修复回归：容差矩形跨多格时，同一跨格要素会
     * 被网格索引重复计入——修复前第二次的相同 minSq 落进 second 分支，
     * best==second 的「假等距」被唯一性检查误拒（best/second 完全相等
     * 16.441m 实锤）；修复后同要素去重，唯一候选应命中。
     */
    @Test
    fun `hitTest 边界容差 跨格要素不因重复计入假等距被拒`() {
        val store = buildSingleLargeSquareStore()
        // tap 在环右边界外 0.0001°（≈11.1m < 30m 容差），环外 → PIP 失败 →
        // 边界容差兜底；tap±容差矩形跨 2 格，要素 MBR 亦跨这 2 格。
        assertEquals(0, store.hitTest(0.1, 0.1501, 0.0, 30.0))
    }

    /**
     * 唯一性口径（nearest×2 ≤ second）对**真等距**仍须拒绝：两个方形面
     * 并排共享上边界，tap 在共享边界中点上方 11m——两要素边界等距，
     * 无法唯一确定目标，宁可要求放大。
     */
    @Test
    fun `hitTest 边界容差 两要素真等距仍拒绝`() {
        val rings = ArrayList<FloatArray?>(2)
        val mbrs = ArrayList<FloatArray?>(2)
        rings.add(floatArrayOf(0.05f, 0.05f, 0.15f, 0.05f, 0.15f, 0.15f, 0.05f, 0.15f))
        mbrs.add(floatArrayOf(0.05f, 0.05f, 0.15f, 0.15f))
        rings.add(floatArrayOf(0.15f, 0.05f, 0.25f, 0.05f, 0.25f, 0.15f, 0.15f, 0.15f))
        mbrs.add(floatArrayOf(0.15f, 0.05f, 0.25f, 0.15f))
        val store = SpotGeometryStore(
            featureCount = 2,
            rings = rings,
            mbrs = mbrs,
            centroids = doubleArrayOf(0.10, 0.10, 0.20, 0.10),
            recordOffsets = intArrayOf(100, 108),
            recordContentLens = intArrayOf(100, 100),
            shpPath = null,
            prjWkt = null,
        )
        // tap 在两方形上边界中点正上方 0.0001°（≈11.1m）：两要素等距 → 不命中
        assertNull(store.hitTest(0.1501, 0.15, 0.0, 30.0))
        // 偏向右侧要素：距 B 边界更近且显著胜出 → 命中 B（下标 1）
        assertEquals(1, store.hitTest(0.1501, 0.20, 0.0, 30.0))
    }

    @Suppress("unused")
    private fun unused(c: GeoCoordinate) = c.longitude.roundToInt()
}
