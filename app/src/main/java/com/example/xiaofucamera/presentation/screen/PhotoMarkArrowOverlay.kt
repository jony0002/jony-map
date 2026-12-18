package com.example.xiaofucamera.presentation.screen

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.drawable.BitmapDrawable
import android.view.MotionEvent
import coil.imageLoader
import coil.request.ImageRequest
import com.example.xiaofucamera.domain.model.PhotoMarkItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.Projection
import org.osmdroid.views.overlay.Overlay

/**
 * 照片标记箭头层（v0.2.1 第 11+12 件 + 打磨批次第 1 件）：
 *
 * - **双态（打磨批复 1-2，颜色跟随参照项目黄/红体系）**：
 *   未查看 = 黄边框空心箭头（参照 photo.png）；当前查看 = 缩略图填充 +
 *   红边框（参照 photo2.png 的红描边 + 我们的缩略图填充增强）。
 *   品红仅保留给要素选中高亮，不再用于箭头。
 * - **尺寸（打磨批复 1-4，按参照素材 photo.png 34×102 等比复刻）**：
 *   1px = 0.5dp → 头半宽 7.5dp / 头底边距拍摄点 19dp / 箭尖距拍摄点 44dp /
 *   尾环外半径 4dp（总高 44dp ≈ 旧版 24dp 的 1.8 倍）。
 *   **zoom 缩放行为**：参照项目 waypoint 箭头走 native 引擎按位图原尺寸
 *   固定屏幕渲染（jadx 实证仅地理参考影像叠加用 getScale()*4 随图缩放），
 *   故本层保持固定屏幕尺寸不随 zoom 缩放。
 * - **EXIF 方位角定向**：GPSImgDirection（0°=北=屏上方），Canvas.rotate
 *   以拍摄点为轴；无方位角只画圆点（不误导方向）。
 * - **缩略图清晰度（打磨批复 1-3）**：按显示包围盒长边 ×2.5 分辨率解码
 *   （Coil 内存缓存 key 天然含 size 档位），消除旧版 96px 固定档的马赛克。
 * - **点击**：onSingleTapConfirmed 屏幕距离 24dp 内最近箭头命中，
 *   消费事件（不落入 SpotTapOverlay 的图斑点选）。
 *
 * 绘制全部走 Projection 现场换算（照片量级数百，无网格索引必要）；
 * 缩放/平移零重建（不像 Marker 方案那样逐张建对象）。
 */
