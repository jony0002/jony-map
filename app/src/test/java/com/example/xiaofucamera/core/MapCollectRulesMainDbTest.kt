package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MainDbLayerMeta
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.ShpLayerMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 阶段 2 采集选层接主库层（T-P2-23~30；纸面 §5.3，P2-03 拍板）。
 *
 * 口径：编辑下拉只列可采主库层（+ SHP）；主库层可采不要求 nameField（身份 JONYID）；
 * 空层可采（块3 延续）；只读置灰保留混合/Z·M/非4490。
 */
class MapCollectRulesMainDbTest {

    private fun mainLayer(
        name: String = "主库层",
        geomType: String = "POLYGON",
        srid: Int = 4490,
        nameField: String? = null,
        featureCount: Int = 3,
        collectable: Boolean = true,
        blockReason: String? = null,
        visible: Boolean = true,
        meta: MainDbLayerMeta? = MainDbLayerMeta(
            layerId = 1,
            geomType = geomType,
            srid = srid,
            nameField = nameField,
            featureCount = featureCount,
            collectable = collectable,
            blockReason = blockReason,
        ),
    ): MapLayer = MapLayer(
        id = "maindb:1",
        name = name,
        type = LayerType.MAIN_DB,
        isVisible = visible,
        mainDbMeta = meta,
    )

    private fun shpLayer(name: String, collectable: Boolean, visible: Boolean = true): MapLayer = MapLayer(
        name = name,
        type = LayerType.SHP,
        isVisible = visible,
        shpMeta = ShpLayerMeta(featureCount = 2, collectable = collectable),
    )

    // ---- T-P2-23 下拉含可采主库层 ----

    @Test
    fun `T-P2-23 editDropdownLayers 只列可采主库层_SHP冻结后不再入列`() {
        val all = listOf(
            mainLayer("主库可采"),
            mainLayer("主库隐藏", visible = false),
            mainLayer("主库不可采", collectable = false, blockReason = MapCollectRules.HINT_MAINDB_NOT_4490),
            shpLayer("SHP可采", true),
            shpLayer("SHP不可采", false),
            MapLayer(name = "geo", type = LayerType.GEOJSON, isVisible = true),
            MapLayer(name = "kml", type = LayerType.KML, isVisible = true),
        )
        assertEquals(
            listOf("主库可采"),
            MapCollectRules.editDropdownLayers(all).map { it.name },
        )
        // 阶段 3 R1（Q-FD-04/FD-D03）：旧 SHP 只读过渡窗——即使可采且眼睛打开也不再进下拉
        assertTrue(
            MapCollectRules.editDropdownLayers(
                listOf(shpLayer("SHP可采", true), shpLayer("SHP不可采", false))
            ).isEmpty()
        )
    }

    // ---- T-P2-24/25/26 isCollectable ----

    @Test
    fun `T-P2-24 主库层可采读 meta_无 meta 不假可用`() {
        assertTrue(MapCollectRules.isCollectable(mainLayer()))
        assertFalse(MapCollectRules.isCollectable(mainLayer(collectable = false, blockReason = "x")))
        // 旧内存态无 mainDbMeta → false
        assertFalse(MapCollectRules.isCollectable(mainLayer(meta = null)))
    }

    @Test
    fun `T-P2-25 空主库层（0 要素）可采_块3 空层口径延续`() {
        val empty = mainLayer(featureCount = 0, collectable = true)
        assertTrue(MapCollectRules.isCollectable(empty))
        assertNull(MapCollectRules.unavailableHint(empty))
        assertEquals(0, MapCollectRules.featureCountOf(empty))
    }

    @Test
    fun `T-P2-26 主库层缺 nameField 仍可采（P2-03 拍板）`() {
        val noName = mainLayer(nameField = null)
        assertTrue(MapCollectRules.isCollectable(noName))
        assertNull(MapCollectRules.unavailableHint(noName))
        // 有 nameField 也照旧可采
        assertTrue(MapCollectRules.isCollectable(mainLayer(nameField = "NAME")))
    }

    // ---- T-P2-27 只读置灰原因 ----

