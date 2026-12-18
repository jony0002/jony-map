package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 手动锚点（任务 7 / 7.3）。
 *
 * 关键不变量：
 * 1. **偏差向量 = −平移量**（v0.2.8 的 `shift_*` 列语义不许改，只换算不翻列）；
 * 2. **>100m / >30min 失效**（换位置或隔久了，旧偏差不再可信）；
 * 3. 无定位时只判过期、不判距离（不能因为没定位就把锚点判死）。
 */
class ArAnchorTest {

    private val lon0 = 121.0
    private val lat0 = 31.0
    private val now = 1_700_000_000_000L

    private fun anchor(
        biasEast: Double = -1.5,
        biasNorth: Double = 0.0,
        savedAt: Long = now
    ) = ArAnchor(lon0, lat0, biasEast, biasNorth, 2.3, savedAt)

    // ---------------------------------------------------------------- 偏差换算

    @Test
    fun `偏差向量是平移量的负值`() {
        val cal = ArCalibrationOffset(headingDeg = 2.3, shiftEastM = 1.5, shiftNorthM = -0.4)
        val a = ArAnchorPolicy.fromCalibration(cal, lon0, lat0, now)
        assertEquals(-1.5, a.biasEastM, 1e-9)
        assertEquals(0.4, a.biasNorthM, 1e-9)
        assertEquals(2.3, a.headingDeg, 1e-9)
    }

    @Test
    fun `锚点写回偏移是原值`() {
        val cal = ArCalibrationOffset(headingDeg = -1.2, shiftEastM = -0.8, shiftNorthM = 2.1)
        val back = ArAnchorPolicy.toShift(ArAnchorPolicy.fromCalibration(cal, lon0, lat0, now))
        assertEquals(-1.2, back.headingDeg, 1e-9)
        assertEquals(-0.8, back.shiftEastM, 1e-9)
        assertEquals(2.1, back.shiftNorthM, 1e-9)
    }

    @Test
    fun `模长与零偏差判定`() {
        val a = anchor(biasEast = -3.0, biasNorth = 4.0)
        assertEquals(5.0, a.biasMagnitudeM, 1e-9)
        assertTrue(ArAnchorPolicy.isZeroBias(anchor(biasEast = 0.01, biasNorth = -0.02)))
        assertFalse(ArAnchorPolicy.isZeroBias(a))
    }

    // ---------------------------------------------------------------- 新鲜度

    @Test
    fun `没有锚点是 NONE 且不提示`() {
        val f = ArAnchorPolicy.evaluate(null, now, lon0, lat0)
        assertEquals(AnchorFreshness.NONE, f)
        assertFalse(f.needsRealign)
    }

    @Test
    fun `刚存下的锚点有效`() {
        assertEquals(
            AnchorFreshness.OK,
            ArAnchorPolicy.evaluate(anchor(), now + 60_000L, lon0, lat0)
        )
    }

    @Test
    fun `超过三十分钟过期`() {
        val f = ArAnchorPolicy.evaluate(
            anchor(),
            now + ArAnchorPolicy.DEFAULT_MAX_AGE_MILLIS + 1,
            lon0,
            lat0
        )
        assertEquals(AnchorFreshness.EXPIRED, f)
        assertTrue(f.needsRealign)
    }

    @Test
    fun `离开超过一百米失效`() {
        val far = GeoMath.offsetMeters(lon0, lat0, 150.0, 0.0)
        val f = ArAnchorPolicy.evaluate(anchor(), now, far[0], far[1])
        assertEquals(AnchorFreshness.TOO_FAR, f)
        assertTrue(f.needsRealign)
    }

    @Test
    fun `一百米以内仍有效`() {
        val near = GeoMath.offsetMeters(lon0, lat0, 90.0, 0.0)
        assertEquals(AnchorFreshness.OK, ArAnchorPolicy.evaluate(anchor(), now, near[0], near[1]))
    }

    @Test
    fun `无定位时只判过期不判距离`() {
        // 没定位不该把锚点判死：现场刚进 AR 页时定位常常还没回来
        assertEquals(
            AnchorFreshness.OK,
            ArAnchorPolicy.evaluate(anchor(), now + 1000L, Double.NaN, Double.NaN)
        )
    }

    @Test
    fun `距离在无锚点时是 NaN`() {
        assertTrue(ArAnchorPolicy.distanceM(null, lon0, lat0).isNaN())
        assertTrue(ArAnchorPolicy.distanceM(anchor(), Double.NaN, lat0).isNaN())
        val p = GeoMath.offsetMeters(lon0, lat0, 40.0, 0.0)
        assertEquals(40.0, ArAnchorPolicy.distanceM(anchor(), p[0], p[1]), 0.3)
    }

    @Test
    fun `门槛可配`() {
        val far = GeoMath.offsetMeters(lon0, lat0, 150.0, 0.0)
        // 放宽到 200m → 有效
        assertEquals(
            AnchorFreshness.OK,
            ArAnchorPolicy.evaluate(anchor(), now, far[0], far[1], maxDistanceM = 200.0)
        )
        // 有效期设 0 → 不判过期（只判距离）
        assertEquals(
            AnchorFreshness.OK,
            ArAnchorPolicy.evaluate(anchor(), now + 999_999L, lon0, lat0, maxAgeMillis = 0)
        )
    }

    @Test
    fun `日志带偏差与时间`() {
        val text = anchor().logText()
        assertTrue(text, text.contains("偏差=东-1.5m"))
        assertTrue(text, text.contains("模长=1.5m"))
    }
}
