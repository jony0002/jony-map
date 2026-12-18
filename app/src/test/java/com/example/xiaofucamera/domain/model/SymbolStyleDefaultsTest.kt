package com.example.xiaofucamera.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SymbolStyle] 的 13 个默认值（r55a）。
 *
 * 为什么逐条钉默认值：符号默认值是"用户从没设置过符号时看到的样子"，
 * 也是唯一值表新建一行时的初始样式。它被悄悄改一下（比如把 0.3mm 改成 0.5mm），
 * 界面上看不出来，但所有图层的初始观感会一起变，而且没人会想到去查这里。
 */
class SymbolStyleDefaultsTest {

    private val style = SymbolStyle()

    @Test
    fun polygonDefaults() {
        assertEquals(0xFF2E7D32.toInt(), style.polygonBorderColor)
        assertEquals(0.3f, style.polygonBorderWidthMm, 1e-6f)
        assertEquals(0x33E53935, style.polygonFillColor)
        assertTrue(style.polygonFilled)
    }

    @Test
    fun lineDefaults() {
        assertEquals(0xFF6D4C41.toInt(), style.lineColor)
        assertEquals(0.3f, style.lineWidthMm, 1e-6f)
        assertEquals(LineType.SOLID, style.lineType)
    }

    @Test
    fun pointDefaults() {
        assertEquals(PointShape.CIRCLE, style.pointShape)
        assertEquals(0xFFFFFFFF.toInt(), style.pointBorderColor)
        assertEquals(0.3f, style.pointBorderWidthMm, 1e-6f)
        assertEquals(0xFF1E88E5.toInt(), style.pointFillColor)
        assertEquals(1.8f, style.pointSizeMm, 1e-6f)
        assertNull("默认不挂图标：否则点会莫名其妙画成图标而不是圆点", style.pointIcon)
    }

    @Test
    fun symbolSetDefaultsToSimpleWithOwnDefaultStyle() {
        val set = SymbolSet()
        assertEquals(SymbolRenderType.SIMPLE, set.renderType)
        assertNull(set.uniqueField)
        assertTrue(set.valueStyles.isEmpty())
        assertEquals(SymbolStyle(), set.defaultStyle)
        // 唯一值表里的行也必须自带一份样式，不能靠外层兜（否则删到空表就没有样式可用）
        assertEquals(SymbolStyle(), UniqueValueStyle().style)
        assertTrue(UniqueValueStyle().name.isEmpty())
    }
}
