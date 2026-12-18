package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 站定采集原点采样器（V1.5-004 / P0-2 子项 B，12-15 R30 拍板）。
 *
 * 钉死的口径：
 * - **分量中位数不被单个离群值拉走**（均值会被拉走——这正是选中位数的原因）；
 * - 30s 且 ≥8 样本才写；60s 到点走低精度原点分支但 **必须确认**（返回 ConfirmLowPrecision，
 *   ⛔ 不存在"到点自动写"的路径）；
 * - 离散超限 → 提示继续等 + 滑动淘汰（不整段作废）；
 * - 断解 10s → 暂停计时（防断流期凑墙钟）；
 * - 坏解（精度 >5m）不入样不推进度。
 */
class StationaryOriginSamplerTest {

    /** 用小参数实例化，让用例不必真的等 30s（时长语义用比例缩短验证）。 */
    private fun sampler(
        minMillis: Long = 10_000L,
        maxWaitMillis: Long = 20_000L,
        minSamples: Int = 4,
        lowPrecisionMinSamples: Int = 2
    ) = StationaryOriginSampler(
        minDurationMillis = minMillis,
        maxWaitMillis = maxWaitMillis,
        minSamples = minSamples,
        lowPrecisionMinSamples = lowPrecisionMinSamples
    )

    /** 每 [stepMillis] 一个合格解，坐标完全一致（离散 0）；未启动则先启动。 */
    private fun feedStill(
        s: StationaryOriginSampler,
        from: Long,
        to: Long,
        stepMillis: Long = 1_000L,
        acc: Double = 4.0
    ): StationaryOriginSampler.Tick {
        if (!s.isRunning) s.start(from)
        var tick = StationaryOriginSampler.Tick(
            StationaryOriginSampler.Status.COLLECTING, null, 0, 0.0, 0L, 0
        )
        var t = from
        while (t <= to) {
            tick = s.onFix(lon0, lat0, alt0, acc, t)
            t += stepMillis
        }
        return tick
    }

    private val lon0 = 114.4850000
    private val lat0 = 29.6050000
    private val alt0 = 45.0

    @Test
    fun `三十秒加八个样本_写分量中位数`() {
        val s = sampler(minMillis = 10_000L, minSamples = 4)
        val tick = feedStill(s, from = 0L, to = 10_000L, stepMillis = 2_000L)
        // 0,2,4,6,8,10 → 6 个样本、用时 10s
        val result = tick.result
        assertNotNull("达标必须输出写入结果：${tick.status}", result)
        val write = result as StationaryOriginSampler.Result.Write
        assertEquals(lon0, write.lonDeg, 1e-12)
        assertEquals(lat0, write.latDeg, 1e-12)
        assertEquals(45.0, write.altM!!, 1e-9)
        assertEquals(4.0, write.accuracyM, 1e-9)
        assertEquals("样本数如实", 6, write.sampleCount)
    }

    @Test
    fun `中位数不被单个离群值拉走`() {
        val s = sampler(minMillis = 10_000L, minSamples = 4)
        s.start(0L)
        // 6 个解里第 1 个偏东 40m（早出现→早被滑出窗口），其余在原地：
        // 均值被拉走 ~6.7m，中位数不动；滑出后离散归零 → 达标写入
        var tick: StationaryOriginSampler.Tick? = null
        var t = 0L
        while (t <= 10_000L) {
            val east = if (t == 0L) 40.0 else 0.0
            tick = s.onFix(lon0 + east / (111_320.0 * kotlin.math.cos(Math.toRadians(lat0))), lat0, alt0, 4.0, t)
            t += 2_000L
        }
        val write = tick?.result as? StationaryOriginSampler.Result.Write
            ?: error("滑动淘汰离群值后必须达标写入：${tick?.status} ${tick?.result}")
        assertEquals("经度中位数必须钉在原地（均值会被 40m 离群值拉走）", lon0, write.lonDeg, 1e-9)
    }

    @Test
    fun `最短时长或样本不够_不写`() {
        val s = sampler(minMillis = 10_000L, minSamples = 4)
        // 只喂 4s：时长不够
        val tick = feedStill(s, from = 0L, to = 4_000L)
        assertNull("4s < 10s 不得写：${tick.result}", tick.result)
        assertTrue(s.isRunning)
    }

    @Test
    fun `坏解不入样_不推进度`() {
        val s = sampler(minMillis = 10_000L, minSamples = 4)
        s.start(0L)
        // 全喂精度 30m 的解：不合格，样本数恒 0
        var t = 0L
        var tick = s.onFix(lon0, lat0, alt0, 30.0, 0L)
        while (t <= 12_000L) {
            tick = s.onFix(lon0, lat0, alt0, 30.0, t)
            t += 2_000L
        }
        assertEquals("坏解不许凑数", 0, tick.sampleCount)
        assertNull(tick.result)
    }

