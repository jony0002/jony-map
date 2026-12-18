package com.example.xiaofucamera.presentation.screen

import org.osmdroid.util.GeoPoint
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * 相机地面视野（视锥 / 方向锥）投影。
 *
 * 参考国土云 CameraXUtil.refreshCameraCover 的**呈现目标**（非拷贝实现）：
 * 在地图上用一个黄色虚线大三角表示“手机正对着哪个方向、能覆盖多大范围”。
 *
 * 实现说明：
 * 严格按「眼高 1.6m + 俯仰角」做地面投影时，手持俯视 30° 只能看到 20 多米地面，
 * 俯视 90°（平放）更只有 2 米，在缩放 17 的图上不到 10 像素，实际不可见。
 * 因此这里采用方向锥模型：以方位角为轴、水平视场角为张角，
 * 远端半径随俯仰角线性收缩（越接近水平看得越远、越俯视越近），
 * 既能稳定可见，方向指示也准确。
 */
object ViewFrustum {

    /** 手机主摄近似视场角（可后续按 CameraCharacteristics 标定）。 */
    private const val HORIZONTAL_FOV_DEG = 66.0

    /** 视野太远时的显示上限（米）。 */
    private const val MAX_FAR_DISTANCE_M = 260.0

    /** 远端距离相对「水平正对」时的最小保留比例（越俯视越短）。 */
    private const val MIN_DISTANCE_RATIO = 0.30

    /**
     * 计算地面视野梯形。
     * @param pitchFromVertical 0=镜头水平，负=向下俯视，正=抬头（度）
     * @param maxFarDistance 镜头水平时的远端距离（米），地图远近由它控制
     * @return 顺时针四角：近左、远左、远右、近右
     */
    fun footprint(
        latitude: Double,
        longitude: Double,
        azimuth: Float,
        pitchFromVertical: Float,
        maxFarDistance: Double = MAX_FAR_DISTANCE_M
    ): List<GeoPoint> {
        val depression = abs(pitchFromVertical.toDouble()).coerceIn(0.0, 90.0)
        // 越接近水平 → 越小比例，越俯视 → 越短
        val ratio = (1.0 - depression / 90.0).coerceIn(MIN_DISTANCE_RATIO, 1.0)
        val far = (maxFarDistance * ratio).coerceAtLeast(15.0)
        val near = (far * 0.28).coerceAtLeast(4.0)

        val halfHorizontal = Math.toRadians(HORIZONTAL_FOV_DEG / 2)
        val nearWidth = near * tan(halfHorizontal)
        val farWidth = far * tan(halfHorizontal)

        val nearOffset = Math.toDegrees(atan2(nearWidth, near))
        val farOffset = Math.toDegrees(atan2(farWidth, far))

        return listOf(
            destination(latitude, longitude, (azimuth - nearOffset).toFloat(), hypot(near, nearWidth)),
            destination(latitude, longitude, (azimuth - farOffset).toFloat(), hypot(far, farWidth)),
            destination(latitude, longitude, (azimuth + farOffset).toFloat(), hypot(far, farWidth)),
            destination(latitude, longitude, (azimuth + nearOffset).toFloat(), hypot(near, nearWidth))
        )
    }

    private fun hypot(a: Double, b: Double): Double = sqrt(a * a + b * b)

    /** 球面目标点（haversine 正算）。 */
    private fun destination(
        latitude: Double,
        longitude: Double,
        bearingDegrees: Float,
        distanceMeters: Double
    ): GeoPoint {
        val earthRadius = 6378137.0
        val angular = distanceMeters / earthRadius
        val bearing = Math.toRadians(bearingDegrees.toDouble())
        val lat1 = Math.toRadians(latitude)
        val lon1 = Math.toRadians(longitude)
        val lat2 = Math.asin(
            sin(lat1) * cos(angular) + cos(lat1) * sin(angular) * cos(bearing)
        )
        val lon2 = lon1 + atan2(
            sin(bearing) * sin(angular) * cos(lat1),
            cos(angular) - sin(lat1) * sin(lat2)
        )
        return GeoPoint(Math.toDegrees(lat2), Math.toDegrees(lon2))
    }
}
