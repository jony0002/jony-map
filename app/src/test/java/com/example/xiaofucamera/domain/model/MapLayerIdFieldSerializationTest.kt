package com.example.xiaofucamera.domain.model

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.decodeFromString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * `MapLayer.idField` 的落盘兼容性（v0.2.4 批复二）。
 *
 * 这条测试保护的是**升级不丢数据**：老用户的 `map_layers.json` 里没有 `idField` 这个键，
 * 反序列化必须得到 null（= 未设字段 = spotId 退回要素名，行为与升级前逐位相同）。
 * 若哪天有人给字段改成非空默认值或加了 `@Required`，这条会立刻变红。
 */
class MapLayerIdFieldSerializationTest {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    /** v0.2.3 及更早版本写出的真实结构（无 idField）。 */
    private val legacyJson = """
        {
            "id": "fixed-id-1",
            "name": "测试林班",
            "type": "KMZ",
            "filePath": null,
            "isVisible": true,
            "color": -43230,
            "features": []
        }
    """.trimIndent()

    @Test
    fun legacyLayerWithoutIdField_deserializesToNull() {
        val layer = json.decodeFromString<MapLayer>(legacyJson)
        assertNull(layer.idField)
        assertEquals("测试林班", layer.name)
    }

    @Test
    fun idField_survivesRoundTrip() {
        val original = MapLayer(name = "L", type = LayerType.KML, idField = "TBBH")
        val decoded = json.decodeFromString<MapLayer>(json.encodeToString(original))
        assertEquals("TBBH", decoded.idField)
    }

    @Test
    fun idFieldAbsentInEncodedForm_whenNull() {
        // null 不落键：老版本 App 读到新文件时不会被未知键干扰（ignoreUnknownKeys 之外的第二层保险）
        val text = json.encodeToString(MapLayer(name = "L", type = LayerType.KML, idField = null))
        assertEquals(false, text.contains("idField"))
    }

    @Test
    fun labelAnchorCacheNeverHitsDisk() {
        // r54d：要素级锚点缓存是派生数据，@Transient 必须让它完全不出现在 json 里，
        // 否则 map_layers.json 会因"打开过一次地图"而变字节（升级比对/云端回收都会误判）。
        val feature = MapFeature(
            name = "P",
            type = FeatureType.POINT,
            coordinates = listOf(GeoCoordinate(29.6, 114.4)),
        )
        feature.labelAnchor = GeoCoordinate(29.6, 114.4)
        val layer = MapLayer(name = "L", type = LayerType.KML, features = listOf(feature))
        val text = json.encodeToString(layer)
        assertEquals(false, text.contains("labelAnchor"))

        val decoded = json.decodeFromString<MapLayer>(text)
        assertNull("反序列化后缓存必须为空，按需重算", decoded.features.single().labelAnchor)
        assertEquals(29.6, decoded.features.single().coordinates.single().latitude, 0.0)
    }
}
