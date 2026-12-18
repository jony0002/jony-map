package com.example.xiaofucamera.domain.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 坐标落盘格式（r55d）。
 *
 * 这组用例守的是"OOM 修复不能变成数据事故"：
 * 1. 新写出的必须是**紧凑数组**（正是它把 232MB 的字符缓冲压下去）；
 * 2. 旧的**对象写法**必须还能读（现场存量 `map_layers.json` 不迁移）；
 * 3. 精度必须逐位不变（Double 最短可回读表示，不是四舍五入）。
 */
class GeoCoordinateSerializerTest {

    /** 与仓储同款配置：prettyPrint 打开时数组会换行，读取端必须照样认。 */
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    @Test
    fun writesCompactArrayNotObject() {
        val text = json.encodeToString(GeoCoordinate(29.5, 110.25))
        val flat = text.filterNot { it.isWhitespace() }
        assertEquals("[29.5,110.25]", flat)
        assertTrue("落盘不该再出现键名（那是 232MB 的来源）", !text.contains("latitude"))
    }

    @Test
    fun altitudeIsThirdElementOnlyWhenPresent() {
        val withAlt = json.encodeToString(GeoCoordinate(29.5, 110.25, 12.5))
            .filterNot { it.isWhitespace() }
        assertEquals("[29.5,110.25,12.5]", withAlt)

        val withoutAlt = json.encodeToString(GeoCoordinate(29.5, 110.25))
            .filterNot { it.isWhitespace() }
        assertEquals("[29.5,110.25]", withoutAlt)
    }

    @Test
    fun decodesLegacyObjectForm() {
        val legacy = """
            {
              "latitude": 29.123456789012345,
              "longitude": 110.98765432109876,
              "altitude": 35.5
            }
        """.trimIndent()
        val c = json.decodeFromString<GeoCoordinate>(legacy)
        assertEquals(29.123456789012345, c.latitude, 0.0)
        assertEquals(110.98765432109876, c.longitude, 0.0)
        assertEquals(35.5, c.altitude!!, 0.0)
    }

    @Test
    fun legacyObjectWithoutAltitudeIsNull() {
        val c = json.decodeFromString<GeoCoordinate>("""{"latitude":1.0,"longitude":2.0}""")
        assertNull(c.altitude)
    }

    @Test
    fun roundTripKeepsFullPrecision() {
        // KML/SHP 的坐标是 Double，落盘若丢精度，量测与归档都会慢慢漂
        val original = GeoCoordinate(29.123456789012345, 110.98765432109876, 12.375)
        val back = json.decodeFromString<GeoCoordinate>(json.encodeToString(original))
        assertEquals(original, back)
    }

    @Test
    fun arrayWithNullAltitudeReadsAsNull() {
        val c = json.decodeFromString<GeoCoordinate>("[29.5,110.25,null]")
        assertEquals(29.5, c.latitude, 0.0)
        assertNull(c.altitude)
    }

    @Test
    fun nestedInsideLayerStillRoundTrips() {
        // 真正的风险点：MapLayer/MapFeature 是自动生成的序列化器，它们引用的
        // GeoCoordinate 换了自定义序列化器，必须验证整棵树还能往返
        val feature = MapFeature(
            name = "乔木林",
            type = FeatureType.POLYGON,
            coordinates = listOf(
                GeoCoordinate(29.1, 110.1),
                GeoCoordinate(29.2, 110.2, 8.0),
                GeoCoordinate(29.3, 110.3),
            ),
            extendedData = mapOf("地类" to "乔木林"),
        )
        val layer = MapLayer(name = "cun", type = LayerType.KML, features = listOf(feature))
        val back = json.decodeFromString<MapLayer>(json.encodeToString(layer))
        assertEquals(layer, back)
    }
}
