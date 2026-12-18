package com.example.xiaofucamera.core

/**
 * 地图页工具面板（BottomSheet）条目规则（块1，R1 拍板 UQ-04 / UQ-10）。
 *
 * 口径（UQ-10 拍板）：工具面板只放 **图例 / 设置 / 关于 / 授权说明**；
 * AR / RTK 入口不重复放（AR 走图层菜单 / 相机内开关，RTK 走设置页）。
 * 照片范围 / 刷新 / 放大 / 缩小 / 地图页左上返回已删（R59），不出现在任何入口清单。
 */
object MapToolSheetRules {

    enum class Section(val label: String) { VIEW("视图"), SYSTEM("系统") }

    enum class ToolId { LEGEND, SETTINGS, ABOUT, LICENSE }

    data class Tool(
        val id: ToolId,
        val label: String,
        val section: Section,
        val enabled: Boolean,
        val description: String? = null,
    )

    const val LABEL_LEGEND = "图例"
    const val LABEL_SETTINGS = "设置"
    const val LABEL_ABOUT = "关于"
    const val LABEL_LICENSE = "授权说明"

    const val DESC_LEGEND_EMPTY = "当前没有带分类符号的可见图层"
    const val DESC_LICENSE = "标准版与专业版功能说明"

    /** 地图页常驻入口（块1 收口后：定位 / 图层管理 / 普通拍照 / 工具）。 */
    const val ENTRY_LOCATE = "locate"
    const val ENTRY_LAYERS = "layers"
    const val ENTRY_CAPTURE = "capture"
    const val ENTRY_TOOLS = "tools"

    fun residentEntries(): List<String> =
        listOf(ENTRY_LOCATE, ENTRY_LAYERS, ENTRY_CAPTURE, ENTRY_TOOLS)

    /** 已删除入口（R59 拍板）：照片范围 / 刷新 / 放大 / 缩小 / 地图页左上返回。 */
    fun removedEntries(): List<String> =
        listOf("photoRange", "refresh", "zoomIn", "zoomOut", "mapBack")

    /**
     * 工具面板条目（顺序固定）。
     * 图例 enabled = 有分类图例可展示；设置/关于/授权说明恒可点。
     * 规则层只返回条目，不含任何 AR / RTK 初始化标志（UQ-10：不重复放）。
     */
    fun tools(legendAvailable: Boolean): List<Tool> = listOf(
        Tool(
            id = ToolId.LEGEND,
            label = LABEL_LEGEND,
            section = Section.VIEW,
            enabled = legendAvailable,
            description = if (legendAvailable) null else DESC_LEGEND_EMPTY,
        ),
        Tool(id = ToolId.SETTINGS, label = LABEL_SETTINGS, section = Section.SYSTEM, enabled = true),
        Tool(id = ToolId.ABOUT, label = LABEL_ABOUT, section = Section.SYSTEM, enabled = true),
        Tool(
            id = ToolId.LICENSE,
            label = LABEL_LICENSE,
            section = Section.SYSTEM,
            enabled = true,
            description = DESC_LICENSE,
        ),
    )

    /** 按分区聚合（保持分区首次出现顺序）。 */
    fun sections(legendAvailable: Boolean): List<Pair<Section, List<Tool>>> =
        tools(legendAvailable).groupBy { it.section }.map { (section, list) -> section to list }
}
