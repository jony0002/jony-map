package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.Spot
import com.example.xiaofucamera.domain.model.SpotCentroid
import com.example.xiaofucamera.domain.model.SpotGeometry
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull

/**
 * Spot.geometry（原始 GeoJSON geometry）→ 渲染/判断可用的坐标序列。
 *
 * 契约 v1（docs/spotpack_contract_v1.md §3）：geometry 原样保留，使用时才提取，
 * 避免解析层对几何类型做有损转换。坐标顺序按 GeoJSON 约定为 `[lon, lat]`（可带第三位海拔）。
 */
object SpotGeometryResolver {

    /**
     * 图斑外环（r56b）：优先用内存里的 [Spot.ring]（KML 导入时直接引用图层的坐标表，
     * 零拷贝），没有才去解 [Spot.geometry] 的 GeoJSON 树。
     *
     * 为什么加这个重载而不是让调用方自己判：`Spot.geometry` 与 `Spot.ring` 是同一件事
     * 的两种存法（契约保留 vs 内存复用），调用方不该知道这个区别——否则每个用点都要
     * 各写一遍「先 ring 再 geometry」，漏一处就是「能选中、画不出环」。
     */
    fun outerRing(spot: Spot): List<GeoCoordinate>? =
        spot.ring ?: outerRing(spot.geometry)

    /**
     * 提取用于渲染/点内判断的坐标序列（外环语义）：
     * - Polygon → 第一个环（外环）
     * - MultiPolygon → 第一个 Polygon 的外环
     * - LineString → 全部顶点
     * - Point → 单点
     * 其他类型或结构不合法 → null。
     */
    fun outerRing(geometry: SpotGeometry?): List<GeoCoordinate>? {
        if (geometry == null) return null
        val root = geometry.coordinates as? JsonArray ?: return null
        return when (geometry.type) {
            "Polygon" -> firstRing(root)
            "MultiPolygon" -> (root.firstOrNull() as? JsonArray)?.let(::firstRing)
            "LineString" -> toCoordinates(root)
            // Point 的 coordinates 是单个 [lon, lat] 位置（不是位置数组）
            "Point" -> toLonLat(root)?.let { (lon, lat) ->
                listOf(GeoCoordinate(latitude = lat, longitude = lon))
            }
            else -> null
        }
    }

    /** 图斑质心：优先桌面端预计算值，缺省时用外环顶点均值兜底（契约 §3）。 */
    fun centroidOf(spot: Spot): SpotCentroid? {
        spot.centroid?.let { return it }
        val ring = outerRing(spot) ?: return null
        if (ring.isEmpty()) return null
        return SpotCentroid(
            lon = ring.sumOf(GeoCoordinate::longitude) / ring.size,
            lat = ring.sumOf(GeoCoordinate::latitude) / ring.size
        )
    }

    /** Polygon coordinates = [ ring, hole... ]，取第一个环。 */
    private fun firstRing(polygonCoords: JsonArray): List<GeoCoordinate>? =
        (polygonCoords.firstOrNull() as? JsonArray)?.let(::toCoordinates)

    /** 把 [[lon,lat,...], ...] 转成坐标列表；非法项跳过。 */
    private fun toCoordinates(ring: JsonArray): List<GeoCoordinate> = buildList {
        for (element in ring) {
            val pair = toLonLat(element) ?: continue
            add(GeoCoordinate(latitude = pair.second, longitude = pair.first))
        }
    }

    /** 单个坐标 [lon, lat(, alt)] → (lon, lat)；非法返回 null。 */
    private fun toLonLat(element: JsonElement): Pair<Double, Double>? {
        if (element is JsonNull) return null
        val array = element as? JsonArray ?: return null
        if (array.size < 2) return null
        val lon = (array[0] as? JsonPrimitive)?.doubleOrNull ?: return null
        val lat = (array[1] as? JsonPrimitive)?.doubleOrNull ?: return null
        return lon to lat
    }
}
