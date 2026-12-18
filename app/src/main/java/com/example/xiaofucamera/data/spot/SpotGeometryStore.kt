package com.example.xiaofucamera.data.spot

import com.example.xiaofucamera.core.geo.GeoConstants.METERS_PER_DEGREE_LAT
import com.example.xiaofucamera.core.geo.GeoConstants.MIN_RING_VERTICES
import com.example.xiaofucamera.core.geo.PrjTransform
import com.example.xiaofucamera.domain.model.GeoCoordinate
import java.io.RandomAccessFile
import kotlin.math.cos

/**
 * 矢量图层紧凑几何仓库——大文件（test.shp 186,239 要素）内存策略的核心。
 *
 * 设计：
 * - 内存只持 **简化后外环**（FloatArray 4326 经纬度交错，Float32 在 1e-5°
 *   量级 ≈1m，与导入抽稀容差同量级）+ 每要素 MBR + 质心 + .shp 记录偏移；
 * - **原始几何不驻内存**：PointInPolygon / 归档需要时经 [originalRing]
 *   按 .shx 语义的记录偏移现场读取原环并经 prj 变换——满足
 *   「抽稀仅作用于渲染」硬约束；
 * - 渲染按 MBR 视口过滤（VectorLayerOverlay），万级要素只画视口内。
 *
 * 非序列化：跨进程恢复走重新解析（v0.2 M6 持久化只存导入清单）。
 */
