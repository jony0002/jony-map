package com.example.xiaofucamera.presentation.screen

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.location.Location
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay
import kotlin.math.min

/**
 * 镜头地面视野（视锥 / 方向锥）覆盖层。
 *
 * 为什么不用 osmdroid 的 [org.osmdroid.views.overlay.Polygon]：
 * 6.1.15 中 PolyOverlayWithIW 的 mOutline（LinearRing）在部分构造路径下为 null，
 * setPoints() 会抛 NullPointerException。这里按投影坐标直接绘制 Path，行为完全可控。
 *
 * 尺寸策略：视锥远端半径 ≈ 屏幕短边 × [RADIUS_RATIO]，把像素长度按当前缩放级别
 * 反算成米，因此任意缩放级别下大小稳定可见（类似国土云的“大三角虚线”），
 * 方向由罗盘方位角决定，俯仰越陡半径越短（越贴近看近处地面）。
 */
class FrustumOverlay(context: Context) : Overlay() {

    private val density = context.resources.displayMetrics.density

    private var anchor: GeoPoint? = null
    private var azimuth: Float = 0f
    private var pitch: Float = 0f

    private val outlinePaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.STROKE
        color = 0xFFFFD600.toInt()
        strokeWidth = density * 2f
        pathEffect = DashPathEffect(floatArrayOf(density * 9f, density * 5f), 0f)
    }

    private val fillPaint = Paint().apply {
        isAntiAlias = true
        style = Paint.Style.FILL
        color = 0x22FFD600
    }

    /** 更新镜头位置与朝向（需再调用 mapView.invalidate() 触发重绘）。 */
    fun update(anchor: GeoPoint?, azimuth: Float, pitchFromVertical: Float) {
        this.anchor = anchor
        this.azimuth = azimuth
        this.pitch = pitchFromVertical
    }

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        val center = anchor ?: return
        val w = mapView.width
        val h = mapView.height
        if (w <= 0 || h <= 0) return

        val radiusMeters = (metersPerPixel(mapView) * min(w, h) * RADIUS_RATIO)
            .coerceIn(20.0, 8000.0)
        val corners = ViewFrustum.footprint(
            latitude = center.latitude,
            longitude = center.longitude,
            azimuth = azimuth,
            pitchFromVertical = pitch,
            maxFarDistance = radiusMeters
        )
        if (corners.size < 3) return

        val projection = mapView.projection
        val screen = corners.map { projection.toPixels(it, null) }
        val apex = projection.toPixels(center, null)

        val path = Path()
        path.moveTo(screen[0].x.toFloat(), screen[0].y.toFloat())
        for (i in 1 until screen.size) {
            path.lineTo(screen[i].x.toFloat(), screen[i].y.toFloat())
        }
        path.close()

        canvas.drawPath(path, fillPaint)

        // 张角边：镜头点 → 远端左右两角，形成“大三角”观感
        canvas.drawLine(
            apex.x.toFloat(), apex.y.toFloat(),
            screen[1].x.toFloat(), screen[1].y.toFloat(), outlinePaint
        )
        canvas.drawLine(
            apex.x.toFloat(), apex.y.toFloat(),
            screen[2].x.toFloat(), screen[2].y.toFloat(), outlinePaint
        )
        canvas.drawPath(path, outlinePaint)
    }

    /** 当前缩放级别下 1 像素对应多少米。 */
    private fun metersPerPixel(mapView: MapView): Double {
        val projection = mapView.projection
        val p0 = projection.fromPixels(0, 0) ?: return 1.0
        val p1 = projection.fromPixels(200, 0) ?: return 1.0
        val out = FloatArray(1)
        Location.distanceBetween(p0.latitude, p0.longitude, p1.latitude, p1.longitude, out)
        return (out[0] / 200.0).coerceAtLeast(1e-6)
    }

    companion object {
        /** 视锥远端长度占屏幕短边的比例。 */
        private const val RADIUS_RATIO = 0.35
    }
}
