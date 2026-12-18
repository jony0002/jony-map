package com.example.xiaofucamera.presentation.screen

import android.net.Uri
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import com.example.xiaofucamera.core.BarometerAltitude
import com.example.xiaofucamera.core.SelectedFeatureResolver
import com.example.xiaofucamera.core.SpotIdSanitizer
import com.example.xiaofucamera.domain.altitude.AltitudeResolver
import com.example.xiaofucamera.domain.model.AppSettings
import com.example.xiaofucamera.domain.model.DeviceOrientation
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.SelectedSpot
import com.example.xiaofucamera.domain.model.VectorSpotLayer
import com.example.xiaofucamera.data.map.MapViewFactory
import com.example.xiaofucamera.data.map.ThumbGestureArbiter
import com.example.xiaofucamera.data.map.ThumbPanelPlacement
import com.example.xiaofucamera.data.map.ThumbZoom
import com.example.xiaofucamera.data.spot.MapLayerDisplayRules
import com.example.xiaofucamera.data.spot.VectorLayerOverlay
import com.example.xiaofucamera.data.spot.VectorLayerPrefs
import androidx.compose.runtime.DisposableEffect
import com.example.xiaofucamera.domain.model.GeoFix
import com.example.xiaofucamera.domain.model.WatermarkAlignment
import com.example.xiaofucamera.domain.model.WatermarkBorderStyle
import com.example.xiaofucamera.domain.model.WatermarkColor
import com.example.xiaofucamera.domain.model.WatermarkFontStyle
import com.example.xiaofucamera.domain.model.WatermarkLineBuilder
import com.example.xiaofucamera.domain.model.WatermarkSettings
import com.example.xiaofucamera.domain.model.WatermarkTextEffect
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import com.example.xiaofucamera.presentation.screen.render.LayerRenderPipeline
import com.example.xiaofucamera.presentation.screen.render.RenderTarget
import com.example.xiaofucamera.presentation.screen.render.renderTargetOf
import org.osmdroid.views.overlay.Marker
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/**
 * 缩略图面板尺寸与缩放口径（r47 批复三：**以自适应级别为中心**，不再是写死的 12~20）。
 *
 * 自适应级别 = 把可见图层并集外包框装进面板所需级别（见 [ThumbZoom]），
 * 捏合范围 = 自适应 −2 ~ +4：往下两级别看得到整片地，往上四级别看清单个图斑拐点。
 *
 * **不做级别记忆**（用户裁定）：面板用途是"确认自己在哪、图斑在不在附近"，
 * 每次回到相机页都回到自适应级别，避免"上次捏到 20 级、这次打开一片空白"。
 */
private val THUMB_PANEL_WIDTH_DP = 148.dp
private val THUMB_PANEL_HEIGHT_DP = 168.dp

/**
 * 手动拖动平移后，暂停「跟随定位居中」的时长（毫秒）。
 *
 * 定位每秒都在更新，`setCenter` 会把人刚拖开的视野立刻拉回定位点。
 * 8 秒足够看清"我拖到的那片地在哪"，又不至于长时间失去跟随意愿（走远了会自动跟上）。
 */
private const val MANUAL_PAN_HOLD_MS = 8_000L

/**
 * 一组要素的经纬度外包框 `[minLon, minLat, maxLon, maxLat]`；无有效坐标时 null。
 *
 * SHP 图层用 `store.bbox`（导入期算好的），KML 图层没有预存 bbox，只能就地点一遍——
 * 所以调用方必须 `remember`，别放进每帧路径。
 */
private fun bboxOfFeatures(features: List<com.example.xiaofucamera.domain.model.MapFeature>): DoubleArray? {
    var minLon = Double.MAX_VALUE
    var minLat = Double.MAX_VALUE
    var maxLon = -Double.MAX_VALUE
    var maxLat = -Double.MAX_VALUE
    var any = false
    for (feature in features) {
        for (c in feature.coordinates) {
            if (!c.longitude.isFinite() || !c.latitude.isFinite()) continue
            if (c.longitude < minLon) minLon = c.longitude
            if (c.latitude < minLat) minLat = c.latitude
            if (c.longitude > maxLon) maxLon = c.longitude
            if (c.latitude > maxLat) maxLat = c.latitude
            any = true
        }
    }
    return if (any) doubleArrayOf(minLon, minLat, maxLon, maxLat) else null
}

/**
 * 拍照缩略图面板（对应国土云左侧缩略图）：
 * - 主画面是相机时：面板显示地图缩略图（定位点 + 黄色虚线大三角），点击进入外业地图全屏页；
 * - 主画面是地图时：面板显示相机实时预览小窗，点击小窗切回相机主画面；
 * - 右上角切换按钮：在"相机大画面"与"地图大画面"之间切换（面板内容随之互换）；
 * - 缩略图手势（r50 裁定）：**长按面板 → 拖移面板 / 有位移 → 拖动地图内容 /
 *   轻点 → 进全屏地图 / 双指 → 捏合缩放**，判定见 [ThumbGestureArbiter]。
 */
