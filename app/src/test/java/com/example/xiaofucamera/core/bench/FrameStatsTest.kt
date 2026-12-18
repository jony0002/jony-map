package com.example.xiaofucamera.core.bench

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * r56a 帧时统计（纯 JVM）。
 *
 * 守三件事：
 * 1. **同帧去重**：一帧里多个 overlay 都会调 onFrame，靠 `View.getDrawingTime()` 只记一条；
 * 2. **jank 边界**：16ms 不算、17ms 算（60Hz 预算 16.67ms，用整数比较避免浮点抖动）；
 * 3. **环形语义**：满了以后保留最近 capacity 帧，不是"最早的 capacity 帧"。
 */
class FrameStatsTest {

    @Test
    fun `首帧只记时间不产生样本`() {
        val stats = FrameStats(capacity = 10)
        assertFalse(stats.onFrame(drawingTime = 1L, nowMs = 100L))
        assertEquals(0, stats.snapshot().samples)
    }

    @Test
    fun `同一 drawingTime 的多次调用只记一帧`() {
        val stats = FrameStats(capacity = 10)
        stats.onFrame(1L, 100L)
        assertTrue(stats.onFrame(2L, 116L))
        // 同一帧里第二个 overlay 再来一次
        assertFalse(stats.onFrame(2L, 117L))
        assertEquals(1, stats.snapshot().samples)
    }

    @Test
    fun `帧间隔按毫秒记录`() {
        val stats = FrameStats(capacity = 10)
        stats.onFrame(1L, 100L)
        stats.onFrame(2L, 116L)
        stats.onFrame(3L, 136L)
        val s = stats.snapshot()
        assertEquals(2, s.samples)
        assertEquals(16L, s.p50Ms)
        assertEquals(20L, s.maxMs)
    }

    @Test
    fun `p50 与 p90 用 nearest-rank`() {
        val stats = FrameStats(capacity = 200)
        for (i in 1..100) stats.record(i.toLong())
        val s = stats.snapshot()
        assertEquals(100, s.samples)
        assertEquals(50L, s.p50Ms)
        assertEquals(90L, s.p90Ms)
        assertEquals(100L, s.maxMs)
    }

    @Test
    fun `jank 边界 16ms 不算 17ms 算`() {
        val stats = FrameStats(capacity = 10)
        stats.record(16L)
        stats.record(17L)
        stats.record(16L)
        stats.record(17L)
        // 2/4 = 50%
        assertEquals(50, stats.snapshot().jankPercent)
    }

    @Test
    fun `环形缓冲满了保留最近的帧`() {
        val stats = FrameStats(capacity = 3)
        stats.record(1L)
        stats.record(2L)
        stats.record(3L)
        stats.record(4L) // 覆盖掉 1
        val s = stats.snapshot()
        assertEquals(3, s.samples)
        assertEquals(4L, s.maxMs)
        // 保留的是 [2,3,4]（最近的 3 帧），中位数 = 3 —— 若实现保留最早的 3 帧会是 [1,2,3]、中位数 2
        assertEquals(3L, s.p50Ms)
    }

    @Test
    fun `超长间隔被 clamp 到 1000ms`() {
        val stats = FrameStats(capacity = 10)
        stats.onFrame(1L, 0L)
        stats.onFrame(2L, 9_000L) // 切后台回来
        assertEquals(1000L, stats.snapshot().maxMs)
    }

    @Test
    fun `空统计返回全零`() {
        val s = FrameStats(capacity = 4).snapshot()
        assertEquals(0, s.samples)
        assertEquals(0L, s.p50Ms)
        assertEquals(0L, s.p90Ms)
        assertEquals(0L, s.maxMs)
        assertEquals(0, s.jankPercent)
    }

    @Test
    fun `reset 后重新计数`() {
        val stats = FrameStats(capacity = 4)
        stats.record(10L)
        stats.reset()
        assertEquals(0, stats.snapshot().samples)
        // reset 同时清了帧去重：下一次 onFrame 被当首帧丢弃
        assertFalse(stats.onFrame(7L, 100L))
    }

    @Test
    fun `capacity 必须为正`() {
        val thrown = runCatching { FrameStats(capacity = 0) }.exceptionOrNull()
        assertTrue(thrown is IllegalArgumentException)
    }

    @Test
    fun `reset 后同一 drawingTime 不再被当成同帧`() {
        // 变异验证补的用例：原「reset 后重新计数」只调了 record，onFrame 从没被调过，
        // 所以 reset 漏清 lastDrawingTime / lastFrameAtMs 也照样绿（M12 SURVIVED）。
        val stats = FrameStats(capacity = 4)
        stats.onFrame(9L, 100L) // 首帧丢弃
        stats.onFrame(9L, 100L) // 同一帧的重复调用，去重
        stats.reset()
        // 若 reset 没清 lastDrawingTime：这次会被当成「上一帧的重复」直接丢掉
        stats.onFrame(9L, 300L)
        // 若 reset 没清 lastFrameAtMs：这里会算成 400-100=300ms 而不是 400-300=100ms
        assertTrue(stats.onFrame(10L, 400L))
        assertEquals(1, stats.snapshot().samples)
        assertEquals(100L, stats.snapshot().p50Ms)
    }
}
