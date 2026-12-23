package com.example.xiaofucamera.core

import com.example.xiaofucamera.data.persistence.MapLayerFileCodec
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MainDbLayerMeta
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.SelectedSpot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * 阶段 2 身份键单测（T-P2-15~22；纸面 §5.2）。
 *
 * 钉死：主库层恒 `JONY<jonyid>`（业务名不参与身份）；非主库层与 KmlSpotIdResolver 逐例等价；
 * `jonyid` / `mainDbMeta` 不落 map_layers.json；高亮/AR 环与点选同键。
 */
class MapSpotKeyTest {

    private fun layer(
        type: LayerType,
        name: String = "L",
        idField: String? = null,
        meta: MainDbLayerMeta? = null,
        features: List<MapFeature> = emptyList(),
    ): MapLayer = MapLayer(
        id = "id",
        name = name,
        type = type,
        idField = idField,
        mainDbMeta = meta,
        features = features,
    )

    private fun feat(
        id: String = "fid",
        name: String = "",
        jonyid: Long? = null,
        ext: Map<String, String> = emptyMap(),
        type: FeatureType = FeatureType.POINT,
        coords: List<GeoCoordinate> = listOf(GeoCoordinate(30.0, 120.0)),
    ): MapFeature = MapFeature(
        id = id,
        name = name,
        type = type,
        coordinates = coords,
        extendedData = ext,
        jonyid = jonyid,
    )

    private fun mainMeta(nameField: String? = "NAME") = MainDbLayerMeta(
        layerId = 1, geomType = "POINT", srid = 4490, nameField = nameField, featureCount = 0,
    )

    // ---- T-P2-15 主库层身份 = JONYID（业务名不参与） ----

    @Test
    fun `T-P2-15 主库层身份恒 JONY 无视 idField 与业务名`() {
        val main = layer(LayerType.MAIN_DB, idField = "NAME", meta = mainMeta())
        assertEquals("JONY7", MapSpotKey.spotIdOf(main, feat(name = "F001", jonyid = 7, ext = mapOf("NAME" to "F001"))))
        // 业务值为空/无名称字段也仍是 JONY
        val noName = layer(LayerType.MAIN_DB, idField = null, meta = mainMeta(nameField = null))
        assertEquals("JONY8", MapSpotKey.spotIdOf(noName, feat(name = "", jonyid = 8)))
        // jonyid 缺失（异常形态）→ null，不猜名字
        assertNull(MapSpotKey.spotIdOf(main, feat(name = "F001")))
    }

    // ---- T-P2-16 非主库层与 KmlSpotIdResolver 逐例等价 ----

    @Test
    fun `T-P2-16 非主库层与 KmlSpotIdResolver 逐例一致`() {
        val cases = listOf(
            Triple("NAME", mapOf("NAME" to "F/001"), "有字段有值"),
            Triple("NAME", emptyMap(), "有字段空值"),
            Triple(null, emptyMap(), "无字段"),
            Triple("", mapOf("NAME" to "F001"), "空字段名"),
        )
        for ((idField, ext, label) in cases) {
            val l = layer(LayerType.KML, idField = idField)
            val f = feat(name = "要素名", ext = ext)
            assertEquals(
                "case=$label",
                KmlSpotIdResolver.spotIdOf(f, idField),
                MapSpotKey.spotIdOf(l, f),
            )
            assertEquals(
                "raw case=$label",
                KmlSpotIdResolver.rawSpotIdOf(f, idField),
                MapSpotKey.rawSpotIdOf(l, f),
            )
        }
        // 无名字无字段 → 两边都 null（不可选）
        assertNull(MapSpotKey.spotIdOf(layer(LayerType.KML), feat(name = "")))
    }

    // ---- T-P2-17 按身份键查下标 ----

