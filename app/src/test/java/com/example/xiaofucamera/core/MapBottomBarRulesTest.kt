package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地图底部按钮栏规则测试（块2a-3 拍板 F 改写：采集移出底栏 → 左下悬浮钮）。
 *
 * - 未选中 → 空清单（底栏不渲染）；
 * - 选中 → 仅 `[属性]`，可用性按 hasAttributeLayer；
 * - 采集不再在底栏（入口见 [CollectMenuRules]）。
 */
class MapBottomBarRulesTest {

    @Test
    fun `U-01 未选中图斑时底栏为空_采集不再在底栏`() {
        val actions = MapBottomBarRules.actions(hasSelectedSpot = false, hasAttributeLayer = true)
        assertTrue(actions.isEmpty())
        val none = MapBottomBarRules.actions(hasSelectedSpot = false, hasAttributeLayer = false)
        assertTrue(none.isEmpty())
        assertTrue(actions.none { it.id == MapBottomBarRules.ACTION_COLLECT })
    }

    @Test
    fun `U-01b 选中图斑时底栏仅属性`() {
        val actions = MapBottomBarRules.actions(hasSelectedSpot = true, hasAttributeLayer = true)
        assertEquals(listOf(MapBottomBarRules.ACTION_ATTRIBUTE), actions.map { it.id })
        assertEquals("属性", actions.single().label)
        assertTrue(actions.single().enabled)
        assertTrue(actions.none { it.id == MapBottomBarRules.ACTION_COLLECT })
    }

    @Test
    fun `U-02 属性可用性判据不变_图层移除时灰显`() {
        assertTrue(MapBottomBarRules.attributeEnabled(hasSelectedSpot = true, hasAttributeLayer = true))
        assertFalse(MapBottomBarRules.attributeEnabled(hasSelectedSpot = true, hasAttributeLayer = false))
        assertFalse(MapBottomBarRules.attributeEnabled(hasSelectedSpot = false, hasAttributeLayer = true))
        val selectedNoLayer =
            MapBottomBarRules.actions(hasSelectedSpot = true, hasAttributeLayer = false)
        assertEquals(listOf(MapBottomBarRules.ACTION_ATTRIBUTE), selectedNoLayer.map { it.id })
        assertFalse(selectedNoLayer.single().enabled)
    }
}
