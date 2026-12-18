package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 姿态平滑单测。
 *
 * 变异验证要点：
 * - 把 [PoseSmoother.update] 的环形双分量改回「直接对角度加权平均」，
 *   `wrapAround_doesNotSnap` 必须 FAILED（359°→1° 会算出 ≈180°，图斑瞬间甩到背后）；
 * - 把自适应 α 写死成常量 minAlpha，`fastTurn_usesHigherAlpha` 必须 FAILED。
 */
class PoseSmootherTest {

    @Test
    fun firstFrame_snapsWithoutLag() {
        val s = PoseSmoother()
        val out = s.update(azimuthDeg = 137.0, pitchDeg = 5.0, rollDeg = -12.0, dtSeconds = 0.0)
        assertEquals(137.0, out.azimuthDeg, 1e-9)
        assertEquals(5.0, out.pitchDeg, 1e-9)
        assertEquals(-12.0, out.rollDeg, 1e-9)
    }

    @Test
    fun wrapAround_doesNotSnap() {
        // 从 359° 走到 1°：物理上只转了 2°，平滑结果必须仍靠近 0°/360°，
        // 绝不能出现 180° 附近的中间值（那是"对角度直接平均"的经典灾难）
        //
        // 注意：断言必须放在「每次 update 之后立即检查」，不能只在循环结束后查
        // 最后一次——灾难只出现在跨零的第一帧，后面会自己收敛回去。
        // （此处曾写成"循环里覆盖 out 再统一断言"，变异验证时才发现漏掉了出事帧。）
        val s = PoseSmoother(minAlpha = 0.5, maxAlpha = 0.5)
        s.update(359.0, 0.0, 0.0, 0.0)

        var out = s.update(1.0, 0.0, 0.0, 0.1)
        var worst = 0.0
        var frame = 0
        while (frame < 20) {
            val nearZero = minOf(out.azimuthDeg, 360.0 - out.azimuthDeg)
            if (nearZero > worst) worst = nearZero
            assertTrue(
                "第 $frame 帧平滑结果 ${out.azimuthDeg}° 不该跑到 180° 附近",
                nearZero < 20.0
            )
            out = s.update(1.0, 0.0, 0.0, 0.1)
            frame++
        }
        assertTrue("全程偏离零点的最大值 $worst° 应很小", worst < 20.0)
        assertTrue(
            "应收敛到 1° 附近",
            abs(PoseSmoother.shortestDeltaDeg(out.azimuthDeg, 1.0)) < 0.5
        )
    }

    @Test
    fun stationary_convergesToInput() {
        val s = PoseSmoother(minAlpha = 0.15, maxAlpha = 0.6)
        s.update(90.0, 10.0, 0.0, 0.0)
        var out: SmoothedPose? = null
        repeat(30) { out = s.update(90.0, 10.0, 0.0, 0.033) }
        assertEquals("静止 30 帧后应贴合输入", 90.0, out!!.azimuthDeg, 0.1)
        assertEquals(10.0, out!!.pitchDeg, 0.1)
    }

    @Test
    fun fastTurn_usesHigherAlpha() {
        val s = PoseSmoother(minAlpha = 0.15, maxAlpha = 0.6, fastTurnDegPerSec = 60.0)
        // 首帧建立基线
        s.update(0.0, 0.0, 0.0, 0.0)
        val slowAlpha = run {
            s.update(0.5, 0.0, 0.0, 0.1)   // 5°/s
            s.lastAlpha
        }
        val s2 = PoseSmoother(minAlpha = 0.15, maxAlpha = 0.6, fastTurnDegPerSec = 60.0)
        s2.update(0.0, 0.0, 0.0, 0.0)
        // ⚠️ v0.2.9 起 30°/帧（=300°/s @10Hz）会命中旋转 snap 豁免（≥0.5rad=28.65°），
        // 直接贴合且 α=1.0，不再走"速率→α"这条路径。这里改用 20°/帧（200°/s），
        // 仍然远超 60°/s 的快速阈值，测的还是同一件事（速率越大 α 越大）
        val fastAlpha = run {
            s2.update(20.0, 0.0, 0.0, 0.1) // 200°/s
            s2.lastAlpha
        }
        assertTrue("快速转动的 α 应更大（更跟手）", fastAlpha > slowAlpha)
        assertEquals(0.6, fastAlpha, 1e-9)
        assertEquals(0.15 + (5.0 / 60.0) * 0.45, slowAlpha, 1e-9)
    }

