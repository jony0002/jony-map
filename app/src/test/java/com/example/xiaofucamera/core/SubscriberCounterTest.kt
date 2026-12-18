package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SubscriberCounter] 的不变式：它决定传感器什么时候 register / unregister，
 * 计数错一次就是「一直耗电」或「再也注册不上」。
 *
 * 纯 JVM 测试，不碰 Android API（DeviceOrientationSource 依赖传感器服务，
 * 那部分只能在模拟器/真机上验证）。
 */
class SubscriberCounterTest {

    @Test
    fun `第一个订阅者要求注册，第二个不重复注册`() {
        val counter = SubscriberCounter()
        assertTrue("0→1 必须注册", counter.acquire())
        assertFalse("1→2 不应重复注册", counter.acquire())
        assertEquals(2, counter.active)
    }

    @Test
    fun `只有一个订阅者时退订要注销`() {
        val counter = SubscriberCounter()
        counter.acquire()
        assertTrue("1→0 必须注销", counter.release())
        assertEquals(0, counter.active)
    }

    @Test
    fun `多订阅者时只有最后退订的那次注销`() {
        val counter = SubscriberCounter()
        counter.acquire() // 1
        counter.acquire() // 2
        assertFalse("2→1 不注销", counter.release())
        assertTrue("1→0 注销", counter.release())
        assertEquals(0, counter.active)
    }

    @Test
    fun `多余的 release 不会把计数减成负数`() {
        val counter = SubscriberCounter()
        counter.acquire()
        counter.release()
        assertFalse("已经是 0，再退订不应注销", counter.release())
        assertEquals("计数不得为负", 0, counter.active)
        // 关键：扣成负数就会让下一个订阅者「不是第一个」，从此再也注册不上
        assertTrue("回到 0 之后必须还能重新注册", counter.acquire())
    }

    @Test
    fun `反复订阅退订可以多轮循环`() {
        val counter = SubscriberCounter()
        repeat(3) {
            assertTrue("第 ${it + 1} 轮 0→1", counter.acquire())
            assertTrue("第 ${it + 1} 轮 1→0", counter.release())
            assertEquals(0, counter.active)
        }
    }
}
