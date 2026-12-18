package com.example.xiaofucamera.core.geom

import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.GeometryFactory

/**
 * 点是否落在多边形内——**全项目唯一实现处**，算法来自 JTS（locationtech），
 * 项目内不再手写射线法（`PointInPolygon` 保留给既有「拍照前位置提示」契约，
 * 新代码一律走本对象）。
 *
 * 为什么换 JTS：
 * - 射线法是自研算法，凹多边形/自交/退化环的行为只能靠我们自己保证；
 * - JTS 的 `covers` 对退化环、重复点、闭合/未闭合环都有明确定义，且是业界基准；
 * - 相机页点选要"命中了哪些图斑"这个**集合**语义，直接给几何库判断比逐点自算更可审计。
 *
 * 口径说明：
 * - **边界点算命中**（用 `covers` 而非 `contains`）：外业点选多半点在田埂/界线上，
 *   判"没命中"会让人以为功能坏了；两者差别仅在边界，集合语义一致。
 * - 坐标直接用 WGS84 经纬度（度）构造多边形，不做投影：包含关系在拓扑上与
 *   单位无关（经度方向的高纬度收缩对"点在不在里面"没有影响，只影响面积）。
 * - 空环 / 顶点数 < 3 → 恒 false，不抛异常（调用方是点击热路径）。
 * - ⚠️ **必须自己补闭合点**：JTS 的 `createPolygon(Coordinate[])` 要求线性环首尾重合，
 *   开环会抛 `IllegalArgumentException: Points of LinearRing do not form a closed linestring`
 *   （实测 JTS 1.19）。导入数据首尾是否闭合不可控，所以这里统一补——否则异常被
 *   兜底吞掉，表现为"所有开环图斑都点不中"，且没有任何日志。
 */
object JtsPointInPolygon {

    private val factory = GeometryFactory()

    /**
     * @param ring 外环（WGS84，首尾闭合与否都行——本对象负责补闭合点）
     * @return 点是否在环内或边界上
     */
    fun isInside(ring: List<GeoCoordinate>, latitude: Double, longitude: Double): Boolean {
        if (ring.size < 3) return false
        val coords = Array(ring.size) { i ->
            Coordinate(ring[i].longitude, ring[i].latitude)
        }
        return covers(coords, latitude, longitude, validate = true)
    }

    /**
     * 紧凑环重载：`2*i = lon`、`2*i+1 = lat`（[com.example.xiaofucamera.data.spot.SpotGeometryStore]
     * 的简化环就是这个布局，避免为命中判定再建 List）。
     *
     * 该路径**不做** isValid 预检：它服务于任务包/大图层（可达十万级要素），
     * 每次点击都对每个环跑一遍有效性检查会把 1ms 拖成上百 ms。任务包几何由桌面端
     * 导出、已在源头规范过；真有坏环时下面的异常分支会留痕。
     */
    fun isInside(ring: FloatArray, latitude: Double, longitude: Double): Boolean {
        if (ring.size < 6) return false
        val n = ring.size / 2
        val coords = Array(n) { i -> Coordinate(ring[2 * i].toDouble(), ring[2 * i + 1].toDouble()) }
        return covers(coords, latitude, longitude, validate = false)
    }

    private fun covers(
        coords: Array<Coordinate>,
        latitude: Double,
        longitude: Double,
        validate: Boolean,
    ): Boolean {
        if (coords.size < 3) return false
        // 补闭合点（JTS 硬要求，见类注释）；已经闭合的不要重复追加
        val ring = if (coords.first().equals2D(coords.last())) {
            coords
        } else {
            coords + coords.first()
        }
        if (ring.size < 4) return false
        val queryPoint = factory.createPoint(Coordinate(longitude, latitude))
        // 退化环（所有点重合 / 面积 0）JTS 会抛 TopologyException 或构造失败，
        // 点击热路径不能因此崩溃：统一兜成"没命中"，但**必须留痕**——
        // 静默的 false 在现场表现为"这个图斑点不中"，反查时毫无线索。
        return runCatching {
            var polygon: org.locationtech.jts.geom.Geometry = factory.createPolygon(ring)
            if (polygon.isEmpty) return false
            // 自相交 / 自接触 / 零面积环：JTS 1.19 实测（2026-11-30）**一律 `isValid == false`**
            // —— 共线环与顶点全重合环的面积也是 0，靠 `isValid` 一个判据就能覆盖。
            // 不要额外判 `area <= 0`：bowtie 的**原始** area 恰好是 0，但 `buffer(0)` 能
            // 修出 2.5e-5 度² 的实心区域，先判面积会把可修复的几何误杀成"永远点不中"。
            if (validate && !polygon.isValid) {
                val fixed = runCatching { polygon.buffer(0.0) }.getOrNull()
                if (fixed == null || fixed.isEmpty) {
                    // 规范化之后什么都不剩（共线 / 顶点全重合 / 自相消成空）→ 必须判不命中。
                    // 不判的话 JTS 对无效几何的 undefined 行为会漏成 true：旧实现下一条
                    // 共线的"图斑"会让线上任意一点都判命中。
                    android.util.Log.w(
                        "XC_SpotTap",
                        "图斑环无效且规范化后为空（顶点=${ring.size}，可能共线/顶点重合）→ 判定不命中"
                    )
                    return false
                }
                android.util.Log.w(
                    "XC_SpotTap",
                    "图斑环自相交/自接触（顶点=${ring.size}），已按 buffer(0) 规范化后判定"
                )
                polygon = fixed
            }
            polygon.covers(queryPoint)
        }.getOrElse { e ->
            android.util.Log.e(
                "XC_SpotTap",
                "点面判定异常（顶点=${ring.size}）：${e.javaClass.simpleName} ${e.message}",
                e
            )
            false
        }
    }
}
