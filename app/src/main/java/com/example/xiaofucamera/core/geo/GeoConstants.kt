package com.example.xiaofucamera.core.geo

/**
 * 几何常量的唯一来源（第二轮质检 D2 + HARD-2/3，v0.2.3 批复）。
 *
 * 收敛理由：同一个物理量在多个文件里各写一遍，改一处漏三处。
 * 实测收敛前：`111320` 出现在 **9 个位置 12 次**、`6371000` **2 处**、
 * 「环至少 3 点」判据散在 5 个文件（`PointInPolygon` / `RingMetrics` /
 * `SpotFeatureMapper` / `SpotGeometryStore` / `KmlParser`）。
 *
 * ⚠️ [METERS_PER_DEGREE_LAT] 有**两种语义**，收敛数值但不合并用法：
 * - 点选容差 / 边界判定：把「米」换算成「度」（除以它）；
 * - 几何抽稀（`ShapefileImporter`）：把「米」容差换算成「度」再与经纬度差比较。
 * 两者都必须是**度**，绝不能在 `.prj` 为 GEOGCS 时退回 `米/111320` 以外的东西
 * （历史坑：直通 Transformer 被误当成投影坐标，DP 把面压成 2 点 → 整层隐形）。
 */
object GeoConstants {

    /**
     * 环可渲染 / 可参与平面判定的最小顶点数（少于 3 点构不成面）。
     *
     * 注意：`SpotGeometryStore` 里存的是 `FloatArray`（x,y 交错），
     * 对应的 float 个数是 `MIN_RING_VERTICES * 2`，不要直接和顶点数比较。
     */
    const val MIN_RING_VERTICES = 3

    /** 1 度纬度对应的米数（WGS84 平均；局部等距圆柱近似的标准系数）。 */
    const val METERS_PER_DEGREE_LAT = 111_320.0

    /** 地球平均半径（米），Haversine 距离与面积近似用。 */
    const val EARTH_RADIUS_M = 6_371_000.0

    /** 1 亩 = 666.6667 平方米（外业口径：1 公顷 = 15 亩）。 */
    const val SQM_PER_MU = 666.6667
}
