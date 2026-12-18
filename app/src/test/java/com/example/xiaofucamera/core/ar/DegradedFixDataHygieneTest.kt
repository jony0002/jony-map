package com.example.xiaofucamera.core.ar

import com.example.xiaofucamera.domain.location.FixSourcePolicy
import com.example.xiaofucamera.domain.model.GeoFix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.8.7 数据卫生 G2（R44）——降级帧不参与原点合格判定 / 状态行与 CSV 同源。
 *
 * 用户确认 1/B：degraded 帧只进 `_location` 供显示；状态行、CSV `loc_status`、
 * AR 位姿冻结同源；网络帧即使自报 acc≤5m 也不能设原点。
 */
class DegradedFixDataHygieneTest {

    private fun degradedFix(accM: Float = 4.0f) = GeoFix(
        latitude = 29.60534,
        longitude = 114.48494,
        accuracyMeters = accM,
        timeMillis = 1_000L,
        provider = "network",
        degraded = true
    )

    private fun gpsFix(accM: Float = 4.9f) = GeoFix(
        latitude = 29.60549,
        longitude = 114.48498,
        accuracyMeters = accM,
        timeMillis = 1_000L,
        provider = "gps",
        degraded = false
    )

    private fun readinessFor(
        hasOrigin: Boolean = false,
        hasFix: Boolean = true,
        degraded: Boolean = false,
        accM: Double = 30.0
    ): ArOriginReadiness {
        val rejection = ArOriginGate.recordRejection(accM, degraded = degraded)
        return ArOriginReadiness(
            hasFix = hasFix,
            hasOrigin = hasOrigin,
            rejection = rejection,
            locationDegraded = degraded,
            accuracyM = accM
        )
    }

    @Test
    fun `网络降级帧即使acc4米也拒收_不参与原点合格`() {
        // 0.8.12（拍板甲）：降级帧独立为 LOCATION_DEGRADED，⛔ 不再落成 ACCURACY
        assertEquals(OriginRejection.LOCATION_DEGRADED, ArOriginGate.recordRejection(4.0, degraded = true))
        val r = readinessFor(degraded = true, accM = 4.0)
        assertEquals(OriginRejection.LOCATION_DEGRADED, r.rejection)
        assertFalse(r.ready)
    }

    @Test
    fun `GPS正常帧4米9仍可记录_5米硬上限不变`() {
        assertNull(ArOriginGate.recordRejection(4.9, degraded = false))
        assertNull(ArOriginGate.recordRejection(5.0))
        assertEquals(OriginRejection.ACCURACY, ArOriginGate.recordRejection(5.01))
        assertEquals(OriginRejection.ACCURACY, ArOriginGate.recordRejection(Double.NaN))
    }

    @Test
    fun `降级状态行显式标network与冻结提示_不冒充正常`() {
        val r = readinessFor(degraded = true, accM = 30.0)
        val text = r.locationStatusText()
        assertEquals("定位:网络降级(network 30.0m) · AR 线已冻结", text)
        assertTrue(text.contains("降级"))
        assertTrue(text.contains("AR 线已冻结"))
        assertFalse(text.contains("正常"))
        // 原点段：未设 → 受阻（同源 rejection）
        assertEquals("原点:未设 · 受阻", r.originStatusText())
        // Snackbar 原因同源说"网络降级/AR线已冻结"，不说"精度超5m"
        val snack = r.rejectText()
        assertTrue("提示必须说网络降级：$snack", snack.contains("网络降级"))
        assertTrue("提示必须说网络解只供显示：$snack", snack.contains("网络解"))
        assertTrue("提示必须说 AR 线已冻结：$snack", snack.contains("AR 线已冻结"))
        assertFalse("不得把网络降级说成精度问题：$snack", snack.contains("精度超出"))
    }

    @Test
    fun `降级时已有原点仍显沿用且重设受阻_不回退hasOrigin`() {
        val r = readinessFor(hasOrigin = true, degraded = true, accM = 30.0)
        val text = r.originStatusText()
        assertTrue(text.contains("原点:沿用"))
        assertTrue(text.contains("重设受阻"))
        assertFalse(text.contains("可重设"))
    }

    @Test
    fun `无定位时仍显示尚无定位_不误报降级`() {
        val r = readinessFor(hasFix = false, degraded = false)
        assertEquals("定位:尚无定位", r.locationStatusText())
    }

    @Test
    fun `同一帧三方同源_状态行等于CSV的loc_status且note标degraded`() {
        val fix = degradedFix(accM = 30.0f)
        // 1) AR 位姿门：降级帧不参与合格判定（位姿冻结）
        assertFalse(FixSourcePolicy.qualifiesForGate(fix))
        // 2) 状态行（屏幕实际渲染来源）
        val r = readinessFor(degraded = FixSourcePolicy.isDegraded(fix), accM = fix.accuracyMeters.toDouble())
        val locText = r.locationStatusText()
        // 3) CSV：loc_status 用同一个字符串，note 加 degraded:network 标记
        val row = ArSyncCsv.row(
            ArSyncCsv.Sample(
                timeIso = "2026-12-17T11:05:29",
                locStatus = locText,
                originStatus = r.originStatusText(),
                note = "degraded:${fix.provider}"
            )
        )
        assertTrue("CSV loc_status 必须与屏显同源", row.endsWith(locText))
        assertTrue("CSV note 必须带 degraded 标记", row.contains("degraded:network"))
        assertEquals(33, ArSyncCsv.HEADER.size)
        assertEquals(33, row.split(",").size)
    }

    @Test
    fun `正常GPS帧状态行仍走正常分支_不误标降级`() {
        val fix = gpsFix(accM = 4.9f)
        assertTrue(FixSourcePolicy.qualifiesForGate(fix))
        val r = readinessFor(degraded = FixSourcePolicy.isDegraded(fix), accM = fix.accuracyMeters.toDouble())
        assertTrue(r.locationStatusText().startsWith("定位:正常"))
        assertFalse(r.locationStatusText().contains("冻结"))
        assertNull(r.rejection)
    }
}
