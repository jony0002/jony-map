package com.example.xiaofucamera.data.spot

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.VectorSpotLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 相机页「点击 → 几何命中 → 候选列表」的判定层测试。
 *
 * 覆盖用户点名的三个场景：**多重叠（要弹列表）、零命中（要提示未命中）、
 * 命中唯一（直选）**，外加"看不见的层不该被点到"与"没有 ID 字段也要能选"
 * 这两条把 v0.2.2 Bug A 的老约定彻底翻掉的口径。
 */
class SpotHitTesterTest {

    // ---- 构造工具 ----

    private fun ring(vararg lonLat: Double): List<GeoCoordinate> =
        (0 until lonLat.size / 2).map {
            GeoCoordinate(latitude = lonLat[it * 2 + 1], longitude = lonLat[it * 2])
        }

    private fun polygonFeature(name: String, vararg lonLat: Double): MapFeature =
        MapFeature(name = name, type = FeatureType.POLYGON, coordinates = ring(*lonLat))

    private fun kmlLayer(
        name: String,
        visible: Boolean = true,
        vararg features: MapFeature,
    ): MapLayer = MapLayer(
        name = name,
        type = LayerType.KML,
        isVisible = visible,
        features = features.toList(),
    )

    private fun shpLayer(
        name: String,
        ids: List<String?>,
        raw: List<String?>,
        vararg rings: FloatArray,
    ): VectorSpotLayer {
        val mbrs = rings.map { r ->
            var minLon = Float.MAX_VALUE
            var minLat = Float.MAX_VALUE
            var maxLon = -Float.MAX_VALUE
            var maxLat = -Float.MAX_VALUE
            for (i in r.indices step 2) {
                minLon = minOf(minLon, r[i]); maxLon = maxOf(maxLon, r[i])
                minLat = minOf(minLat, r[i + 1]); maxLat = maxOf(maxLat, r[i + 1])
            }
            floatArrayOf(minLon, minLat, maxLon, maxLat)
        }
        val store = SpotGeometryStore(
            featureCount = rings.size,
            rings = rings.toList(),
            mbrs = mbrs,
            centroids = DoubleArray(rings.size * 2),
            recordOffsets = IntArray(rings.size),
            recordContentLens = IntArray(rings.size),
            shpPath = null,
            prjWkt = null,
            shapeType = 5,
        )
        return VectorSpotLayer(
            layerName = name,
            sourceName = "$name.shp",
            idField = "ID",
            spotIds = ids.toTypedArray(),
            rawSpotIds = raw.toTypedArray(),
            store = store,
        )
    }

    private fun packed(vararg lonLat: Double): FloatArray =
        FloatArray(lonLat.size) { lonLat[it].toFloat() }

    private val allActive: (String) -> Boolean = { true }
    private val noneActive: (String) -> Boolean = { false }

    // ---- KML/KMZ ----

    @Test
    fun twoOverlappingKmlLayers_returnBothInLoadOrder() {
        // 大班套小班：点同时落在两个面里 → 必须给出两条候选（让人自己挑）
        val outer = kmlLayer(
            "林班", visible = true,
            polygonFeature("大班-1", 100.0, 30.0, 101.0, 30.0, 101.0, 31.0, 100.0, 31.0),
        )
        val inner = kmlLayer(
            "小班", visible = true,
            polygonFeature("小班-7", 100.2, 30.2, 100.8, 30.2, 100.8, 30.8, 100.2, 30.8),
        )
        val hits = SpotHitTester.hit(
            vectorLayers = emptyList(),
            isLayerActive = allActive,
            mapLayers = listOf(outer, inner),
            latitude = 30.5,
            longitude = 100.5,
        )
        assertEquals(2, hits.size)
        assertEquals(listOf("林班", "小班"), hits.map { it.layerName })
        assertEquals(listOf("大班-1", "小班-7"), hits.map { it.label })
        // KML 也带要素下标（v0.2.4 r38 起）：要素名可能全同，高亮/AR 环靠它定位几何
        assertEquals(0, hits[0].featureIndex)
        assertEquals(0, hits[1].featureIndex)
        assertEquals("大班-1", hits[0].spotId)
    }

    @Test
    fun pointOutsideAllPolygons_returnsEmpty() {
        val layer = kmlLayer(
            "林班", visible = true,
            polygonFeature("大班-1", 100.0, 30.0, 101.0, 30.0, 101.0, 31.0, 100.0, 31.0),
        )
        val hits = SpotHitTester.hit(
            vectorLayers = emptyList(),
            isLayerActive = allActive,
            mapLayers = listOf(layer),
            latitude = 32.0,
            longitude = 102.0,
        )
        assertTrue(hits.isEmpty())
    }

    @Test
    fun invisibleKmlLayer_isNotHit() {
        // 与地图页渲染同一口径：看不见的层不该被点到（Bug B 结论）
        val layer = kmlLayer(
            "林班", visible = false,
            polygonFeature("大班-1", 100.0, 30.0, 101.0, 30.0, 101.0, 31.0, 100.0, 31.0),
        )
        val hits = SpotHitTester.hit(
            vectorLayers = emptyList(),
            isLayerActive = allActive,
            mapLayers = listOf(layer),
            latitude = 30.5,
            longitude = 100.5,
        )
        assertTrue(hits.isEmpty())
    }

    @Test
    fun sameNameFeaturesInOneLayer_dedupedToSingleCandidate() {
        // 同名要素会落到同一归档目录，列表里出现两条"看起来一样"的只会让人困惑
        val layer = kmlLayer(
            "林班", visible = true,
            polygonFeature("同名", 100.0, 30.0, 101.0, 30.0, 101.0, 31.0, 100.0, 31.0),
            polygonFeature("同名", 100.1, 30.1, 100.9, 30.1, 100.9, 30.9, 100.1, 30.9),
        )
        val hits = SpotHitTester.hit(
            vectorLayers = emptyList(),
            isLayerActive = allActive,
            mapLayers = listOf(layer),
            latitude = 30.5,
            longitude = 100.5,
        )
        assertEquals(1, hits.size)
    }

