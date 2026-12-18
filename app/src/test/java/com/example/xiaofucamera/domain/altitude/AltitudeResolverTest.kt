package com.example.xiaofucamera.domain.altitude

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [AltitudeResolver] 的纯 JVM 单测。
 *
 * 这里钉住的是「卫星优先 → 气压计兜底 → 顺手校准」的三条分支与 0.5 米门槛。
 * 合并前这套判据在预览与成片各写了一遍，行为一致全靠人肉同步；现在只有这一份，
 * 改动时先在这里红一次，再去改调用方。
 */
class AltitudeResolverTest {

    @Test
    fun `仅卫星海拔时直接采用且顺带校准气压计`() {
        val result = AltitudeResolver.resolve(gnssAltitudeMeters = 123.4, barometricMeters = null)

        assertEquals(123.4, result.meters!!, 1e-9)
        assertFalse("卫星值是真实海拔，不能标成估算", result.estimated)
        assertEquals("拿到真海拔就要喂给气压计校准", 123.4, result.calibrateBarometerWith!!, 1e-9)
    }

    @Test
    fun `仅气压计时兜底且标记估算`() {
        val result = AltitudeResolver.resolve(gnssAltitudeMeters = null, barometricMeters = 201.7)

        assertEquals(201.7, result.meters!!, 1e-9)
        assertTrue("气压计估算是推算值，文案要写「海拔约」", result.estimated)
        assertNull("估算值不能反过来当校准基准，否则误差自我强化", result.calibrateBarometerWith)
    }

    @Test
    fun `双源都有时卫星优先而不是取平均`() {
        val result = AltitudeResolver.resolve(gnssAltitudeMeters = 123.4, barometricMeters = 180.0)

        assertEquals("卫星优先级最高，气压计只做兜底", 123.4, result.meters!!, 1e-9)
        assertFalse(result.estimated)
        assertEquals(123.4, result.calibrateBarometerWith!!, 1e-9)
    }

    @Test
    fun `双源皆缺时不产出海拔`() {
        val result = AltitudeResolver.resolve(gnssAltitudeMeters = null, barometricMeters = null)

        assertNull("两个来源都没有就不能编一个值出来", result.meters)
        assertFalse(result.estimated)
        assertNull(result.calibrateBarometerWith)
    }

    @Test
    fun `卫星海拔为 0 或接近 0 视为无效并回落气压计`() {
        // 华为等机型只有基站定位时会给出 hasAltitude()=true 但 0.0
        listOf(0.0, 0.4, -0.2).forEach { bogus ->
            val result = AltitudeResolver.resolve(gnssAltitudeMeters = bogus, barometricMeters = 88.0)
            assertEquals("无效卫星值 $bogus 必须被丢掉", 88.0, result.meters!!, 1e-9)
            assertTrue("$bogus 应判为无效，走气压计", result.estimated)
            assertNull("无效值不能拿去校准", result.calibrateBarometerWith)
        }
    }

    @Test
    fun `负海拔同样有效`() {
        // 死海、矿井等低于海平面的场景：门槛判的是绝对值，不是正数
        val result = AltitudeResolver.resolve(gnssAltitudeMeters = -12.3, barometricMeters = null)

        assertEquals(-12.3, result.meters!!, 1e-9)
        assertFalse(result.estimated)
        assertEquals(-12.3, result.calibrateBarometerWith!!, 1e-9)
    }

    // ------------------------------------------------------------------
    // 气压高度公式（QNH 兜底 + 校准相对推算）
    // ------------------------------------------------------------------

    @Test
    fun `标准大气基准下1013_25hPa对应海拔0`() {
        val h = AltitudeResolver.absoluteMeters(
            pressureHpa = 1013.25,
            seaLevelPressureHpa = AltitudeResolver.STANDARD_SEA_LEVEL_HPA
        )
        assertEquals(0.0, h, 0.01)
    }

    @Test
    fun `QNH修正消除天气带来的系统偏差`() {
        // 2026-10-26 通山：QNH 1023.4 hPa，比标准大气高 10.15 hPa ≈ 84 米。
        // 同一地面气压（1008.2 hPa），标准大气与 QNH 基准差出一个真实海拔量级——
        // 老行为（标准大气）会把 65 米的实地标成负数/接近 0，与手机指南针对不上。
        val standard = AltitudeResolver.absoluteMeters(1008.2, 1013.25)
        val withQnh = AltitudeResolver.absoluteMeters(1008.2, 1023.4)
        assertEquals(42.13, standard, 0.5)
        assertEquals(126.05, withQnh, 0.5)
        assertEquals("QNH 修正量应约等于 (QNH−标准)×8.4 米/百帕", 83.9, withQnh - standard, 1.0)
    }

    @Test
    fun `相对高度_气压下降为正且反向近似对称`() {
        // 从 1013.25 降到 1011.0 → 升高约 19 米；与海平面取什么值无关。
        // 注：幂函数形式上不严格反对称（反向差 ~8 毫米/19 米，可忽略），只断言近似对称。
        val up = AltitudeResolver.relativeMeters(pressureNowHpa = 1011.0, pressureRefHpa = 1013.25)
        val down = AltitudeResolver.relativeMeters(pressureNowHpa = 1013.25, pressureRefHpa = 1011.0)
        assertTrue(up > 0)
        assertTrue(down < 0)
        assertEquals(18.76, up, 0.5)
        assertEquals(-up, down, 0.05)
    }

    @Test
    fun `相对高度_同一气压时为0_校准漂移不产生假高度`() {
        assertEquals(
            0.0,
            AltitudeResolver.relativeMeters(pressureNowHpa = 1008.2, pressureRefHpa = 1008.2),
            1e-9
        )
    }
}
