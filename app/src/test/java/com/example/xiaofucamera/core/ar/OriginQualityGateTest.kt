package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos

/**
 * R7 原点质量门的单测（v0.5.4）。
 *
 * ## 参数不是拍的，是 12-10 实测反推的
 *
 * 七个 D 回环 FAIL 段逐段复算（`tem/d60/analyze_loop_fail.py`）分成两簇：
 *
 * | 簇 | 起点前 10s 坐标离散 | 段 |
 * |---|---|---|
 * | 干净 | 0.00 / 0.00 / 0.24 / 0.37 / 1.09m | 15:07 / 15:09 / 15:16 / 16:34 |
 * | 坏 | 2.97 / 10.11 / 19.82m | 15:13 / 16:30 / 15:04 |
 *
 * **12-16 结论反转（decisions R38）**：下午城市实测（0.8.2 会话 30 次门线评估，
 * `tem/d89/field2_1216/`）证明活解窗离散 P50=2.87m——12-10 的"干净簇"上界 1.09m
 * 只在房间/桥上静态成立，城市站立态噪声带 1.8~6.1m。离散门 2.0→4.0、解龄门 3s→5s；
 * 上表"坏 2.97"归入城市噪声带（对应用例已改写放行），10.1/19.8/跳变污染仍拦。
 *
 * 2.0m 落在两簇之间，且 = 硬件重复性 1.18m + 0.8m 余量。下面几条用例就是钉这两簇。
 */
class OriginQualityGateTest {

    private val lat0 = 29.6051258
    private val lon0 = 114.4849716
    private val metersPerDegLat = 111_320.0

    private fun dLon(eastM: Double): Double = eastM / (metersPerDegLat * cos(lat0 * PI / 180.0))
    private fun dLat(northM: Double): Double = northM / metersPerDegLat

    /** 造一份解：`t` 毫秒、相对 (lon0,lat0) 偏东 [eastM] 米、精度 [acc] 米。 */
    private fun fix(t: Long, eastM: Double = 0.0, northM: Double = 0.0, acc: Double = 4.0) =
        FixSample(t, lon0 + dLon(eastM), lat0 + dLat(northM), acc)

    /** 站定 10 秒、2 秒一解、坐标只抖 ±[jitter] 米 —— 干净的起点窗口。 */
    private fun stillFixes(jitterM: Double = 0.2, acc: Double = 4.5): List<FixSample> =
        (0 until 5).map { i ->
            fix(t = 10_000L + i * 2000L, eastM = if (i % 2 == 0) jitterM else -jitterM, acc = acc)
        }

    @Test
    fun `站定十秒五个解_门开`() {
        val q = OriginQualityGate.evaluate(stillFixes(), fixAgeMillis = 500L)
        assertTrue("应当放行：${q.logText()}", q.allowed)
        assertEquals(5, q.qualifiedFixes)
        assertEquals(BLOCK_NONE, q.blockKind)
        assertTrue("离散应 ≈0.4m：${q.spreadM}", q.spreadM < 1.0)
    }

    @Test
    fun `精度八点二米_置灰并点名精度`() {
        val q = OriginQualityGate.evaluate(stillFixes(acc = 8.2), fixAgeMillis = 500L)
        assertFalse(q.allowed)
        assertEquals(BLOCK_ACCURACY, q.blockKind)
        assertTrue("原因要带数字：${q.blockReason}", q.blockReason.contains("8.2"))
    }

    @Test
    fun `解龄十二秒_置灰并点名解龄`() {
        // 精度合格，但这份解已经 12 秒没更新 —— 12-10 现场"以为在等好解，其实芯片停了"
        val q = OriginQualityGate.evaluate(stillFixes(), fixAgeMillis = 12_000L)
        assertFalse(q.allowed)
        assertEquals(BLOCK_FIX_AGE, q.blockKind)
        assertTrue("原因要带秒数：${q.blockReason}", q.blockReason.contains("12"))
    }

    @Test
    fun `解龄未知_一律置灰_不能当成零秒`() {
        // UNKNOWN_AGE(-1) 是"不知道"，不是"很新"。v0.5.3 在界面上已经修过同类错误。
        val q = OriginQualityGate.evaluate(stillFixes(), fixAgeMillis = -1L)
        assertFalse("解龄未知必须拦住：${q.logText()}", q.allowed)
        assertEquals(BLOCK_FIX_AGE, q.blockKind)
    }