    @Test
    fun sameNameFeatures_keepIndexedFeatureThatActuallyContainsThePoint() {
        // r38 真机样例：ArcGIS 导出的 KMZ 6 个面全叫 "0"。
        // 去重仍只留一条（归档目录相同），但**下标必须是真正包住点击点的那个**——
        // 否则高亮与 AR 环会固定指到第 0 个要素（"点中 B、画的是 A"）。
        val layer = kmlLayer(
            "ar", visible = true,
            polygonFeature("0", 100.0, 30.0, 100.1, 30.0, 100.1, 30.1, 100.0, 30.1),
            polygonFeature("0", 101.0, 31.0, 101.1, 31.0, 101.1, 31.1, 101.0, 31.1),
            polygonFeature("0", 102.0, 32.0, 102.1, 32.0, 102.1, 32.1, 102.0, 32.1),
        )
        // 点在**第三个**面里
        val hits = SpotHitTester.hit(
            vectorLayers = emptyList(),
            isLayerActive = allActive,
            mapLayers = listOf(layer),
            latitude = 32.05,
            longitude = 102.05,
        )
        assertEquals(1, hits.size)
        assertEquals("0", hits.first().spotId)
        assertEquals(2, hits.first().featureIndex)
    }

    // ---- SHP 直读 ----

    @Test
    fun shpLayerHit_returnsFeatureIndexAndFieldValue() {
        val layer = shpLayer(
            "小班图层",
            ids = listOf("A-1", "B-2"),
            raw = listOf("A-1", "B-2"),
            packed(100.0, 30.0, 101.0, 30.0, 101.0, 31.0, 100.0, 31.0),
            packed(110.0, 40.0, 111.0, 40.0, 111.0, 41.0, 110.0, 41.0),
        )
        val hits = SpotHitTester.hit(
            vectorLayers = listOf(layer),
            isLayerActive = allActive,
            mapLayers = emptyList(),
            latitude = 30.5,
            longitude = 100.5,
        )
        assertEquals(1, hits.size)
        assertEquals("A-1", hits[0].spotId)
        // 要素下标直传：ID 字段值重复时也不会串位（Bug A 修法的延续）
        assertEquals(0, hits[0].featureIndex)
    }

    @Test
    fun shpLayerNotSelectable_isSkipped() {
        val layer = shpLayer(
            "小班图层",
            ids = listOf("A-1"),
            raw = listOf("A-1"),
            packed(100.0, 30.0, 101.0, 30.0, 101.0, 31.0, 100.0, 31.0),
        )
        val hits = SpotHitTester.hit(
            vectorLayers = listOf(layer),
            isLayerActive = noneActive,
            mapLayers = emptyList(),
            latitude = 30.5,
            longitude = 100.5,
        )
        assertTrue(hits.isEmpty())
    }

    @Test
    fun shpFeatureWithoutId_stillHitUsingRawValue() {
        // 用户口径：点选不依赖唯一值字段。字段值空 → 用原值兜底，仍可选中归档
        val layer = shpLayer(
            "无字段图层",
            ids = listOf(null),
            raw = listOf("2019-林改-015"),
            packed(100.0, 30.0, 101.0, 30.0, 101.0, 31.0, 100.0, 31.0),
        )
        val hits = SpotHitTester.hit(
            vectorLayers = listOf(layer),
            isLayerActive = allActive,
            mapLayers = emptyList(),
            latitude = 30.5,
            longitude = 100.5,
        )
        assertEquals(1, hits.size)
        assertEquals("2019-林改-015", hits[0].spotId)
        assertEquals("2019-林改-015", hits[0].label)
    }

    @Test
    fun pointFeature_isNotAValidSpotHit() {
        // 点要素（单点环）没有面可拍，不参与"选图斑"
        val layer = shpLayer(
            "点图层",
            ids = listOf("P-1"),
            raw = listOf("P-1"),
            packed(100.5, 30.5),
        )
        val hits = SpotHitTester.hit(
            vectorLayers = listOf(layer),
            isLayerActive = allActive,
            mapLayers = emptyList(),
            latitude = 30.5,
            longitude = 100.5,
        )
        assertTrue(hits.isEmpty())
    }

    @Test
    fun shpAndKmlCoexist_bothReported() {
        val shp = shpLayer(
            "SHP层",
            ids = listOf("S-1"),
            raw = listOf("S-1"),
            packed(100.0, 30.0, 101.0, 30.0, 101.0, 31.0, 100.0, 31.0),
        )
        val kml = kmlLayer(
            "KML层", visible = true,
            polygonFeature("K-1", 100.1, 30.1, 100.9, 30.1, 100.9, 30.9, 100.1, 30.9),
        )
        val hits = SpotHitTester.hit(
            vectorLayers = listOf(shp),
            isLayerActive = allActive,
            mapLayers = listOf(kml),
            latitude = 30.5,
            longitude = 100.5,
        )
        assertEquals(2, hits.size)
        // SHP 先于 KML（图层加载序），且 SHP 带要素下标
        assertEquals("SHP层", hits[0].layerName)
        assertEquals(0, hits[0].featureIndex)
        assertEquals("KML层", hits[1].layerName)
        // KML 同样带要素下标（画环/高亮按下标取几何，不靠名字回查）
        assertEquals(0, hits[1].featureIndex)
    }
}