    @Test
    fun alphaIsClampedWithinRange() {
        val s = PoseSmoother(minAlpha = 0.2, maxAlpha = 0.5, fastTurnDegPerSec = 100.0)
        s.update(0.0, 0.0, 0.0, 0.0)
        // 20°/帧（不是 180°）：180° 会命中旋转 snap 豁免，α 被置 1.0，就测不到"夹取"了
        s.update(20.0, 0.0, 0.0, 0.01) // 2000°/s，远超阈值
        assertTrue(s.lastAlpha <= 0.5 + 1e-12)
        assertTrue(s.lastAlpha >= 0.2 - 1e-12)
    }

    @Test
    fun reset_makesNextFrameSnapAgain() {
        val s = PoseSmoother()
        s.update(0.0, 0.0, 0.0, 0.0)
        s.update(10.0, 0.0, 0.0, 0.033)
        s.reset()
        val out = s.update(200.0, -5.0, 30.0, 0.033)
        assertEquals("reset 后首帧应吸附", 200.0, out.azimuthDeg, 1e-9)
        assertEquals(-5.0, out.pitchDeg, 1e-9)
    }

    @Test
    fun azimuthAlwaysNormalizedTo0to360() {
        val s = PoseSmoother()
        listOf(-10.0, 370.0, 720.5, -400.0).forEach { input ->
            val out = s.update(input, 0.0, 0.0, 0.033)
            assertTrue("azimuth ${out.azimuthDeg} 应在 [0,360)", out.azimuthDeg >= 0.0)
            assertTrue("azimuth ${out.azimuthDeg} 应 < 360", out.azimuthDeg < 360.0)
        }
    }

    // ---- 旋转跳变豁免（v0.2.9 / 任务 7.4，出处见 SNAP_ROTATION_RAD）----

    @Test
    fun snapThreshold_isHalfRadianInDegrees() {
        // 反编译原值 0.5 rad；换算成度约 28.6479°
        assertEquals(28.6479, PoseSmoother.SNAP_ROTATION_RAD * 180.0 / Math.PI, 1e-4)
    }

    @Test
    fun largeRotationJump_snapsInsteadOfSmoothing() {
        val s = PoseSmoother()
        s.update(0.0, 0.0, 0.0, 0.0) // 首帧吸附
        // 30° > 28.65° → 直接贴合，不该被 0.15 的 minAlpha 拖成 4.5°
        val out = s.update(30.0, 0.0, 0.0, 1.0 / 30.0)
        assertEquals(30.0, out.azimuthDeg, 1e-6)
        assertTrue("应标记为跳变贴合", s.snapped)
    }

    @Test
    fun smallRotationChange_isStillSmoothed() {
        val s = PoseSmoother()
        s.update(0.0, 0.0, 0.0, 0.0)
        // 10° < 28.65°，且角速度 300°/s > fastTurn → 用 maxAlpha 0.6，仍不是全贴合
        val out = s.update(10.0, 0.0, 0.0, 1.0 / 30.0)
        assertTrue("10° 应被平滑而不是贴合，实际 ${out.azimuthDeg}", out.azimuthDeg < 10.0)
        assertFalse(s.snapped)
    }

    @Test
    fun snapAlsoResetsPitchAndRoll() {
        val s = PoseSmoother()
        s.update(0.0, 0.0, 0.0, 0.0)
        val out = s.update(40.0, 12.0, -8.0, 0.1)
        assertEquals(40.0, out.azimuthDeg, 1e-6)
        assertEquals(12.0, out.pitchDeg, 1e-6)
        assertEquals(-8.0, out.rollDeg, 1e-6)
    }

    // ---- 角度工具 ----

    @Test
    fun shortestDelta_handlesWrapBothWays() {
        assertEquals(20.0, PoseSmoother.shortestDeltaDeg(350.0, 10.0), 1e-9)
        assertEquals(-20.0, PoseSmoother.shortestDeltaDeg(10.0, 350.0), 1e-9)
        assertEquals(180.0, abs(PoseSmoother.shortestDeltaDeg(0.0, 180.0)), 1e-9)
        assertEquals(90.0, PoseSmoother.shortestDeltaDeg(0.0, 90.0), 1e-9)
    }

    @Test
    fun normalize360_handlesNegatives() {
        assertEquals(350.0, PoseSmoother.normalize360(-10.0), 1e-9)
        assertEquals(0.0, PoseSmoother.normalize360(360.0), 1e-9)
        assertEquals(45.0, PoseSmoother.normalize360(765.0), 1e-9)
    }

    @Test
    fun normalizeSigned_handlesBoundaries() {
        assertEquals(180.0, PoseSmoother.normalizeSigned(180.0), 1e-9)
        // −180 与 +180 是同一方向，统一折到 +180（开区间 (−180,180]）
        assertEquals(180.0, PoseSmoother.normalizeSigned(-180.0), 1e-9)
        assertEquals(-90.0, PoseSmoother.normalizeSigned(270.0), 1e-9)
    }
}
