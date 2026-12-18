package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.8.5 记录制（R40 + 12-17 修正口径）的底线门与写入窗口测试。
 *
 * 用户口径原话："保留自报 acc≤5m 作为单点可设硬上限，窗口中位数≤5m；
 * 离散/解龄/速度不再阻断；跳变剔除保留；屏显与日志同源低精度标识；绝对精度等 RTK。"
 * 12-17 首趟证据 `tem/d92/field4_1217/`：门放行 8 次、采集段作废门作废 7 次、0 次写入。
 */
class OriginRecordModeTest {

    /** 硬上限 = 自报 acc ≤5m（与质量门 MAX_ACCURACY_M 同值；§3.4 关系钉）。 */
    @Test
    fun `硬上限就是5米_与质量门同值`() {
        assertEquals(
            "记录制上限必须与 R7 质量门精度线同值（消历史双常量）",
            OriginQualityGate.MAX_ACCURACY_M,
            ArOriginGate.RECORD_MAX_ACCURACY_M,
            0.0
        )
        assertEquals(null, ArOriginGate.recordRejection(5.0))
        assertEquals(OriginRejection.ACCURACY, ArOriginGate.recordRejection(5.1))
        assertEquals(OriginRejection.ACCURACY, ArOriginGate.recordRejection(0.0))
        assertEquals(OriginRejection.ACCURACY, ArOriginGate.recordRejection(Double.NaN))
    }

    /**
     * 0.8.11（R47）口径修正：短间隔波动（解龄 `AGE_UNKNOWN`/≤30s、速度）不阻断；
     * 但「定位源关闭 / 无新解 / 解龄 >30s」属陈旧解，按缓存解红线拒写
     * （见 `StaleFixOriginGateTest`）。这里保留默认入参不阻断的兼容钉。
     */
    @Test
    fun `默认未知解龄与速度不阻断_陈旧解另见硬门测试`() {
        // 速度不是 recordRejection 入参（编译期钉死）；解龄默认 AGE_UNKNOWN 不参与判定。
        assertEquals(null, ArOriginGate.recordRejection(4.9))
        assertEquals(null, ArOriginGate.recordRejection(4.9, fixAgeMillis = 30_000L))
        assertEquals(OriginRejection.FIX_TOO_OLD, ArOriginGate.recordRejection(4.9, fixAgeMillis = 30_001L))
    }

    /** 写入窗口：跳变剔除——距锚 >5m 的历史解不进中位数。 */
    @Test
    fun `跳变剔除_大于五米不进中位数`() {
        val w = OriginRecordWindow()
        val base = OriginRecordWindow.Sample(114.0, 29.0, 50.0, 4.9, 1_000L)
        val drift = OriginRecordWindow.Sample(114.0, 29.0 + 0.00005, 50.0, 4.9, 3_000L) // ≈5.6m 北
        val near = OriginRecordWindow.Sample(114.0 + 0.00001, 29.0, 50.5, 4.7, 4_000L)  // ≈0.95m 东
        w.onFix(base); w.onFix(drift); w.onFix(near)
        val anchor = OriginRecordWindow.Sample(114.0, 29.0, 50.0, 4.9, 5_000L)
        w.onFix(anchor)
        val kept = w.keptSamples(anchor)
        // drift ≈5.6m 被剔除；base/near/anchor 留下（near≈0.95m）
        assertEquals(3, kept.size)
        assertEquals(114.0, w.median(kept.map { it.lonDeg }), 1e-12)
        // 中位数纬度 = (29.0 + 29.0)/2 → 29.0（drift 的 29.00005 不在内）
        assertEquals(29.0, w.median(kept.map { it.latDeg }), 1e-12)
    }

    /** 窗口老化：10s 之前的解不参与（trim）。 */
    @Test
    fun `窗口只留最近十秒`() {
        val w = OriginRecordWindow()
        w.onFix(OriginRecordWindow.Sample(114.0, 29.0, 50.0, 4.9, 0L))
        val anchor = OriginRecordWindow.Sample(114.0, 29.0, 50.0, 4.9, 11_000L)
        w.onFix(anchor)
        assertEquals(1, w.keptSamples(anchor).size)
    }

    /** 点即设：窗口空时最少含锚点 1 帧。 */
    @Test
    fun `最少一帧可写`() {
        val w = OriginRecordWindow()
        val anchor = OriginRecordWindow.Sample(114.0, 29.0, 50.0, 4.9, 1_000L)
        w.onFix(anchor)
        assertEquals(1, w.keptSamples(anchor).size)
    }

    /** 按钮策略：记录制下恒可点，blockReason 恒空（质量门结论只作观察数据）。 */
    @Test
    fun `按钮恒可点`() {
        val bad = OriginQuality(
            allowed = false, blockKind = "SPREAD", blockReason = "坐标散 7.3m（需 ≤4.0）",
            qualifiedFixes = 5, spreadM = 7.3, accuracyM = 4.9, fixAgeMillis = 950L
        )
        assertTrue(OriginEditPolicy.chipEnabled(bad))
        assertEquals("", OriginEditPolicy.blockReason(bad, bypassed = false))
    }
}
