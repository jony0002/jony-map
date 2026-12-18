package com.example.xiaofucamera.core.index

import com.example.xiaofucamera.core.geo.GeoConstants
import com.example.xiaofucamera.domain.model.MapFeature
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 等距网格空间索引（r56b 夜 A/B 候选一）。
 *
 * ## 结构
 *
 * 图层 bbox 上铺 `cols × rows` 个等距格（按**米**折算长宽比，避免 30°N 处
 * 经度方向的格被压扁 13%），每格一个要素下标桶；跨格要素登记到它覆盖的**每一格**。
 *
 * 桶用"计数 + 前缀和 + 填充"的三趟法存成**扁平 IntArray**，不是
 * `Array<MutableList<Int>>`：1 万要素若用 `ArrayList<Int>`，每个 `Int` 都要装箱
 * （Integer 缓存只到 127），光对象头就几十万字节，与「索引内存 ≤ 8MB」判据打架。
 *
 * ## 超限表（16 格阈值）
 *
 * 跨格数 > [maxCellsPerFeature] 的要素不进格，进 [overflowCount] 张表，**每次查询常扫**。
 * 理由：一个 5km 的县级面在 1.5km 格上跨 16~25 格，全登记会让"每格 6 要素"变成
 * "每格 60 要素"；而这类巨要素通常只占 1% 以内，常扫的代价远小于桶膨胀。
 *
 * 阈值取多少由 A/B 扫描决定（4/8/16/32/64），**不要拍脑袋**：阈值太小 → 超限表变长、
 * 每次查询常扫；太大 → 桶膨胀、候选数上升。两者在真数据上的拐点才是答案。
 *
 * ## 查询
 *
 * 查询矩形覆盖到的格全部取桶，逐要素做一次 bbox 相交（含边界），再用 `stamp` 去重
 * ——跨格要素会在多个桶里出现，不去重会把同一个面回调多次（点选候选列表出现重复条目）。
 * `stamp` 是 `IntArray(n)` + 递增 `queryId`，查询后**不清零**，靠 id 不等判"本轮未访问"，
 * 于是单次查询的额外代价是 O(1) 而不是 O(n) 的 memset。
 */