@Composable
fun ThumbnailPanel(
    settings: AppSettings,
    location: GeoFix?,
    orientation: DeviceOrientation,
    mainShowsMap: Boolean,
    /** 已加载 SHP 图层（与地图页同一个 StateFlow，只读渲染） */
    vectorLayers: List<VectorSpotLayer> = emptyList(),
    /** 已加载 KML/KMZ/任务包图层（同上） */
    mapLayers: List<MapLayer> = emptyList(),
    vectorLayerFlags: Map<String, VectorLayerPrefs.Flags> = emptyMap(),
    selectedSpot: SelectedSpot? = null,
    onOpenMap: () -> Unit,
    onToggleMainView: () -> Unit,
    cameraPreview: @Composable (Modifier) -> Unit,
    modifier: Modifier = Modifier
) {
    var mapView by remember { mutableStateOf<MapView?>(null) }
    var marker by remember { mutableStateOf<Marker?>(null) }
    var frustum by remember { mutableStateOf<FrustumOverlay?>(null) }
    // r56c：缩略图的三级渲染管线（view 就绪后懒创建；不随重组重建，否则每次重组都换一条线程）
    var renderPipeline by remember {
        mutableStateOf<com.example.xiaofucamera.presentation.screen.render.LayerRenderPipeline?>(null)
    }
    var renderListener by remember { mutableStateOf<org.osmdroid.events.MapListener?>(null) }
    // 缩略图被移除（切到大地图/退出）时必须停掉后台线程与监听，否则线程与 MapView 一起泄漏。
    DisposableEffect(Unit) {
        onDispose {
            renderPipeline?.shutdown()
            renderListener?.let { listener -> mapView?.removeMapListener(listener) }
            renderPipeline = null
            renderListener = null
        }
    }
    // 最后一次手动拖动地图的时刻（elapsedRealtime）。定位每秒都在更新中心点，
    // 不豁免的话人刚拖开的视野下一帧就被拉回定位点——"拖不动"就是这么来的。
    // 用数组当容器是为了避免每帧写 MutableState 触发重组。
    val lastManualPanMs = remember { longArrayOf(0L) }

    // ---- 自适应级别（r47 批复三）----
    // 装框对象按优先级选：**选中图斑所在图层 > 离当前定位最近的可见图层 > 可见图层并集**。
    //
    // 为什么要分优先级（真机反馈修正）：并集里只要有一个"跨度过大"的图层（一份 745 要素
    // 的层含北京附近的要素，并集被拉到 2°×11°），自适应就算成 5.5 级，
    // 于是 `maxZoom = 自适应+4 = 9.5`——**捏合放不大**，面板里只剩半张地图。
    // 现场的直觉是"我在哪、图斑在不在附近"，所以以定位附近的那个图层为准才对。
    // 另外只在"图层集合/可见性/选中项/定位位移超过约 1km"时重算——KML 坐标可能上千条。
    val locationCell = location?.let {
        (Math.round(it.latitude * 100.0)) to (Math.round(it.longitude * 100.0))
    }
    val sceneBbox = remember(mapLayers, vectorLayers, vectorLayerFlags, selectedSpot, locationCell) {
        val visibleVectorRects = MapLayerDisplayRules
            .visibleVectorLayers(vectorLayers, vectorLayerFlags)
            .mapNotNull { layer ->
                val b = layer.store.bbox
                if (b.size >= 4) {
                    doubleArrayOf(b[0].toDouble(), b[1].toDouble(), b[2].toDouble(), b[3].toDouble())
                } else {
                    null
                }
            }
        val visibleMapRects = MapLayerDisplayRules.visibleMapLayers(mapLayers)
            .mapNotNull { bboxOfFeatures(it.features) }

        // ① 选中图斑所在图层
        val selectedRect = selectedSpot?.let { spot ->
            vectorLayers.firstOrNull { it.layerName == spot.packName && it.store.bbox.size >= 4 }
                ?.store?.bbox
                ?.let {
                    doubleArrayOf(it[0].toDouble(), it[1].toDouble(), it[2].toDouble(), it[3].toDouble())
                }
                ?: mapLayers.firstOrNull { it.name == spot.packName }
                    ?.let { bboxOfFeatures(it.features) }
        }
        if (selectedRect != null) {
            selectedRect
        } else {
            // ② 定位所在的可见图层（多个都在里面就取最具体的那个）
            // ③ 兜底：都不包含定位时按框心最近挑一个；再不行才用并集
            ThumbZoom.pickSceneRect(
                visibleVectorRects + visibleMapRects,
                location?.latitude,
                location?.longitude
            ) ?: ThumbZoom.unionBbox(visibleVectorRects + visibleMapRects)
        }
    }

    val panelDensity = LocalDensity.current
    // 手势仲裁器（r50）：纯 Kotlin 状态机，Compose 只负责喂事件、执行结论。
    // tapSlop 必须按密度换算——8dp 在 3 倍屏是 24px，写死像素会让"轻点"在大屏上变得极难成立。
    val tapSlopPx = with(panelDensity) { ThumbGestureArbiter.TAP_SLOP_DP.dp.toPx() }
    val gestureArbiter = remember(tapSlopPx) { ThumbGestureArbiter(tapSlopPx = tapSlopPx) }
    // 长按判定要"按住够久"这件事由时钟推进：`AwaitPointerEventScope` 里不能 withTimeout，
    // 而手指静止时根本没有事件可等 —— 所以放一个组合期常驻的 ticker（16ms ≈ 一帧）。
    // 没有手势时 tick 是空操作（path 为 IDLE 或终态，不会改判）。
    LaunchedEffect(gestureArbiter) {
        while (true) {
            gestureArbiter.tick(android.os.SystemClock.uptimeMillis())
            delay(16L)
        }
    }
    // 轻点回调走 rememberUpdatedState：pointerInput 的协程只启动一次，
    // 直接捕获 onOpenMap 会拿到首帧那个（导航 lambda 换引用后就失效）。
    val openMap by rememberUpdatedState(onOpenMap)

    // ---- 面板位置（r50 裁定 7）----
    // 默认位置由调用方的 padding 决定（CameraScreen: align(TopStart)+statusBarsPadding+12/76dp）。
    // 这里只存**相对默认位置的像素偏移**，且只在本次相机页会话内保持：
    // rememberSaveable → 旋转 / 重渲染不回位；不落盘（不碰 DataStore/SharedPreferences），
    // 冷启动一律回到默认位置 —— 用户最终裁定，不要改成持久化。
    var dragX by rememberSaveable { mutableStateOf(0) }
    var dragY by rememberSaveable { mutableStateOf(0) }
    // 面板在**窗口**里的默认左上角与自身尺寸，由布局回报。
    // 为什么不把 12/76dp 与状态栏高度抄一份：抄了就和调用方的布局脱钩，改 padding 就得改两处；
    // 这里每次布局重新量，旋转/换机型自动跟上。用 IntArray 当容器避免每次布局写 State 触发重组。
    val panelMetrics = remember { intArrayOf(0, 0, 0, 0) } // baseLeft, baseTop, width, height
    // 屏幕尺寸用于"防出屏"夹取：拖移发生时再读（此时早已过首帧布局），不参与重组。
    val hostView = LocalView.current

    // 自适应级别 → 以它为中心的捏合范围（−2 / +4，用户批复取值）
    val adaptiveZoom = remember(sceneBbox, panelDensity) {
        ThumbZoom.adaptiveZoom(
            bbox = sceneBbox,
            panelWidthPx = with(panelDensity) { THUMB_PANEL_WIDTH_DP.roundToPx() },
            panelHeightPx = with(panelDensity) { THUMB_PANEL_HEIGHT_DP.roundToPx() }
        )
    }
    val zoomRange = remember(adaptiveZoom) { ThumbZoom.rangeFor(adaptiveZoom) }
    // 首屏落点 = 钳制下限（r49 批复二）：进场即全貌，往上捏看单图斑边界。
    // 只改"落在边界内的哪一处"，边界本身仍由 rangeFor 算（下限 14 级地板 + 三级选层不变）。
    val initialZoom = remember(adaptiveZoom) { ThumbZoom.initialZoomFor(adaptiveZoom) }

    // 场景变化（换了图层 / 改了可见性 / 首次建图）时把级别归到**下限**。
    // ⚠️ 不能并进下面那个 key 含 location 的 LaunchedEffect：定位每秒都在变，
    // 那样人刚捏到的级别会被反复重置回下限，"不做记忆"就变成"记不住"。
    LaunchedEffect(mapView, initialZoom, zoomRange) {
        val view = mapView ?: return@LaunchedEffect
        // 双向钳停交给 MapView 自己的上下限（controller 的所有入口都遵守），
        // 手势回调里再 coerceIn 一次是第二道闸，防的是以后直接调 setZoom 的路径。
        // 顺序：先放宽上限再抬下限——反过来会在中间态出现 minZoomLevel > maxZoomLevel，
        // osmdroid 那一刻会把捏合整个废掉且不报错（真机踩过）。
        view.maxZoomLevel = zoomRange.endInclusive
        view.minZoomLevel = zoomRange.start
        view.controller.setZoom(initialZoom)
        view.invalidate()
        // 日志的「级别=」打的是**首屏实际落点**（= 下限），「自适应=」是算出来的中心值，
        // 现场据此一眼确认"进场即全貌"是否生效（批复三.9）。
        android.util.Log.i(
            "XC_Render",
            "小地图自适应缩放：级别=%.1f 范围=%.1f~%.1f 自适应=%.1f 外包框=%s".format(
                initialZoom, zoomRange.start, zoomRange.endInclusive, adaptiveZoom,
                sceneBbox?.joinToString(",") { "%.5f".format(it) } ?: "无可见图层"
            )
        )
    }

    LaunchedEffect(location, orientation, mapView) {
        val view = mapView ?: return@LaunchedEffect
        val loc = location ?: return@LaunchedEffect
        marker?.position = GeoPoint(loc.latitude, loc.longitude)
        frustum?.update(
            GeoPoint(loc.latitude, loc.longitude),
            // 视锥画在真北朝上的地图上，必须用真北口径（磁北会让锥体整体偏一个磁偏角）
            orientation.trueAzimuth,
            orientation.pitchFromVertical
        )
        // 跟随定位居中；但人刚手动拖开视野时先让一会儿——否则拖动平移做完就被这一行
        // 拉回定位点，手感变成"拖不动"（真机必现）。移动超过豁免时长或场景变化即恢复跟随。
        val nowMs = android.os.SystemClock.elapsedRealtime()
        val sinceManualPan = nowMs - lastManualPanMs[0]
        if (sinceManualPan >= MANUAL_PAN_HOLD_MS) {
            view.controller.setCenter(GeoPoint(loc.latitude, loc.longitude))
        }
        view.invalidate()
    }

    // ---- 已加载图层渲染（v0.2.4 断线修复）----
    // 与地图页/相机页大地图**同一份数据 + 同一套筛选规则**（MapLayerDisplayRules），
    // 只读渲染、不持副本。插到索引 0 → 矢量在下，蓝点/视锥仍压在上面。
    //
    // r56c：缩略图也接三级渲染管线。这个 MapView 是"每帧都在画"的那个——
    // 1 万要素逐要素绘制 840ms/帧，手势（轻点进大地图）会被吞掉，
    // 现场表现就是「小地图点了没反应」。
    DisposableEffect(mapView, vectorLayers, mapLayers, vectorLayerFlags, selectedSpot) {
        val view = mapView
        if (view != null) {
            val density = view.resources.displayMetrics.density
            val pipeline = renderPipeline ?: LayerRenderPipeline(
                mapView = view,
                density = density,
                onInvalidate = { view.invalidate() },
            ).also { created ->
                renderPipeline = created
                val listener = object : org.osmdroid.events.MapListener {
                    override fun onScroll(event: org.osmdroid.events.ScrollEvent?): Boolean {
                        created.onViewportChanged()
                        return false
                    }

                    override fun onZoom(event: org.osmdroid.events.ZoomEvent?): Boolean {
                        created.onViewportChanged()
                        return false
                    }
                }
                renderListener = listener
                view.addMapListener(listener)
            }

            view.overlays.removeAll { it is VectorLayerOverlay || it is FeatureOverlay }
            val layerOverlays = ArrayList<org.osmdroid.views.overlay.Overlay>()
            val targets = ArrayList<RenderTarget>()
            val bucketsOn =
                com.example.xiaofucamera.data.persistence.MapRenderPrefs.isBucketsEnabled(view.context)
            MapLayerDisplayRules.visibleMapLayers(mapLayers).forEach { layer ->
                val overlay = FeatureOverlay(view.context, layer.color).apply {
                    features = layer.features
                    highlightIndex = kmlHighlightIndex(layer, selectedSpot)
                    label = layer.label
                    symbol = layer.symbol
                }
                layerOverlays.add(overlay)
                renderTargetOf(layer, overlay, bucketsOn)?.let { targets.add(it) }
            }
            MapLayerDisplayRules.visibleVectorLayers(vectorLayers, vectorLayerFlags)
                .forEach { layer ->
                    val selIdx = selectedSpot
                        ?.takeIf { it.packName == layer.layerName }
                        ?.let { SelectedFeatureResolver.indexOf(it, layer) } ?: -1
                    layerOverlays.add(VectorLayerOverlay(view.context, layer, selIdx))
                }
            view.overlays.addAll(0, layerOverlays)
            pipeline.setTargets(targets)
            view.invalidate()
        }
        onDispose { }
    }

    Box(
        modifier = modifier
            // 面板位置：记的是相对默认位置的偏移（见上面的 dragX/dragY）
            .offset { IntOffset(dragX, dragY) }
            // 回报「默认左上角 + 自身尺寸」：拖移时据此夹取，保证四边至少留 8dp 在屏幕内。
            // 减去 dragX/dragY 是因为 offset 已经作用在布局上了，减回去才是"默认位置"。
            .onGloballyPositioned { coords ->
                val pos = coords.positionInWindow()
                panelMetrics[0] = pos.x.roundToInt() - dragX
                panelMetrics[1] = pos.y.roundToInt() - dragY
                panelMetrics[2] = coords.size.width
                panelMetrics[3] = coords.size.height
            }
            .size(width = THUMB_PANEL_WIDTH_DP, height = THUMB_PANEL_HEIGHT_DP)
            // 强制裁剪：避免子 View（osmdroid MapView / PreviewView）超出面板范围绘制
            .clipToBounds()
            .border(1.dp, Color.White, RectangleShape)
    ) {
        if (!mainShowsMap) {
            // 主画面是相机 → 面板显示地图缩略图
            AndroidView(
                factory = { viewContext ->
                    // 缩略图 = 标准配置 + 禁手势：面板上方盖了点击层，能拖动会吞掉点击。
                    // 底图源 / 初始缩放 / 初始中心与大地图、内嵌地图共用 MapViewFactory 的一份规则。
                    MapViewFactory.create(
                        viewContext,
                        settings.mapBaseLayer,
                        settings.tiandituApiKey,
                        interactive = false
                    ).apply {
                        val density = viewContext.resources.displayMetrics.density
                        val dot = LocationConeDrawable(density, drawCone = false)
                        val locationMarker = Marker(this).apply {
                            icon = dot
                            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                            setInfoWindow(null)
                        }
                        val foot = FrustumOverlay(viewContext)
                        overlays.add(foot)
                        overlays.add(locationMarker)
                        mapView = this
                        marker = locationMarker
                        frustum = foot
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            // 手势层（r50 用户裁定，含当天追加的语义修正）：
            //   **长按面板（按住不动）→ 拖移整个面板**；
            //   **一有位移（无论快慢、无论按多久）→ 拖动框内地图**；
            //   **轻点 → 进全屏地图**；**双指 → 捏合缩放**。四者互斥。
            //
            // 判定全部收在 [ThumbGestureArbiter]（纯 Kotlin、可单测），这里只做接线：
            //   1) ticker 协程每 16ms 推进一次仲裁器——`AwaitPointerEventScope` 里不能
            //      `withTimeout`，而手指静止时又没有事件可等，所以"按住够久"只能由外部时钟推；
            //   2) 事件泵把 按下 / 手指数 / 位移 / 抬手 喂给仲裁器，**只执行它的结论**。
            //
            // `requireUnconsumed = true`：右上角"切换主画面"圆钮压在同一块面板上，它消费掉
            // down 之后这里就不接管——否则点一下圆钮会**同时**跳进大地图（r49 的静默重复触发）。
            //
            // 拖地图/拖面板都不能靠 `interactive = true`（那会让 MapView 吞掉触摸，连轻点都
            // 收不到，这也是当初 interactive=false 的原因），所以手写"控制器平移 + 手动重绘"。
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .pointerInput(mapView, zoomRange, gestureArbiter) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = true)
                            gestureArbiter.onDown(down.uptimeMillis)
                            var lastPanLogMs = 0L
                            var lastPanelLogMs = 0L
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                gestureArbiter.onPointerCount(event.changes.count { it.pressed })
                                gestureArbiter.onMove((change.position - down.position).getDistance())
                                // 手指静止时没有位移事件也能"到点"，所以每帧都推进一次
                                gestureArbiter.tick(change.uptimeMillis)

                                // 手指往右 = 地图内容往右 = 视口往左 → 位移量取负
                                val delta = change.position - change.previousPosition
                                when (gestureArbiter.path) {
                                    ThumbGestureArbiter.Path.MAP_PAN -> {
                                        val view = mapView
                                        if (view != null && (delta.x != 0f || delta.y != 0f)) {
                                            view.controller.scrollBy(
                                                -delta.x.roundToInt(), -delta.y.roundToInt()
                                            )
                                            view.invalidate()
                                            // 让"跟随定位居中"先让路（见 MANUAL_PAN_HOLD_MS），
                                            // 否则拖完下一帧就被 setCenter 拉回，手感是"拖不动"
                                            lastManualPanMs[0] =
                                                android.os.SystemClock.elapsedRealtime()
                                            val now = android.os.SystemClock.elapsedRealtime()
                                            if (now - lastPanLogMs > 500L) {
                                                lastPanLogMs = now
                                                android.util.Log.i(
                                                    "XC_Render",
                                                    "小地图拖动平移：Δ=(%.0f,%.0f) 中心=%.5f,%.5f".format(
                                                        delta.x, delta.y,
                                                        view.mapCenter.latitude,
                                                        view.mapCenter.longitude
                                                    )
                                                )
                                            }
                                        }
                                        // 消费移动与抬手：拖过地图之后松手绝不能再当轻点
                                        change.consume()
                                    }

                                    ThumbGestureArbiter.Path.PANEL_DRAG -> {
                                        val dx = delta.x.roundToInt()
                                        val dy = delta.y.roundToInt()
                                        if (dx != 0 || dy != 0) {
                                            // 防出屏：面板四边至少留 8dp（裁定 7c）。
                                            // 屏幕尺寸在拖移发生时读一次即可——旋转会重建组合。
                                            val root = hostView.rootView
                                            val target = ThumbPanelPlacement.clampToScreen(
                                                leftPx = panelMetrics[0] + dragX + dx,
                                                topPx = panelMetrics[1] + dragY + dy,
                                                panelWidthPx = panelMetrics[2],
                                                panelHeightPx = panelMetrics[3],
                                                screenWidthPx = root.width,
                                                screenHeightPx = root.height,
                                                marginPx = with(panelDensity) {
                                                    ThumbPanelPlacement.EDGE_MARGIN_DP.dp.roundToPx()
                                                }
                                            )
                                            // 夹取后的位置再折算回"相对默认位置的偏移"
                                            dragX = target.left - panelMetrics[0]
                                            dragY = target.top - panelMetrics[1]
                                            val now = android.os.SystemClock.elapsedRealtime()
                                            if (now - lastPanelLogMs > 400L) {
                                                lastPanelLogMs = now
                                                android.util.Log.i(
                                                    "XC_Render",
                                                    "小地图面板拖移：新位置=(%d,%d)".format(
                                                        target.left, target.top
                                                    )
                                                )
                                            }
                                        }
                                        change.consume()
                                    }

                                    ThumbGestureArbiter.Path.PINCH -> {
                                        val view = mapView
                                        val zoom = event.calculateZoom()
                                        if (view != null && zoom != 1f) {
                                            val from = view.zoomLevelDouble
                                            val to = (from * zoom).coerceIn(zoomRange)
                                            if (to != from) {
                                                view.controller.setZoom(to)
                                                // interactive=false 下控制器改级别不会自己重绘
                                                view.invalidate()
                                                android.util.Log.i(
                                                    "XC_Render",
                                                    "小地图捏合缩放：%.1f → %.1f（范围 %.1f~%.1f）".format(
                                                        from, to,
                                                        zoomRange.start, zoomRange.endInclusive
                                                    )
                                                )
                                            }
                                            event.changes.forEach { it.consume() }
                                        }
                                    }

                                    ThumbGestureArbiter.Path.PENDING,
                                    ThumbGestureArbiter.Path.IDLE -> Unit
                                }

                                if (!change.pressed) {
                                    // 抬手：只有 TAP 进大地图；其余三路径一律吞掉事件
                                    val result = gestureArbiter.onUp(change.uptimeMillis)
                                    if (result != null) change.consume()
                                    if (result == ThumbGestureArbiter.UpResult.TAP) openMap()
                                    break
                                }
                            }
                        }
                    }
            )
        } else {
            // 主画面是地图 → 面板显示相机实时预览小窗，点击切回相机主画面
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
            ) {
                cameraPreview(Modifier.fillMaxSize())
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .clickable(onClick = onToggleMainView)
                )
            }
        }

        // 右上角：相机大画面 ↔ 地图大画面 切换
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .size(28.dp)
                .background(Color.Black.copy(alpha = 0.5f), CircleShape)
                .clickable { onToggleMainView() },
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.SwapHoriz,
                contentDescription = "切换主画面",
                tint = Color.White,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

