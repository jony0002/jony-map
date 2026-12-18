package com.example.xiaofucamera.data.spot

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.util.Log
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.util.BoundingBox
import com.example.xiaofucamera.core.SpotFeatureMapper
import com.example.xiaofucamera.domain.model.VectorSpotLayer

/**
 * SHP 直读图层视口渲染 Overlay（v0.2 大文件六件套的渲染件）。
 *
 * 每帧只画 MBR 与视口相交的要素（线性扫 MBR，18 万级 ~1ms 量级），
 * 几何取简化环 FloatArray 现转像素路径——不建 18 万个 osmdroid 对象。
 * 单帧可见要素超 [MAX_VISIBLE] 时截断（提示用户放大），防低缩放级别
 * 一次性画爆。
 *
 * v0.2 R1：[selectedFeatureIndex] ≥ 0 时最后叠加绘制选中要素
 * （品红高亮，画在普通要素之上保证可见）。
 *
 * v0.2.1 第 4 件：draw 入口按几何类型分派——
 * - ring.size==2 → 点要素圆点标记（半径随缩放自适应，clamp [3dp,12dp]）；
 * - ring.size>=6 → 面要素原 ring 路径（语义不变）；
 * - 其余（真异形/残环）→ 跳过并计入护栏 debug 日志（跳过计数 logcat 可见，
 *   防再次静默吞要素无信号）。类型判断与面语义 size<6 护栏各自独立，
 *   **禁止共用面语义的 size<6 护栏判点**。
 *
 * v0.2.1 第 9 件（选中高亮统一品红）：
 * - 面：品红描边 6dp（v0.2.2 追加批次第 3 件起**去填充**，只描边）；
 * - 线：品红描边 6dp 覆盖走向（不闭合无填充）；
 * - 点：外径 24dp 白底品红边外圈圈 + 原圆点压顶（原点位保持可见）；
 * - 未选中样式一律不动。
 */
