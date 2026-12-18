package com.example.xiaofucamera.data.parser

import com.example.xiaofucamera.core.SpotGeometryResolver
import com.example.xiaofucamera.domain.model.Spot
import com.example.xiaofucamera.domain.model.SpotCentroid
import com.example.xiaofucamera.domain.model.SpotGeometry
import com.example.xiaofucamera.domain.model.SpotPack
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * spotpack 解析单测：清洗、异常包、round-trip 无损、几何提取。
 */
class SpotPackParserTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `合法包正常解析`() {
        val text = """
            {
              "version": 1,
              "packName": "通山县2026年图斑核查",
              "originShpPath": "D:/data/图斑.shp",
              "spots": [
                {
                  "spotId": "TB_001",
                  "centroid": {"lon": 114.5, "lat": 29.6},
                  "geometry": {"type": "Polygon", "coordinates": [[[114.5,29.6],[114.51,29.6],[114.51,29.61],[114.5,29.61]]]},
                  "properties": {"图斑编号": "TB_001", "地类": "乔木林地", "面积": 12.5, "备注": null}
                }
              ]
            }
        """.trimIndent()
        val pack = SpotPackParser.parse(text)
        assertEquals(1, pack.version)
        assertEquals("通山县2026年图斑核查", pack.packName)
        assertEquals(1, pack.spots.size)
        assertEquals("TB_001", pack.spots[0].spotId)
        assertEquals(12.5, (pack.spots[0].properties["面积"] as JsonPrimitive).double, 1e-9)
        assertTrue(pack.spots[0].properties["备注"] is JsonNull)
        assertNull(pack.spots[0].rawSpotId)
    }

    @Test
    fun `非法spotId被再清洗且rawSpotId保留对照`() {
        val text = """
            {
              "version": 1,
              "packName": "pack",
              "spots": [
                {"spotId": "TB/2026/001", "properties": {}},
                {"spotId": "TB:2026:002", "rawSpotId": "桌面端已记录的原值", "properties": {}}
              ]
            }
        """.trimIndent()
        val pack = SpotPackParser.parse(text)
        // 桌面端没写 rawSpotId：手机端补上（文件内原值）
        assertEquals("TB_2026_001", pack.spots[0].spotId)
        assertEquals("TB/2026/001", pack.spots[0].rawSpotId)
        // 桌面端已写 rawSpotId：保留桌面端的值，不覆盖
        assertEquals("TB_2026_002", pack.spots[1].spotId)
        assertEquals("桌面端已记录的原值", pack.spots[1].rawSpotId)
    }

    @Test
    fun `非法packName被再清洗`() {
        val text = """{"version":1,"packName":"包/名:测试","spots":[]}"""
        assertEquals("包_名_测试", SpotPackParser.parse(text).packName)
    }

    @Test
    fun `版本过高明确拒绝`() {
        val text = """{"version":2,"packName":"p","spots":[]}"""
        try {
            SpotPackParser.parse(text)
            throw AssertionError("应抛 SpotPackVersionException")
        } catch (e: SpotPackVersionException) {
            assertTrue(e.message!!.contains("v2"))
            assertTrue(e.message!!.contains("升级"))
        }
    }

    @Test
    fun `版本低于1拒绝`() {
        val text = """{"version":0,"packName":"p","spots":[]}"""
        try {
            SpotPackParser.parse(text)
            throw AssertionError("应抛 SpotPackParseException")
        } catch (e: SpotPackParseException) {
            assertNotEquals(SpotPackVersionException::class, e.javaClass)
        }
    }

    @Test
    fun `缺少version拒绝`() {
        val text = """{"packName":"p","spots":[]}"""
        try {
            SpotPackParser.parse(text)
            throw AssertionError("应抛 SpotPackParseException")
        } catch (_: SpotPackParseException) {
        }
    }

    @Test
    fun `非法JSON拒绝`() {
        try {
            SpotPackParser.parse("{not json")
            throw AssertionError("应抛 SpotPackParseException")
        } catch (_: SpotPackParseException) {
        }
    }

    @Test
    fun `未知字段静默跳过`() {
        val text = """
            {
              "version": 1,
              "packName": "p",
              "futureTopLevel": {"anything": true},
              "spots": [
                {"spotId": "s1", "properties": {}, "futureSpotField": 42}
              ]
            }
        """.trimIndent()
        val pack = SpotPackParser.parse(text)
        assertEquals("s1", pack.spots[0].spotId)
    }

    @Test
    fun `roundTrip无损_20加字段含中文空串null与数值`() {
        val properties = buildJsonObject {
            (1..25).forEach { i -> put("字段$i", if (i % 5 == 0) JsonNull else JsonPrimitive("值$i")) }
            put("图斑编号", "TB_001")
            put("空字符串", "")
            put("中文名称", "乔木林地")
            put("面积亩", 12.5)
            put("整数", 42)
            put("布尔", true)
            put("备注", JsonNull)
            put("嵌套", buildJsonObject { put("子键", "子值") })
        }
        val pack = SpotPack(
            version = 1,
            packName = "测试任务包",
            originShpPath = "D:/data/图斑.shp",
            createdAt = "2026-10-31T09:00:00+08:00",
            spots = listOf(
                Spot(
                    spotId = "TB_001",
                    rawSpotId = "TB/001",
                    centroid = SpotCentroid(lon = 114.5, lat = 29.6),
                    geometry = SpotGeometry(
                        type = "Polygon",
                        coordinates = json.parseToJsonElement(
                            "[[[114.5,29.6],[114.51,29.6],[114.51,29.61],[114.5,29.6]]]"
                        )
                    ),
                    properties = properties,
                    status = "pending"
                )
            )
        )
        val encoded = json.encodeToString(pack)
        val parsed = SpotPackParser.parse(encoded)
        assertEquals(pack, parsed)
        // properties 键数与具体值逐项无损
        assertEquals(properties, parsed.spots[0].properties)
        assertEquals(33, parsed.spots[0].properties.size)
    }

    @Test
    fun `质心缺省时用外环顶点均值兜底`() {
        val spot = Spot(
            spotId = "s1",
            geometry = SpotGeometry(
                type = "Polygon",
                coordinates = json.parseToJsonElement(
                    "[[[114.0,29.6],[114.1,29.6],[114.1,29.7],[114.0,29.7]]]"
                )
            )
        )
        val centroid = SpotGeometryResolver.centroidOf(spot)!!
        assertEquals(114.05, centroid.lon, 1e-9)
        assertEquals(29.65, centroid.lat, 1e-9)
    }

    @Test
    fun `桌面端预计算质心优先`() {
        val spot = Spot(
            spotId = "s1",
            centroid = SpotCentroid(lon = 100.0, lat = 20.0),
            geometry = SpotGeometry(
                type = "Polygon",
                coordinates = json.parseToJsonElement("[[[114.0,29.6],[114.1,29.6],[114.1,29.7]]]")
            )
        )
        assertEquals(SpotCentroid(100.0, 20.0), SpotGeometryResolver.centroidOf(spot))
    }

    @Test
    fun `MultiPolygon取第一个多边形外环_Point取单点`() {
        val multi = SpotGeometry(
            type = "MultiPolygon",
            coordinates = json.parseToJsonElement("[[[[114.0,29.6],[114.1,29.6],[114.1,29.7]]]]")
        )
        assertEquals(3, SpotGeometryResolver.outerRing(multi)!!.size)
        val point = SpotGeometry(type = "Point", coordinates = json.parseToJsonElement("[114.5,29.6]"))
        assertEquals(1, SpotGeometryResolver.outerRing(point)!!.size)
        assertNull(SpotGeometryResolver.outerRing(null))
        assertNull(SpotGeometryResolver.outerRing(SpotGeometry(type = "Unknown", coordinates = json.parseToJsonElement("[]"))))
    }
}
