package com.example.xiaofucamera.presentation.screen

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import kotlin.math.pow
import com.example.xiaofucamera.core.label.LabelLayout
import com.example.xiaofucamera.core.label.LabelOffset
import com.example.xiaofucamera.core.label.LabelRenderer
import com.example.xiaofucamera.core.label.LabelTemplate
import com.example.xiaofucamera.core.symbol.ResolvedSymbol
import com.example.xiaofucamera.core.symbol.SelectionColors
import com.example.xiaofucamera.core.symbol.SymbolResolver
import com.example.xiaofucamera.core.render.PointShapeGeometry
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.LabelSpec
import com.example.xiaofucamera.domain.model.LineType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.PointShape
import com.example.xiaofucamera.domain.model.SymbolSet
import com.example.xiaofucamera.presentation.screen.render.LayerRenderSnapshot

/**
 * 矢量图层要素绘制（KML/KMZ/SHP 导入结果的渲染）。
 *
 * 与 [FrustumOverlay] 同思路：不使用 osmdroid 的 Polygon/Polyline
 * （6.1.15 中 PolyOverlayWithIW.mOutline 可能为 null，setPoints 会 NPE），
 * 而是在 draw() 里把要素坐标投影到屏幕后用 Canvas 直接绘制。
 * 每个可见图层一个实例，随地图平移缩放自动重投影。
 */
