package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「画 8 字」预热判据的单测。
 *
 * 口径：判据必须是**可证伪的**——每条拒绝原因都要能构造出"只坏这一项"的样本，
 * 否则现场出现该原因时无法判断是判据坏了还是用户真的没画。
 */
class MagnetometerWarmupTest {

    // ------------------------------------------------------------ 基础拒绝路径

    @Test
    fun `一帧都没有时判无样本`() {
        val w = MagnetometerWarmup()
        val e = w.evaluate(nowMillis = 0L)
        assertEquals(WarmupReason.NO_SAMPLE, e.reason)
        assertFalse(e.converged)
        assertEquals(0, e.windowSamples)
    }

    @Test
    fun `帧数不足时判样本不够`() {
        val w = MagnetometerWarmup()
        feedFigureEight(w, frames = 20, magnitude = 45.0, accuracy = MagnetometerWarmup.ACCURACY_HIGH)
        val e = w.evaluate(nowMillis = 20_000L)
        assertEquals(WarmupReason.TOO_FEW_SAMPLES, e.reason)
        assertEquals(20, e.windowSamples)
        assertEquals(MagnetometerWarmup.MIN_SAMPLES, e.minSamples)
    }

    @Test
    fun `模长随朝向起伏过大时判磁场不稳`() {
        val w = MagnetometerWarmup()
        // 覆盖够、精度够，只有模长在 35~55µT 之间来回摆 = 软铁干扰未消
        feedFigureEight(
            w,
            frames = 120,
            magnitude = 45.0,
            accuracy = MagnetometerWarmup.ACCURACY_HIGH,
            magnitudeSwing = 10.0
        )
        val e = w.evaluate(nowMillis = 30_000L)
        assertEquals(WarmupReason.FIELD_UNSTABLE, e.reason)
        assertTrue("σ 应超过阈值", e.magnitudeStdMicroTesla > e.magnitudeStdMaxMicroTesla)
        assertTrue("覆盖本身是够的（证明只坏了模长这一项）", e.headingSpanDeg >= e.requiredSpanDeg)
    }

    @Test
    fun `只举着轻微晃动时判朝向覆盖不足`() {
        val w = MagnetometerWarmup()
        // 模长极稳、精度已 HIGH，但方位角只在 100°±3° 内抖 = 没真画 8 字
        repeat(120) { i ->
            w.addSample(
                magnitudeMicroTesla = 45.0,
                azimuthDeg = 100.0 + (i % 7) - 3.0,
                sensorAccuracy = MagnetometerWarmup.ACCURACY_HIGH,
                timeMillis = i * 100L
            )
        }
        val e = w.evaluate(nowMillis = 12_000L)
        assertEquals(WarmupReason.HEADING_NOT_COVERED, e.reason)
        assertTrue(e.headingSpanDeg < e.requiredSpanDeg)
    }

    @Test
    fun `平台档位未到 HIGH 时判精度不足`() {
        val w = MagnetometerWarmup()
        // 模长稳、覆盖足，只有档位是 MEDIUM(2)
        feedFigureEight(w, frames = 120, magnitude = 45.0, accuracy = 2)
        val e = w.evaluate(nowMillis = 30_000L)
        assertEquals(WarmupReason.ACCURACY_LOW, e.reason)
        assertEquals(2, e.accuracy)
    }

    @Test
    fun `档位未知（哨兵 -1）也判精度不足而不是当成已标定`() {
        val w = MagnetometerWarmup()
        feedFigureEight(w, frames = 120, magnitude = 45.0, accuracy = MagnetometerWarmup.ACCURACY_UNKNOWN)
        val e = w.evaluate(nowMillis = 30_000L)
        assertEquals(WarmupReason.ACCURACY_LOW, e.reason)
        assertEquals(-1, e.accuracy)
    }

    // ------------------------------------------------------------ 收敛路径

