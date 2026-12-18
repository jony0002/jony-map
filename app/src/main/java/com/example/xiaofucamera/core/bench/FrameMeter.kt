package com.example.xiaofucamera.core.bench

/**
 * 帧时统计（r56a）：环形缓冲 + P50/P90/jank%。
 *
 * 只统计**真实发生过的帧**——地图静止时 osmdroid 不重绘，这里就一条样本都不进，
 * 与红线 A3「按需 invalidate」一致，不会因为测量本身把 App 变成 60fps 常亮。
 *
 * jank 口径与 `dumpsys gfxinfo` 对齐：单帧 > 16.67ms 记 jank（60Hz 预算）。
 * 用整数比较 `ms * 100 > 1667`，避免浮点在边界上抖动。
 */
class FrameStats(private val capacity: Int = 240) {

    init {
        require(capacity > 0) { "capacity must be > 0" }
    }

    private val samples = LongArray(capacity)
    private var size = 0
    private var next = 0

    /**
     * 同一帧内多个 overlay 都会调用 [onFrame]，靠 `View.getDrawingTime()`
     * 去重——同一帧里所有 View 拿到的是同一个值。比"距上次 < 8ms 就算同帧"
     * 可靠，也不会在高刷屏上误杀。
     */
    private var lastDrawingTime = Long.MIN_VALUE
    private var lastFrameAtMs = -1L

    /**
     * @return 本次是否真的记了一帧（首帧、同帧重复都返回 false）
     */
    fun onFrame(drawingTime: Long, nowMs: Long): Boolean {
        if (drawingTime == lastDrawingTime) return false
        val first = lastDrawingTime == Long.MIN_VALUE
        lastDrawingTime = drawingTime
        if (first || lastFrameAtMs < 0L) {
            lastFrameAtMs = nowMs
            return false
        }
        // 切后台再回来会有一个几秒的间隔，不 clamp 会把 max 拉成 8000ms、
        // 把 jank% 拉高，测出来的不是渲染性能而是用户切了下应用。
        val delta = (nowMs - lastFrameAtMs).coerceIn(0L, MAX_FRAME_MS)
        lastFrameAtMs = nowMs
        record(delta)
        return true
    }

    fun record(frameMs: Long) {
        samples[next] = frameMs
        next = (next + 1) % capacity
        if (size < capacity) size++
    }

    data class Snapshot(
        val samples: Int,
        val p50Ms: Long,
        val p90Ms: Long,
        val maxMs: Long,
        val jankPercent: Int,
    )

    fun snapshot(): Snapshot {
        if (size == 0) return Snapshot(0, 0L, 0L, 0L, 0)
        val sorted = LongArray(size)
        System.arraycopy(samples, 0, sorted, 0, size)
        sorted.sort()
        var jank = 0
        for (i in 0 until size) {
            if (samples[i] * 100L > JANK_THRESHOLD_MS * 100L) jank++
        }
        return Snapshot(
            samples = size,
            p50Ms = percentile(sorted, 50),
            p90Ms = percentile(sorted, 90),
            maxMs = sorted[size - 1],
            jankPercent = jank * 100 / size,
        )
    }

    /** 清空（同时重置帧去重，下一次 onFrame 会被当作首帧丢弃）。 */
    fun reset() {
        size = 0
        next = 0
        lastDrawingTime = Long.MIN_VALUE
        lastFrameAtMs = -1L
    }

    private fun percentile(sorted: LongArray, p: Int): Long {
        // nearest-rank：index = ceil(p/100 * n) - 1
        val idx = ((sorted.size * p + 99) / 100 - 1).coerceIn(0, sorted.size - 1)
        return sorted[idx]
    }

    companion object {
        /** 60Hz 一帧的预算（ms）。 */
        const val JANK_THRESHOLD_MS = 16L

        /** 单帧上限：超过它按 1000ms 计，避免后台切回污染统计。 */
        const val MAX_FRAME_MS = 1000L
    }
}

/**
 * 全局帧统计入口。
 *
 * 为什么是单例：每帧只有一份时间轴，每个 [com.example.xiaofucamera.presentation.screen.FeatureOverlay]
 * 各持一个 FrameStats 会得到「按图层数倍放大的样本量」和互相打架的 lastDrawingTime。
 */
object FrameMeter {

    /** 每积累这么多帧打一条汇总（60fps ≈ 2 秒一条，日志量可控）。 */
    private const val REPORT_EVERY = 120

    private val stats = FrameStats()
    private var sinceReport = 0

    /** 在绘制末尾调用；`drawingTime` 传 `mapView.drawingTime`。 */
    fun onFrame(drawingTime: Long) {
        if (!stats.onFrame(drawingTime, BenchProbe.nowMs())) return
        sinceReport++
        if (sinceReport < REPORT_EVERY) return
        val s = stats.snapshot()
        BenchProbe.log(
            "frame_stats samples=${s.samples} p50=${s.p50Ms}ms p90=${s.p90Ms}ms " +
                "max=${s.maxMs}ms jank=${s.jankPercent}%"
        )
        sinceReport = 0
        // 分段统计：不 reset 的话，冷启动前几帧的慢帧会永久拉高整段均值，
        // 而我们要看的是「稳定后平移缩放的帧率」。
        stats.reset()
    }

    fun reset() {
        stats.reset()
        sinceReport = 0
    }
}
