package com.example.xiaofucamera.core.geo

import com.example.xiaofucamera.core.PointInPolygon
import com.example.xiaofucamera.domain.model.GeoCoordinate
import kotlin.math.cos

/**
 * 图斑外环量测（v0.2 R1 信息卡：面积(亩) + 周长(米)）。
 *
 * 纯 JVM 无 Android 依赖。面积用质心处等距圆柱近似（小班尺度误差可忽略：
 * 1km 图斑在中纬度投影误差 <0.1%），鞋带公式；周长逐段 Haversine。
 * 输入环用「点选/归档判定同一来源」的原始外环（store.originalRing），
 * 简化环仅作读不到原始环时的兜底——量测精度与判定精度同源。
 */
object RingMetrics {

    /** 鞋带公式面积（平方米，取绝对值）。环不闭合也可，少于 3 点返回 0。 */
    fun areaSqMeters(ring: List<GeoCoordinate>): Double {
        if (ring.size < GeoConstants.MIN_RING_VERTICES) return 0.0
        val lat0 = Math.toRadians(ring.sumOf { it.latitude } / ring.size)
        val k = GeoConstants.EARTH_RADIUS_M * cos(lat0)
        var sum = 0.0
        var j = ring.size - 1
        for (i in ring.indices) {
            // 等距圆柱投影到局部平面（米），再鞋带
            val x1 = Math.toRadians(ring[j].longitude) * k
            val y1 = Math.toRadians(ring[j].latitude) * GeoConstants.EARTH_RADIUS_M
            val x2 = Math.toRadians(ring[i].longitude) * k
            val y2 = Math.toRadians(ring[i].latitude) * GeoConstants.EARTH_RADIUS_M
            sum += x1 * y2 - x2 * y1
            j = i
        }
        return Math.abs(sum) / 2.0
    }

    /** 面积（亩）。 */
    fun areaMu(ring: List<GeoCoordinate>): Double = areaSqMeters(ring) / GeoConstants.SQM_PER_MU

    /** 周长（米）：相邻顶点 Haversine 距离求和（含闭合段）。 */
    fun perimeterMeters(ring: List<GeoCoordinate>): Double {
        if (ring.size < 2) return 0.0
        var total = 0.0
        for (i in ring.indices) {
            val a = ring[i]
            val b = ring[(i + 1) % ring.size]
            total += PointInPolygon.distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)
        }
        return total
    }

    /**
     * 线长（米）：相邻顶点距离求和，**不含闭合段**（r29：线图层状态栏只显示长度）。
     *
     * 不能复用 [perimeterMeters]：它对 2 点直线会把「末点→首点」也算进去，
     * 长度直接翻倍；对折线则凭空多出一条首尾连线。
     */
    fun lineLengthMeters(line: List<GeoCoordinate>): Double {
        if (line.size < 2) return 0.0
        var total = 0.0
        for (i in 0 until line.size - 1) {
            val a = line[i]
            val b = line[i + 1]
            total += PointInPolygon.distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)
        }
        return total
    }

    /** 面积展示：≥100 亩取整，≥10 亩 1 位小数，其余 2 位小数。 */
    fun formatMu(mu: Double): String = when {
        mu >= 100 -> "${mu.toLong()}亩"
        mu >= 10 -> String.format(java.util.Locale.CHINA, "%.1f亩", mu)
        else -> String.format(java.util.Locale.CHINA, "%.2f亩", mu)
    }

    /**
     * 周长展示：整数米。
     *
     * v0.2.3 第 1 件按外业口径统一为「米」：信息卡上「29.3亩，1013米」比
     * 「29.3亩 · 1.01km」更好对照现场，且不再出现两种长度单位混排。
     */
    fun formatPerimeter(meters: Double): String = "${Math.round(meters)}米"
}
