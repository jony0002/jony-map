package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

/**
 * 乙′（12-14 二次拍板 **选 (b)**）：**红态 = 精度 + 解龄双放宽、离散保留**。
 *
 * ## 这组用例要钉死的三件事
 *
 * 1. **离散 ≤MAX_SPREAD_M（12-16 R38 起 4.0m，原拍板条件①的 2.0 已被城市实测推翻）是红态的成立前提**。它一破，乙′ 就**自动作废**——
 *    不是"降级成黄态"，是连同红态一起不成立。19.8m 那次事故的防线本来就是离散。
 * 2. **红态可点，但绝不能冒充绿态**：`tier=RED` 必须能被 UI 读出来（要二次确认），
 *    而且**不能刷新保持期基准**——否则红灯会自己升级成绿灯。
 * 3. **精度 15m / 离散 MAX_SPREAD_M 必须沿用既有常量**，不许另写数值（§3.4）。
 *
 * ## 为什么用"两个点差几米"构造样本
 *
 * 离散用的是两两最大距离（haversine），所以样本必须真的差那么多米，
 * 直接塞 `spread=` 之类的假字段测不到 `maxPairwiseM` 的行为。
 */
class OriginQualityFallbackTest {

    private val lon0 = 114.485
    private val lat0 = 29.606

    /** 在 lon0/lat0 东侧 [eastM] 米处、精度 [acc] 米的一个解。 */
    private fun fix(t: Long, eastM: Double, acc: Double) = FixSample(
        wallMillis = t,
        lonDeg = lon0 + eastM / (111_320.0 * cos(Math.toRadians(lat0))),
        latDeg = lat0,
        accuracyM = acc
    )

    /**
     * 反解"往东 [targetM] 米，`maxPairwiseM` 才真的读出 targetM"。
     *
     * ⚠️ 不能直接 `eastM = targetM`：`OriginQualityGate.distanceM` 的 haversine 写成
     * `2R·acos(1-h)`（标准式是 `acos(1-2h)` 或 `2R·asin(√h)`），**对小距离系统性偏大 √2**——
     * 2.5m 会读成 3.53m。已登记 **R14**（12-14 发现，是否改口径待拍板），⛔ 这里不顺手改生产。
     * 用生产函数自己反解，好处：这组用例只钉"分级边界"，R14 哪天修了也不用回来改数。
     */
    private fun eastForSpread(targetM: Double): Double {
        var lo = 0.0
        var hi = targetM * 4 + 1.0
        repeat(64) {
            val mid = (lo + hi) / 2
            val measured = OriginQualityGate.maxPairwiseM(
                listOf(fix(0L, 0.0, 1.0), fix(1L, mid, 1.0))
            )
            if (measured < targetM) lo = mid else hi = mid
        }
        return (lo + hi) / 2
    }

    /** 窗口内 4 个解，两两最大距离 ≈ [spreadM]（按生产实测口径），精度统一 [acc]。 */
    private fun cluster(spreadM: Double, acc: Double, startT: Long = 100_000L, ageMs: Long = 500L) =
        listOf(
            fix(startT + 0L, 0.0, acc),
            fix(startT + 2_000L, eastForSpread(spreadM), acc),
            fix(startT + 4_000L, eastForSpread(spreadM / 2), acc),
            fix(startT + 6_000L, 0.0, acc)
        )

    // ---- 绿 → 黄 → 红的优先级 ----

    @Test
    fun `绿态仍走原 evaluate_分级不参与`() {
        val samples = cluster(spreadM = 0.4, acc = 4.9)
        val green = OriginQualityGate.evaluate(samples, fixAgeMillis = 500L)
        assertTrue("四门全过的必须还是绿", green.allowed)
        assertEquals("绿灯不得被分级污染", GateTier.NONE, green.tier)
        assertNull("绿了就不该再走兜底", OriginQualityGate.evaluateFallback(samples, 500L))
    }

