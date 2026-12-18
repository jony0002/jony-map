package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AR 叠加总开关的判据测试（v0.2.4 批复一）。
 *
 * 这些断言保护的是三条产品口径，不是实现细节：
 * 1. 关 = 浮窗不出现、投影循环不跑（所以 shouldRender 必须为 false，不能"照画只是透明"）；
 * 2. 开 之外还有两条既有硬约束（后置镜头 / 有环）不能被开关绕过；
 * 3. 图标高亮只由开关决定，与上面两条增量条件无关。
 */
class ArOverlaySwitchTest {

    @Test
    fun off_withRingAndBackCamera_doesNotRender() {
        // 关掉开关时，即使有环、是后置镜头，也必须完全不进入投影循环
        assertFalse(ArOverlaySwitch.shouldRender(enabled = false, backCamera = true, ringVertexCount = 8))
    }

    @Test
    fun on_withRingAndBackCamera_renders() {
        assertTrue(ArOverlaySwitch.shouldRender(enabled = true, backCamera = true, ringVertexCount = 4))
    }

    @Test
    fun on_frontCamera_doesNotRender() {
        // 前置预览是镜像的，叠加会左右反 —— 与开关无关的既有约束
        assertFalse(ArOverlaySwitch.shouldRender(enabled = true, backCamera = false, ringVertexCount = 8))
    }

    @Test
    fun on_withoutRing_doesNotRender() {
        assertFalse(ArOverlaySwitch.shouldRender(enabled = true, backCamera = true, ringVertexCount = 0))
        // 两个顶点不构成面：渲染出来是一条线，属于"错的线"，宁可没有
        assertFalse(ArOverlaySwitch.shouldRender(enabled = true, backCamera = true, ringVertexCount = 2))
        assertTrue(ArOverlaySwitch.shouldRender(enabled = true, backCamera = true, ringVertexCount = 3))
    }

    @Test
    fun on_withTwoVertexLine_renders() {
        // 线要素两个顶点就是一段。若沿用闭合环的"≥3 点"下限，选中线时 AR 整块不出现
        // （现场表现为"选了线但相机里什么都没有"）——下限必须跟着形态走。
        assertTrue(
            ArOverlaySwitch.shouldRender(
                enabled = true, backCamera = true, ringVertexCount = 2, closed = false
            )
        )
        assertFalse(
            ArOverlaySwitch.shouldRender(
                enabled = true, backCamera = true, ringVertexCount = 1, closed = false
            )
        )
    }

    @Test
    fun toggle_isSingleNegation() {
        assertTrue(ArOverlaySwitch.toggled(false))
        assertFalse(ArOverlaySwitch.toggled(true))
    }

    @Test
    fun highlighted_followsSwitchOnly() {
        assertTrue(ArOverlaySwitch.highlighted(true))
        assertFalse(ArOverlaySwitch.highlighted(false))
    }
}

/**
 * 右上角浮窗文案（用户批复：无标点、无中间点）。
 *
 * 刻意断言**完整字符串**：之前是 `"AR 图斑 · 不可信"`，产品要求去掉中间点与空格、
 * 并把「不可信」改成「仅供参照」。只断言"包含"的话，把 `·` 加回去也能过。
 */
class ArBadgeTextTest {

    @Test
    fun poorLevel_isExactly_theApprovedWording() {
        assertEquals("AR图斑仅供参照", ArBadgeText.title(ConfidenceLevel.POOR))
    }

    @Test
    fun titleHasNoPunctuationNoSpacesNoMiddleDot() {
        ConfidenceLevel.entries.forEach { level ->
            val text = ArBadgeText.title(level)
            assertFalse("不得出现中间点：$text", text.contains("·"))
            assertFalse("不得出现空格：$text", text.contains(" "))
            assertFalse("不得出现标点：$text", text.any { it in ",.;:，。；：" })
            assertTrue("必须以 AR图斑 开头：$text", text.startsWith("AR图斑"))
        }
    }

    @Test
    fun otherLevels_keepTheirOriginalWords() {
        assertEquals("AR图斑可靠", ArBadgeText.title(ConfidenceLevel.GOOD))
        assertEquals("AR图斑仅供参考", ArBadgeText.title(ConfidenceLevel.FAIR))
    }

    @Test
    fun oldWordingIsGone() {
        // 回归锁：任一档位都不许再出现「不可信」
        ConfidenceLevel.entries.forEach { level ->
            assertFalse(ArBadgeText.title(level).contains("不可信"))
        }
    }
}