    @Test
    fun `T-P2-17 featureIndexBySpotId 主库层按 JONY 回查`() {
        val main = layer(
            LayerType.MAIN_DB,
            meta = mainMeta(),
            features = listOf(feat(name = "F001", jonyid = 3), feat(name = "F002", jonyid = 5)),
        )
        assertEquals(1, MapSpotKey.featureIndexBySpotId(main, "JONY5"))
        assertEquals(0, MapSpotKey.featureIndexBySpotId(main, "JONY3"))
        assertEquals(-1, MapSpotKey.featureIndexBySpotId(main, "JONY9"))
        // 业务值不是身份键：按 F001 查不到
        assertEquals(-1, MapSpotKey.featureIndexBySpotId(main, "F001"))

        val kml = layer(
            LayerType.KML,
            idField = "NAME",
            features = listOf(feat(name = "a", ext = mapOf("NAME" to "F001")), feat(name = "b", ext = mapOf("NAME" to "F002"))),
        )
        assertEquals(1, MapSpotKey.featureIndexBySpotId(kml, "F002"))
    }

    // ---- T-P2-18/19 身份与主库元数据不落盘 ----

    @Test
    fun `T-P2-18 jonyid 不落盘_编码字节与无 jonyid 完全一致`() {
        val withJony = layer(
            LayerType.KML,
            name = "k",
            features = listOf(feat(name = "a", jonyid = 42, ext = mapOf("X" to "1"))),
        )
        val without = layer(
            LayerType.KML,
            name = "k",
            features = listOf(feat(name = "a", jonyid = null, ext = mapOf("X" to "1"))),
        )
        val a = encodeV2(listOf(withJony))
        val b = encodeV2(listOf(without))
        assertEquals("jonyid 不得进入 map_layers.json", String(b), String(a))
        assertFalse(String(a).contains("jonyid"))

        // copy 保留 jonyid（列式化 feature.copy 不丢身份）
        val f = feat(name = "a", jonyid = 42, ext = mapOf("X" to "1"))
        assertEquals(42L, f.copy(extendedData = emptyMap()).jonyid)
        // 解码回来 jonyid 恒 null
        val decoded = MapLayerFileCodec.decode(ByteArrayInputStream(a))
        assertNull(decoded[0].features[0].jonyid)
    }

    @Test
    fun `T-P2-19 mainDbMeta 不落盘_旧 JSON 缺键解码为 null`() {
        val main = layer(
            LayerType.MAIN_DB,
            name = "main",
            meta = mainMeta(),
            features = listOf(feat(name = "JONY1", jonyid = 1)),
        )
        val json = String(encodeV2(listOf(main)))
        assertFalse("mainDbMeta 不得进入 map_layers.json", json.contains("mainDbMeta"))

        // 旧 JSON（无 mainDbMeta 键）解码 → null 兼容
        val old = """[{"id":"i","name":"old","type":"KML","isVisible":true,"color":-1}]"""
        val decoded = MapLayerFileCodec.decode(ByteArrayInputStream(old.toByteArray()))
        assertNull(decoded[0].mainDbMeta)
    }

    // ---- T-P2-20/21 高亮索引与 AR 环同键 ----

    @Test
    fun `T-P2-20 高亮索引主库层按 JONY 选中命中`() {
        val main = layer(
            LayerType.MAIN_DB,
            meta = mainMeta(),
            features = listOf(
                feat(name = "F001", jonyid = 1, type = FeatureType.POLYGON, coords = ring()),
                feat(name = "F002", jonyid = 2, type = FeatureType.POLYGON, coords = ring()),
            ),
        )
        val sel = SelectedSpot(packName = "L", spotId = "JONY2", rawSpotId = "F002", featureIndex = null)
        assertEquals(1, MapLayerHighlightIndex.indexOf(main, sel))
        assertEquals(-1, MapLayerHighlightIndex.indexOf(main, sel.copy(spotId = "F002")))
    }

    @Test
    fun `T-P2-21 AR 环解析与高亮同源`() {
        val main = layer(
            LayerType.MAIN_DB,
            meta = mainMeta(),
            features = listOf(
                feat(name = "F001", jonyid = 1, type = FeatureType.POLYGON, coords = ring()),
            ),
        )
        val ring = MapLayerSpotRing.resolve(listOf(main), "L", "JONY1", null)
        assertNotNull(ring)
        assertEquals(5, ring!!.size)
        assertNull(MapLayerSpotRing.resolve(listOf(main), "L", "F001", null))
    }

    // ---- T-P2-22 点选候选身份 ----

