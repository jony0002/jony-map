package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 静止判定器（任务 7.5 裁决①：0.3 单帧 → 0.1 两帧）。
 *
 * ## 这些用例覆盖什么
 *
 * 1. **任务书点名的四个边界**：0.09/0.09、0.09/0.15、0.05/0.05/0.2/0.05/0.05、异常值；
 * 2. **真正的行为变化点**：0.1~0.3 m/s 这一段从"静止"翻成"运动"（慢走不再被冻住）；
 * 3. **旧口径对照**：0.09 与 0.25 在新旧口径下的结论差异，写死在断言里当证据。
 *
 * ## 一条必须说清的事实（与任务书注释不一致）
 *
 * 任务书写「0.09/0.09 → 静止（旧口径 0.3 会判运动，行为变化点）」。
 * 但旧口径是 `speed >= 0.3` 判运动，**0.09 < 0.3，旧口径也判静止**。
 * 真正的行为变化点在 **0.1 ≤ v < 0.3**：旧口径判静止（冻住），新口径判运动（跟随）。
 * 本文件用 [oldCriterionMoving] 把旧口径原样复刻出来，逐档对照，避免口头争论。
 */
class StaticDetectorTest {

    /**
     * 旧口径（v0.2.9 实际代码）：单帧 `speed >= 0.3` 即判运动。
     *
     * 复刻在这里是为了让"行为变化点在哪"可执行、可对账，不是要用它。
     */
    private fun oldCriterionMoving(speedMps: Double): Boolean = speedMps >= 0.3

    private fun detector() = StaticDetector()

    // ------------------------------------------------- 任务书点名的四个边界

    @Test
    fun `连续两帧零点零九判静止`() {
        val d = detector()
        // 第 1 帧：只有一个速度样本，还不足以确认（判运动）
        assertTrue("单帧 0.09 还不能确认静止", d.update(0.09))
        // 第 2 帧：连续两帧 <0.1 → 静止
        assertFalse("连续两帧 0.09 应判静止", d.update(0.09))
        assertEquals(2, d.staticStreak)
    }

    @Test
    fun `零点零九后跟零点一五判非静止`() {
        val d = detector()
        assertTrue(d.update(0.09))
        // 0.15 ≥ 0.1：任一帧超阈值即脱离静止，并且把连击清零
        assertTrue("0.15 必须判运动", d.update(0.15))
        assertEquals("连击应被清零", 0, d.staticStreak)
        // 再来一帧 0.09 仍然不能立刻回到静止（要重新攒两帧）
        assertTrue("重新攒帧期间仍是运动", d.update(0.09))
        assertFalse("第二帧 0.09 才回到静止", d.update(0.09))
    }

    @Test
    fun `零点零五两帧后跳零点二再回两帧静止产生两次切换`() {
        val d = detector()
        val seq = listOf(0.05, 0.05, 0.20, 0.05, 0.05)
        val moving = seq.map { d.update(it) }
        assertEquals(
            "静止-运动-静止，两次进入静止",
            listOf(true, false, true, true, false),
            moving
        )
        // 相邻两帧结果不同的次数 = 3：运动→静止、静止→运动、运动→静止
        // （第 3、4 帧都是"运动"，不算切换。上一版这里写成 2 是把"进入静止的次数"当成了"切换次数"）
        val switches = (1 until moving.size).count { moving[it] != moving[it - 1] }
        assertEquals(3, switches)
        assertEquals("两次进入静止", 2, moving.count { !it })
    }

    @Test
    fun `速度不可判时不崩溃且沿用上一状态`() {
        val d = detector()
        // 先确认静止
        d.update(0.05)
        assertFalse(d.update(0.05))
        // 时间差为 0 / 坐标缺失 → 上层算不出速度，传 NaN
        assertFalse("NaN 不该把状态翻成运动", d.update(Double.NaN))
        assertFalse(d.update(Double.NaN))
        assertFalse(d.update(Double.POSITIVE_INFINITY))
        assertFalse(d.update(Double.NEGATIVE_INFINITY))
        // 状态没被破坏：来一帧 0.05 仍是静止
        assertFalse(d.update(0.05))
    }

    @Test
    fun `冷启动第一帧的 NaN 判运动而不是静止`() {
        val d = detector()
        // 首帧没有上一帧坐标，速度必为 NaN。此时宁可让位置跟着 GPS 走，
        // 也不要一上来就冻住（冻住的表现是"线钉在原地"，比"线有点抖"更难解释）
        assertTrue(d.update(Double.NaN))
        assertTrue(d.lastMoving)
    }

    // ------------------------------------------------- 真正的行为变化点

    @Test
    fun `零点二五在旧口径判静止新口径判运动`() {
        val d = detector()
        val v = 0.25
        // 旧口径：0.25 < 0.3 → 静止（位置被冻住，现场表现"慢走时线跟丢了"）
        assertFalse("旧口径 0.25 判静止", oldCriterionMoving(v))
        // 新口径：0.25 ≥ 0.1 → 运动（位置跟随）
        assertTrue("新口径第 1 帧即判运动", d.update(v))
        assertTrue("新口径第 2 帧仍判运动", d.update(v))
        assertEquals("超阈值不累积连击", 0, d.staticStreak)
    }

    @Test
    fun `零点零九在两代口径下都是静止但新口径晚一帧`() {
        val v = 0.09
        assertFalse("旧口径 0.09 判静止", oldCriterionMoving(v))
        val d = detector()
        assertTrue("新口径第 1 帧还判运动（要攒两帧）", d.update(v))
        assertFalse("第 2 帧才静止", d.update(v))
    }

    @Test
    fun `零点三以上两代口径都判运动`() {
        val d = detector()
        for (v in listOf(0.3, 0.5, 1.4, 3.0)) {
            assertTrue("旧口径 $v 判运动", oldCriterionMoving(v))
            assertTrue("新口径 $v 判运动", d.update(v))
        }
    }

    @Test
    fun `恰为零点一判运动因为判据是严格小于`() {
        val d = detector()
        d.update(0.05)
        // 0.1 不小于 0.1 → 不算静止帧。边界写死在这里，避免"到底含不含等号"的口头分歧
        assertTrue("恰 0.1 不算静止", d.update(0.1))
    }

    @Test
    fun `负速度按绝对值处理`() {
        val d = detector()
        // 差分速度理论上非负，但防御性处理：-0.05 的模是 0.05，仍是静止
        assertTrue(d.update(-0.05))
        assertFalse("绝对值 0.05 < 0.1 → 静止", d.update(-0.05))
    }

    // ------------------------------------------------- 参数可配与复位

    @Test
    fun `确认帧数可配为三帧`() {
        val d = StaticDetector(confirmFrames = 3)
        assertTrue(d.update(0.05))
        assertTrue("两帧还不够", d.update(0.05))
        assertFalse("第三帧才静止", d.update(0.05))
    }

    @Test
    fun `复位后回到运动初态`() {
        val d = detector()
        d.update(0.05)
        d.update(0.05)
        assertFalse(d.lastMoving)
        d.reset()
        assertTrue("复位后应判运动", d.lastMoving)
        assertEquals(0, d.staticStreak)
        assertTrue("复位后第一帧要重新攒", d.update(0.05))
    }
}
