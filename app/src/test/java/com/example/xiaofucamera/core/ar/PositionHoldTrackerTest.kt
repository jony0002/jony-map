package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 位置保持检测（v0.3.5）。
 *
 * ## 为什么这里的坐标全部来自真实 CSV
 *
 * 12-07 下午桥上"连续 16 次设原点被拒"的现场值：
 * 16:32:23~16:33:43 共 81 秒、坐标恒为 114.4853067/29.6054420、speed 恒 0.438。
 * 用它做夹具，回归时才能回答"今天那 16 次还会不会被拒"。
 *
 * ## 最关键的一条：交替节奏不能被判成冻结
 *
 * 芯片当天的输出节奏是**"新解一帧 + 重复一帧"**（16:31:27 新、28 同、29 新、30 同…），
 * 所以真实走动时连续相同帧数天然就是 2。若门槛取 2，等于对所有人放行速度门——
 * 这一条钉死"2 帧不算保持、3 帧才算"。
 */
class PositionHoldTrackerTest {

    /** 16:32:23~16:33:43 的冻结坐标（81 秒只有这一个）。 */
    private val frozenLon = 114.4853067
    private val frozenLat = 29.6054420

    @Test
    fun `首帧不判位置保持`() {
        val t = PositionHoldTracker()
        assertFalse("只有一帧，谈不上连续", t.onFix(frozenLon, frozenLat))
        assertEquals(1, t.consecutiveFrames)
    }

    @Test
    fun `连续三帧相同判位置保持`() {
        val t = PositionHoldTracker()
        assertFalse(t.onFix(frozenLon, frozenLat))
        assertFalse("两帧还不够（真实走动的交替节奏就是 2 帧）", t.onFix(frozenLon, frozenLat))
        assertTrue("三帧 = 超出交替节奏的重复", t.onFix(frozenLon, frozenLat))
        assertTrue(t.isHolding)
        assertEquals(3, t.consecutiveFrames)
    }

    /**
     * 真实走动的节奏（16:31:27~16:31:34 逐帧实录）：新/同/新/同/新/同/新/同。
     *
     * 这是本类最重要的一条：如果门槛是 2，这个序列会在第 2 帧就被判成"位置保持"，
     * 速度门对**所有走动中的用户**失效——比原来的误拒更危险。
     */
    @Test
    fun `真实走动的交替节奏不判位置保持`() {
        val t = PositionHoldTracker()
        // 16:31:27 新、28 同、29 新、30 同、31 新、32 同、33 新、34 同
        val seq = listOf(
            114.4851828 to 29.6053641,
            114.4851828 to 29.6053641,
            114.4851952 to 29.6053717,
            114.4851952 to 29.6053717,
            114.4851954 to 29.6053775,
            114.4851954 to 29.6053775,
            114.4851958 to 29.6053837,
            114.4851958 to 29.6053837
        )
        seq.forEach { (lon, lat) ->
            assertFalse("交替节奏（新/同）不是位置保持：$lon,$lat", t.onFix(lon, lat))
        }
    }

    @Test
    fun `中间一帧变化则计数重来`() {
        val t = PositionHoldTracker()
        t.onFix(frozenLon, frozenLat)
        t.onFix(frozenLon, frozenLat)
        assertFalse(t.onFix(frozenLon + 3.0 / 111_320.0, frozenLat))
        assertEquals("换坐标后从 1 重新数", 1, t.consecutiveFrames)
        assertFalse(t.onFix(frozenLon + 3.0 / 111_320.0, frozenLat))
        assertTrue(t.onFix(frozenLon + 3.0 / 111_320.0, frozenLat))
    }

    /**
     * 真实位移必须能打断保持。
     *
     * v0.5.0：容差从 1e-9 改到 1e-6（≈0.11m），所以"真实位移"的测试步长跟着改成
     * 5e-6°（≈0.55m/帧）。**0.11m 以内的位移在旧口径下算不同、新口径下算相同**，
     * 这是 12-09 裁定接受的代价（那种速度连续 3 帧也只走 0.33m，物理上就是没动）。
     */
    @Test
    fun `半米级真实位移不算相同`() {
        val t = PositionHoldTracker()
        // 每帧移动 5e-6°（约 0.55m）
        for (i in 0 until 6) {
            assertFalse(
                "走了 ${i * 5}e-6°，不能判成位置保持",
                t.onFix(frozenLon + i * 5e-6, frozenLat)
            )
        }
    }

