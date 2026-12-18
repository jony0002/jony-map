package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地图底部按钮栏规则测试（v0.2.3 第 4 件 → R1 块1 三态改写）。
 *
 * R1 拍板（JonyMap 块1）：
 * - 底栏**常驻**「采集」（不叫「编辑」）：未选中 `[采集]`；选中 `[属性, 采集]`；
 * - 「属性」仍依赖选中图斑 + 所属图层仍在（层被移除时置灰，点进去会拿 featureIndex=-1）；
 * - 采集态不渲染底栏（由采集工具栏接管），本函数不表达采集态。
 */
class MapBottomBarRulesTest {

    // B-01：未选中 → 常驻只有「采集」，且可点
    @Test
    fun `B-01 未选中图斑时底栏常驻采集`() {
        val actions = MapBottomBarRules.actions(hasSelectedSpot = false, hasAttributeLayer = true)
        assertEquals(1, actions.size)
        assertEquals(MapBottomBarRules.ACTION_COLLECT, actions.single().id)
        assertEquals("采集", actions.single().label)
        assertTrue(actions.single().enabled)
    }

    // B-02：选中 → [属性, 采集] 顺序固定；属性可用性按 hasAttributeLayer
    @Test
    fun `B-02 选中图斑时底栏为属性加采集`() {
        val actions = MapBottomBarRules.actions(hasSelectedSpot = true, hasAttributeLayer = true)
        assertEquals(
            listOf(MapBottomBarRules.ACTION_ATTRIBUTE, MapBottomBarRules.ACTION_COLLECT),
            actions.map { it.id }
        )
        assertEquals("属性", actions[0].label)
        assertEquals("采集", actions[1].label)
        assertTrue(actions[0].enabled)
        assertTrue(actions[1].enabled)
        assertTrue(MapBottomBarRules.attributeEnabled(hasSelectedSpot = true, hasAttributeLayer = true))
    }

    // B-03：图层已移除 → 属性灰显、采集仍可点；两者都不满足仍有采集
    @Test
    fun `B-03 属性灰显不影响采集常驻`() {
        assertFalse(MapBottomBarRules.attributeEnabled(hasSelectedSpot = true, hasAttributeLayer = false))
        val selectedNoLayer =
            MapBottomBarRules.actions(hasSelectedSpot = true, hasAttributeLayer = false)
        assertEquals(
            listOf(MapBottomBarRules.ACTION_ATTRIBUTE, MapBottomBarRules.ACTION_COLLECT),
            selectedNoLayer.map { it.id }
        )
        assertFalse(selectedNoLayer[0].enabled)
        assertTrue(selectedNoLayer[1].enabled)

        val none = MapBottomBarRules.actions(hasSelectedSpot = false, hasAttributeLayer = false)
        assertEquals(listOf(MapBottomBarRules.ACTION_COLLECT), none.map { it.id })
        assertTrue(none.single().enabled)
        assertFalse(MapBottomBarRules.attributeEnabled(hasSelectedSpot = false, hasAttributeLayer = false))
    }

    @Test
    fun `按钮 id 唯一且采集在选中态排最后`() {
        val actions = MapBottomBarRules.actions(hasSelectedSpot = true, hasAttributeLayer = true)
        assertEquals(actions.map { it.id }.distinct(), actions.map { it.id })
        assertEquals(MapBottomBarRules.ACTION_COLLECT, actions.last().id)
    }
}
