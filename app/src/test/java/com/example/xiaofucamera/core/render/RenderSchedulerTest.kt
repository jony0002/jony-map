package com.example.xiaofucamera.core.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * r56c 调度层（防抖 / 分块边界）。
 *
 * 这两个类决定「什么时候重建、按什么粒度推上屏」：
 * 防抖短了会把主线程以外的工作堆成山（拖动时每帧一次重建），
 * 分块边界错了会漏要素（最后一块丢）或越界（copyOfRange 抛异常）。
 * 都必须在 JVM 里用**注入时钟**钉死，不能靠 sleep 赌时序。
 */
class RenderSchedulerTest {

    // ------------------------------------------------------------ RenderDebounce

    @Test
    fun `窗口未到不触发`() {
        val d = RenderDebounce(250)
        d.onChanged(1000)
        assertFalse(d.poll(1249))
        assertTrue(d.pending)
    }

    @Test
    fun `窗口到点触发且只触发一次`() {
        val d = RenderDebounce(250)
        d.onChanged(1000)
        assertTrue(d.poll(1250))
        assertFalse(d.poll(1251))
        assertFalse(d.pending)
    }

    @Test
    fun `窗口内再次变化会重置计时`() {
        val d = RenderDebounce(250)
        d.onChanged(1000)
        assertFalse(d.poll(1200))
        d.onChanged(1200)
        assertFalse(d.poll(1300))
        assertTrue(d.poll(1450))
    }

    @Test
    fun `从未变化时永不触发`() {
        val d = RenderDebounce(250)
        assertFalse(d.poll(1_000_000))
    }

    @Test
    fun `默认窗口是方案口径 250ms`() {
        assertEquals(250L, RenderDebounce.DEBOUNCE_MS)
        val d = RenderDebounce()
        d.onChanged(0)
        assertFalse(d.poll(249))
        assertTrue(d.poll(250))
    }

    // ------------------------------------------------------------- ChunkPlanner

    @Test
    fun `整除时均分且不重叠`() {
        val b = ChunkPlanner.boundaries(10_000, 4_000)
        assertEquals(3, b.size)
        assertEquals(0, b[0][0]); assertEquals(4_000, b[0][1])
        assertEquals(4_000, b[1][0]); assertEquals(8_000, b[1][1])
        assertEquals(8_000, b[2][0]); assertEquals(10_000, b[2][1])
    }

    @Test
    fun `最后一块是余数且不越界`() {
        val b = ChunkPlanner.boundaries(9_001, 4_000)
        assertEquals(3, b.size)
        assertEquals(8_000, b[2][0])
        assertEquals(9_001, b[2][1])
    }

    @Test
    fun `小于一块时只出一块`() {
        val b = ChunkPlanner.boundaries(37, 4_000)
        assertEquals(1, b.size)
        assertEquals(0, b[0][0])
        assertEquals(37, b[0][1])
    }

    @Test
    fun `块大小为 0 或负数视为不分块`() {
        assertEquals(1, ChunkPlanner.boundaries(500, 0).size)
        assertEquals(500, ChunkPlanner.boundaries(500, 0)[0][1])
        assertEquals(1, ChunkPlanner.boundaries(500, -1).size)
    }

    @Test
    fun `空集合没有块`() {
        assertTrue(ChunkPlanner.boundaries(0, 4_000).isEmpty())
        assertTrue(ChunkPlanner.boundaries(-5, 4_000).isEmpty())
    }

    @Test
    fun `所有块首尾相接 - 不重不漏`() {
        val total = 12_345
        val b = ChunkPlanner.boundaries(total, 1_000)
        assertEquals(0, b.first()[0])
        assertEquals(total, b.last()[1])
        for (i in 1 until b.size) assertEquals(b[i - 1][1], b[i][0])
    }
}
