package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.core.MapCollectRules
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MainDbLayerMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 阶段 2 主库层加载身份（T-P2-39/40/41 相关；纸面 §5.5）。
 *
 * 钉死：主库层 `MapLayer.id = maindb:<layerId>` 稳定键（不随加载变化）、`MapFeature.jonyid`
 * 填充、`MapFeature.name` 业务名缺失回退 `JONY<n>`、`MainDbLayerMeta` 各字段正确、
 * 显隐由 prefs 恢复；加载/单层重读的防呆（flag 关 / 库不存在 → 不造库）保持。
 */
class MainDbBridgeIdentityTest {

    private fun polygon(): List<GeoCoordinate> = listOf(
        GeoCoordinate(0.0, 0.0),
        GeoCoordinate(0.0, 1.0),
        GeoCoordinate(1.0, 1.0),
        GeoCoordinate(1.0, 0.0),
        GeoCoordinate(0.0, 0.0),
    )

    private fun layerRow(
        id: Long = 1,
        name: String = "小班",
        geomType: String = "POLYGON",
        srid: Int = 4490,
        nameField: String? = "NAME",
    ) = LayerRow(id, name, geomType, srid, nameField, "2026-12-23T00:00:00+08:00", "import")

    private fun fieldDefs() = listOf(FieldDefRow(fieldId = 1, name = "NAME", type = "TEXT", ord = 0))

    private fun row(jonyid: Long, nameValue: String?) = FeatureRow(
        fid = jonyid,
        jonyid = jonyid,
        geom = WkbCodec.encode(FeatureType.POLYGON, polygon())!!,
        attrs = mapOf(1L to nameValue),
    )

    // ---- T-P2-39 身份/meta/稳定 id ----

    @Test
    fun `T-P2-39 buildMapLayer 填 jonyid_业务名_maintDbMeta_稳定 id`() {
        val layer = MainDbBridge.buildMapLayer(
            layer = layerRow(),
            defs = fieldDefs(),
            rows = listOf(row(7, "F001"), row(8, null)),
            featureCount = 2,
            rev = 3,
            hidden = false,
        )
        assertEquals("maindb:1", layer.id)
        assertEquals(LayerType.MAIN_DB, layer.type)
        assertEquals("小班", layer.name)
        assertEquals("NAME", layer.idField)
        assertTrue(layer.isVisible)
        // 身份：jonyid 填充；业务名在 name；缺失回退 JONY<n>
        assertEquals(7L, layer.features[0].jonyid)
        assertEquals("F001", layer.features[0].name)
        assertEquals(8L, layer.features[1].jonyid)
        assertEquals("JONY8", layer.features[1].name)
        // 属性键=业务字段名（与阶段1一致）
        assertEquals("F001", layer.features[0].extendedData["NAME"])
        // mainDbMeta
        val meta = layer.mainDbMeta
        assertEquals(1L, meta!!.layerId)
        assertEquals("POLYGON", meta.geomType)
        assertEquals(4490, meta.srid)
        assertEquals("NAME", meta.nameField)
        assertEquals(2, meta.featureCount)
        assertTrue(meta.collectable)
        assertNull(meta.blockReason)
        assertEquals(3L, meta.rev)
    }

    @Test
    fun `T-P2-39b 稳定 id 跨加载一致_换层不同`() {
        val a1 = MainDbBridge.buildMapLayer(layerRow(1), fieldDefs(), emptyList(), 0, 0)
        val a2 = MainDbBridge.buildMapLayer(layerRow(1), fieldDefs(), emptyList(), 0, 0)
        val b = MainDbBridge.buildMapLayer(layerRow(2), fieldDefs(), emptyList(), 0, 0)
        assertEquals(a1.id, a2.id)
        assertEquals("maindb:1", a1.id)
        assertTrue(a1.id != b.id)
        assertEquals(MainDbLayerMeta.layerKey(2), b.id)
    }

