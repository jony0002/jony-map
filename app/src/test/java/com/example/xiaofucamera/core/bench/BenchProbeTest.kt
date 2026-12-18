package com.example.xiaofucamera.core.bench

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.MapFeature
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * r56a 仪表：计时与「搜索代理基线」（纯 JVM，注入假时钟与日志出口）。
 *
 * 这组用例守两件事：
 * 1. **计时口径**：`markOnce` 只打一次、`markSince(0)` 不打（避免把「没点过」打成天文数字）；
 * 2. **扫描口径**：全表全字段、不提前退出、大小写不敏感——否则测出来的是命中率不是成本。
 */
class BenchProbeTest {

    private var fakeNow = 1_000L
    private val lines = mutableListOf<String>()

    @Before
    fun setUp() {
        BenchProbe.reset()
        BenchProbe.clock = { fakeNow }
        BenchProbe.logger = { lines.add(it) }
    }

    @After
    fun tearDown() {
        BenchProbe.clock = null
        BenchProbe.logger = null
        BenchProbe.reset()
    }

    private fun feature(vararg pairs: Pair<String, String>) = MapFeature(
        name = "f",
        type = FeatureType.POINT,
        coordinates = listOf(GeoCoordinate(30.0, 120.0)),
        extendedData = pairs.toMap(),
    )

    @Test
    fun `markOnce 输出距 app_start 的毫秒数`() {
        fakeNow = 5_000L
        BenchProbe.onAppStart()
        fakeNow = 6_234L
        assertTrue(BenchProbe.markOnce("first_frame"))
        assertEquals(listOf("app_start", "first_frame since_app_start=1234ms"), lines)
    }

    @Test
    fun `markOnce 第二次不再输出`() {
        BenchProbe.onAppStart()
        fakeNow += 10
        assertTrue(BenchProbe.markOnce("first_frame"))
        fakeNow += 10
        assertFalse(BenchProbe.markOnce("first_frame"))
        assertEquals(1, lines.count { it.startsWith("first_frame") })
    }

    @Test
    fun `未调 onAppStart 时 markOnce 输出 -1 而不是错误值`() {
        fakeNow += 10
        BenchProbe.markOnce("x")
        assertTrue(lines.any { it == "x since_app_start=-1ms" })
    }

    /** v0.3.7：门控日志的 coldStartElapsedMs 复用这同一个时刻，不许另起基准。 */
    @Test
    fun `sinceAppStartMs 与 markOnce 同源同值`() {
        fakeNow = 2_000L
        BenchProbe.onAppStart()
        fakeNow = 2_750L
        assertEquals(750L, BenchProbe.sinceAppStartMs())
        BenchProbe.markOnce("probe")
        // 同一个时钟、同一个起点：两处读数必须一致，否则现场两个"启动耗时"对不上
        assertTrue(lines.contains("probe since_app_start=750ms"))
    }

    @Test
    fun `未启动时 sinceAppStartMs 返回 -1`() {
        assertEquals(-1L, BenchProbe.sinceAppStartMs())
    }

    @Test
    fun `measure 正常路径记录耗时`() {
        val result = BenchProbe.measure("dropdown_single") {
            fakeNow += 37
            "ok"
        }
        assertEquals("ok", result)
        assertTrue(lines.contains("dropdown_single 37ms"))
    }

    @Test
    fun `measure 异常路径也记录耗时`() {
        runCatching {
            BenchProbe.measure<Unit>("boom") {
                fakeNow += 12
                error("fail")
            }
        }
        assertTrue(lines.contains("boom 12ms"))
    }

    @Test
    fun `markSince 起点为 0 时不打点`() {
        BenchProbe.markSince("tap_hit", 0L)
        assertTrue(lines.isEmpty())
    }

    @Test
    fun `markSince 正常路径记录差值`() {
        BenchProbe.markSince("tap_hit", fakeNow - 88)
        assertEquals(listOf("tap_hit 88ms"), lines)
    }

    @Test
    fun `scanAllFields 统计全部命中且大小写不敏感`() {
        val features = listOf(
            feature("A" to "abc", "B" to "abd"),
            feature("A" to "xbc", "B" to "ABC"),
        )
        // "ab" 前缀命中：abc、abd、ABC 三条
        assertEquals(3, BenchProbe.scanAllFields(features, listOf("A", "B"), "ab"))
    }

    @Test
    fun `scanAllFields 不提前退出`() {
        // 若实现"命中一条就 return"，这里会得 1；正确结果是全表 3 条
        val features = listOf(
            feature("A" to "ab1"),
            feature("A" to "ab2"),
            feature("A" to "ab3"),
        )
        assertEquals(3, BenchProbe.scanAllFields(features, listOf("A"), "ab"))
    }

    @Test
    fun `scanAllFields 空查询或空字段返回 0`() {
        val features = listOf(feature("A" to "abc"))
        assertEquals(0, BenchProbe.scanAllFields(features, listOf("A"), ""))
        assertEquals(0, BenchProbe.scanAllFields(features, emptyList(), "a"))
        assertEquals(0, BenchProbe.scanAllFields(emptyList(), listOf("A"), "a"))
    }

    @Test
    fun `scanAllFields 缺键不算命中也不崩`() {
        val features = listOf(feature("A" to "abc"), feature("B" to "abc"))
        assertEquals(1, BenchProbe.scanAllFields(features, listOf("A"), "ab"))
    }

    @Test
    fun `measureSearchProxy 返回命中数与耗时并落日志`() {
        val features = listOf(feature("A" to "ab1"), feature("A" to "zz"))
        val r = BenchProbe.measureSearchProxy(features, listOf("A"), "ab")
        assertEquals(2, r.features)
        assertEquals(1, r.fields)
        assertEquals(1, r.hits)
        assertTrue(lines.any { it.startsWith("search_proxy features=2 fields=1 hits=1") })
    }

    @Test
    fun `reset 后 markOnce 可以重打`() {
        BenchProbe.onAppStart()
        assertTrue(BenchProbe.markOnce("first_frame"))
        BenchProbe.reset()
        assertTrue(BenchProbe.markOnce("first_frame"))
    }

    @Test
    fun `markHeap 打出三项堆数字`() {
        BenchProbe.markHeap("import_parse_end")
        val line = lines.last { it.startsWith("import_parse_end") }
        // 形如 import_parse_end heap_used=12MB heap_total=256MB heap_max=402MB
        assertTrue(line.contains("heap_used="))
        assertTrue(line.contains("heap_total="))
        assertTrue(line.contains("heap_max="))
        assertTrue(line.endsWith("MB"))
    }

    @Test
    fun `markHeap 的已用不超上限`() {
        BenchProbe.markHeap("x")
        val line = lines.last { it.startsWith("x ") }
        val used = Regex("heap_used=(\\d+)MB").find(line)!!.groupValues[1].toLong()
        val max = Regex("heap_max=(\\d+)MB").find(line)!!.groupValues[1].toLong()
        assertTrue("已用 $used 应不大于上限 $max", used <= max)
    }
}
