package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 渲染侧跳变冻结守卫（V1.5-004 / P0-1，12-15 评审 Q7 改造触发判据）。
 *
 * ## 触发判据改了什么
 *
 * 旧判据要求"位移大 **且** 有解冻证据（长间隔/位置保持）"——12-15 现场证明等证据来不及：
 * 切页重建首帧一次性放行 9.9m（R24）、断流复解跳（R28），都是**单次跳变**直接上屏。
 * 新判据：**单次跳变 > `max(2×当前精度, 5m)` 即冻结**（精度差/acc>15m 同样冻结），
 * 不再要求解冻证据前置。
 *
 * ## 仍要守住的两个方向
 *
 * 1. 真跳变必须拦住——12-09 09:38:35 停摆后首帧跳 67m、R24 的 9.9m 残差；
 * 2. **正常步行不能误拦**——阈值 `max(2×acc, 5m)`：精度好（4.9m）时阈值 9.8m，
 *    快走一步 3.5~6m 不冻结；精度越差阈值越宽（2×acc），避免差解把正常位移误判成跳变。
 */
class ThawRenderGuardTest {

    private val lon = 114.4851000
    private val lat = 29.6053000

    /** 纬度 0.00054° ≈ 60m。 */
    private val jump60mDeg = 0.00054

    private fun guard() = ThawRenderGuard()

    @Test
    fun `正常步行一步不冻结`() {
        val g = guard()
        // 2 秒一帧、每帧 3.5m（≈1.75m/s 快走）；acc 4.9 → 阈值 9.8m
        var out = g.onFrame(lon, lat, 4.9, 0L)
        assertFalse(out.hold)
        out = g.onFrame(lon, lat + 0.0000315, 4.9, 2_000L)
        assertFalse("正常步行不得冻结", out.hold)
        out = g.onFrame(lon, lat + 0.0000630, 4.9, 4_000L)
        assertFalse("正常步行不得冻结", out.hold)
    }

    /**
     * 单步 6m、acc 4.9（阈值 9.8m）→ 不冻结：跑步/下车第一步的 6m 在阈值内。
     */
    @Test
    fun `单步六米低于阈值不冻结`() {
        val g = guard()
        g.onFrame(lon, lat, 4.9, 0L)
        val out = g.onFrame(lon, lat + 0.000054, 4.9, 2_000L)
        assertFalse("6m < max(2×4.9, 5)=9.8m 不得冻结", out.hold)
    }

    /**
     * **单次跳变即冻结**（新判据的核心）：acc 2.0 → 阈值 max(4,5)=5m，
     * 12m 跳变在 2s 间隔、无任何"解冻证据"下也必须拦住（R24 切页首帧 9.9m 的形态）。
     */
    @Test
    fun `单次跳变超阈值即冻结_无需解冻证据`() {
        val g = guard()
        g.onFrame(lon, lat, 2.0, 0L)
        val out = g.onFrame(lon, lat + 0.000108, 2.0, 2_000L)
        assertTrue("单次跳变 12m > 阈值 5m 必须冻结", out.hold)
        assertTrue("必须是「刚进入冻结」（要打日志）", out.entered)
        assertEquals("跳变量要如实报出来", 12.0, out.jumpM, 1.0)
        assertEquals("阈值要如实报出来", 5.0, out.thresholdM, 0.1)
    }

    /** 阈值随精度放宽：acc 8 → 阈值 16m，12m 的跳变不拦（差解环境下的正常漂移量）。 */
    @Test
    fun `阈值随精度放宽_差解下大位移不误拦`() {
        val g = guard()
        g.onFrame(lon, lat, 8.0, 0L)
        val out = g.onFrame(lon, lat + 0.000108, 8.0, 2_000L)
        assertFalse("12m < max(2×8, 5)=16m 不得冻结", out.hold)
    }

    /** 60m 跳变（12-09 09:38:35 的形态）必须冻结。 */
    @Test
    fun `跳到六十米必须冻结`() {
        val g = guard()
        var t = 0L
        repeat(4) {
            val out = g.onFrame(lon, lat, 4.9, t)
            assertFalse("正常帧不冻结", out.hold)
            t += 1_000L
        }
        val out = g.onFrame(lon, lat + jump60mDeg, 8.0, t)
        assertTrue("60m 跳变必须冻结", out.hold)
        assertTrue("必须是「刚进入冻结」（要打日志）", out.entered)
        assertEquals("跳变量要如实报出来", 60.0, out.jumpM, 1.0)
    }

    /** 精度坏掉的帧（acc=46 > 15m）直接冻结——它连精度门都过不了，更不该上屏。 */
    @Test
    fun `精度坏掉的帧直接冻结`() {
        val g = guard()
        g.onFrame(lon, lat, 4.9, 0L)
        val out = g.onFrame(lon, lat + 0.0001, 46.0, 2_000L)
        assertTrue(out.hold)
        assertTrue(out.entered)
    }

