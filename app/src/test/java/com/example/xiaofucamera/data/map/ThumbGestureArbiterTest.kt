package com.example.xiaofucamera.data.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 小地图手势仲裁（r50 用户裁定）：
 * 长按面板→拖移面板 / 有位移→拖地图 / 轻点→进大地图 / 双指→捏合，四者互斥。
 *
 * 这些断言值得写，是因为判错了**都不会崩**，只会让现场手感错乱：
 * 想挪面板却把地图拖走了、想拖地图却跳进了大地图、轻点没反应、捏合把面板拖跑。
 * 时间与位移全部由参数传入 → 每个边界值都能精确钉住，不依赖真实时钟。
 */
class ThumbGestureArbiterTest {

    private val slop = 16f

    private fun arbiter() = ThumbGestureArbiter(longPressMs = 350L, tapSlopPx = slop)

    // ---- 轻点 ----

    @Test
    fun quickTapWithoutMovingIsTap() {
        val a = arbiter()
        a.onDown(1_000L)
        a.onPointerCount(1)
        a.onMove(2f)                       // 手套抖动，容差内
        assertEquals(ThumbGestureArbiter.Path.PENDING, a.path)
        assertEquals(ThumbGestureArbiter.UpResult.TAP, a.onUp(1_120L))
    }

    @Test
    fun slopBoundaryIsInclusive() {
        // 裁定写的是"位移**超** 8dp"才改语义，所以正好 8dp 仍算轻点
        val a = arbiter()
        a.onDown(0L)
        a.onPointerCount(1)
        a.onMove(slop)
        assertEquals(ThumbGestureArbiter.Path.PENDING, a.path)
        assertEquals(ThumbGestureArbiter.UpResult.TAP, a.onUp(100L))
    }

    // ---- 拖地图：有位移就是拖地图，不管快慢、不管按多久 ----

    @Test
    fun anyMovementBeyondSlopBecomesMapPanImmediately() {
        val a = arbiter()
        a.onDown(1_000L)
        a.onPointerCount(1)
        a.onMove(slop + 0.1f)              // 按下 20ms 就划走：短快拖动
        assertEquals(ThumbGestureArbiter.Path.MAP_PAN, a.path)
        assertEquals(ThumbGestureArbiter.UpResult.MAP_PAN, a.onUp(1_020L))
    }

    @Test
    fun mapPanIsNotOverriddenByHoldingLonger() {
        // "无论按多久"：已经开始拖地图了，就算再按住一分钟也不许改判成挪面板
        val a = arbiter()
        a.onDown(1_000L)
        a.onMove(20f)
        assertEquals(ThumbGestureArbiter.Path.MAP_PAN, a.tick(6_000L))
        assertEquals(ThumbGestureArbiter.Path.MAP_PAN, a.tick(60_000L))
        assertEquals(ThumbGestureArbiter.UpResult.MAP_PAN, a.onUp(60_100L))
    }

    @Test
    fun afterMapPanStartsLaterMovementDoesNotMatter() {
        // 甩出去 200px 再拉回原点：仍是拖地图，不能变成轻点
        val a = arbiter()
        a.onDown(0L)
        a.onMove(200f)
        a.onMove(0f)
        assertEquals(ThumbGestureArbiter.UpResult.MAP_PAN, a.onUp(100L))
    }

    // ---- 拖面板：按住不动够久 ----

    @Test
    fun holdingStillPastThresholdStartsPanelDrag() {
        val a = arbiter()
        a.onDown(1_000L)
        a.onMove(3f)                       // 手指在抖，但没超容差
        assertEquals(ThumbGestureArbiter.Path.PENDING, a.tick(1_349L))
        assertEquals(ThumbGestureArbiter.Path.PANEL_DRAG, a.tick(1_350L))
        // 面板开始跟手之后，位移再大也还是挪面板
        a.onMove(300f)
        assertEquals(ThumbGestureArbiter.Path.PANEL_DRAG, a.path)
        assertEquals(ThumbGestureArbiter.UpResult.PANEL_DRAG, a.onUp(2_000L))
    }

