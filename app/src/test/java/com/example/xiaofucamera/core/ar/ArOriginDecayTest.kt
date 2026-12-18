package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 采集样本的"衰减"策略（v0.3.5）。
 *
 * ## 现场故障
 *
 * 12-07 下午桥上点「采原点」，进度涨到 **13%** 后掉回 **0**，反复如此。
 * 13% 对应 `count=1`、elapsed≈2.6s（`min(byTime, byCount)` 取小者），
 * 也就是说**每次刚采到第 1~2 帧就被判违例清零**——清零太狠，用户永远等不到 8 个样本。
 *
 * ## 本次改动的两条边界
 *
 * | 违例 | 处理 | 为什么 |
 * |---|---|---|
 * | 精度尖峰 | count 减半、**均值不变** | 同一位置的噪声，降权即可 |
 * | 在走路 | 整段作废（count=0） | 样本来自不同位置，留一半会让均值横跨两个位置 |
 *
 * 这里逐条钉死，特别是"均值不变"——它是最容易写错、又最难在界面上看出来的性质
 * （写错只会让原点悄悄偏几十厘米，现场完全无感）。
 */
class ArOriginDecayTest {

    private val lon0 = 114.4973868
    private val lat0 = 29.6074961

    /** 合格静止帧：精度 4m、速度 0。 */
    private fun feed(
        cap: ArOriginCapture,
        nowMillis: Long,
        lonDeg: Double = lon0,
        accuracyM: Double = 4.0,
        speedMps: Double? = 0.0
    ): ArOrigin? = cap.onFix(
        lonDeg = lonDeg,
        latDeg = lat0,
        altM = 30.0,
        accuracyM = accuracyM,
        speedMps = speedMps,
        nowMillis = nowMillis
    )

    /**
     * 核心用例：衰减只降权重，**不移动已采到的位置**。
     *
     * 6 帧经度递增 1e-6（均值 = lon0 + 2.5e-6）→ 一帧精度尖峰 → 衰减到 3 帧。
     * 之后 5 帧全部喂在**均值位置**上，采满 8 帧完成。
     *
     * 若衰减写错成"只改 count、不改求和项"，完成的原点会偏到 lon0 + 3.44e-6
     * （偏 0.94e-6° ≈ 10cm）——这个量级现场看不出来，只能靠这条断言抓。
     */
    @Test
    fun `衰减只降权重不移动位置`() {
        val cap = ArOriginCapture()
        for (i in 0 until 6) {
            assertNull(feed(cap, 1_000L * i, lonDeg = lon0 + i * 1e-6))
        }
        assertEquals(6, cap.sampleCount)

        // 精度尖峰（30m > 5m 门）→ 6 衰减到 3
        assertNull(feed(cap, 6_000L, lonDeg = lon0 + 5e-6, accuracyM = 30.0))
        assertEquals("6/2=3", 3, cap.sampleCount)

        // 在"均值位置"继续采满
        var done: ArOrigin? = null
        for (i in 0 until 5) {
            done = feed(cap, 7_000L + 1_000L * i, lonDeg = lon0 + 2.5e-6)
        }
        assertNotNull("8 帧 + 11 秒，应当完成", done)
        assertEquals("样本数 = 3（衰减后）+ 5（新增）", 8, done!!.sampleCount)
        assertEquals(
            "衰减不能移动已采到的位置（均值必须还是 2.5e-6）",
            lon0 + 2.5e-6,
            done.lonDeg,
            1e-9
        )
    }

    /** 衰减后样本数减半但仍在采集（不是作废）——这正是 13%→0 要修的地方。 */
    @Test
    fun `衰减后仍在采集`() {
        val cap = ArOriginCapture()
        for (i in 0 until 4) feed(cap, 1_000L * i)
        assertEquals(4, cap.sampleCount)
        assertNull(feed(cap, 4_000L, accuracyM = 9.0))
        assertEquals(2, cap.sampleCount)
        assertTrue("衰减不等于作废", cap.active)
        assertTrue("进度必须大于 0（原实现这里会掉回 0）", cap.progress(4_000L) > 0.0)
    }

    /** 连续坏精度会一路衰减到 0：衰减不是"无限宽容"，持续不合格仍回到未采集状态。 */
    @Test
    fun `连续坏精度衰减到零`() {
        val cap = ArOriginCapture()
        for (i in 0 until 8) feed(cap, 1_000L * i)
        assertEquals(8, cap.sampleCount)
        // 8 → 4 → 2 → 1 → 0
        val expected = listOf(4, 2, 1, 0)
        expected.forEachIndexed { i, want ->
            assertNull(feed(cap, 8_000L + 1_000L * i, accuracyM = 30.0))
            assertEquals("第 ${i + 1} 帧坏精度后应为 $want", want, cap.sampleCount)
        }
        assertFalse(cap.active)
        assertEquals(0.0, cap.progress(20_000L), 1e-9)
    }

    /**
     * 走路违例仍然**整段作废**（不是衰减）。
     *
     * 走动意味着样本来自不同位置，保留一半会让均值横跨两个位置——
     * 那是原设计明确要避免的（比单帧还糟），本次改动不动它。
     */
    @Test
    fun `移动违例仍整段作废`() {
        val cap = ArOriginCapture()
        for (i in 0 until 6) feed(cap, 1_000L * i)
        assertEquals(6, cap.sampleCount)
        assertNull("速度 1.4m/s = 在走路", feed(cap, 6_000L, speedMps = 1.4))
        assertEquals("走路违例必须清零，不能只衰减", 0, cap.sampleCount)
        assertFalse(cap.active)
    }

    /**
     * 衰减到 0 之后再喂好帧，计时从**新一帧**重新开始。
     *
     * 若 `startedAtMillis` 没被重置，下面 8 帧会因为"距首帧已 19 秒"立刻收口，
     * 而这 8 帧其实只站了 7 秒——等于用不足的时长产出原点。
     */
    @Test
    fun `衰减归零后计时重新开始`() {
        val cap = ArOriginCapture()
        for (i in 0 until 8) feed(cap, 1_000L * i) // t=0..7000
        // 4 帧坏精度把样本衰减到 0（t=8000..11000）
        for (i in 0 until 4) feed(cap, 8_000L + 1_000L * i, accuracyM = 30.0)
        assertEquals(0, cap.sampleCount)

        // 新一段：t=12000..19000（只站了 7 秒 < 10 秒门槛）
        var done: ArOrigin? = null
        for (i in 0 until 8) {
            done = feed(cap, 12_000L + 1_000L * i)
        }
        assertNull("只站了 7 秒，不该收口（说明计时已从新一帧重算）", done)
        assertEquals(8, cap.sampleCount)
    }

    /** 衰减保留海拔：不能因为减半把 altM 变成 NaN（站心高程丢了会影响 ENU 换算）。 */
    @Test
    fun `衰减后海拔均值保持`() {
        val cap = ArOriginCapture()
        for (i in 0 until 8) feed(cap, 1_000L * i)
        assertNull(feed(cap, 8_000L, accuracyM = 30.0)) // 8 → 4
        var done: ArOrigin? = null
        for (i in 0 until 4) {
            done = feed(cap, 9_000L + 1_000L * i)
        }
        assertNotNull(done)
        assertEquals("海拔应保持 30.0（不能变 NaN，也不能漂）", 30.0, done!!.altM, 1e-9)
    }
}