    @Test
    fun `T-P2-27 unavailableHint 主库层 blockReason 优先_默认兜底`() {
        val blocked = mainLayer(collectable = false, blockReason = MapCollectRules.HINT_MAINDB_NOT_4490)
        assertEquals(MapCollectRules.HINT_MAINDB_NOT_4490, MapCollectRules.unavailableHint(blocked))
        val blockedNoReason = mainLayer(collectable = false, blockReason = null)
        assertEquals(
            MapCollectRules.HINT_MAINDB_UNSUPPORTED_GEOM,
            MapCollectRules.unavailableHint(blockedNoReason),
        )
        // 无 meta（旧内存态）→ 沿用空层提示不假可用
        assertEquals(MapCollectRules.HINT_SHP_EMPTY, MapCollectRules.unavailableHint(mainLayer(meta = null)))
        // 可采 → null
        assertNull(MapCollectRules.unavailableHint(mainLayer()))
        // SHP 既有口径不变
        assertEquals(MapCollectRules.HINT_SHP_EMPTY, MapCollectRules.unavailableHint(shpLayer("s", false)))
    }

    @Test
    fun `P2-03 只读置灰保留混合_ZM_非4490 三类`() {
        assertEquals(MapCollectRules.HINT_MAINDB_NOT_4490, MapCollectRules.mainDbBlockReason("POLYGON", 4326))
        assertEquals(MapCollectRules.HINT_MAINDB_UNSUPPORTED_GEOM, MapCollectRules.mainDbBlockReason("MIXED", 4490))
        assertEquals(MapCollectRules.HINT_MAINDB_ZM, MapCollectRules.mainDbBlockReason("POLYGONZ", 4490))
        assertEquals(MapCollectRules.HINT_MAINDB_ZM, MapCollectRules.mainDbBlockReason("LINESTRINGM", 4490))
        assertEquals(MapCollectRules.HINT_MAINDB_UNSUPPORTED_GEOM, MapCollectRules.mainDbBlockReason("MULTIPOLYGON", 4490))
        assertNull(MapCollectRules.mainDbBlockReason("POINT", 4490))
        assertNull(MapCollectRules.mainDbBlockReason("line", 4490))
        assertNull(MapCollectRules.mainDbBlockReason("POLYGON", 4490))
    }

    // ---- T-P2-28 要素数 ----

    @Test
    fun `T-P2-28 featureCountOf 主库层取 meta_featureCount`() {
        assertEquals(7, MapCollectRules.featureCountOf(mainLayer(featureCount = 7)))
        // 无 meta 回退内存要素数（不崩）
        assertEquals(0, MapCollectRules.featureCountOf(mainLayer(featureCount = 7, meta = null)))
        // SHP 既有口径
        assertEquals(2, MapCollectRules.featureCountOf(shpLayer("s", true)))
    }

    // ---- T-P2-29 几何类型取值 ----

    @Test
    fun `T-P2-29 geometryTypeOf 三类层取值`() {
        assertEquals(FeatureType.POLYGON, MapCollectRules.geometryTypeOf(mainLayer(geomType = "POLYGON")))
        assertEquals(FeatureType.POINT, MapCollectRules.geometryTypeOf(mainLayer(geomType = "point")))
        assertEquals(FeatureType.LINE, MapCollectRules.geometryTypeOf(mainLayer(geomType = "LINE")))
        assertNull(MapCollectRules.geometryTypeOf(mainLayer(geomType = "MULTIPOLYGON")))
        assertNull(MapCollectRules.geometryTypeOf(mainLayer(meta = null)))
        assertEquals(FeatureType.POINT, MapCollectRules.geometryTypeOf(shpLayer("s", true).copy(
            shpMeta = ShpLayerMeta(geometryType = FeatureType.POINT, collectable = true)
        )))
        assertNull(MapCollectRules.geometryTypeOf(MapLayer(name = "g", type = LayerType.GEOJSON)))
    }

    // ---- T-P2-30 手绘目标层 ----

    @Test
    fun `T-P2-30 isDrawableTarget 只认 MAIN_DB_SHP冻结后不可手绘`() {
        assertTrue(MapCollectRules.isDrawableTarget(mainLayer()))
        // 阶段 3 R1（Q-FD-04）：旧 SHP 只读，不再是手绘目标层
        assertFalse(MapCollectRules.isDrawableTarget(shpLayer("s", true)))
        assertFalse(MapCollectRules.isDrawableTarget(MapLayer(name = "g", type = LayerType.GEOJSON)))
        assertFalse(MapCollectRules.isDrawableTarget(MapLayer(name = "k", type = LayerType.KML)))
        assertFalse(MapCollectRules.isDrawableTarget(MapLayer(name = "m", type = LayerType.KMZ)))
    }
}
