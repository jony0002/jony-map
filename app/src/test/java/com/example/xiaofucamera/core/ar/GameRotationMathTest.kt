package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 无磁姿态解算（`TYPE_GAME_ROTATION_VECTOR`）的唯一入口。
 *
 * 这里锚定的是**符号与口径**：方位角必须等于后置镜头指向（北 0 顺时针）、
 * 仰角抬头为正（与 `DeviceOrientation.pitchFromVertical` 同号）、
 * 横滚顺时针为负（与现场实测记录一致）。三条里任何一条写反，
 * 画面都会整体翻/转 90°，而不会报错。
 */
class GameRotationMathTest {

    /** 世界坐标：X 东 / Y 北 / Z 天；设备轴在世界的像按列存放（行主序）。 */
    private fun attitudeOf(r: DoubleArray) = GameRotationMath.fromRotationMatrix(r)

    @Test
    fun `竖持镜头朝北_方位0俯仰0横滚0`() {
        // 设备 X=东、Y=天、Z=南（镜头 −Z = 北）
        val a = attitudeOf(
            doubleArrayOf(
                1.0, 0.0, 0.0,
                0.0, 0.0, -1.0,
                0.0, 1.0, 0.0
            )
        )
        assertEquals(0.0, a.azimuthDeg, 1e-6)
        assertEquals(0.0, a.pitchFromVerticalDeg, 1e-6)
        assertEquals(0.0, a.rollDeg, 1e-6)
        assertTrue(a.azimuthReliable)
    }

    @Test
    fun `竖持镜头朝东_方位90`() {
        // 设备 X=南、Y=天、Z=西
        val a = attitudeOf(
            doubleArrayOf(
                0.0, 0.0, -1.0,
                -1.0, 0.0, 0.0,
                0.0, 1.0, 0.0
            )
        )
        assertEquals(90.0, a.azimuthDeg, 1e-6)
        assertEquals(0.0, a.pitchFromVerticalDeg, 1e-6)
        assertEquals(0.0, a.rollDeg, 1e-6)
    }

    @Test
    fun `竖持镜头朝南与朝西`() {
        val south = attitudeOf(
            doubleArrayOf(
                -1.0, 0.0, 0.0,
                0.0, 0.0, 1.0,
                0.0, 1.0, 0.0
            )
        )
        assertEquals(180.0, south.azimuthDeg, 1e-6)
        val west = attitudeOf(
            doubleArrayOf(
                0.0, 0.0, 1.0,
                1.0, 0.0, 0.0,
                0.0, 1.0, 0.0
            )
        )
        assertEquals(270.0, west.azimuthDeg, 1e-6)
    }

    @Test
    fun `屏幕朝上平放_俯仰负90且方位不可信`() {
        val a = attitudeOf(
            doubleArrayOf(
                1.0, 0.0, 0.0,
                0.0, 1.0, 0.0,
                0.0, 0.0, 1.0
            )
        )
        assertEquals(-90.0, a.pitchFromVerticalDeg, 1e-6)
        assertFalse(a.azimuthReliable)
    }

    @Test
    fun `顺时针横屏_横滚负90`() {
        // 镜头仍朝北，但手机在自身平面内顺时针转 90°：设备 Y（屏幕向上）指向东
        val a = attitudeOf(
            doubleArrayOf(
                0.0, 1.0, 0.0,
                0.0, 0.0, -1.0,
                -1.0, 0.0, 0.0
            )
        )
        assertEquals(0.0, a.azimuthDeg, 1e-6)
        assertEquals(-90.0, a.rollDeg, 1e-6)
    }

    @Test
    fun `四元数入口与矩阵入口同结果`() {
        // 绕 X 轴 +90°：x = sin45, w = cos45
        val q = GameRotationMath.fromQuaternion(
            0.7071067811865476, 0.0, 0.0, 0.7071067811865476
        )
        assertEquals(0.0, q.azimuthDeg, 1e-6)
        assertEquals(0.0, q.pitchFromVerticalDeg, 1e-6)
        // 长度 3 的旋转向量走"补 w"分支，结果应一致
        val v = GameRotationMath.fromRotationVector(
            floatArrayOf(0.70710678f, 0f, 0f)
        )
        assertNotNull(v)
        assertEquals(0.0, v!!.azimuthDeg, 1e-5)
    }

    @Test
    fun `对齐偏移与绝对方位角`() {
        assertEquals(90.0, GameRotationMath.alignmentOffset(10.0, 100.0)!!, 1e-9)
        // 跨界：raw 350、真北 10 → 偏移 +20
        assertEquals(20.0, GameRotationMath.alignmentOffset(350.0, 10.0)!!, 1e-9)
        // 绝对方位角回绕
        assertEquals(10.0, GameRotationMath.absoluteAzimuth(350.0, 20.0), 1e-9)
        assertNull(GameRotationMath.alignmentOffset(Double.NaN, 10.0))
    }

    @Test
    fun `角度归一化`() {
        assertEquals(0.0, GameRotationMath.normalize360(360.0), 1e-9)
        assertEquals(350.0, GameRotationMath.normalize360(-10.0), 1e-9)
        // 区间取 (−180, 180]，与 PoseSmoother.normalizeSigned 同一约定：±180 都落在 +180
        assertEquals(180.0, GameRotationMath.normalizeSigned(180.0), 1e-9)
        assertEquals(180.0, GameRotationMath.normalizeSigned(-180.0), 1e-9)
        assertEquals(-10.0, GameRotationMath.normalizeSigned(350.0), 1e-9)
    }

    @Test
    fun `非法输入不崩且不可信`() {
        val a = attitudeOf(DoubleArray(0))
        assertFalse(a.azimuthReliable)
        assertNull(GameRotationMath.fromRotationVector(floatArrayOf(0f, 0f)))
    }
}
