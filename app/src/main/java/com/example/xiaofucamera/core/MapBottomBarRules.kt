package com.example.xiaofucamera.core

/**
 * 地图底部按钮栏的布局与可用性规则（v0.2.3 第 4 件；R59 / R1 块1 改写为三态）。
 *
 * 按钮清单由 [actions] 一处给出，以后加按钮只往清单里追加条目并补图标，
 * 渲染层（MapBottomBar）不用改结构。
 *
 * R1（块1，JonyMap）拍板口径：
 * - 底栏**常驻**「采集」（不叫「编辑」）：未选中 `[采集]`；选中 `[属性, 采集]`；
 * - 属性仍走选中上下文栏（属性页需要"层名 + 要素下标"才能取到属性，该层不在了就置灰）；
 * - **不做底栏常驻编辑**（加点/线/面/撤销/保存不放底栏；采集态由采集工具栏接管，底栏不出现）。
 *
 * r52：**不再限定 SHP 直读层**。旧实现只认 `vectorLayers`（SHP），KML/KMZ 渲染层
 * 明明有 `extendedData` 属性却按钮永远灰着——真机表现是"点了属性没反应"。
 * 现在判据改为"这个选中图斑有没有可解析属性来源的图层"（SHP 直读 或 KML 渲染层）。
 */
object MapBottomBarRules {

    const val ACTION_ATTRIBUTE = "attribute"

    const val LABEL_ATTRIBUTE = "属性"

    /** 采集入口（块1 常驻）。点开底部弹可编辑图层选择栏（见 MapCollectRules）。 */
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
     * - 常态·未选中 → `[采集]`（常驻）；
     * - 常态·选中 → `[属性, 采集]`；
     * - 采集态：调用方不渲染底栏（由 CollectToolbar 接管），本函数不表示采集态。
     *
     * 预留口径：后续按钮在此追加，**不改变**本函数签名——参数不够时加带默认值的形参，
     * 渲染层仍只认 `List<Action>`。
     */
    fun actions(hasSelectedSpot: Boolean, hasAttributeLayer: Boolean): List<Action> {
        val collect = Action(id = ACTION_COLLECT, label = LABEL_COLLECT, enabled = true)
        if (!hasSelectedSpot) return listOf(collect)
        return listOf(
            Action(
                id = ACTION_ATTRIBUTE,
                label = LABEL_ATTRIBUTE,
                enabled = attributeEnabled(hasSelectedSpot, hasAttributeLayer)
            ),
            collect,
        )
    }
}