    /** 冻结后回到冻结解附近 → 立即放行（解冻瞬间的正常收敛）。 */
    @Test
    fun `回到冻结解附近即放行`() {
        val g = guard()
        var t = 0L
        repeat(4) {
            g.onFrame(lon, lat, 4.9, t)
            t += 1_000L
        }
        assertTrue(g.onFrame(lon, lat + jump60mDeg, 8.0, t).hold)
        t += 2_000L
        // 第二帧回到 3m 内（阈值 = max(2×5, 5) = 10m）
        val out = g.onFrame(lon, lat + 0.000027, 5.0, t)
        assertFalse(out.hold)
        assertTrue(out.released)
        assertEquals("near", out.releaseReason)
    }

    /**
     * 人真的走开了：新簇连续两帧互距 ≤3m → 放行（不能永久冻结）。
     *
     * 出口的代价写在类注释里：若垃圾解"稳定地"停在 60m 外，这里会放行——
     * 那需要 VIO 才能根治，本类只保证"单帧垃圾解不上屏"。
     */
    @Test
    fun `新位置自洽后放行`() {
        val g = guard()
        var t = 0L
        repeat(4) {
            g.onFrame(lon, lat, 4.9, t)
            t += 1_000L
        }
        val far = lat + jump60mDeg
        assertTrue(g.onFrame(lon, far, 8.0, t).hold)
        t += 2_000L
        assertTrue("第一帧只是候选，还不能放行", g.onFrame(lon, far + 0.000009, 8.0, t).hold)
        t += 2_000L
        val out = g.onFrame(lon, far + 0.000018, 8.0, t)
        assertFalse("新簇两帧自洽（互距 1m）→ 放行", out.hold)
        assertEquals("settled", out.releaseReason)
    }

    /** 超时兜底：垃圾解一直不自洽也不回来，30 秒后放行并标记 timeout。 */
    @Test
    fun `超时兜底放行并标记原因`() {
        val g = guard()
        var t = 0L
        repeat(4) {
            g.onFrame(lon, lat, 4.9, t)
            t += 1_000L
        }
        assertTrue(g.onFrame(lon, lat + jump60mDeg, 8.0, t).hold)
        // 每帧跳来跳去（互距 > 3m），永远不自洽
        var i = 1
        var out = g.onFrame(lon + 0.00010 * i, lat + jump60mDeg, 8.0, t)
        while (out.hold && i < 100) {
            i++
            t += 1_000L
            out = g.onFrame(lon + 0.00010 * i, lat + jump60mDeg, 8.0, t)
        }
        assertFalse(out.hold)
        assertEquals("timeout", out.releaseReason)
        assertTrue("兜底不能早于 30 秒", out.heldForMillis >= ThawRenderGuard.MAX_HOLD_MILLIS)
    }

    /** 冻结期间本帧不上屏（hold=true），且缓存不被坏解改写。 */
    @Test
    fun `冻结期间缓存不改写`() {
        val g = guard()
        g.onFrame(lon, lat, 4.9, 0L)
        assertTrue(g.onFrame(lon, lat + jump60mDeg, 8.0, 2_000L).hold)
        // 冻结中的帧继续喂坏坐标：仍冻结，且冻结基准不变（仍是第一个好位置）
        val out = g.onFrame(lon + 0.001, lat, 8.0, 4_000L)
        assertTrue(out.hold)
        assertEquals("冻结基准必须钉在缓存的好位置", lon, g.frozenLonDeg, 1e-9)
        assertEquals(4.9, g.frozenAccuracyM, 0.01)
    }

    @Test
    fun `缓存跨重建保留_会话级持有`() {
        val g = guard()
        g.onFrame(lon, lat, 4.9, 0L)
        assertTrue("会话级缓存：有定位后 hasCachedPosition 必须为真", g.hasCachedPosition)
        // 模拟"切页重建"：组合销毁/重建，但 ViewModel 持有的同一守卫还在——
        // 下一帧（哪怕在很久以后）仍以缓存为基准判定，而不是当新起点放行。
        val out = g.onFrame(lon, lat + jump60mDeg, 8.0, 120_000L)
        assertTrue("重建后首帧 60m 跳变仍要按缓存判冻结（R24 收口）", out.hold)
        g.reset()
        assertFalse("reset（进程重置）才清缓存", g.hasCachedPosition)
    }

    @Test
    fun `reset 清空冻结态`() {
        val g = guard()
        var t = 0L
        repeat(4) {
            g.onFrame(lon, lat, 4.9, t)
            t += 1_000L
        }
        assertTrue(g.onFrame(lon, lat + jump60mDeg, 8.0, t).hold)
        g.reset()
        assertFalse(g.isHolding)
        val out = g.onFrame(lon + 0.01, lat + 0.01, 4.9, t + 1_000L)
        assertFalse("reset 后第一帧按新基准起步，不冻结", out.hold)
    }

    @Test
    fun `跳变阈值常量与既有同源`() {
        assertEquals(
            "保底 5m 必须沿用 ThawCheck.MAX_JUMP_M，⛔ 不另立一个 5.0",
            ThawCheck.MAX_JUMP_M,
            ThawRenderGuard.MIN_JUMP_M,
            0.0
        )
        assertEquals(2.0, ThawRenderGuard.JUMP_ACC_FACTOR, 0.0)
    }
}
