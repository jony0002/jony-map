package com.example.xiaofucamera.core.ar

import kotlin.math.max

/**
 * 相机图像像素 ↔ 预览 View 像素的映射（含旋转与 FILL_CENTER 裁剪）。
 *
 * ## 为什么必须有这一层
 *
 * 两个独立的问题会同时发生，任一处理错都会让图斑整体偏移：
 *
 * **① 旋转。** 后置传感器横向读出（如 1920×1440），竖屏预览时要顺时针转 90°
 * 才是用户看到的方向。投影在内参坐标系（横向）完成，落到 View 必须旋转。
 *
 * **② FILL_CENTER 裁剪。** `PreviewView` 把画面**等比放大到填满 View**，超出部分裁掉。
 * 后果是 View 上看到的视场 **小于** 相机真实视场。
 *
 * 如果直接把"相机图像像素"当"View 像素"画到 Canvas 上，图斑会整体偏移并缩放错，
 * 且越靠画面边缘偏差越大。这是"叠加层对不齐"最常见的根因，比磁力计误差更隐蔽——
 * 因为它**静止时也错**，看起来像"数学不对"。
 *
 * ## 换算链路
 *
 * ```
 * (u,v) --[rotate]--> (u',v') --[FILL_CENTER scale]--> (uView, vView)
 *
 * uView = viewW/2 + (u' − rotW/2) · scale
 * ```
 *
 * @property viewWidth 预览控件宽（像素，dp→px 后的值）
 * @property viewHeight 预览控件高（像素）
 * @property imageWidth 相机输出图宽（像素，**传感器读出方向**，须与 [CameraIntrinsics] 一致）
 * @property imageHeight 相机输出图高（像素）
 * @property rotationDegrees 图像相对屏幕**顺时针**旋转的角度：0 / 90 / 180 / 270。
 *   竖屏手机后置相机通常是 90。其他值按 0 处理。
 *   ⚠️ 若内参已经按「竖直帧」给出（见 [CameraProfile.intrinsicsForPreview]），
 *   **必须传 0**——旋转已在"选哪条边当宽"那一步消化掉，再转一次会让画面整体错 90°
 *   （图斑从横向条带变成一条竖线，2026-11-28 模拟器实测）。
 */
