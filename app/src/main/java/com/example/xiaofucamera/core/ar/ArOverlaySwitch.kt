package com.example.xiaofucamera.core.ar

/**
 * AR 叠加总开关的**唯一判定处**（相机页工具栏图标 / 设置页开关 / 叠加层本体共用）。
 *
 * 为什么要有这个对象：开关语义不止"画不画环"，它还决定**投影循环跑不跑**、
 * 右上角浮窗（方位角/俯仰角读数）出不出现。这三件事以前各自散落在 Composable 里，
 * 任何一处漏判都会让"关了还在耗电"或"开了却不画"重新出现。
 *
 * 口径（用户批复）：
 * - 开：启用 AR 叠加，浮窗才出现；
 * - 关：浮窗不出现、投影循环不跑（省电），状态栏方位角/俯仰角信息也不显示。
 *
 * 另外两条与开关无关的既有约束仍然生效（见 [ArSpotOverlay] 文档）：
 * 必须有选中图斑外环、必须是后置镜头（前置预览是镜像的，投影会左右反）。
 */
object ArOverlaySwitch {

    /**
     * 是否绘制 AR 叠加层（= 是否进入投影循环）。
     *
     * @param enabled 用户开关（`AppSettings.arLayerSettings.enabled`）
     * @param backCamera 当前是否后置镜头
     * @param ringVertexCount 选中要素的顶点数（面/点按"环"口径 < 3 视为无几何；
     *   线按折线口径 < 2 视为无几何）
     * @param closed 形态是否闭合（面/点 true，线 false）。线要素两个顶点就能画一段，
     *   所以下限必须跟着形态走——否则选中线时 AR 面板整块不出现
     */
    fun shouldRender(
        enabled: Boolean,
        backCamera: Boolean,
        ringVertexCount: Int,
        closed: Boolean = true,
    ): Boolean = enabled && backCamera &&
        ringVertexCount >= if (closed) ArSpotShape.CLOSED_MIN_VERTICES else ArSpotShape.OPEN_MIN_VERTICES

    /** 工具栏图标点击后的新状态（单一取反，避免两处各写一份 `!=`）。 */
    fun toggled(current: Boolean): Boolean = !current

    /**
     * 图标着色：开 = 高亮（与"水印开/缩略图开"同一套提亮口径），关 = 白。
     * 返回值交给 UI 决定具体色值，这里只回答"该不该高亮"。
     */
    fun highlighted(enabled: Boolean): Boolean = enabled
}

/**
 * 右上角浮窗首行文案。
 *
 * 用户批复（v0.2.4 现场）：「AR图斑.不可信」改为「AR图斑仅供参照」，
 * **无标点、无中间点**——所以标题是"AR图斑"直接拼档位词，中间不许出现 `·` 或空格。
 * 档位仍保留（色块与措辞区分可靠度），只是不再用标点分隔。
 *
 * 断言这一点的单测 [com.example.xiaofucamera.core.ar.ArBadgeTextTest] 是刻意的：
 * 文案是产品口径，不能被后续"美化"顺手改回带分隔符的样式。
 */
object ArBadgeText {

    const val PREFIX = "AR图斑"

    /** 档位词（按置信度）。POOR 由原「不可信」改为「仅供参照」。 */
    fun levelWord(level: ConfidenceLevel): String = when (level) {
        ConfidenceLevel.GOOD -> "可靠"
        ConfidenceLevel.FAIR -> "仅供参考"
        ConfidenceLevel.POOR -> "仅供参照"
    }

    /** 浮窗首行完整文案（无标点、无中间点）。 */
    fun title(level: ConfidenceLevel): String = PREFIX + levelWord(level)
}