/**
 * 可拖动水印预览（所见即所得）。
 *
 * 与成片渲染严格对齐的地方：
 * - 文本行由 [WatermarkLineBuilder] 统一生成，预览与拍照用同一份数据；
 * - 字号 / 字体 / 字间距 / 行间距 / 颜色 / 透明度 / 对齐 / 文字效果，
 *   背景色 / 边框样式 / 边框颜色 / 圆角，全部按设置实时渲染；
 * - 位置语义与成片一致：positionX 是锚点横坐标、positionY 是首行基线，
 *   对齐方式决定锚点落在文本块的左 / 中 / 右。
 *
 * 另外做了整块吸附：文本块超出容器时整体内收，
 * 避免默认 positionY=0.9 加上多行内容后，后面的行（如坐标、地址）被裁到画面外看不见。
 */
@Composable
fun WatermarkPreview(
    settings: WatermarkSettings,
    location: GeoFix?,
    azimuth: Float,
    pitch: Float,
    roll: Float,
    address: String?,
    onPositionChange: (Float, Float) -> Unit,
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    if (!settings.enabled) return

    // 海拔：优先级 / 兜底 / 校准判据统一在 AltitudeResolver（与成片共用同一份），
    // 这里只负责「取当前值」——预览要的是实时读数，成片要的是拍摄瞬间读数，取数时刻不同。
    // 0.5 米门槛（华为等机型 hasAltitude()=true 但值是 0.0）也在 Resolver 内部，调用方不要再判断。
    val altitudeReading = AltitudeResolver.resolve(
        // GeoFix.altitudeMeters 已经是「null = 本次定位不含高度」，
        // 不再需要在这里判 hasAltitude()；0.5 米噪声门槛仍在 Resolver 内部
        gnssAltitudeMeters = location?.altitudeMeters,
        barometricMeters = rememberBarometricSnapshot()
    )
    LaunchedEffect(altitudeReading.calibrateBarometerWith) {
        altitudeReading.calibrateBarometerWith?.let(BarometerAltitude::calibrate)
    }

    val lines = remember(settings, location, altitudeReading, azimuth, pitch, roll, address) {
        WatermarkLineBuilder.build(
            settings = settings,
            latitude = location?.latitude,
            longitude = location?.longitude,
            altitude = altitudeReading.meters,
            altitudeEstimated = altitudeReading.estimated,
            azimuth = azimuth,
            pitch = pitch,
            roll = roll,
            address = address,
            deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}"
        )
    }
    if (lines.isEmpty()) return

    val density = LocalDensity.current
    val fontPx = with(density) { settings.fontSize.sp.toPx() }
    val textAlign = when (settings.alignment) {
        WatermarkAlignment.CENTER -> TextAlign.Center
        WatermarkAlignment.RIGHT -> TextAlign.Right
        WatermarkAlignment.LEFT -> TextAlign.Left
    }

    var containerWidth by remember { mutableStateOf(0f) }
    var containerHeight by remember { mutableStateOf(0f) }
    var blockWidth by remember { mutableStateOf(0) }
    var blockHeight by remember { mutableStateOf(0) }

    // 锚点用像素保存；外部改设置（保存面板 / 旋转屏幕）时重新同步
    var anchorX by remember(containerWidth, settings.positionX) {
        mutableStateOf(settings.positionX * containerWidth)
    }
    var anchorY by remember(containerHeight, settings.positionY) {
        mutableStateOf(settings.positionY * containerHeight)
    }

    // 水平锚点 → 文本块左边距
    val leftFor: (Float) -> Float = { anchor ->
        val left = when (settings.alignment) {
            WatermarkAlignment.CENTER -> anchor - blockWidth / 2f
            WatermarkAlignment.RIGHT -> anchor - blockWidth
            WatermarkAlignment.LEFT -> anchor
        }
        left.coerceIn(0f, (containerWidth - blockWidth).coerceAtLeast(0f))
    }
    // 底部安全边距：与成片一致（画面高度 5%）；锚底边后不管几行都留得住这段距离
    val bottomSafe = containerHeight * 0.05f
    // 竖直：positionY 是整块水印的底边（与成片同一语义），块底 - 块高 = 块顶
    val topFor: (Float) -> Float = { anchor ->
        (anchor - blockHeight).coerceIn(
            0f,
            (containerHeight - blockHeight - bottomSafe).coerceAtLeast(0f)
        )
    }

    Box(
        modifier = modifier.onSizeChangedCompat { width, height ->
            containerWidth = width.toFloat()
            containerHeight = height.toFloat()
        }
    ) {
        WatermarkBlock(
            lines = lines,
            settings = settings,
            modifier = Modifier
                .offset { IntOffset(leftFor(anchorX).roundToInt(), topFor(anchorY).roundToInt()) }
                .onSizeChangedCompat { width, height ->
                    blockWidth = width
                    blockHeight = height
                }
                // 点一下屏幕上的水印文字就进水印设置——这是最符合直觉的入口。
                // 与下面的拖动手势共存：手指没超过 touch slop 就是点击，超过了才算拖动。
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { onOpenSettings() },
                        onLongPress = { onOpenSettings() }
                    )
                }
                .pointerInput(settings.alignment, containerWidth, containerHeight, blockWidth, blockHeight) {
                    detectDragGestures(
                        onDragEnd = {
                            if (containerWidth > 0f && containerHeight > 0f) {
                                val left = leftFor(anchorX)
                                val top = topFor(anchorY)
                                // 反算回锚点坐标后写回设置，保证与成片一致
                                val writtenX = when (settings.alignment) {
                                    WatermarkAlignment.CENTER -> left + blockWidth / 2f
                                    WatermarkAlignment.RIGHT -> left + blockWidth
                                    WatermarkAlignment.LEFT -> left
                                }
                                onPositionChange(
                                    (writtenX / containerWidth).coerceIn(0f, 1f),
                                    ((top + blockHeight) / containerHeight).coerceIn(0f, 1f)
                                )
                            }
                        }
                    ) { change, dragAmount ->
                        change.consume()
                        anchorX = (anchorX + dragAmount.x).coerceIn(0f, containerWidth)
                        anchorY = (anchorY + dragAmount.y).coerceIn(0f, containerHeight)
                    }
                }
        )
    }
}

