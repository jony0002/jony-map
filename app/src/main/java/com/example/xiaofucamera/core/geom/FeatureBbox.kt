package com.example.xiaofucamera.core.geom

import com.example.xiaofucamera.domain.model.GeoCoordinate

/**
 * 要素包围盒（MBR）——点选/拾取的**预筛**用（r55d）。
 *
 * ## 为什么需要它
 *
 * 现场 `cun.kmz` 是 190 个图斑、**356,370 个顶点**。原来的 KML 命中测试对每个面
 * 直接做射线法（[JtsPointInPolygon]），一次点击要遍历全部 35.6 万个顶点：
 * 模拟器实测 **3579ms**（`XC_SpotTap: 点选耗时 3579ms 超 100ms 阈值`），
 * 真机上也是肉眼可见的迟滞——用户看到的就是"点了半天才亮"。
 *
 * 先用 bbox 排除掉"根本不可能包含点击点"的面，代价是每个面 4 次比较（有缓存时 0 次），
 * 绝大多数面在第一道就被排除，只有真正可能命中的那几个才进射线法。
 *
 * ## 口径
 *
 * 顺序 `[minLon, minLat, maxLon, maxLat]`，与 `SpotGeometryStore.bbox` /
 * `ThumbZoom` 的既有约定一致（都是"经度在前"的 x/y 序，不是经纬度习惯序）。
 * [contains] **含边界**：点在 MBR 边上时必须算"可能命中"，否则会把边界上的点击
 * 判成未命中——那是比慢更难查的错。
 */
object FeatureBbox {

    /** @return null = 空几何或无有效坐标（NaN/Inf 直接跳过该点）。 */
    fun of(coordinates: List<GeoCoordinate>): DoubleArray? {
        if (coordinates.isEmpty()) return null
        var minLon = Double.MAX_VALUE
        var minLat = Double.MAX_VALUE
        var maxLon = -Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var any = false
        for (c in coordinates) {
            val lat = c.latitude
            val lon = c.longitude
            if (!lat.isFinite() || !lon.isFinite()) continue
            any = true
            if (lon < minLon) minLon = lon
            if (lon > maxLon) maxLon = lon
            if (lat < minLat) minLat = lat
            if (lat > maxLat) maxLat = lat
        }
        return if (any) doubleArrayOf(minLon, minLat, maxLon, maxLat) else null
    }

    /** 点是否落在 bbox 内（**含边界**）。 */
    fun contains(bbox: DoubleArray, latitude: Double, longitude: Double): Boolean {
        if (bbox.size < 4) return true // 形状不对时放行，宁可慢也不能漏命中
        return longitude >= bbox[0] && longitude <= bbox[2] &&
            latitude >= bbox[1] && latitude <= bbox[3]
    }
}
