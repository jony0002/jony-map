package com.example.xiaofucamera.core.render

import com.example.xiaofucamera.core.symbol.ResolvedSymbol
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.LineType
import com.example.xiaofucamera.domain.model.PointShape

/**
 * 分桶键（r56c 绘制层）——**同一桶内的要素必须能用同一组画笔一次画完**。
 *
 * 桶键漏字段是这类优化最典型的翻车点：漏了 `lineType`，实线和虚线被并进一个桶，
 * 虚线层会整层变实线；漏了 `pointRadiusPx`，大点小点混在一起，符号层级全乱。
 * 所以这里**把 [ResolvedSymbol] 的每一个参与落笔的字段都列出来**，
 * 不做「看起来不相关就省掉」的删减（点字段对面要素虽然无用，但同层内取值恒定，
 * 多进 key 只增加几个桶，不会画错）。
 *
 * `Float` 参与 `data class` 相等性：本类的值全部来自
 * [com.example.xiaofucamera.core.symbol.SymbolResolver]，同一配置逐位可复现
 * （mm→px 只做一次乘除），不存在「同一支笔算出两个 NaN 值」的情况。
 */
data class RenderStyleKey(
    val type: FeatureType,
    val strokeColor: Int,
    val strokeWidthPx: Float,
    val lineType: LineType,
    val fillColor: Int,
    val filled: Boolean,
    val pointShape: PointShape,
    val pointRadiusPx: Float,
    val pointFillColor: Int,
    val pointBorderColor: Int,
    val pointBorderWidthPx: Float,
    val pointIconId: String?,
) {

    /** 本桶的落笔方式（由键决定，不额外传参——桶与画法必须一一对应）。 */
    val drawMode: DrawMode
        get() = when {
            // 点：圆必须 drawCircle（r55b 已确认换 Path 抗锯齿差一档），图标只能 Drawable.draw
            type == FeatureType.POINT && pointShape == PointShape.CIRCLE -> DrawMode.POINT_MARK
            type == FeatureType.POINT && pointShape == PointShape.ICON -> DrawMode.POINT_MARK
            type == FeatureType.POINT -> DrawMode.BUCKET
            // 线/面：虚线相位沿 Path 连续推进，合并后接续处会跳相，逐要素画
            lineType != LineType.SOLID -> DrawMode.DASHED
            else -> DrawMode.BUCKET
        }

    companion object {
        fun of(type: FeatureType, symbol: ResolvedSymbol): RenderStyleKey = RenderStyleKey(
            type = type,
            strokeColor = symbol.strokeColor,
            strokeWidthPx = symbol.strokeWidthPx,
            lineType = symbol.lineType,
            fillColor = symbol.fillColor,
            filled = symbol.filled,
            pointShape = symbol.pointShape,
            pointRadiusPx = symbol.pointRadiusPx,
            pointFillColor = symbol.pointFillColor,
            pointBorderColor = symbol.pointBorderColor,
            pointBorderWidthPx = symbol.pointBorderWidthPx,
            pointIconId = symbol.pointIconId,
        )
    }
}

/**
 * 一个桶的落笔方式。
 *
 * - [BUCKET]：同桶全部要素合并进**一个** `Path`，一次 fill + 一次 stroke（draw call 从 N 降到桶数）；
 * - [DASHED]：逐要素一个 `Path`（虚线相位不能跨要素连续）；
 * - [POINT_MARK]：只出点位，由绘制端逐点 `drawCircle` / `Drawable.draw`。
 */
enum class DrawMode {
    BUCKET,
    DASHED,
    POINT_MARK,
}