/** 绘制水印文本块：背景 → 边框 → 文字效果层 → 正文。 */
@Composable
private fun WatermarkBlock(
    lines: List<String>,
    settings: WatermarkSettings,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val fontPx = with(density) { settings.fontSize.sp.toPx() }
    val opacity = settings.opacity.coerceIn(0f, 1f)
    val textColor = Color(settings.textColor.colorValue.toInt()).copy(alpha = opacity)
    val effectColor = Color(settings.shadowColor.colorValue.toInt()).copy(alpha = opacity)
    val cornerPx = with(density) { settings.cornerRadius.coerceAtLeast(0f).dp.toPx() }
    val padH = with(density) { (fontPx * 0.35f).toDp() }
    val padV = with(density) { (fontPx * 0.28f).toDp() }
    val effectShift = with(density) { (fontPx * 0.06f).coerceAtLeast(1f).toDp() }

    val weight = when (settings.fontStyle) {
        WatermarkFontStyle.BOLD, WatermarkFontStyle.BOLD_ITALIC -> FontWeight.Bold
        else -> FontWeight.Normal
    }
    val fontStyle = when (settings.fontStyle) {
        WatermarkFontStyle.ITALIC, WatermarkFontStyle.BOLD_ITALIC -> FontStyle.Italic
        else -> FontStyle.Normal
    }
    val family = when (settings.fontStyle) {
        WatermarkFontStyle.MONOSPACE -> FontFamily.Monospace
        WatermarkFontStyle.SERIF -> FontFamily.Serif
        WatermarkFontStyle.HANDWRITING -> FontFamily.Cursive
        else -> FontFamily.Default
    }
    val textAlign = when (settings.alignment) {
        WatermarkAlignment.CENTER -> TextAlign.Center
        WatermarkAlignment.RIGHT -> TextAlign.Right
        WatermarkAlignment.LEFT -> TextAlign.Left
    }

    val baseStyle = TextStyle(
        fontSize = settings.fontSize.sp,
        fontWeight = weight,
        fontStyle = fontStyle,
        fontFamily = family,
        letterSpacing = (settings.letterSpacing * 0.1f).em,
        lineHeight = (settings.fontSize * settings.lineSpacing.coerceAtLeast(1f)).sp,
        textAlign = textAlign,
        shadow = when (settings.textEffect) {
            WatermarkTextEffect.SHADOW -> Shadow(
                color = effectColor.copy(alpha = opacity * 0.85f),
                offset = Offset(1f, 1f),
                blurRadius = fontPx * 0.12f
            )

            WatermarkTextEffect.GLOW -> Shadow(
                color = effectColor,
                offset = Offset.Zero,
                blurRadius = fontPx * 0.45f
            )

            else -> null
        }
    )

    Box(
        modifier = modifier
            .drawBehind {
                val radius = if (settings.borderStyle == WatermarkBorderStyle.ROUNDED ||
                    settings.borderStyle == WatermarkBorderStyle.NONE
                ) {
                    cornerPx
                } else {
                    0f
                }
                val alphaInt = (opacity * 255).toInt().coerceIn(0, 255)
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    if (settings.backgroundColor != WatermarkColor.TRANSPARENT) {
                        val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = settings.backgroundColor.colorValue.toInt()
                            alpha = alphaInt
                            style = android.graphics.Paint.Style.FILL
                        }
                        native.drawRoundRect(
                            0f, 0f, size.width, size.height, radius, radius, fill
                        )
                    }
                    if (settings.borderStyle != WatermarkBorderStyle.NONE) {
                        val stroke = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = settings.borderColor.colorValue.toInt()
                            style = android.graphics.Paint.Style.STROKE
                            strokeWidth = (fontPx * 0.06f).coerceAtLeast(1.5f)
                        }
                        when (settings.borderStyle) {
                            WatermarkBorderStyle.DASHED -> stroke.pathEffect =
                                android.graphics.DashPathEffect(
                                    floatArrayOf(stroke.strokeWidth * 4f, stroke.strokeWidth * 3f),
                                    0f
                                )

                            WatermarkBorderStyle.DOUBLE -> stroke.strokeWidth *= 2f
                            else -> Unit
                        }
                        val inset = stroke.strokeWidth / 2f
                        native.drawRoundRect(
                            inset, inset, size.width - inset, size.height - inset,
                            radius, radius, stroke
                        )
                    }
                }
            }
            .padding(horizontal = padH, vertical = padV)
    ) {
        when (settings.textEffect) {
            // 描边：先在 8 个方向铺一层效果色文字，再压正文
            WatermarkTextEffect.OUTLINE -> {
                OutlineOffsets.forEach { (dx, dy) ->
                    WatermarkLines(
                        lines = lines,
                        style = baseStyle,
                        color = effectColor,
                        alignment = settings.alignment,
                        modifier = Modifier.offset(x = effectShift * dx, y = effectShift * dy)
                    )
                }
            }

            // 浮雕：左上亮、右下暗，伪立体
            WatermarkTextEffect.EMBOSS -> {
                WatermarkLines(
                    lines = lines,
                    style = baseStyle,
                    color = effectColor.copy(alpha = opacity * 0.55f),
                    alignment = settings.alignment,
                    modifier = Modifier.offset(x = effectShift, y = effectShift)
                )
                WatermarkLines(
                    lines = lines,
                    style = baseStyle,
                    color = Color.White.copy(alpha = opacity * 0.45f),
                    alignment = settings.alignment,
                    modifier = Modifier.offset(x = -effectShift, y = -effectShift)
                )
            }

            else -> Unit
        }
        WatermarkLines(
            lines = lines,
            style = baseStyle,
            color = textColor,
            alignment = settings.alignment
        )
    }
}

