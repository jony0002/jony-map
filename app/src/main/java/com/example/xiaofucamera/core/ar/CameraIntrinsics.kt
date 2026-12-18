package com.example.xiaofucamera.core.ar

import kotlin.math.atan
import kotlin.math.max

/**
 * 相机内参（针孔模型）。
 *
 * ## 坐标系约定（**必读**）
 *
 * [imageWidth] / [imageHeight] 指的是**传感器读出方向**（横向、长边为宽），
 * 不是屏幕方向。手机竖屏时由 [ViewMapping] 的 `rotationDegrees` 做 90° 旋转，
 * 内参与投影本身**不做任何旋转**。
 *
 * 这样约定的原因：焦距与传感器宽度的对应关系只在传感器读出方向上成立。
 * 若把竖屏图（1080×1920）直接当图像尺寸传入，`fx` 会小一半以上，图斑整体缩水。
 *
 * ## 为什么 AR 需要独立一份，而不是复用 `CameraOptics.focalLength35mm`
 *
 * 现有 [com.example.xiaofucamera.core.ExifTagPreserver.CameraOptics] 的 `focalLength35mm`
 * 是**对角线基**换算（`43.2666 / 传感器对角线 × 焦距`），那是 EXIF 回抄需要的口径。
 * 投影需要的是**宽度基**（`focal / sensorWidth × 36`）。两者相差约 6%——
 * 直接拿对角线基的 fl35 算 fx，图像上的图斑会整体"缩水"，边缘偏移数十像素。
 *
 * ## fy 为什么等于 fx（与桌面端不同）
 *
 * 桌面端 `pixel_focal` 用 `fy = fl35/24·H`——这是**标称垂直视场**口径，
 * 只在图像宽高比恰为 3:2（36:24）时物理自洽。手机图像是 4:3、且竖屏还要旋转，
 * 套用该式会让 `fy` 与 `fx` 相差 2.6 倍，垂直方向严重错位。
 *
 * 手机传感器像素是正方形，正确做法是 `fy = fx`：
 * 当图像宽高比与传感器宽高比一致时（4:3 传感器出 4:3 图），
 * `fy = focal/sensorH·H = focal/(sensorW·H/W)·H = focal/sensorW·W = fx`，严格成立。
 *
 * @property imageWidth 图像宽（像素，**传感器读出方向**）
 * @property imageHeight 图像高（像素）
 * @property fx 水平像素焦距
 * @property fy 垂直像素焦距（方像素下 = [fx]）
 * @property cx 主点 x（像素），默认图像中心
 * @property cy 主点 y（像素），默认图像中心
 */
