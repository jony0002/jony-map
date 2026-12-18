package com.example.xiaofucamera.core.symbol

import com.example.xiaofucamera.domain.model.SymbolRenderType
import com.example.xiaofucamera.domain.model.SymbolSet
import com.example.xiaofucamera.domain.model.SymbolStyle
import com.example.xiaofucamera.domain.model.UniqueValueStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 唯一值四件套的编辑规则（r55c）。
 *
 * 钉的都是"点了没报错、但配置已经错了"的情形：换字段没清表、重跑批量把
 * 用户调好的配色刷掉、全不重复的字段把配置表灌成几千行。
 */
class SymbolSetEditorTest {

    private val simple = SymbolSet(defaultStyle = SymbolStyle(lineColor = 0xFF111111.toInt()))

    @Test
    fun choosingFieldSwitchesToUnique() {
        val out = SymbolSetEditor.withUniqueField(simple, "地类")
        assertEquals(SymbolRenderType.UNIQUE, out.renderType)
        assertEquals("地类", out.uniqueField)
    }

    @Test
    fun changingFieldClearsOldTable() {
        // 旧表的值属于旧字段，留着就是"配了但一条都不命中"
        val withTable = simple.copy(
            renderType = SymbolRenderType.UNIQUE,
            uniqueField = "地类",
            valueStyles = listOf(UniqueValueStyle(value = "乔木林")),
        )
        val out = SymbolSetEditor.withUniqueField(withTable, "林种")
        assertEquals("林种", out.uniqueField)
        assertTrue("换字段必须清表", out.valueStyles.isEmpty())
    }

    @Test
    fun reselectingSameFieldKeepsTable() {
        val withTable = simple.copy(
            renderType = SymbolRenderType.UNIQUE,
            uniqueField = "地类",
            valueStyles = listOf(UniqueValueStyle(value = "乔木林")),
        )
        val out = SymbolSetEditor.withUniqueField(withTable, "地类")
        assertEquals(1, out.valueStyles.size)
    }

    @Test
    fun choosingPlaceholderReturnsToSimpleButKeepsTable() {
        // 「请选择」= 临时回到单一符号，切回字段时配置还在
        val unique = simple.copy(
            renderType = SymbolRenderType.UNIQUE,
            uniqueField = "地类",
            valueStyles = listOf(UniqueValueStyle(value = "乔木林")),
        )
        val out = SymbolSetEditor.withUniqueField(unique, "   ")
        assertEquals(SymbolRenderType.SIMPLE, out.renderType)
        assertEquals(null, out.uniqueField)
        assertEquals("不分类不清表", 1, out.valueStyles.size)
    }

    @Test
    fun addValueReportsWhetherItWasNew() {
        val (once, added) = SymbolSetEditor.addValue(simple, "乔木林", simple.defaultStyle)
        assertTrue(added)
        assertEquals(1, once.valueStyles.size)
        val (twice, addedAgain) = SymbolSetEditor.addValue(once, "乔木林", SymbolStyle(lineColor = 0xFF999999.toInt()))
        assertFalse("重复添加不该新增行", addedAgain)
        assertEquals(1, twice.valueStyles.size)
        assertEquals("重复添加不许覆盖已改好的样式", 0xFF111111.toInt(), twice.valueStyles[0].style.lineColor)
    }

    @Test
    fun addAllValuesIsIdempotentAndKeepsEditedStyles() {
        val first = SymbolSetEditor.addAllValues(simple, listOf("乔木林", "灌木林"))
        assertEquals(2, first.valueStyles.size)
        // 用户把第一行改成红色
        val edited = SymbolSetEditor.withValueStyle(
            first, "乔木林", first.valueStyles[0].style.copy(lineColor = 0xFFFF0000.toInt())
        )
        // 现场又点了一次「添加所有唯一值」（多了一个新值）
        val again = SymbolSetEditor.addAllValues(edited, listOf("乔木林", "灌木林", "竹林"))
        assertEquals(3, again.valueStyles.size)
        assertEquals(0xFFFF0000.toInt(), again.valueStyles[0].style.lineColor)
        assertEquals("乔木林", again.valueStyles[0].value)
    }

    @Test
    fun addAllValuesAssignsDistinctPaletteColorsInFinalOrder() {
        // 添加完还是一模一样的颜色，用户第一眼看不出分类生效了
        val out = SymbolSetEditor.addAllValues(simple, listOf("A", "B", "C"))
        val colors = out.valueStyles.map { it.style.lineColor }
        assertEquals(colors.size, colors.toSet().size)
        assertEquals(SymbolPalette.colorAt(0), colors[0])
        assertEquals(SymbolPalette.colorAt(2), colors[2])
    }

    @Test
    fun secondBatchStartsFromFinalIndexNotBatchIndex() {
        // 分两批添加时，第二批首色不能与第一批撞色
        val first = SymbolSetEditor.addAllValues(simple, listOf("A", "B"))
        val second = SymbolSetEditor.addAllValues(first, listOf("C"))
        assertEquals(SymbolPalette.colorAt(2), second.valueStyles[2].style.lineColor)
    }