    @Test
    fun `黄态_精度8米内且离散3米内可点但不需确认`() {
        // 精度 7m：超绿门(5m)，但在黄门(8m)内
        val samples = cluster(spreadM = 2.5, acc = 7.0)
        val yellow = OriginQualityGate.evaluateFallback(samples, fixAgeMillis = 500L)
        assertNotNull("精度 7m + 离散 2.5m 应落黄态", yellow)
        assertEquals(GateTier.YELLOW, yellow!!.tier)
        assertTrue(yellow.allowed)
    }

    @Test
    fun `黄态离散三点六米破黄门_掉进红态需二次确认`() {
        // 12-16 R38 放宽后语义：离散 3.6m 黄门(3.0)过不去，但落在城市噪声带内、
        // 红门(=MAX_SPREAD_M 4.0，同源)兜得住 → 红态可点但要二次确认（不是拦死也不是自动放行）。
        val samples = cluster(spreadM = 3.6, acc = 7.0)
        val red = OriginQualityGate.evaluateFallback(samples, fixAgeMillis = 500L)
        assertNotNull("3.6m 超黄门但红门兜得住：${red?.logText()}", red)
        assertEquals(GateTier.RED, red!!.tier)
        assertTrue(red.allowed)
    }

    @Test
    fun `离散四点五米_黄红两门都不成立`() {
        // 4.5m 超红门(4.0)：黄红两态都兜不住 → null。活解窗实测最大 6.09m 的顶部尾巴拦在这里。
        val samples = cluster(spreadM = 4.5, acc = 7.0)
        assertNull(
            "黄门 3.0 与红门 4.0 都破了就不能亮灯——总得有一条底线",
            OriginQualityGate.evaluateFallback(samples, fixAgeMillis = 500L)
        )
    }

    // ---- 红态：乙′ 的靶子 ----

    @Test
    fun `红态_精度12米且解龄在10秒内且离散小可点`() {
        // 精度 12m：超绿(5m)与黄(8m)，在红门(15m)内；离散 1.2m 达标
        val samples = cluster(spreadM = 1.2, acc = 12.0)
        val t = samples.maxOf { it.wallMillis }
        val red = OriginQualityGate.evaluateFallback(samples, fixAgeMillis = 5_000L)
        assertNotNull("精度 12m + 解龄 5s + 离散 1.2m 应落红态（乙′ 的主要收益就在这一段）", red)
        assertEquals(GateTier.RED, red!!.tier)
        assertTrue("红态可点——但要二次确认，不是拦死", red.allowed)
        assertEquals("合格解数必须如实给出，事后要能算覆盖率", 4, red.qualifiedFixes)
        assertTrue(t > 0L)
    }

    @Test
    fun `红态_离散二点四米在城市噪声带_可点但需确认`() {
        // ⚠️ 结论反转（12-16 R38）：原「离散超 2.0m 即作废（拍板条件一）」被下午实测推翻——
        // 2.4m 在城市站立噪声带内（P50=2.87m），再作废就是"原点永远设不了"。
        // 新语义：落红态 → 可点但必须二次确认（带病设原点留痕，事后可算覆盖率）。
        val samples = cluster(spreadM = 2.4, acc = 12.0)
        val red = OriginQualityGate.evaluateFallback(samples, fixAgeMillis = 5_000L)
        assertNotNull("2.4m 城市噪声带内红态兜得住：${red?.logText()}", red)
        assertEquals(GateTier.RED, red!!.tier)
        assertTrue("红态可点但要确认：${red.logText()}", red.allowed)
    }

    @Test
    fun `红态_离散四点五米超门不成立`() {
        // 离散 4.5m：绿门(4.0)与红门(同源 4.0)都过不去 → null。
        val samples = cluster(spreadM = 4.5, acc = 12.0)
        assertNull(
            "离散一破总门，乙′ 自动作废——不许无限放宽",
            OriginQualityGate.evaluateFallback(samples, fixAgeMillis = 5_000L)
        )
    }

    @Test
    fun `红态_解龄超10秒不成立`() {
        val samples = cluster(spreadM = 1.0, acc = 12.0)
        assertNull(
            "解龄放宽到 10s 是'放宽'不是'取消'——500s 的旧解绝不能靠红态亮灯",
            OriginQualityGate.evaluateFallback(samples, fixAgeMillis = 10_001L)
        )
        assertNull("解龄未知(-1)同样不成立", OriginQualityGate.evaluateFallback(samples, -1L))
    }

