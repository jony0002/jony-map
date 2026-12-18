package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 陀螺长期漂移校偏的闸门与合成（D2.5 任务 2）。
 *
 * 每条断言对应现场一种"不该采信"的走法：歪着拿、边走边转、走太短、走太慢。
 * 放宽任何一条，偏移就会被这些坏段的噪声带偏，而界面上完全看不出来。
 */
class GyroDriftCorrectorTest {

    private fun segment(
        offset: Double = 10.0,
        angle: Double = 5.0,
        turn: Double = 3.0,
        length: Double = 60.0,
        speed: Double = 1.4
    ) = GyroDriftCorrector.Segment(
        offsetDeg = offset,
        cameraTravelAngleDeg = angle,
        turnRateDps = turn,
        lengthM = length,
        meanSpeedMps = speed
    )

    @Test
    fun `三段合格_取中位数而不是均值`() {
        val r = GyroDriftCorrector.evaluate(
            listOf(segment(offset = 10.0), segment(offset = 12.0), segment(offset = 30.0))
        )
        assertEquals(12.0, r.offsetDeg!!, 1e-9)
        assertEquals(3, r.accepted.size)
        assertTrue(r.rejected.isEmpty())
    }

    @Test
    fun `偶数段_取中间两段均值`() {
        val r = GyroDriftCorrector.evaluate(
            listOf(segment(offset = 10.0), segment(offset = 20.0))
        )
        assertEquals(15.0, r.offsetDeg!!, 1e-9)
    }

    @Test
    fun `手机歪着拿_该段被拒`() {
        val bad = segment(offset = 40.0, angle = 45.0)
        val r = GyroDriftCorrector.evaluate(listOf(bad, segment(offset = 10.0)))
        assertEquals(10.0, r.offsetDeg!!, 1e-9)
        assertEquals(GyroDriftCorrector.RejectReason.CAMERA_NOT_FORWARD, r.rejected.single().second)
    }

    @Test
    fun `边走边转_该段被拒`() {
        val r = GyroDriftCorrector.evaluate(listOf(segment(turn = 35.0)))
        assertNull(r.offsetDeg)
        assertEquals(GyroDriftCorrector.RejectReason.TURNING, r.dominantReject)
    }

    @Test
    fun `太短或太慢都被拒`() {
        val short = GyroDriftCorrector.evaluate(listOf(segment(length = 10.0)))
        assertEquals(GyroDriftCorrector.RejectReason.TOO_SHORT, short.dominantReject)
        val slow = GyroDriftCorrector.evaluate(listOf(segment(speed = 0.4)))
        assertEquals(GyroDriftCorrector.RejectReason.TOO_SLOW, slow.dominantReject)
    }

    @Test
    fun `没有可用段时不给偏移`() {
        val r = GyroDriftCorrector.evaluate(
            listOf(segment(angle = 60.0), segment(turn = 90.0))
        )
        assertNull(r.offsetDeg)
        assertTrue(!r.usable)
        assertEquals(2, r.rejected.size)
    }

    @Test
    fun `阈值边界按闭区间通过`() {
        // 夹角恰好 30°、转速恰好 20、长度恰好 20m、速度恰好 1.0 → 全部通过
        val r = GyroDriftCorrector.evaluate(
            listOf(
                segment(
                    offset = 7.0,
                    angle = GyroDriftCorrector.MAX_CAMERA_TRAVEL_ANGLE_DEG,
                    turn = GyroDriftCorrector.MAX_TURN_RATE_DPS,
                    length = GyroDriftCorrector.MIN_LENGTH_M,
                    speed = GyroDriftCorrector.MIN_SPEED_MPS
                )
            )
        )
        assertEquals(7.0, r.offsetDeg!!, 1e-9)
    }
}
