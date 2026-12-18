package com.example.xiaofucamera.core.render

/**
 * 经纬度包围盒（WGS84 度）——**只服务渲染裁剪**。
 *
 * ## 为什么不复用 osmdroid 的 `BoundingBox`
 *
 * 1. 它带「跨 180° 经线」逻辑（`crossesDateline`），国内外业数据永远用不到，
 *    却让 `contains` 的每个分支都多一层判断；
 * 2. 它是 Android 依赖（`org.osmdroid.api`），纯 JVM 单测跑不了；
 * 3. 裁剪是**每帧/每次重建都要跑一遍 1 万次**的热点，这里只要 4 次比较。
 *
 * ## 口径
 *
 * 与 [com.example.xiaofucamera.core.geom.FeatureBbox] 一致：`[minLon, minLat, maxLon, maxLat]`
 * 是要素 bbox 的**既有顺序**（经度在前），而本类字段按「纬度/经度」成对声明
 * （与 `GeoCoordinate(latitude, longitude)` 一致），两者在 [intersects] 里对接。
 */
data class GeoBounds(
    val minLat: Double,
    val minLon: Double,
    val maxLat: Double,
    val maxLon: Double,
) {

    /**
     * 四边各外扩 `ratio × 跨度`。
     *
     * 外扩是**保命**用的：视口边缘的图斑只要有一部分在屏内就必须画，否则
     * 拖动时边界上的图斑会「走一步掉一个」。方案口径 10%（林地通），
     * 见 `docs/r56_performance_plan.md` §6.1。
     *
     * 零跨度（视口退化成一个点，或单点图层的 bbox）时按 [MIN_SPAN] 兜底：
     * 否则 `span × ratio = 0`，等于没外扩，点要素会被裁掉。
     */
    fun expand(ratio: Double): GeoBounds {
        val latSpan = (maxLat - minLat).coerceAtLeast(MIN_SPAN) * ratio
        val lonSpan = (maxLon - minLon).coerceAtLeast(MIN_SPAN) * ratio
        return GeoBounds(
            minLat = minLat - latSpan,
            minLon = minLon - lonSpan,
            maxLat = maxLat + latSpan,
            maxLon = maxLon + lonSpan,
        )
    }

    /**
     * 要素 bbox 与本盒是否相交（**含边界**）。
     *
     * @param bbox `[minLon, minLat, maxLon, maxLat]`（[com.example.xiaofucamera.core.geom.FeatureBbox.of] 的输出）；
     *   null / 长度不足 4 一律**放行**——宁可多画一个，也不能因为形状不对就整层不画。
     */
    fun intersects(bbox: DoubleArray?): Boolean {
        if (bbox == null || bbox.size < 4) return true
        return bbox[0] <= maxLon && bbox[2] >= minLon &&
            bbox[1] <= maxLat && bbox[3] >= minLat
    }

    /** 包含一个经纬度点（含边界）。 */
    fun contains(latitude: Double, longitude: Double): Boolean =
        latitude >= minLat && latitude <= maxLat &&
            longitude >= minLon && longitude <= maxLon

    companion object {
        /**
         * 零跨度兜底（度）：约 0.1mm。
         *
         * 取 `1e-9` 而不是 `1e-6`：外业坐标是 6~7 位小数，`1e-6` ≈ 0.11m 会
         * 把「同一位置的两个点」误判成不相交；这里只要求「不为零」，不必有物理意义。
         */
        const val MIN_SPAN: Double = 1e-9
    }
}
