package com.example.xiaofucamera.presentation.screen.render

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.example.xiaofucamera.core.bench.BenchProbe
import com.example.xiaofucamera.core.render.ChunkPlanner
import com.example.xiaofucamera.core.render.GeoBounds
import com.example.xiaofucamera.core.render.MercatorProjector
import com.example.xiaofucamera.core.render.RenderDebounce
import com.example.xiaofucamera.core.render.RenderViewport
import com.example.xiaofucamera.core.render.ScreenProjector
import com.example.xiaofucamera.core.render.SnapshotPlanner
import com.example.xiaofucamera.core.render.VisibleSampler
import com.example.xiaofucamera.core.render.ViewportCuller
import com.example.xiaofucamera.domain.model.LabelSpec
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.SymbolSet
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/**
 * 一个图层在管线里的渲染目标。
 *
 * 用回调 [apply] 而不是直接持有 `FeatureOverlay`：管线属于调度层，
 * 不应该反向依赖具体 overlay 类型（相机页缩略图以后接同一条管线时不用改这里）。
 */
class RenderTarget(
    val layerName: String,
    val features: List<MapFeature>,
    val symbol: SymbolSet?,
    val label: LabelSpec?,
    val defaultColor: Int,
    val symbolHash: Int,
    val apply: (LayerRenderSnapshot) -> Unit,
)

/**
 * r56c 三级渲染管线（调度层）。
 *
 * ## 为什么必须有它
 *
 * r56b 真机 1 万图斑的静止帧 **840ms**，根因是「每次 `onDraw` 都把 2.4M 顶点
 * 重新投影 + 重建成 Path」，全部发生在**主线程**。主线程被绘制占满的直接后果
 * 是点选 1785ms（`onDown` → `onSingleTapUp` 之间就隔了 889ms）。
 *
 * 所以核心不是"把绘制写快一点"，而是**把几何构建搬离主线程**：
 *
 * | 级别 | 职责 | 落地 |
 * |---|---|---|
 * | L1 视口优先 | 只建视口内要素，按块推上屏（300ms 内先看到大部分） | [ChunkPlanner] 分块，每块建完即 swap |
 * | L2 后台补全 | 剩余块在单线程后台继续建，完成一块合并一块 | 单线程池 + 原子替换 |
 * | L3 请求号取消 | 视口一变，旧请求立即作废（每 5 要素查一次） | [AtomicLong] + [SnapshotPlanner] 的 `shouldCancel` |
 *
 * 主线程只做：读一次视口（标定投影）→ 收快照 → `invalidate()`。
 *
 * ## 防抖
 *
 * 视口变化（onScroll/onZoom）只重置 250ms 窗口；到点才真正构建（[RenderDebounce]）。
 * 拖动期间旧快照靠 `canvas.translate` 平移，逐像素等价，不重建。
 */