class FeatureOverlay(
    // r55b：图标要按 id 反查 drawable，绘制期（draw 内）也要用到 context，故提成属性
    private val context: Context,
    private val defaultColor: Int
) : Overlay() {

    var features: List<MapFeature> = emptyList()

    /**
     * 选中要素下标（-1 = 无）：品红 6dp 描边压顶。
     *
     * v0.2.4：相机页小地图要显示"当前选中的是哪个图斑"，而 KML/任务包图层没有
     * `VectorLayerOverlay` 那套选中语义（它是按要素下标渲染的紧凑仓库），
     * 所以在这里补一个同样色值的高亮——与地图页 SHP 高亮视觉一致，
     * 用户在地图/相机两个页面看到的是"同一个东西"。
     */
    var highlightIndex: Int = -1

    /**
     * 图层标注（r53）：null 或 `enabled=false` 时整块跳过，不产生任何测量/绘制开销。
     *
     * 绘制位置在 [draw] **最末尾**（所有要素与选中高亮之后）——否则面填充会把
     * 压在里面的文字盖住，表现为"标注一闪就没了"。
     */
    var label: LabelSpec? = null

    /**
     * 图层符号（r55）。null = 老图层，走 r52 路径（要素样式 → 图层主色）。
     *
     * 与 [label] 一样由构建 overlay 的页面从 `MapLayer.symbol` 传进来，
     * overlay 自己不回查仓库——绘制线程里不做 IO。
     */
    var symbol: SymbolSet? = null

    /**
     * 本 overlay 对应的图层名（r56b 夜 §6.7）。
     *
     * 选中变化时不再重建 overlay，而是按名字回查图层、只更新 [highlightIndex]，
     * 所以实例必须能自报"我是哪一层"。null = 未绑定（理论上不会出现）。
     */
    var layerName: String? = null

    /**
     * 分桶渲染快照（r56c）：非 null 时 [draw] **不再逐要素投影**，
     * 只把后台建好的 Path 整体平移/缩放后落笔。
     *
     * null = 走 r55 的逐要素路径（相机页缩略图、以及快照还没建好的首帧）。
     * 两条路径的绘制结果必须逐像素一致——这是 r56c 的保真门槛。
     */
    var snapshot: LayerRenderSnapshot? = null

    /**
     * 是否由 r56c 管线接管（地图页 = true，相机页缩略图 = false）。
     *
     * 接管后若快照还没建好，**大图层宁可先空着也不逐要素画**：1 万要素的
     * 逐要素路径要 840ms，等于首帧就卡死一次；空 100ms 再"唰"地出现，
     * 用户感知反而更好。小图层（< [LEGACY_DRAW_LIMIT]）仍走逐要素，避免闪白。
     */
    var awaitsSnapshot: Boolean = false

    /** r56c 诊断：上一份已打日志的快照请求号（每份只打一条，避免刷屏）。 */
    private var loggedRequestId: Long = -1L

    private val density = context.resources.displayMetrics.density
    /** sp → px：`displayMetrics.scaledDensity` 已废弃，用 TypedValue 走同一套换算。 */
    private val spToPx = android.util.TypedValue.applyDimension(
        android.util.TypedValue.COMPLEX_UNIT_SP,
        1f,
        context.resources.displayMetrics,
    )

    // r55：默认线宽 2.5dp 已移入 SymbolResolver.LEGACY_STROKE_DP（老路径唯一出处），
    // 这里不再留副本，避免"绘制端 2.5、解析端 2.5"两处各改一半。

    private val strokePaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeWidth = density * 2.5f
    }
    private val fillPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
    }
    private val dotPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
    }
    private val dotRingPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        color = 0xFFFFFFFF.toInt()
        strokeWidth = density * 1.5f
    }

    /**
     * 虚线/点划线的间隔（px）。按密度在构造时算一次，**不在 draw 里新建**
     * （每帧每个要素 new 一个 DashPathEffect，几百个要素就是几百次分配）。
     *
     * 间隔固定为线宽之外的比例常量：试过随线宽放大，0.3mm 时点划线会密到
     * 看起来像实线，所以直接用屏幕相关的固定间隔。
     */
    private val dashEffect = DashPathEffect(floatArrayOf(6f * density, 4f * density), 0f)
    private val dashDotEffect = DashPathEffect(floatArrayOf(8f * density, 3f * density, 1.5f * density, 3f * density), 0f)

    /** 点形状复用路径，避免每帧每个点 new Path。 */
    private val pointPath = Path()

    /** 面轮廓复用路径。 */
    private val polyPath = Path()

    /** 选中描边：与 AR 环同源（[SelectionColors]），6dp 口径不变。 */
    private val selectStrokePaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        color = SelectionColors.SELECTED_STROKE_ARGB
        strokeWidth = density * SelectionColors.SELECTED_STROKE_WIDTH_DP
    }

    /** 选中点要素的实心填充（r52）：与描边同色，点才看得清"我选中的是这一个"。 */
    private val selectDotPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
        color = SelectionColors.SELECTED_STROKE_ARGB
    }

    // ---- 标注（r53） ----
    /** 文字本色（填充）。 */
    private val labelTextPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
    }
    /** 文字描边（halo）：同一位置先描边后填色，底图再杂也能读。 */
    private val labelHaloPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    /** 背景圆角底（可选）。 */
    private val labelBackgroundPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
    }
    private val labelBackgroundRect = RectF()

    /**
     * 行间分隔线（r54c 起 3 段，r54e 扩到 4 段）：上下两行之间画一条。
     *
     * 与文字同色，这样换本色（黑/白/红）时线也跟着换；不做描边——线已经够细
     * （1dp），再描白边会糊成一条毛边。
     */
    private val labelDividerPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
    }

    /**
     * 模板解析缓存：`draw()` 每帧都跑，`LabelTemplate.parse` 每帧新建对象在
     * 要素多/地图连续滑动时会白白制造垃圾。模板串不变就复用同一份分词结果。
     */
    private var cachedTemplateSource: String? = null
    private var cachedTemplate: LabelTemplate? = null

    private fun templateFor(source: String): LabelTemplate {
        val cached = cachedTemplate
        if (cached != null && cachedTemplateSource == source) return cached
        val parsed = LabelTemplate.parse(source)
        cachedTemplateSource = source
        cachedTemplate = parsed
        return parsed
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return

        // r56c：有快照就走「贴图式」绘制（后台已把 2.4M 顶点建成分桶 Path），
        // 没有才退回 r55 的逐要素投影。两条路径的产物必须逐像素一致。
        val snap = snapshot
        if (snap != null) {
            drawSnapshot(canvas, mapView, snap)
        } else if (!awaitsSnapshot || features.size <= LEGACY_DRAW_LIMIT) {
            drawFeaturesLegacy(canvas, mapView)
        }

        // 选中要素压顶（最后画，保证不被后续图层盖住）：只描边，不填充
        drawHighlight(canvas, mapView)

        // 标注必须最后画：要素填充、选中描边都在它之前，文字才不会被盖住。
        label?.let { drawLabels(canvas, mapView, it) }

        // ---- r56a 性能仪表（只读既有状态，不改变绘制结果）----
        // 首帧：全局只打一次，口径 = Application.onCreate 首行 → 首个 overlay 画完。
        com.example.xiaofucamera.core.bench.BenchProbe.markOnce("first_frame")
        // 帧时：用 View.getDrawingTime() 去重，同一帧多个 overlay 只记一条。
        com.example.xiaofucamera.core.bench.FrameMeter.onFrame(mapView.drawingTime)
    }

    /**
     * 快照绘制（r56c）：把后台建好的屏幕坐标 Path 整体摆到位。
     *
     * ## 平移为什么不重投影
     *
     * 快照构建时，视口中心正好落在画布中心（标定投影的锚点），所以：
     * `屏上位置 = 快照位置 + (当前中心像素 − 画布中心)`。
     * 平移是纯位移，`canvas.translate` 与重投影**逐像素等价**（方案 §6.5）。
     *
     * ## 缩放为什么允许近似
     *
     * 缩放会改变「每度多少像素」，严格做法是重投影。这里按 `2^(Δzoom)` 做
     * 画布缩放：过渡帧的线宽会有 ≤250ms 的偏差，防抖到点后立刻重建回精确值。
     * 用「连续缩放期间不重建、松手 250ms 重建」换掉「每一帧都重建 2.4M 顶点」，
     * 这是 r56c 帧率的主要来源。
     */
    private fun drawSnapshot(canvas: Canvas, mapView: MapView, snap: LayerRenderSnapshot) {
        val anchor = mapView.projection
            .toPixels(GeoPoint(snap.centerLat, snap.centerLon), null) ?: return
        val centerX = canvas.width / 2f
        val centerY = canvas.height / 2f
        val dx = anchor.x.toFloat() - centerX
        val dy = anchor.y.toFloat() - centerY
        val scale = 2.0.pow(mapView.zoomLevelDouble - snap.zoom).toFloat()

        // r56c 诊断（每份快照只打一条）：定位「分桶后图斑整层不显示」用。
        if (loggedRequestId != snap.requestId) {
            loggedRequestId = snap.requestId
            val rb = RectF()
            val first = snap.buckets.firstOrNull()
            first?.path?.computeBounds(rb, true)
            android.util.Log.i(
                "XC_Render",
                "draw_snapshot layer=$layerName req=${snap.requestId} " +
                    "snapZoom=${snap.zoom} viewZoom=${mapView.zoomLevelDouble} " +
                    "anchor=${anchor.x},${anchor.y} dx=$dx dy=$dy scale=$scale " +
                    "canvas=${canvas.width}x${canvas.height} view=${mapView.width}x${mapView.height} " +
                    "buckets=${snap.buckets.size} dashed=${snap.dashed.size} marks=${snap.marks.size} " +
                    "first=${first?.key?.type}/${first?.features} " +
                    "bounds=${rb.left},${rb.top},${rb.right},${rb.bottom}"
            )
        }

        val save = canvas.save()
        if (dx != 0f || dy != 0f) canvas.translate(dx, dy)
        if (kotlin.math.abs(scale - 1f) > ZOOM_SCALE_EPS) canvas.scale(scale, scale, centerX, centerY)

        // ---- 合并桶：一次 fill + 一次 stroke ----
        snap.buckets.forEach { bucket ->
            val key = bucket.key
            strokePaint.pathEffect = null
            if (key.type == FeatureType.POINT) {
                // 方/长方/三角点：形状本身就是填充体，边框按符号配置叠一层
                dotPaint.color = key.pointFillColor
                canvas.drawPath(bucket.path, dotPaint)
                if (key.pointBorderWidthPx > 0f) {
                    dotRingPaint.color = key.pointBorderColor
                    dotRingPaint.strokeWidth = key.pointBorderWidthPx
                    canvas.drawPath(bucket.path, dotRingPaint)
                }
            } else {
                strokePaint.color = key.strokeColor
                strokePaint.strokeWidth = key.strokeWidthPx
                fillPaint.color = key.fillColor
                if (key.type == FeatureType.POLYGON && key.filled) canvas.drawPath(bucket.path, fillPaint)
                canvas.drawPath(bucket.path, strokePaint)
            }
        }

        // ---- 虚线：逐要素一条 Path（相位不能跨要素连续）----
        snap.dashed.forEach { group ->
            val key = group.key
            strokePaint.color = key.strokeColor
            strokePaint.strokeWidth = key.strokeWidthPx
            strokePaint.pathEffect = if (key.lineType == LineType.DASHED) dashEffect else dashDotEffect
            fillPaint.color = key.fillColor
            group.paths.forEach { path ->
                if (key.type == FeatureType.POLYGON && key.filled) canvas.drawPath(path, fillPaint)
                canvas.drawPath(path, strokePaint)
            }
            strokePaint.pathEffect = null
        }

        // ---- 点位：圆必须 drawCircle、图标必须 Drawable.draw ----
        snap.marks.forEach { group ->
            val key = group.key
            if (key.pointShape == PointShape.ICON) {
                val icon = iconDrawableOf(key.pointIconId)
                if (icon == null) {
                    dotPaint.color = key.pointFillColor
                    for (i in 0 until group.count) {
                        canvas.drawCircle(group.xs[i], group.ys[i], key.pointRadiusPx, dotPaint)
                    }
                } else {
                    icon.setTint(key.pointFillColor)
                    for (i in 0 until group.count) {
                        val x = group.xs[i]
                        val y = group.ys[i]
                        val r = key.pointRadiusPx
                        icon.setBounds((x - r).toInt(), (y - r).toInt(), (x + r).toInt(), (y + r).toInt())
                        icon.draw(canvas)
                    }
                }
            } else {
                dotPaint.color = key.pointFillColor
                for (i in 0 until group.count) {
                    canvas.drawCircle(group.xs[i], group.ys[i], key.pointRadiusPx, dotPaint)
                }
                if (key.pointBorderWidthPx > 0f) {
                    dotRingPaint.color = key.pointBorderColor
                    dotRingPaint.strokeWidth = key.pointBorderWidthPx
                    for (i in 0 until group.count) {
                        canvas.drawCircle(group.xs[i], group.ys[i], key.pointRadiusPx, dotRingPaint)
                    }
                }
            }
        }

        canvas.restoreToCount(save)
    }

    /**
     * r55 的逐要素绘制（无快照时使用；同时是分桶保真对比的基准实现）。
     *
     * 相机页缩略图与「快照还没建好的首帧」走这里，所以**不能删、不能改行为**。
     */
    private fun drawFeaturesLegacy(canvas: Canvas, mapView: MapView) {
        val projection = mapView.projection
        features.forEach { feature ->
            // r55：解析成像素参数再落笔。没设符号的图层在这里拿到的是 r52 的等值参数
            // （SymbolResolver.legacy 逐项复用老算式），所以观感逐像素不变。
            val sym = SymbolResolver.resolve(symbol, feature, defaultColor, density)
            strokePaint.color = sym.strokeColor
            strokePaint.strokeWidth = sym.strokeWidthPx
            strokePaint.pathEffect = when (sym.lineType) {
                LineType.SOLID -> null
                LineType.DASHED -> dashEffect
                LineType.DASH_DOT -> dashDotEffect
            }
            fillPaint.color = sym.fillColor

            val screen = feature.coordinates.map {
                projection.toPixels(GeoPoint(it.latitude, it.longitude), null)
            }
            when (feature.type) {
                FeatureType.POINT -> screen.forEach { p ->
                    drawPointSymbol(canvas, p.x.toFloat(), p.y.toFloat(), sym)
                }
                FeatureType.LINE -> if (screen.size >= 2) {
                    for (i in 1 until screen.size) {
                        canvas.drawLine(
                            screen[i - 1].x.toFloat(), screen[i - 1].y.toFloat(),
                            screen[i].x.toFloat(), screen[i].y.toFloat(),
                            strokePaint
                        )
                    }
                }
                FeatureType.POLYGON -> if (screen.size >= 3) {
                    polyPath.reset()
                    polyPath.moveTo(screen[0].x.toFloat(), screen[0].y.toFloat())
                    for (i in 1 until screen.size) {
                        polyPath.lineTo(screen[i].x.toFloat(), screen[i].y.toFloat())
                    }
                    polyPath.close()
                    // 空心面（filled=false）只描边：老路径恒为 true，行为不变。
                    if (sym.filled) canvas.drawPath(polyPath, fillPaint)
                    canvas.drawPath(polyPath, strokePaint)
                }
            }
        }
    }

    /** 选中要素压顶（r52 口径：品红 6dp；点再加白圈放大一档）。 */
    private fun drawHighlight(canvas: Canvas, mapView: MapView) {
        val hi = highlightIndex
        if (hi !in features.indices) return
        val projection = mapView.projection
        val radius = density * POINT_RADIUS_DP
        val feature = features[hi]
        when (feature.type) {
            FeatureType.POLYGON -> if (feature.coordinates.size >= 3) {
                val path = android.graphics.Path()
                feature.coordinates.forEachIndexed { i, c ->
                    val p = projection.toPixels(GeoPoint(c.latitude, c.longitude), null)
                    if (i == 0) path.moveTo(p.x.toFloat(), p.y.toFloat())
                    else path.lineTo(p.x.toFloat(), p.y.toFloat())
                }
                path.close()
                canvas.drawPath(path, selectStrokePaint)
            }

            FeatureType.LINE -> {
                val screen = feature.coordinates.map {
                    projection.toPixels(GeoPoint(it.latitude, it.longitude), null)
                }
                for (i in 1 until screen.size) {
                    canvas.drawLine(
                        screen[i - 1].x.toFloat(), screen[i - 1].y.toFloat(),
                        screen[i].x.toFloat(), screen[i].y.toFloat(),
                        selectStrokePaint
                    )
                }
            }

            FeatureType.POINT -> feature.coordinates.forEach { c ->
                val p = projection.toPixels(GeoPoint(c.latitude, c.longitude), null)
                canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), radius * 1.6f, selectDotPaint)
                canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), radius * 1.6f, dotRingPaint)
            }
        }
    }

    /**
     * 图标缓存（r55b）：同一 id 只查一次资源，**null 也缓存**——否则每个点每帧都跑一次
     * `getIdentifier`（反射查资源表），几百个点就能把绘制线程拖到掉帧。
     *
     * `mutate()` 必须调用：drawable 常量状态是共享的，染色会串到别处（例如同一图标
     * 同时出现在符号网格预览与地图上）。
     */
    private val iconCache = HashMap<String, android.graphics.drawable.Drawable?>()

    private fun iconDrawableOf(id: String?): android.graphics.drawable.Drawable? {
        if (id.isNullOrBlank()) return null
        return iconCache.getOrPut(id) {
            val resId = context.resources.getIdentifier(id, "drawable", context.packageName)
            if (resId == 0) null else context.getDrawable(resId)?.mutate()
        }
    }

    /**
     * 画一个点符号（r55）。
     *
     * 圆形**必须**走 `drawCircle` 而不是"用 Path 画圆"：老路径就是 drawCircle，
     * 换成 Path 后抗锯齿边缘会差一档，所谓"逐像素不变"当场失效。
     * 其余形状（方/长方/三角）走 Path；[PointShape.ICON] 在 r55a 阶段还没有图标
     * 资源（图标库随 r55b 一起进来），先按圆形兜底——解析层已把"ICON 但没配图标"
     * 提前折成圆形，这里只是"配了图标但资源未上线"的过渡分支。
     */
    private fun drawPointSymbol(canvas: Canvas, x: Float, y: Float, sym: ResolvedSymbol) {
        val r = sym.pointRadiusPx
        when (sym.pointShape) {
            PointShape.ICON -> {
                // 图标点（r55b）：按 id 取内置 VectorDrawable，用点填充色染色，占位 = 直径。
                // 资源缺失（旧配置残留 / 降级包）回落圆形——绝不能"什么都不画"，
                // 现场会理解成"这一点丢了"。
                val icon = iconDrawableOf(sym.pointIconId)
                if (icon == null) {
                    dotPaint.color = sym.pointFillColor
                    canvas.drawCircle(x, y, r, dotPaint)
                } else {
                    icon.setTint(sym.pointFillColor)
                    icon.setBounds(
                        (x - r).toInt(), (y - r).toInt(),
                        (x + r).toInt(), (y + r).toInt(),
                    )
                    icon.draw(canvas)
                }
            }

            PointShape.CIRCLE -> {
                dotPaint.color = sym.pointFillColor
                canvas.drawCircle(x, y, r, dotPaint)
                if (sym.drawPointBorder) {
                    dotRingPaint.color = sym.pointBorderColor
                    dotRingPaint.strokeWidth = sym.pointBorderWidthPx
                    canvas.drawCircle(x, y, r, dotRingPaint)
                }
            }

            PointShape.SQUARE -> drawShapePoint(canvas, sym) { path ->
                // 边长 = 直径：与同尺寸的圆共用外接框，切样式时视觉大小不跳。
                path.addRect(x - r, y - r, x + r, y + r, Path.Direction.CW)
            }

            PointShape.RECTANGLE -> drawShapePoint(canvas, sym) { path ->
                // 长方形 = 宽 2r × 高 1.2r（高宽比 0.6），设施符号常要"扁一点"。
                val halfH = r * PointShapeGeometry.RECTANGLE_HEIGHT_RATIO
                path.addRect(x - r, y - halfH, x + r, y + halfH, Path.Direction.CW)
            }

            PointShape.TRIANGLE -> drawShapePoint(canvas, sym) { path ->
                // 等边三角形，外接圆半径 = r，尖朝上（与地图针方向一致）。
                path.moveTo(x, y - r)
                path.lineTo(x + PointShapeGeometry.TRIANGLE_HALF_BASE * r, y + PointShapeGeometry.TRIANGLE_HALF_HEIGHT * r)
                path.lineTo(x - PointShapeGeometry.TRIANGLE_HALF_BASE * r, y + PointShapeGeometry.TRIANGLE_HALF_HEIGHT * r)
                path.close()
            }
        }
    }

    private inline fun drawShapePoint(
        canvas: Canvas,
        sym: ResolvedSymbol,
        build: (Path) -> Unit,
    ) {
        pointPath.reset()
        build(pointPath)
        dotPaint.color = sym.pointFillColor
        canvas.drawPath(pointPath, dotPaint)
        if (sym.drawPointBorder) {
            dotRingPaint.color = sym.pointBorderColor
            dotRingPaint.strokeWidth = sym.pointBorderWidthPx
            canvas.drawPath(pointPath, dotRingPaint)
        }
    }

    /**
     * 画本轮标注：显隐 → 取值（1~4 段）→ 分行 → 锚点 → 块居中 → 钳制 →
     * 背景/描边/本色。
     *
     * 每一步的几何都能在 [LabelRenderer] / [LabelLayout] 里找到对应纯函数
     * （可 JVM 单测）；这里只做"投影到屏幕 + Canvas 落笔"。
     */
    private fun drawLabels(canvas: Canvas, mapView: MapView, spec: LabelSpec) {
        if (!LabelRenderer.isVisible(mapView.zoomLevelDouble, mapView.mapCenter.latitude, spec)) return
        if (features.isEmpty()) return

        val textSizePx = spec.textSizeSp * spToPx
        labelTextPaint.textSize = textSizePx
        labelTextPaint.color = spec.color
        labelHaloPaint.textSize = textSizePx
        labelHaloPaint.color = spec.haloColor
        labelHaloPaint.strokeWidth = spec.haloWidth * density
        val drawHalo = spec.haloWidth > 0f

        val background = spec.background
        val marginPx = LABEL_EDGE_MARGIN_DP * density
        // r54：内边距/圆角改为配置项（原为写死常量），旧配置取默认值 3/4dp 保持不变。
        val paddingPx = spec.backgroundPaddingDp * density
        val radiusPx = spec.backgroundCornerRadiusDp * density
        val projection = mapView.projection
        val canvasWidth = canvas.width.toFloat()
        // 基线到行顶/行底的距离，用于行高与基线（同一字体下对所有标注一致，测一次即可）
        val fm = labelTextPaint.fontMetrics
        val fontHeightPx = fm.descent - fm.ascent
        val lineHeightPx = LabelLayout.lineHeight(fontHeightPx)
        val gapPx = LabelLayout.SEGMENT_GAP_DP * density
        // 模板只在"模板模式"用到；预解析一次，避免要素多时每帧重建分词结果。
        val template = templateFor(spec.template)

        features.forEach { feature ->
            // 先判"这条要不要画"：空值要素不必为它算锚点（首次计算含环扫描）。
            val texts = LabelRenderer.textsOf(feature, spec, template)
            if (texts.isEmpty()) return@forEach
            // r54d：锚点取自要素缓存（地理坐标，每要素只算一次），这里只做投影。
            // 禁止在屏幕坐标里二次居中/重算 —— 缩放时标注必须钉住同一地理位置。
            val anchor = LabelRenderer.anchorOf(feature) ?: return@forEach
            val rows = LabelLayout.rowsOf(texts)
            if (rows.isEmpty()) return@forEach

            val p = projection.toPixels(GeoPoint(anchor.latitude, anchor.longitude), null)
            // r54f：锚点出屏就整条不画（点/线/面通用）。必须在取/算文字块之前判，
            // 否则下面的左右/上下钳制会把块拉回屏幕边缘 —— 图斑早已不在视野里，
            // 屏幕两侧却挂着一串标注。档位区间判断在更外层，已先短路。
            if (!LabelRenderer.isAnchorOnScreen(
                    anchorXPx = p.x.toFloat(),
                    anchorYPx = p.y.toFloat(),
                    canvasWidthPx = canvasWidth,
                    canvasHeightPx = canvas.height.toFloat(),
                    tolerancePx = ANCHOR_VIEWPORT_TOLERANCE_DP * density,
                )
            ) {
                return@forEach
            }
            val centerX = p.x.toFloat() + spec.offsetX * density

            // 每段宽只量一次：分行后按行累加，行宽/块宽都从这里出。
            // r54c：按"槽位"（段 + 段间破折号）量，分隔符也占宽度，否则会压到下一段。
            val slots = rows.map { LabelLayout.rowSlots(it) }
            val rowWidths = slots.map { slotRow ->
                LabelLayout.rowWidth(slotRow.map { labelTextPaint.measureText(it) }, gapPx)
            }
            val blockWidth = LabelLayout.blockWidth(rowWidths)
            val blockHeight = LabelLayout.blockHeight(rows.size, fontHeightPx)
            // r54：对齐口径交给纯函数（CENTER 逐位等价于 r53 的 clampLeft）。
            val blockLeft = LabelRenderer.leftOf(centerX, blockWidth, spec.align, canvasWidth, marginPx)
            // r54b 改动四：垂直偏移写死 —— 无背景文本底边离锚点 6dp；有背景则整体
            // 让出要素本体（点半径/线半宽）再留 4dp，保证背景不压住圆点与线条。
            // r54f：面要素例外 —— 块心对齐面内点（≈图斑中心），允许压盖图斑。
            // r55：让位量取**解析后**的点半径/线半宽（设了符号时线宽来自 mm，
            // 不等于要素自带的 dp）。老图层下这两个值与 r54 逐位相同。
            val sym = SymbolResolver.resolve(symbol, feature, defaultColor, density)
            val bodyTop = LabelOffset.bodyTopPx(
                type = feature.type,
                anchorYPx = p.y.toFloat(),
                pointRadiusPx = sym.pointRadiusPx,
                strokeHalfPx = sym.strokeWidthPx / 2f,
            )
            val rawBlockTop = LabelOffset.blockTop(
                type = feature.type,
                anchorYPx = p.y.toFloat(),
                bodyTopPx = bodyTop,
                hasBackground = background != null,
                blockHeightPx = blockHeight,
                backgroundPaddingPx = paddingPx,
                density = density,
            )
            // 垂直出屏钳制：整块（含背景内边距）不出上下边界。
            // 钳制后若背景又压到要素，按批复 14c「钳制优先」接受。
            val pad = if (background != null) paddingPx else 0f
            val outerTop = LabelOffset.clampTop(
                outerTopPx = rawBlockTop - pad,
                outerHeightPx = blockHeight + pad * 2f,
                canvasHeightPx = canvas.height.toFloat(),
                marginPx = marginPx,
            )
            val blockTop = outerTop + pad

            if (background != null) {
                labelBackgroundPaint.color = background
                // 整块一个底：多行分块各画一个底会露出行间缝隙，像两条碎纸片。
                labelBackgroundRect.set(
                    blockLeft - paddingPx,
                    blockTop - paddingPx,
                    blockLeft + blockWidth + paddingPx,
                    blockTop + blockHeight + paddingPx,
                )
                canvas.drawRoundRect(labelBackgroundRect, radiusPx, radiusPx, labelBackgroundPaint)
            }

            // 行间分隔线（r54c 起 3 段，r54e 扩到 4 段）：凡上下两行就画一条，
            // 长度 = 整块宽，位置 = 两行分界（blockTop + 一个行高，正好落在两行墨迹的空档里）。
            // 颜色跟文字本色走（换色板/换本色时线一起变）。
            if (LabelLayout.hasRowDivider(texts)) {
                labelDividerPaint.color = spec.color
                val barCenterY = blockTop + lineHeightPx
                canvas.drawRect(
                    blockLeft,
                    barCenterY - LABEL_DIVIDER_HALF_DP * density,
                    blockLeft + blockWidth,
                    barCenterY + LABEL_DIVIDER_HALF_DP * density,
                    labelDividerPaint,
                )
            }

            slots.forEachIndexed { rowIndex, slotRow ->
                val baseline = LabelLayout.rowBaseline(blockTop, rowIndex, lineHeightPx, fm.ascent)
                var x = LabelLayout.rowLeft(blockLeft, blockWidth, rowWidths[rowIndex], spec.align)
                slotRow.forEach { segment ->
                    if (segment.isNotEmpty()) {
                        if (drawHalo) canvas.drawText(segment, x, baseline, labelHaloPaint)
                        canvas.drawText(segment, x, baseline, labelTextPaint)
                    }
                    x += labelTextPaint.measureText(segment) + gapPx
                }
            }
        }
    }

    private companion object {
        /** 标注左右最小留白（dp）：贴边镂空一半像素也算"出画布"。 */
        const val LABEL_EDGE_MARGIN_DP = 2f

        /**
         * 点要素符号半径（dp）。
         *
         * 绘制与标注偏移共用同一个值：标注背景要让出这个半径，否则会压住圆点。
         * 两处写死两份常量时，改一处忘另一处就会变成"背景盖住半个点"。
         */
        const val POINT_RADIUS_DP = 6f

        /**
         * 行间分隔线的半高（dp）：总高 1dp（≈3px@xxhdpi）。
         *
         * 再细（0.5dp）在瓦片底图上会被抗锯齿吃掉，看起来像虚线；再粗就抢视线。
         */
        const val LABEL_DIVIDER_HALF_DP = 0.5f

        /**
         * 锚点出屏判定的容差（dp，r54f）：屏幕外方向各放宽 16dp。
         *
         * 贴边的图斑"看着还在"，直接卡 0 会让它在边界抖动时标注一闪一闪；
         * 余量又不该大到"图斑真出屏了还挂着标注"，16dp ≈ 一个指尖。
         */
        const val ANCHOR_VIEWPORT_TOLERANCE_DP = 16f

        /** 长方形点的高宽比（r55）：宽 = 2r，高 = 1.2r。 */
        // r56c：比例常量统一在 PointShapeGeometry（后台建快照与逐要素兜底共用一份），
        // 这里不再保留副本 —— 两份常量的必然结果是"快照画的方点和兜底画的差一档"。

        /**
         * 缩放补偿的容差：`2^(Δzoom)` 偏离 1 超过这个值才做画布缩放。
         *
         * 1e-3 相当于 1/1000 个缩放级（≈ 0.07% 的尺寸差），肉眼不可见；
         * 不设容差的话浮点噪声会让每一帧都进 `canvas.scale` 分支。
         */
        const val ZOOM_SCALE_EPS = 1e-3f

        /**
         * 无快照时仍允许逐要素绘制的大小上限（要素数）。
         *
         * 2000 是 r56a 3000 基线的一半：3000 要素静止帧 113ms 已经很难看，
         * 超过这个量级就该等快照，而不是先卡一帧。
         */
        const val LEGACY_DRAW_LIMIT = 2000
        // r54：背景内边距/圆角已升为 LabelSpec 字段（backgroundPaddingDp /
        // backgroundCornerRadiusDp），这里不再保留常量，避免两处默认值漂移。
    }
}

/**
 * overlay 构建计数（r56b 夜 §6.7 判据，r56c 起它就是快照构建次数）。
 *
 * 判据：**连续点选 20 次，这个计数只应在首次 +1，不是 +20**。
 * 每次 +1 都意味着"整层要素被重建一遍"——r56c 引入快照缓存后，
 * 那就是"每次点选清空缓存并全量重建"，帧率会当场崩。
 *
 * 单独放一个对象而不是塞进 `FeatureOverlay` 的 companion：那个 companion 是
 * `private` 的（只服务绘制常量），为了加一个计数把它放开可见性，等于把
 * 十来个内部常量一次性暴露成公开 API。
 */
object OverlaySnapshotCounter {

    @Volatile
    var buildCount: Int = 0
        private set

    /** 由构建方在**建完一批**后调用一次（一批 = 一次图层结构变化）。 */
    fun onBuilt(overlays: Int) {
        buildCount++
        com.example.xiaofucamera.core.bench.BenchProbe.log(
            "snapshot_build n=$buildCount overlays=$overlays"
        )
    }
}
