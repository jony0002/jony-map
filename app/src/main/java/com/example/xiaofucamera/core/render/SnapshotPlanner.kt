package com.example.xiaofucamera.core.render

import com.example.xiaofucamera.core.symbol.SymbolResolver
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.SymbolSet

/**
 * 屏幕投影抽象——把 osmdroid 的 `Projection` 从纯 JVM 逻辑里隔开。
 *
 * 规划器（[SnapshotPlanner]）只认识「经纬度 → 屏幕像素」这一个动作，
 * 于是「分桶是否正确 / 子路径有没有串线 / 抽样是否均匀」这些**会画错**的逻辑
 * 全部能在 JVM 单测里断言，不需要模拟器、不需要真机。
 */
fun interface ScreenProjector {
    /** 写入 `out[0] = x, out[1] = y`（out 由调用方复用，禁止保存引用）。 */
    fun project(latitude: Double, longitude: Double, out: FloatArray)
}

/**
 * 一个桶的屏幕坐标命令流（纯数据，**不含任何 Android 类型**）。
 *
 * `coords` 是 `x0,y0,x1,y1,…` 的扁平数组；`starts` 记录每个子路径的起点（float 下标）。
 * 子路径的语义由 [RenderStyleKey.drawMode] 决定：
 * - [DrawMode.BUCKET]：每个子路径 = 一个要素（**必须 moveTo 起新路径**，否则会连出假线）；
 * - [DrawMode.DASHED]：每个子路径 = 一个要素（绘制端逐要素落笔）；
 * - [DrawMode.POINT_MARK]：每个子路径 = 一个点（两个 float）。
 */
class ScreenGeometry(
    val key: RenderStyleKey,
    val coords: FloatArray,
    val starts: IntArray,
    /** 本几何覆盖的要素数（≠ 子路径数：一个多部件点要素会出多个子路径）。 */
    val featureCount: Int,
) {
    /** 子路径数。 */
    val subPathCount: Int get() = starts.size

    /** 顶点数（float 对数）。 */
    val vertexCount: Int get() = coords.size / 2
}

/** 规划结果：按落笔方式分成三类，绘制端一次遍历即可。 */
class RenderPlan(
    val buckets: List<ScreenGeometry>,
    val dashed: List<ScreenGeometry>,
    val marks: List<ScreenGeometry>,
    /** 实际参与规划的要素数（裁剪后）。 */
    val plannedFeatures: Int,
    /** 被抽样丢掉的要素数（0 = 未抽样）。 */
    val sampledOut: Int,
    /** 是否因请求号变化而提前中止（L3 取消）。 */
    val cancelled: Boolean,
) {
    val bucketCount: Int get() = buckets.size + dashed.size + marks.size
    val totalVertices: Int
        get() = buckets.sumOf { it.vertexCount } +
            dashed.sumOf { it.vertexCount } +
            marks.sumOf { it.vertexCount }
}

/**
 * 快照规划器（r56c）：**要素下标 → 分桶屏幕几何**。
 *
 * 全流程无 Android 依赖、无 IO、无锁；同一个输入逐位可复现（单测的立身之本）。
 *
 * ## 三个必须写死的例外（方案 §5.2，保真硬要求）
 *
 * | 例外 | 原因 | 落地 |
 * |---|---|---|
 * | 虚线段不进桶 | `DashPathEffect` 相位沿 Path 连续推进，合并后接缝处跳相 | 归 [RenderPlan.dashed]，逐要素画 |
 * | 圆点不进桶 | r55b 已确认换 Path 抗锯齿差一档 | 归 [RenderPlan.marks]，逐点 `drawCircle` |
 * | 图标点不合并 | `Drawable.draw` 无法进 Path | 归 [RenderPlan.marks]，逐点画 |
 */
object SnapshotPlanner {

