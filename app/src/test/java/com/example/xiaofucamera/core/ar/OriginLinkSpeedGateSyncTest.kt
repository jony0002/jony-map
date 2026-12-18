package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.8.4（12-16）：原点链路速度门统一 0.5 的**关系钉**。
 *
 * 背景（`tem/d91/field3_1216/判读记录.md`）：城市多径下站立者 GPS doppler 报速常态
 * 0.15~0.31 m/s，0.1 门使设原点全靠报速偶尔 <0.1 的运气窗口（285s 录屏只成功 1 次）。
 *
 * §3.4「一个判据常有两个常量」：本文件不钉"业务行为"，钉的是**常量之间的关系**——
 * 谁要单独动其中一个，这里先红。
 */
class OriginLinkSpeedGateSyncTest {

    /** 门（手动设原点入口）与旧捕获器（Q3 已停用但保持同源声明）必须同值。 */
    @Test
    fun `原点链路两处速度门同源`() {
        assertEquals(
            "ArOriginCapture.STATIC_SPEED_MPS 必须与 ArOriginGate.MAX_SPEED_MPS 同源（0.8.4 统一 0.5）",
            ArOriginGate.MAX_SPEED_MPS,
            ArOriginCapture.STATIC_SPEED_MPS,
            0.0
        )
    }

    /** 原点侧必须 ≥ 位置保持/步行对齐侧（0.1）：判移动更严的那侧不能是原点门。 */
    @Test
    fun `原点侧速度门不得低于位置保持侧`() {
        assertTrue(
            "原点门 ${ArOriginGate.MAX_SPEED_MPS} 必须 ≥ 位置保持侧 ${PositionStabilizer.STATIC_SPEED_MPS}（语义边界，0.8.4）",
            ArOriginGate.MAX_SPEED_MPS >= PositionStabilizer.STATIC_SPEED_MPS
        )
    }

    /** 防回退：门不许悄悄退回 0.1（12-16 判读实测 0.1 结构性不可达）。 */
    @Test
    fun `门就是0点5_不许回退0点1`() {
        assertEquals(0.5, ArOriginGate.MAX_SPEED_MPS, 0.0)
    }

    /**
     * 12-16 判读场景钉子：录屏实测站立报速 0.243/0.31 必须放行，
     * 真走动 1.4 必须拒——钉关系不钉环境。
     */
    @Test
    fun `判读场景_报速0点31放行_走动1点4拒`() {
        assertEquals(null, ArOriginGate.evaluate(114.0, 29.0, 4.0, 0.31, null))
        assertEquals(
            OriginRejection.MOVING,
            ArOriginGate.evaluate(114.0, 29.0, 4.0, 1.4, null)
        )
    }
}
