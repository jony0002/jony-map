package com.example.xiaofucamera.core.ar

import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan

/**
 * FOV 校验结果（D2.5 任务 1）。
 *
 * 现场把"线歪"归因到磁偏差之前，必须先排除**渲染视场与实际镜头视场不一致**：
 * 若虚拟相机的 FOV 比真实镜头窄/宽，图斑会以画面中心为原点整体缩放，
 * 近处贴边、远处外扩——肉眼看起来同样是"线歪"，且**掉头后依然歪**
 * （因为它与朝向无关）。两者必须先用数据分开。
 *
 * @property physicalHorizontalFovDeg 传感器长边（横向读出）的物理水平视场
 * @property physicalVerticalFovDeg 传感器短边的物理视场
 * @property virtualHorizontalFovDeg 虚拟相机（[CameraIntrinsics]）的**竖屏水平**视场
 * @property virtualVerticalFovDeg 虚拟相机的竖屏垂直视场
 * @property expectedVirtualHorizontalFovDeg 竖屏下虚拟水平视场**应当**等于的物理量
 *   （= 传感器短边视场；横屏则是长边）
 * @property previewAspect 预览流长宽比（长边/短边）
 * @property sensorAspect 传感器长宽比
 * @property croppedAt1x 1.0x 是否发生了裁切（预览流比例 ≠ 传感器比例）
 * @property fovDeltaDeg 虚拟水平视场 − 应有值（度）
 */
data class FovAuditResult(
    val focalLengthMm: Double,
    val sensorWidthMm: Double,
    val sensorHeightMm: Double,
    val sensorOrientationDegrees: Int,
    val previewWidth: Int,
    val previewHeight: Int,
    val activeArrayWidth: Int,
    val activeArrayHeight: Int,
    val physicalHorizontalFovDeg: Double,
    val physicalVerticalFovDeg: Double,
    val virtualHorizontalFovDeg: Double,
    val virtualVerticalFovDeg: Double,
    val expectedVirtualHorizontalFovDeg: Double,
    val previewAspect: Double,
    val sensorAspect: Double,
    val croppedAt1x: Boolean,
    val fovDeltaDeg: Double,
) {

    /** 视场是否一致（不裁切且差值 ≤ [TOLERANCE_DEG]）。 */
    val consistent: Boolean
        get() = !croppedAt1x && fovDeltaDeg.isFinite() && abs(fovDeltaDeg) <= TOLERANCE_DEG

    /** 一行结论（报告与日志共用同一句，避免两处口径漂移）。 */
    fun verdictText(): String = when {
        !fovDeltaDeg.isFinite() -> "FOV 无法校验（内参不可用）"
        consistent -> "FOV 已排除（虚拟=物理，差 ${fmt(fovDeltaDeg)}°）"
        croppedAt1x -> "FOV 不一致：1.0x 预览被裁切（比例 ${fmt(previewAspect)} vs 传感器 " +
            "${fmt(sensorAspect)}），垂直视场窄 ${fmt(abs(fovDeltaDeg))}°"

        else -> "FOV 不一致：虚拟水平 ${fmt(virtualHorizontalFovDeg)}° vs 应有 " +
            "${fmt(expectedVirtualHorizontalFovDeg)}°，差 ${fmt(fovDeltaDeg)}°"
    }

    /** 现场 `adb logcat -s XC_Render` 一行能读全的档案（不含用户数据）。 */
    fun logText(): String = String.format(
        Locale.ROOT,
        "FOV 校验 focal=%.3fmm sensor=%.2fx%.2fmm rot=%d 有效阵列=%dx%d 预览=%dx%d " +
            "比例 预览=%.3f 传感器=%.3f | 物理 H=%.2f° V=%.2f° 虚拟 H=%.2f° V=%.2f° " +
            "应有 H=%.2f° 差=%+.2f° | 1x裁切=%s 结论=%s",
        focalLengthMm,
        sensorWidthMm,
        sensorHeightMm,
        sensorOrientationDegrees,
        activeArrayWidth,
        activeArrayHeight,
        previewWidth,
        previewHeight,
        previewAspect,
        sensorAspect,
        physicalHorizontalFovDeg,
        physicalVerticalFovDeg,
        virtualHorizontalFovDeg,
        virtualVerticalFovDeg,
        expectedVirtualHorizontalFovDeg,
        fovDeltaDeg,
        if (croppedAt1x) "是" else "否",
        verdictText()
    )

    companion object {
        /** 视场一致性容差（度）。0.5° 在 50m 处约 0.44m，低于现场肉眼可分辨量。 */
        const val TOLERANCE_DEG: Double = 0.5

        private fun fmt(v: Double): String =
            if (v.isFinite()) String.format(Locale.ROOT, "%.2f", v) else "-"
    }
}

