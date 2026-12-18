package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 采集入口 / 选层栏 / 采集工具栏规则测试（R1 块1，B1-6 / B1-7 / B1-10）。
 */
class MapCollectRulesTest {

    private fun layer(name: String, type: LayerType) = MapLayer(name = name, type = type)

    // C-01：可编辑图层列 GEOJSON + 新建 SHP 层（块2a-1 R4 拍板 D）；其余类型不列
    @Test
    fun `C-01 可编辑图层列 GEOJSON 与 SHP`() {
        val all = listOf(
            layer("kml", LayerType.KML),
            layer("kmz", LayerType.KMZ),
            layer("shp", LayerType.SHP),
            layer("photo", LayerType.PHOTO),
            layer("pack", LayerType.SPOT_PACK),
            layer("geo", LayerType.GEOJSON),
        )
        assertEquals(listOf("shp", "geo"), MapCollectRules.editableLayers(all).map { it.name })
        assertTrue(MapCollectRules.editableLayers(emptyList()).isEmpty())
    }

    // C-09（块2a-1 D）：空 SHP 层可见但不可选，标注空层/块3手绘开放；非空 SHP 可选；GEOJSON 空层仍可选
    @Test
    fun `C-09 空SHP层可见不可选_非空可选_GEOJSON空层可选`() {
        val emptyShp = MapLayer(name = "空SHP", type = LayerType.SHP, features = emptyList())
        val nonEmptyShp = MapLayer(
            name = "非空SHP",
            type = LayerType.SHP,
            features = listOf(
                MapFeature(
                    name = "点1",
                    type = FeatureType.POINT,
                    coordinates = listOf(GeoCoordinate(30.0, 120.0)),
                )
            ),
        )
        val emptyGeo = MapLayer(name = "空GEO", type = LayerType.GEOJSON, features = emptyList())

        assertEquals(
            listOf("空SHP", "非空SHP", "空GEO"),
            MapCollectRules.editableLayers(listOf(emptyShp, nonEmptyShp, emptyGeo)).map { it.name },
        )
        assertFalse(MapCollectRules.isCollectable(emptyShp))
        assertTrue(MapCollectRules.isCollectable(nonEmptyShp))
        assertTrue(MapCollectRules.isCollectable(emptyGeo))
        assertEquals("空层 · 块3手绘开放", MapCollectRules.unavailableHint(emptyShp))
        assertNull(MapCollectRules.unavailableHint(nonEmptyShp))
        assertNull(MapCollectRules.unavailableHint(emptyGeo))
    }

    // C-02：空 GEOJSON 层也可选（首要素定几何类型）
    @Test
    fun `C-02 空 GEOJSON 层也可进入采集`() {
        val empty = MapLayer(name = "空层", type = LayerType.GEOJSON, features = emptyList())
        assertEquals(listOf(empty), MapCollectRules.editableLayers(listOf(empty)))
    }

    // C-03：工具栏五项顺序固定
    @Test
    fun `C-03 采集工具栏五项顺序固定`() {
        val tools = MapCollectRules.toolbar()
        assertEquals(
            listOf(
                MapCollectRules.CollectToolId.DRAW,
                MapCollectRules.CollectToolId.TRACK,
                MapCollectRules.CollectToolId.CENTER,
                MapCollectRules.CollectToolId.BACK,
                MapCollectRules.CollectToolId.DONE,
            ),
            tools.map { it.id }
        )
        assertEquals(
            listOf("手绘", "轨迹", "中心", "回退", "完成"),
            tools.map { it.label }
        )
    }

    // C-04：手绘/轨迹占位可点且带「块3开放」提示（不落点）
    @Test
    fun `C-04 手绘与轨迹为块3占位提示`() {
        val tools = MapCollectRules.toolbar()
        val draw = tools.first { it.id == MapCollectRules.CollectToolId.DRAW }
        val track = tools.first { it.id == MapCollectRules.CollectToolId.TRACK }
        assertTrue(draw.enabled)
        assertTrue(track.enabled)
        assertEquals("块3开放", draw.placeholderHint)
        assertEquals("块3开放", track.placeholderHint)
        assertEquals(MapCollectRules.HINT_DRAW_PLACEHOLDER, draw.placeholderHint)
        assertEquals(MapCollectRules.HINT_TRACK_PLACEHOLDER, track.placeholderHint)
    }

    // C-05：中心/完成恒可点，无占位提示
    @Test
    fun `C-05 中心与完成恒可点`() {
        val tools = MapCollectRules.toolbar()
        listOf(MapCollectRules.CollectToolId.CENTER, MapCollectRules.CollectToolId.DONE)
            .forEach { id ->
                val t = tools.first { it.id == id }
                assertTrue(t.enabled)
                assertNull(t.placeholderHint)
            }
    }

    // C-06：回退空态禁用（块1 无草稿恒禁用）；有草稿才启用
    @Test
    fun `C-06 回退按是否有草稿启用`() {
        val backEmpty = MapCollectRules.toolbar(hasUndoableDraft = false)
            .first { it.id == MapCollectRules.CollectToolId.BACK }
        assertFalse(backEmpty.enabled)
        assertNull(backEmpty.placeholderHint)

        val backDraft = MapCollectRules.toolbar(hasUndoableDraft = true)
            .first { it.id == MapCollectRules.CollectToolId.BACK }
        assertTrue(backDraft.enabled)
    }

    // C-07：选层空态文案与去图层管理入口（B1-7 原文）
    @Test
    fun `C-07 选层空态文案与入口`() {
        assertEquals("暂无可编辑矢量图层，请先新建或导入", MapCollectRules.EMPTY_LAYER_HINT)
        assertEquals("去图层管理", MapCollectRules.GO_LAYER_MANAGER)
    }

    // C-08：工具栏 id 唯一，提示只在手绘/轨迹出现
    @Test
    fun `C-08 工具栏 id 唯一且占位提示只在手绘轨迹`() {
        val tools = MapCollectRules.toolbar()
        assertEquals(tools.map { it.id }.distinct(), tools.map { it.id })
        val hinted = tools.filter { it.placeholderHint != null }.map { it.id }
        assertEquals(
            listOf(MapCollectRules.CollectToolId.DRAW, MapCollectRules.CollectToolId.TRACK),
            hinted
        )
        assertNotNull(tools.first { it.id == MapCollectRules.CollectToolId.CENTER })
    }
}
