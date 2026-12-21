package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 采集入口/菜单规则单测（块2a-3 拍板 F：U-03 ~ U-06）。 */
class CollectMenuRulesTest {

    @Test
    fun `U-03 常态左下采集单钮_高度与右下拍照一致`() {
        assertTrue(CollectMenuRules.collectButtonVisible(collecting = false))
        assertFalse(CollectMenuRules.collectButtonVisible(collecting = true))
        assertTrue(CollectMenuRules.menuVisible(collecting = true))
        assertFalse(CollectMenuRules.menuVisible(collecting = false))
        assertTrue(CollectMenuRules.sameHeightAsPhotoButton())
        assertEquals(CollectMenuRules.COLLECT_BUTTON_BOTTOM_DP, CollectMenuRules.PHOTO_BUTTON_BOTTOM_DP)
        assertEquals(CollectMenuRules.MENU_BOTTOM_DP, CollectMenuRules.PHOTO_BUTTON_BOTTOM_DP)
        assertEquals("采集", CollectMenuRules.LABEL_COLLECT)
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
    fun `U-05 手绘轨迹仍占位块3开放_回退空草稿禁用_完成可点`() {
        val tools = CollectMenuRules.menu(hasUndoableDraft = false)
        val draw = tools.first { it.id == MapCollectRules.CollectToolId.DRAW }
        val track = tools.first { it.id == MapCollectRules.CollectToolId.TRACK }
        val back = tools.first { it.id == MapCollectRules.CollectToolId.BACK }
        val done = tools.first { it.id == MapCollectRules.CollectToolId.DONE }
        assertEquals("块3开放", draw.placeholderHint)
        assertEquals("块3开放", track.placeholderHint)
        assertFalse(back.enabled)
        assertTrue(done.enabled)
        assertNull(done.placeholderHint)
    }

    @Test
    fun `U-06 采集态只读展示_被隐藏目标层进入强制可见退出恢复`() {
        assertNull(CollectMenuRules.forceVisibleOnEnter(currentVisible = true))
        assertEquals(true, CollectMenuRules.forceVisibleOnEnter(currentVisible = false))
        assertEquals("采集中", CollectMenuRules.title(null))
        assertEquals("采集中 · 小班", CollectMenuRules.title("小班"))
    }
}