    @Test
    fun addAllValuesAllowsEveryUniqueField() {
        // r55d：字段取值全不重复也放行（每块地一个编号，配色就是给人认的）。
        // 只在行数过 500 时拦，见 addAllValuesRefusesOverFiveHundredRows
        val out = SymbolSetEditor.addAllValues(simple, listOf("1", "2", "3"))
        assertEquals(3, out.valueStyles.size)
    }

    @Test
    fun addAllValuesRefusesOverFiveHundredRows() {
        // 引擎侧的第二道保险：UI 被绕过（配置从别处拷来）也不能灌进几万行
        val many = (1..501).map { "v$it" }
        assertTrue(SymbolSetEditor.addAllValues(simple, many).valueStyles.isEmpty())
        assertEquals(500, SymbolSetEditor.addAllValues(simple, many.take(500)).valueStyles.size)
    }

    @Test
    fun addAllValuesAllowsFieldWithRepeatedValuesEvenIfCountMatches() {
        // 3 要素 3 个取值但有一个重复（1、2、2）：分层成立，必须能批量添加
        val out = SymbolSetEditor.addAllValues(simple, listOf("1", "2"))
        assertEquals(2, out.valueStyles.size)
    }

    @Test
    fun paletteTintOnlyChangesColorsAndKeepsShapeAndSize() {
        val base = SymbolStyle(
            pointSizeMm = 7.5f,
            pointBorderColor = 0xFF00FF00.toInt(),
            pointBorderWidthMm = 1.2f,
            lineType = com.example.xiaofucamera.domain.model.LineType.DASHED,
        )
        val tinted = SymbolPalette.tint(base, 1)
        assertEquals(SymbolPalette.colorAt(1), tinted.pointFillColor)
        assertEquals(SymbolPalette.colorAt(1), tinted.lineColor)
        assertEquals(SymbolPalette.colorAt(1), tinted.polygonBorderColor)
        // 尺寸 / 线型 / 点描边都不动
        assertEquals(7.5f, tinted.pointSizeMm, 1e-6f)
        assertEquals(1.2f, tinted.pointBorderWidthMm, 1e-6f)
        assertEquals(com.example.xiaofucamera.domain.model.LineType.DASHED, tinted.lineType)
        assertEquals(0xFF00FF00.toInt(), tinted.pointBorderColor)
        // 面填充保留半透明，否则分类色把影像整块盖住
        assertEquals(0x33, (tinted.polygonFillColor ushr 24) and 0xFF)
    }

    @Test
    fun paletteWrapsAroundWithoutCrashing() {
        assertEquals(SymbolPalette.colorAt(0), SymbolPalette.colorAt(SymbolPalette.COLORS.size))
        assertEquals(SymbolPalette.colorAt(1), SymbolPalette.colorAt(SymbolPalette.COLORS.size + 1))
    }

    @Test
    fun editingUnknownValueDoesNotCreateGhostRow() {
        // 拼错的值不该被"改样式"顺手建成新行；新增只能走 addValue
        val out = SymbolSetEditor.withValueStyle(simple, "不存在的值", SymbolStyle())
        assertTrue(out.valueStyles.isEmpty())
    }

    @Test
    fun renameAndRemoveWorkByValue() {
        val base = SymbolSetEditor.addAllValues(simple, listOf("A", "B"))
        val renamed = SymbolSetEditor.withValueName(base, "A", "甲类")
        assertEquals("甲类", renamed.valueStyles.first { it.value == "A" }.name)
        val removed = SymbolSetEditor.removeValue(renamed, "A")
        assertEquals(1, removed.valueStyles.size)
        assertEquals("B", removed.valueStyles[0].value)
        assertTrue(SymbolSetEditor.clearValues(removed).valueStyles.isEmpty())
    }

    @Test
    fun collectorKeepsFirstSeenOrderAndTreatsMissingAsEmpty() {
        val features = listOf(
            com.example.xiaofucamera.domain.model.MapFeature(
                name = "1", type = com.example.xiaofucamera.domain.model.FeatureType.POLYGON,
                coordinates = emptyList(), extendedData = mapOf("地类" to "乔木林"),
            ),
            com.example.xiaofucamera.domain.model.MapFeature(
                name = "2", type = com.example.xiaofucamera.domain.model.FeatureType.POLYGON,
                coordinates = emptyList(), extendedData = mapOf("地类" to ""),
            ),
            com.example.xiaofucamera.domain.model.MapFeature(
                name = "3", type = com.example.xiaofucamera.domain.model.FeatureType.POLYGON,
                coordinates = emptyList(), extendedData = emptyMap(),
            ),
            com.example.xiaofucamera.domain.model.MapFeature(
                name = "4", type = com.example.xiaofucamera.domain.model.FeatureType.POLYGON,
                coordinates = emptyList(), extendedData = mapOf("地类" to "乔木林"),
            ),
        )
        assertEquals(listOf("乔木林", ""), UniqueValueCollector.values(features, "地类"))
        // 同一遍扫出最热取值次数：乔木林 2 次、空（空串 + 缺键）2 次 → 2
        val st = UniqueValueCollector.stats(features, "地类")
        assertEquals(2, st.maxFrequency)
        assertEquals(2, st.values.size)
        assertTrue(UniqueValueCollector.values(features, "  ").isEmpty())
        assertEquals(0, UniqueValueCollector.stats(features, "  ").maxFrequency)
    }
}