    /**
     * @param features 图层要素全集（[indices] 是它的下标）
     * @param indices 已裁剪的可见要素下标（[ViewportCuller.visibleIndices] 的输出）
     * @param symbol 图层符号（null = 老图层，走 r52 等值算式）
     * @param defaultColor 图层主色
     * @param density 屏幕密度（`ResolvedSymbol` 已在解析时换成 px，这里只透传）
     * @param projector 投影（绘制端传 osmdroid 适配器，单测传线性假投影）
     * @param sampleLimit 单桶要素上限（≤0 = 不抽样）
     * @param shouldCancel 每 5 个要素查一次（L3 请求号取消），null = 不取消
     */
    fun plan(
        features: List<MapFeature>,
        indices: IntArray,
        symbol: SymbolSet?,
        defaultColor: Int,
        density: Float,
        projector: ScreenProjector,
        sampleLimit: Int = 0,
        shouldCancel: (() -> Boolean)? = null,
    ): RenderPlan {
        if (indices.isEmpty()) return EMPTY_PLAN

        // 投影输出的复用数组：**必须是局部变量**——放 object 字段会让并发的两个图层
        // 构建互相踩坐标（表现为"图斑偶尔跳到屏幕角落"，且只在多图层同时重建时复现）。
        val scratch = FloatArray(2)

        // ---- 第一遍：解析符号 + 按桶键归组 ----
        // 用 LinkedHashMap 而不是 HashMap：桶的产出顺序必须稳定，否则同一份数据
        // 两次构建的 Path 顺序不同，「像素 diff 对比」会因绘制顺序抖动而假红。
        val groups = LinkedHashMap<RenderStyleKey, MutableList<Int>>()
        var cancelled = false
        for (k in indices.indices) {
            if (shouldCancel != null && k % CANCEL_CHECK_STRIDE == 0 && shouldCancel()) {
                cancelled = true
                break
            }
            val feature = features[indices[k]]
            if (feature.coordinates.isEmpty()) continue
            val resolved = SymbolResolver.resolve(symbol, feature, defaultColor, density)
            val key = RenderStyleKey.of(feature.type, resolved)
            groups.getOrPut(key) { ArrayList() }.add(indices[k])
        }
        if (cancelled) {
            return RenderPlan(emptyList(), emptyList(), emptyList(), 0, 0, true)
        }

        // ---- 第二遍：逐桶投影（抽样发生在投影之前，省掉的工作是真的省掉）----
        val buckets = ArrayList<ScreenGeometry>()
        val dashed = ArrayList<ScreenGeometry>()
        val marks = ArrayList<ScreenGeometry>()
        var planned = 0
        var sampledOut = 0

        for ((key, members) in groups) {
            val keep = SamplePlanner.keepIndices(members.size, sampleLimit)
            if (keep.size < members.size) sampledOut += members.size - keep.size
            val buffer = GeoBuffer()
            for (i in keep.indices) {
                val feature = features[members[keep[i]]]
                when (key.drawMode) {
                    // 点：一个坐标一个子路径（多部件点要素出多个标记）
                    DrawMode.POINT_MARK -> {
                        for (c in feature.coordinates) {
                            projector.project(c.latitude, c.longitude, scratch)
                            buffer.begin()
                            buffer.add(scratch[0], scratch[1])
                        }
                    }
                    // 线/面：一个要素一个子路径
                    DrawMode.BUCKET, DrawMode.DASHED -> {
                        buffer.begin()
                        for (c in feature.coordinates) {
                            projector.project(c.latitude, c.longitude, scratch)
                            buffer.add(scratch[0], scratch[1])
                        }
                    }
                }
                planned++
            }
            if (buffer.isEmpty()) continue
            val geometry = buffer.toGeometry(key, keep.size)
            when (key.drawMode) {
                DrawMode.BUCKET -> buckets.add(geometry)
                DrawMode.DASHED -> dashed.add(geometry)
                DrawMode.POINT_MARK -> marks.add(geometry)
            }
        }

        return RenderPlan(buckets, dashed, marks, planned, sampledOut, false)
    }

    /**
     * L3 取消的检查间隔：方案口径「每 5 个要素查一次」。
     *
     * 每次查是一次 `AtomicLong` 读（纳秒级），5 个要素的投影是微秒级，
     * 比例合理；间隔再小会变成「为了取消而测取消」。
     */
    const val CANCEL_CHECK_STRIDE = 5

    private val EMPTY_PLAN = RenderPlan(emptyList(), emptyList(), emptyList(), 0, 0, false)
}

/**
 * 可增长的 float 缓冲（x,y 交替）——避免每个顶点分配 `Point`/`FloatArray`。
 *
 * 1 万图斑 240 万顶点时，如果每顶点一个对象，光临时垃圾就是 240 万 × 16B ≈ 38MB/次重建，
 * 拖动时 4 次/秒就是 150MB/s 的分配速率，GC 会被打成 840ms 那一档的帮凶。
 */
internal class GeoBuffer {

    private var data = FloatArray(INITIAL_CAPACITY)
    private var size = 0
    private var starts = IntArray(INITIAL_PATHS)
    private var pathCount = 0

    fun begin() {
        if (pathCount == starts.size) starts = starts.copyOf(starts.size * 2)
        starts[pathCount++] = size
    }

    fun add(x: Float, y: Float) {
        if (size + 2 > data.size) data = data.copyOf(data.size * 2)
        data[size++] = x
        data[size++] = y
    }

    fun isEmpty(): Boolean = size == 0

    fun toGeometry(key: RenderStyleKey, featureCount: Int): ScreenGeometry = ScreenGeometry(
        key = key,
        coords = data.copyOf(size),
        starts = starts.copyOf(pathCount),
        featureCount = featureCount,
    )

    private companion object {
        const val INITIAL_CAPACITY = 512
        const val INITIAL_PATHS = 32
    }
}