    @Test
    fun `红态_精度超15米不成立`() {
        val samples = cluster(spreadM = 0.5, acc = 18.4)
        assertNull(
            "15m 是 ArOriginGate 的既有门，红态不越过它",
            OriginQualityGate.evaluateFallback(samples, fixAgeMillis = 1_000L)
        )
    }

    @Test
    fun `红态_单点不能靠离散0蒙过去`() {
        // 只有 1 个解：maxPairwiseM 返回 0.0（"没有第二个点可比"），不是"离散完美"
        val one = listOf(fix(200_000L, 0.0, 12.0))
        assertNull(
            "单解算不出离散，⛔ 不许把'算不出来'当成'0.00m 很稳'放行",
            OriginQualityGate.evaluateFallback(one, fixAgeMillis = 1_000L)
        )
    }

    @Test
    fun `红态_无定位不成立`() {
        assertNull(OriginQualityGate.evaluateFallback(emptyList(), 0L))
    }

    // ---- 与保持期的关系（顺序保证）----

    @Test
    fun `红态不刷新保持基准_红灯不许自己升级成绿灯`() {
        // 顺序是：绿门 → 保持期 → 兜底（黄/红）。红态**永不写进**保持基准，
        // 否则保持期会被红态无限续命，等于把红灯变成了新的绿门。
        val latch = OriginQualityLatch(holdMillis = 30_000L)
        val t0 = 300_000L
        // t0：四门全过，建立基准
        latch.onEvaluate(OriginQualityGate.evaluate(cluster(0.4, 4.9), 500L), t0)

        // t0+40s：已超保持期，raw 是灰的（精度 12m 过不了绿门）
        val later = t0 + 40_000L
        val rawLater = OriginQualityGate.evaluate(cluster(1.2, 12.0, startT = later), 5_000L)
        assertFalse("精度 12m 本来过不了绿门", rawLater.allowed)
        assertFalse("超期后不得放行", latch.onEvaluate(rawLater, later).allowed)

        // 兜底给出红态，但它不回头改 latch 状态
        val red = OriginQualityGate.evaluateFallback(cluster(1.2, 12.0, startT = later), 5_000L)
        assertNotNull(red)
        assertEquals(GateTier.RED, red!!.tier)
        assertEquals(
            "红态不得建立/刷新保持基准——它自己就是兜底，不能兜第三层",
            0L,
            latch.remainMillis(later)
        )

        // 下一帧再走一次绿门，latch 仍是"无基准"
        val rawNext = OriginQualityGate.evaluate(cluster(1.2, 12.0, startT = later), 5_000L)
        assertFalse(
            "红灯没有把基准续上",
            latch.onEvaluate(rawNext, later + 1_000L).allowed
        )
    }

    @Test
    fun `红态日志带需确认标记_可与绿黄区分`() {
        val red = OriginQualityGate.evaluateFallback(cluster(1.2, 12.0), 5_000L)!!
        val yellow = OriginQualityGate.evaluateFallback(cluster(2.5, 7.0), 500L)!!
        val green = OriginQualityGate.evaluate(cluster(0.4, 4.9), 500L)
        assertTrue("红态要能看出来（否则事后分不清哪些原点是带病设的）：${red.logText()}", red.logText().contains("红态:需确认"))
        assertTrue(yellow.logText().contains("黄态"))
        assertTrue("绿态不带任何分级标记：${green.logText()}", green.logText().startsWith("原点质量门=通过 "))
    }

    @Test
    fun `红态阈值与既有常量同源_不另立精度常量`() {
        assertEquals(
            "红态精度上限必须就是 ArOriginGate 的 15m，⛔ 不许另写一个 15.0",
            ArOriginGate.MAX_ACCURACY_M,
            15.0,
            0.0
        )
        assertEquals(
            "红态离散上限必须就是 R7 的 MAX_SPREAD_M（12-16 起为 4.0m，同源放宽），⛔ 不许另写一个数",
            4.0,
            OriginQualityGate.MAX_SPREAD_M,
            0.0
        )
    }
}
