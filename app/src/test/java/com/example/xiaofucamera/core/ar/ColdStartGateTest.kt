package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 冷启动判据的输入面（v0.3.8）：窗口边界、零速计数、解龄门槛。
 *
 * 这里**不测**"该不该拒"——那是 [ArOriginGateTest] 的活。这里只测
 * "判据拿到的数字对不对"，因为两个面混在一起测，出错时看不出是
 * "数错了"还是"判错了"（v0.3.6 两个裁判的教训）。
 */
class ColdStartGateTest {

    // ─────────────────────────────────────────────────────────────────────
    // 窗口边界
    // ─────────────────────────────────────────────────────────────────────

    /** 窗口是闭区间 `[0, 60000]`：60 秒整仍算窗口内，60001 起恢复旧判据。 */
    @Test
    fun `窗口边界是闭区间六十秒`() {
        assertTrue(ColdStartGate(processAliveMillis = 0L).inWindow)
        assertTrue(ColdStartGate(processAliveMillis = 60_000L).inWindow)
        assertFalse(ColdStartGate(processAliveMillis = 60_001L).inWindow)
    }

    /** 启动耗时未知（-1）→ 不启用窗口判据：不能凭一个不知道的数字改判据。 */
    @Test
    fun `启动耗时未知不启用窗口`() {
        assertFalse(ColdStartGate().inWindow)
        assertFalse(ColdStartGate(processAliveMillis = ColdStartGate.UNKNOWN_ALIVE).inWindow)
    }

    // ─────────────────────────────────────────────────────────────────────
    // 解龄门槛 = max(5s, 进程存活 + 5s)
    // ─────────────────────────────────────────────────────────────────────

    /**
     * 门槛为什么随进程存活时间抬高：进程才活 3 秒时，"4 秒前的解"不可能是本进程算的，
     * 但也不该直接当缓存——取大值让窗口开头几秒不至于把刚算出来的解判成旧解。
     */
    @Test
    fun `解龄门槛随进程存活抬高`() {
        assertEquals(5_000L, ColdStartGate(processAliveMillis = 0L).staleFixThresholdMillis)
        assertEquals(10_000L, ColdStartGate(processAliveMillis = 5_000L).staleFixThresholdMillis)
        assertEquals(35_000L, ColdStartGate(processAliveMillis = 30_000L).staleFixThresholdMillis)
    }

    /** 12-08 09:36:47 的形态：进程活 2 秒，解已经 90 秒 → 必然是上一进程的。 */
    @Test
    fun `比进程还老的解判为缓存`() {
        assertTrue(
            ColdStartGate(
                processAliveMillis = 2_000L,
                fixAgeMillis = 90_000L,
                noFreshFixYet = true
            ).staleFix
        )
    }

    /** 见过新鲜解之后，解龄再老也不算缓存（真静止长保持，12-07 16:32 那 81 秒）。 */
    @Test
    fun `见过新鲜解后解龄不再判缓存`() {
        assertFalse(
            ColdStartGate(
                processAliveMillis = 40_000L,
                fixAgeMillis = 40_000L,
                noFreshFixYet = false
            ).staleFix
        )
    }

    /** 解龄未知不判缓存：设备没给 time 时不能把"不知道"当成"旧"。 */
    @Test
    fun `解龄未知不判缓存`() {
        assertFalse(
            ColdStartGate(
                processAliveMillis = 2_000L,
                fixAgeMillis = ColdStartGate.UNKNOWN_AGE,
                noFreshFixYet = true
            ).staleFix
        )
    }

    // ─────────────────────────────────────────────────────────────────────
    // ColdStartGuard：零速计数与"见过新鲜解"
    // ─────────────────────────────────────────────────────────────────────

    /** 零速连续计数：0.000 累加，一旦出现非零立刻归零（"连续"是严格语义）。 */
    @Test
    fun `零速计数连续累加遇非零归零`() {
        val guard = ColdStartGuard()
        guard.onFrame(0.0, 1_000L)
        assertEquals(1, guard.zeroSpeedFrames)
        guard.onFrame(0.0, 1_000L)
        assertEquals(2, guard.zeroSpeedFrames)
        guard.onFrame(0.243, 1_000L)
        assertEquals("09:36:48 那种 0.24 必须打断连续", 0, guard.zeroSpeedFrames)
        guard.onFrame(0.0, 1_000L)
        assertEquals(1, guard.zeroSpeedFrames)
    }

    /** 判零按导出精度（3 位小数）：0.0004 在 CSV 里就是 0.000，不能判成"在动"。 */
    @Test
    fun `零速容差与三位小数口径一致`() {
        val guard = ColdStartGuard()
        guard.onFrame(0.0004, 1_000L)
        assertEquals(1, guard.zeroSpeedFrames)
        guard.onFrame(0.0005, 1_000L)
        assertEquals("0.0005 四舍五入是 0.001，不算零", 0, guard.zeroSpeedFrames)
    }

    /** 速度未提供 ≠ 零：计数归零（"不知道"不能冒充"停住了"）。 */
    @Test
    fun `速度缺失不累计零速`() {
        val guard = ColdStartGuard()
        guard.onFrame(0.0, 1_000L)
        guard.onFrame(null, 1_000L)
        assertEquals(0, guard.zeroSpeedFrames)
        guard.onFrame(Double.NaN, 1_000L)
        assertEquals(0, guard.zeroSpeedFrames)
    }

    /** 见过一次新鲜解即永久为真：之后解龄变老属于位置保持，不是缓存。 */
    @Test
    fun `见过新鲜解后不再回退`() {
        val guard = ColdStartGuard()
        guard.onFrame(0.0, 1_200L)
        assertTrue(guard.seenFreshFix)
        guard.onFrame(0.0, 45_000L)
        assertTrue("旧解龄不能让 noFreshFixYet 复活", guard.seenFreshFix)
    }

    /** 解龄未知按"新鲜"处理：设备没给 time 不该把人挡在门外。 */
    @Test
    fun `解龄未知按新鲜处理`() {
        val guard = ColdStartGuard()
        guard.onFrame(0.0, ColdStartGate.UNKNOWN_AGE)
        assertTrue(guard.seenFreshFix)
    }

    /** snapshot 只搬运、不改写：喂进去的数与判据拿到的数必须逐位相同。 */
    @Test
    fun `快照原样搬运三个数`() {
        val guard = ColdStartGuard()
        guard.onFrame(0.0, 90_000L) // 旧解 → 仍算 noFreshFixYet
        val gate = guard.snapshot(processAliveMillis = 2_000L, fixAgeMillis = 90_000L)
        assertEquals(2_000L, gate.processAliveMillis)
        assertEquals(1, gate.zeroSpeedFrames)
        assertEquals(90_000L, gate.fixAgeMillis)
        assertTrue(gate.noFreshFixYet)
        assertTrue(gate.inWindow)
        assertTrue(gate.staleFix)
    }
}
