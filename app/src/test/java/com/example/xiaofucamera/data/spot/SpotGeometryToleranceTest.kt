package com.example.xiaofucamera.data.spot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 面要素二级边界距离判定（v0.2.1 面容差批复）单测：
 * 窄条边缘命中 / 相邻不误选（唯一性检查）/ 退化环跳过 / zoom 守卫。
 *
 * 场景标定自林场真实数据：573 有效要素全部为线状窄条（中位平均宽 3.5m），
 * 此处用 19m 宽 × 1.1km 长的窄条 + 19m 间隙的相邻窄条复现该形态。
 * 坐标取 lat 30°：1° lat ≈ 111320m，1° lon ≈ 96418m。
 */
class SpotGeometryToleranceTest {

    // ---- 测试几何 ----
    // 窄条 A：lon 114.0000→114.0002（≈19.3m 宽），lat 30.0000→30.0100（≈1113m 长）
    private val stripA = floatArrayOf(
        114.0000f, 30.0000f,
        114.0002f, 30.0000f,
        114.0002f, 30.0100f,
        114.0000f, 30.0100f,
    )
    // 窄条 B：与 A 平行，左缘 114.0004（A 右缘 114.0002 与 B 左缘间隙 ≈19.3m）
    private val stripB = floatArrayOf(
        114.0004f, 30.0000f,
        114.0006f, 30.0000f,
        114.0006f, 30.0100f,
        114.0004f, 30.0100f,
    )
    // 退化环（零面积）：四个同点
    private val degenerate = floatArrayOf(
        115.0000f, 30.0000f,
        115.0000f, 30.0000f,
        115.0000f, 30.0000f,
        115.0000f, 30.0000f,
    )
    // 点要素（ring.size==2）
    private val pointFeature = floatArrayOf(115.5000f, 30.5000f)

    private fun buildStore(): SpotGeometryStore {
        val rings = listOf(stripA, stripB, degenerate, pointFeature)
        val mbrs = rings.map { ring ->
            var minX = Float.POSITIVE_INFINITY; var minY = Float.POSITIVE_INFINITY
            var maxX = Float.NEGATIVE_INFINITY; var maxY = Float.NEGATIVE_INFINITY
            for (i in ring.indices step 2) {
                minX = minOf(minX, ring[i]); maxX = maxOf(maxX, ring[i])
                minY = minOf(minY, ring[i + 1]); maxY = maxOf(maxY, ring[i + 1])
            }
            floatArrayOf(minX, minY, maxX, maxY)
        }
        val centroids = DoubleArray(rings.size * 2)
        rings.forEachIndexed { i, ring ->
            var sx = 0.0; var sy = 0.0
            val n = ring.size / 2
            for (j in ring.indices step 2) { sx += ring[j]; sy += ring[j + 1] }
            centroids[2 * i] = sx / n
            centroids[2 * i + 1] = sy / n
        }
        return SpotGeometryStore(
            featureCount = rings.size,
            rings = rings,
            mbrs = mbrs,
            centroids = centroids,
            recordOffsets = IntArray(rings.size),
            recordContentLens = IntArray(rings.size),
            shpPath = null,
            prjWkt = null,
        )
    }

    /** 1) 窄条边缘命中：tap 在条 A 左缘外 ≈4.8m（< 12m 容差）→ 命中 A。 */
    @Test
    fun narrowStrip_edgeWithinTolerance_hits() {
        val store = buildStore()
        // 0.00005° lon ≈ 4.8m（lat 30）
        val idx = store.hitTest(
            latitude = 30.005, longitude = 113.99995, polygonToleranceMeters = 12.0
        )
        assertEquals(0, idx)
    }

    /** 1b) 边缘外超容差（≈19m）→ 不命中。 */
    @Test
    fun narrowStrip_edgeBeyondTolerance_misses() {
        val store = buildStore()
        // 0.0002° lon ≈ 19.3m > 12m 容差
        val idx = store.hitTest(
            latitude = 30.005, longitude = 113.9998, polygonToleranceMeters = 12.0
        )
        assertNull(idx)
    }

    /** 2) 相邻不误选：tap 在两窄条间隙正中（各距 ≈9.6m）→ 唯一性不满足 → 不命中。 */
    @Test
    fun adjacentStrips_gapMidpoint_uniquenessFails_noHit() {
        val store = buildStore()
        // 114.0003：距 A 右缘与 B 左缘各 ≈9.6m，best×2 > second → 放弃
        val idx = store.hitTest(
            latitude = 30.005, longitude = 114.0003, polygonToleranceMeters = 12.0
        )
        assertNull(idx)
    }

    /** 2b) 间隙偏向一侧（距 A ≈2.4m、B ≈16.9m）→ A 显著胜出 → 命中 A。 */
    @Test
    fun adjacentStrips_skewedToStripA_hitsA() {
        val store = buildStore()
        // 114.000225：距 A 右缘 0.000025° ≈ 2.4m，距 B 左缘 ≈16.9m
        val idx = store.hitTest(
            latitude = 30.005, longitude = 114.000225, polygonToleranceMeters = 12.0
        )
        assertEquals(0, idx)
    }

    /** 3) 退化环（零面积）跳过：tap 恰在退化环坐标上，容差内也不命中。 */
    @Test
    fun degenerateRing_skipped_noHit() {
        val store = buildStore()
        val idx = store.hitTest(
            latitude = 30.0, longitude = 115.0, polygonToleranceMeters = 12.0
        )
        assertNull(idx)
    }

    /** 4) zoom 守卫：TapTolerance 在 zoom<10 返回 0（禁用容差拾取），store 收 0 → 只剩精确 PIP。 */
    @Test
    fun zoomGuard_belowZoom10_toleranceDisabled() {
        assertEquals(
            0.0, TapTolerance.polygonToleranceMeters(30.0, zoom = 9.0, density = 3f), 1e-9
        )
        assertEquals(
            0.0, TapTolerance.pointToleranceMeters(30.0, zoom = 3.0, density = 3f), 1e-9
        )
        assertTrue(TapTolerance.polygonToleranceMeters(30.0, zoom = 10.0, density = 3f) > 0.0)
        // store 层：tolerance=0 时边界外 tap 不命中（守卫生效等价验证）
        val store = buildStore()
        assertNull(
            store.hitTest(latitude = 30.005, longitude = 113.99995, polygonToleranceMeters = 0.0)
        )
    }

    /** 回归护栏：窄条内部精确 PIP 仍命中（容差管线不得影响精确判定）。 */
    @Test
    fun pipInsideStrip_stillHits() {
        val store = buildStore()
        val idx = store.hitTest(latitude = 30.005, longitude = 114.0001)
        assertEquals(0, idx)
    }

    /** 回归护栏：点要素容差命中不受面容差参数影响。 */
    @Test
    fun pointFeature_toleranceStillWorks() {
        val store = buildStore()
        // 距点 (115.5, 30.5) ≈ 11m（0.0001° lat）
        val idx = store.hitTest(
            latitude = 30.5001, longitude = 115.5, pointToleranceMeters = 15.0
        )
        assertEquals(3, idx)
    }
}
