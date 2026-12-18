package com.example.xiaofucamera.data.map

/** 面板左上角在窗口里的像素坐标。 */
data class PanelLeftTop(val left: Int, val top: Int)

/**
 * 缩略图面板的**位置夹取**（r50 裁定 7c）：面板四边都至少留 [EDGE_MARGIN_DP] 在屏幕内。
 *
 * 拖移的过程中每帧都会经过这里，所以做成纯函数放在 `data/map` 下：
 * 不依赖 Compose / android，单测可以直接钉住四个边的边界值。
 *
 * 实现取的是**更严**的读法——面板整体留在屏幕内并留出边距（"四边都留 8dp"）。
 * 这同时也满足"至少露 8dp"的宽读法，两种理解都不会拖出屏外。
 */
object ThumbPanelPlacement {

    /** 面板与屏幕四边的最小间距。裁定给的是 8dp。 */
    const val EDGE_MARGIN_DP: Float = 8f

    /**
     * 把面板左上角夹到可视范围内。
     *
     * 退化情形（面板比屏幕还大、屏幕尺寸为 0）不会抛异常，直接贴左边距：
     * 宁可露出一部分，也不要让 `coerceIn` 的 min > max 崩在现场。
     *
     * @param marginPx 边距（调用方按密度换算 [EDGE_MARGIN_DP] 后传入）
     */
    fun clampToScreen(
        leftPx: Int,
        topPx: Int,
        panelWidthPx: Int,
        panelHeightPx: Int,
        screenWidthPx: Int,
        screenHeightPx: Int,
        marginPx: Int
    ): PanelLeftTop {
        val lo = marginPx.coerceAtLeast(0)
        // coerceAtLeast(lo)：面板比可用区域还大时，上下界重合在 lo，不会翻转
        val maxLeft = (screenWidthPx - panelWidthPx - lo).coerceAtLeast(lo)
        val maxTop = (screenHeightPx - panelHeightPx - lo).coerceAtLeast(lo)
        return PanelLeftTop(
            left = leftPx.coerceIn(lo, maxLeft),
            top = topPx.coerceIn(lo, maxTop)
        )
    }
}
