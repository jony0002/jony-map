package com.example.xiaofucamera.core.geomag

import com.example.xiaofucamera.domain.model.DeviceOrientation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 真北换算：**已知坐标的磁偏角 → 修正量**必须逐个对上。
 *
 * 锚点来源：
 * - 北京（39.9°N, 116.4°E）WMM-2025 ≈ **7.5° 西偏** → `D = −7.5°`
 * - 广州（23.1°N, 113.3°E）≈ **2.8° 西偏** → `D = −2.8°`
 * - 东偏为正的样例用 +6.0°（东北部分地区量级），只用于验符号与过 360° 的回绕
 *
 * 这里断言的是**换算算术**；`D` 本身由 `GeomagneticField`（WMM 模型）在设备侧给出，
 * 无法在纯 JVM 单测里取值（Android 类在单测中是 stub）——所以本测试把 `D` 当输入常量，
 * 锁死「加还是减、加几次、越界怎么绕」。模型值的现场核对走 XC_Orientation 日志。
 */
class TrueNorthTest {

    /** WMM-2025 北京：7.5° 西偏。 */
    private val beijing = -7.5f

    /** WMM-2025 广州：约 2.8° 西偏。 */
    private val guangzhou = -2.8f

    // ---------- 已知坐标点：修正量必须等于磁偏角 ----------

    @Test
    fun beijing_magneticNorth_isTrueMinus75() {
        // 罗盘指向磁北（0°）→ 真北 352.5°：磁北在真北**偏西** 7.5°
        assertEquals(352.5f, TrueNorth.applyDeclination(0f, beijing), 1e-4f)
        // 罗盘指向磁东（90°）→ 真北 82.5°
        assertEquals(82.5f, TrueNorth.applyDeclination(90f, beijing), 1e-4f)
        // 罗盘 180° → 172.5°
        assertEquals(172.5f, TrueNorth.applyDeclination(180f, beijing), 1e-4f)
    }

    @Test
    fun guangzhou_smallerWestDeclination() {
        assertEquals(177.2f, TrueNorth.applyDeclination(180f, guangzhou), 1e-4f)
    }

    @Test
    fun correctionAmount_equalsDeclinationExactly() {
        // 不论文案怎么写，唯一可验收的性质：真北 − 磁北 ≡ D（mod 360）
        val cases = listOf(0f, 17f, 90f, 123.4f, 180f, 270f, 359.9f)
        val declinations = listOf(beijing, guangzhou, 0f, 6f, -3.25f)
        for (mag in cases) {
            for (d in declinations) {
                val delta = TrueNorth.normalize360(TrueNorth.applyDeclination(mag, d) - mag)
                val expected = TrueNorth.normalize360(d)
                assertEquals("mag=$mag d=$d", expected, delta, 1e-3f)
            }
        }
    }

    @Test
    fun westDeclination_rotatesDisplayCounterClockwise() {
        // 西偏必须让显示值**变小**（顺时针读数是增大的）：方向反了会把误差翻倍
        assertTrue(TrueNorth.applyDeclination(100f, beijing) < 100f)
        // 东偏则变大
        assertTrue(TrueNorth.applyDeclination(100f, 6f) > 100f)
    }

    // ---------- 回绕与异常输入 ----------

    @Test
    fun wraparound_negativeResultAdds360() {
        assertEquals(357.5f, TrueNorth.applyDeclination(5f, beijing), 1e-4f)
    }

    @Test
    fun wraparound_over360Subtracts360() {
        assertEquals(1.0f, TrueNorth.applyDeclination(355f, 6f), 1e-4f)
        assertEquals(3.5f, TrueNorth.applyDeclination(358f, 5.5f), 1e-4f)
    }

    @Test
    fun roundTrip_isIdentity() {
        for (mag in listOf(0f, 1f, 179.9f, 200f, 359f)) {
            val back = TrueNorth.applyDeclination(
                TrueNorth.applyDeclination(mag, beijing),
                -beijing
            )
            assertEquals(mag, back, 1e-3f)
        }
    }

    @Test
    fun normalize360_handlesNegativesAndNonFinite() {
        assertEquals(350f, TrueNorth.normalize360(-10f), 1e-4f)
        assertEquals(0f, TrueNorth.normalize360(360f), 1e-4f)
        assertEquals(359f, TrueNorth.normalize360(359f), 1e-4f)
        assertEquals(0f, TrueNorth.normalize360(Float.NaN), 0f)
        assertEquals(0f, TrueNorth.normalize360(Float.POSITIVE_INFINITY), 0f)
    }

    @Test
    fun nonFiniteDeclination_degradesToNoCorrection() {
        // 磁偏角拿不到（NaN）时不能污染显示：等价于"不修正"
        assertEquals(123.4f, TrueNorth.applyDeclination(123.4f, Float.NaN), 1e-3f)
        assertEquals(123.4f, TrueNorth.applyDeclination(123.4f, Float.POSITIVE_INFINITY), 1e-3f)
    }

    @Test
    fun plausibleDeclinationBounds() {
        assertTrue(TrueNorth.isPlausibleDeclination(0f))
        assertTrue(TrueNorth.isPlausibleDeclination(beijing))
        assertTrue(TrueNorth.isPlausibleDeclination(TrueNorth.PLAUSIBLE_LIMIT_DEG))
        assertFalse(TrueNorth.isPlausibleDeclination(TrueNorth.PLAUSIBLE_LIMIT_DEG + 0.1f))
        assertFalse(TrueNorth.isPlausibleDeclination(Float.NaN))
    }

    // ---------- 与 DeviceOrientation 的契约：存储口径不变、显示口径校正 ----------

    @Test
    fun deviceOrientation_keepsMagneticAzimuthForStorage() {
        val frame = DeviceOrientation(azimuth = 90f, declinationDeg = beijing, valid = true)
        // azimuth 必须**原样**等于磁北读数（EXIF/XMP 写的是它，改了就要迁移存量数据）
        assertEquals(90f, frame.azimuth, 0f)
        // 显示口径是真北
        assertEquals(82.5f, frame.trueAzimuth, 1e-4f)
    }

    @Test
    fun deviceOrientation_withoutDeclination_isBackwardCompatible() {
        // 还没拿到定位（declination 默认 0）时：显示值与改造前逐位一致，不会凭空偏移
        val frame = DeviceOrientation(azimuth = 90f, valid = true)
        assertEquals(0f, frame.declinationDeg, 0f)
        assertEquals(90f, frame.trueAzimuth, 0f)
    }

    @Test
    fun deviceOrientation_appliesDeclinationOnce() {
        // 防止"源头加了一次、消费端又加一次"双重修正：连续取两次值必须相同
        val frame = DeviceOrientation(azimuth = 10f, declinationDeg = beijing, valid = true)
        assertEquals(frame.trueAzimuth, frame.trueAzimuth, 0f)
        assertEquals(2.5f, frame.trueAzimuth, 1e-4f)
    }
}
