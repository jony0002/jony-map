package com.example.xiaofucamera.core.symbol

import com.example.xiaofucamera.domain.model.LineType
import com.example.xiaofucamera.domain.model.PointShape
import com.example.xiaofucamera.domain.model.SymbolStyle

/**
 * 符号设置的**纯逻辑**（r55b）：所有改动都经这里产出新的 [SymbolStyle]。
 *
 * 与 `LabelSpecEditor` 同一条纪律——UI 不直接 `copy(...)`。这里的每条规则都属于
 * "错了不崩、但画出来是错的"那一类：
 * - 线宽 0 → 一条线都看不见（不是"最细"，是"没有"）；
 * - 点大小超界 → 20mm 的点在 17 级下能把整个图斑糊住；
 * - 颜色 alpha 被取色器写成 0 → 要素彻底消失；
 * - 选了"图标"但没选图标 → 解析层会折回圆形，用户以为点了没反应。
 *
 * 放在纯 JVM 里，这些边界才能被单测和变异钉住。
 */
object SymbolEditor {

    /** 线宽/边界线宽上限（mm）。0.8mm 就已在图上很粗，5mm 是"信号线"级别的上限。 */
    const val MIN_WIDTH_MM = 0f
    const val MAX_WIDTH_MM = 5f

    /** 点大小（直径）上下限（mm）。 */
    const val MIN_POINT_SIZE_MM = 0.5f
    const val MAX_POINT_SIZE_MM = 20f

    /** 描边宽度为 0 表示"不画描边"，是合法值，不参与下限抬升。 */
    const val NO_BORDER_MM = 0f

    /**
     * 图标点的推荐尺寸（mm）：图标小于 4mm 时细节全糊，切到图标时顺手抬到这个值。
     *
     * 6mm 真机上偏大（≈99px@420dpi，是标注字高的 2.5 倍，图标会盖住半个图斑），
     * 4mm（≈66px）与默认 1.8mm 实心点、3mm 标注字大致同一视线量级。
     */
    const val ICON_RECOMMENDED_SIZE_MM = 4f

    /** 填充不透明度预设：半透明（默认，能看见底图）。 */
    const val FILL_ALPHA_SOLID = 0xFF

    /** 把任意输入收进 [MIN_WIDTH_MM]~[MAX_WIDTH_MM]。NaN 当成 0（滑块异常值的兜底）。 */
    fun clampWidthMm(mm: Float): Float = if (mm.isNaN()) MIN_WIDTH_MM else mm.coerceIn(MIN_WIDTH_MM, MAX_WIDTH_MM)

    /** 点大小钳制；同样处理 NaN。 */
    fun clampPointSizeMm(mm: Float): Float =
        if (mm.isNaN()) MIN_POINT_SIZE_MM else mm.coerceIn(MIN_POINT_SIZE_MM, MAX_POINT_SIZE_MM)

    /** 取颜色的 alpha 分量（0~255）。 */
    fun alphaOf(argb: Int): Int = (argb ushr 24) and 0xFF

    /**
     * 换 alpha 但**保留 RGB**。
     *
     * 取色器只调透明度时不该顺手把颜色改掉；alpha 越界收进 0~255。
     */
    fun withAlpha(argb: Int, alpha: Int): Int =
        (argb and 0x00FFFFFF) or ((alpha.coerceIn(0, 255)) shl 24)

    // ---- 面 ----

    fun withPolygonBorderColor(style: SymbolStyle, argb: Int): SymbolStyle =
        style.copy(polygonBorderColor = argb)

    fun withPolygonBorderWidth(style: SymbolStyle, mm: Float): SymbolStyle =
        style.copy(polygonBorderWidthMm = clampWidthMm(mm))

    fun withPolygonFillColor(style: SymbolStyle, argb: Int): SymbolStyle =
        style.copy(polygonFillColor = argb)

    /**
     * 填充开关。
     *
     * 关掉填充时**不动**颜色：现场做法是"先留着颜色，临时看一眼空心效果"，
     * 清掉颜色等于把用户的配色选择一起丢了。
     */
    fun withPolygonFilled(style: SymbolStyle, filled: Boolean): SymbolStyle =
        style.copy(polygonFilled = filled)

    // ---- 线 ----

    fun withLineColor(style: SymbolStyle, argb: Int): SymbolStyle =
        style.copy(lineColor = argb)

    fun withLineWidth(style: SymbolStyle, mm: Float): SymbolStyle =
        style.copy(lineWidthMm = clampWidthMm(mm))

    fun withLineType(style: SymbolStyle, type: LineType): SymbolStyle =
        style.copy(lineType = type)

    // ---- 点 ----

    /**
     * 切换点形状（r55c 口径：形状与图标**互斥**）。
     *
     * - 选几何形状（圆/方/长方/三角）→ **清掉图标**。形状格与图标格是两个并列的
     *   分类，留着 `pointIcon` 不生效却还在配置里，下次打开面板会看到"形状是圆、
     *   图标是针叶"的矛盾状态（现场会当成 bug 报）。
     * - 选 [PointShape.ICON] 但**没有图标**时保持原形状——否则用户点了"图标"却看到
     *   一个圆点，会以为功能坏了。图标的选择走 [withPointIcon]（选了图标即自动切 ICON）。
     */
    fun withPointShape(style: SymbolStyle, shape: PointShape): SymbolStyle {
        if (shape == PointShape.ICON) {
            // 已有图标 = 切到图标渲染；没有图标就维持现状（不制造无从绘制的状态）
            return if (style.pointIcon.isNullOrBlank()) style else style.copy(pointShape = PointShape.ICON)
        }
        return style.copy(pointShape = shape, pointIcon = null)
    }

    /**
     * 选图标：**设图标即切 ICON 形状**，并把尺寸抬到 [ICON_RECOMMENDED_SIZE_MM]
     * （只在当前尺寸更小时抬，不把用户调大的值压回去）。
     *
     * @param iconId null/空白 = 取消图标，回落圆形
     */
    fun withPointIcon(style: SymbolStyle, iconId: String?): SymbolStyle {
        if (iconId.isNullOrBlank()) {
            return style.copy(pointIcon = null, pointShape = PointShape.CIRCLE)
        }
        val size = if (style.pointSizeMm < ICON_RECOMMENDED_SIZE_MM) {
            ICON_RECOMMENDED_SIZE_MM
        } else {
            style.pointSizeMm
        }
        return style.copy(pointIcon = iconId, pointShape = PointShape.ICON, pointSizeMm = size)
    }

    fun withPointFillColor(style: SymbolStyle, argb: Int): SymbolStyle =
        style.copy(pointFillColor = argb)

    fun withPointBorderColor(style: SymbolStyle, argb: Int): SymbolStyle =
        style.copy(pointBorderColor = argb)

    /** 点描边宽：0 = 不画（合法，不抬到下限）。 */
    fun withPointBorderWidth(style: SymbolStyle, mm: Float): SymbolStyle =
        style.copy(pointBorderWidthMm = clampWidthMm(mm))

    fun withPointSize(style: SymbolStyle, mm: Float): SymbolStyle =
        style.copy(pointSizeMm = clampPointSizeMm(mm))
}