    @Test
    fun holdingLongWithoutMovingIsNeverTap() {
        // ticker 可能晚一帧没推进，但"按满 350ms 再松手"绝不能当成轻点跳进大地图
        val atThreshold = arbiter()
        atThreshold.onDown(1_000L)
        assertEquals(ThumbGestureArbiter.UpResult.PANEL_DRAG, atThreshold.onUp(1_350L))

        val justUnder = arbiter()
        justUnder.onDown(1_000L)
        assertEquals(ThumbGestureArbiter.UpResult.TAP, justUnder.onUp(1_349L))
    }

    // ---- 双指捏合 ----

    @Test
    fun secondPointerSwitchesToPinchAndNeverBecomesAnythingElse() {
        val a = arbiter()
        a.onDown(1_000L)
        a.onPointerCount(1)
        a.onPointerCount(2)
        assertEquals(ThumbGestureArbiter.Path.PINCH, a.path)
        // 双指期间时间再久也不改成挪面板
        assertEquals(ThumbGestureArbiter.Path.PINCH, a.tick(9_999L))
        // 先抬一根手指也不算回到单指/轻点
        a.onPointerCount(1)
        assertEquals(ThumbGestureArbiter.Path.PINCH, a.path)
        assertEquals(ThumbGestureArbiter.UpResult.PINCH, a.onUp(2_000L))
    }

    @Test
    fun secondPointerDuringPanelDragDoesNotStealTheGesture() {
        // 面板正被拖着走，中途落下第二根手指不该突然变成缩放（画面会跳）
        val a = arbiter()
        a.onDown(0L)
        assertEquals(ThumbGestureArbiter.Path.PANEL_DRAG, a.tick(400L))
        a.onPointerCount(2)
        assertEquals(ThumbGestureArbiter.Path.PANEL_DRAG, a.path)
        assertEquals(ThumbGestureArbiter.UpResult.PANEL_DRAG, a.onUp(500L))
    }

    @Test
    fun secondPointerDuringMapPanDoesNotStealTheGesture() {
        val a = arbiter()
        a.onDown(0L)
        a.onMove(30f)
        a.onPointerCount(2)
        assertEquals(ThumbGestureArbiter.Path.MAP_PAN, a.path)
    }

    @Test
    fun threeFingersAlsoCountAsPinch() {
        val a = arbiter()
        a.onDown(0L)
        a.onPointerCount(3)
        assertEquals(ThumbGestureArbiter.Path.PINCH, a.path)
    }

    // ---- 生命周期 ----

    @Test
    fun newDownResetsPreviousGesture() {
        val a = arbiter()
        a.onDown(0L)
        a.onMove(500f)                     // 上一次是拖地图
        a.onUp(100L)
        // 下一次按下必须回到"还什么都没判"的状态，干净的轻点要恢复成 TAP
        a.onDown(5_000L)
        assertEquals(ThumbGestureArbiter.Path.PENDING, a.path)
        assertEquals(ThumbGestureArbiter.UpResult.TAP, a.onUp(5_100L))
    }

    @Test
    fun idleGestureReportsNothing() {
        val a = arbiter()
        assertEquals(ThumbGestureArbiter.Path.IDLE, a.tick(10_000L))
        assertNull("没有按下就抬手，不该报任何手势", a.onUp(10_000L))
    }

    @Test
    fun defaultLongPressIsInsideTheRequestedWindow() {
        // 裁定给的是"约 300~400ms"；Compose 默认的 500ms 太慢
        assertTrue(
            "长按阈值 ${ThumbGestureArbiter.LONG_PRESS_MS}ms 不在 300~400 之间",
            ThumbGestureArbiter.LONG_PRESS_MS in 300L..400L
        )
    }
}
