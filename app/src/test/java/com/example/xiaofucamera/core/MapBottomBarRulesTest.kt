package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地图底部按钮栏规则测试（块2a-3 拍板 F 改写；**12-22 晚拍板：选中 → [属性, 删除]**）。
 *
 * - 未选中 → 空清单（底栏不渲染）；
 * - 选中 → `[属性, 删除]`，删除只对可删层（SHP 直读）开放；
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

    // 12-22 晚拍板：选中 → [属性, 删除]（删除在属性旁边，顺序钉死）
    @Test
    fun `U-01b 选中图斑时底栏为属性加删除`() {
        val actions = MapBottomBarRules.actions(
            hasSelectedSpot = true, hasAttributeLayer = true, hasDeletableLayer = true
        )
        assertEquals(
            listOf(MapBottomBarRules.ACTION_ATTRIBUTE, MapBottomBarRules.ACTION_DELETE),
            actions.map { it.id }
        )
        assertEquals("属性", actions[0].label)
        assertEquals("删除", actions[1].label)
        assertTrue(actions[0].enabled)
        assertTrue(actions[1].enabled)
        assertTrue(actions.none { it.id == MapBottomBarRules.ACTION_COLLECT })
    }

    @Test
    fun `U-02 属性可用性判据不变_图层移除时灰显`() {
        assertTrue(MapBottomBarRules.attributeEnabled(hasSelectedSpot = true, hasAttributeLayer = true))
        assertFalse(MapBottomBarRules.attributeEnabled(hasSelectedSpot = true, hasAttributeLayer = false))
        assertFalse(MapBottomBarRules.attributeEnabled(hasSelectedSpot = false, hasAttributeLayer = true))
        val selectedNoLayer =
            MapBottomBarRules.actions(hasSelectedSpot = true, hasAttributeLayer = false)
        assertEquals(
            listOf(MapBottomBarRules.ACTION_ATTRIBUTE, MapBottomBarRules.ACTION_DELETE),
            selectedNoLayer.map { it.id }
        )
        assertFalse(selectedNoLayer[0].enabled)
    }

    // 12-22 晚拍板：删除可用性 = 有选中 + 所属层是 SHP 直读层；KML 渲染层灰显（不做编辑）
    @Test
    fun `U-04 删除钮_不可删层灰显_KML不给删除`() {
        assertFalse(MapBottomBarRules.deleteEnabled(hasSelectedSpot = false, hasDeletableLayer = true))
        assertFalse(MapBottomBarRules.deleteEnabled(hasSelectedSpot = true, hasDeletableLayer = false))
        assertTrue(MapBottomBarRules.deleteEnabled(hasSelectedSpot = true, hasDeletableLayer = true))
        // KML 层选中：hasAttributeLayer 可能 true（extendedData）但 hasDeletableLayer=false
        val kmlSelection = MapBottomBarRules.actions(
            hasSelectedSpot = true, hasAttributeLayer = true, hasDeletableLayer = false
        )
        assertTrue(kmlSelection[0].enabled)
        assertFalse(kmlSelection[1].enabled)
    }
}