    @Test
    fun `三条判据全满足时收敛并记下收敛时刻`() {
        val w = MagnetometerWarmup()
        feedFigureEight(w, frames = 120, magnitude = 45.0, accuracy = MagnetometerWarmup.ACCURACY_HIGH)
        val e = w.evaluate(nowMillis = 30_000L)
        assertTrue("应收敛：${e.logText()}", e.converged)
        assertNull(e.reason)
        assertEquals(30_000L, e.convergedAtMillis)
        assertEquals(120, e.totalSamples)
        assertTrue(e.headingSpanDeg >= e.requiredSpanDeg)
        assertTrue(e.magnitudeStdMicroTesla <= e.magnitudeStdMaxMicroTesla)
    }

    @Test
    fun `收敛后继续喂帧不改变首次收敛时刻`() {
        val w = MagnetometerWarmup()
        feedFigureEight(w, frames = 120, magnitude = 45.0, accuracy = MagnetometerWarmup.ACCURACY_HIGH)
        w.evaluate(nowMillis = 30_000L)
        feedFigureEight(
            w, frames = 60, magnitude = 45.0,
            accuracy = MagnetometerWarmup.ACCURACY_HIGH,
            timeOffsetMillis = 30_000L + 60 * 100L
        )
        val e = w.evaluate(nowMillis = 40_000L)
        assertTrue(e.converged)
        assertEquals("首次收敛时刻不应被后续帧覆盖", 30_000L, e.convergedAtMillis)
    }

    @Test
    fun `先不稳后稳定时可以从未收敛转为收敛`() {
        val w = MagnetometerWarmup()
        feedFigureEight(w, frames = 100, magnitude = 45.0, accuracy = 2)
        assertEquals(WarmupReason.ACCURACY_LOW, w.evaluate(nowMillis = 20_000L).reason)
        // 档位升到 HIGH 后同一批样本应当立刻放行（不需要重画）
        feedFigureEight(
            w, frames = 100, magnitude = 45.0,
            accuracy = MagnetometerWarmup.ACCURACY_HIGH,
            timeOffsetMillis = 20_000L
        )
        val e = w.evaluate(nowMillis = 40_000L)
        assertTrue("档位升上来就该收敛：${e.logText()}", e.converged)
    }

    // ------------------------------------------------------------ 窗口与脏数据

    @Test
    fun `超出窗口的旧帧不参与判据`() {
        val w = MagnetometerWarmup()
        // 先喂一批很差的旧帧（模长乱跳）
        feedFigureEight(
            w, frames = 60, magnitude = 45.0,
            accuracy = MagnetometerWarmup.ACCURACY_HIGH, magnitudeSwing = 20.0
        )
        // 隔了远超过窗口的时长后，再喂一批干净帧
        feedFigureEight(
            w, frames = 120, magnitude = 45.0,
            accuracy = MagnetometerWarmup.ACCURACY_HIGH,
            timeOffsetMillis = 200_000L
        )
        val e = w.evaluate(nowMillis = 210_000L)
        assertTrue("旧帧应被窗口淘汰：${e.logText()}", e.converged)
        assertEquals("窗口内只该剩新帧", 120, e.windowSamples)
        assertEquals("累计帧数包含已淘汰的", 180, e.totalSamples)
    }

    @Test
    fun `非有限或非正的模长帧被丢弃且不计入累计帧`() {
        val w = MagnetometerWarmup()
        w.addSample(Double.NaN, 10.0, MagnetometerWarmup.ACCURACY_HIGH, 0L)
        w.addSample(0.0, 10.0, MagnetometerWarmup.ACCURACY_HIGH, 100L)
        w.addSample(-5.0, 10.0, MagnetometerWarmup.ACCURACY_HIGH, 200L)
        w.addSample(Double.POSITIVE_INFINITY, 10.0, MagnetometerWarmup.ACCURACY_HIGH, 300L)
        assertEquals(0, w.totalSamples)
        assertEquals(WarmupReason.NO_SAMPLE, w.evaluate(1000L).reason)
    }

