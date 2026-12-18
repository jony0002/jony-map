package com.example.xiaofucamera.data.spot

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 点/线要素的点选命中（r51 用户报障）。
 *
 * 报障原文："新增 KML 点要素与线要素 …… 无法点选；同文件的面要素正常"。
 * 根因在 [SpotHitTester] 里 `feature.type != POLYGON → 跳过`：命中判定只实现了
 * point-in-polygon，点/线要素根本没有进入判定。
 *
 * 现在：点走"到点的距离 ≤ 24dp 换算的米"，线走"到折线段的最小距离 ≤ 同一阈值"，
 * 命中后**按距离升序**排列（多个同时命中 → 调用方取第一条）。
 *
 * 这里的阈值直接给米（真机由 [TapTolerance.pointToleranceMeters] 按 zoom 换算），
 * 单测只关心"距离与阈值的比较"，不掺 zoom 进去。
 */
class SpotHitTesterPointLineTest {

    /** 1 度纬度 ≈ 111319.49m（WGS84 长半轴 π/180），与 [com.example.xiaofucamera.core.geo.TapDistance] 同源。 */
    private val metersPerDegLat = 111319.49079327358

    private fun northMeters(lat: Double, meters: Double) = lat + meters / metersPerDegLat

    private val tol = 20.0

    private fun point(name: String, lat: Double, lon: Double) = MapFeature(
        name = name,
        type = FeatureType.POINT,
        coordinates = listOf(GeoCoordinate(lat, lon)),
        extendedData = mapOf("fid" to name),
    )

    private fun line(name: String, vararg points: Pair<Double, Double>) = MapFeature(
        name = name,
        type = FeatureType.LINE,
        coordinates = points.map { GeoCoordinate(it.first, it.second) },
        extendedData = mapOf("fid" to name),
    )

    private fun layerOf(vararg features: MapFeature) = MapLayer(
        name = "点线层",
        type = LayerType.KML,
        features = features.toList(),
    )

    private fun hit(layer: MapLayer, lat: Double, lon: Double, tolM: Double = tol) =
        SpotHitTester.hit(
            vectorLayers = emptyList(),
            isLayerActive = { true },
            mapLayers = listOf(layer),
            latitude = lat,
            longitude = lon,
            snapToleranceMeters = tolM,
        )

    // ---- 点要素 ----

    @Test
    fun pointWithinToleranceHits() {
        val layer = layerOf(point("P1", 29.6050, 114.4850))
        val got = hit(layer, northMeters(29.6050, 5.0), 114.4850)
        assertEquals(1, got.size)
        assertEquals("P1", got[0].spotId)
        assertEquals(FeatureType.POINT, got[0].type)
        assertEquals(0, got[0].featureIndex)
    }

    @Test
    fun pointOutsideToleranceMisses() {
        val layer = layerOf(point("P1", 29.6050, 114.4850))
        assertTrue(
            "30m 外不该命中 20m 阈值",
            hit(layer, northMeters(29.6050, 30.0), 114.4850).isEmpty()
        )
    }

    @Test
    fun pointExactlyAtToleranceStillHits() {
        // 边界口径写死为 "≤"：恰好等于阈值算命中，写错一位现场就是"贴着边点不中"
        val layer = layerOf(point("P1", 29.6050, 114.4850))
        val got = hit(layer, northMeters(29.6050, tol), 114.4850)
        assertEquals(1, got.size)
        assertEquals("P1", got[0].spotId)
        // 超过一点点就不行
        assertTrue(hit(layer, northMeters(29.6050, tol + 0.5), 114.4850).isEmpty())
    }

    @Test
    fun pointIsNotSelectableWithoutTolerance() {
        // 容差 0 = 相机页"按当前定位查询"的语义：那里没有手指位置，不该吸附点/线
        val layer = layerOf(point("P1", 29.6050, 114.4850))
        assertTrue(hit(layer, 29.6050, 114.4850, tolM = 0.0).isEmpty())
    }

    // ---- 线要素 ----

    @Test
    fun lineHitsByDistanceToSegmentNotToEndpoints() {
        // 水平线：垂足落在**线段中间**，两个端点都远在 100m 外
        val layer = layerOf(
            line(
                "L1",
                29.6040 to 114.4840,
                29.6040 to 114.4860,
            )
        )
        val nearMiddle = northMeters(29.6040, 10.0)
        val got = hit(layer, nearMiddle, 114.4850)
        assertEquals(1, got.size)
        assertEquals("L1", got[0].spotId)
        assertEquals(FeatureType.LINE, got[0].type)
    }