class LayerRenderPipeline(
    private val mapView: MapView,
    private val density: Float,
    private val onInvalidate: () -> Unit,
    private val maxVerticesPerFrame: Int = VisibleSampler.DEFAULT_MAX_VERTICES,
    private val clock: () -> Long = { SystemClock.elapsedRealtime() },
) {

    private val mainHandler = Handler(Looper.getMainLooper())

    /**
     * 单线程 + 有界队列 40（方案 §6.2 的 LRU 40）。
     *
     * 超限时丢**最旧**的任务：新视口永远比旧视口值得算。
     * （旧任务本身也会因 requestId 不匹配而自我了断，这里是双保险。）
     */
    private val executor = ThreadPoolExecutor(
        1, 1, 0L, TimeUnit.MILLISECONDS,
        ArrayBlockingQueue<Runnable>(MAX_QUEUED_TASKS),
        { r -> Thread(r, "XC-Render").apply { priority = Thread.NORM_PRIORITY - 1 } },
        ThreadPoolExecutor.DiscardOldestPolicy(),
    )

    private val debounce = RenderDebounce()
    private val requestSeq = AtomicLong(0)

    @Volatile
    private var currentRequest = 0L

    @Volatile
    private var targets: List<RenderTarget> = emptyList()

    /** 视口拍不出来时的重试次数（布局未完成 / 地图未就绪）。 */
    private var retriesLeft = CAPTURE_RETRIES

    private val debouncedRebuild = Runnable { requestNow() }

    /** 图层结构变化（增删/可见性/符号/标注）：换目标并立即重建。 */
    fun setTargets(list: List<RenderTarget>) {
        targets = list
        requestNow()
    }

    /** 视口变化（拖动/缩放）：防抖后重建。 */
    fun onViewportChanged() {
        debounce.onChanged(clock())
        mainHandler.removeCallbacks(debouncedRebuild)
        mainHandler.postDelayed(debouncedRebuild, RenderDebounce.DEBOUNCE_MS)
    }

    /**
     * 立即重建（首次进入、图层变化、防抖到点）。
     *
     * **必须在主线程调用**：要读 `mapView.projection` 做投影标定。
     */
    fun requestNow() {
        mainHandler.removeCallbacks(debouncedRebuild)
        val captured = capture()
        if (captured == null) {
            // 布局还没完成（width=0）或地图状态尚未就绪：重试而不是静默放弃。
            // 放弃的后果是「地图页一片空白」——因为 awaitsSnapshot 的大图层宁可空着也不逐要素画。
            if (retriesLeft > 0) {
                retriesLeft--
                mainHandler.postDelayed({ requestNow() }, CAPTURE_RETRY_MS)
            }
            return
        }
        retriesLeft = CAPTURE_RETRIES
        val id = requestSeq.incrementAndGet()
        currentRequest = id
        executor.execute { build(id, captured.viewport, captured.projector) }
    }

    /** 页面销毁：停掉后台线程与待执行任务（不做的话会泄漏 MapView）。 */
    fun shutdown() {
        currentRequest = -1
        mainHandler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
        targets = emptyList()
    }

    // ---------------------------------------------------------------- 内部

    private class Captured(val viewport: RenderViewport, val projector: ScreenProjector)

    /**
     * 在主线程拍一份「视口 + 投影」快照。
     *
     * 投影标定用两个真实点：视口中心，以及中心 + 10% 经度跨度。
     * 两点间距约屏宽的 1/10（≈100px），比例足够稳；比"拿两个相邻像素"抗噪。
     */
    private fun capture(): Captured? {
        if (mapView.width <= 0 || mapView.height <= 0) return null
        val center = mapView.mapCenter ?: return null
        val box = runCatching { mapView.boundingBox }.getOrNull() ?: return null
        val lonSpan = (box.lonEast - box.lonWest)
        if (!lonSpan.isFinite() || lonSpan <= 0.0) return null

        val projection = mapView.projection
        val p0 = projection.toPixels(GeoPoint(center.latitude, center.longitude), null) ?: return null
        val dLon = lonSpan * PROBE_SPAN_RATIO
        val p1 = projection.toPixels(GeoPoint(center.latitude, center.longitude + dLon), null) ?: return null
        val projector = MercatorProjector.calibrate(
            lat0 = center.latitude,
            lon0 = center.longitude,
            anchorX = p0.x.toDouble(),
            anchorY = p0.y.toDouble(),
            probeX = p1.x.toDouble(),
            probeLonDelta = dLon,
        ) ?: return null

        val bounds = GeoBounds(
            minLat = box.latSouth,
            minLon = box.lonWest,
            maxLat = box.latNorth,
            maxLon = box.lonEast,
        ).expand(VIEWPORT_EXPAND_RATIO)

        return Captured(
            viewport = RenderViewport(
                centerLat = center.latitude,
                centerLon = center.longitude,
                zoom = mapView.zoomLevelDouble,
                widthPx = mapView.width,
                heightPx = mapView.height,
                bounds = bounds,
            ),
            projector = projector,
        )
    }

    /** 后台线程：按目标逐层、按块构建；每块建完就原子替换一次。 */
    private fun build(id: Long, viewport: RenderViewport, projector: ScreenProjector) {
        val snapshotTargets = targets
        for (target in snapshotTargets) {
            if (id != currentRequest) return
            val startedAt = clock()

            val visible = ViewportCuller.visibleIndices(target.features, viewport.bounds)
            // 顶点预算按缩放级走：世界视图抽稀到 10 万顶点，现场作业级不抽（方案 §5.4）
            val budget = maxVerticesPerFrame.coerceAtMost(VisibleSampler.vertexBudget(viewport.zoom))
            val sampled = VisibleSampler.sample(visible, target.features, budget)
            val culledOut = target.features.size - visible.size

            val chunks = ChunkPlanner.boundaries(sampled.indices.size, CHUNK_FEATURES)
            if (chunks.isEmpty()) {
                val empty = LayerRenderSnapshot(
                    requestId = id,
                    centerLat = viewport.centerLat, centerLon = viewport.centerLon,
                    zoom = viewport.zoom, widthPx = viewport.widthPx, heightPx = viewport.heightPx,
                    buckets = emptyList(), dashed = emptyList(), marks = emptyList(),
                    featureCount = 0, culledOut = culledOut, sampledOut = sampled.sampledOut,
                    buildMs = 0L, complete = true, label = target.label, symbolHash = target.symbolHash,
                )
                post(id) { target.apply(empty); onInvalidate() }
                continue
            }

            val accumulator = SnapshotAccumulator()
            for (ci in chunks.indices) {
                if (id != currentRequest) return
                val range = chunks[ci]
                val slice = sampled.indices.copyOfRange(range[0], range[1])
                val plan = SnapshotPlanner.plan(
                    features = target.features,
                    indices = slice,
                    symbol = target.symbol,
                    defaultColor = target.defaultColor,
                    density = density,
                    projector = projector,
                    // 抽样已在 VisibleSampler 按顶点预算做过；这里不再按桶二次抽
                    sampleLimit = 0,
                    shouldCancel = { id != currentRequest },
                )
                if (plan.cancelled) return
                accumulator.add(plan)

                val complete = ci == chunks.lastIndex
                val snapshot = accumulator.toSnapshot(
                    id = id,
                    viewport = viewport,
                    culledOut = culledOut,
                    sampledOut = sampled.sampledOut,
                    buildMs = clock() - startedAt,
                    complete = complete,
                    label = target.label,
                    symbolHash = target.symbolHash,
                )
                post(id) {
                    target.apply(snapshot)
                    onInvalidate()
                    BenchProbe.log(
                        "snapshot layer=${target.layerName} req=$id buckets=${snapshot.bucketCount} " +
                            "features=${snapshot.featureCount} culled=$culledOut " +
                            "sampled=${snapshot.sampledOut} verts=${sampled.vertices} " +
                            "ms=${snapshot.buildMs} complete=$complete " +
                            "zoom=${viewport.zoom} center=${viewport.centerLat},${viewport.centerLon}" +
                            describeBuckets(snapshot)
                    )
                }
            }
        }
    }

    /** 回主线程落地；请求号已变则整块丢弃（L3 的最后一环）。 */
    private fun post(id: Long, block: () -> Unit) {
        mainHandler.post { if (id == currentRequest) block() }
    }

    /**
     * r56c 诊断：把每个桶的类型/颜色/线宽/要素数/屏幕包围盒打出来。
     *
     * 「分桶后图斑整层不显示」这类问题，只看 features/verts 计数是查不出来的——
     * 必须看到 Path 的包围盒到底落在哪（空路径 / 飞出屏幕 / 颜色透明，三种病因
     * 计数完全一样）。仅在重建完成时调用一次，不进绘制循环。
     */
    private fun describeBuckets(snapshot: LayerRenderSnapshot): String {
        val sb = StringBuilder()
        snapshot.buckets.take(4).forEach { b ->
            val r = android.graphics.RectF()
            b.path.computeBounds(r, true)
            sb.append(" [B:").append(b.key.type)
                .append('/').append(Integer.toHexString(b.key.strokeColor))
                .append('/').append(b.key.strokeWidthPx)
                .append('/').append(b.key.lineType)
                .append("/n=").append(b.features)
                .append("/r=").append(r.left.toInt()).append(',').append(r.top.toInt())
                .append(',').append(r.right.toInt()).append(',').append(r.bottom.toInt())
                .append(']')
        }
        snapshot.dashed.take(2).forEach { d ->
            sb.append(" [D:").append(d.key.type).append("/n=").append(d.paths.size).append(']')
        }
        snapshot.marks.take(2).forEach { m ->
            sb.append(" [M:").append(m.key.pointShape).append("/n=").append(m.count).append(']')
        }
        return sb.toString()
    }

    companion object {
        /** L1/L2 的块大小（要素数）：1 万图斑按 3 块推上屏，首块约 100ms 可见。 */
        const val CHUNK_FEATURES = 4_000

        /** 视口 bbox 外扩比例（方案 §6.1，林地通口径）。 */
        const val VIEWPORT_EXPAND_RATIO = 0.10

        /** 投影标定探针的经度跨度 = 视口经度跨度 × 该比例。 */
        const val PROBE_SPAN_RATIO = 0.10

        /** 后台队列上限（方案 §6.2 LRU 40）。 */
        const val MAX_QUEUED_TASKS = 40

        /** 视口拍不出来时的重试次数与间隔（布局未完成 / 地图未就绪）。 */
        const val CAPTURE_RETRIES = 3
        const val CAPTURE_RETRY_MS = 200L
    }
}

