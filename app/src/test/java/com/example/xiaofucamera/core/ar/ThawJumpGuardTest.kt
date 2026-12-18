package com.example.xiaofucamera.core.ar

import com.example.xiaofucamera.core.test.TestCriteria
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 解冻首解校验的钉子测试（v0.3.9）。
 *
 * 钉的是 12-08 晚裁定的口径：**解冻后首解**若 `acc > 15m` 或 `距冻结解 > 5m` 就拒，
 * 拦的是 15:19:13 那次"冻结 22 秒后第一帧跳到 26.59m 外、acc=30.00"。
 *
 * 同时钉住两条**不能过度拦截**的边界：
 * - 校验窗口用完必须失效（人真的走开了，再看距冻结解只会永远拒）；
 * - 校验只做一次（`consume()` 后不再拦，避免同一次跳变被连环拒）。
 *
 * v0.5.8 追加第三条：窗口宽度必须**覆盖** ⑥ 的判定窗口（12-10 R1 的死区）。
 */
class ThawJumpGuardTest {

    // 冻结期最后一帧（12-08 15:19 那段的真实坐标附近）
    private val frozenLon = 114.4849070
    private val frozenLat = 29.6052520

    /** 纬度 0.00001° ≈ 1.11m，用它构造"走了几米"的位移。 */
    private val meterishDeg = 0.00001

    /** 把 guard 推进到"冻结 → 解冻"状态。 */
    private fun thawedGuard(): FreezeThawGuard {
        val guard = FreezeThawGuard()
        repeat(3) { guard.onFrame(frozenLon, frozenLat, 4.9, holding = true) }
        // 解冻那一帧
        guard.onFrame(frozenLon, frozenLat, 4.9, holding = false)
        return guard
    }

    @Test
    fun `解冻瞬间挂上基准`() {
        val guard = thawedGuard()
        val check = guard.check()
        assertTrue(check.active)
        assertNotNull(check.frozen)
    }

    @Test
    fun `从未冻结过则不启用`() {
        val guard = FreezeThawGuard()
        guard.onFrame(frozenLon, frozenLat, 4.9, holding = false)
        assertFalse(guard.check().active)
        assertNull(guard.check().rejectionFor(frozenLon, frozenLat, 4.9))
    }

    @Test
    fun `跳到26米外_必须拒`() {
        val guard = thawedGuard()
        // +0.00024° 纬度 ≈ 26.6m（对齐 15:19:13 实测的 26.59m）
        val rejection = guard.check().rejectionFor(
            lonDeg = frozenLon,
            latDeg = frozenLat + 0.00024,
            accuracyM = 8.0
        )
        assertEquals(OriginRejection.THAW_JUMP, rejection)
    }

    @Test
    fun `精度三十米_必须拒`() {
        val guard = thawedGuard()
        val rejection = guard.check().rejectionFor(frozenLon, frozenLat, 30.0)
        assertEquals(OriginRejection.THAW_JUMP, rejection)
    }

    @Test
    fun `原地不动且精度合格_必须放行`() {
        val guard = thawedGuard()
        val rejection = guard.check().rejectionFor(
            lonDeg = frozenLon,
            latDeg = frozenLat + meterishDeg, // 走了 1.1m
            accuracyM = 4.9
        )
        assertNull(rejection)
    }

    @Test
    fun `位移刚好五米边界内仍放行_超过才拒`() {
        val guard = thawedGuard()
        // 4.44m（0.00004° 纬度）应放行
        assertNull(guard.check().rejectionFor(frozenLon, frozenLat + 0.00004, 6.0))
        // 6.67m（0.00006°）应拒
        assertEquals(
            OriginRejection.THAW_JUMP,
            guard.check().rejectionFor(frozenLon, frozenLat + 0.00006, 6.0)
        )
    }

    @Test
    fun `窗口用完自动失效_不能把正常走动永久判成跳变`() {
        val guard = thawedGuard() // 解冻那一跳已计入，pending = PENDING_FRAMES
        // 再走 PENDING_FRAMES-1 跳仍在窗口内（最后一跳把计数减到 1）
        repeat(FreezeThawGuard.PENDING_FRAMES - 1) {
            guard.onFrame(frozenLon, frozenLat, 4.9, holding = false)
            assertTrue("第 ${it + 1} 跳应当还在窗口内", guard.check().active)
        }
        // 再一跳 → 计数归零，窗口结束
        guard.onFrame(frozenLon, frozenLat, 4.9, holding = false)
        assertFalse(guard.check().active)
        assertNull(
            "窗口外必须放行，哪怕走了很远",
            guard.check().rejectionFor(frozenLon, frozenLat + 0.001, 30.0)
        )
    }

    /**
     * ⛔ 窗口宽度闸门（v0.5.8）：校验窗口必须**覆盖**判定窗口。
     *
     * 12-10 把 ⑥ 的判定窗口放宽到 5s，而本类还是 3 跳 ≈3 秒 → 3~5 秒成了死区，
     * 那一段的点击全部记成 `thawJumpM=none` 判"证据不足"，界面上却在数「还剩 4s」。
     * 这条用例把"判定窗口 ≤ 校验窗口"钉死：改任一边忘了另一边就红。
     */
    @Test
    fun `校验窗口必须覆盖判定窗口_多留一跳给时钟不对齐`() {
        val judgeSec = TestCriteria.THAW_TAP_WITHIN_SEC
        val guardSec = FreezeThawGuard.PENDING_FRAMES.toDouble() // 1 跳 = 1 秒
        assertTrue(
            "校验窗口 ${guardSec}s 必须 ≥ 判定窗口 ${judgeSec}s",
            guardSec >= judgeSec
        )
        assertTrue(
            "还须多留 1 跳冗余（定时器跳与点击时刻不对齐）",
            guardSec >= judgeSec + 1.0
        )
    }

    @Test
    fun `判定窗口内最晚的点击仍能拿到跳变量`() {
        val guard = thawedGuard()
        // 模拟判定窗口末端（5.0s）那一刻：已经走过 5 跳（解冻帧 + 4 跳）
        repeat(4) { guard.onFrame(frozenLon, frozenLat, 4.9, holding = false) }
        assertTrue("5 秒处守卫必须还活着，否则 thawJumpM 会是 none", guard.check().active)
        val d = guard.check().jumpDistanceM(frozenLon, frozenLat + meterishDeg)
        assertTrue("跳变量必须是有限值，不能是 NaN", d.isFinite())
    }

    @Test
    fun `consume 之后不再拦_同一次跳变不连环拒`() {
        val guard = thawedGuard()
        guard.consume()
        assertFalse(guard.check().active)
        assertNull(guard.check().rejectionFor(frozenLon, frozenLat + 0.001, 30.0))
    }

    @Test
    fun `再次冻结会重新挂基准`() {
        val guard = thawedGuard()
        guard.consume()
        assertFalse(guard.check().active)
        // 换到新位置重新冻结，再解冻
        val newLon = frozenLon + 0.0001
        val newLat = frozenLat + 0.0001
        repeat(2) { guard.onFrame(newLon, newLat, 4.9, holding = true) }
        guard.onFrame(newLon, newLat, 4.9, holding = false)
        assertTrue(guard.check().active)
        assertNull(
            "基准已经换成新冻结解，贴着它就不该拒",
            guard.check().rejectionFor(newLon, newLat, 4.9)
        )
    }

    @Test
    fun `jumpDistanceM 报出真实距离用于提示文案`() {
        val guard = thawedGuard()
        val d = guard.check().jumpDistanceM(frozenLon, frozenLat + 0.00024)
        assertEquals(26.6, d, 1.0)
    }
}
