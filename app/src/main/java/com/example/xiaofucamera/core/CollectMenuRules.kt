package com.example.xiaofucamera.core

/**
 * 采集入口 UI 规则（块2a-3，2026-12-21 拍板 F）。
 *
 * - 常态：左下悬浮「采集」单钮，高度与右下「拍照」按钮一致（同一 `bottom` 留白常量）；
 * - 采集态：隐藏常驻按钮，在原左下采集按钮位置展开竖排 5 钮菜单
 *   （手绘 / 轨迹 / 中心 / 回退 / 完成，顺序沿用 [MapCollectRules.toolbar]）；
 * - 2a-3 只做菜单/选层：手绘/轨迹仍占位「块3开放」，回退空草稿禁用，中心=定位，完成=退出；
 * - 进入采集态只读展示目标层：目标层被隐藏时强制可见，退出恢复原显隐。
 */
object CollectMenuRules {

    const val LABEL_COLLECT = "采集"
    const val TITLE_PREFIX = "采集中"

    /** 左下悬浮采集按钮：start 留白 12dp、bottom 留白 72dp（与右下拍照组同高）。 */
    const val COLLECT_BUTTON_START_DP = 12
    const val COLLECT_BUTTON_BOTTOM_DP = 72

    /** 右下拍照按钮组：end 留白 12dp、bottom 留白 72dp（现有 MapScreen 口径，不改）。 */
    const val PHOTO_BUTTON_END_DP = 12
    const val PHOTO_BUTTON_BOTTOM_DP = 72

    /** 采集态竖排菜单：左下、底部留白与拍照按钮一致。 */
    const val MENU_START_DP = 12
    const val MENU_BOTTOM_DP = 72

    /** 采集按钮高度是否与拍照按钮一致（同一 bottom 留白 → 底边同高）。 */
    fun sameHeightAsPhotoButton(): Boolean =
        COLLECT_BUTTON_BOTTOM_DP == PHOTO_BUTTON_BOTTOM_DP && MENU_BOTTOM_DP == PHOTO_BUTTON_BOTTOM_DP

    /** 常态左下采集单钮是否显示。 */
    fun collectButtonVisible(collecting: Boolean): Boolean = !collecting

    /** 采集态左下竖排菜单是否显示。 */
    fun menuVisible(collecting: Boolean): Boolean = collecting

    /** 采集态多按钮菜单（5 项，顺序/可用性/占位提示沿用 [MapCollectRules.toolbar]）。 */
    fun menu(hasUndoableDraft: Boolean = false): List<MapCollectRules.CollectTool> =
        MapCollectRules.toolbar(hasUndoableDraft)

    /** 菜单上方小标签「采集中 · 层名」。 */
    fun title(layerName: String?): String =
        if (layerName.isNullOrBlank()) TITLE_PREFIX else "$TITLE_PREFIX · $layerName"

    /**
     * 只读展示：进入采集态时若目标层当前隐藏 → 强制显示（返回 true）；
     * 返回 null 表示原本可见、无需改动（退出时无需恢复）。
     */
    fun forceVisibleOnEnter(currentVisible: Boolean): Boolean? =
        if (currentVisible) null else true
}