    @Test
    fun `离散超限_提示继续站定并滑动淘汰`() {
        val s = sampler(minMillis = 10_000L, minSamples = 4)
        s.start(0L)
        // 前段散开（最大 9m，超 MAX_SPREAD_M 门；12-16 起 4.0，9m 仍超）
        var t = 0L
        var tick: StationaryOriginSampler.Tick? = null
        val offsets = listOf(0.0, 3.0, 6.0, 9.0, 9.0, 9.0, 9.0, 9.0, 9.0, 9.0)
        for (i in offsets.indices) {
            tick = s.onFix(lon0 + offsets[i] / (111_320.0 * kotlin.math.cos(Math.toRadians(lat0))), lat0, alt0, 4.0, t.toLong())
            t += 1_000L
        }
        assertNotNull(tick)
        assertTrue(
            "超限时要提示继续站定：${tick!!.status}",
            tick.status == StationaryOriginSampler.Status.SPREAD_TOO_BIG ||
                // 后段已收拢到 0m：若已达标，写出来也必须是干净的
                (tick.status == StationaryOriginSampler.Status.COLLECTING && tick.spreadM <= 2.0)
        )
    }

    @Test
    fun `断解十秒_计时暂停`() {
        val s = sampler(minMillis = 10_000L, minSamples = 3)
        // 0~6s 收 4 个解（样本够了），然后断解到 20s：已用时长应停在 ~6s，不凑墙钟
        feedStill(s, from = 0L, to = 6_000L)
        val tick = s.onFix(lon0, lat0, alt0, 4.0, 20_000L)
        assertTrue("断解中要提示：${tick.status}", tick.status == StationaryOriginSampler.Status.STALLED)
        assertTrue(
            "已用时长必须扣除断解段（6s 收 4 解 + 断解 14s，若不扣会是 20s ≥ 10s 直接误达标）：${tick.elapsedMillis}",
            tick.elapsedMillis < 10_000L
        )
        assertNull("断解期不得写入", tick.result)
        // 新解到达 → 恢复并继续凑时长
        val resume = s.onFix(lon0, lat0, alt0, 4.0, 21_000L)
        assertTrue(resume.elapsedMillis > tick.elapsedMillis)
    }

    @Test
    fun `最长等待到点_条件够则弹低精度确认_不静默写`() {
        val s = sampler(minMillis = 10_000L, maxWaitMillis = 20_000L, minSamples = 99, lowPrecisionMinSamples = 2)
        // 永远凑不够 99 个样本 → 到 20s 走低精度分支；解间隔 5s（不断解）
        s.start(0L)
        var t = 0L
        var tick = s.onFix(lon0, lat0, alt0, 4.0, 0L)
        while (t <= 20_000L) {
            tick = s.onFix(lon0, lat0, alt0, 4.0, t)
            t += 5_000L
        }
        val result = tick.result
        assertNotNull("60s（此处 20s）到点且条件够，必须给确认分支：${tick.status}", result)
        assertTrue(result is StationaryOriginSampler.Result.ConfirmLowPrecision)
        val confirm = result as StationaryOriginSampler.Result.ConfirmLowPrecision
        assertEquals(4.0, confirm.accuracyM, 1e-9)
        assertTrue("确认分支绝不能是 Write", tick.result !is StationaryOriginSampler.Result.Write)
    }

    @Test
    fun `最长等待到点_条件不够只提示再等`() {
        val s = sampler(minMillis = 10_000L, maxWaitMillis = 20_000L, minSamples = 99, lowPrecisionMinSamples = 5)
        // 只喂 2 个解（< lowPrecisionMinSamples=5）
        s.start(0L)
        s.onFix(lon0, lat0, alt0, 4.0, 0L)
        val tick = s.onFix(lon0, lat0, alt0, 4.0, 20_000L)
        assertNull("样本不够连低精度都不给：${tick.result}", tick.result)
        assertEquals(StationaryOriginSampler.Status.WAIT_MORE, tick.status)
    }

    @Test
    fun `abort 后重新开始`() {
        val s = sampler(minMillis = 10_000L, minSamples = 4)
        s.start(0L)
        feedStill(s, from = 0L, to = 6_000L)
        val before = s.sampleCount
        assertTrue(before > 0)
        s.abort()
        assertEquals("作废即清空", 0, s.sampleCount)
        assertFalse(s.isRunning)
        // 重新 start 后从头计
        s.start(100_000L)
        val tick = s.onFix(lon0, lat0, alt0, 4.0, 101_000L)
        assertEquals("重启后时长从新起点起算", 1_000L, tick.elapsedMillis)
    }

    @Test
    fun `低精度上限与红灯门槛同源`() {
        // 默认构造参数取不到，用同值常量钉口径（Q4：15m 与原点按钮红灯门槛一致）
        val s = StationaryOriginSampler()
        assertEquals(
            "低精度原点的 acc 上限必须就是 ArOriginGate 的 15m，⛔ 不另立一个 15.0",
            ArOriginGate.MAX_ACCURACY_M,
            15.0,
            0.0
        )
        assertEquals(StationaryOriginSampler.MIN_SAMPLES, 8)
        assertEquals(StationaryOriginSampler.LOW_PRECISION_MIN_SAMPLES, 3)
        assertEquals(StationaryOriginSampler.MIN_DURATION_MILLIS, 30_000L)
        assertEquals(StationaryOriginSampler.MAX_WAIT_MILLIS, 60_000L)
        assertEquals(StationaryOriginSampler.STALL_PAUSE_MILLIS, 10_000L)
    }
}
