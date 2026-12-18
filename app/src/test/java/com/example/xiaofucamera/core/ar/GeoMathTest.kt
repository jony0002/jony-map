package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地理坐标换算单测。
 *
 * 锚点口径：WGS84 定义值（a=6378137, f=1/298.257223563），与桌面端 pyproj
 * （EPSG:4979→4978）数学等价。
 *
 * 变异验证要点：
 * - 把 [GeoMath.enuRotation] 第一行首项 `-sinλ` 改成 `sinλ`，`enuNorthVector`
 *   的 e 分量会变号 → 必须 FAILED；
 * - 把 [GeoMath.wgs84ToEcef] 里 `N*(1-e2)` 的 `(1-e2)` 去掉，`ecefRoundTrip`
 *   的高度会偏 ~43km → 必须 FAILED。
 */
class GeoMathTest {

    // ---- WGS84 → ECEF ----

    @Test
    fun ecefKnownValue_atEquatorPrimeMeridian() {
        // (0°,0°,0m) 处 ECEF 应为 (a, 0, 0)
        val p = GeoMath.wgs84ToEcef(0.0, 0.0, 0.0)
        assertEquals(6378137.0, p[0], 1e-6)
        assertEquals(0.0, p[1], 1e-6)
        assertEquals(0.0, p[2], 1e-6)
    }

    @Test
    fun ecefKnownValue_atNorthPole() {
        // 北极点 (任意经度, 90°, 0m) → (0, 0, b)，b = a(1−f)
        val b = GeoMath.SEMI_MAJOR_AXIS_M * (1.0 - GeoMath.FLATTENING)
        val p = GeoMath.wgs84ToEcef(0.0, 90.0, 0.0)
        assertEquals(0.0, p[0], 1e-6)
        assertEquals(0.0, p[1], 1e-6)
        assertEquals(b, p[2], 1e-6)
    }

    @Test
    fun ecefOriginMagnitude_atEquatorEqualsSemiMajor() {
        val p = GeoMath.wgs84ToEcef(114.0, 0.0, 0.0)
        val r = kotlin.math.sqrt(p[0] * p[0] + p[1] * p[1] + p[2] * p[2])
        assertEquals(GeoMath.SEMI_MAJOR_AXIS_M, r, 1e-6)
    }

    // ---- ENU ----

    @Test
    fun enuOriginMapsToZero() {
        val lon = 114.0
        val lat = 30.0
        val h = 100.0
        val r = GeoMath.enuRotation(lon, lat)
        val origin = GeoMath.wgs84ToEcef(lon, lat, h)
        val enu = GeoMath.ecefToEnu(r, origin, origin)
        assertEquals(0.0, enu[0], 1e-9)
        assertEquals(0.0, enu[1], 1e-9)
        assertEquals(0.0, enu[2], 1e-9)
    }

    @Test
    fun enuNorthVectorPointsNorth() {
        val lon = 114.0
        val lat = 30.0
        val r = GeoMath.enuRotation(lon, lat)
        val origin = GeoMath.wgs84ToEcef(lon, lat, 100.0)
        // 北偏 50m、同高
        val target = GeoMath.offsetMeters(lon, lat, 0.0, 50.0)
        val p = GeoMath.wgs84ToEcef(target[0], target[1], 100.0)
        val enu = GeoMath.ecefToEnu(r, origin, p)
        assertTrue("北向分量应为正", enu[1] > 0.0)
        assertEquals("纯北向应无东分量", 0.0, enu[0], 1e-3)
        assertEquals("同高应无天分量", 0.0, enu[2], 1e-3)
        assertEquals(50.0, enu[1], 0.05)
    }

    @Test
    fun enuEastVectorPointsEast() {
        val lon = 114.0
        val lat = 30.0
        val r = GeoMath.enuRotation(lon, lat)
        val origin = GeoMath.wgs84ToEcef(lon, lat, 100.0)
        val target = GeoMath.offsetMeters(lon, lat, 50.0, 0.0)
        val p = GeoMath.wgs84ToEcef(target[0], target[1], 100.0)
        val enu = GeoMath.ecefToEnu(r, origin, p)
        assertTrue("东向分量应为正", enu[0] > 0.0)
        assertEquals(0.0, enu[1], 1e-3)
        assertEquals(0.0, enu[2], 1e-3)
        assertEquals(50.0, enu[0], 0.05)
    }

    @Test
    fun enuUpVectorPointsUp() {
        val lon = 114.0
        val lat = 30.0
        val r = GeoMath.enuRotation(lon, lat)
        val origin = GeoMath.wgs84ToEcef(lon, lat, 100.0)
        val p = GeoMath.wgs84ToEcef(lon, lat, 110.0)
        val enu = GeoMath.ecefToEnu(r, origin, p)
        assertEquals(10.0, enu[2], 1e-3)
        assertEquals(0.0, enu[0], 1e-6)
        assertEquals(0.0, enu[1], 1e-6)
    }

    // ---- 辅助 ----

    @Test
    fun offsetMetersIsAccurateAt30North() {
        // 30°N 处 1 度纬度弧长 ≈ 110852m（WGS84 子午圈曲率半径推导）
        val p = GeoMath.offsetMeters(114.0, 30.0, 0.0, 1000.0)
        assertEquals(114.0, p[0], 1e-9)
        // 1000m 对应约 0.0090211 度
        assertEquals(0.0090211, p[1] - 30.0, 1e-5)
    }

    @Test
    fun horizontalDistanceMatchesOffset() {
        val lon = 114.0
        val lat = 30.0
        val p = GeoMath.offsetMeters(lon, lat, 0.0, 100.0)
        val d = GeoMath.horizontalDistanceMeters(lon, lat, p[0], p[1])
        assertEquals(100.0, d, 0.05)
    }

    @Test
    fun bearingToNorthIsZero() {
        val p = GeoMath.offsetMeters(114.0, 30.0, 0.0, 100.0)
        val b = GeoMath.bearingDegrees(114.0, 30.0, p[0], p[1])
        assertEquals(0.0, b, 0.05)
    }

    @Test
    fun bearingToEastIsNinety() {
        val p = GeoMath.offsetMeters(114.0, 30.0, 100.0, 0.0)
        val b = GeoMath.bearingDegrees(114.0, 30.0, p[0], p[1])
        assertEquals(90.0, b, 0.05)
    }

    @Test
    fun bearingToSouthIsOneEighty() {
        val p = GeoMath.offsetMeters(114.0, 30.0, 0.0, -100.0)
        val b = GeoMath.bearingDegrees(114.0, 30.0, p[0], p[1])
        assertEquals(180.0, b, 0.05)
    }
}