    @Test
    fun `T-P2-39c hidden 恢复显隐_nameField 空不抛且显示 JONY`() {
        val noName = MainDbBridge.buildMapLayer(
            layer = layerRow(nameField = null),
            defs = fieldDefs(),
            rows = listOf(row(5, "F005")),
            featureCount = 1,
            rev = 0,
            hidden = true,
        )
        assertFalse(noName.isVisible)
        assertNull(noName.mainDbMeta!!.nameField)
        assertEquals("JONY5", noName.features[0].name)
        assertEquals(5L, noName.features[0].jonyid)
    }

    @Test
    fun `T-P2-39d 不可采层 meta 记 blockReason（混合几何只读置灰）`() {
        val mixed = MainDbBridge.buildMapLayer(
            layer = layerRow(geomType = "MIXED"),
            defs = fieldDefs(),
            rows = emptyList(),
            featureCount = 0,
            rev = 0,
        )
        assertFalse(mixed.mainDbMeta!!.collectable)
        assertEquals(MapCollectRules.HINT_MAINDB_UNSUPPORTED_GEOM, mixed.mainDbMeta!!.blockReason)
    }

    @Test
    fun `T-P2-39e 解码失败几何跳过但要素总数仍取 countFeature`() {
        val badGeom = FeatureRow(fid = 1, jonyid = 1, geom = byteArrayOf(1, 2, 3), attrs = mapOf(1L to null))
        val layer = MainDbBridge.buildMapLayer(layerRow(), fieldDefs(), listOf(badGeom), featureCount = 5, rev = 0)
        assertEquals(0, layer.features.size)
        assertEquals(5, layer.mainDbMeta!!.featureCount)
    }

    // ---- T-P2-40 旧加载防呆保持（flag 关 / 库不存在 → 不造库，源码钉） ----

    private val bridgeSource: String by lazy { File(bridgePath()).readText() }

    private fun bridgePath(): String {
        val candidates = listOf(
            "src/main/java/com/example/xiaofucamera/data/store/MainDbBridge.kt",
            "app/src/main/java/com/example/xiaofucamera/data/store/MainDbBridge.kt",
        )
        return candidates.map { File(it) }.firstOrNull { it.isFile }
            ?.path ?: error("MainDbBridge.kt 不在预期位置（cwd=${File(".").absolutePath}）")
    }

    @Test
    fun `T-P2-40 加载防呆与迁移顺序保持_flag 已退役且库不存在不造库`() {
        val body = bridgeSource.substringAfter("fun loadMainDbLayers(")
            .substringBefore("fun loadMainDbLayer(")
        // 阶段 3 R1（Q-FD-04）：flag 已删除——加载链与整个桥不得再出现 flagEnabled
        assertFalse("flag 已退役（Q-FD-04）", bridgeSource.contains("flagEnabled"))
        assertTrue(
            "防呆（库文件不存在→空表，不走 openMainDb 造库）必须保留",
            body.contains("if (dbFile == null || !dbFile.isFile) return emptyList()"),
        )
        assertTrue("迁移必须在防呆之前", body.indexOf("migrateFallbackDbIfNeeded") < body.indexOf("if (dbFile == null"))
        // 单层重读同样库不存在 → null（不造库），且无 flag 门
        val single = bridgeSource.substringAfter("fun loadMainDbLayer(").substringBefore("fun buildMapLayer(")
        assertFalse(single.contains("flagEnabled"))
        assertTrue(single.contains("if (dbFile == null || !dbFile.isFile) return null"))
        assertTrue(single.contains("db.findLayerByName(layerName) ?: return null"))
    }

    @Test
    fun `T-P2-40b 主库层显隐只写独立 prefs_不写 map_layers_json`() {
        val body = bridgeSource.substringAfter("fun setLayerHidden(")
            .substringBefore("// ---- 位置 ----")
        assertTrue(body.contains("putStringSet"))
        assertFalse(body.contains("saveLayers"))
        assertFalse(body.contains("map_layers"))
        // 加载链应用隐藏集
        assertTrue(bridgeSource.substringAfter("fun loadMainDbLayers(").contains("hiddenLayers(context)"))
        assertTrue(bridgeSource.substringAfter("fun loadMainDbLayer(").contains("hiddenLayers(context)"))
    }
}
