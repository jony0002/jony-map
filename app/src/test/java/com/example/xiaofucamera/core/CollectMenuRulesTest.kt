package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 采集入口/菜单规则单测（块2a-3 拍板 F；12-22 面板改版：U-03 ~ U-06）。 */
class CollectMenuRulesTest {

    @Test
    fun `U-03 常态左下采集单钮_高度与右下拍照一致_面板行高常量`() {
        assertTrue(CollectMenuRules.collectButtonVisible(collecting = false))
        assertFalse(CollectMenuRules.collectButtonVisible(collecting = true))
        assertTrue(CollectMenuRules.menuVisible(collecting = true))
        assertFalse(CollectMenuRules.menuVisible(collecting = false))
        assertTrue(CollectMenuRules.sameHeightAsPhotoButton())
        assertEquals(CollectMenuRules.COLLECT_BUTTON_BOTTOM_DP, CollectMenuRules.PHOTO_BUTTON_BOTTOM_DP)
        // 面板行高（12-22 追加拍板压低）：图层行 44dp、工具行 42dp，低于 MapZone 名义 50/48
        assertEquals(44, CollectMenuRules.PANEL_LAYER_ROW_DP)
        assertEquals(42, CollectMenuRules.PANEL_TOOLS_ROW_DP)
        assertEquals("采集", CollectMenuRules.LABEL_COLLECT)
        // 12-22 拍板修订：面板打开未选层时图层行占位文案（MapZone status_layer_none 原文）
        assertEquals("未设置当前编辑图层", CollectMenuRules.LABEL_NO_TARGET)
    }

    @Test
    fun `U-04 采集态菜单五项_顺序与工具栏一致`() {
        val tools = CollectMenuRules.menu()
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
        assertEquals(listOf("手绘", "轨迹", "中心", "回退", "完成"), tools.map { it.label })
        assertEquals(tools.map { it.id }, MapCollectRules.toolbar().map { it.id })
    }

    @Test
    fun `U-05 手绘已接活_轨迹仍占位块3开放_回退空草稿禁用_完成可点`() {
        val tools = CollectMenuRules.menu(hasUndoableDraft = false)
        val draw = tools.first { it.id == MapCollectRules.CollectToolId.DRAW }
        val track = tools.first { it.id == MapCollectRules.CollectToolId.TRACK }
        val back = tools.first { it.id == MapCollectRules.CollectToolId.BACK }
        val done = tools.first { it.id == MapCollectRules.CollectToolId.DONE }
        assertNull(draw.placeholderHint)
        assertEquals("块3开放", track.placeholderHint)
        assertFalse(back.enabled)
        assertTrue(done.enabled)
        assertNull(done.placeholderHint)
    }

    @Test
    fun `U-06 采集态只读展示_被隐藏目标层进入强制可见退出恢复`() {
        assertNull(CollectMenuRules.forceVisibleOnEnter(currentVisible = true))
        assertEquals(true, CollectMenuRules.forceVisibleOnEnter(currentVisible = false))
    }

    // 12-22 晚拍板：menu 透传 drawSelected（高亮只落在手绘）
    @Test
    fun `U-07 menu透传drawSelected_高亮只落手绘`() {
        val tools = CollectMenuRules.menu(drawSelected = true)
        assertTrue(tools.first { it.id == MapCollectRules.CollectToolId.DRAW }.selected)
        assertEquals(
            listOf(MapCollectRules.CollectToolId.DRAW),
            tools.filter { it.selected }.map { it.id }
        )
        assertTrue(CollectMenuRules.menu().none { it.selected })
    }
}
