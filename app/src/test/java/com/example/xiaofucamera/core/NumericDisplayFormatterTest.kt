package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 数值展示格式化单测（收尾批次第 1 件）：科学计数法/普通小数智能截断 2 位
 * （HALF_UP + 去尾零），文本字段原样，边界值保底（过大/过小不动）。
 */
class NumericDisplayFormatterTest {

    /** 1) DBF 科学计数法真机样张（林场 #1785 属性页实测值）。 */
    @Test
    fun scientificNotation_dbfSamples() {
        assertEquals("25.2", NumericDisplayFormatter.format("2.52000000000e+001"))
        assertEquals("0", NumericDisplayFormatter.format("0.00000000000e+000"))
        assertEquals("2690.44", NumericDisplayFormatter.format("2.69044090050e+003"))
        assertEquals("16820.59", NumericDisplayFormatter.format("1.6820592286e+004"))
    }

    /** 2) 一般小数：2 位 HALF_UP + 去尾零。 */
    @Test
    fun decimals_twoPlacesHalfUpStripZero() {
        assertEquals("0.12", NumericDisplayFormatter.format("0.123"))
        assertEquals("0.13", NumericDisplayFormatter.format("0.125")) // HALF_UP
        assertEquals("12.35", NumericDisplayFormatter.format(" 12.345 "))
        assertEquals("-3.46", NumericDisplayFormatter.format("-3.456"))
        assertEquals("2.5", NumericDisplayFormatter.format("2.50"))
        assertEquals("2", NumericDisplayFormatter.format("2.0"))
        assertEquals("100", NumericDisplayFormatter.format("100.00"))
    }

    /** 3) 整数与零：无小数尾零。 */
    @Test
    fun integers_andZero() {
        assertEquals("5", NumericDisplayFormatter.format("5"))
        assertEquals("-7", NumericDisplayFormatter.format("-7"))
        assertEquals("0", NumericDisplayFormatter.format("0"))
        assertEquals("0", NumericDisplayFormatter.format("-0.0"))
    }

    /** 4) 文本字段不动（批复硬约束）。 */
    @Test
    fun textFields_untouched() {
        assertEquals("石航山4号路", NumericDisplayFormatter.format("石航山4号路"))
        assertEquals("田顺,涂书权", NumericDisplayFormatter.format("田顺,涂书权"))
        assertEquals("TB_油茶", NumericDisplayFormatter.format("TB_油茶"))
        assertEquals("", NumericDisplayFormatter.format(""))
    }

    /** 5) 边界值保底：过大/过小原样返回（2 位截断会损失有效数字）。 */
    @Test
    fun boundaryValues_passthrough() {
        assertEquals("1e20", NumericDisplayFormatter.format("1e20"))
        assertEquals("1e-9", NumericDisplayFormatter.format("1e-9"))
        assertEquals("1234567890123456", NumericDisplayFormatter.format("1234567890123456"))
        assertEquals("0.0000001", NumericDisplayFormatter.format("0.0000001"))
    }

    /** 6) 数值语义的千分位/带单位串不算数值 → 原样（宁可不格式化，不可错读）。 */
    @Test
    fun malformedNumbers_passthrough() {
        assertEquals("1,234.5", NumericDisplayFormatter.format("1,234.5"))
        assertEquals("12m", NumericDisplayFormatter.format("12m"))
        assertEquals("--1", NumericDisplayFormatter.format("--1"))
    }
}
