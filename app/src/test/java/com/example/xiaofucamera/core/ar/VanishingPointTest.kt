package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地平线 / 消失点诊断（D2.5 任务 5.5）。
 *
 * 判据是"方向对不对"而不是精确像素：地平线必须随俯角单调（低头→地平线上移），
 * 消失点必须落在像主点（当线方向与相机朝向一致时），背向时不给点。
 * 这三条错了，现场就会把俯仰问题读成朝向问题。
 */
class VanishingPointTest {

    private companion object {
        val PROFILE = CameraProfile(
            focalLengthMm = 4.0,
            sensorWidthMm = 5.6,
            sensorHeightMm = 4.2,
            sensorOrientationDegrees = 90
        )
        val INTRINSICS: CameraIntrinsics = PROFILE.intrinsicsForPreview()!!
        const val CX = 375.0
        const val CY = 500.0

        fun pose(yawDeg: Double, pitchDownDeg: Double): CameraPose =
            CameraPose.of(
                lonDeg = 116.0,
                latDeg = 30.0,
                altM = 100.0,
                yawDeg = yawDeg,
                pitchDownDeg = pitchDownDeg
            )
    }

    @Test
    fun `低头地平线上移_抬头地平线下移`() {
        val level = VanishingPoint.horizonV(0.0, INTRINSICS)
        val down = VanishingPoint.horizonV(10.0, INTRINSICS)
        val up = VanishingPoint.horizonV(-10.0, INTRINSICS)
        assertEquals(CY, level, 1e-6)
        assertTrue("低头时地平线应在画面中心之上", down < level)
        assertTrue("抬头时地平线应在画面中心之下", up > level)
        // fy·tan(10°) ≈ 125.9px
        assertEquals(CY - INTRINSICS.fy * kotlin.math.tan(Math.toRadians(10.0)), down, 1e-6)
    }

    @Test
    fun `线方向与相机朝向一致时消失点落在主点`() {
        val p = VanishingPoint.ofBearing(90.0, pose(yawDeg = 90.0, pitchDownDeg = 0.0), INTRINSICS)
        assertNotNull(p)
        assertEquals(CX, p!!.u, 1e-6)
        assertEquals(CY, p.v, 1e-6)
        assertTrue(p.onScreen(INTRINSICS.imageWidth, INTRINSICS.imageHeight))
    }

    @Test
    fun `线方向偏右_消失点右移`() {
        val p = VanishingPoint.ofBearing(100.0, pose(yawDeg = 90.0, pitchDownDeg = 0.0), INTRINSICS)!!
        assertTrue(p.u > CX)
        // 10° 偏移在 fy=714 下约 126px
        assertEquals(CX + INTRINSICS.fx * kotlin.math.tan(Math.toRadians(10.0)), p.u, 1e-6)
    }

    @Test
    fun `背向的线不给消失点`() {
        assertNull(VanishingPoint.ofBearing(270.0, pose(90.0, 0.0), INTRINSICS))
        assertNull(VanishingPoint.ofBearing(Double.NaN, pose(90.0, 0.0), INTRINSICS))
    }

    @Test
    fun `掉头后应取与相机同向的那一端`() {
        // 线本身 200°，相机朝 20°：反向 20° 更近
        assertEquals(20.0, VanishingPoint.nearestDirection(200.0, pose(20.0, 0.0)), 1e-6)
        // 线本身 10°，相机朝 10°：正向更近
        assertEquals(10.0, VanishingPoint.nearestDirection(10.0, pose(10.0, 0.0)), 1e-6)
    }

    @Test
    fun `退化线段不给方位`() {
        assertNull(VanishingPoint.bearingOfSegment(116.0, 30.0, 116.0, 30.0))
        assertNotNull(VanishingPoint.bearingOfSegment(116.0, 30.0, 116.001, 30.0))
    }
}