    @Test
    fun `T-P2-22 命中候选主库层 spotId=JONY rawSpotId=业务名`() {
        val main = layer(
            LayerType.MAIN_DB,
            meta = mainMeta(),
            features = listOf(feat(name = "F001", jonyid = 9, type = FeatureType.POLYGON, coords = ring())),
        )
        val hits = com.example.xiaofucamera.data.spot.SpotHitTester.hit(
            vectorLayers = emptyList(),
            isLayerActive = { true },
            mapLayers = listOf(main),
            latitude = 0.2,
            longitude = 0.2,
            snapToleranceMeters = 0.0,
        )
        assertEquals(1, hits.size)
        assertEquals("JONY9", hits[0].spotId)
        assertEquals("F001", hits[0].rawSpotId)
        assertEquals(0, hits[0].featureIndex)
    }

    @Test
    fun `T-P2-22b 业务名缺失时 rawSpotId 回退要素名不参与身份`() {
        val main = layer(
            LayerType.MAIN_DB,
            idField = null,
            meta = mainMeta(nameField = null),
            features = listOf(feat(name = "JONY5", jonyid = 5, type = FeatureType.POLYGON, coords = ring())),
        )
        assertNull(MapSpotKey.rawSpotIdOf(main, main.features[0]))
        val hits = com.example.xiaofucamera.data.spot.SpotHitTester.hit(
            emptyList(), { true }, listOf(main), 0.2, 0.2, 0.0,
        )
        assertEquals("JONY5", hits[0].spotId)
        assertEquals("JONY5", hits[0].rawSpotId) // 非主库层口径的兜底仍给原始名
    }

    // ---- 稳定性/展示名 ----

    @Test
    fun `T-P2-45 isStableKey 主库层恒稳定_无 idField 的 KML 不稳定`() {
        assertTrue(MapSpotKey.isStableKey(layer(LayerType.MAIN_DB, meta = mainMeta(nameField = null))))
        assertFalse(MapSpotKey.isStableKey(layer(LayerType.KML, idField = null)))
        assertTrue(MapSpotKey.isStableKey(layer(LayerType.KML, idField = "NAME")))
    }

    @Test
    fun `P2-09 展示名主库层取业务名_缺失空回退 JONY`() {
        val main = layer(LayerType.MAIN_DB, meta = mainMeta(), features = listOf(feat(jonyid = 4)))
        val layers = listOf(main)
        assertEquals(
            "F004",
            MapSpotKey.displaySpotId(layers, SelectedSpot("L", "JONY4", "F004")),
        )
        assertEquals(
            "JONY4",
            MapSpotKey.displaySpotId(layers, SelectedSpot("L", "JONY4", null)),
        )
        assertEquals(
            "JONY4",
            MapSpotKey.displaySpotId(layers, SelectedSpot("L", "JONY4", "  ")),
        )
        // 非主库层原样返回 spotId（行为不变）
        val kml = layer(LayerType.KML, name = "K", idField = "NAME")
        assertEquals(
            "san",
            MapSpotKey.displaySpotId(listOf(kml), SelectedSpot("K", "san", "raw")),
        )
        // displayNameOf：主库层取 nameField 值；非主库层 null
        assertEquals(
            "F004",
            MapSpotKey.displayNameOf(main, feat(jonyid = 4, ext = mapOf("NAME" to "F004"))),
        )
        assertNull(MapSpotKey.displayNameOf(kml, feat(jonyid = 4, ext = mapOf("NAME" to "F004"))))
        assertNull(MapSpotKey.displayNameOf(layer(LayerType.MAIN_DB, meta = mainMeta(nameField = null)), feat(jonyid = 4)))
    }

    // ---- 工具 ----

    private fun ring(): List<GeoCoordinate> = listOf(
        GeoCoordinate(0.0, 0.0),
        GeoCoordinate(0.0, 1.0),
        GeoCoordinate(1.0, 1.0),
        GeoCoordinate(1.0, 0.0),
        GeoCoordinate(0.0, 0.0),
    )

    private fun encodeV2(layers: List<MapLayer>): ByteArray =
        ByteArrayOutputStream().also {
            MapLayerFileCodec.encode(layers, MapLayerFileCodec.WriteFormat.V2, it)
        }.toByteArray()
}
