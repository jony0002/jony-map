package com.example.xiaofucamera.core

/**
 * 地图底部按钮栏的布局与可用性规则（v0.2.3 第 4 件）。
 *
 * 本轮只放「属性」一个按钮，但结构按**可扩展**设计：按钮清单由 [actions] 一处给出，
 * 以后加「修边 / 分割 / 合并 / 拍照 / 导航 / 更多」只往清单里追加条目并补图标，
 * 渲染层（MapBottomBar）不用改结构。
 *
 * 与 SurveyOnUCMap 底部栏的差异（有意为之）：
 * - 参考图「合并」灰显 = 未选中要素；本应用同理，未选中图斑时「属性」置灰；
 * - 属性页需要"层名 + 要素下标"才能取到属性，故该层不在了就置灰，
 *   避免点了才弹「图层已移除」。
 *
 * r52：**不再限定 SHP 直读层**。旧实现只认 `vectorLayers`（SHP），KML/KMZ 渲染层
 * 明明有 `extendedData` 属性却按钮永远灰着——真机表现是"点了属性没反应"。
 * 现在判据改为"这个选中图斑有没有可解析属性来源的图层"（SHP 直读 或 KML 渲染层）。
 */
object MapBottomBarRules {

    const val ACTION_ATTRIBUTE = "attribute"

    const val LABEL_ATTRIBUTE = "属性"

    /** 底部栏一项：id 用于派发点击，label 渲染文案，enabled 决定灰显与可点。 */
    data class Action(val id: String, val label: String, val enabled: Boolean)

    /** 「属性」可用性：必须有选中图斑，且该图斑所属图层仍在（能解析出属性来源）。 */
    fun attributeEnabled(hasSelectedSpot: Boolean, hasAttributeLayer: Boolean): Boolean =
        hasSelectedSpot && hasAttributeLayer

    /**
     * 本轮按钮清单（顺序即显示顺序）。
     *
     * 预留口径：后续按钮在此追加，**不改变**本函数签名——参数不够时加带默认值的
     * 形参（如 [hasSelectedSpot] 的同类状态），渲染层仍只认 `List<Action>`。
     *
     * **不常驻**（第 4 轮追加批复）：未选中图斑时返回空清单 → 整条栏不出现。
     * 以前是「常驻但置灰」，用户嫌它一直压在图上；现在点图斑才浮出来。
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
