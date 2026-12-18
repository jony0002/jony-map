package com.example.xiaofucamera.core

import com.example.xiaofucamera.core.geo3d.GeoJson3D
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 图层导出 GeoJSON 测试（R1 块1，CF-3 / CF-4 / 待拍-4）。
 *
 * 导出必须能被同 App 的 `GeoJson3D.parse` 回读（E-02）——这是"导出后还能再导入"的契约。
 */
class GeoJsonLayerExporterTest {

    private fun geoLayer(features: List<MapFeature>) =
        MapLayer(name = "测试层", type = LayerType.GEOJSON, features = features)

    private val point = MapFeature(
        id = "p1",
        name = "点1",
        type = FeatureType.POINT,
        coordinates = listOf(GeoCoordinate(latitude = 30.5, longitude = 120.25)),
        extendedData = mapOf("species" to "松", "age" to "12"),
    )
    private val line = MapFeature(
        id = "l1",
        name = "线1",
        type = FeatureType.LINE,
        coordinates = listOf(
            GeoCoordinate(latitude = 30.0, longitude = 120.0),
            GeoCoordinate(latitude = 30.1, longitude = 120.1),
        ),
    )
    private val polygonOpen = MapFeature(
        id = "a1",
        name = "面1",
        type = FeatureType.POLYGON,
        coordinates = listOf(
            GeoCoordinate(latitude = 30.0, longitude = 120.0),
            GeoCoordinate(latitude = 30.0, longitude = 120.2),
            GeoCoordinate(latitude = 30.2, longitude = 120.2),
        ),
    )

    // E-01：顶层契约 —— FeatureCollection + 三个必填 properties
    @Test
    fun `E-01 顶层带高程来源与基准三字段`() {
        val text = GeoJsonLayerExporter.export(geoLayer(listOf(point)))
        val root = Json.parseToJsonElement(text).jsonObject
        assertEquals("FeatureCollection", root["type"]!!.jsonPrimitive.content)
        val props = root["properties"]!!.jsonObject
        assertEquals("ground", props["elevation_source_type"]!!.jsonPrimitive.content)
        assertEquals("relative-annotation", props["vertical_datum"]!!.jsonPrimitive.content)
        assertEquals("relative-annotation", props["source"]!!.jsonPrimitive.content)
        assertEquals(1, root["features"]!!.jsonArray.size)
    }

    // E-02：点/线/面导出可被 GeoJson3D.parse 回读（面自动闭合）
    @Test
    fun `E-02 点线面导出可回读`() {
        val text = GeoJsonLayerExporter.export(geoLayer(listOf(point, line, polygonOpen)))
        val parsed = GeoJson3D.parse(text, "回读层")
        assertEquals(3, parsed.features.size)
        assertEquals(FeatureType.POINT, parsed.features[0].type)
        assertEquals(30.5, parsed.features[0].coordinates.single().latitude, 1e-9)
        assertEquals(120.25, parsed.features[0].coordinates.single().longitude, 1e-9)
        assertEquals(FeatureType.LINE, parsed.features[1].type)
        assertEquals(2, parsed.features[1].coordinates.size)
        assertEquals(FeatureType.POLYGON, parsed.features[2].type)
        // 面环闭合：首尾相同（导出时补首点），4 点
        val ring = parsed.features[2].coordinates
        assertEquals(4, ring.size)
        assertEquals(ring.first(), ring.last())
        assertEquals("点1", parsed.features[0].name)
    }

    // E-03：空层拒绝导出（GeoJson3D 回读要求 features 非空）
    @Test
    fun `E-03 空层拒绝导出`() {
        try {
            GeoJsonLayerExporter.export(geoLayer(emptyList()))
            fail("空层应当拒绝导出")
        } catch (e: GeoJsonLayerExporter.ExportException) {
            assertTrue(e.message!!.contains("空层"))
        }
    }

    // E-04：非 GEOJSON 层 / 非法几何拒绝
    @Test
    fun `E-04 非 GEOJSON 与非法几何拒绝`() {
        val kml = MapLayer(name = "kml", type = LayerType.KML, features = listOf(point))
        try {
            GeoJsonLayerExporter.export(kml)
            fail("非 GEOJSON 应当拒绝")
        } catch (e: GeoJsonLayerExporter.ExportException) {
            assertTrue(e.message!!.contains("GeoJSON"))
        }
        val badLine = point.copy(
            id = "l2",
            type = FeatureType.LINE,
            coordinates = listOf(GeoCoordinate(latitude = 30.0, longitude = 120.0)),
        )
        try {
            GeoJsonLayerExporter.export(geoLayer(listOf(badLine)))
            fail("线不足 2 点应当拒绝")
        } catch (e: GeoJsonLayerExporter.ExportException) {
            assertTrue(e.message!!.contains("顶点不足"))
        }
        val badPoly = point.copy(
            id = "a2",
            type = FeatureType.POLYGON,
            coordinates = listOf(
                GeoCoordinate(latitude = 30.0, longitude = 120.0),
                GeoCoordinate(latitude = 30.0, longitude = 120.1),
            ),
        )
        try {
            GeoJsonLayerExporter.export(geoLayer(listOf(badPoly)))
            fail("面不足 3 点应当拒绝")
        } catch (e: GeoJsonLayerExporter.ExportException) {
            assertTrue(e.message!!.contains("顶点不足"))
        }
    }

    // E-05：已闭合面环不重复补点；带 z 的顶点保留 z
    @Test
    fun `E-05 已闭合环不重复补点且保留 z`() {
        val closed = MapFeature(
            id = "a3",
            name = "闭合面",
            type = FeatureType.POLYGON,
            coordinates = listOf(
                GeoCoordinate(latitude = 30.0, longitude = 120.0, altitude = 10.0),
                GeoCoordinate(latitude = 30.0, longitude = 120.1, altitude = 10.0),
                GeoCoordinate(latitude = 30.1, longitude = 120.1, altitude = 10.0),
                GeoCoordinate(latitude = 30.0, longitude = 120.0, altitude = 10.0),
            ),
        )
        val text = GeoJsonLayerExporter.export(geoLayer(listOf(closed)))
        val parsed = GeoJson3D.parse(text, "闭合层")
        assertEquals(4, parsed.features.single().coordinates.size)
        assertTrue(parsed.hasVertexZ)
        assertEquals(10.0, parsed.features.single().coordinates.first().altitude!!, 1e-9)
    }

    // E-06：extendedData 保留，且 name / id 写入 properties
    @Test
    fun `E-06 属性保留且 name 与 id 落 properties`() {
        val text = GeoJsonLayerExporter.export(geoLayer(listOf(point)))
        val feature = Json.parseToJsonElement(text).jsonObject["features"]!!.jsonArray
            .single().jsonObject
        val props = feature["properties"]!!.jsonObject
        assertEquals("松", props["species"]!!.jsonPrimitive.content)
        assertEquals("12", props["age"]!!.jsonPrimitive.content)
        assertEquals("点1", props["name"]!!.jsonPrimitive.content)
        assertEquals("p1", props["id"]!!.jsonPrimitive.content)

        val parsed = GeoJson3D.parse(text, "属性层")
        val f = parsed.features.single()
        assertEquals("松", f.extendedData["species"])
        assertEquals("12", f.extendedData["age"])
        assertNotNull(f.extendedData["elevation_source_type"])
        assertEquals("ground", f.extendedData["elevation_source_type"])
    }
}