class SpotGeometryStore(
    val featureCount: Int,
    private val rings: List<FloatArray?>,
    private val mbrs: List<FloatArray?>,
    /** 2*i=lon, 2*i+1=lat（原始外环顶点均值，距离排序用）。 */
    val centroids: DoubleArray,
    /** .shp 记录内容起始偏移（文件头之后、记录头 8 字节起点）。 */
    private val recordOffsets: IntArray,
    private val recordContentLens: IntArray,
    /** .shp 绝对路径（原始环按需读取）；null = 来源不可直接读（回退简化环）。 */
    val shpPath: String?,
    /** .prj WKT 原文（null = 已是经纬度）。 */
    val prjWkt: String?,
    /** SHP shape type（1/3/5=点/线/面，0=未知；v0.2.1 第 6 件顺手件：线走向统计用）。 */
    val shapeType: Int = 0,
) {

    companion object {
        /** 单次点选最多读的原始环数（IO 有界：每环一次 seek+read）。 */
        internal const val MAX_ORIGINAL_READS = 8

        /** 点选/视口网格索引边长（GRID_DIM×GRID_DIM 格）。 */
        private const val GRID_DIM = 256

        /** 单要素最多登记的格数，超过进溢出表（防超大 MBR 撑爆内存）。 */
        private const val MAX_GRID_CELLS_PER_FEATURE = 1024
    }
    /** 全库外接矩形 [minLon, minLat, maxLon, maxLat]（frameTo 用）。 */
    var bbox: FloatArray = floatArrayOf()
        private set

    /** 投影变换器缓存（originalRing 每次新建 RandomAccessFile 之外的唯一重活）。 */
    private val transformer by lazy {
        prjWkt?.let { runCatching { PrjTransform.create(it) }.getOrNull() }
    }

    // ---- v0.2 R1 性能：MBR 网格索引 ----
    // 真机/模拟器实测：ART 上线性扫 18.6 万 MBR 约 160-380ms/次（桌面 JVM 同代码
    // 1.16ms——全速 JIT 差两个数量级），点选与每帧渲染视口过滤双双超标。
    // 网格索引把预筛降为 O(格内候选)，语义不变：候选集仍 = MBR 含点/相交视口。
    // 懒建（首次点选/首帧渲染时），SYNCHRONIZED 防 IO 并发重复建。
    private class MbrGrid(
        val minX: Float,
        val minY: Float,
        val cellW: Float,
        val cellH: Float,
        val cols: Int,
        val rows: Int,
        /** 行优先格桶；null = 空格。 */
        val cells: Array<IntArray?>,
        /** 覆盖格数超限的大要素（罕见）：每次查询全量精确复核。 */
        val overflow: IntArray,
    )

    private val grid: MbrGrid by lazy(LazyThreadSafetyMode.SYNCHRONIZED) { buildMbrGrid() }

    private fun buildMbrGrid(): MbrGrid {
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (m in mbrs) {
            if (m == null) continue
            if (m[0] < minX) minX = m[0]
            if (m[1] < minY) minY = m[1]
            if (m[2] > maxX) maxX = m[2]
            if (m[3] > maxY) maxY = m[3]
        }
        if (minX > maxX || minY > maxY) {
            return MbrGrid(0f, 0f, 1f, 1f, 0, 0, arrayOfNulls(0), IntArray(0))
        }
        val cols = GRID_DIM
        val rows = GRID_DIM
        val cellW = (maxX - minX).takeIf { it > 0f }?.div(cols) ?: 1f
        val cellH = (maxY - minY).takeIf { it > 0f }?.div(rows) ?: 1f
        val buckets = arrayOfNulls<ArrayList<Int>?>(cols * rows)
        val overflow = ArrayList<Int>()
        for (i in 0 until featureCount) {
            val m = mbrs.getOrNull(i) ?: continue
            val c0 = gridCol(m[0], minX, cellW, cols)
            val c1 = gridCol(m[2], minX, cellW, cols)
            val r0 = gridRow(m[1], minY, cellH, rows)
            val r1 = gridRow(m[3], minY, cellH, rows)
            if ((c1 - c0 + 1).toLong() * (r1 - r0 + 1) > MAX_GRID_CELLS_PER_FEATURE) {
                overflow.add(i)
                continue
            }
            for (r in r0..r1) {
                val base = r * cols
                for (c in c0..c1) {
                    val k = base + c
                    val bucket = buckets[k]
                    if (bucket == null) {
                        val fresh = ArrayList<Int>(4)
                        buckets[k] = fresh
                        fresh.add(i)
                    } else {
                        bucket.add(i)
                    }
                }
            }
        }
        val cells = arrayOfNulls<IntArray>(cols * rows)
        for (k in cells.indices) {
            val b = buckets[k]
            if (b != null && b.isNotEmpty()) cells[k] = b.toIntArray()
        }
        return MbrGrid(minX, minY, cellW, cellH, cols, rows, cells, overflow.toIntArray())
    }

    private fun gridCol(lon: Float, minX: Float, cellW: Float, cols: Int): Int =
        ((lon - minX) / cellW).toInt().coerceIn(0, cols - 1)

    private fun gridRow(lat: Float, minY: Float, cellH: Float, rows: Int): Int =
        ((lat - minY) / cellH).toInt().coerceIn(0, rows - 1)

    /**
     * 点选命中判定（v0.2 R1；v0.2.1 面容差批复扩展）：
     * - **面要素精确 PIP**：MBR 预筛（[grid] 网格索引）→ 简化环 PIP 初判 →
     *   原始环 PIP 终判（硬约束：抽稀不进判定；读上限 [MAX_ORIGINAL_READS]）。
     *   层内多命中取 MBR 面积最小者（最贴切的图斑）。
     * - **面要素二级边界距离判定**（v0.2.1 批复，[polygonToleranceMeters] > 0 时
     *   在 PIP 失败后启用）：tap 至最近边界 ≤ 容差即命中；配唯一性检查
     *   「最近距离×0.5 < 次近距离」防密集窄条误选（不满足唯一性 → 不命中）。
     *   距离在米平面近似（局部等距圆柱）上算；退化环（零面积）跳过；
     *   判定走内存简化环（容差 12dp≈数米 > 抽稀容差 1m，边界争议在容差带内）。
     *   容差由调用方按「12dp × density × metersPerPixel」折算传入，
     *   **zoom < 10 守卫在 TapTolerance（换算处返回 0）**——低 zoom 下
     *   dp 容差换算失真（实测 zoom3 得 209km），禁用容差只留精确 PIP。
     * - **点要素**（ring.size==2，v0.2.1 第 4 件）：屏幕容差命中——
     *   [pointToleranceMeters] > 0 时按「点 MBR 扩容差半径的矩形预筛」
     *   （网格索引上做矩形→格范围查询，禁止全量逐点距离），距离计算只对
     *   预筛候选做，多命中取最近。容差由调用方按「24dp × density ×
     *   metersPerPixel」折算传入（store 不感知屏幕）。
     * - 面精确包含（PIP）> 面边界容差 > 点容差（精确 > 邻近）。
     * 无命中返回 null。
     */
    fun hitTest(
        latitude: Double,
        longitude: Double,
        pointToleranceMeters: Double = 0.0,
        polygonToleranceMeters: Double = 0.0,
    ): Int? {
        hitTestPolygons(latitude, longitude)?.let { return it }
        if (polygonToleranceMeters > 0.0) {
            hitTestPolygonBoundary(latitude, longitude, polygonToleranceMeters)?.let { return it }
        }
        return hitTestPoints(latitude, longitude, pointToleranceMeters)
    }

    /** 面要素管线（原 hitTest 主体，语义不变）：MBR 预筛 → 简化环 PIP → 原始环终判。 */
    private fun hitTestPolygons(latitude: Double, longitude: Double): Int? {
        // 1) MBR 预筛（网格索引：点 → 唯一格 → 格内要素精确 MBR 复核 + 溢出表复核）
        val g = grid
        if (g.cols == 0) return null
        val lonF = longitude.toFloat()
        val latF = latitude.toFloat()
        if (lonF < g.minX || latF < g.minY) return null
        val cands = ArrayList<Int>(8)
        val cell = g.cells[gridRow(latF, g.minY, g.cellH, g.rows) * g.cols +
            gridCol(lonF, g.minX, g.cellW, g.cols)]
        if (cell != null) {
            for (i in cell) {
                val m = mbrs.getOrNull(i) ?: continue
                if (lonF < m[0] || lonF > m[2] || latF < m[1] || latF > m[3]) continue
                cands.add(i)
            }
        }
        for (i in g.overflow) {
            val m = mbrs.getOrNull(i) ?: continue
            if (lonF < m[0] || lonF > m[2] || latF < m[1] || latF > m[3]) continue
            cands.add(i)
        }
        if (cands.isEmpty()) return null
        // 2) 简化环 PIP 初判（FloatArray 直判，避免逐候选构建对象列表）
        val pipHits = ArrayList<Int>(cands.size)
        for (i in cands) {
            val ring = rings.getOrNull(i) ?: continue
            if (pipFloat(ring, latitude, longitude)) pipHits.add(i)
        }
        if (pipHits.isEmpty()) return null
        // 3) 原始环终判（单连接复用，有界）：
        //    - 有原始环命中 → 以原始环结论为准；
        //    - 候选的原始环全部读到且都不含点 → 简化环命中是抽稀噪声，放弃；
        //    - 任一候选原始环读不到（IO/解析失败）→ 无法证伪，保留简化环结论；
        //    - 无 .shp 来源 → 简化环结论即终判。
        //
        //    v0.2 R1 性能修复：不在读环后逐顶点 toWgs84（ART 实测大环候选
        //    840ms/次点选）——改为点选点一次 fromWgs84 逆变换到 SHP 源坐标，
        //    在原始环的平面坐标上直判。同一投影下点与环的包含关系是拓扑
        //    不变量，判定语义与原实现一致。
        var confirmed: List<Int>? = null
        if (shpPath != null) {
            runCatching {
                val inside = ArrayList<Int>(pipHits.size)
                var readOk = 0
                val (tapX, tapY) = transformer?.fromWgs84(longitude, latitude)
                    ?: (longitude to latitude)
                java.io.RandomAccessFile(shpPath, "r").use { raf ->
                    for (i in pipHits) {
                        if (inside.size >= MAX_ORIGINAL_READS) break
                        val raw = runCatching { readRawFirstRing(raf, i) }.getOrNull()
                        if (raw == null) continue
                        readOk++
                        if (pipRaw(raw, tapX, tapY)) inside.add(i)
                    }
                }
                if (inside.isNotEmpty()) {
                    confirmed = inside
                } else if (readOk == pipHits.size) {
                    confirmed = emptyList() // 全部证伪
                }
                // readOk < size（部分失败）：confirmed 保持 null → 用简化环结论
            }
        }
        val hits = confirmed ?: pipHits
        if (hits.isEmpty()) return null
        // 4) 最小 MBR 面积者胜出
        return hits.minByOrNull { i ->
            val m = mbrs.getOrNull(i)
            if (m == null) Float.POSITIVE_INFINITY else (m[2] - m[0]) * (m[3] - m[1])
        }
    }

    /**
     * 点要素屏幕容差命中（v0.2.1 第 4 件）：两段式防大点库劣化——
     * 1) **矩形预筛**：以点击点为心、容差为半径做度空间矩形，在 [grid]
     *    网格索引上走「矩形→格范围」查询（点 MBR 退化单格登记，天然无重复），
     *    候选 = MBR 扩容差矩形相交的 ring.size==2 要素；
     * 2) **距离终筛**：只对预筛候选算米平面近似距离（纬向 111320 m/deg，
     *    经向乘 cos(lat) 修正），多命中取最近，超容差圆放弃。
     * [pointToleranceMeters] ≤ 0 时直接不命中（保持旧行为兼容）。
     * 点要素无抽稀（单点不可再简化），简化环即原始几何，无需读 .shp 终判。
     */
    private fun hitTestPoints(
        latitude: Double,
        longitude: Double,
        pointToleranceMeters: Double,
    ): Int? {
        if (pointToleranceMeters <= 0.0) return null
        val g = grid
        if (g.cols == 0) return null
        // 容差矩形（度）：纬向固定 111320 m/deg，经向按点击纬度 cos 修正
        val tolLatDeg = pointToleranceMeters / METERS_PER_DEGREE_LAT
        val cosLat = cos(Math.toRadians(latitude))
        val tolLonDeg = if (cosLat > 1e-6) pointToleranceMeters / (METERS_PER_DEGREE_LAT * cosLat) else 180.0
        val minLon = (longitude - tolLonDeg).toFloat()
        val maxLon = (longitude + tolLonDeg).toFloat()
        val minLat = (latitude - tolLatDeg).toFloat()
        val maxLat = (latitude + tolLatDeg).toFloat()
        // 矩形 → 格范围（gridCol/gridRow 内部 coerce，越界自动裁到网格边缘）
        val c0 = gridCol(minLon, g.minX, g.cellW, g.cols)
        val c1 = gridCol(maxLon, g.minX, g.cellW, g.cols)
        val r0 = gridRow(minLat, g.minY, g.cellH, g.rows)
        val r1 = gridRow(maxLat, g.minY, g.cellH, g.rows)
        var bestIdx = -1
        var bestDistSq = Double.POSITIVE_INFINITY
        val tolSq = pointToleranceMeters * pointToleranceMeters
        fun consider(i: Int) {
            val ring = rings.getOrNull(i) ?: return
            if (ring.size != 2) return // 仅点要素；面语义走 hitTestPolygons，禁止共用面护栏判点
            val px = ring[0].toDouble()
            val py = ring[1].toDouble()
            // 矩形预筛（点 MBR 扩容差）：先矩形后距离
            if (px < minLon || px > maxLon || py < minLat || py > maxLat) return
            // 距离只对预筛候选算（米平面近似）
            val dLat = (py - latitude) * METERS_PER_DEGREE_LAT
            val dLon = (px - longitude) * METERS_PER_DEGREE_LAT * cosLat
            val dSq = dLat * dLat + dLon * dLon
            if (dSq < bestDistSq) {
                bestDistSq = dSq
                bestIdx = i
            }
        }
        if (c0 <= c1 && r0 <= r1) {
            for (r in r0..r1) {
                val base = r * g.cols
                for (c in c0..c1) {
                    val cell = g.cells[base + c] ?: continue
                    for (i in cell) consider(i)
                }
            }
        }
        // 溢出表兜底：点 MBR 退化单格永远不入溢出表，此处纯防御（consider 内有 size!=2 过滤）
        for (i in g.overflow) consider(i)
        // 预筛矩形是容差圆的外接方：矩形命中仍可能落在圆外，按容差圆终判
        if (bestIdx < 0 || bestDistSq > tolSq) return null
        return bestIdx
    }

    /**
     * 面要素二级边界距离判定（v0.2.1 批复）：PIP 失败后启用。
     * - **矩形预筛**：tap ± 容差（度）矩形 → 网格索引格范围查询，
     *   候选 = MBR 与矩形相交的要素（tap 在 MBR 外容差带内也能入选）；
     * - **距离终筛**：局部等距圆柱（tap 为原点，纬向 111320 m/deg、
     *   经向乘 cos(lat)）把候选环投到米平面，逐段点-线段距离取最小；
     *   退化环（零面积，鞋带公式 |A| < 1e-6 ㎡）跳过；ring.size < 6
     *   （2 点残环/点要素）跳过；
     * - **唯一性检查**：最近距离×0.5 < 次近距离才命中（最近者显著胜出）；
     *   并列/接近（如窄条群间隙处两侧等距）→ 不命中，宁可要求放大。
     */
    private fun hitTestPolygonBoundary(
        latitude: Double,
        longitude: Double,
        toleranceMeters: Double,
    ): Int? {
        val g = grid
        if (g.cols == 0) return null
        val lonF = longitude.toFloat()
        val latF = latitude.toFloat()
        val tolLatDeg = toleranceMeters / METERS_PER_DEGREE_LAT
        val cosLat = cos(Math.toRadians(latitude))
        val tolLonDeg = if (cosLat > 1e-6) toleranceMeters / (METERS_PER_DEGREE_LAT * cosLat) else 0.0
        val minLon = (longitude - tolLonDeg).toFloat()
        val maxLon = (longitude + tolLonDeg).toFloat()
        val minLat = (latitude - tolLatDeg).toFloat()
        val maxLat = (latitude + tolLatDeg).toFloat()
        val c0 = gridCol(minLon, g.minX, g.cellW, g.cols)
        val c1 = gridCol(maxLon, g.minX, g.cellW, g.cols)
        val r0 = gridRow(minLat, g.minY, g.cellH, g.rows)
        val r1 = gridRow(maxLat, g.minY, g.cellH, g.rows)
        var bestIdx = -1
        var bestDistSq = Double.POSITIVE_INFINITY
        var secondDistSq = Double.POSITIVE_INFINITY
        // 候选去重：容差矩形跨多格时，同一跨格要素会出现在多个格的索引里，
        // 若不去重，同一要素的 minSq 第二次不满足 < best 会落进 second 分支，
        // 造成 best==second 的「假等距」被唯一性检查误拒（真机林场实测踩中）。
        val seen = HashSet<Int>()
        fun consider(i: Int) {
            if (!seen.add(i)) return
            val ring = rings.getOrNull(i) ?: return
            if (ring.size < MIN_RING_VERTICES * 2) return // 退化环（2 点残环）/点要素：不参与边界判定
            // MBR 与容差矩形相交才可能是近邻（粗筛）
            val m = mbrs.getOrNull(i) ?: return
            if (m[2] < minLon || m[0] > maxLon || m[3] < minLat || m[1] > maxLat) return
            // 米平面局部坐标（tap 为原点）
            val n = ring.size / 2
            val xs = FloatArray(n)
            val ys = FloatArray(n)
            for (p in 0 until n) {
                xs[p] = ((ring[2 * p] - lonF) * METERS_PER_DEGREE_LAT * cosLat).toFloat()
                ys[p] = ((ring[2 * p + 1] - latF) * METERS_PER_DEGREE_LAT).toFloat()
            }
            // 零面积退化环跳过（鞋带公式，单位 ㎡）
            var twiceArea = 0.0
            var j = n - 1
            for (k in 0 until n) {
                twiceArea += xs[j].toDouble() * ys[k] - xs[k].toDouble() * ys[j]
                j = k
            }
            if (kotlin.math.abs(twiceArea) < 2e-6) return // |A|<1e-6 ㎡
            // 逐段点-线段距离（米）
            var minSq = Double.POSITIVE_INFINITY
            j = n - 1
            for (k in 0 until n) {
                val ax = xs[j]; val ay = ys[j]
                val bx = xs[k]; val by = ys[k]
                val dx = bx - ax; val dy = by - ay
                var segSq = Double.POSITIVE_INFINITY
                if (dx != 0f || dy != 0f) {
                    val t = ((0f - ax) * dx + (0f - ay) * dy) / (dx * dx + dy * dy)
                    val tc = t.coerceIn(0f, 1f)
                    val px = ax + tc * dx
                    val py = ay + tc * dy
                    segSq = (px * px + py * py).toDouble()
                } else {
                    segSq = (ax * ax + ay * ay).toDouble()
                }
                if (segSq < minSq) minSq = segSq
                j = k
            }
            when {
                minSq < bestDistSq -> {
                    secondDistSq = bestDistSq
                    bestDistSq = minSq
                    bestIdx = i
                }
                minSq < secondDistSq -> secondDistSq = minSq
            }
        }
        if (c0 <= c1 && r0 <= r1) {
            for (r in r0..r1) {
                val base = r * g.cols
                for (c in c0..c1) {
                    val cell = g.cells[base + c] ?: continue
                    for (i in cell) consider(i)
                }
            }
        }
        for (i in g.overflow) consider(i)
        if (bestIdx < 0 || bestDistSq > toleranceMeters * toleranceMeters) return null
        // 唯一性检查（防密集窄条误选）：最近者须「显著胜出」——
        // nearest×2 ≤ second 才命中；并列/接近（如窄条间隙两侧等距）→ 不命中。
        // 批复原文「最近×0.5 < 次近」在 second≥nearest 恒成立时数学上恒真、
        // 起不到防误选作用，按其目的（防密集误选）实现为 nearest×2 ≤ second，
        // 已在回报中说明，如需放宽口径改此一处。
        if (secondDistSq != Double.POSITIVE_INFINITY && bestDistSq * 4.0 > secondDistSq) {
            return null
        }
        return bestIdx
    }

    /** FloatArray [lon,lat,...] 环上的射线法（与 PointInPolygon 同语义）。 */
    private fun pipFloat(ring: FloatArray, latitude: Double, longitude: Double): Boolean {
        if (ring.size < 6) return false
        var inside = false
        var j = ring.size - 2
        for (i in ring.indices step 2) {
            val xi = ring[i].toDouble()
            val yi = ring[i + 1].toDouble()
            val xj = ring[j].toDouble()
            val yj = ring[j + 1].toDouble()
            val crosses = (yi > latitude) != (yj > latitude)
            if (crosses) {
                val xAtLat = (xj - xi) * (latitude - yi) / (yj - yi) + xi
                if (longitude < xAtLat) inside = !inside
            }
            j = i
        }
        return inside
    }

    internal fun finalizeBbox() {
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (m in mbrs) {
            if (m == null) continue
            if (m[0] < minX) minX = m[0]
            if (m[1] < minY) minY = m[1]
            if (m[2] > maxX) maxX = m[2]
            if (m[3] > maxY) maxY = m[3]
        }
        bbox = if (minX.isInfinite()) floatArrayOf() else floatArrayOf(minX, minY, maxX, maxY)
    }

    /** 简化外环（渲染 / 兜底判定用）；无可渲染几何返回 null。 */
    fun simplifiedRing(i: Int): List<GeoCoordinate>? {
        val r = rings.getOrNull(i) ?: return null
        if (r.size < 6) return null
        return buildList(r.size / 2) {
            for (p in r.indices step 2) add(GeoCoordinate(r[p + 1].toDouble(), r[p].toDouble()))
        }
    }

    /**
     * 简化外环原始 FloatArray（2i=lon, 2i+1=lat，零拷贝只读）。
     * v0.2 R1 性能修复：渲染热路径（每帧 × 每可见要素）禁止走
     * [simplifiedRing]——那会每帧重建 List + 每顶点一个对象，
     * 密集视图下每帧数万次分配引发 GC 风暴（实测点选被拖到 300ms+）。
     */
    fun ringArray(i: Int): FloatArray? = rings.getOrNull(i)

    fun mbr(i: Int): FloatArray? = mbrs.getOrNull(i)

    /** 视口遍历去重戳（draw 专用：仅 UI 线程调用，跨帧递增即可免清零）。 */
    private var viewportStamp = IntArray(0)
    private var viewportGeneration = 0

    /**
     * 视口渲染遍历（v0.2 R1 性能）：对 MBR 与矩形相交的每个要素回调一次。
     * 走 [grid] 网格索引（行优先格序 + 溢出表），遍历次数 = 视口格内要素数，
     * 替代每帧全量扫 18.6 万 MBR（RenderThread 实测因此 32% CPU + 掉帧）。
     * 零分配：去重用内部代数戳数组（相邻格共享边界要素只回调一次）。
     * 仅 UI 线程（draw）调用；回调内不得再进本 store 的其他视口遍历。
     */
    fun forEachMbrIntersecting(
        minLon: Float, minLat: Float, maxLon: Float, maxLat: Float,
        action: (Int) -> Unit,
    ) {
        val g = grid
        if (g.cols == 0) return
        if (viewportStamp.size < featureCount) {
            viewportStamp = IntArray(featureCount)
        }
        viewportGeneration += 1
        val gen = viewportGeneration
        val c0 = gridCol(minLon, g.minX, g.cellW, g.cols)
        val c1 = gridCol(maxLon, g.minX, g.cellW, g.cols)
        val r0 = gridRow(minLat, g.minY, g.cellH, g.rows)
        val r1 = gridRow(maxLat, g.minY, g.cellH, g.rows)
        fun visit(i: Int) {
            val m = mbrs.getOrNull(i) ?: return
            if (m[2] < minLon || m[0] > maxLon || m[3] < minLat || m[1] > maxLat) return
            if (viewportStamp[i] == gen) return
            viewportStamp[i] = gen
            action(i)
        }
        for (r in r0..r1) {
            val base = r * g.cols
            for (c in c0..c1) {
                val cell = g.cells[base + c] ?: continue
                for (i in cell) visit(i)
            }
        }
        for (i in g.overflow) visit(i)
    }

    /**
     * 原始外环（PointInPolygon / 归档判定硬约束用）：按记录偏移现场读
     * .shp 原记录、解析首环、经 prj 变换到 4326。来源不可读时返回 null，
     * 调用方回退 [simplifiedRing]。
     */
    fun originalRing(i: Int): List<GeoCoordinate>? {
        val path = shpPath ?: return null
        return runCatching {
            RandomAccessFile(path, "r").use { raf -> readOriginalRing(raf, i) }
        }.getOrNull()
    }

    /** 在已打开的 .shp 上读取第 i 要素原始首环（4326）；供 [hitTest] 复用连接。 */
    private fun readOriginalRing(raf: RandomAccessFile, i: Int): List<GeoCoordinate>? {
        val raw = readRawFirstRing(raf, i) ?: return null
        val transformer = this.transformer
        return raw.map { (x, y) ->
            val (lon, lat) = transformer?.toWgs84(x, y) ?: (x to y)
            GeoCoordinate(lat, lon)
        }
    }

    /**
     * 原始首环（源坐标，**不经 prj 变换**）：点选平面 PIP 专用热路径。
     * 逐顶点变换是 ART 上点选延迟的大头（v0.2 R1 性能修复），判定改走
     * [pipRaw]；需要 4326 环的调用方走 [readOriginalRing]。
     */
    private fun readRawFirstRing(raf: RandomAccessFile, i: Int): List<Pair<Double, Double>>? {
        raf.seek(recordOffsets[i].toLong() + 8L) // 跳过 8 字节记录头
        val content = ByteArray(recordContentLens[i])
        raf.readFully(content)
        return parseFirstRing(content)
    }

    /** 源平面坐标 (x=easting, y=northing) 环上的射线法（Double 精度）。 */
    private fun pipRaw(ring: List<Pair<Double, Double>>, px: Double, py: Double): Boolean {
        if (ring.size < MIN_RING_VERTICES) return false
        var inside = false
        var j = ring.size - 1
        for (i in ring.indices) {
            val (xi, yi) = ring[i]
            val (xj, yj) = ring[j]
            val crosses = (yi > py) != (yj > py)
            if (crosses) {
                val xAtY = (xj - xi) * (py - yi) / (yj - yi) + xi
                if (px < xAtY) inside = !inside
            }
            j = i
        }
        return inside
    }

    /**
     * 原记录内容 → 首环投影坐标对列表（与导入解析同一套二进制布局）。
     *
     * ⚠️ r30 修复：长度守卫必须在类型分支**内部**判断。此前是函数入口统一
     * `if (content.size < 44) return null`，而 Point 记录内容只有 20 字节
     * （shapeType 4 + X 8 + Y 8）→ **点要素永远走不到下面的 Point 分支**这个
     * 判断永远拿不到原始环；连带状态栏量测恒空（「量测中…」）、坐标恒空，
     * 几何类型还停在 UNKNOWN → 套了面模板（面积/周长/更多）。
     */
    private fun parseFirstRing(content: ByteArray): List<Pair<Double, Double>>? {
        if (content.size < 4) return null
        val shapeType = leInt(content, 0)
        when (shapeType) {
            1, 11, 21 -> { // Point：内容固定 20 字节
                if (content.size < 20) return null
                return listOf(leDouble(content, 4) to leDouble(content, 12))
            }
            3, 13, 23, 5, 15, 25 -> { // PolyLine / Polygon：parts+points
                if (content.size < 44) return null
                val numParts = leInt(content, 36)
                val numPoints = leInt(content, 40)
                if (numParts <= 0 || numPoints <= 0) return null
                val partsStart = 44
                val pointsStart = partsStart + numParts * 4
                val partStart = leInt(content, partsStart)
                val partEnd = if (numParts > 1) leInt(content, partsStart + 4) else numPoints
                val out = ArrayList<Pair<Double, Double>>(partEnd - partStart)
                for (p in partStart until minOf(partEnd, numPoints)) {
                    val base = pointsStart + p * 16
                    if (base + 16 > content.size) break
                    out.add(leDouble(content, base) to leDouble(content, base + 8))
                }
                return out.ifEmpty { null }
            }
            else -> return null
        }
    }

    private fun leInt(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)

    private fun leDouble(b: ByteArray, off: Int): Double {
        var v = 0L
        for (i in 7 downTo 0) v = (v shl 8) or (b[off + i].toLong() and 0xFF)
        return Double.fromBits(v)
    }
}
