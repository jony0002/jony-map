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
 * 命中测试的 KML 分支（v0.2.4 批复三：三个图斑必须全部可点选）。
 *
 * 真机现象：idtest.kml 三个图斑里第三个点不中。根因不是几何，而是——
 * 该要素只有 `<name>104</name>`、没有 `TBBH` 值，旧 `spotIdOf` 对"字段空值"
 * 返回 null，命中循环里 `?: return@forEachIndexed` **静默跳过**。
 * 现在空值回退要素名，三块都能命中；连名字都没有时才真的不可选（并留 warn 日志）。
 *
 * 这里用真实的多边形坐标构造图层，走完整 `hit()` 路径，而不是只测 spotId 函数——
 * 因为缺陷的"沉默"发生在循环里，只测函数是测不出来的。
 */
class SpotHitTesterKmlTest {

    private fun rect(lonFrom: Double, lonTo: Double, name: String, attrs: Map<String, String>) =
        MapFeature(
            name = name,
            type = FeatureType.POLYGON,
            coordinates = listOf(
                GeoCoordinate(29.6050, lonFrom),
                GeoCoordinate(29.6050, lonTo),
                GeoCoordinate(29.6055, lonTo),
                GeoCoordinate(29.6055, lonFrom),
                GeoCoordinate(29.6050, lonFrom),
            ),
            extendedData = attrs,
        )

    /** 三个并排图斑：前两个有 TBBH，第三个只有 name（真机 idtest.kml 的等价复刻）。 */
    private fun threeSpots(idField: String?) = listOf(
        rect(114.4850, 114.4855, "0", mapOf("TBBH" to "101")),
        rect(114.4856, 114.4861, "0", mapOf("TBBH" to "102")),
        rect(114.4862, 114.4867, "104", emptyMap()),
    )

    private fun layerOf(features: List<MapFeature>, idField: String?) = MapLayer(
        name = "idtest",
        type = LayerType.KML,
        features = features,
        idField = idField,
    )

    private fun hitAt(layer: MapLayer, lat: Double, lon: Double) =
        SpotHitTester.hit(
            vectorLayers = emptyList(),
            isLayerActive = { true },
            mapLayers = listOf(layer),
            latitude = lat,
            longitude = lon,
        )

    @Test
    fun thirdSpotWithoutFieldValue_isStillSelectable() {
        val layer = layerOf(threeSpots("TBBH"), idField = "TBBH")

        // 三块各点一次，必须都命中（真机现象的直接回归）
        assertEquals("101", hitAt(layer, 29.60525, 114.48525).single().spotId)
        assertEquals("102", hitAt(layer, 29.60525, 114.48585).single().spotId)
        val third = hitAt(layer, 29.60525, 114.48645).single()
        assertEquals("无 TBBH 值的图斑回退要素名", "104", third.spotId)
        assertEquals(2, third.featureIndex)
    }

    @Test
    fun fallbackKeepsFeatureIndexPointingAtTheRightGeometry() {
        // 回退来的 ID 不是为了好看：高亮/AR 环/归档都靠 featureIndex 找几何，
        // 一旦这里串位就回到"点中 B 画 A"的老毛病。
        val layer = layerOf(threeSpots("TBBH"), idField = "TBBH")
        val third = hitAt(layer, 29.60525, 114.48645).single()
        val geometry = layer.features[third.featureIndex!!].coordinates
        assertEquals(114.4862, geometry.first().longitude, 1e-9)
        assertEquals(114.4867, geometry[1].longitude, 1e-9)
    }

    @Test
    fun spotWithoutFieldValueAndWithoutName_isNotSelectable() {
        // 连名字都没有 → 定不出归档目录名 → 不可选（这条是"不可选中"的合法情形）
        val features = listOf(
            rect(114.4850, 114.4855, "101", mapOf("TBBH" to "101")),
            rect(114.4862, 114.4867, "", emptyMap()),
        )
        val layer = layerOf(features, idField = "TBBH")
        assertEquals("101", hitAt(layer, 29.60525, 114.48525).single().spotId)
        assertTrue("空名+空字段的要素不应产生候选", hitAt(layer, 29.60525, 114.48645).isEmpty())
    }

    @Test
    fun withoutIdField_everythingFallsBackToName() {
        // 未设字段的老图层：三块都按名字命中（第二块名字也是 "0"，与第一块同 ID）
        val layer = layerOf(threeSpots(null), idField = null)
        assertEquals("0", hitAt(layer, 29.60525, 114.48525).single().spotId)
        assertEquals("104", hitAt(layer, 29.60525, 114.48645).single().spotId)
    }

    @Test
    fun invisibleLayerNeverHits() {
        // 眼睛关掉 = 不渲染也不命中（勾选是另一码事，由调用方先过滤）
        val layer = layerOf(threeSpots("TBBH"), idField = "TBBH").copy(isVisible = false)
        assertTrue(hitAt(layer, 29.60525, 114.48525).isEmpty())
    }
}
