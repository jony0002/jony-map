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
 * 图层管理底部四项规则测试（R1 块1，UQ-07 / UQ-09 / B1-8）。
 */
class LayerManagerBarRulesTest {

    private fun pointLayer(name: String) = MapLayer(
        name = name,
        type = LayerType.GEOJSON,
        features = listOf(
            MapFeature(
                name = "点1",
                type = FeatureType.POINT,
                coordinates = listOf(GeoCoordinate(latitude = 30.0, longitude = 120.0)),
            )
        ),
    )

    private fun emptyGeo(name: String) = MapLayer(name = name, type = LayerType.GEOJSON)

    // L-01：四项固定顺序 新建/导入/添加/导出
    @Test
    fun `L-01 底部四项顺序固定`() {
        val items = LayerManagerBarRules.items(
            importing = false,
            vectorLayerBusy = false,
            exportableCount = 0,
            hasLibraryLayers = false,
        )
        assertEquals(
            listOf(
                LayerManagerBarRules.ItemId.NEW,
                LayerManagerBarRules.ItemId.IMPORT,
                LayerManagerBarRules.ItemId.ADD,
                LayerManagerBarRules.ItemId.EXPORT,
            ),
            items.map { it.id }
        )
        assertEquals(listOf("新建", "导入", "添加", "导出"), items.map { it.label })
    }

    // L-02：新建恒可点（名称空/重名在对话框内拦）
    @Test
    fun `L-02 新建恒可点`() {
        listOf(true, false).forEach { busy ->
            listOf(true, false).forEach { importing ->
                val newItem = LayerManagerBarRules.items(
                    importing = importing,
                    vectorLayerBusy = busy,
                    exportableCount = 0,
                ).first { it.id == LayerManagerBarRules.ItemId.NEW }
                assertTrue(newItem.enabled)
            }
        }
    }

    // L-03：导入按 importing / vectorLayerBusy 禁用
    @Test
    fun `L-03 导入受导入中与图层重建护栏约束`() {
        fun importEnabled(importing: Boolean, busy: Boolean) =
            LayerManagerBarRules.items(importing, busy, 0)
                .first { it.id == LayerManagerBarRules.ItemId.IMPORT }.enabled

        assertTrue(importEnabled(false, false))
        assertFalse(importEnabled(true, false))
        assertFalse(importEnabled(false, true))
        assertFalse(importEnabled(true, true))
    }

    // L-04：添加在块2a 前恒不可用（无库层）
    @Test
    fun `L-04 添加在图层库开放前不可用`() {
        val addOff = LayerManagerBarRules.items(
            importing = false, vectorLayerBusy = false, exportableCount = 1,
            hasLibraryLayers = false,
        ).first { it.id == LayerManagerBarRules.ItemId.ADD }
        assertFalse(addOff.enabled)
        val addOn = LayerManagerBarRules.items(
            importing = false, vectorLayerBusy = false, exportableCount = 1,
            hasLibraryLayers = true,
        ).first { it.id == LayerManagerBarRules.ItemId.ADD }
        assertTrue(addOn.enabled)
        assertTrue(LayerManagerBarRules.HINT_ADD_UNAVAILABLE.contains("块2a"))
    }

    // L-05：导出仅非空 GEOJSON 可导出；空层禁用
    @Test
    fun `L-05 导出仅非空 GEOJSON 可导出`() {
        val nonEmpty = pointLayer("非空")
        val empty = emptyGeo("空层")
        val kml = MapLayer(name = "kml", type = LayerType.KML, features = nonEmpty.features)
        assertTrue(LayerManagerBarRules.exportEnabled(nonEmpty))
        assertFalse(LayerManagerBarRules.exportEnabled(empty))
        assertFalse(LayerManagerBarRules.exportEnabled(kml))
        assertFalse(LayerManagerBarRules.exportEnabled(null))
        assertEquals(listOf("非空"), LayerManagerBarRules.exportableLayers(listOf(nonEmpty, empty, kml)).map { it.name })
    }

    // L-06：导出项 enabled 由可导出层数量决定
    @Test
    fun `L-06 导出项按可导出层数量启用`() {
        fun exportItem(count: Int) = LayerManagerBarRules.items(
            importing = false, vectorLayerBusy = false, exportableCount = count,
        ).first { it.id == LayerManagerBarRules.ItemId.EXPORT }
        assertFalse(exportItem(0).enabled)
        assertTrue(exportItem(1).enabled)
        assertTrue(exportItem(3).enabled)
    }

    // L-07：新建名称校验 —— 空/空白/重名拒绝，去首尾空白后通过
    @Test
    fun `L-07 新建图层名称校验`() {
        val existing = listOf("地块A", "地块B")
        assertEquals("请输入图层名称", LayerManagerBarRules.validateNewLayerName("", existing))
        assertEquals("请输入图层名称", LayerManagerBarRules.validateNewLayerName("   ", existing))
        assertEquals("已有同名图层", LayerManagerBarRules.validateNewLayerName("地块A", existing))
        assertEquals("已有同名图层", LayerManagerBarRules.validateNewLayerName(" 地块A ", existing))
        assertNull(LayerManagerBarRules.validateNewLayerName("地块C", existing))
        assertNull(LayerManagerBarRules.validateNewLayerName(" 地块C ", existing))
        // 块2a-1：超长/控制字符拒绝
        assertNotNull(LayerManagerBarRules.validateNewLayerName("x".repeat(65), existing))
        assertNotNull(LayerManagerBarRules.validateNewLayerName("a\u0001b", existing))
    }

    // L-08：四项 id 唯一，描述非空
    @Test
    fun `L-08 四项 id 唯一且带说明`() {
        val items = LayerManagerBarRules.items(false, false, 0)
        assertEquals(items.map { it.id }.distinct(), items.map { it.id })
        assertTrue(items.all { it.description.isNotBlank() })
    }
}
