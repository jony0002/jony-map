package com.example.xiaofucamera.core.symbol

import com.example.xiaofucamera.domain.model.SymbolSet
import com.example.xiaofucamera.domain.model.SymbolStyle
import com.example.xiaofucamera.domain.model.UniqueValueStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** 图例（r55c）：读的必须是同一份 [SymbolStyle]，顺序与配置一致。 */
class SymbolLegendTest {

    @Test
    fun itemsFollowConfiguredOrderAndCarrySameStyleInstance() {
        val styleA = SymbolStyle(polygonBorderColor = 0xFF112233.toInt())
        val styleB = SymbolStyle(polygonBorderColor = 0xFF445566.toInt())
        val set = SymbolSet(
            valueStyles = listOf(
                UniqueValueStyle(value = "B", name = "乙", style = styleB),
                UniqueValueStyle(value = "A", name = "甲", style = styleA),
            ),
        )
        val items = SymbolLegend.items(set)
        assertEquals(listOf("B", "A"), items.map { it.value })
        // 同一个对象（不是另存一套颜色）：图例与地图永远不会有第二份配色
        assertSame(styleB, items[0].style)
        assertSame(styleA, items[1].style)
    }

    @Test
    fun blankNameFallsBackToValueThenToEmptyLabel() {
        val set = SymbolSet(
            valueStyles = listOf(
                UniqueValueStyle(value = "乔木林", name = ""),
                UniqueValueStyle(value = "", name = "  "),
            ),
        )
        val items = SymbolLegend.items(set)
        assertEquals("乔木林", items[0].label)
        assertEquals("空值不能显示成空白行", SymbolLegend.EMPTY_LABEL, items[1].label)
    }

    @Test
    fun emptyTableGivesEmptyLegend() {
        assertTrue(SymbolLegend.items(SymbolSet()).isEmpty())
    }
}