class GridSpatialIndex(
    /** 目标每格要素数（方案 §4.1 定 6）。 */
    private val targetPerCell: Int = 6,
    /** 跨格数超过它 → 进超限表（方案 §4.1 定 16）。 */
    private val maxCellsPerFeature: Int = 16,
) : SpatialIndex {

    private var bboxes: DoubleArray = DoubleArray(0)
    /** 槽位 → 原始 `features` 下标（空几何被过滤后槽位会压缩，回调必须还原成原始下标）。 */
    private var srcIndex: IntArray = IntArray(0)
    private var count: Int = 0

    private var minLon = 0.0
    private var minLat = 0.0
    private var cellLon = 1.0
    private var cellLat = 1.0
    private var cols = 1
    private var rows = 1

    /** 长度 `cols*rows + 1` 的前缀和：格 `i` 的桶是 `[cellStart[i], cellStart[i+1])`。 */
    private var cellStart: IntArray = IntArray(2)
    private var cellItems: IntArray = IntArray(0)
    private var overflowItems: IntArray = IntArray(0)

    private var stamp: IntArray = IntArray(0)
    private var queryId: Int = 0

    override var size: Int = 0
        private set

    /** 超限表要素数（A/B 报告要写，>1% 说明阈值或格径不合适）。 */
    var overflowCount: Int = 0
        private set

    /** 登记总数（含跨格重复）：`登记总数 / size` = 平均每要素占几格。 */
    var registrationCount: Int = 0
        private set

    val cellCount: Int get() = cols * rows

    override val memoryBytes: Long
        get() = bboxes.size * 8L +
            cellStart.size * 4L +
            cellItems.size * 4L +
            srcIndex.size * 4L +
            overflowItems.size * 4L +
            stamp.size * 4L

    override fun build(features: List<MapFeature>) {
        // 只收 bbox 有效的要素：空几何/NaN 坐标在点选里本来就不可能命中，
        // 留在索引里只会让"下标 → 要素"的映射与 features 错位。
        val boxes = ArrayList<DoubleArray>(features.size)
        val sources = ArrayList<Int>(features.size)
        var gMinLon = Double.MAX_VALUE
        var gMinLat = Double.MAX_VALUE
        var gMaxLon = -Double.MAX_VALUE
        var gMaxLat = -Double.MAX_VALUE
        features.forEachIndexed { index, f ->
            val b = f.bbox() ?: return@forEachIndexed
            boxes.add(b)
            sources.add(index)
            if (b[0] < gMinLon) gMinLon = b[0]
            if (b[1] < gMinLat) gMinLat = b[1]
            if (b[2] > gMaxLon) gMaxLon = b[2]
            if (b[3] > gMaxLat) gMaxLat = b[3]
        }
        count = boxes.size
        size = count
        bboxes = DoubleArray(count * 4)
        boxes.forEachIndexed { i, b -> b.copyInto(bboxes, i * 4) }
        srcIndex = IntArray(count) { sources[it] }
        stamp = IntArray(count)
        queryId = 0
        overflowCount = 0
        registrationCount = 0

        if (count == 0) {
            cols = 1; rows = 1
            cellStart = IntArray(2)
            cellItems = IntArray(0)
            overflowItems = IntArray(0)
            return
        }

        minLon = gMinLon
        minLat = gMinLat
        val width = gMaxLon - gMinLon
        val height = gMaxLat - gMinLat
        val midLat = (gMinLat + gMaxLat) / 2.0
        // 长宽比按米算：30°N 处 1° 经度只有 1° 纬度的 87%，
        // 直接用度铺格会让"横向 1.5km、纵向 1.7km"的格子悄悄变形。
        val widthM = width * GeoConstants.METERS_PER_DEGREE_LAT * abs(cos(Math.toRadians(midLat)))
        val heightM = height * GeoConstants.METERS_PER_DEGREE_LAT
        val wantCells = max(1, ceil(count.toDouble() / max(1, targetPerCell)).toInt())
        if (widthM <= 0.0 || heightM <= 0.0) {
            // 全部要素退化成同一个点（单点图层）：1×1 即可，除法分母用 1.0 兜底
            cols = 1; rows = 1
        } else {
            val side = sqrt(wantCells * (widthM / heightM))
            cols = max(1, ceil(side).toInt())
            rows = max(1, ceil(wantCells.toDouble() / cols).toInt())
        }
        cellLon = if (width > 0.0) width / cols else 1.0
        cellLat = if (height > 0.0) height / rows else 1.0

        // 第 0 趟：先判超限（跨格数 > 阈值），把结果钉成掩码。
        // 用 BooleanArray 而不是 ArrayList<Int> + 二分：n=1 万时 10KB，
        // 而二分版每个要素要 log k 次比较，还把"是否超限"算两遍（数一遍、填一遍），
        // 两遍里任一处口径不一致就会漏登记——这是最难查的那类 bug。
        val overflowMask = BooleanArray(count)
        var overflowN = 0
        for (i in 0 until count) {
            val b = i * 4
            val span = (cellX(bboxes[b + 2]) - cellX(bboxes[b]) + 1) *
                (cellY(bboxes[b + 3]) - cellY(bboxes[b + 1]) + 1)
            if (span > maxCellsPerFeature) {
                overflowMask[i] = true
                overflowN++
            }
        }

        // 第 1 趟：数每格几个
        val counts = IntArray(cols * rows + 1)
        for (i in 0 until count) {
            if (overflowMask[i]) continue
            val b = i * 4
            val c0 = cellX(bboxes[b]); val c1 = cellX(bboxes[b + 2])
            val r0 = cellY(bboxes[b + 1]); val r1 = cellY(bboxes[b + 3])
            for (cy in r0..r1) for (cx in c0..c1) counts[cy * cols + cx + 1]++
        }
        // 第 2 趟：前缀和
        for (i in 1 until counts.size) counts[i] += counts[i - 1]
        cellStart = counts
        cellItems = IntArray(counts[counts.size - 1])
        // 第 3 趟：填充（用 counts 的副本当写指针）
        val cursor = cellStart.copyOf()
        val over = IntArray(overflowN)
        var overAt = 0
        for (i in 0 until count) {
            if (overflowMask[i]) {
                over[overAt++] = i
                continue
            }
            val b = i * 4
            val c0 = cellX(bboxes[b]); val c1 = cellX(bboxes[b + 2])
            val r0 = cellY(bboxes[b + 1]); val r1 = cellY(bboxes[b + 3])
            for (cy in r0..r1) for (cx in c0..c1) cellItems[cursor[cy * cols + cx]++] = i
        }
        registrationCount = cellItems.size
        overflowItems = over
        overflowCount = over.size
    }

    private fun cellX(lon: Double): Int = ((lon - minLon) / cellLon).toInt().coerceIn(0, cols - 1)
    private fun cellY(lat: Double): Int = ((lat - minLat) / cellLat).toInt().coerceIn(0, rows - 1)

    override fun forEachCandidate(
        latitude: Double,
        longitude: Double,
        toleranceMeters: Double,
        action: (Int) -> Unit,
    ) {
        if (count == 0) return
        val rect = QueryRect.of(latitude, longitude, toleranceMeters)
        val id = ++queryId
        val c0 = cellX(rect[0]); val c1 = cellX(rect[2])
        val r0 = cellY(rect[1]); val r1 = cellY(rect[3])
        for (cy in r0..r1) {
            val rowBase = cy * cols
            for (cx in c0..c1) {
                val cell = rowBase + cx
                val end = cellStart[cell + 1]
                for (k in cellStart[cell] until end) {
                    val i = cellItems[k]
                    if (stamp[i] == id) continue
                    stamp[i] = id
                    if (!hits(i, rect)) continue
                    action(srcIndex[i])
                }
            }
        }
        // 超限表：数量应 <1%，常扫的代价可忽略；但它是**必扫**的，否则大面点不中
        for (i in overflowItems) {
            if (stamp[i] == id) continue
            stamp[i] = id
            if (!hits(i, rect)) continue
            action(srcIndex[i])
        }
    }

    /**
     * 候选 i 的 MBR 是否与查询矩形相交（含边界）。
     *
     * 直接比 4 个 double，**不** new 一个 `doubleArrayOf` —— 查询是点选主路径，
     * 每个候选一次分配在 1 万要素密集区就是几十次 GC 压力（这是 r56 要消灭的东西）。
     */
    private fun hits(i: Int, rect: DoubleArray): Boolean {
        val b = i * 4
        return bboxes[b] <= rect[2] && bboxes[b + 2] >= rect[0] &&
            bboxes[b + 1] <= rect[3] && bboxes[b + 3] >= rect[1]
    }
}