    @Test
    fun lineSegmentDistanceClampsToEndpoints() {
        // 点击点落在线段延长线外 10m 处 → 最近点是被钳住的端点，距离仍按端点算
        val layer = layerOf(line("L1", 29.6040 to 114.4840, 29.6040 to 114.4850))
        // 端点 (114.4850) 正东 10m：经度 10m ≈ 1.1e-4 度 / cos(29.6)
        val dLon = 10.0 / (metersPerDegLat * Math.cos(Math.toRadians(29.604)))
        val got = hit(layer, 29.6040, 114.4850 + dLon)
        assertEquals("延长线外 10m 应命中（距离取端点）", 1, got.size)

        val far = 114.4850 + dLon * 3      // 30m 外
        assertTrue(hit(layer, 29.6040, far).isEmpty())
    }

    @Test
    fun lineExactlyAtToleranceStillHits() {
        val layer = layerOf(line("L1", 29.6040 to 114.4840, 29.6040 to 114.4860))
        assertEquals(1, hit(layer, northMeters(29.6040, tol), 114.4850).size)
        assertTrue(hit(layer, northMeters(29.6040, tol + 0.5), 114.4850).isEmpty())
    }

    @Test
    fun degenerateLineWithSingleCoordinateIsIgnored() {
        // 只有一个顶点的"线"（导出器边界情况）不该让点选崩，也不该命中
        val layer = layerOf(
            MapFeature(
                name = "坏线",
                type = FeatureType.LINE,
                coordinates = listOf(GeoCoordinate(29.6040, 114.4850)),
            )
        )
        assertTrue(hit(layer, 29.6040, 114.4850).isEmpty())
    }

    // ---- 多命中取最近 / 与面共存 ----

    @Test
    fun multipleHitsAreOrderedByDistance() {
        // 两个点都在 20m 内：远的那个先出现在图层里，排序后最近的必须排第一
        val layer = layerOf(
            point("远", northMeters(29.6050, 15.0), 114.4850),
            point("近", northMeters(29.6050, 4.0), 114.4850),
        )
        val got = hit(layer, 29.6050, 114.4850)
        assertEquals(2, got.size)
        assertEquals("最近的必须排第一（调用方直接取第一条）", "近", got[0].spotId)
        assertEquals("远", got[1].spotId)
    }

    @Test
    fun pointAndLineBothHitNearestFirst() {
        val layer = layerOf(
            line("L1", 29.6040 to 114.4840, 29.6040 to 114.4860),
            point("P1", northMeters(29.6040, 3.0), 114.4850),
        )
        val got = hit(layer, northMeters(29.6040, 6.0), 114.4850)
        assertEquals(2, got.size)
        assertEquals("点到 3m、线到 6m → 点在前", "P1", got[0].spotId)
    }

    @Test
    fun polygonHitIsUnaffectedAndSortsByZeroDistance() {
        // 面仍是 PIP：落在里面就命中，距离 0 → 排序后自然排在点/线前面
        val square = MapFeature(
            name = "A1",
            type = FeatureType.POLYGON,
            coordinates = listOf(
                GeoCoordinate(29.6045, 114.4845),
                GeoCoordinate(29.6045, 114.4865),
                GeoCoordinate(29.6065, 114.4865),
                GeoCoordinate(29.6045, 114.4845),
            ),
        )
        val layer = layerOf(square, point("P1", 29.6050, 114.4850))
        val got = hit(layer, 29.6050, 114.4850)
        assertEquals(2, got.size)
        assertEquals("面（距离 0）排第一", "A1", got[0].spotId)
        assertEquals(FeatureType.POLYGON, got[0].type)
        assertEquals("P1", got[1].spotId)
    }

    @Test
    fun pointOutsidePolygonButWithinToleranceOfItsVertexDoesNotHit() {
        // 面不因"靠近顶点"而命中：面的判据是 PIP，容差只作用于点/线
        val square = MapFeature(
            name = "A1",
            type = FeatureType.POLYGON,
            coordinates = listOf(
                GeoCoordinate(29.6100, 114.4900),
                GeoCoordinate(29.6100, 114.4910),
                GeoCoordinate(29.6110, 114.4910),
                GeoCoordinate(29.6100, 114.4900),
            ),
        )
        val layer = layerOf(square)
        assertTrue(
            "面外 5m 不该被容量差命中",
            hit(layer, northMeters(29.6100, -5.0), 114.4900).isEmpty()
        )
    }
}
