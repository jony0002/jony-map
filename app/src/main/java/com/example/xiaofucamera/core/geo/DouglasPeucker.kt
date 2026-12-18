package com.example.xiaofucamera.core.geo

/**
 * 最小 Douglas-Peucker 抽稀（迭代栈实现，无递归爆栈风险）。
 *
 * 出处说明（任务令 v1.1 批复 3 的评估结论）：林地通 FeatureLayer.q0() 的
 * 抽稀走 `ko/GeometryUtils → com.mapzone.api.geometry.mzGeoExtract_GeoExtract`
 * （libmzgeometry.so，native），Java 层不自包含、无法移植；国土云的
 * DouglasPeuckerSimplifier 是 JTS 内置物。故按批复走「最小自写 DP」。
 *
 * 阈值语义：沿用林地通六件套中的「抽稀容差随视口/精度而定」，本实现
 * 固定作用于导入期（投影米制坐标）；渲染期 LOD 阈值由 VectorLayerOverlay
 * 按缩放级别另算。**硬约束：抽稀仅用于渲染，PointInPolygon 判定与归档
 * 用原始几何（SpotGeometryStore.originalRing 按需从 .shp 现取）。**
 */
object DouglasPeucker {

    /**
     * 对 [xy]（x,y 交错）抽稀，返回新数组（至少保留首尾点）。
     * 单环调用；<3 点原样返回。
     */
    fun simplify(xy: DoubleArray, tolerance: Double): DoubleArray {
        val n = xy.size / 2
        if (n < 3 || tolerance <= 0) return xy.copyOf()
        val keep = BooleanArray(n)
        keep[0] = true
        keep[n - 1] = true
        val stack = ArrayDeque<IntRange>()
        stack.addLast(0 until n)
        while (stack.isNotEmpty()) {
            val range = stack.removeLast()
            if (range.last - range.first < 2) continue
            var maxDist = -1.0
            var maxIdx = -1
            for (i in range.first + 1 until range.last) {
                val d = perpendicularDistance(
                    xy[2 * i], xy[2 * i + 1],
                    xy[2 * range.first], xy[2 * range.first + 1],
                    xy[2 * range.last], xy[2 * range.last + 1],
                )
                if (d > maxDist) {
                    maxDist = d
                    maxIdx = i
                }
            }
            if (maxDist > tolerance && maxIdx > 0) {
                keep[maxIdx] = true
                stack.addLast(range.first..maxIdx)
                stack.addLast(maxIdx..range.last)
            }
        }
        var kept = 0
        for (b in keep) if (b) kept++
        val out = DoubleArray(kept * 2)
        var w = 0
        for (i in 0 until n) {
            if (keep[i]) {
                out[w++] = xy[2 * i]
                out[w++] = xy[2 * i + 1]
            }
        }
        return out
    }

    /** 点到线段(首尾点连线)的垂直距离；退化线段时取两点距离。 */
    private fun perpendicularDistance(
        px: Double, py: Double, ax: Double, ay: Double, bx: Double, by: Double,
    ): Double {
        val dx = bx - ax
        val dy = by - ay
        val lenSq = dx * dx + dy * dy
        if (lenSq <= 0.0) {
            val ex = px - ax
            val ey = py - ay
            return kotlin.math.sqrt(ex * ex + ey * ey)
        }
        val num = kotlin.math.abs(dy * px - dx * py + bx * ay - by * ax)
        return num / kotlin.math.sqrt(lenSq)
    }
}