    @Test
    fun `最近五个解只有两个合格_置灰并点名解数`() {
        // 中间那份 30m 不合格；最新那份精度 4.8m 合格 —— 所以原因应当是"解数不够"，
        // 不是"精度差"（当前帧精度是好的，坏的是窗口里的合格率）
        val samples = listOf(fix(10_000L, acc = 4.0), fix(12_000L, acc = 30.0), fix(14_000L, acc = 4.8))
        val q = OriginQualityGate.evaluate(samples, fixAgeMillis = 500L)
        assertFalse(q.allowed)
        assertEquals(BLOCK_COUNT, q.blockKind)
        assertTrue("原因要点名个数：${q.blockReason}", q.blockReason.contains("2"))
        assertTrue("新口径要写'最近5个解'，不能再写'近10秒'：${q.blockReason}", q.blockReason.contains("最近5个解"))
    }

    @Test
    fun `原点设在走动窗口里_离散十九点八米必须拦住`() {
        // 15:04:49 那段真实形态：单帧精度 4.7m（合格），但十秒内人已走出 19.8m。
        val samples = (0 until 5).map { i -> fix(t = 10_000L + i * 2000L, eastM = i * 4.95) }
        val q = OriginQualityGate.evaluate(samples, fixAgeMillis = 800L)
        assertFalse("这就是 R7 要拦的那一类：${q.logText()}", q.allowed)
        assertEquals(BLOCK_SPREAD, q.blockKind)
        assertTrue("离散应 ≈19.8m：${q.spreadM}", q.spreadM > 19.0)
    }

    @Test
    fun `干净段离散一点零九米_必须放行`() {
        // 15:11:47 段：离散 1.09m，起点干净（那段的 FAIL 是真实漂移，不是基准错）
        val samples = listOf(
            fix(10_000L, eastM = 0.0), fix(12_000L, eastM = 0.55),
            fix(14_000L, eastM = 1.09), fix(16_000L, eastM = 0.5), fix(18_000L, eastM = 0.0)
        )
        val q = OriginQualityGate.evaluate(samples, fixAgeMillis = 600L)
        assertTrue("1.09m 在 2.0m 线内：${q.logText()}", q.allowed)
    }

    @Test
    fun `城市噪声带二点九七米_12_16起放行`() {
        // ⚠️ 结论反转（12-16，decisions R38）：原判据「2.97m=坏、必须拦」被下午实测推翻——
        // 0.8.2 会话 30 次门线评估：城市活解窗离散 P50=2.87m、≤2.0m 只占 27%（人确实站着，
        // `tem/d89/field2_1216/` + 录屏佐证）。真跳变污染（8.6/33.9/126m）与走动（19.8m 用例）仍拦。
        // 造数换算：distanceM 的 acos 小距离口径对纯东向有 ×1.4121 系数（R14 √2 口径，12-15 坐实），
        // 门内读数 2.97m ⇔ 造数东向跨度 2.97/1.4121 ≈ 2.10m。
        val samples = listOf(
            fix(10_000L, eastM = 0.0), fix(12_000L, eastM = 2.10),
            fix(14_000L, eastM = 0.85), fix(16_000L, eastM = 2.05), fix(18_000L, eastM = 0.28)
        )
        val q = OriginQualityGate.evaluate(samples, fixAgeMillis = 600L)
        assertTrue("门内离散 ≈2.97m 在城市噪声带内应放行：${q.logText()}", q.allowed)
        assertTrue("造数换算要落在 2.5~3.5m：${q.spreadM}", q.spreadM in 2.5..3.5)
    }

    @Test
    fun `城市噪声带四点五米_超四点零门必须拦住`() {
        // 门内读数 4.5m（=4.5/1.4121 ≈ 3.19m 东向造数）：活解窗顶部尾巴拦在这里。
        val samples = listOf(
            fix(10_000L, eastM = 0.0), fix(12_000L, eastM = 3.19),
            fix(14_000L, eastM = 1.3), fix(16_000L, eastM = 3.1), fix(18_000L, eastM = 0.45)
        )
        val q = OriginQualityGate.evaluate(samples, fixAgeMillis = 600L)
        assertFalse(q.allowed)
        assertEquals(BLOCK_SPREAD, q.blockKind)
        assertTrue("门内读数应 ≈4.5m：${q.spreadM}", q.spreadM > 4.0)
    }

