package com.example.xiaofucamera.core.ar

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.roundToInt

/**
 * 相机物理档案（AR 叠加专用）：把「投影需要知道、但 EXIF 链路不关心」的三件事收在一起。
 *
 * | 字段 | 来源（CameraCharacteristics） | 为什么 AR 需要 |
 * |---|---|---|
 * | [focalLengthMm] | `LENS_INFO_AVAILABLE_FOCAL_LENGTHS[0]` | 内参 fx 的分子 |
 * | [sensorWidthMm] / [sensorHeightMm] | `SENSOR_INFO_PHYSICAL_SIZE` | fx 的分母；也决定图像长宽比 |
 * | [sensorOrientationDegrees] | `SENSOR_ORIENTATION` | 竖屏预览相对传感器读出方向的旋转 |
 *
 * **不复用 `CameraOptics`**：那是 EXIF 回抄口径（对角线基 35mm 等效），
 * 与投影需要的宽度基物理量不是同一个东西；混用会让图斑整体缩水（见 [CameraIntrinsics]）。
 *
 * ## 图像坐标系 = **竖直（屏幕）朝向**，不是传感器读出方向
 *
 * 这是最容易搞错的一处，2026-11-28 模拟器实测踩过：
 *
 * 传感器安装角 90° 意味着「读出帧要顺时针转 90° 才是竖直画面」。转完之后，
 * 读出帧的 **+u（右）方向变成了屏幕的 +y（下）**——而 [PinholeProjector] 的公式
 * `u = cx + fx·x/z` 里 `x` 是**屏幕向右**（相机右手系）。两者一旦配对，
 * 世界上"左右铺开"的图斑会画成"上下铺开"的一条竖线（现象：20×20m 方块在 50m 处
 * 变成一条贯穿屏幕的竖线）。
 *
 * 所以这里产出的内参**直接在竖直帧里表达**：
 *
 * - 竖屏 (90/270)：`imageWidth = 短边`、`imageHeight = 长边`，fx 用**传感器短边**换算
 *   （`fx = focal/sensorHeight·imageWidth`）；
 * - 横屏 (0/180)：`imageWidth = 长边`，fx 用传感器宽边换算。
 *
 * 配套要求：[ViewMapping] 的 `rotationDegrees` 必须传 **0**——旋转已经在"选哪条边当宽"
 * 这一步消化掉了，再转一次就是 90° 错位。
 *
 * ## 为什么图像尺寸是「规范尺寸」而不是真实分辨率
 *
 * 针孔投影在像素域是**线性**的：`u = cx + fx·x/z`，其中 `fx = focal/sensorW·imageW`。
 * 若把 `imageW` 与 `fx` 同比例缩放，得到的归一化坐标完全不变，再由 [ViewMapping]
 * 按 View 尺寸等比放大。所以这里取一个固定的长边基准（[CANONICAL_LONG_SIDE_PX]），
 * 既不依赖 CameraX 实际选的预览分辨率，也避免"预览换了分辨率、叠加就错位"。
 *
 * ⚠️ 前提是**预览流与传感器同长宽比**（4:3 传感器 → 4:3 预览流），CameraX 默认满足。
 * 若某机型预览流被裁成 16:9，垂直视场会与实际不符，需要改用真实流分辨率——
 * 真机校准时若发现「水平贴合、垂直整体缩放错」，先查这一点。
 *
 * @property sensorOrientationDegrees 只接受 0/90/180/270，其他值按 0 处理
 */
