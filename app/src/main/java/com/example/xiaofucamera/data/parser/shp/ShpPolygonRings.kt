package com.example.xiaofucamera.data.parser.shp

/**
 * Polygon 记录的多环拆分：**取外环，洞丢弃并计数**（r57a 决策点 2，用户已批）。
 *
 * 为什么需要它：SHP 的 Polygon 一条记录里可以有多个环（外环 + 若干洞 + 多外环），
 * 而本项目 `MapFeature` 只有一条环、没有洞字段。收敛前两侧都是"取第一个环"——
 * 遇到"洞在前"或"多外环"的导出，会把一个洞当成整个地块（面积偏小、点选点在洞里也命中），
 * 而且**静默**发生，日志里查不到（G3）。KML 侧早已是"丢弃 + 计数 + 打日志"，
 * 这里对齐同一口径，只是日志由调用方按图层汇总（SHP 一条记录一条日志会刷爆）。
 *
 * 外环判定（ESRI Shapefile 白皮书）：外环**顺时针**、洞**逆时针**（Y 轴向上坐标系）。
 * 有向面积（鞋带公式）顺时针为负，故：
 * - 单环 → 直接认作外环（部分导出器不守环序，单环没有歧义）；
 * - 多环 → 在顺时针环里取 |面积| 最大者；一个顺时针都没有（不合规）时取 |面积| 最大者。
 *   取最大而不是取第一个：多外环场景下"第一个"可能是小块飞地。
 *
 * 不做的事：不把洞当独立要素输出（旧 KML 行为就是"内环被当成独立图斑"，那是错的方向）。
 */
internal object ShpPolygonRings {

    /**
     * @param outer 外环坐标，`[x0,y0,x1,y1,...]`（原始坐标系，未投影/未抽稀）
     * @param dropped 被丢弃的环数（洞 + 附加外环）
     */
    class Rings(val outer: DoubleArray, val dropped: Int)

    private const val MIN_RING_POINTS = 3

    /** @return null = 结构损坏 / 无有效环 */
    fun split(content: ByteArray): Rings? {
        if (content.size < 44) return null
        val numParts = ShpBytes.leInt(content, 36)
        val numPoints = ShpBytes.leInt(content, 40)
        if (numParts <= 0 || numPoints <= 0) return null
        val partsStart = 44
        val pointsStart = partsStart + numParts * 4
        if (pointsStart > content.size) return null

        // 各环的起止点下标（最后一个环到 numPoints 结束）
        val ranges = ArrayList<IntRange>(numParts)
        for (i in 0 until numParts) {
            val at = partsStart + i * 4
            if (at + 4 > content.size) break
            val start = ShpBytes.leInt(content, at)
            val end = if (i + 1 < numParts) {
                val nextAt = partsStart + (i + 1) * 4
                if (nextAt + 4 > content.size) numPoints else ShpBytes.leInt(content, nextAt)
            } else {
                numPoints
            }
            if (start < 0 || start >= numPoints) continue
            val safeEnd = end.coerceIn(start + 1, numPoints)
            ranges.add(start until safeEnd)
        }
        if (ranges.isEmpty()) return null

        val rings = ranges.mapNotNull { range ->
            val xy = DoubleArray((range.last - range.first + 1) * 2)
            var w = 0
            for (p in range) {
                val base = pointsStart + p * 16
                if (base + 16 > content.size) break
                xy[w++] = ShpBytes.leDouble(content, base)
                xy[w++] = ShpBytes.leDouble(content, base + 8)
            }
            val points = w / 2
            if (points < MIN_RING_POINTS) null else xy.copyOf(w)
        }
        if (rings.isEmpty()) return null
        if (rings.size == 1) return Rings(rings[0], dropped = 0)

        val areas = DoubleArray(rings.size) { signedArea(rings[it]) }
        // 顺时针（有向面积为负）优先，其次面积绝对值最大
        var best = -1
        for (i in rings.indices) {
            val clockwise = areas[i] < 0
            if (best < 0) {
                best = i
                continue
            }
            val bestClockwise = areas[best] < 0
            val better = when {
                clockwise && !bestClockwise -> true
                clockwise == bestClockwise -> kotlin.math.abs(areas[i]) > kotlin.math.abs(areas[best])
                else -> false
            }
            if (better) best = i
        }
        return Rings(rings[best], dropped = rings.size - 1)
    }

    /** 鞋带公式；正 = 逆时针，负 = 顺时针（Y 向上）。 */
    private fun signedArea(xy: DoubleArray): Double {
        var sum = 0.0
        val n = xy.size / 2
        if (n < 3) return 0.0
        for (i in 0 until n) {
            val j = (i + 1) % n
            sum += xy[2 * i] * xy[2 * j + 1] - xy[2 * j] * xy[2 * i + 1]
        }
        return sum / 2.0
    }
}
