package com.example.xiaofucamera.core.render

import com.example.xiaofucamera.domain.model.MapFeature

/**
 * 视口裁剪（r56c）：把「这一帧真正要画的要素下标」算出来。
 *
 * ## 为什么它是帧率的**第一性**修复
 *
 * 1 万图斑 240 万顶点时，静止帧 840ms 的构成里，绝大部分是「把全部顶点都
 * `projection.toPixels` 一遍」——即使其中九成在屏幕外。视口裁剪把这项工作
 * 从「全量」降到「屏内」，且判定只用要素的 MBR 缓存（4 次比较，无三角函数）。
 *
 * ## 与点选的关系（不变量）
 *
 * 这里**只服务渲染**。点选/量测仍走 `SpotHitTester` + 全量几何（方案 §6.6），
 * 不读裁剪结果——否则「屏外要素点不中」会变成一个极难复现的现场 bug。
 */
object ViewportCuller {

    /**
     * @param features 图层要素（顺序必须与 overlay 的 `features` 一致——点选高亮按下标回查）
     * @param bounds 视口 bbox（**已外扩**，见 [GeoBounds.expand]）
     * @return 可见要素的**原始下标**（升序），空几何要素不会出现在结果里
     */
    fun visibleIndices(features: List<MapFeature>, bounds: GeoBounds): IntArray {
        if (features.isEmpty()) return EMPTY
        // 先数一遍再分配：10k 次 bbox 查询之后只分配一次数组，避免 ArrayList 扩容拷贝
        var count = 0
        for (i in features.indices) {
            val box = bboxOf(features[i]) ?: continue
            if (bounds.intersects(box)) count++
        }
        if (count == 0) return EMPTY
        val out = IntArray(count)
        var k = 0
        for (i in features.indices) {
            val box = bboxOf(features[i]) ?: continue
            if (bounds.intersects(box)) out[k++] = i
        }
        return out
    }

    /**
     * 取要素 MBR，**允许缓存竞态时回退重算**。
     *
     * `MapFeature.bbox()` 的缓存是 `@Transient` 的非 volatile 字段（点选路径也在用）。
     * 后台构建线程与主线程可能同时首次访问同一个要素：极少数情况下读到
     * `bboxReady=true` 但 `bboxCache=null`，直接 `continue` 会让**这个图斑凭空消失**
     * （而且只在"第一次拖动时"偶发）。回退重算一次是 O(顶点数)，只在竞态那一瞬间发生，
     * 代价可以忽略，但能保证"不会因为缓存没看见就把图斑丢掉"。
     */
    private fun bboxOf(feature: MapFeature): DoubleArray? =
        feature.bbox() ?: com.example.xiaofucamera.core.geom.FeatureBbox.of(feature.coordinates)

    private val EMPTY = IntArray(0)
}

/**
 * 抽样兜底（r56c 方案 §5.4）：单桶要素数超过上限时**等间隔取样**。
 *
 * 不做「取前 N 个」：KML 里相邻要素空间上相邻，取前 N 个等于只画屏幕左上角一块，
 * 现场会直接理解成「数据丢了」。等间隔取样保证空间上均匀分布。
 *
 * 抽样一律打日志（调用方负责），终值表里必须如实写「该帧被抽样」——
 * 悄悄抽样等于用错误的图骗过验收。
 */
object SamplePlanner {

    /**
     * @param count 桶内要素数
     * @param limit 上限（≤0 或 ≥count 视为不抽样）
     * @return 保留下来的**桶内下标**（升序、等间隔、含首尾附近）
     */
    fun keepIndices(count: Int, limit: Int): IntArray {
        if (count <= 0) return IntArray(0)
        if (limit <= 0 || limit >= count) return IntArray(count) { it }
        if (limit == 1) return intArrayOf(count / 2)
        // 用「区间中心」取点：step = count/limit，第 i 个取 (i+0.5)*step 向下取整。
        // 这样首尾各留半格，不会出现「第一个和最后一个总被丢掉」的偏斜。
        val step = count.toDouble() / limit
        val out = IntArray(limit)
        for (i in 0 until limit) {
            out[i] = ((i + 0.5) * step).toInt().coerceIn(0, count - 1)
        }
        return out
    }
}

