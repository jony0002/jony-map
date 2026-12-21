package com.example.xiaofucamera.core.layer

/**
 * bbox 查询纯规则（块2a-2）。
 *
 * - [normalize]：入参反向（min > max）→ 自动交换；NaN/±Inf → null（调用方按空结果处理，不放行）；
 * - [intersects]：闭区间相交（相接算命中；零面积 bbox 不丢）；
 * - [filterSorted]：精确过滤 + 按 `fid` 升序；
 * - [expandForRtree]：R-tree 坐标为 32 位浮点，查询前按数值量级外扩，再用 double 值精确过滤，
 *   保证「R-tree 查询结果 = features 表暴力扫描结果」。
 */
object LayerCacheQuery {

    data class Bbox(val minX: Double, val minY: Double, val maxX: Double, val maxY: Double)

    fun normalize(minX: Double, minY: Double, maxX: Double, maxY: Double): Bbox? {
        if (!minX.isFinite() || !minY.isFinite() || !maxX.isFinite() || !maxY.isFinite()) return null
        return Bbox(
            minX = if (minX <= maxX) minX else maxX,
            minY = if (minY <= maxY) minY else maxY,
            maxX = if (minX <= maxX) maxX else minX,
            maxY = if (minY <= maxY) maxY else minY,
        )
    }

    fun intersects(feature: CachedFeatureRef, bbox: Bbox): Boolean =
        feature.minX <= bbox.maxX && feature.maxX >= bbox.minX &&
            feature.minY <= bbox.maxY && feature.maxY >= bbox.minY

    fun filterSorted(features: List<CachedFeatureRef>, bbox: Bbox): List<CachedFeatureRef> =
        features.filter { intersects(it, bbox) }.sortedBy { it.fid }

    /** R-tree 预筛外扩：float 相对误差按量级估，另加 1e-3 绝对余量。 */
    fun expandForRtree(bbox: Bbox): Bbox {
        fun margin(v: Double): Double = maxOf(1e-3, kotlin.math.abs(v) * 2e-6)
        return Bbox(
            minX = bbox.minX - margin(bbox.minX),
            minY = bbox.minY - margin(bbox.minY),
            maxX = bbox.maxX + margin(bbox.maxX),
            maxY = bbox.maxY + margin(bbox.maxY),
        )
    }
}