    @Test
    fun `reset 清空全部状态`() {
        val w = MagnetometerWarmup()
        feedFigureEight(w, frames = 120, magnitude = 45.0, accuracy = MagnetometerWarmup.ACCURACY_HIGH)
        assertTrue(w.evaluate(30_000L).converged)
        w.reset()
        assertEquals(0, w.totalSamples)
        assertEquals(MagnetometerWarmup.ACCURACY_UNKNOWN, w.accuracy)
        assertNull(w.convergedAtMillis)
        assertEquals(WarmupReason.NO_SAMPLE, w.evaluate(0L).reason)
    }

    // ------------------------------------------------------------ 圆周覆盖算法

    @Test
    fun `圆周覆盖按最大缺口回推而不是按极差`() {
        // 只扫了 350°~360° 与 0°~10° 这一小段：极差算 350°，真实覆盖 20°
        assertEquals(20.0, MagnetometerWarmup.circularSpanDeg(listOf(350.0, 355.0, 0.0, 5.0, 10.0)), 1e-9)
        // 四个正交方向：包住它们的最小弧是 270°（不是 360——360 需要连续覆盖整圈）。
        // 期待 360 是我第一版的错误期望，被这条用例当场抓出来。
        assertEquals(270.0, MagnetometerWarmup.circularSpanDeg(listOf(0.0, 90.0, 180.0, 270.0)), 1e-9)
        // 密集覆盖整圈（每 10° 一点）：最大缺口 = 10°，覆盖 350°
        val dense = (0 until 36).map { it * 10.0 }
        assertEquals(350.0, MagnetometerWarmup.circularSpanDeg(dense), 1e-9)
        // 单个值没有覆盖可言
        assertEquals(0.0, MagnetometerWarmup.circularSpanDeg(listOf(42.0)), 1e-9)
    }

    @Test
    fun `方位角归一到零到三百六十`() {
        assertEquals(10.0, MagnetometerWarmup.aziNormalize(370.0), 1e-9)
        assertEquals(350.0, MagnetometerWarmup.aziNormalize(-10.0), 1e-9)
        assertEquals(0.0, MagnetometerWarmup.aziNormalize(-360.0), 1e-9)
    }

    @Test
    fun `日志文本把四项判据数字都带出来`() {
        val w = MagnetometerWarmup()
        feedFigureEight(w, frames = 120, magnitude = 45.0, accuracy = MagnetometerWarmup.ACCURACY_HIGH)
        val text = w.evaluate(30_000L).logText()
        assertTrue("缺模长：$text", text.contains("µT"))
        assertTrue("缺σ：$text", text.contains("σ="))
        assertTrue("缺覆盖：$text", text.contains("覆盖="))
        assertTrue("缺档位：$text", text.contains("档位=3"))
        assertTrue("缺帧数：$text", text.contains("窗口帧="))
    }

    // ------------------------------------------------------------ 合成样本

    /**
     * 造一条"画 8 字"的样本序列：方位角走完整圈（满足覆盖），模长按 [magnitudeSwing] 起伏。
     *
     * 用确定性正弦而不是随机数：测试必须可复现，随机噪声会让边界用例偶发红。
     *
     * @param magnitudeSwing 模长起伏幅度（µT，峰峰值的一半）
     * @param timeOffsetMillis 时刻偏移（接在上一段后面时用，避免时间倒流）
     */
    private fun feedFigureEight(
        w: MagnetometerWarmup,
        frames: Int,
        magnitude: Double,
        accuracy: Int,
        magnitudeSwing: Double = 0.5,
        timeOffsetMillis: Long = 0L,
        intervalMillis: Long = 100L
    ) {
        for (i in 0 until frames) {
            // 每 4 帧转 10°：120 帧 = 300°，覆盖判据稳过；8 字真实场景更快，这里只求确定性
            val azimuth = (i * 10.0 / 2.0) % 360.0
            val mag = magnitude + magnitudeSwing * Math.sin(i * 0.7)
            w.addSample(
                magnitudeMicroTesla = mag,
                azimuthDeg = azimuth,
                sensorAccuracy = accuracy,
                timeMillis = timeOffsetMillis + i * intervalMillis
            )
        }
    }
}