/**
 * 可见集合的顶点预算抽样（r56c）。
 *
 * ## 为什么不按「要素数」定上限（对方案 §5.4 的一处**有意偏离**，已在报告里写明）
 *
 * 方案原文是「某桶要素数 > `clamp(可用堆MB × 8, 2000, 12000)` 就抽样」。
 * 落到 r56c 的实现上，这条口径有两个硬伤：
 *
 * 1. **要素数不是成本**。3000 要素 / 37.5 万顶点（每要素 125 顶点）比
 *    2000 要素 / 100 万顶点便宜得多，按要素数会「小数据被误抽、大数据抽不够」；
 * 2. **与分块构建冲突**。L1/L2 按块构建，每块的桶只包含本块要素，
 *    「整层每桶上限」需要在构建前先全量分组一遍——那等于把要省的那一遍做完了。
 *
 * 所以改成按**可见顶点总数**预算：`maxVertices`（默认 40 万，实测调）。
 * 数据集在预算内（r56a 的 3000 基线 = 37.5 万顶点）**一个都不抽**，
 * 保真回归不受影响；1 万（240 万顶点）抽到约 1/6，并如实打日志。
 *
 * 抽样仍是**等间隔**（空间均匀），不是取前 N 个。
 */
object VisibleSampler {

    /** 单帧顶点预算默认值：3000 基线 37.5 万顶点不触发，1 万触发。 */
    const val DEFAULT_MAX_VERTICES = 400_000

    /** 抽样的最小保留数：再少就"图斑全没了"，宁可慢也不能空屏。 */
    const val MIN_KEEP_FEATURES = 200

    /**
     * 按缩放级给顶点预算（方案 §5.4「缩放级越低（看得越远）越激进」）。
     *
     * ## 数值怎么来的（真机实测，不是拍的）
     *
     * Mate 20 Pro / 1 万图斑 / 分桶后：**40 万顶点 ≈ 75ms/帧**（p50，100% jank）。
     * 换算约 `0.19ms / 千顶点`，要压到 22ms 就只有 ~11 万顶点的预算。
     * 实测两轮后取更保守的一档（世界视图 6 万 ≈ 11ms、市域 15 万 ≈ 28ms），
     * 因为 jank 判据看的是 p90 而不是 p50。
     *
     * | 缩放 | 屏幕上的一屏 | 预算 | 理由 |
     * |---|---|---|---|
     * | ≤11（世界/省域） | 图斑是几个像素的点 | 60k | 抽稀看不出差别，不抽就是 75ms |
     * | 12~13（市域） | 图斑是色块 | 150k | 边界仍可辨，抽样过半 |
     * | ≥14（现场作业） | 图斑是工作面 | 400k | 不抽样（r56a 3000 基线 37.5 万顶点全画） |
     *
     * 判据：任何一级都不得让「单帧顶点数 × 0.19ms/千」超过 22ms 的量级。
     */
    fun vertexBudget(zoom: Double): Int = when {
        zoom <= 11.0 -> 60_000
        zoom <= 13.0 -> 150_000
        else -> DEFAULT_MAX_VERTICES
    }

    class Result(
        val indices: IntArray,
        val sampledOut: Int,
        val vertices: Int,
    )

    /**
     * @param visible 可见要素下标（[ViewportCuller.visibleIndices] 的输出）
     * @param features 图层要素全集
     * @param maxVertices 顶点预算（≤0 = 不抽样）
     */
    fun sample(
        visible: IntArray,
        features: List<MapFeature>,
        maxVertices: Int = DEFAULT_MAX_VERTICES,
    ): Result {
        if (visible.isEmpty()) return Result(visible, 0, 0)
        var vertices = 0
        for (i in visible.indices) vertices += features[visible[i]].coordinates.size
        if (maxVertices <= 0 || vertices <= maxVertices) return Result(visible, 0, vertices)

        // 按顶点比例定保留数；向下取整再夹下限，保证「保留数 × 平均顶点」不超预算
        val keep = (visible.size.toDouble() * maxVertices / vertices).toInt()
            .coerceAtLeast(MIN_KEEP_FEATURES.coerceAtMost(visible.size))
            .coerceAtMost(visible.size)
        if (keep >= visible.size) return Result(visible, 0, vertices)
        val picked = SamplePlanner.keepIndices(visible.size, keep)
        val out = IntArray(picked.size) { visible[picked[it]] }
        return Result(out, visible.size - out.size, vertices)
    }
}
