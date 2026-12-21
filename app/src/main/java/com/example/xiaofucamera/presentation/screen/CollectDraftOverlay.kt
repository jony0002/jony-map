package com.example.xiaofucamera.presentation.screen

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

/**
 * 采集手绘草稿预览 Overlay（块3，2026-12-21 拍板 ①）。
 *
 * 与 [FeatureOverlay] 同思路：不走 osmdroid 的 Polyline/Polygon，直接 Canvas 投影绘制，
 * 随地图平移缩放自动重投影：
 * - 点：单个顶点标记；
 * - 线：顶点间实线折线；
 * - 面：折线 + 首尾虚线（提示自动闭合）+ 半透明填充；
 * - 所有顶点画白底蓝边圆点（首点略大，便于辨认起点）。
 *
 * 恒不消费手势（Overlay 默认返回 false）：点按仍由 [SpotTapOverlay] 交给 MapScreen。
 */
class CollectDraftOverlay(context: Context) : Overlay() {

    var points: List<GeoCoordinate> = emptyList()
    var geometryType: FeatureType = FeatureType.POINT

    private val density = context.resources.displayMetrics.density

    private val strokePaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeWidth = density * 2.5f
        color = DRAFT_COLOR
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val fillPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
        color = DRAFT_FILL_COLOR
    }
    private val closePaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeWidth = density * 2f
        color = DRAFT_COLOR
        pathEffect = DashPathEffect(floatArrayOf(6f * density, 4f * density), 0f)
    }
    private val vertexFillPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
        color = 0xFFFFFFFF.toInt()
    }
    private val vertexStrokePaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        strokeWidth = density * 2f
        color = DRAFT_COLOR
    }
    private val path = Path()

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val pts = points
        if (pts.isEmpty()) return
        val projection = mapView.projection
        val screen = pts.map { projection.toPixels(GeoPoint(it.latitude, it.longitude), null) }
        when (geometryType) {
            FeatureType.POINT -> Unit
            FeatureType.LINE -> if (screen.size >= 2) {
                for (i in 1 until screen.size) {
                    canvas.drawLine(
                        screen[i - 1].x.toFloat(), screen[i - 1].y.toFloat(),
                        screen[i].x.toFloat(), screen[i].y.toFloat(),
                        strokePaint,
                    )
                }
            }
            FeatureType.POLYGON -> {
                if (screen.size >= 2) {
                    for (i in 1 until screen.size) {
                        canvas.drawLine(
                            screen[i - 1].x.toFloat(), screen[i - 1].y.toFloat(),
                            screen[i].x.toFloat(), screen[i].y.toFloat(),
                            strokePaint,
                        )
                    }
                }
                if (screen.size >= 3) {
                    path.reset()
                    path.moveTo(screen[0].x.toFloat(), screen[0].y.toFloat())
                    for (i in 1 until screen.size) {
                        path.lineTo(screen[i].x.toFloat(), screen[i].y.toFloat())
                    }
                    path.close()
                    canvas.drawPath(path, fillPaint)
                    canvas.drawLine(
                        screen.last().x.toFloat(), screen.last().y.toFloat(),
                        screen.first().x.toFloat(), screen.first().y.toFloat(),
                        closePaint,
                    )
                }
            }
        }
        val r = density * 5f
        screen.forEachIndexed { i, p ->
            val radius = if (i == 0) r * 1.25f else r
            canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), radius, vertexFillPaint)
            canvas.drawCircle(p.x.toFloat(), p.y.toFloat(), radius, vertexStrokePaint)
        }
    }

    private companion object {
        const val DRAFT_COLOR = 0xFF1E88E5.toInt()
        const val DRAFT_FILL_COLOR = 0x331E88E5
    }
}
