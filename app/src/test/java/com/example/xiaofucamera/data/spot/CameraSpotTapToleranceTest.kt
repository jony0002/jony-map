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
 * 相机页点选容差（v0.2.4 r56c 连带缺陷）。
 *
 * ## 缺陷
 * 相机页的点击落在**大地图**（`InlineMapView`）上，与地图页是同一只手、同一块屏幕，
 * 但 `AppViewModel.hitSpotCandidates` 此前不传 `snapToleranceMeters`（默认 0.0）→
 * `TapDistance.withinTolerance(d, 0)` 恒 false → **点/线要素在相机页永远点不中**，
 * 而同一份数据在地图页能点中。面要素走 PIP，所以只有点/线受影响。
 *
 * ## 本用例锁什么
 * 锁「相机页那条判定链」的两个真实环节，不是锁测试自己写的算式：
 * 1. [TapTolerance.pointToleranceMeters]：24dp × density × metersPerPixel，
 *    且 zoom < [TapTolerance.MIN_POLYGON_ZOOM] 时归零（低 zoom 下 dp 换算失真）；
 * 2. [SpotHitTester.hit]：拿到这个米数后，点/线按距离吸附、面仍走 PIP 不受容差影响。
 *
 * 参数取真机默认状态：相机页大地图首次定位后 `setZoom(17.0)`，Mate 20 Pro density=3.0。
 * 「参数真的从 InlineMapView 传到了 ViewModel」这一步是 Compose 接线，单测覆盖不到，
 * 由真机/模拟器冒烟（点选线要素 → AR 出现）证明——**这里不假装测过**。
 */
class CameraSpotTapToleranceTest {

    /** 与 [com.example.xiaofucamera.core.geo.TapDistance] 同源的每度纬度米数。 */
    private val metersPerDegLat = 111319.49079327358

    private fun northMeters(lat: Double, meters: Double) = lat + meters / metersPerDegLat

    private val latitude = 29.6050
    private val longitude = 114.4850

    /** 相机页大地图的默认状态：zoom 17、density 3.0（xxhdpi 真机）。 */
    private val cameraZoom = 17.0
    private val cameraDensity = 3.0f

    private fun toleranceAt(zoom: Double) =
        TapTolerance.pointToleranceMeters(latitude, zoom, cameraDensity)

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

    private fun square(name: String) = MapFeature(
        name = name,
        type = FeatureType.POLYGON,
        coordinates = listOf(
            GeoCoordinate(northMeters(latitude, -20.0), longitude - 0.0002),
            GeoCoordinate(northMeters(latitude, -20.0), longitude + 0.0002),
            GeoCoordinate(northMeters(latitude, 20.0), longitude + 0.0002),
            GeoCoordinate(northMeters(latitude, 20.0), longitude - 0.0002),
            GeoCoordinate(northMeters(latitude, -20.0), longitude - 0.0002),
        ),
    )

    private fun hit(layer: MapLayer, lat: Double, lon: Double, tolMeters: Double) =
        SpotHitTester.hit(
            vectorLayers = emptyList(),
            isLayerActive = { true },
            mapLayers = listOf(layer),
            latitude = lat,
            longitude = lon,
            snapToleranceMeters = tolMeters,
        )

    private fun layerOf(vararg features: MapFeature) = MapLayer(
        name = "相机页层",
        type = LayerType.KML,
        features = features.toList(),
    )

    // ---- 容差换算本身 ----

    @Test
    fun cameraDefaultZoomYieldsNonZeroTolerance() {
        // zoom17 / density3：mpp≈1.04m → 24dp×3≈72px ≈ 75m。断言落在量级上而不是精确值，
        // 但必须显著大于 0——这正是「漏传参数 → 恒 0」的反面。
        val tol = toleranceAt(cameraZoom)
        assertTrue("相机页默认 zoom 下容差必须为正，实际=$tol", tol > 30.0)
        assertTrue("容差量级应在几十米，实际=$tol", tol < 200.0)
    }

    @Test
    fun lowZoomGuardDisablesTolerance() {
        // 低 zoom 下 dp 换算会放大成跨省量级（zoom3 时 24dp ≈ 209km），必须归零只留精确 PIP
        assertEquals(0.0, toleranceAt(3.0), 0.0)
        assertEquals(0.0, toleranceAt(TapTolerance.MIN_POLYGON_ZOOM - 0.1), 0.0)
    }

    // ---- 点/线：容差内命中 ----

    @Test
    fun pointWithinCameraToleranceHits() {
        val tol = toleranceAt(cameraZoom)
        val layer = layerOf(point("P1", latitude, longitude))
        val got = hit(layer, northMeters(latitude, 30.0), longitude, tol)
        assertEquals("30m 在相机页容差内应命中（修复前恒 0 → 永远不中）", 1, got.size)
        assertEquals("P1", got[0].spotId)
        assertEquals(FeatureType.POINT, got[0].type)
    }

    @Test
    fun pointOutsideCameraToleranceMisses() {
        val tol = toleranceAt(cameraZoom)
        val layer = layerOf(point("P1", latitude, longitude))
        assertTrue(
            "200m 远超 24dp 容差（≈75m），不该命中",
            hit(layer, northMeters(latitude, 200.0), longitude, tol).isEmpty()
        )
    }

    @Test
    fun lineWithinCameraToleranceHits() {
        val tol = toleranceAt(cameraZoom)
        // 东西向线，点击点在其正北 30m（垂足落在线段中间）
        val layer = layerOf(
            line(
                "L1",
                latitude to longitude - 0.001,
                latitude to longitude + 0.001,
            )
        )
        val got = hit(layer, northMeters(latitude, 30.0), longitude, tol)
        assertEquals(1, got.size)
        assertEquals(FeatureType.LINE, got[0].type)
    }

    // ---- 容差 0：面不受影响（旧行为不变） ----

    @Test
    fun zeroToleranceKeepsPolygonPipWorking() {
        // 用户批复：0.0 时行为与旧一致——面走 PIP，容差只作用于点/线
        val layer = layerOf(square("A1"), point("P1", latitude, longitude))
        val got = hit(layer, latitude, longitude, 0.0)
        assertEquals("容差 0 时只有面命中", 1, got.size)
        assertEquals("A1", got[0].spotId)
        assertEquals(FeatureType.POLYGON, got[0].type)
    }

    @Test
    fun zeroToleranceStillMissesPointEvenWhenCoincident() {
        // 点要素与点击点**完全重合**也不行：withinTolerance 里有显式守卫 `tolerance > 0`，
        // 连 d==0 都不吸附 —— 这正是修复前「永远点不中」的机制本身。
        // 断言其行为（不吸附），避免有人把 0.0 当成「无限制」。
        val layer = layerOf(point("P1", latitude, longitude))
        val got = hit(layer, latitude, longitude, 0.0)
        assertTrue("容差 0 不应吸附点要素，实际命中=${got.size}", got.isEmpty())
    }
}