/**
 * 累加器：把多块 [com.example.xiaofucamera.core.render.RenderPlan] 攒成一份快照。
 *
 * 块内的 Path **建完就不再改**，所以每次 swap 只是换一个「列表副本 + 计数」，
 * 不会复制几何，也不会出现"画到一半 Path 被改"。
 */
private class SnapshotAccumulator {

    private val buckets = ArrayList<BucketPaths>()
    private val dashed = ArrayList<DashedPaths>()
    private val marks = ArrayList<PointMarks>()
    private var features = 0

    fun add(plan: com.example.xiaofucamera.core.render.RenderPlan) {
        buckets.addAll(SnapshotCompiler.compileBuckets(plan))
        dashed.addAll(SnapshotCompiler.compileDashed(plan))
        marks.addAll(SnapshotCompiler.compileMarks(plan))
        features += plan.plannedFeatures
    }

    fun toSnapshot(
        id: Long,
        viewport: RenderViewport,
        culledOut: Int,
        sampledOut: Int,
        buildMs: Long,
        complete: Boolean,
        label: LabelSpec?,
        symbolHash: Int,
    ): LayerRenderSnapshot = LayerRenderSnapshot(
        requestId = id,
        centerLat = viewport.centerLat,
        centerLon = viewport.centerLon,
        zoom = viewport.zoom,
        widthPx = viewport.widthPx,
        heightPx = viewport.heightPx,
        buckets = ArrayList(buckets),
        dashed = ArrayList(dashed),
        marks = ArrayList(marks),
        featureCount = features,
        culledOut = culledOut,
        sampledOut = sampledOut,
        buildMs = buildMs,
        complete = complete,
        label = label,
        symbolHash = symbolHash,
    )
}
