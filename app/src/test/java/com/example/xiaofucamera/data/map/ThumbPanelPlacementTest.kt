package com.example.xiaofucamera.data.map

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 面板拖移的防出屏夹取（r50 裁定 7c：四边至少留 8dp 在屏幕内）。
 *
 * 这几条断言值得写：夹错了不会崩，只会让人把面板拖到屏幕外面再也点不回来。
 */
class ThumbPanelPlacementTest {

    // 1080×2340 的 Mate 20 Pro，面板 148×168dp ≈ 444×504px，边距 8dp ≈ 24px
    private val panelW = 444
    private val panelH = 504
    private val screenW = 1080
    private val screenH = 2340
    private val margin = 24

    private fun clamp(left: Int, top: Int) = ThumbPanelPlacement.clampToScreen(
        leftPx = left, topPx = top,
        panelWidthPx = panelW, panelHeightPx = panelH,
        screenWidthPx = screenW, screenHeightPx = screenH,
        marginPx = margin
    )

    @Test
    fun positionInsideTheScreenIsUntouched() {
        val p = clamp(400, 900)
        assertEquals(400, p.left)
        assertEquals(900, p.top)
    }

    @Test
    fun leftEdgeKeepsMargin() {
        assertEquals(margin, clamp(-500, 900).left)
        // 差 1px 就贴边：仍被拉回到正好 8dp
        assertEquals(margin, clamp(margin - 1, 900).left)
        assertEquals(margin, clamp(margin, 900).left)
        assertEquals(margin + 1, clamp(margin + 1, 900).left)
    }

    @Test
    fun rightEdgeKeepsMargin() {
        val maxLeft = screenW - panelW - margin      // 612
        assertEquals(maxLeft, clamp(screenW, 900).left)
        assertEquals(maxLeft, clamp(maxLeft + 1, 900).left)
        assertEquals(maxLeft - 1, clamp(maxLeft - 1, 900).left)
    }

    @Test
    fun topEdgeKeepsMargin() {
        assertEquals(margin, clamp(400, -900).top)
        assertEquals(margin, clamp(400, margin - 1).top)
        assertEquals(margin + 1, clamp(400, margin + 1).top)
    }

    @Test
    fun bottomEdgeKeepsMargin() {
        val maxTop = screenH - panelH - margin       // 1812
        assertEquals(maxTop, clamp(400, screenH).top)
        assertEquals(maxTop, clamp(400, maxTop + 1).top)
        assertEquals(maxTop - 1, clamp(400, maxTop - 1).top)
    }

    @Test
    fun oversizedPanelSticksToMarginInsteadOfCrashing() {
        // 面板比屏幕还大（横屏、分屏、或将来放大面板尺寸）：贴左边距，绝不抛异常
        val p = ThumbPanelPlacement.clampToScreen(
            leftPx = 500, topPx = 500,
            panelWidthPx = 4000, panelHeightPx = 6000,
            screenWidthPx = 1080, screenHeightPx = 2340,
            marginPx = 24
        )
        assertEquals(24, p.left)
        assertEquals(24, p.top)
    }

    @Test
    fun degenerateScreenSizeDoesNotThrow() {
        // 早期还没量到尺寸时可能拿到 0：结果只能是"贴着边距"，不能崩
        val p = ThumbPanelPlacement.clampToScreen(
            leftPx = 100, topPx = 100,
            panelWidthPx = panelW, panelHeightPx = panelH,
            screenWidthPx = 0, screenHeightPx = 0,
            marginPx = 24
        )
        assertEquals(24, p.left)
        assertEquals(24, p.top)
    }

    @Test
    fun zeroMarginStillKeepsPanelFullyInside() {
        val p = ThumbPanelPlacement.clampToScreen(
            leftPx = -10, topPx = 999_999,
            panelWidthPx = panelW, panelHeightPx = panelH,
            screenWidthPx = screenW, screenHeightPx = screenH,
            marginPx = 0
        )
        assertEquals(0, p.left)
        assertEquals(screenH - panelH, p.top)
    }
}
