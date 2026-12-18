package com.example.xiaofucamera.core.ar

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.tan

/**
 * 消失点 / 地平线诊断（D2.5 任务 5.5）。
 *
 * ## 它解决什么问题
 *
 * 现场"线歪"有两个完全不同的方向分量，肉眼只能看到合成结果：
 * - **水平方向失配**（朝向错了）：整条线绕画面中心转，远端横向偏；
 * - **垂直方向失配**（俯仰/高度错了）：线整体抬高/压低，近端与远端**不等比例**地变。
 *
 * 画一条地平线 + 线方向的消失点，就能一眼分开：
 * 线若**指向消失点**但消失点不在预期高度 → 俯仰/高度问题；
 * 线若不指向消失点（偏一侧）→ 朝向问题。
 *
 * ## 数学
 *
 * 针孔相机里，任意水平方向的无穷远点都落在地平线上。对相机俯角 `p`（下正）：
 *
 * ```
 * v_horizon = cy − fy·tan(p)          // 水平线在图像中的 v
 * u(β)      = cx + fx·tan(β − yaw)/cos(p)
 * ```
 *
 * 推导见 `CameraPose.basis()` 的基向量：前向向量含 `cos p`，上向量含 `sin p`，
 * 二者相除后 `tan(p)` 与 `tan(β−yaw)/cos(p)` 就是上面两式。
 *
 * 纯 JVM，便于单测（地平线必须与俯角单调、消失点必须落在水平线上）。
 */
object VanishingPoint {

    /** 图像点（像素；v 下正，与 [ScreenPoint] 同口径）。 */
    data class ImagePoint(val u: Double, val v: Double) {
        fun onScreen(width: Int, height: Int): Boolean =
            u.isFinite() && v.isFinite() && u >= 0.0 && u <= width && v >= 0.0 && v <= height
    }

    /**
     * 地平线的 v 坐标（图像像素）。
     *
     * @param pitchDownDeg 俯角（水平 0，低头为正），即 `CameraPose.pitchDeg`
     */
    fun horizonV(pitchDownDeg: Double, intrinsics: CameraIntrinsics): Double {
        if (!pitchDownDeg.isFinite()) return Double.NaN
        val p = Math.toRadians(pitchDownDeg.coerceIn(-89.0, 89.0))
        return intrinsics.cy - intrinsics.fy * tan(p)
    }

    /**
     * 指定真北方位的无穷远点。
     *
     * @return 该方向在相机前方时给出点；在背后（夹角 ≥90°）或输入非有限时 null
     */
    fun ofBearing(
        bearingDeg: Double,
        pose: CameraPose,
        intrinsics: CameraIntrinsics
    ): ImagePoint? {
        if (!bearingDeg.isFinite()) return null
        val delta = GameRotationMath.normalizeSigned(bearingDeg - pose.yawDeg)
        if (abs(delta) >= 90.0) return null
        val p = Math.toRadians(pose.pitchDeg.coerceIn(-89.0, 89.0))
        val cosP = cos(p)
        if (abs(cosP) < 1e-6) return null
        val u = intrinsics.cx + intrinsics.fx * tan(Math.toRadians(delta)) / cosP
        val v = horizonV(pose.pitchDeg, intrinsics)
        return if (u.isFinite() && v.isFinite()) ImagePoint(u, v) else null
    }

    /**
     * 线要素两端点 → 该线的方位角（真北，0~360）。
     *
     * @return 端点重合时 null
     */
    fun bearingOfSegment(
        lon1: Double,
        lat1: Double,
        lon2: Double,
        lat2: Double
    ): Double? {
        val d = GeoMath.horizontalDistanceMeters(lon1, lat1, lon2, lat2, 0.0)
        if (!d.isFinite() || d < 0.5) return null
        return GeoMath.bearingDegrees(lon1, lat1, lon2, lat2)
    }

    /**
     * 线方向是否"大致朝向相机"（用于决定画哪一端的消失点）。
     *
     * 一条线有两个方向（正/反），消失点只在其中一个方向上存在。
     * 取与相机朝向夹角更小的那个。
     */
    fun nearestDirection(bearingDeg: Double, pose: CameraPose): Double {
        val a = GameRotationMath.normalizeSigned(bearingDeg - pose.yawDeg)
        val b = GameRotationMath.normalizeSigned(bearingDeg + 180.0 - pose.yawDeg)
        return if (abs(a) <= abs(b)) {
            GameRotationMath.normalize360(bearingDeg)
        } else {
            GameRotationMath.normalize360(bearingDeg + 180.0)
        }
    }
}