    @Test
    fun `解龄四秒_12_16起放行`() {
        // 12-16 放宽（R38）：城市解节奏 P75=3.8s，3s 门与节奏打架；5s 仍远小于 30s 帧可用门。
        val q = OriginQualityGate.evaluate(stillFixes(), fixAgeMillis = 4_000L)
        assertTrue("解龄 4s 应放行：${q.logText()}", q.allowed)
    }

    @Test
    fun `解龄六秒_必须拦住`() {
        val q = OriginQualityGate.evaluate(stillFixes(), fixAgeMillis = 6_000L)
        assertFalse(q.allowed)
        assertEquals(BLOCK_FIX_AGE, q.blockKind)
        assertTrue("原因要带秒数：${q.blockReason}", q.blockReason.contains("6"))
    }

    @Test
    fun `五个解拉开五分钟仍成窗`() {
        // V1.5-004 P0-2（12-15 R30）：窗口按**最近 5 个新解**计，不按固定 10 秒。
        // 12-15 室外实测解间隔常态 >10s，旧"近 10s"口径永远凑不够 ≥3 合格解 → "一亮就灰"。
        // 5 个解横跨 5 分钟：解龄门会按"当前帧解龄"单独拦，但**窗口统计**必须把它们算进来。
        val samples = listOf(
            fix(0L), fix(60_000L), fix(120_000L), fix(240_000L, eastM = 0.3), fix(300_000L, eastM = -0.3)
        )
        val q = OriginQualityGate.evaluate(samples, fixAgeMillis = 500L)
        assertTrue("解间隔长不是解数少的借口：${q.logText()}", q.allowed)
        assertEquals(5, q.qualifiedFixes)
        assertEquals("窗口跨度要留证（≈300s）：${q.logText()}", 300_000L, q.windowSpanMillis)
        assertTrue("日志要带窗口跨度：${q.logText()}", q.logText().contains("窗口跨度=300s"))
    }

    @Test
    fun `第六个解进窗_最老的出窗`() {
        // 窗口 = 最后 5 条：第 6 个解到达后，最老那份自动出局（哪怕它也是合格解）。
        val samples = (0 until 6).map { i -> fix(t = i * 1000L, eastM = if (i == 0) 30.0 else 0.0) }
        val q = OriginQualityGate.evaluate(samples, fixAgeMillis = 500L)
        assertEquals("窗口里只剩最新 5 个解，最老的已出局", 5, q.qualifiedFixes)
        assertEquals("窗口跨度只剩 4s：${q.logText()}", 4_000L, q.windowSpanMillis)
        assertTrue("窗内 5 个干净解应放行：${q.logText()}", q.allowed)
    }

    @Test
    fun `没有定位样本_置灰`() {
        val q = OriginQualityGate.evaluate(emptyList(), fixAgeMillis = 0L)
        assertFalse(q.allowed)
        assertEquals(BLOCK_NO_FIX, q.blockKind)
    }

    @Test
    fun `位置保持期同一份解重复到达_不重复计票`() {
        // 芯片位置保持：同一个 wallMillis 重复送达（v0.3.6 的伪样本问题）。
        // 记账按新解，重复不让"1 个解"变成"3 个解"。
        val h = FixSampleHistory()
        repeat(5) { h.add(fix(20_000L)) }
        assertEquals(1, h.snapshot().size)
        val q = OriginQualityGate.evaluate(h.snapshot(), fixAgeMillis = 500L)
        assertEquals("只有 1 个解，不能凑成 3 个", 1, q.qualifiedFixes)
        assertFalse(q.allowed)
    }

    @Test
    fun `历史缓冲按条数淘汰_不再按时间`() {
        // V1.5-004 P0-2：FixSampleHistory 改按条数保留（评估取"最后 5 条"），
        // 10 条全部留在缓冲里——时间跨度不再淘汰任何样本。
        val h = FixSampleHistory()
        for (i in 0..9) h.add(fix(10_000L + i * 2000L))
        assertEquals(10, h.snapshot().size)
        // 评估窗口只取最后 5 条
        val q = OriginQualityGate.evaluate(h.snapshot(), fixAgeMillis = 500L)
        assertEquals(5, q.qualifiedFixes)
    }

    @Test
    fun `历史缓冲超上限_最老的先出局`() {
        val h = FixSampleHistory(maxSamples = 8)
        for (i in 0..9) h.add(fix(1_000L + i * 1_000L))
        assertEquals(8, h.snapshot().size)
        assertEquals("留的是最新的 8 条（3s~10s）", 3_000L, h.snapshot().first().wallMillis)
    }
}