    /** 容差只吃掉浮点末位抖动（1e-9° ≈ 0.1mm），不改变"相同"的语义。 */
    @Test
    fun `浮点末位抖动仍算相同`() {
        val t = PositionHoldTracker()
        t.onFix(frozenLon, frozenLat)
        t.onFix(frozenLon + 5e-10, frozenLat)
        assertTrue(t.onFix(frozenLon + 9e-10, frozenLat - 9e-10))
    }

    /** 非有限坐标 = 坏帧：清状态，不能拿 NaN 参与比较（NaN != NaN 会永久卡在"不同"）。 */
    @Test
    fun `坐标非法时清空状态`() {
        val t = PositionHoldTracker()
        t.onFix(frozenLon, frozenLat)
        t.onFix(frozenLon, frozenLat)
        assertFalse(t.onFix(Double.NaN, frozenLat))
        assertEquals(0, t.consecutiveFrames)
        assertFalse(t.isHolding)
        // 之后重新数
        assertFalse(t.onFix(frozenLon, frozenLat))
        assertEquals(1, t.consecutiveFrames)
    }

    @Test
    fun `reset 后回到干净状态`() {
        val t = PositionHoldTracker()
        repeat(5) { t.onFix(frozenLon, frozenLat) }
        assertTrue(t.isHolding)
        t.reset()
        assertFalse(t.isHolding)
        assertEquals(0, t.consecutiveFrames)
        // reset 后第一帧不能继承之前的计数
        assertFalse(t.onFix(frozenLon, frozenLat))
    }

    /** 回放现场：16:32:23~16:33:43 的 80 帧同坐标，从第 3 帧起全程判保持。 */
    @Test
    fun `回放下午冻结段_八十帧全程保持`() {
        val t = PositionHoldTracker()
        var firstHoldAt = -1
        for (i in 0 until 80) {
            val holding = t.onFix(frozenLon, frozenLat)
            if (holding && firstHoldAt < 0) firstHoldAt = i
        }
        assertEquals("第 3 帧（索引 2）起判保持", 2, firstHoldAt)
        assertTrue(t.isHolding)
        assertEquals(80, t.consecutiveFrames)
    }

    /**
     * 2026-12-07 裁定钉子：**门槛维持 3 帧**，不收紧到 5 秒、也不改成"≥10 秒"。
     *
     * 这条测试的作用不是"测行为"，是**拦住"把 5 秒捞回来"这个动作**：
     * 16:31:35~42 那个"冻 8 帧但人在走"的案例跨度约 7 秒，5 秒挡不住（7s > 5s），
     * 10 秒才挡得住但会误拒"真静止、芯片只憋 6~9 秒"的常见情形。
     * 没有"只挡那个案例、不伤真静止"的阈值，所以参数不动——完整论证见
     * [ArOriginGate] 与 [PositionHoldTracker] 类注释。
     *
     * 若有人真的把 [PositionHoldTracker.REQUIRED_FRAMES] 改成别的值，这里会红，
     * 改动者必须先读到上面的论证、并拿出**现场真实误设**的证据再推翻裁定。
     */
    @Test
    fun `裁定钉住_门槛是3帧且不随案例漂移`() {
        assertEquals(
            "裁定：维持 3 帧（改它会重新引入'站着按不动'，见类注释）",
            3,
            PositionHoldTracker.REQUIRED_FRAMES
        )
        // 语义配套：门槛是"连续相同帧数"，不是"秒"——别用时间参数替换它
        val t = PositionHoldTracker()
        assertFalse(t.onFix(frozenLon, frozenLat))
        assertFalse("2 帧是真实走动的交替节奏，不能算保持", t.onFix(frozenLon, frozenLat))
        assertTrue("3 帧才意味着超出交替节奏", t.onFix(frozenLon, frozenLat))
    }
}
