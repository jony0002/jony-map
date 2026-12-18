package com.example.xiaofucamera.core.bench

import android.os.SystemClock
import android.util.Log
import com.example.xiaofucamera.domain.model.MapFeature

/**
 * r56a 性能仪表（**只打日志，不改任何业务逻辑**）。
 *
 * 存在理由：r56 的六项验收（首屏 / 帧率 / 点选 / 内存 / 下拉 / 搜索）里，除了点选
 * 有 r55d 的 440ms，其余五项都是空的。没有基线就没有「提升 X%」的参照物，
 * 所以第一件事是把测量本身做出来，而不是先写优化。
 *
 * 设计约束（对应方案 §2.3）：
 * 1. **纯 JVM 可测**：时钟与日志出口都可注入（[clock] / [logger]），单测不需要 Robolectric；
 * 2. **release 也保留**：单条日志 < 80 字符，量可控，现场出问题能直接取证；
 * 3. **不做常驻循环**：所有打点都由既有事件（onCreate / draw / 点击 / 展开下拉）触发，
 *    不引入任何定时器或 Choreographer 自循环（红线 A3「按需 invalidate」）。
 *
 * 日志统一 tag [TAG]（项目约定 `XC_*`），便于 `logcat -s XC_Bench` 一条命令抓全。
 */
object BenchProbe {

    const val TAG = "XC_Bench"

    /**
     * 单调时钟（毫秒）。默认 `SystemClock.elapsedRealtime()`：含休眠，冷启动计时才准。
     * 单测注入假时钟即可完全脱离 Android 运行时。
     */
    @Volatile
    var clock: (() -> Long)? = null

    /** 日志出口。默认走 `Log.i`；单测注入收集器。 */
    @Volatile
    var logger: ((String) -> Unit)? = null

    /** Application.onCreate 首行的时刻；-1 表示还没打过。 */
    private var appStartMs: Long = -1L

    /** 只打一次的标记（首帧等），避免每个 overlay 各打一遍。 */
    private val emittedOnce = HashSet<String>()

    /** Application.onCreate 第一行调用：首屏口径的起点。 */
    fun onAppStart() {
        emittedOnce.clear()
        appStartMs = now()
        emit("app_start")
    }

    /**
     * 距 `Application.onCreate` 首行的毫秒数（v0.3.7，供门控日志的 `coldStartElapsedMs`）。
     *
     * **复用 `onAppStart()` 存下的那个时刻与同一个时钟**（默认 `SystemClock.elapsedRealtime()`），
     * 不新起计时器——否则"启动耗时"会出现第二套口径，现场两个数对不上时无法判定谁对。
     *
     * @return 毫秒数；`-1` = 还没调用过 [onAppStart]（调用方原样写出，不要当 0 用）
     */
    fun sinceAppStartMs(): Long {
        val start = appStartMs
        if (start < 0L) return -1L
        return now() - start
    }

    /**
     * 只打一次的时间点标记，输出「距 app_start 多少毫秒」。
     *
     * @return 本次是否真的打了（已打过返回 false，调用方可据此跳过后续工作）
     */
    fun markOnce(tag: String): Boolean {
        if (!emittedOnce.add(tag)) return false
        val start = appStartMs
        val elapsed = if (start >= 0) now() - start else -1L
        emit("$tag since_app_start=${elapsed}ms")
        return true
    }

    /** 打一个「从 sinceMs 到现在」的耗时（点选这类跨作用域的计时用）。 */
    fun markSince(tag: String, sinceMs: Long) {
        if (sinceMs <= 0L) return
        emit("$tag ${now() - sinceMs}ms")
    }

    /**
     * 包住一段同步逻辑并记录耗时。异常也照记（`finally`），
     * 否则「卡了 3 秒然后崩了」这种情况在日志里完全看不到。
     */
    fun <T> measure(tag: String, block: () -> T): T {
        val t0 = now()
        try {
            return block()
        } finally {
            emit("$tag ${now() - t0}ms")
        }
    }

    /** 当前时刻（供 FrameMeter 之类需要成对取时间的调用方复用同一时钟）。 */
    fun nowMs(): Long = now()

    /**
     * 打一条堆占用（r56b）：`堆已用 / 已申请 / 上限`。
     *
     * 为什么不用 `Debug.getMemoryInfo`：那是 ART 的精确值但只在设备上有；这里要的是
     * **导入各阶段的相对增量**，`Runtime` 三件套已经够用，且纯 JVM 可测（r56b 的
     * 内存归因就是先在 JVM 上量出来的）。绝对值和 PSS 不能互相替代，报告里分开列。
     */
    fun markHeap(tag: String) {
        val runtime = Runtime.getRuntime()
        val used = (runtime.totalMemory() - runtime.freeMemory()) / MB
        val total = runtime.totalMemory() / MB
        val max = runtime.maxMemory() / MB
        emit("$tag heap_used=${used}MB heap_total=${total}MB heap_max=${max}MB")
    }

    /** 直接写一条基准日志（帧率汇总这类「不是某段代码耗时」的指标用）。 */
    fun log(line: String) = emit(line)

    // ---- 搜索代理基线（方案 §2.2 / §8.3） ----

    data class SearchProxyResult(
        val features: Int,
        val fields: Int,
        val hits: Int,
        val elapsedMs: Long,
    )

    /**
     * 「搜索」这一项现在没有对应功能（r56d 才做 UI），不能编一个数字。
     *
     * 代理基线的定义：**一次全表全字段线性扫描**（前缀匹配）。它是一次搜索的
     * 下限成本——r56d 的属性索引若不能把它压下来，索引就白做了。终值表里
     * 这一行会同时列出「代理基线」和「真实搜索 UI」，两列并列，不混为一谈。
     */
    fun measureSearchProxy(
        features: List<MapFeature>,
        fields: List<String>,
        query: String,
    ): SearchProxyResult {
        val t0 = now()
        val hits = scanAllFields(features, fields, query)
        val ms = now() - t0
        emit("search_proxy features=${features.size} fields=${fields.size} hits=$hits ${ms}ms")
        return SearchProxyResult(features.size, fields.size, hits, ms)
    }

    /**
     * 全表线性扫描，**不提前退出**。
     *
     * 提前 return 会让「查到的第一个就命中」的查询快得离谱，测出来的是命中率
     * 而不是扫描成本。搜索基线要的是「最坏情况下扫完整个表」的代价。
     */
    fun scanAllFields(features: List<MapFeature>, fields: List<String>, query: String): Int {
        if (query.isEmpty() || fields.isEmpty() || features.isEmpty()) return 0
        var hits = 0
        for (feature in features) {
            val data = feature.extendedData
            for (field in fields) {
                val value = data[field] ?: continue
                if (value.startsWith(query, ignoreCase = true)) hits++
            }
        }
        return hits
    }

    /** 清空状态（单测与「重跑一次基线」用）。 */
    fun reset() {
        emittedOnce.clear()
        appStartMs = -1L
    }

    private fun now(): Long = clock?.invoke() ?: SystemClock.elapsedRealtime()

    private const val MB = 1024L * 1024L

    private fun emit(line: String) {
        val sink = logger
        if (sink != null) sink(line) else Log.i(TAG, line)
    }
}