/**
 * FOV 校验（纯函数，无 Android 依赖）。
 *
 * ## 为什么要单独做一遍
 *
 * [CameraProfile] 的注释已经写明"前提是预览流与传感器同长宽比"，但那只是一句
 * **假设**。P2 批用 `dumpsys` 证明 Mate 20 Pro 的预览流是 1632×1224（4:3）=
 * 传感器 4:3，假设成立；换机型（尤其出 16:9 预览的机器）就不成立，
 * 而失败方式是**静默的整体缩放**，不会报错、不会崩。
 *
 * ## 判据怎么来
 *
 * 竖屏时图像的**宽**方向对应传感器**短边**，所以：
 * - 物理：`H = 2·atan(短边 / 2f)`、`V = 2·atan(长边 / 2f)`；
 * - 虚拟：`[CameraIntrinsics.horizontalFovDeg]` 用的是 `cx/fx`，即竖屏水平 → 应与物理 **V** 比。
 *
 * 只要预览流与传感器同比例，`fy = fx` 的推导严格成立，两者必然相等（差 0）。
 * 一旦预览被裁成 16:9，实际垂直视场比模型窄，图斑在垂直方向被拉伸。
 *
 * ## "1.0x 是否带 SCALER_CROP_REGION"
 *
 * CameraX 不暴露当前 `CaptureRequest`，运行期拿不到 cropRegion 本身。
 * 但裁切的**后果**是可判定的：预览流长宽比与传感器不一致 ⇔ 输出被裁过。
 * 本类据此推断；要拿逐帧真实裁剪区仍得走 `dumpsys media.camera`（P2 已有先例）。
 */
object CameraFovAudit {

    /**
     * @param intrinsics 虚拟相机内参（通常 `profile.intrinsicsForPreview(1.0)`）；null = 不可用
     * @param previewWidth / @param previewHeight 预览流实际分辨率（CameraX ResolutionInfo）
     * @param activeArrayWidth / @param activeArrayHeight `SENSOR_INFO_ACTIVE_ARRAY_SIZE`
     */
    fun audit(
        focalLengthMm: Double,
        sensorWidthMm: Double,
        sensorHeightMm: Double,
        sensorOrientationDegrees: Int,
        previewWidth: Int,
        previewHeight: Int,
        activeArrayWidth: Int,
        activeArrayHeight: Int,
        intrinsics: CameraIntrinsics?
    ): FovAuditResult {
        val quarterTurn = sensorOrientationDegrees % 180 != 0
        val longEdge = maxOf(sensorWidthMm, sensorHeightMm)
        val shortEdge = minOf(sensorWidthMm, sensorHeightMm)

        val physicalH = if (focalLengthMm > 0.0) {
            2.0 * Math.toDegrees(atan(longEdge / (2.0 * focalLengthMm)))
        } else {
            Double.NaN
        }
        val physicalV = if (focalLengthMm > 0.0) {
            2.0 * Math.toDegrees(atan(shortEdge / (2.0 * focalLengthMm)))
        } else {
            Double.NaN
        }
        // 竖屏图像宽 = 传感器短边；横屏图像宽 = 长边
        val expected = if (quarterTurn) physicalV else physicalH

        val previewAspect = if (previewHeight > 0) {
            maxOf(previewWidth, previewHeight).toDouble() / minOf(previewWidth, previewHeight)
        } else {
            Double.NaN
        }
        val sensorAspect = if (shortEdge > 0.0) longEdge / shortEdge else Double.NaN
        val cropped = previewAspect.isFinite() && sensorAspect.isFinite() &&
            abs(previewAspect - sensorAspect) > CROP_ASPECT_EPS * sensorAspect

        val virtualH = intrinsics?.horizontalFovDeg ?: Double.NaN
        val virtualV = intrinsics?.verticalFovDeg ?: Double.NaN
        val delta = if (virtualH.isFinite() && expected.isFinite()) virtualH - expected else Double.NaN

        return FovAuditResult(
            focalLengthMm = focalLengthMm,
            sensorWidthMm = sensorWidthMm,
            sensorHeightMm = sensorHeightMm,
            sensorOrientationDegrees = sensorOrientationDegrees,
            previewWidth = previewWidth,
            previewHeight = previewHeight,
            activeArrayWidth = activeArrayWidth,
            activeArrayHeight = activeArrayHeight,
            physicalHorizontalFovDeg = physicalH,
            physicalVerticalFovDeg = physicalV,
            virtualHorizontalFovDeg = virtualH,
            virtualVerticalFovDeg = virtualV,
            expectedVirtualHorizontalFovDeg = expected,
            previewAspect = previewAspect,
            sensorAspect = sensorAspect,
            croppedAt1x = cropped,
            fovDeltaDeg = delta
        )
    }

    /** 比例差判据：0.5%（4:3 与 16:9 差 33%，任何真实裁切都远超此值）。 */
    private const val CROP_ASPECT_EPS: Double = 0.005
}