internal class PhotoMarkArrowOverlay(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onArrowClick: (PhotoMarkItem) -> Unit,
) : Overlay() {

    private class Arrow(
        val item: PhotoMarkItem,
        val point: GeoPoint,
    )

    private val density = context.resources.displayMetrics.density

    // ---- 数据（submit 在主线程整体替换，绘制读不可变快照） ----
    private var arrows: List<Arrow> = emptyList()
    private var viewingPath: String? = null

    // ---- 缩略图缓存（同一时刻至多一张：当前查看照片） ----
    private var thumbBitmap: Bitmap? = null
    private var thumbJob: Job? = null

    // ---- 画笔（复用，零每帧分配；色值取自参照素材实测） ----
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = YELLOW
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val strokeViewedPaint = Paint(strokePaint).apply { color = RED }
    private val dotFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = RED
        style = Paint.Style.FILL
    }
    private val dotStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = YELLOW
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }

    private val scratchPoint = android.graphics.Point()
    private val scratchPath = Path()

    /** 整体替换标记集（主线程调用）：重建轻量快照并触发缩略图补载。 */
    fun submit(items: List<PhotoMarkItem>, currentViewingPath: String?) {
        arrows = items.filter { it.latitude != null && it.longitude != null }
            .map { Arrow(it, GeoPoint(it.latitude!!, it.longitude!!)) }
        setViewing(currentViewingPath)
    }

    /** 切换「当前查看照片」（点箭头/定位拍摄点后调用）；null = 无。 */
    fun setViewing(path: String?) {
        viewingPath = path
        if (path == null) {
            thumbBitmap = null
            thumbJob?.cancel()
        } else if (thumbPathFor != path) {
            loadThumbnail(path)
        }
    }

    private var thumbPathFor: String? = null

    /**
     * 缩略图解码目标（打磨批复 1-3）：显示包围盒长边 ×[THUMB_OVERSAMPLE]。
     * Coil 内存缓存 key 含 size，同一路径不同档位各存一份 → 换分辨率档不串档。
     */
    private fun thumbTargetPx(): Int {
        val boxW = 2 * HEAD_HW_DP * density
        val boxH = (TIP_LEN_DP + DOT_R_DP * 0.6f) * density
        return kotlin.math.ceil((maxOf(boxW, boxH) * THUMB_OVERSAMPLE).toDouble()).toInt()
    }

    private fun loadThumbnail(path: String) {
        thumbJob?.cancel()
        thumbBitmap = null
        thumbPathFor = path
        val targetPx = thumbTargetPx()
        thumbJob = scope.launch {
            val bmp = withContext(Dispatchers.IO) {
                val request = ImageRequest.Builder(context)
                    .data(java.io.File(path))
                    .size(targetPx)
                    .allowHardware(false) // Overlay 画布软件绘制，禁 hardware bitmap
                    .build()
                val result = context.imageLoader.execute(request)
                (result.drawable as? BitmapDrawable)?.bitmap
                    ?: loadDownsampled(path, targetPx) // Coil 失败兜底直读
            }
            if (viewingPath == path && bmp != null) {
                thumbBitmap = bmp
                mapViewOrNull?.invalidate()
            }
        }
    }

    private var mapViewOrNull: MapView? = null

    override fun draw(canvas: Canvas, mapView: MapView, shadow: Boolean) {
        if (shadow) return
        mapViewOrNull = mapView
        val p = scratchPoint
        val tolPx = TAP_TOLERANCE_DP * density
        val rDot = DOT_R_DP * density
        val shaftHw = SHAFT_HW_DP * density
        val headHw = HEAD_HW_DP * density
        val baseY = -BASE_LEN_DP * density
        val tipY = -TIP_LEN_DP * density
        val path = scratchPath
        for (arrow in arrows) {
            mapView.projection.toPixels(arrow.point, p)
            if (p.x < -tolPx || p.y < -tolPx ||
                p.x > mapView.width + tolPx || p.y > mapView.height + tolPx
            ) continue
            val viewed = viewingPath == arrow.item.path
            // 真北口径：EXIF 存磁北，显示时补磁偏角（按**照片自己的坐标**算，不是当前位置）
            val azimuth = arrow.item.trueAzimuth
            canvas.save()
            if (azimuth != null) canvas.rotate(azimuth, p.x.toFloat(), p.y.toFloat())
            val cx = p.x.toFloat()
            val cy = p.y.toFloat()
            if (azimuth == null) {
                // 无方位角：只画拍摄点圆（不画箭头，不误导方向）
                if (viewed) canvas.drawCircle(cx, cy, rDot, dotFillPaint)
                else canvas.drawCircle(cx, cy, rDot, dotStrokePaint)
                canvas.restore()
                continue
            }
            // 箭头填充路径：杆（竖矩形）+ 头（三角），自拍摄点向上（北）
            // （比例复刻参照 photo.png：宽头三角 + 短杆 + 尾环，34:102 ≈ 15:44）
            path.reset()
            path.moveTo(cx + shaftHw, cy - rDot * 0.6f)
            path.lineTo(cx + shaftHw, cy + baseY)
            path.lineTo(cx + headHw, cy + baseY)
            path.lineTo(cx, cy + tipY)
            path.lineTo(cx - headHw, cy + baseY)
            path.lineTo(cx - shaftHw, cy + baseY)
            path.lineTo(cx - shaftHw, cy - rDot * 0.6f)
            path.close()
            if (viewed) {
                val border = strokeViewedPaint
                if (thumbBitmap != null) {
                    // 缩略图填充：clipPath 裁剪 + 位图贴图 + 红描边（参照 photo2 红描边口径）
                    val save = canvas.save()
                    canvas.clipPath(path)
                    val bmp = thumbBitmap!!
                    // 以箭头包围盒为中心铺图（旋转已在 canvas 变换内）
                    val boxW = 2 * headHw
                    val boxH = -tipY + rDot * 0.6f
                    val scale = maxOf(boxW / bmp.width, boxH / bmp.height)
                    val dw = bmp.width * scale
                    val dh = bmp.height * scale
                    canvas.drawBitmap(bmp, cx - dw / 2, cy + tipY, null)
                    canvas.restoreToCount(save)
                }
                canvas.drawPath(path, border)
            } else {
                // 未查看态：黄边框空心箭头（参照 photo.png）
                canvas.drawPath(path, strokePaint)
            }
            // 拍摄点尾环：填充态红描边实心（参照 photo2 红心锚）、边框态黄描边空心
            if (viewed) canvas.drawCircle(cx, cy, rDot, dotFillPaint)
            else canvas.drawCircle(cx, cy, rDot, dotStrokePaint)
            canvas.restore()
        }
    }

    /** 点击命中：24dp 内最近箭头；消费事件防落入图斑点选。 */
    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        val p = scratchPoint
        val tolPx = TAP_TOLERANCE_DP * density
        var bestIdx = -1
        var bestDistSq = Float.POSITIVE_INFINITY
        for ((i, arrow) in arrows.withIndex()) {
            mapView.projection.toPixels(arrow.point, p)
            val dx = e.x - p.x
            val dy = e.y - p.y
            val dSq = dx * dx + dy * dy
            if (dSq <= tolPx * tolPx && dSq < bestDistSq) {
                bestDistSq = dSq
                bestIdx = i
            }
        }
        if (bestIdx < 0) return false
        onArrowClick(arrows[bestIdx].item)
        return true
    }

    /** 简单降采样解码（幂等小图，无需 Coil 完整管线时的兜底直读）。 */
    private fun loadDownsampled(path: String, targetPx: Int): Bitmap? = runCatching {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, opts)
        var sample = 1
        while (maxOf(opts.outWidth, opts.outHeight) / sample > targetPx * 2) sample *= 2
        val decode = BitmapFactory.Options().apply {
            inSampleSize = sample
            inMutable = false
        }
        BitmapFactory.decodeFile(path, decode)
    }.getOrNull()

    companion object {
        /** 参照素材实测色值：photo.png 黄 = (251,250,18)；photo2.png 红 = (255,0,0)。 */
        private const val YELLOW = 0xFFFBFA12.toInt()
        private const val RED = 0xFFFF0000.toInt()

        /** 点击/点击容差（dp）。 */
        private const val TAP_TOLERANCE_DP = 24f

        // 箭头几何（dp，按参照素材 photo.png 34×102 等比复刻，1px=0.5dp）：
        // 头三角底半宽 7.5（素材 30px）· 头底边距拍摄点 19（素材 38px）·
        // 箭尖距拍摄点 44（素材 88px）· 尾环外半径 4（素材外径 16px）· 杆半宽 2（素材 4px）
        private const val DOT_R_DP = 4f
        private const val SHAFT_HW_DP = 2f
        private const val HEAD_HW_DP = 7.5f
        private const val BASE_LEN_DP = 19f   // 头三角底边距拍摄点
        private const val TIP_LEN_DP = 44f    // 箭尖距拍摄点

        /** 缩略图超采样倍率（显示包围盒 ×2.5 解码，打磨批复 1-3）。 */
        private const val THUMB_OVERSAMPLE = 2.5f
    }
}