data class CameraProfile(
    val focalLengthMm: Double,
    val sensorWidthMm: Double,
    val sensorHeightMm: Double,
    val sensorOrientationDegrees: Int
) {

    /** 传感器长宽比（宽/高，横向读出方向）。 */
    val sensorAspectRatio: Double
        get() = if (sensorHeightMm > 0.0) sensorWidthMm / sensorHeightMm else 4.0 / 3.0

    /** 归一化后的传感器安装角（0/90/180/270）。 */
    val normalizedSensorOrientation: Int =
        when (((sensorOrientationDegrees % 360) + 360) % 360) {
            90, 180, 270 -> ((sensorOrientationDegrees % 360) + 360) % 360
            else -> 0
        }

    /** 档案是否可用于投影（三个物理量都必须为正、且都是有限数）。 */
    val isUsable: Boolean
        get() = focalLengthMm.isFinite() && focalLengthMm > 0.0 &&
            sensorWidthMm.isFinite() && sensorWidthMm > 0.0 &&
            sensorHeightMm.isFinite() && sensorHeightMm > 0.0

    /**
     * 由物理量反推的**隐含水平视场角**（度，未含变焦）。
     *
     * `2·atan(与图像宽同向的那条物理边 / (2·焦距))`——只看光学参数，
     * 与选的预览分辨率无关（同比例缩放不改变角度）。
     *
     * 为什么需要它：`LENS_INFO_AVAILABLE_FOCAL_LENGTHS` 在多摄 logical camera 上可能返回
     * **多个焦距**（超广/主摄/长焦），我们取 `firstOrNull()` 有可能拿到超广或长焦，
     * 于是 fx 错 2 倍以上，而画面看起来只是「整体缩小/放大」，**不会报错、不会崩**。
     * 用视场角做合理性判据是最省事的护栏：手机主摄几乎都在 60°~85°，
     * 超广 ≤110°，长焦 ≥30°，超出这个包络说明拿错镜头或参数脏了。
     */
    val baseHorizontalFovDeg: Double
        get() {
            if (!isUsable) return Double.NaN
            val quarterTurn = normalizedSensorOrientation == 90 || normalizedSensorOrientation == 270
            val edgeMm = if (quarterTurn) sensorHeightMm else sensorWidthMm
            return 2.0 * atan(edgeMm / (2.0 * focalLengthMm)) * 180.0 / PI
        }

    /**
     * 光学参数是否落在合理包络内（见 [baseHorizontalFovDeg]）。
     *
     * ⚠️ 判的是**未变焦**的基准值：变焦是数字裁切，会把视场收窄到 30° 以下，
     * 拿变焦后的角度判会把正常的长焦端误杀。
     */
    val isOpticsPlausible: Boolean
        get() = isUsable && baseHorizontalFovDeg.isFinite() &&
            baseHorizontalFovDeg in MIN_HORIZONTAL_FOV_DEG..MAX_HORIZONTAL_FOV_DEG

    /**
     * 档案不可用的原因（给日志用，`null` = 可用）。
     *
     * 区分「读不到」（[isUsable] 为 false）与「读到了但不像真的」（[isOpticsPlausible] 为 false），
     * 现场排查时这两类的处置完全不同：前者查机型，后者查多摄镜头选择。
     */
    fun opticsRejectionReason(): String? {
        if (!isUsable) {
            return "物理量为空或非正：focal=${focalLengthMm}mm " +
                "sensor=${sensorWidthMm}x${sensorHeightMm}mm"
        }
        if (!isOpticsPlausible) {
            return "隐含水平视场 ${
                "%.1f".format(baseHorizontalFovDeg)
            }° 超出 ${MIN_HORIZONTAL_FOV_DEG.toInt()}~${MAX_HORIZONTAL_FOV_DEG.toInt()}°" +
                "（focal=${focalLengthMm}mm sensorW=${sensorWidthMm}mm——多摄机型可能取错镜头）"
        }
        return null
    }

    /**
     * 预览内参（横向读出方向，宽 [CANONICAL_IMAGE_WIDTH]）。
     *
     * @param zoomRatio 当前变焦比。⚠️ 变焦是**数字裁切**，视场按 1/zoom 收窄，
     *   等价于焦距 ×zoom——漏乘会让放大后图斑整体偏小、越放大偏得越多。
     *   非有限或 ≤0 时按 1.0 处理。
     * @return 档案不可用、或光学参数不合理（见 [isOpticsPlausible]）时 null
     *   （叠加层直接不画，不抛异常）
     */
    fun intrinsicsForPreview(zoomRatio: Double = 1.0): CameraIntrinsics? {
        if (!isOpticsPlausible) return null
        val quarterTurn = normalizedSensorOrientation == 90 || normalizedSensorOrientation == 270
        val longSide = CANONICAL_LONG_SIDE_PX
        val shortSide = (longSide / sensorAspectRatio).roundToInt().coerceAtLeast(1)
        // 竖屏（90/270）：图像的**宽**方向对应传感器的**短边** → 宽 = shortSide、高 = longSide
        val width = if (quarterTurn) shortSide else longSide
        val height = if (quarterTurn) longSide else shortSide
        // 与图像宽度同向的那条物理边
        val effectiveSensorWidthMm = if (quarterTurn) sensorHeightMm else sensorWidthMm
        val base = CameraIntrinsics.fromPhysical(
            focalMm = focalLengthMm,
            sensorWidthMm = effectiveSensorWidthMm,
            imageWidth = width,
            imageHeight = height
        ) ?: return null
        val zoom = if (zoomRatio.isFinite() && zoomRatio > 0.0) zoomRatio else 1.0
        return base.copy(fx = base.fx * zoom, fy = base.fy * zoom)
    }

    companion object {
        /**
         * 规范图像**长边**（像素）。
         *
         * 1000 是折中：足够大让 float 精度不成为误差源（u 分辨率 ~1e-3 px），
         * 又足够小避免与真实 4K 分辨率混淆。
         *
         * 之所以锚定长边而不是宽度：竖屏与横屏下长边分别是高和宽，
         * 用长边才能保证两种朝向的**像素尺度（mm/px）一致**，换向时 fx 不变。
         */
        const val CANONICAL_LONG_SIDE_PX: Int = 1000

        /**
         * 光学参数合理包络的下界（水平视场角，度）。
         *
         * 手机后置**长焦**约 25°~35°；取到 ≤30° 说明拿到的是长焦镜头，而预览走的是主摄。
         */
        const val MIN_HORIZONTAL_FOV_DEG: Double = 30.0

        /**
         * 光学参数合理包络的上界（水平视场角，度）。
         *
         * 手机**超广**约 100°~120°；主摄 60°~85°。留到 110° 是为了不误杀真的超广，
         * 同时拦住「焦距读到 0.4mm」这类脏数据（会给 160°+）。
         */
        const val MAX_HORIZONTAL_FOV_DEG: Double = 110.0
    }
}
