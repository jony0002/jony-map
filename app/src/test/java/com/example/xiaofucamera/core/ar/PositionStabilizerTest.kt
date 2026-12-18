package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 静止冻结 + 修正量插值（任务 5②）。
 *
 * 断言口径来自现场几何：近距 4m、2s 跳 2m → 方位摆 27°。所以"站着不动时一个字节都不动"
 * 是这一层的**唯一硬指标**；剩下的只要保证"走路不吃滞后、跳变不瞬移"。
 */
class PositionStabilizerTest {

    private val lat = 31.2345
    private val lon = 121.5678

    private fun meters(fromLat: Double, fromLon: Double, toLat: Double, toLon: Double) =
        GeoMath.horizontalDistanceMeters(fromLon, fromLat, toLon, toLat)

    /** 纬度 +米数 → 度（1° ≈ 111320m，够单测用）。 */
    private fun dLat(meters: Double) = meters / 111_320.0

    @Test
    fun `首帧直接采纳`() {
        val s = PositionStabilizer()
        val out = s.push(lat, lon, 100.0, speedMps = 0.0, nowMillis = 0L)
        assertTrue(out.valid)
        assertEquals(lat, out.latDeg, 1e-12)
        assertEquals(lon, out.lonDeg, 1e-12)
        assertFalse(out.frozen)
    }

    @Test
    fun `站着不动时位置完全冻结——3米跳动也不动`() {
        val s = PositionStabilizer()
        s.push(lat, lon, 100.0, speedMps = 0.0, nowMillis = 0L)
        // 2 秒后定位跳到 3m 外，但速度仍报 0（站着）
        val out = s.push(lat + dLat(3.0), lon, 100.0, speedMps = 0.0, nowMillis = 2_000L)
        assertTrue(out.frozen)
        assertEquals(lat, out.latDeg, 1e-12)
        assertEquals(lon, out.lonDeg, 1e-12)
    }

    @Test
    fun `站着不动时海拔也冻结——垂直误差比水平还大`() {
        val s = PositionStabilizer()
        s.push(lat, lon, 100.0, speedMps = 0.0, nowMillis = 0L)
        val out = s.push(lat, lon, 130.0, speedMps = 0.0, nowMillis = 2_000L)
        assertEquals(100.0, out.altM, 1e-9)
    }

    @Test
    fun `正常步行直接跟上——不引入滞后`() {
        val s = PositionStabilizer()
        s.push(lat, lon, 100.0, speedMps = 1.4, nowMillis = 0L)
        // 1 秒走 1.4m（远小于 MAX_STEP 5m/s）
        val target = lat + dLat(1.4)
        val out = s.push(target, lon, 100.0, speedMps = 1.4, nowMillis = 1_000L)
        assertEquals(target, out.latDeg, 1e-9)
    }

    @Test
    fun `大跳变被摊成滑动——不瞬移`() {
        val s = PositionStabilizer()
        s.push(lat, lon, 100.0, speedMps = 2.0, nowMillis = 0L)
        val target = lat + dLat(50.0)
        val out = s.push(target, lon, 100.0, speedMps = 2.0, nowMillis = 1_000L)
        assertTrue(s.interpolating)
        val moved = meters(lat, lon, out.latDeg, out.lonDeg)
        // 1s 内只走了 dist×dt/INTERP = 50×1/1.2 ≈ 41.7m（且不超过 50）
        assertTrue("moved=$moved", moved in 35.0..49.9)
    }

    @Test
    fun `无速度时用位移判静止——半径内视为没动`() {
        val s = PositionStabilizer()
        s.push(lat, lon, 100.0, speedMps = null, nowMillis = 0L)
        // 0.8m < 1.5m 半径 + 无速度 → 冻结
        val out = s.push(lat + dLat(0.8), lon, 100.0, speedMps = null, nowMillis = 2_000L)
        assertTrue(out.frozen)
        assertEquals(lat, out.latDeg, 1e-12)
    }

    @Test
    fun `无速度但走出半径——不再冻结`() {
        val s = PositionStabilizer()
        s.push(lat, lon, 100.0, speedMps = null, nowMillis = 0L)
        val target = lat + dLat(3.0)
        val out = s.push(target, lon, 100.0, speedMps = null, nowMillis = 2_000L)
        assertFalse(out.frozen)
        assertEquals(target, out.latDeg, 1e-9)
    }

    @Test
    fun `坏帧不污染输出`() {
        val s = PositionStabilizer()
        s.push(lat, lon, 100.0, speedMps = 1.0, nowMillis = 0L)
        val out = s.push(Double.NaN, lon, 100.0, speedMps = 1.0, nowMillis = 1_000L)
        assertTrue(out.valid)
        assertEquals(lat, out.latDeg, 1e-12)
    }

    @Test
    fun `步行中速度偶发报0——不得单帧冻结，否则凭空造出跳变`() {
        val s = PositionStabilizer()
        s.push(lat, lon, 100.0, speedMps = 1.4, nowMillis = 0L)
        // 正常走 2.8m，但这一帧平台速度报 0（手机上常见）
        val step1 = lat + dLat(2.8)
        val out1 = s.push(step1, lon, 100.0, speedMps = 0.0, nowMillis = 2_000L)
        assertFalse("单帧静止不应冻结", out1.frozen)
        assertEquals(step1, out1.latDeg, 1e-9)

        // 下一帧恢复正常速度，继续走
        val step2 = lat + dLat(4.2)
        val out2 = s.push(step2, lon, 100.0, speedMps = 1.4, nowMillis = 4_000L)
        assertFalse(out2.frozen)
        assertEquals(step2, out2.latDeg, 1e-9)
    }

    @Test
    fun `连续两帧静止才冻结`() {
        val s = PositionStabilizer()
        s.push(lat, lon, 100.0, speedMps = 1.4, nowMillis = 0L)
        // 第 1 帧判静止（streak=1）→ 还不冻结
        val first = s.push(lat + dLat(0.3), lon, 100.0, speedMps = 0.0, nowMillis = 2_000L)
        assertFalse(first.frozen)
        val anchor = first.latDeg
        // 第 2 帧仍静止（streak=2）→ 冻结在上一帧输出位置
        val second = s.push(lat + dLat(3.0), lon, 100.0, speedMps = 0.0, nowMillis = 4_000L)
        assertTrue(second.frozen)
        assertEquals(anchor, second.latDeg, 1e-12)
    }

    @Test
    fun `reset之后重新从首帧开始`() {
        val s = PositionStabilizer()
        s.push(lat, lon, 100.0, speedMps = 0.0, nowMillis = 0L)
        s.reset()
        val out = s.push(lat + dLat(10.0), lon, 200.0, speedMps = 0.0, nowMillis = 5_000L)
        assertEquals(lat + dLat(10.0), out.latDeg, 1e-12)
        assertEquals(200.0, out.altM, 1e-9)
    }
}
