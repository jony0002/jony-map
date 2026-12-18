package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 海拔可信判据（core/GnssAltitude）。
 *
 * 背景：华为等机型 NETWORK（基站/Wi-Fi）fix 也 `hasAltitude()=true`，但值在 0 附近
 * 抖动（0.8 / -1.2 米），放行会写出伪高程——真机症状是「海拔总是 0 和 -1」。
 * 判据：只有 GPS provider 的 fix 才取海拔。
 *
 * 注意 `LocationManager.GPS_PROVIDER` 是编译期内联常量（"gps"），纯 JVM 可测。
 */
class GnssAltitudeTest {

    // ------------------------------------------------------------------
    // 用例 1：GPS fix 且 hasAltitude()=true → 取值（哪怕值很小，质量门槛在 Resolver）
    // ------------------------------------------------------------------
    @Test
    fun `gps fix with altitude returns value`() {
        assertEquals(105.3, GnssAltitude.extract("gps", hasAltitudeMeters = true, altitudeMeters = 105.3))
    }

    // ------------------------------------------------------------------
    // 用例 2：NETWORK fix（基站/Wi-Fi 定位）→ 一律不信，伪海拔 0.8 / -1.2 也不放行
    // ------------------------------------------------------------------
    @Test
    fun `network fix never trusted even with plausible pseudo altitude`() {
        assertNull(GnssAltitude.extract("network", hasAltitudeMeters = true, altitudeMeters = 0.8))
        assertNull(GnssAltitude.extract("network", hasAltitudeMeters = true, altitudeMeters = -1.2))
    }

    // ------------------------------------------------------------------
    // 用例 3：PASSIVE / fused / 未知 provider → 同样不信（转发来源不明）
    // ------------------------------------------------------------------
    @Test
    fun `passive and fused fix not trusted`() {
        assertNull(GnssAltitude.extract("passive", hasAltitudeMeters = true, altitudeMeters = 100.0))
        assertNull(GnssAltitude.extract("fused", hasAltitudeMeters = true, altitudeMeters = 100.0))
        assertNull(GnssAltitude.extract(null, hasAltitudeMeters = true, altitudeMeters = 100.0))
    }

    // ------------------------------------------------------------------
    // 用例 4：GPS fix 但 hasAltitude()=false → 无海拔（altitude 字段是无意义 0）
    // ------------------------------------------------------------------
    @Test
    fun `gps fix without altitude returns null`() {
        assertNull(GnssAltitude.extract("gps", hasAltitudeMeters = false, altitudeMeters = 0.0))
    }
}
