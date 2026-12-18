package com.example.xiaofucamera.core.geo3d

import com.example.xiaofucamera.domain.model.FeatureType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 3D GeoJSON 解析与字段校验（D2.5 第二包）。
 *
 * 校验口径是"宁可导入失败也不静默降级"：缺 z、缺基准、类型拼错都必须**明确报错**，
 * 因为静默补 0 会让桥面按地面画——现场只会看到"3D 没生效"，却查不出原因。
 */
class GeoJson3DTest {

    private val validDesign = """
        {
          "type": "FeatureCollection",
          "properties": { "elevation_source_type": "design", "vertical_datum": "bridge_deck" },
          "features": [
            {
              "type": "Feature",
              "properties": { "name": "桥面中心线" },
              "geometry": {
                "type": "LineString",
                "coordinates": [[116.397, 39.908, 0.0], [116.398, 39.908, 1.2]]
              }
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `合法设计类图层_保留顶点z与元数据`() {
        val layer = GeoJson3D.parse(validDesign, "桥面")
        assertEquals(1, layer.features.size)
        assertEquals(ElevationSourceType.DESIGN, layer.sourceType)
        assertEquals("bridge_deck", layer.verticalDatum)
        assertTrue(layer.hasVertexZ)
        val f = layer.features.first()
        assertEquals(FeatureType.LINE, f.type)
        assertEquals("桥面中心线", f.name)
        // GeoJSON 是 [经度, 纬度, 高程]
        assertEquals(116.397, f.coordinates[0].longitude, 1e-9)
        assertEquals(39.908, f.coordinates[0].latitude, 1e-9)
        assertEquals(0.0, f.coordinates[0].altitude!!, 1e-9)
        assertEquals(1.2, f.coordinates[1].altitude!!, 1e-9)
        // 3D 元数据随要素带下去（AR 侧与属性面板都能读）
        assertEquals("design", f.extendedData[GeoJson3D.PROP_SOURCE_TYPE])
        assertEquals("bridge_deck", f.extendedData[GeoJson3D.PROP_VERTICAL_DATUM])
    }

    @Test
    fun `设计类缺高程_整份拒收`() {
        val json = validDesign.replace("[116.397, 39.908, 0.0]", "[116.397, 39.908]")
        try {
            GeoJson3D.parse(json, "桥面")
            fail("缺 z 的设计类要素必须拒收")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("必须带高程"))
        }
    }

    @Test
    fun `缺高程基准_拒收并点名字段`() {
        val json = validDesign.replace("\"vertical_datum\": \"bridge_deck\"", "\"x\": 1")
        try {
            GeoJson3D.parse(json, "桥面")
            fail("缺 vertical_datum 必须拒收")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("vertical_datum"))
        }
    }

    @Test
    fun `未知来源类型_拒收并列可选值`() {
        val json = validDesign.replace("\"design\"", "\"bim\"")
        try {
            GeoJson3D.parse(json, "桥面")
            fail("未知 elevation_source_type 必须拒收")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("elevation_source_type"))
            assertTrue(e.message!!.contains("ground"))
        }
    }

    @Test
    fun `地面类可以不带z`() {
        val json = """
            {"type":"FeatureCollection",
             "properties":{"elevation_source_type":"ground","vertical_datum":"local_ground"},
             "features":[{"type":"Feature","properties":{"name":"地块"},
              "geometry":{"type":"Polygon","coordinates":[
                [[116.0,30.0],[116.001,30.0],[116.001,30.001],[116.0,30.001],[116.0,30.0]]]}}]}
        """.trimIndent()
        val layer = GeoJson3D.parse(json, "地块")
        assertFalse(layer.hasVertexZ)
        assertEquals(ElevationSourceType.GROUND, layer.sourceType)
        assertEquals(5, layer.features.first().coordinates.size)
        assertNull(layer.features.first().coordinates[0].altitude)
    }

    @Test
    fun `MultiPolygon只取首环并给出提示`() {
        val json = """
            {"type":"FeatureCollection",
             "properties":{"elevation_source_type":"design","vertical_datum":"deck"},
             "features":[{"type":"Feature","properties":{"name":"桥面"},
              "geometry":{"type":"MultiPolygon","coordinates":[
                [[[116.0,30.0,0],[116.001,30.0,0],[116.001,30.001,0],[116.0,30.0,0]]],
                [[[116.1,30.1,0],[116.101,30.1,0],[116.101,30.101,0],[116.1,30.1,0]]]]}}]}
        """.trimIndent()
        val layer = GeoJson3D.parse(json, "桥面")
        assertEquals(FeatureType.POLYGON, layer.features.first().type)
        assertEquals(4, layer.features.first().coordinates.size)
        assertEquals(1, layer.warnings.size)
        assertTrue(layer.warnings.first().contains("MultiPolygon"))
    }

    @Test
    fun `根节点类型不对_明确报错`() {
        try {
            GeoJson3D.parse("""{"type":"Feature","geometry":null}""", "x")
            fail("只支持 FeatureCollection")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("FeatureCollection"))
        }
    }

    @Test
    fun `空要素列表_报错而不是建空层`() {
        try {
            GeoJson3D.parse(
                """{"type":"FeatureCollection","features":[]}""",
                "x"
            )
            fail("空 features 必须报错")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("features"))
        }
    }
}
