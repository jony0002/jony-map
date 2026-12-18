package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 工具面板条目规则测试（R1 块1，UQ-04 / UQ-10）。
 */
class MapToolSheetRulesTest {

    // T-01：条目清单只含 图例/设置/关于/授权说明，顺序固定
    @Test
    fun `T-01 工具面板只含四项且顺序固定`() {
        val tools = MapToolSheetRules.tools(legendAvailable = true)
        assertEquals(
            listOf(
                MapToolSheetRules.ToolId.LEGEND,
                MapToolSheetRules.ToolId.SETTINGS,
                MapToolSheetRules.ToolId.ABOUT,
                MapToolSheetRules.ToolId.LICENSE,
            ),
            tools.map { it.id }
        )
        assertEquals(
            listOf("图例", "设置", "关于", "授权说明"),
            tools.map { it.label }
        )
    }

    // T-02：AR / RTK 不重复出现在工具面板
    @Test
    fun `T-02 工具面板不含 AR 与 RTK 入口`() {
        val labels = MapToolSheetRules.tools(legendAvailable = true).map { it.label }
        assertFalse(labels.any { it.contains("AR", ignoreCase = true) })
        assertFalse(labels.any { it.contains("RTK", ignoreCase = true) })
        assertFalse(labels.any { it.contains("专业版") })
    }

    // T-03：图例可用性 —— 有分类图例才可点，无图例时给说明
    @Test
    fun `T-03 图例条目按可用性启用并给原因`() {
        val withLegend = MapToolSheetRules.tools(legendAvailable = true).first()
        assertTrue(withLegend.enabled)
        assertNull(withLegend.description)

        val withoutLegend = MapToolSheetRules.tools(legendAvailable = false).first()
        assertFalse(withoutLegend.enabled)
        assertEquals(MapToolSheetRules.DESC_LEGEND_EMPTY, withoutLegend.description)
    }

    // T-04：设置/关于/授权说明恒可点
    @Test
    fun `T-04 系统组三项恒可点`() {
        listOf(true, false).forEach { legend ->
            val tools = MapToolSheetRules.tools(legend).filter {
                it.section == MapToolSheetRules.Section.SYSTEM
            }
            assertEquals(3, tools.size)
            assertTrue(tools.all { it.enabled })
        }
        val license = MapToolSheetRules.tools(true).first {
            it.id == MapToolSheetRules.ToolId.LICENSE
        }
        assertEquals(MapToolSheetRules.DESC_LICENSE, license.description)
    }

    // T-05：分区聚合 —— 视图 1 项 + 系统 3 项，顺序稳定
    @Test
    fun `T-05 分区聚合顺序稳定`() {
        val sections = MapToolSheetRules.sections(legendAvailable = true)
        assertEquals(
            listOf(MapToolSheetRules.Section.VIEW, MapToolSheetRules.Section.SYSTEM),
            sections.map { it.first }
        )
        assertEquals(1, sections[0].second.size)
        assertEquals(3, sections[1].second.size)
        assertNotNull(sections.firstOrNull { it.first == MapToolSheetRules.Section.VIEW })
    }

    // T-06：常驻入口 = 定位/图层管理/拍照/工具；已删入口清单钉死
    @Test
    fun `T-06 常驻入口与已删入口清单`() {
        assertEquals(
            listOf(
                MapToolSheetRules.ENTRY_LOCATE,
                MapToolSheetRules.ENTRY_LAYERS,
                MapToolSheetRules.ENTRY_CAPTURE,
                MapToolSheetRules.ENTRY_TOOLS,
            ),
            MapToolSheetRules.residentEntries()
        )
        assertEquals(
            listOf("photoRange", "refresh", "zoomIn", "zoomOut", "mapBack"),
            MapToolSheetRules.removedEntries()
        )
        // 已删入口不得出现在常驻入口里
        assertTrue(MapToolSheetRules.residentEntries().none {
            it in MapToolSheetRules.removedEntries()
        })
    }
}
