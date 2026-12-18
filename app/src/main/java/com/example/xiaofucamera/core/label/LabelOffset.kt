package com.example.xiaofucamera.core.label

import com.example.xiaofucamera.domain.model.FeatureType

/**
 * 标注相对要素的**垂直偏移**（r54b 改动四；r54f 补面要素口径）。
 *
 * 三条规则：
 * ```
 * 面（r54f）：整块**垂直居中**在锚点（面内点）上，缩放时钉在同一个地理点
 * 无背景：文字块底边 = 锚点上方 6dp        （与 r53 的 offsetY=-6 观感一致）
 * 有背景：背景底边   = 要素本体上沿上方 4dp（背景不得压住圆点/线条本体）
 * ```
 * 方向：点/线固定向上；面固定"以锚点为块心"。
 *
 * 为什么背景要按"要素本体上沿"而不是锚点算：点要素的锚点在圆心，背景底边若
 * 只离锚点 4dp，会正好压住那半个圆点，现场看到的是"标注把点盖掉了"。
 * 所以对该类要素先让出符号半径，再留 4dp 间隙。
 *
 * 面要素（r54f 现场裁定 + 参考桌面端）：标注就该在**图斑中心**，不是屏幕中心、
 * 也不该为了"不压盖"整体上浮。缩放时图斑变小、标注尺寸不变，**压盖是正常的**；
 * 反过来说，若按点/线的"底边离锚点固定偏移"处理，多行标注会把块心顶到中心上方
 * 半行到一行，缩放时看着就像标注在漂。
 * 面按锚点居中、不让出背景内边距：面的"本体"是填充区，压盖不影响读图。
 */
object LabelOffset {

    /** 无背景时文字底边到锚点的间隙（dp）。 */
    const val NO_BACKGROUND_GAP_DP = 6f

    /** 有背景时背景底边到要素本体上沿的间隙（dp）。 */
    const val BACKGROUND_GAP_DP = 4f

    /**
     * 要素本体的屏幕外框上沿（y，屏幕坐标向下为正）。
     *
     * - 点：圆心 - 符号半径
     * - 线：锚点 - 线宽的一半
     * - 面：锚点本身（见类注释的取舍）
     */
    fun bodyTopPx(
        type: FeatureType,
        anchorYPx: Float,
        pointRadiusPx: Float,
        strokeHalfPx: Float,
    ): Float = when (type) {
        FeatureType.POINT -> anchorYPx - pointRadiusPx.coerceAtLeast(0f)
        FeatureType.LINE -> anchorYPx - strokeHalfPx.coerceAtLeast(0f)
        FeatureType.POLYGON -> anchorYPx
    }

    /**
     * 文字块顶边（y）。块高由 [LabelLayout.blockHeight] 给出，背景内边距由
     * `LabelSpec.backgroundPaddingDp` 换算而来。
     *
     * 面要素走单独分支：块顶 = 锚点 − 块高/2（块心落在锚点上）。此时
     * [bodyTopPx]、[hasBackground]、[backgroundPaddingPx] 都不参与 —— 面允许压盖，
     * 也不让出背景内边距（见类注释）。
     *
     * @param bodyTopPx 仅点/线且 [hasBackground] 为 true 时参与计算
     */
    fun blockTop(
        type: FeatureType,
        anchorYPx: Float,
        bodyTopPx: Float,
        hasBackground: Boolean,
        blockHeightPx: Float,
        backgroundPaddingPx: Float,
        density: Float,
    ): Float = when (type) {
        // r54f：面标注钉在面内点（≈图斑中心），块心对齐锚点；缩放时图斑变小、
        // 标注位置不变，压盖视为正常。
        FeatureType.POLYGON -> anchorYPx - blockHeightPx / 2f
        FeatureType.POINT, FeatureType.LINE -> if (hasBackground) {
            bodyTopPx - BACKGROUND_GAP_DP * density - backgroundPaddingPx - blockHeightPx
        } else {
            anchorYPx - NO_BACKGROUND_GAP_DP * density - blockHeightPx
        }
    }

    /**
     * 垂直出屏钳制：整块（含背景内边距）不出上下边界，各留 [marginPx]。
     *
     * 与 [LabelRenderer.clampLeft] 同构，同样**不能**直接 `coerceIn(min, max)`：
     * 块比画布还高时 `max < min` 会抛异常。钳制后若背景又压到要素，按批复
     * 第 14c 条允许——"钳制优先，边缘场景可接受"。
     */
    fun clampTop(
        outerTopPx: Float,
        outerHeightPx: Float,
        canvasHeightPx: Float,
        marginPx: Float,
    ): Float {
        val minTop = marginPx.coerceAtLeast(0f)
        val maxTop = (canvasHeightPx - outerHeightPx - minTop).coerceAtLeast(minTop)
        return outerTopPx.coerceIn(minTop, maxTop)
    }
}
