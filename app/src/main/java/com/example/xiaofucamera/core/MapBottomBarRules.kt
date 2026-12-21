package com.example.xiaofucamera.core

/**
 * 地图底部按钮栏的布局与可用性规则（v0.2.3 第 4 件；R59 / R1 块1 改写；块2a-3 拍板 F 收口）。
 *
 * 按钮清单由 [actions] 一处给出，以后加按钮只往清单里追加条目并补图标，
 * 渲染层（MapBottomBar）不用改结构。
 *
 * 块2a-3（2026-12-21 拍板 F）口径：
 * - 底栏**不再放采集**：未选中 → 空清单（底栏不渲染）；选中 → 仅 `[属性]`；
 * - 「采集」入口改为**左下悬浮单钮**（高度与右下「拍照」一致，见 [CollectMenuRules]），
 *   采集态在左下方展开竖排 5 钮菜单；
 * - 「属性」仍依赖选中图斑 + 所属图层仍在（层被移除时置灰）；
 * - 采集态不渲染底栏（由采集菜单接管），本函数不表达采集态。
 *
 * r52：**不再限定 SHP 直读层**。判据 = "这个选中图斑有没有可解析属性来源的图层"
 * （SHP 直读 或 KML 渲染层）。
 */
object MapBottomBarRules {

    const val ACTION_ATTRIBUTE = "attribute"

    const val LABEL_ATTRIBUTE = "属性"

    /**
     * 采集入口 id/文案常量保留（菜单/图标映射复用）；**不再出现在底栏清单**。
     * 左下悬浮采集钮见 [CollectMenuRules]。
     */
    const val ACTION_COLLECT = "collect"

    const val LABEL_COLLECT = "采集"

    /** 底部栏一项：id 用于派发点击，label 渲染文案，enabled 决定灰显与可点。 */
    data class Action(val id: String, val label: String, val enabled: Boolean)

    /** 「属性」可用性：必须有选中图斑，且该图斑所属图层仍在（能解析出属性来源）。 */
    fun attributeEnabled(hasSelectedSpot: Boolean, hasAttributeLayer: Boolean): Boolean =
        hasSelectedSpot && hasAttributeLayer

    /**
     * 底栏清单（顺序即显示顺序）。
     *
     * - 常态·未选中 → 空（底栏不渲染）；
     * - 常态·选中 → `[属性]`；
     * - 采集态：调用方不渲染底栏（由左下采集菜单接管），本函数不表示采集态。
     */
    fun actions(hasSelectedSpot: Boolean, hasAttributeLayer: Boolean): List<Action> {
        if (!hasSelectedSpot) return emptyList()
        return listOf(
            Action(
                id = ACTION_ATTRIBUTE,
                label = LABEL_ATTRIBUTE,
                enabled = attributeEnabled(hasSelectedSpot, hasAttributeLayer)
            )
        )
    }
}
