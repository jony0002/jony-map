package com.example.xiaofucamera.presentation.screen.render

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.presentation.screen.FeatureOverlay
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.views.MapView

/**
 * 为一个 [MapView] 装配 r56c 三级渲染管线（**每个 MapView 一条**）。
 *
 * 为什么必须一个 View 一条：视口是 View 的属性，请求号/后台线程/防抖窗口都挂在
 * "这个视口"上。三个 MapView（地图页、相机页大地图、相机页缩略图）共用一条管线，
 * 会把三份视口混进同一个 requestId——表现为"缩略图缩放把地图页的快照作废"。
 *
 * 三个调用点（地图页 / 相机页大地图 / 相机页缩略图）必须都接上：
 * 只接地图页时，相机页缩略图仍是逐要素绘制，1 万要素下 840ms/帧，
 * 触摸事件会被吞——r56b 记录的「小地图轻点进不去大地图」就是这个症状。
 */
@Composable
fun rememberLayerRenderPipeline(mapView: MapView): LayerRenderPipeline {
    val density = LocalDensity.current.density
    val pipeline = remember(mapView) {
        LayerRenderPipeline(
            mapView = mapView,
            density = density,
            onInvalidate = { mapView.invalidate() },
        )
    }
    // 离开页面必须停：管线持有 mapView，不停就是稳定泄漏。
    DisposableEffect(pipeline) {
        onDispose { pipeline.shutdown() }
    }
    // 视口变化只重置 250ms 防抖窗口（拖动期间靠 canvas.translate 顶着）。
    DisposableEffect(mapView, pipeline) {
        val listener = object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                pipeline.onViewportChanged()
                return false
            }

            override fun onZoom(event: ZoomEvent?): Boolean {
                pipeline.onViewportChanged()
                return false
            }
        }
        mapView.addMapListener(listener)
        onDispose { mapView.removeMapListener(listener) }
    }
    return pipeline
}

/**
 * 把一个图层登记成渲染目标（overlay 由调用方创建并挂到 mapView）。
 *
 * @param bucketsEnabled false = 不接管（走 r55 逐要素绘制），用于现场回退与保真对比；
 *   此时返回 null，调用方不要把它加进目标列表。
 */
fun renderTargetOf(
    layer: MapLayer,
    overlay: FeatureOverlay,
    bucketsEnabled: Boolean,
): RenderTarget? {
    overlay.awaitsSnapshot = bucketsEnabled
    if (!bucketsEnabled) return null
    return RenderTarget(
        layerName = layer.name,
        features = layer.features,
        symbol = layer.symbol,
        label = layer.label,
        defaultColor = layer.color,
        symbolHash = (layer.symbol?.hashCode() ?: 0) * 31 + (layer.label?.hashCode() ?: 0),
        apply = { snapshot -> overlay.snapshot = snapshot },
    )
}
