package com.example.xiaofucamera.core.render

/**
 * 一次渲染请求的视口快照（r56c 三级管线的输入）。
 *
 * 之所以要「快照」而不是构建时直接读 `mapView`：构建在后台线程跑，读 `mapView`
 * 会跨线程访问 View 状态；而且构建期间用户可能已经又拖了一下——那属于**另一个**
 * 请求（新 requestId），旧请求必须按旧视口建完就丢，不能混着用。
 *
 * @param bounds 已外扩的视口 bbox（[GeoBounds.expand]，方案口径 10%）
 */
data class RenderViewport(
    val centerLat: Double,
    val centerLon: Double,
    val zoom: Double,
    val widthPx: Int,
    val heightPx: Int,
    val bounds: GeoBounds,
)

/**
 * 视口变化防抖（r56c 方案 §6.5）。
 *
 * ## 为什么必须防抖
 *
 * 手指拖动时 `onScroll` 每帧都来（60 次/秒）。如果每次都重建 1 万要素的分桶快照，
 * 构建速度永远追不上事件速度，队列越积越多、界面越来越旧——比不优化更糟。
 *
 * ## 为什么不抄对照项目的 4s
 *
 * 方案 §3.2 已裁定：4s 的视觉滞后在外业「要看清图斑边界」的场景不可接受。
 * 这里取 250ms（区间 200~300 的中值）：手停下 250ms 后重建，感知上是"松手就清晰"。
 *
 * 时钟由外部注入（`nowMs`），所以「249ms 不重建 / 250ms 重建」可以在 JVM 单测里钉死，
 * 不靠 sleep 赌时序。
 */
class RenderDebounce(private val windowMs: Long = DEBOUNCE_MS) {

    private var lastChangeMs = Long.MIN_VALUE
    private var armed = false

    /** 视口发生变化：重置窗口。 */
    fun onChanged(nowMs: Long) {
        lastChangeMs = nowMs
        armed = true
    }

    /**
     * 到点了吗？返回 true 时**自动解除武装**（一次变化只触发一次重建），
     * 否则每次 draw 都会再触发一轮构建。
     */
    fun poll(nowMs: Long): Boolean {
        if (!armed) return false
        if (nowMs - lastChangeMs < windowMs) return false
        armed = false
        return true
    }

    /** 是否还有未到点的变化（供测试与日志）。 */
    val pending: Boolean get() = armed

    companion object {
        /** 防抖窗口（ms）：方案 §6.5 定值。 */
        const val DEBOUNCE_MS = 250L
    }
}

/**
 * 分块边界（r56c 方案 §6.1 L1 / §6.2 L2）。
 *
 * L1 要在 300ms 预算内先把「能建的」推上屏，剩下的转 L2 后台补全。
 * 由于单块构建耗时与要素数成正比，实现上按**要素数**切块：
 * 每块建完就整体 swap 一次快照，用户看到的是「逐块变清晰」，
 * 而不是「白屏等到全部建完」。
 *
 * 纯函数，单测钉死边界（不重不漏、最后一块不越界）。
 */
object ChunkPlanner {

    /**
     * @param total 可见要素数
     * @param chunkSize 每块要素数（≤0 视为不分块）
     * @return 每块的 `[from, to)` 边界
     */
    fun boundaries(total: Int, chunkSize: Int): List<IntArray> {
        if (total <= 0) return emptyList()
        if (chunkSize <= 0 || chunkSize >= total) return listOf(intArrayOf(0, total))
        val out = ArrayList<IntArray>((total + chunkSize - 1) / chunkSize)
        var from = 0
        while (from < total) {
            val to = (from + chunkSize).coerceAtMost(total)
            out.add(intArrayOf(from, to))
            from = to
        }
        return out
    }
}
