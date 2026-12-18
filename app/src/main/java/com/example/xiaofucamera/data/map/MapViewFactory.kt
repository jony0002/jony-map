package com.example.xiaofucamera.data.map

import android.content.Context
import com.example.xiaofucamera.domain.model.MapBaseLayer
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView

/**
 * MapView 的创建与标准配置。
 *
 * 合并前相机页的缩略地图与地图页各自 `remember { MapView(context) }` 再手配一遍
 * （multiTouch / 隐藏内置缩放按钮 / 初始 17 级 / 初始中心 / 底图源），两份配置逐行相同，
 * 改一处忘另一处就会出现"缩略图与大地图行为不一样"。
 *
 * 这些是 osmdroid 的平台调用，属于展示层的实现细节，放在 data 层集中管理；
 * Composable 只负责把它挂到 `AndroidView` 上。
 */
object MapViewFactory {

    /** 初始与「回到当前位置」统一用的缩放级；与相机页缩略图相同比例尺。 */
    const val DEFAULT_ZOOM = 17.0

    /**
     * MapView 尚未 layout 时 `zoomToBoundingBox` 会被压到最小缩放（表现为"打开地图是世界全览"），
     * 所以初始中心给一个固定点，等首次定位再居中。
     */
    val DEFAULT_CENTER = GeoPoint(39.9091, 116.3970)

    /**
     * 创建并应用标准配置的 MapView。**必须在主线程调用**（构造过程会碰 View 与 resources）。
     *
     * @param interactive 是否允许手势缩放/拖动。缩略图传 false——它上面盖了一层点击层用来打开
     *   全屏地图，能拖动反而会吞掉点击；大地图与相机页内嵌地图传 true。
     */
    fun create(
        context: Context,
        baseLayer: MapBaseLayer,
        tiandituApiKey: String,
        interactive: Boolean = true
    ): MapView = MapView(context).apply {
        applyStandardConfig(this, baseLayer, tiandituApiKey, interactive)
    }

    /** 把标准配置套到已有实例上（`AndroidView.factory` 里复用同一份规则）。 */
    fun applyStandardConfig(
        view: MapView,
        baseLayer: MapBaseLayer,
        tiandituApiKey: String,
        interactive: Boolean = true
    ) {
        view.setTileSource(MapTileSources.resolve(baseLayer, tiandituApiKey))
        view.setMultiTouchControls(interactive)
        // 隐藏 osmdroid 内置 +/- 控件：地图页用右下自绘工具组，缩略图太小放不下。
        // 这一句同时替代了已废弃的 setBuiltInZoomControls(false)
        view.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        view.controller.setZoom(DEFAULT_ZOOM)
        view.controller.setCenter(DEFAULT_CENTER)
    }

    /** 底图或天地图 Key 变化时切换瓦片源。 */
    fun applyTileSource(
        view: MapView,
        baseLayer: MapBaseLayer,
        tiandituApiKey: String
    ) {
        view.setTileSource(MapTileSources.resolve(baseLayer, tiandituApiKey))
    }

    /**
     * 回收。
     *
     * osmdroid 要求离开页面时 detach，否则 tile provider 与它持有的线程/缓存会跟着
     * MapView 实例一起悬着，等 GC——多进出几次地图页就是几份。`runCatching` 是因为
     * 重复 detach 会抛；Composable 重组边界上重复调用比漏调更常见。
     */
    fun release(view: MapView) {
        runCatching { view.onDetach() }
    }
}
