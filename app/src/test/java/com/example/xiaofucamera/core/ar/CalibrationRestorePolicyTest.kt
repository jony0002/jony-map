package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 场地作用域 / 失效条件（任务 1）。
 *
 * 现场实证是这几条断言的来源：同一台设备原处 +1.5°、钢桥上 +13.5° →
 * 持久化的值**主要是环境属性**，所以四道门槛一条都不能省。
 */
class CalibrationRestorePolicyTest {

    private val baseLat = 31.2345
    private val baseLon = 121.5678
    private val now = 1_800_000_000_000L

    private fun evaluate(
        value: Double = 13.5,
        savedAt: Long = now - 60_000L,
        savedLat: Double = baseLat,
        savedLon: Double = baseLon,
        grade: Int = 3,
        currentLat: Double = baseLat,
        currentLon: Double = baseLon
    ) = CalibrationRestorePolicy.evaluate(
        savedHeadingDeg = value,
        savedAtMillis = savedAt,
        savedLatDeg = savedLat,
        savedLonDeg = savedLon,
        savedGrade = grade,
        nowMillis = now,
        currentLatDeg = currentLat,
        currentLonDeg = currentLon
    )

    @Test
    fun `从没存过——不预填也不生效`() {
        val d = evaluate(value = 0.0)
        assertEquals(RestoreReason.NONE, d.reason)
        assertFalse(d.autoApply)
        assertEquals(0.0, d.prefillDeg, 1e-9)
    }

    @Test
    fun `四道门槛全过——自动生效`() {
        val d = evaluate()
        assertTrue(d.autoApply)
        assertEquals(RestoreReason.AUTO, d.reason)
        assertEquals(13.5, d.prefillDeg, 1e-9)
    }

    @Test
    fun `隔夜再用——过期，只预填`() {
        val d = evaluate(savedAt = now - CalibrationRestorePolicy.MAX_AGE_MILLIS - 1_000L)
        assertFalse(d.autoApply)
        assertEquals(RestoreReason.EXPIRED, d.reason)
        // 预填值必须仍在：用户可能就想沿用
        assertEquals(13.5, d.prefillDeg, 1e-9)
    }

    @Test
    fun `换了场地（超过200m）——只预填`() {
        // 天津方向约 300m：纬度加 0.0027° ≈ 300m
        val d = evaluate(currentLat = baseLat + 0.0027)
        assertFalse(d.autoApply)
        assertEquals(RestoreReason.MOVED, d.reason)
        assertTrue((d.distanceM ?: 0.0) > CalibrationRestorePolicy.MAX_DISTANCE_M)
    }

    @Test
    fun `同一场地内走动（小于200m）——仍自动生效`() {
        val d = evaluate(currentLat = baseLat + 0.0005) // ≈ 55m
        assertTrue(d.autoApply)
        assertEquals(RestoreReason.AUTO, d.reason)
    }

    @Test
    fun `磁档位低——只预填（当时的数不可信）`() {
        val d = evaluate(grade = 1)
        assertFalse(d.autoApply)
        assertEquals(RestoreReason.LOW_GRADE, d.reason)
    }

    @Test
    fun `档位未知(-1)——不阻断（不能拿没告诉我当作不可靠）`() {
        val d = evaluate(grade = -1)
        assertTrue(d.autoApply)
    }

    @Test
    fun `当前没有定位——只预填，不猜同一场地`() {
        val d = evaluate(currentLat = Double.NaN, currentLon = Double.NaN)
        assertFalse(d.autoApply)
        assertEquals(RestoreReason.POSITION_UNKNOWN, d.reason)
        assertNull(d.distanceM)
    }

    @Test
    fun `存值时没有定位——按换了场地处理`() {
        val d = evaluate(savedLat = Double.NaN, savedLon = Double.NaN)
        assertFalse(d.autoApply)
        assertEquals(RestoreReason.MOVED, d.reason)
    }

    @Test
    fun `日志带上理由与距离——现场判读的唯一凭据`() {
        val text = evaluate(currentLat = baseLat + 0.0027).logText()
        assertTrue(text.contains("仅预填待确认"))
        assertTrue(text.contains("+13.5°"))
        assertTrue(text.contains("换了场地"))
        assertTrue(text.contains("相距"))
    }
}
