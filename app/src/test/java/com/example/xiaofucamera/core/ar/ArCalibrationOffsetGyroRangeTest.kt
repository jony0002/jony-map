package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 朝向步进的**范围与粒度**随模式变（v0.2.6 / P0-1）。
 *
 * 现场实证：一次启动需要 +156.1° 的偏移，而步进器上限只有 ±10° —— 既无一键对齐、
 * 手动又不够量，双重封死。
 *
 * 只放开范围还不够：0.1° 粒度下走 156° 要按 1560 次（长按 ×10 也要 156 次）。
 * 所以陀螺模式的粒度同步放到 1°，这两个常量必须一起验。
 * 同时保证**磁力计模式仍是 ±10 / 0.1°**（那是已经跑过 A/B 验收的口径，不能动）。
 */
class ArCalibrationOffsetGyroRangeTest {

    private val gyroRange = ArCalibrationOffset.GYRO_HEADING_RANGE_DEG
    private val gyroStep = ArCalibrationOffset.GYRO_HEADING_STEP_DEG

    @Test
    fun `磁力计模式仍是正负十度`() {
        // 回归护栏：不许因为放开陀螺把磁力计的微调口径一起放宽
        var offset = ArCalibrationOffset()
        repeat(100) { offset = offset.stepHeading(1) }
        assertEquals(10.0, offset.headingDeg, 1e-9)
        var down = ArCalibrationOffset()
        repeat(100) { down = down.stepHeading(-1) }
        assertEquals(-10.0, down.headingDeg, 1e-9)
    }

    @Test
    fun `磁力计模式仍是零点一度粒度`() {
        val one = ArCalibrationOffset().stepHeading(1)
        assertEquals(0.1, one.headingDeg, 1e-9)
        // 长按 ×10 = 1.0°，与界面"长按 ×10"的提示一致
        assertEquals(1.0, ArCalibrationOffset().stepHeading(10).headingDeg, 1e-9)
    }

    @Test
    fun `陀螺模式长按十步可走到一百八十度`() {
        var offset = ArCalibrationOffset()
        repeat(18) { offset = offset.stepHeading(10, gyroRange, gyroStep) }
        assertEquals(180.0, offset.headingDeg, 1e-9)
        // 到顶继续按：夹住不回绕（回绕会让线突然翻到另一边）
        offset = offset.stepHeading(10, gyroRange, gyroStep)
        assertEquals(180.0, offset.headingDeg, 1e-9)
    }

    @Test
    fun `陀螺模式可走到负一百八十度`() {
        var offset = ArCalibrationOffset()
        repeat(18) { offset = offset.stepHeading(-10, gyroRange, gyroStep) }
        assertEquals(-180.0, offset.headingDeg, 1e-9)
        offset = offset.stepHeading(-10, gyroRange, gyroStep)
        assertEquals(-180.0, offset.headingDeg, 1e-9)
    }

    @Test
    fun `一百五十六度在可接受的操作次数内按得出来`() {
        // 0.2.5 现场需要 +156.1°，当时夹在 +10° → 线偏出视野约 126°。
        // 现在：16 次长按到 160°，再 4 次点按回 156°，共 20 下。
        var offset = ArCalibrationOffset()
        repeat(16) { offset = offset.stepHeading(10, gyroRange, gyroStep) }
        assertEquals(160.0, offset.headingDeg, 1e-9)
        repeat(4) { offset = offset.stepHeading(-1, gyroRange, gyroStep) }
        assertEquals(156.0, offset.headingDeg, 1e-9)
    }

    @Test
    fun `陀螺粒度是一度且不出现浮点尾巴`() {
        val offset = ArCalibrationOffset()
            .stepHeading(1, gyroRange, gyroStep)
            .stepHeading(1, gyroRange, gyroStep)
            .stepHeading(1, gyroRange, gyroStep)
        // 三步 1.0°：不得出现 3.0000000000000004
        assertEquals("3.0", offset.headingDeg.toString())
    }

    @Test
    fun `范围常量覆盖整圈`() {
        assertEquals(-180.0, gyroRange.start, 1e-9)
        assertEquals(180.0, gyroRange.endInclusive, 1e-9)
        assertTrue(
            "±180 必须覆盖整圈，否则某些零点下永远对不齐",
            gyroRange.endInclusive - gyroRange.start >= 360.0
        )
    }

    @Test
    fun `负零显示成正零`() {
        val offset = ArCalibrationOffset()
            .stepHeading(-1, gyroRange, gyroStep)
            .stepHeading(1, gyroRange, gyroStep)
        assertEquals("0.0°", offset.headingDisplay())
    }
}