data class ViewMapping(
    val viewWidth: Int,
    val viewHeight: Int,
    val imageWidth: Int,
    val imageHeight: Int,
    val rotationDegrees: Int = 0
) {

    /** 归一化后的旋转角（0/90/180/270）。 */
    val normalizedRotation: Int = when (((rotationDegrees % 360) + 360) % 360) {
        90, 180, 270 -> ((rotationDegrees % 360) + 360) % 360
        else -> 0
    }

    /** 旋转是否交换宽高。 */
    val swapsAxes: Boolean = normalizedRotation == 90 || normalizedRotation == 270

    /** 旋转后（即屏幕上）的图像宽。 */
    val rotatedWidth: Int = if (swapsAxes) imageHeight else imageWidth

    /** 旋转后（即屏幕上）的图像高。 */
    val rotatedHeight: Int = if (swapsAxes) imageWidth else imageHeight

    /**
     * FILL_CENTER 的等比放大倍数。
     *
     * `max(viewW/rotW, viewH/rotH)`：取较大者才能填满（另一方向溢出被裁）。
     */
    val scale: Double =
        if (rotatedWidth <= 0 || rotatedHeight <= 0) {
            1.0
        } else {
            max(
                viewWidth.toDouble() / rotatedWidth,
                viewHeight.toDouble() / rotatedHeight
            )
        }

    /** 旋转后图像中心在 View 上的位置（FILL_CENTER 下就是 View 中心）。 */
    val offsetX: Double = viewWidth / 2.0
    val offsetY: Double = viewHeight / 2.0

    // ------------------------------------------------------------------
    // 旋转
    // ------------------------------------------------------------------

    /**
     * 图像坐标 → 旋转后的屏幕坐标。
     *
     * 顺时针旋转公式（图像坐标系 v 朝下）：
     * - 90°：`(u', v') = (H − v, u)`
     * - 180°：`(u', v') = (W − u, H − v)`
     * - 270°：`(u', v') = (v, W − u)`
     */
    fun rotate(u: Double, v: Double): Pair<Double, Double> = when (normalizedRotation) {
        90 -> Pair(imageHeight - v, u)
        180 -> Pair(imageWidth - u, imageHeight - v)
        270 -> Pair(v, imageWidth - u)
        else -> Pair(u, v)
    }

    /** [rotate] 的逆变换：旋转后坐标 → 图像坐标。 */
    fun unrotate(uRot: Double, vRot: Double): Pair<Double, Double> =
        when (normalizedRotation) {
            90 -> Pair(vRot, imageHeight - uRot)
            180 -> Pair(imageWidth - uRot, imageHeight - vRot)
            270 -> Pair(imageWidth - vRot, uRot)
            else -> Pair(uRot, vRot)
        }

    // ------------------------------------------------------------------
    // 正向映射（绘制用）
    // ------------------------------------------------------------------

    /**
     * 相机图像像素 → View 像素。
     *
     * @return Pair(uView, vView)
     */
    fun toView(u: Double, v: Double): Pair<Float, Float> {
        val (uRot, vRot) = rotate(u, v)
        return Pair(
            (offsetX + (uRot - rotatedWidth / 2.0) * scale).toFloat(),
            (offsetY + (vRot - rotatedHeight / 2.0) * scale).toFloat()
        )
    }

    /** [toView] 的重载（ScreenPoint 直接进 Compose Path）。 */
    fun toView(point: ScreenPoint): Pair<Float, Float> = toView(point.u.toDouble(), point.v.toDouble())

    // ------------------------------------------------------------------
    // 反向映射（点击拾取用）
    // ------------------------------------------------------------------

    /**
     * View 像素 → 相机图像像素。
     *
     * @return 图像坐标；调用方需自行判断是否落在图像矩形内
     */
    fun toImage(uView: Double, vView: Double): Pair<Double, Double> {
        val uRot = rotatedWidth / 2.0 + (uView - offsetX) / scale
        val vRot = rotatedHeight / 2.0 + (vView - offsetY) / scale
        return unrotate(uRot, vRot)
    }

    // ------------------------------------------------------------------
    // 可见区域
    // ------------------------------------------------------------------

    /**
     * View 对应的**可见图像矩形**（图像坐标系下的包围盒，已裁到图像边界内）。
     *
     * 用于粗裁剪：完全在可见区域外的图斑不必构建 Path。
     *
     * @return `[left, top, right, bottom]`（图像像素）
     */
    fun visibleImageRect(): FloatArray {
        if (imageWidth <= 0 || imageHeight <= 0) return floatArrayOf(0f, 0f, 0f, 0f)
        // 先把 View 四角反算到旋转坐标系，取包围盒，再反旋转
        val corners = arrayOf(
            Pair(0.0, 0.0),
            Pair(viewWidth.toDouble(), 0.0),
            Pair(viewWidth.toDouble(), viewHeight.toDouble()),
            Pair(0.0, viewHeight.toDouble())
        )
        var minU = Double.MAX_VALUE
        var minV = Double.MAX_VALUE
        var maxU = -Double.MAX_VALUE
        var maxV = -Double.MAX_VALUE
        for ((cu, cv) in corners) {
            val uRot = rotatedWidth / 2.0 + (cu - offsetX) / scale
            val vRot = rotatedHeight / 2.0 + (cv - offsetY) / scale
            val (iu, iv) = unrotate(uRot, vRot)
            if (iu < minU) minU = iu
            if (iu > maxU) maxU = iu
            if (iv < minV) minV = iv
            if (iv > maxV) maxV = iv
        }
        return floatArrayOf(
            minU.coerceIn(0.0, imageWidth.toDouble()).toFloat(),
            minV.coerceIn(0.0, imageHeight.toDouble()).toFloat(),
            maxU.coerceIn(0.0, imageWidth.toDouble()).toFloat(),
            maxV.coerceIn(0.0, imageHeight.toDouble()).toFloat()
        )
    }

    /**
     * View 是否完全落在图像范围内（而不是露出黑边）。
     *
     * FILL_CENTER 下恒为 true；留此判据是为了将来若改用 FIT_CENTER 时不改调用方。
     */
    fun isFilled(): Boolean {
        val rect = visibleImageRect()
        return rect[2] - rect[0] > 0f && rect[3] - rect[1] > 0f
    }

    /**
     * 垂直方向被裁掉的比例（0~1）。
     *
     * UI 提示用：竖屏预览 4:3 图时通常裁掉上下约 25%，意味着
     * 「屏幕外」的部分其实相机拍得到——用户会疑惑"图斑怎么在屏幕外"。
     */
    val croppedVerticalFraction: Double
        get() {
            if (rotatedHeight <= 0) return 0.0
            val visible = viewHeight / scale
            return (1.0 - visible / rotatedHeight).coerceIn(0.0, 1.0)
        }

    /** 水平方向被裁掉的比例（0~1）。 */
    val croppedHorizontalFraction: Double
        get() {
            if (rotatedWidth <= 0) return 0.0
            val visible = viewWidth / scale
            return (1.0 - visible / rotatedWidth).coerceIn(0.0, 1.0)
        }
}
