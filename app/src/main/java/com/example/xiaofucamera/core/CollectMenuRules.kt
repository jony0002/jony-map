package com.example.xiaofucamera.core

/**
 * 采集入口 UI 规则（块2a-3，2026-12-21 拍板 F；**2026-12-22 面板改版**）。
 *
 * - 常态：左下悬浮「采集」单钮（深色半透明底，与右下「拍照」按钮同高）；
 * - 采集态：隐藏常驻按钮，改为**底部通栏工具面板**（对齐 MapZone `fragment_create_tools`）：
 *   上层行 = 图层选择（几何图标 + 层名 + 下拉，右上角 ✕ 关闭），
 *   下层行 = 工具横排（手绘 / 轨迹 / 中心 / 回退 / 完成，顺序沿用 [MapCollectRules.toolbar]）；
 * - 手绘=绘制开关（暂停保留草稿），完成=提交草稿并退出（2026-12-22 拍板，写回入口唯一在完成钮）；
 * - 进入采集态只读展示目标层：目标层被隐藏时强制可见，退出恢复原显隐。
 */
object CollectMenuRules {

    const val LABEL_COLLECT = "采集"

    /** 12-22 拍板修订：采集面板打开但未选编辑图层时，图层行显示的占位文案（MapZone status_layer_none 原文）。 */
    const val LABEL_NO_TARGET = "未设置当前编辑图层"

    /** 左下悬浮采集按钮：start 留白 12dp、bottom 留白 72dp（与右下拍照组同高）。 */
    const val COLLECT_BUTTON_START_DP = 12
    const val COLLECT_BUTTON_BOTTOM_DP = 72

    /** 右下拍照按钮组：end 留白 12dp、bottom 留白 72dp（现有 MapScreen 口径，不改）。 */
    const val PHOTO_BUTTON_END_DP = 12
    const val PHOTO_BUTTON_BOTTOM_DP = 72

    /**
     * 底部工具面板行高：图层选择行 44dp、工具横排行 42dp。
     * 12-22 追加拍板：整体压低——「尽量像 MapZone 一样低一点，不要这么高」
     * （低于 MapZone fragment_create_tools 名义 50/48，收紧行内 padding 后视觉更矮）。
     */
    const val PANEL_LAYER_ROW_DP = 44
    const val PANEL_TOOLS_ROW_DP = 42

    /** 采集按钮高度是否与拍照按钮一致（同一 bottom 留白 → 底边同高）。 */
    fun sameHeightAsPhotoButton(): Boolean =
        COLLECT_BUTTON_BOTTOM_DP == PHOTO_BUTTON_BOTTOM_DP

    /** 常态左下采集单钮是否显示。 */
    fun collectButtonVisible(collecting: Boolean): Boolean = !collecting

    /** 采集态底部工具面板是否显示。 */
    fun menuVisible(collecting: Boolean): Boolean = collecting

    /** 采集态工具面板工具清单（5 项，顺序/可用性/占位提示沿用 [MapCollectRules.toolbar]）。 */
    fun menu(hasUndoableDraft: Boolean = false, drawSelected: Boolean = false): List<MapCollectRules.CollectTool> =
        MapCollectRules.toolbar(hasUndoableDraft, drawSelected)

    /**
     * 只读展示：进入采集态时若目标层当前隐藏 → 强制显示（返回 true）；
     * 返回 null 表示原本可见、无需改动（退出时无需恢复）。
     */
    fun forceVisibleOnEnter(currentVisible: Boolean): Boolean? =
        if (currentVisible) null else true
}