data class CameraIntrinsics(
    val imageWidth: Int,
    val imageHeight: Int,
    val fx: Double,
    val fy: Double,
    val cx: Double,
    val cy: Double
) {

    /** 水平视场角（度）。 */
    val horizontalFovDeg: Double
        get() = 2.0 * Math.toDegrees(atan(cx / fx))

    /** 垂直视场角（度）。 */
    val verticalFovDeg: Double
        get() = 2.0 * Math.toDegrees(atan(cy / fy))

    /** 主点相对图像中心的偏移（像素）。非零说明相机有主点偏移，投影会整体平移。 */
    val principalOffsetX: Double
        get() = cx - imageWidth / 2.0

    val principalOffsetY: Double
        get() = cy - imageHeight / 2.0

    companion object {

        /** 35mm 全画幅宽度（mm），宽度基换算基准。 */
        const val FULL_FRAME_WIDTH_MM: Double = 36.0

        /** 35mm 全画幅高度（mm）。 */
        const val FULL_FRAME_HEIGHT_MM: Double = 24.0

        /**
         * 物理焦距 + 传感器**宽度**（首选路径）。
         *
         * 来源：
         * - `focalMm` ← `CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS[0]`
         * - `sensorWidthMm` ← `CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE.width`
         *
         * **前提**：[imageWidth] 必须与传感器宽度同向（横向读出）。
         * 若图像已旋转为竖屏，请改用 [fromPhysicalOriented]。
         *
         * @return 任一入参非法（≤0 / 非有限）返回 null，由调用方走 [fromFocal35] 回退
         */
        fun fromPhysical(
            focalMm: Double,
            sensorWidthMm: Double,
            imageWidth: Int,
            imageHeight: Int
        ): CameraIntrinsics? {
            if (imageWidth <= 0 || imageHeight <= 0) return null
            if (!focalMm.isFinite() || focalMm <= 0.0) return null
            if (!sensorWidthMm.isFinite() || sensorWidthMm <= 0.0) return null
            val fx = focalMm / sensorWidthMm * imageWidth
            if (!fx.isFinite() || fx <= 0.0) return null
            return CameraIntrinsics(
                imageWidth = imageWidth,
                imageHeight = imageHeight,
                fx = fx,
                fy = fx,
                cx = imageWidth / 2.0,
                cy = imageHeight / 2.0
            )
        }

        /**
         * 物理焦距 + 传感器宽高 + **图像相对传感器的旋转**（接入层推荐入口）。
         *
         * 手机竖屏常见情形：传感器横向读出 1920×1440，预览/输出被旋转成 1440×1920。
         * 此时图像的**宽度方向对应传感器的短边（高度）**，因此 fx 必须用
         * `sensorHeightMm` 而不是 `sensorWidthMm`——这一处搞反，fx 会差 4/3 倍。
         *
         * @param sensorRotationDegrees 图像相对传感器读出方向顺时针旋转的角度，
         *   只接受 0 / 90 / 180 / 270；其他值按 0 处理（外业设备不会给出怪值，
         *   宁可退化也不抛异常让相机页崩掉）
         */
        fun fromPhysicalOriented(
            focalMm: Double,
            sensorWidthMm: Double,
            sensorHeightMm: Double,
            imageWidth: Int,
            imageHeight: Int,
            sensorRotationDegrees: Int
        ): CameraIntrinsics? {
            if (imageWidth <= 0 || imageHeight <= 0) return null
            if (!focalMm.isFinite() || focalMm <= 0.0) return null
            if (!sensorWidthMm.isFinite() || sensorWidthMm <= 0.0) return null
            if (!sensorHeightMm.isFinite() || sensorHeightMm <= 0.0) return null
            val quarterTurn = when (((sensorRotationDegrees % 360) + 360) % 360) {
                90, 270 -> true
                else -> false
            }
            // 旋转 90/270 时，图像宽度方向 = 传感器高度方向
            val effSensorWidth = if (quarterTurn) sensorHeightMm else sensorWidthMm
            val fx = focalMm / effSensorWidth * imageWidth
            if (!fx.isFinite() || fx <= 0.0) return null
            return CameraIntrinsics(
                imageWidth = imageWidth,
                imageHeight = imageHeight,
                fx = fx,
                fy = fx,
                cx = imageWidth / 2.0,
                cy = imageHeight / 2.0
            )
        }

        /**
         * 35mm 等效焦距回退路径（**宽度基**，方像素）。
         *
         * `fx = fl35/36·W`、`fy = fx`。
         *
         * ⚠️ 与桌面端 `pixel_focal` 的差异：桌面端 `fy = fl35/24·H`（标称 VFOV 口径，
         * 仅 3:2 横构图自洽）。本类故意不照搬——手机图像 4:3 且需旋转，
         * 照搬会让垂直方向错位（详见类注释「fy 为什么等于 fx」）。
         *
         * @param focal35mm 35mm 等效焦距（**必须是宽度基**，不是对角线基）
         */
        fun fromFocal35(
            focal35mm: Double,
            imageWidth: Int,
            imageHeight: Int
        ): CameraIntrinsics? {
            if (imageWidth <= 0 || imageHeight <= 0) return null
            if (!focal35mm.isFinite() || focal35mm <= 0.0) return null
            val fx = focal35mm / FULL_FRAME_WIDTH_MM * imageWidth
            if (!fx.isFinite() || fx <= 0.0) return null
            return CameraIntrinsics(
                imageWidth = imageWidth,
                imageHeight = imageHeight,
                fx = fx,
                fy = fx,
                cx = imageWidth / 2.0,
                cy = imageHeight / 2.0
            )
        }

        /**
         * 由视场角反推（仅用于「只有 FOV 没有焦距」的机型兜底）。
         *
         * @param horizontalFovDeg 水平视场角（度），须在 (0, 179)
         */
        fun fromHorizontalFov(
            horizontalFovDeg: Double,
            imageWidth: Int,
            imageHeight: Int
        ): CameraIntrinsics? {
            if (imageWidth <= 0 || imageHeight <= 0) return null
            if (!horizontalFovDeg.isFinite() || horizontalFovDeg <= 0.0 ||
                horizontalFovDeg >= 179.0
            ) {
                return null
            }
            val halfRad = Math.toRadians(horizontalFovDeg / 2.0)
            val halfWidth = imageWidth / 2.0
            val fx = halfWidth / kotlin.math.tan(halfRad)
            if (!fx.isFinite() || fx <= 0.0) return null
            return CameraIntrinsics(
                imageWidth = imageWidth,
                imageHeight = imageHeight,
                fx = fx,
                fy = fx,
                cx = halfWidth,
                cy = imageHeight / 2.0
            )
        }

        /**
         * 按目标长宽比选最近的相机输出分辨率（辅助函数，供接入层使用）。
         *
         * AR 叠加要求「投影用的图像分辨率」与「预览实际输出的分辨率」一致；
         * 若两者不同，fx 会随之变化，图斑整体错位。
         */
        fun pickClosestAspect(
            viewWidth: Int,
            viewHeight: Int,
            candidates: List<Pair<Int, Int>>
        ): Pair<Int, Int>? {
            if (viewWidth <= 0 || viewHeight <= 0 || candidates.isEmpty()) return null
            val targetAspect = viewWidth.toDouble() / viewHeight
            return candidates.minByOrNull { (w, h) ->
                if (w <= 0 || h <= 0) Double.MAX_VALUE
                else {
                    val aspect = w.toDouble() / h
                    // 长宽比差优先，其次总像素大者优先（用负像素数参与比较）
                    kotlin.math.abs(aspect - targetAspect) * 1000.0 -
                        max(w, h) / 100000.0
                }
            }
        }
    }
}
