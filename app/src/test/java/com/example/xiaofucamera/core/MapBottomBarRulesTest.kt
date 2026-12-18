package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.2.3 第 4 件：地图底部按钮栏规则测试。
 *
 * 本轮只放「属性」，但结构要能扩展——所以这里既锁**当前只有一项**，
 * 也锁**灰显条件**（未选中图斑时整条栏不出现；图斑所属 SHP 层已移除时按钮灰显）。
 * 后者是真机踩过的坑：层被移除后仍带着 SelectedSpot，点进去会拿到 featureIndex=-1。
 */
class MapBottomBarRulesTest {

    @Test
    fun `本轮只有属性一个按钮`() {
        val actions = MapBottomBarRules.actions(hasSelectedSpot = true, hasAttributeLayer = true)
        assertEquals(1, actions.size)
        assertEquals(MapBottomBarRules.ACTION_ATTRIBUTE, actions.single().id)
        assertEquals("属性", actions.single().label)
    }

    @Test
    fun `选中图斑且图层在时属性可点`() {
        assertTrue(MapBottomBarRules.attributeEnabled(hasSelectedSpot = true, hasAttributeLayer = true))
        assertTrue(
            MapBottomBarRules.actions(hasSelectedSpot = true, hasAttributeLayer = true).single().enabled
        )
    }

    @Test
    fun `未选中图斑时不返回任何按钮 即整条栏不常驻`() {
        // 第 4 轮追加批复：按钮栏不要常驻地图，点图斑才出来 ⇒ 清单必须为空
        assertTrue(
            MapBottomBarRules.actions(hasSelectedSpot = false, hasAttributeLayer = true).isEmpty()
        )
        // 可用性函数本身仍给 false，两个口径不冲突
        assertFalse(MapBottomBarRules.attributeEnabled(hasSelectedSpot = false, hasAttributeLayer = true))
    }

    @Test
    fun `图斑所属图层已移除时属性灰显`() {
        // SelectedSpot 可能残留（层被删但选中态没清）：此时解析不到 featureIndex，不能放行
        assertFalse(MapBottomBarRules.attributeEnabled(hasSelectedSpot = true, hasAttributeLayer = false))
        assertFalse(
            MapBottomBarRules.actions(hasSelectedSpot = true, hasAttributeLayer = false).single().enabled
        )
    }

    @Test
    fun `两者都不满足时清单为空`() {
        val actions = MapBottomBarRules.actions(hasSelectedSpot = false, hasAttributeLayer = false)
        assertTrue(actions.isEmpty())
    }

    @Test
    fun `按钮顺序稳定且 id 唯一`() {
        val actions = MapBottomBarRules.actions(hasSelectedSpot = true, hasAttributeLayer = true)
        assertEquals(actions.map { it.id }.distinct(), actions.map { it.id })
        // 首个按钮固定为属性（后续按钮只在尾部追加，避免老用户的肌肉记忆被打乱）
        assertEquals(MapBottomBarRules.ACTION_ATTRIBUTE, actions.first().id)
    }
}