class VectorLayerOverlay(
    context: Context,
    private val layer: VectorSpotLayer,
    /** 选中要素下标（-1 = 无）；与 AppViewModel.selectedSpot 双向同步。 */
    val selectedFeatureIndex: Int = -1,
) : Overlay() {

    companion object {
        private const val TAG = "XC_Render"

        /** 单帧最多绘制要素数（低缩放级别防绘制爆炸）。 */
        const val MAX_VISIBLE = 4000

        /** 选中高亮（v0.2.1 第 9 件：品红，点线面统一；原青色作废）。
         *  v0.2.2 追加批次第 3 件：面高亮只留 6dp 描边，**去掉 20% 填充**
         *  （用户裁定：填充会把图斑底图压暗、与橙色未选中填充叠加发灰）。 */
        private const val SELECT_COLOR = 0xFFFF00FF.toInt()

        /** 选中点要素外圈圈：外径 24dp（半径 12dp），白底品红边。 */
        private const val POINT_SELECT_RING_RADIUS_DP = 12f
        private const val POINT_SELECT_RING_STROKE_DP = 3f

        /** 点标记半径 clamp（dp）。 */
        private const val POINT_RADIUS_MIN_DP = 3f
        private const val POINT_RADIUS_MAX_DP = 12f

        /** 点半径自适应线性插值端点：zoom≤3 → 3dp，zoom≥19 → 12dp。 */
        private const val POINT_RADIUS_ZOOM_MIN = 3f
        private const val POINT_RADIUS_ZOOM_SPAN = 16f

        /** 护栏 debug 日志节流间隔（ms）：draw 每帧回调，防 logcat 刷屏。 */
        private const val GUARD_LOG_INTERVAL_MS = 3000L
    }

    private val density = context.resources.displayMetrics.density
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f * density
        color = SpotFeatureMapper.SPOT_STROKE_COLOR
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = SpotFeatureMapper.SPOT_FILL_COLOR
    }
    private val selectStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f * density
        color = SELECT_COLOR
    }
    // 选中线要素：品红描边 6dp 覆盖（不闭合、无填充）——与面同色同宽
    private val selectLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f * density
        color = SELECT_COLOR
    }
    private val pointPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = SpotFeatureMapper.SPOT_STROKE_COLOR
    }
    // 选中点要素外圈圈：白底（实心圆先画）+ 品红边（描边后画），
    // 最后原点位圆点压顶保持可见——「只剩一个模糊外圈」的样式弱问题按
    // 批复规格重做（外径 24dp，未选中样式不动）
    private val pointSelectRingFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFFFFFFF.toInt()
    }
    private val pointSelectRingStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = POINT_SELECT_RING_STROKE_DP * density
        color = SELECT_COLOR
    }

    // ---- 护栏 debug 日志（节流）：异形环跳过计数 + 线要素走向（v0.3 线支持留数据） ----
    private var guardSkippedPending = 0
    private var lineAsPointPending = 0
    private var lineAsPolygonPending = 0
    private var guardLastLogElapsed = 0L

    override fun draw(canvas: Canvas, pMapView: org.osmdroid.views.MapView, pShadow: Boolean) {
        if (pShadow) return
        val store = layer.store
        val bbox: BoundingBox = pMapView.projection.boundingBox ?: return
        val viewMinLon = bbox.lonWest.toFloat()
        val viewMinLat = bbox.latSouth.toFloat()
        val viewMaxLon = bbox.lonEast.toFloat()
        val viewMaxLat = bbox.latNorth.toFloat()
        draw(
            canvas, pMapView.projection, viewMinLon, viewMinLat, viewMaxLon, viewMaxLat,
            zoomLevel = pMapView.zoomLevelDouble.toFloat(),
        )
    }

    internal fun draw(
        canvas: Canvas,
        projection: Projection,
        viewMinLon: Float, viewMinLat: Float, viewMaxLon: Float, viewMaxLat: Float,
        zoomLevel: Float = 15f,
    ) {
        val store = layer.store
        var drawn = 0
        var skippedGuard = 0
        val reusablePath = Path()
        val point = android.graphics.Point()
        // v0.2 R1 性能修复：整个 draw 零分配——GeoPoint 复用单个实例
        // （setCoords 原地改值），环几何直用 store.ringArray 的 FloatArray；
        // 视口过滤走 store.forEachMbrIntersecting 网格索引（此前每帧全量
        // 扫 18.6 万 MBR，RenderThread 32% CPU + 掉帧；simplifiedRing 每帧
        // 重建 List 曾是 GC 风暴根因，已一并移除）
        val geoPoint = org.osmdroid.util.GeoPoint(0.0, 0.0)
        val pointRadiusPx = pointRadiusPx(zoomLevel)
        // 顺手件：线图层（shapeType=3）要素实际走向统计——v0.2 无线渲染语义，
        // 线要素会按环尺寸落进点路径/面路径（闭合误画）/护栏跳过三条道，
        // 计数进节流日志给 v0.3 线支持留真实分布数据
        val isLineLayer = store.shapeType == 3
        store.forEachMbrIntersecting(viewMinLon, viewMinLat, viewMaxLon, viewMaxLat) { i ->
            if (drawn >= MAX_VISIBLE) return@forEachMbrIntersecting
            if (i == selectedFeatureIndex) return@forEachMbrIntersecting // 选中要素最后单独画（保证压顶）
            val ring = store.ringArray(i) ?: return@forEachMbrIntersecting
            when {
                // 点要素：单点圆点标记（类型判断独立于面护栏）
                ring.size == 2 -> {
                    if (isLineLayer) lineAsPointPending++
                    geoPoint.setCoords(ring[1].toDouble(), ring[0].toDouble())
                    projection.toPixels(geoPoint, point)
                    canvas.drawCircle(point.x.toFloat(), point.y.toFloat(), pointRadiusPx, pointPaint)
                    drawn++
                }
                // 面要素：原 ring 路径
                ring.size >= 6 -> {
                    if (isLineLayer) lineAsPolygonPending++
                    reusablePath.reset()
                    var first = true
                    for (p in ring.indices step 2) {
                        geoPoint.setCoords(ring[p + 1].toDouble(), ring[p].toDouble())
                        projection.toPixels(geoPoint, point)
                        if (first) {
                            reusablePath.moveTo(point.x.toFloat(), point.y.toFloat())
                            first = false
                        } else {
                            reusablePath.lineTo(point.x.toFloat(), point.y.toFloat())
                        }
                    }
                    reusablePath.close()
                    canvas.drawPath(reusablePath, fillPaint)
                    canvas.drawPath(reusablePath, strokePaint)
                    drawn++
                }
                // 异形/残环：不再静默——计数并节流打 debug 日志
                else -> skippedGuard++
            }
        }
        recordGuardSkips(skippedGuard)
        // 选中要素：即使被视口截断预算也要画（点选反馈优先）
        if (selectedFeatureIndex in 0 until store.featureCount) {
            val ring = store.ringArray(selectedFeatureIndex)
            if (ring != null) {
                when {
                    ring.size == 2 -> { // 选中点：24dp 白底品红边外圈 + 原圆点压顶
                        geoPoint.setCoords(ring[1].toDouble(), ring[0].toDouble())
                        projection.toPixels(geoPoint, point)
                        val px = point.x.toFloat()
                        val py = point.y.toFloat()
                        val ringRadius = POINT_SELECT_RING_RADIUS_DP * density
                        canvas.drawCircle(px, py, ringRadius, pointSelectRingFillPaint)
                        canvas.drawCircle(px, py, ringRadius, pointSelectRingStrokePaint)
                        canvas.drawCircle(px, py, pointRadiusPx, pointPaint)
                    }
                    ring.size >= 6 -> {
                        reusablePath.reset()
                        var first = true
                        for (p in ring.indices step 2) {
                            geoPoint.setCoords(ring[p + 1].toDouble(), ring[p].toDouble())
                            projection.toPixels(geoPoint, point)
                            if (first) {
                                reusablePath.moveTo(point.x.toFloat(), point.y.toFloat())
                                first = false
                            } else {
                                reusablePath.lineTo(point.x.toFloat(), point.y.toFloat())
                            }
                        }
                        reusablePath.close()
                        // v0.2.2 追加批次第 3 件：只描边不填充（用户裁定）
                        canvas.drawPath(reusablePath, selectStrokePaint)
                    }
                    else -> {
                        // 选中线要素：品红描边 6dp 覆盖走向（不闭合、无填充）。
                        // v0.2 线无选择语义（hitTest 只出面/点），此分支为线要素
                        // 被选中时的兜底渲染（v0.3 线支持的前置样式）
                        reusablePath.reset()
                        var first = true
                        for (p in ring.indices step 2) {
                            geoPoint.setCoords(ring[p + 1].toDouble(), ring[p].toDouble())
                            projection.toPixels(geoPoint, point)
                            if (first) {
                                reusablePath.moveTo(point.x.toFloat(), point.y.toFloat())
                                first = false
                            } else {
                                reusablePath.lineTo(point.x.toFloat(), point.y.toFloat())
                            }
                        }
                        canvas.drawPath(reusablePath, selectLinePaint)
                    }
                }
            }
        }
    }

    /**
     * 点标记半径：随缩放级别线性插值（zoom 3 省级 → 3dp，zoom 19 街道级 → 12dp），
     * 结果 clamp [3dp, 12dp]（约束条款）。
     */
    private fun pointRadiusPx(zoomLevel: Float): Float {
        val t = (zoomLevel - POINT_RADIUS_ZOOM_MIN).coerceIn(0f, POINT_RADIUS_ZOOM_SPAN) /
            POINT_RADIUS_ZOOM_SPAN
        val dp = POINT_RADIUS_MIN_DP + t * (POINT_RADIUS_MAX_DP - POINT_RADIUS_MIN_DP)
        return dp.coerceIn(POINT_RADIUS_MIN_DP, POINT_RADIUS_MAX_DP) * density
    }

    /** 护栏跳过计数累计 + 节流日志（[GUARD_LOG_INTERVAL_MS] 内合并一次输出）；线图层走向单列。 */
    private fun recordGuardSkips(skipped: Int) {
        val isLineLayer = layer.store.shapeType == 3
        val hasLineStats = isLineLayer && (lineAsPointPending > 0 || lineAsPolygonPending > 0)
        if (skipped <= 0 && !hasLineStats) return
        guardSkippedPending += skipped
        val now = SystemClock.elapsedRealtime()
        if (now - guardLastLogElapsed < GUARD_LOG_INTERVAL_MS) return
        if (isLineLayer) {
            Log.w(
                TAG,
                "layer=${layer.layerName} 线图层(type3) 走向统计：" +
                    "点路径 ${lineAsPointPending} / 面路径(闭合误画) ${lineAsPolygonPending} / " +
                    "护栏跳过 ${guardSkippedPending}（ring.size∉{2,≥6}）；v0.3 线支持数据点"
            )
        } else {
            Log.w(
                TAG,
                "layer=${layer.layerName} 护栏跳过 ${guardSkippedPending} 个非点非面要素" +
                    "（ring.size∉{2,≥6}），本图层未渲染；若数量异常请核查导入解析"
            )
        }
        guardSkippedPending = 0
        lineAsPointPending = 0
        lineAsPolygonPending = 0
        guardLastLogElapsed = now
    }
}
