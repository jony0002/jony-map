package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.GeoCoordinate
import kotlin.math.abs

/**
 * 点在多边形内判断（射线法，纯函数，无 Android 依赖）。
 *
 * 用途：选定图斑拍照时提示"当前坐标不在图斑范围内"（不阻断拍摄）。
 * 环不闭合也可（首尾点是否重复不影响奇偶计数）；空环一律返回 false。
 * 边界点归属未定义（射线法固有），调用方不得依赖边界语义。
 */
object PointInPolygon {

    /** [lat, lon] 是否在 [ring]（外环，WGS84 经纬度）内。 */
    fun isInside(ring: List<GeoCoordinate>, latitude: Double, longitude: Double): Boolean {
        if (ring.size < com.example.xiaofucamera.core.geo.GeoConstants.MIN_RING_VERTICES) return false
        var inside = false
        var j = ring.size - 1
        for (i in ring.indices) {
            val xi = ring[i].longitude
            val yi = ring[i].latitude
            val xj = ring[j].longitude
            val yj = ring[j].latitude
            // 经度方向与纬度方向同过半才可能穿越；纬度过交点后按经度相对位置翻转
            val crosses = (yi > latitude) != (yj > latitude)
            if (crosses) {
                val xAtLat = (xj - xi) * (latitude - yi) / (yj - yi) + xi
                if (longitude < xAtLat) inside = !inside
            }
            j = i
        }
        return inside
    }

    /** 便捷重载：坐标为 [lon, lat] 对（与 GeoJSON 顺序一致）。 */
    fun isInside(ring: List<GeoCoordinate>, lonLat: Pair<Double, Double>): Boolean =
        isInside(ring, latitude = lonLat.second, longitude = lonLat.first)

    /** 两点间球面距离（米），Haversine；用于图斑列表按质心距离排序。 */
    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val earthRadius = com.example.xiaofucamera.core.geo.GeoConstants.EARTH_RADIUS_M
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
            Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
            Math.sin(dLon / 2) * Math.sin(dLon / 2)
        return 2 * earthRadius * Math.asin(Math.sqrt(a))
    }

    /** 距离展示：1km 以上显示 km（1 位小数），否则显示整数米。 */
    fun formatDistance(meters: Double): String =
        if (meters >= 1000) {
            val km = meters / 1000
            "${if (abs(km - km.toLong()) < 0.05) km.toLong() else Math.round(km * 10) / 10.0}km"
        } else {
            "${meters.toInt()}m"
        }
}
