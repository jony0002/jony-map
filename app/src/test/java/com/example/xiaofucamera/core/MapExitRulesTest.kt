package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 地图首屏系统返回键规则测试（块1，R1 补：双击退出确认，不误退）。 */
class MapExitRulesTest {

    @Test
    fun `首按不退出`() {
        assertFalse(MapExitRules.shouldExit(lastPressAt = 0L, now = 10_000L))
    }

    @Test
    fun `窗口内第二按退出`() {
        assertTrue(MapExitRules.shouldExit(lastPressAt = 10_000L, now = 10_500L))
        assertTrue(MapExitRules.shouldExit(lastPressAt = 10_000L, now = 12_000L))
    }

    @Test
    fun `超过窗口不退出并重新计时`() {
        assertFalse(MapExitRules.shouldExit(lastPressAt = 10_000L, now = 12_001L))
        // 重新计时：新首按之后 2 秒内再按才退出
        assertTrue(MapExitRules.shouldExit(lastPressAt = 12_001L, now = 13_000L))
    }

    @Test
    fun `时钟回拨不误判退出`() {
        assertFalse(MapExitRules.shouldExit(lastPressAt = 10_000L, now = 9_000L))
    }

    @Test
    fun `窗口与提示文案固定`() {
        assertEquals(2000L, MapExitRules.DOUBLE_BACK_WINDOW_MS)
        assertEquals("再按一次退出 JonyMap", MapExitRules.EXIT_HINT)
    }
}