/** 描边 8 方向偏移（单位：1 个 effectShift）。 */
private val OutlineOffsets = listOf(
    -1f to -1f, 0f to -1f, 1f to -1f,
    -1f to 0f, 1f to 0f,
    -1f to 1f, 0f to 1f, 1f to 1f
)

@Composable
private fun WatermarkLines(
    lines: List<String>,
    style: TextStyle,
    color: Color,
    alignment: WatermarkAlignment,
    modifier: Modifier = Modifier
) {
    // Column 的宽度取最长一行；再按对齐方式把较短的行摆进去，
    // 否则每行都是 wrapContent 宽度，textAlign 不会生效（看起来永远左对齐）。
    Column(
        modifier = modifier,
        horizontalAlignment = when (alignment) {
            WatermarkAlignment.CENTER -> Alignment.CenterHorizontally
            WatermarkAlignment.RIGHT -> Alignment.End
            WatermarkAlignment.LEFT -> Alignment.Start
        }
    ) {
        lines.forEach { line ->
            Text(
                text = line,
                color = color,
                style = style,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/** 测量容器尺寸（Compose 无内置 onSizeChanged）。 */
private fun Modifier.onSizeChangedCompat(
    onSizeChanged: (Int, Int) -> Unit
): Modifier = this.layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    onSizeChanged(placeable.width, placeable.height)
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}
