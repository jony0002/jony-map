package com.example.xiaofucamera.core.index

import com.example.xiaofucamera.core.geo.TapDistance
import com.example.xiaofucamera.core.geom.FeatureBbox
import com.example.xiaofucamera.core.geom.JtsPointInPolygon
import com.example.xiaofucamera.data.parser.VectorImportParser
import com.example.xiaofucamera.data.parser.VectorImportResult
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.MapFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume
import org.junit.Test
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import kotlin.math.max
import kotlin.random.Random

/**
 * 网格 vs STRtree 的 **JVM 预赛**（r56b 夜，方案 §4.2）。
 *
 * ## 这个测试为什么默认 skip
 *
 * 它要读 99.8MB / 240 万顶点的真数据集，跑几十秒、占几百 MB 堆。放进常规
 * `testDebugUnitTest` 只会拖慢每次回归，所以用 `-Dr56.benchKml=<路径>` 显式启用：
 *
 * ```
 * ./gradlew --offline -Pkotlin.compiler.execution.strategy=in-process \
 *   -Dorg.gradle.jvmargs="-Xmx2048m -Dfile.encoding=GBK \
 *   -Dr56.benchKml=D:/work/tem/r56_bench/data/r56_10k.kml \
 *   -Dr56.benchOut=D:/work/tem/r56_index_ab" \
 *   :app:testDebugUnitTest --tests "*IndexAbBenchTest"
 * ```
 *
 * ## 三组数字，口径写死（不许事后改）
 *
 * 1. **索引查询**：1000 个固定种子随机点，只算 `forEachCandidate` 的耗时与候选数；
 * 2. **端到端（索引 + 精确判定）**：同一批点，索引取候选后跑**与 `SpotHitTester`
 *    完全相同的判据**（面：bbox → 射线法；点/线：`TapDistance` 容差），
 *    对照组是"现状 r55d 的全量扫描"（不建索引，逐个要素判）。这才是决策规则
 *    里"点选端到端 P95"在 JVM 上的代理值；
 * 3. **16 格阈值扫描**：`targetPerCell × maxCellsPerFeature` 共 25 组，看
 *    超限表规模、登记数、候选均值怎么变 —— 先确认"参数在这个数据分布上敏不敏感"，
 *    再谈选型，避免把参数问题当成选型问题。
 *
 * ## 这不是终判
 *
 * JVM（桌面 x86 + JIT）比手机快一到两个数量级，绝对毫秒数**不能**当验收值。
 * 这里只回答相对问题：谁快、候选谁少、内存谁省。点选端到端 P95 的终判
 * 仍以 r56c 的真机数字为准。
 */
class IndexAbBenchTest {

    private val kmlPath: String = System.getProperty("r56.benchKml").orEmpty()
    private val outDir: String = System.getProperty("r56.benchOut").orEmpty()

    private val rows = ArrayList<String>()

    private fun log(line: String) {
        println("AB| $line")
        rows.add(line)
    }

    @Test
    fun ab() {
        Assume.assumeTrue("未指定 -Dr56.benchKml，跳过 JVM 预赛", kmlPath.isNotBlank())
        val file = File(kmlPath)
        Assume.assumeTrue("数据集不存在：$kmlPath", file.isFile)

        // ---------- 0. 解析 ----------
        val parseStart = System.nanoTime()
        val features = parse(file)
        val parseMs = (System.nanoTime() - parseStart) / 1_000_000
        val verts = features.sumOf { it.coordinates.size }
        log("dataset=${file.name} bytes=${file.length()} features=${features.size} verts=$verts parse=${parseMs}ms")

        val bbox = overallBbox(features)
        log(
            "bbox=[%.6f,%.6f,%.6f,%.6f] 跨度=%.1fkm×%.1fkm".format(
                Locale.US, bbox[0], bbox[1], bbox[2], bbox[3],
                (bbox[2] - bbox[0]) * 111.32 * 0.87, (bbox[3] - bbox[1]) * 110.54,
            )
        )
        val byType = features.groupingBy { it.type }.eachCount()
        log("types=$byType")

        // ---------- 1. 正确性（真数据上两个索引都必须与暴力法一致）----------
        val rnd = Random(20261203)
        val probes = List(1000) { randomPointIn(bbox, rnd) }
        val bruteSets = probes.map { bruteCandidates(features, it[0], it[1], 0.0) }
        val grid0 = GridSpatialIndex()
        val tree0 = StrTreeSpatialIndex()
        grid0.build(features)
        tree0.build(features)
        probes.take(120).forEachIndexed { i, (lat, lon) ->
            assertEquals("grid 与暴力法不一致 @#$i ($lat,$lon)", bruteSets[i], collect(grid0, lat, lon, 0.0))
            assertEquals("strtree 与暴力法不一致 @#$i ($lat,$lon)", bruteSets[i], collect(tree0, lat, lon, 0.0))
        }
        log("correctness=OK probes=120 (grid & strtree == brute force)")

        // ---------- 2. 构建耗时 / 结构 / 内存 ----------
        val gridBuild = medianBuild { GridSpatialIndex().also { g -> g.build(features) } }
        val treeBuild = medianBuild { StrTreeSpatialIndex().also { t -> t.build(features) } }
        val grid = GridSpatialIndex().also { it.build(features) }
        val tree = StrTreeSpatialIndex().also { it.build(features) }
        log("build_ms grid=${gridBuild}ms strtree=${treeBuild}ms  (3 次中位，含预热)")
        log(
            "structure grid: cells=${grid.cellCount} overflow=${grid.overflowCount}" +
                " registrations=${grid.registrationCount} (avg %.2f 格/要素)".format(
                    Locale.US, grid.registrationCount.toDouble() / max(1, grid.size)
                )
        )
        log(
            "memory grid=%.2fMB strtree=%.2fMB (结构估算)".format(
                Locale.US, grid.memoryBytes / 1048576.0, tree.memoryBytes / 1048576.0
            )
        )

        // ---------- 3. 索引查询（只算索引）----------
        val gridQuery = queryStats(grid, probes)
        val treeQuery = queryStats(tree, probes)
        log("query-only grid:    ${gridQuery.render()}")
        log("query-only strtree: ${treeQuery.render()}")

        // ---------- 4. 端到端（索引 + 精确判定）----------
        val bruteE2e = e2eStats(features, null, probes, 24.0)
        val gridE2e = e2eStats(features, grid, probes, 24.0)
        val treeE2e = e2eStats(features, tree, probes, 24.0)
        log("e2e brute(r55d 全量): ${bruteE2e.render()}")
        log("e2e grid:             ${gridE2e.render()}")
        log("e2e strtree:          ${treeE2e.render()}")

        // ---------- 5. 三个专项点 ----------
        val dense = densestPoint(features, bbox)
        val empty = emptiestPoint(features, bbox, rnd)
        val giantIdx = features.indices.maxByOrNull { features[it].coordinates.size } ?: -1
        val giant = if (giantIdx >= 0) {
            features[giantIdx].bbox()?.let { doubleArrayOf((it[1] + it[3]) / 2, (it[0] + it[2]) / 2) }
        } else null
        log(
            "special dense=(${dense[0].f3()},${dense[1].f3()}) empty=(${empty[0].f3()},${empty[1].f3()})" +
                " giant=idx=$giantIdx verts=${if (giantIdx >= 0) features[giantIdx].coordinates.size else 0}"
        )
        for ((label, pt) in listOf("dense" to dense, "empty" to empty, "giant" to giant)) {
            val p = pt ?: continue
            val bruteT = medianE2e(features, null, p[0], p[1])
            val gridT = medianE2e(features, grid, p[0], p[1])
            val treeT = medianE2e(features, tree, p[0], p[1])
            log(
                "special $label: brute=%.1fus grid=%.1fus strtree=%.1fus cand=%d".format(
                    Locale.US, bruteT.first, gridT.first, treeT.first, gridT.second
                )
            )
        }

        // ---------- 6. 16 格阈值扫描 ----------
        log("--- sweep A: 本数据集（10k × 200m 小班）---")
        val sweepA = sweep(features, probes)
        log("--- sweep B: 10k + 500 个 5km 大面（阈值探针，不参与主 A/B）---")
        val mixed = features + syntheticLarge(features)
        val sweepB = sweep(mixed, probes)
        log("mixed 大面跨格数（target=6 时）:")
        for (maxCells in intArrayOf(4, 8, 16, 32, 64)) {
            val g = GridSpatialIndex(targetPerCell = 6, maxCellsPerFeature = maxCells)
            g.build(mixed)
            log("  maxCells=$maxCells overflow=${g.overflowCount} registrations=${g.registrationCount}")
        }

        // ---------- 7. 落盘 ----------
        writeCsv(features, gridBuild, treeBuild, gridQuery, treeQuery, bruteE2e, gridE2e, treeE2e, sweepA, sweepB)
    }

    private fun Double.f3(): String = "%.3f".format(Locale.US, this)

    // ---------------- 数据结构 ----------------

    private data class QueryStats(
        val p50Us: Long,
        val p95Us: Long,
        val maxUs: Long,
        val meanCandidates: Double,
        val p95Candidates: Int,
        val maxCandidates: Int,
    ) {
        fun render(): String = "p50=${p50Us}us p95=${p95Us}us max=${maxUs}us " +
            "candMean=%.2f candP95=%d candMax=%d".format(
                Locale.US, meanCandidates, p95Candidates, maxCandidates
            )
    }

    private data class E2eStats(
        val p50Us: Long,
        val p95Us: Long,
        val maxUs: Long,
        val meanHits: Double,
    ) {
        fun render(): String = "p50=${p50Us}us p95=${p95Us}us max=${maxUs}us hitsMean=%.2f"
            .format(Locale.US, meanHits)
    }

    // ---------------- 解析与几何 ----------------

    private fun parse(file: File): List<MapFeature> {
        BufferedInputStream(FileInputStream(file), 1 shl 16).use { input ->
            val result = VectorImportParser.parse(file.name, input)
            require(result is VectorImportResult.Features) { "解析结果不是要素图层：$result" }
            return result.features
        }
    }

    private fun overallBbox(features: List<MapFeature>): DoubleArray {
        var minLon = Double.MAX_VALUE
        var minLat = Double.MAX_VALUE
        var maxLon = -Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        for (f in features) {
            val b = f.bbox() ?: continue
            if (b[0] < minLon) minLon = b[0]
            if (b[1] < minLat) minLat = b[1]
            if (b[2] > maxLon) maxLon = b[2]
            if (b[3] > maxLat) maxLat = b[3]
        }
        return doubleArrayOf(minLon, minLat, maxLon, maxLat)
    }

    private fun randomPointIn(bbox: DoubleArray, rnd: Random): DoubleArray = doubleArrayOf(
        bbox[1] + rnd.nextDouble() * (bbox[3] - bbox[1]),
        bbox[0] + rnd.nextDouble() * (bbox[2] - bbox[0]),
    )

    private fun bruteCandidates(
        features: List<MapFeature>,
        lat: Double,
        lon: Double,
        tol: Double,
    ): Set<Int> {
        val rect = QueryRect.of(lat, lon, tol)
        val out = HashSet<Int>()
        features.forEachIndexed { i, f ->
            val b = f.bbox() ?: return@forEachIndexed
            if (QueryRect.intersects(b, rect)) out.add(i)
        }
        return out
    }

    private fun collect(index: SpatialIndex, lat: Double, lon: Double, tol: Double): Set<Int> {
        val out = HashSet<Int>()
        index.forEachCandidate(lat, lon, tol) { out.add(it) }
        return out
    }

    /**
     * 与 `SpotHitTester.distanceToFeature` 同判据的精确命中（不含 ID 字段判定）：
     * 面走 bbox + 射线法，点/线走 `TapDistance` 容差。返回命中数。
     *
     * 这里**刻意复制**而不是调用 SpotHitTester：那个函数要 `MapLayer` 与 ID 字段
     * 语义（会打日志、会因 ID 为空丢弃候选），把它拖进预赛会让"几何成本"与
     * "业务判定"混在一起。复制的那 20 行必须与 SpotHitTester 保持同判据 —— 见
     * `SpotHitTester` 里 r55d 的 bbox 预筛注释。
     */
    private fun exactHits(features: List<MapFeature>, candidate: Int, lat: Double, lon: Double, tol: Double): Boolean {
        val f = features[candidate]
        return when (f.type) {
            FeatureType.POLYGON -> {
                if (f.coordinates.size < 3) false
                else FeatureBbox.contains(f.bbox() ?: return false, lat, lon) &&
                    JtsPointInPolygon.isInside(f.coordinates, lat, lon)
            }

            FeatureType.POINT -> {
                val p = f.coordinates.firstOrNull() ?: return false
                TapDistance.withinTolerance(
                    TapDistance.pointToPointMeters(lat, lon, p.latitude, p.longitude), tol
                )
            }

            FeatureType.LINE -> {
                if (f.coordinates.size < 2) false
                else TapDistance.withinTolerance(TapDistance.pointToLineMeters(lat, lon, f.coordinates), tol)
            }

            else -> false
        }
    }

    private fun e2eOnce(
        features: List<MapFeature>,
        index: SpatialIndex?,
        lat: Double,
        lon: Double,
        tol: Double,
    ): Pair<Long, Int> {
        var hits = 0
        val t0 = System.nanoTime()
        if (index == null) {
            for (i in features.indices) if (exactHits(features, i, lat, lon, tol)) hits++
        } else {
            index.forEachCandidate(lat, lon, tol) { i ->
                if (exactHits(features, i, lat, lon, tol)) hits++
            }
        }
        return (System.nanoTime() - t0) to hits
    }

    private fun e2eStats(
        features: List<MapFeature>,
        index: SpatialIndex?,
        probes: List<DoubleArray>,
        tol: Double,
    ): E2eStats {
        // 预热（含 JIT）：前 100 个点跑两遍
        repeat(2) { probes.take(100).forEach { e2eOnce(features, index, it[0], it[1], tol) } }
        val times = LongArray(probes.size)
        var hits = 0
        for (i in probes.indices) {
            val (t, h) = e2eOnce(features, index, probes[i][0], probes[i][1], tol)
            times[i] = t
            hits += h
        }
        times.sort()
        return E2eStats(
            p50Us = times[times.size / 2] / 1000,
            p95Us = times[(times.size * 95 / 100).coerceAtMost(times.size - 1)] / 1000,
            maxUs = times.last() / 1000,
            meanHits = hits.toDouble() / probes.size,
        )
    }

    /** 单点端到端耗时（50 次取中位）+ 候选数，用于三个专项点（单次测量噪声太大）。 */
    private fun medianE2e(features: List<MapFeature>, index: SpatialIndex?, lat: Double, lon: Double): Pair<Double, Int> {
        var cand = 0
        if (index != null) index.forEachCandidate(lat, lon, 24.0) { cand++ }
        repeat(20) { e2eOnce(features, index, lat, lon, 24.0) }
        val times = LongArray(50) { e2eOnce(features, index, lat, lon, 24.0).first }
        times.sort()
        return times[25] / 1000.0 to cand
    }

    /** 密集区：把 bbox 切 40×40，取要素数最多的格中心。 */
    private fun densestPoint(features: List<MapFeature>, bbox: DoubleArray): DoubleArray {
        val n = 40
        val counts = IntArray(n * n)
        for (f in features) {
            val b = f.bbox() ?: continue
            val cx = (((b[0] + b[2]) / 2 - bbox[0]) / (bbox[2] - bbox[0]) * n).toInt().coerceIn(0, n - 1)
            val cy = (((b[1] + b[3]) / 2 - bbox[1]) / (bbox[3] - bbox[1]) * n).toInt().coerceIn(0, n - 1)
            counts[cy * n + cx]++
        }
        val best = counts.indices.maxByOrNull { counts[it] } ?: 0
        return doubleArrayOf(
            bbox[1] + (best / n + 0.5) / n * (bbox[3] - bbox[1]),
            bbox[0] + (best % n + 0.5) / n * (bbox[2] - bbox[0]),
        )
    }

    /** 空旷区：bbox 内随机找第一个"零候选"的点（找不到就退回中心，如实记）。 */
    private fun emptiestPoint(features: List<MapFeature>, bbox: DoubleArray, rnd: Random): DoubleArray {
        repeat(2000) {
            val p = randomPointIn(bbox, rnd)
            if (bruteCandidates(features, p[0], p[1], 0.0).isEmpty()) return p
        }
        return doubleArrayOf((bbox[1] + bbox[3]) / 2, (bbox[0] + bbox[2]) / 2)
    }

    /**
     * 500 个 **5km** 大面：每 20 个要素取一个，把环绕自身中心放大 25 倍（200m → 5km）。
     *
     * 为什么是 5km 而不是"覆盖半个 bbox"：真实 cun 图斑就是县级/村级面（平均 5km 宽），
     * 而 targetPerCell=6 时格子约 1.7km —— 5km 面恰好跨 3×3 = 9 格。
     * 9 这个数字正好卡在阈值的判别区间里：
     *   maxCells=4  → 全部进超限表（500 个）
     *   maxCells=8  → 仍全部进超限表（9 > 8）
     *   maxCells=16 → 全部正常登记（9 ≤ 16）
     * 于是"16 格阈值是否合理"才有一个能被数字回答的对照，而不是拍脑袋。
     *
     * 若造"覆盖 2/3 个 bbox"的巨面，跨格数会到几百，4/8/16/32/64 全部超限 ——
     * 那只能证明"巨面无解"，证明不了阈值取多少合适。
     */
    private fun syntheticLarge(features: List<MapFeature>): List<MapFeature> {
        val scale = 25.0 // 200m → 5km
        return features.filterIndexed { i, f -> i % 20 == 0 && f.type == FeatureType.POLYGON }
            .mapIndexed { k, f ->
                val cx = f.coordinates.sumOf { it.longitude } / f.coordinates.size
                val cy = f.coordinates.sumOf { it.latitude } / f.coordinates.size
                MapFeature(
                    name = "large_probe_$k",
                    type = FeatureType.POLYGON,
                    coordinates = f.coordinates.map {
                        GeoCoordinate(cy + (it.latitude - cy) * scale, cx + (it.longitude - cx) * scale)
                    },
                )
            }
    }

    // ---------------- 计时 ----------------

    private fun medianBuild(build: () -> SpatialIndex): Long {
        build() // 预热（类加载 + JIT）
        val times = LongArray(3)
        for (i in 0 until 3) {
            val t0 = System.nanoTime()
            build()
            times[i] = (System.nanoTime() - t0) / 1_000_000
        }
        times.sort()
        return times[1]
    }

    private fun queryStats(index: SpatialIndex, probes: List<DoubleArray>): QueryStats {
        repeat(200) { i ->
            val p = probes[i % probes.size]
            var sink = 0
            index.forEachCandidate(p[0], p[1], 0.0) { sink += it }
            if (sink == Int.MIN_VALUE) println("warmup")
        }
        val times = LongArray(probes.size)
        val cands = IntArray(probes.size)
        for (i in probes.indices) {
            val p = probes[i]
            var n = 0
            val t0 = System.nanoTime()
            index.forEachCandidate(p[0], p[1], 0.0) { n++ }
            times[i] = System.nanoTime() - t0
            cands[i] = n
        }
        times.sort()
        cands.sort()
        return QueryStats(
            p50Us = times[times.size / 2] / 1000,
            p95Us = times[(times.size * 95 / 100).coerceAtMost(times.size - 1)] / 1000,
            maxUs = times.last() / 1000,
            meanCandidates = cands.sum().toDouble() / cands.size,
            p95Candidates = cands[(cands.size * 95 / 100).coerceAtMost(cands.size - 1)],
            maxCandidates = cands.last(),
        )
    }

    /** 25 组参数扫描：返回每行 `[target, maxCells, buildMs, overflow, registrations, candMean, p95Us]`。 */
    private fun sweep(features: List<MapFeature>, probes: List<DoubleArray>): List<DoubleArray> {
        val out = ArrayList<DoubleArray>()
        for (target in intArrayOf(2, 4, 6, 10, 20)) {
            for (maxCells in intArrayOf(4, 8, 16, 32, 64)) {
                val g = GridSpatialIndex(targetPerCell = target, maxCellsPerFeature = maxCells)
                val buildMs = medianBuild { g.also { it.build(features) } }
                val st = queryStats(g, probes)
                out.add(
                    doubleArrayOf(
                        target.toDouble(), maxCells.toDouble(), buildMs.toDouble(),
                        g.overflowCount.toDouble(), g.registrationCount.toDouble(),
                        st.meanCandidates, st.p95Us.toDouble(),
                    )
                )
                log(
                    "sweep target=%2d maxCells=%2d build=%3dms overflow=%5d registrations=%6d candMean=%6.2f p95=%5dus"
                        .format(
                            Locale.US, target, maxCells, buildMs, g.overflowCount,
                            g.registrationCount, st.meanCandidates, st.p95Us
                        )
                )
            }
        }
        return out
    }

    // ---------------- 输出 ----------------

    private fun writeCsv(
        features: List<MapFeature>,
        gridBuild: Long,
        treeBuild: Long,
        gridQuery: QueryStats,
        treeQuery: QueryStats,
        bruteE2e: E2eStats,
        gridE2e: E2eStats,
        treeE2e: E2eStats,
        sweepA: List<DoubleArray>,
        sweepB: List<DoubleArray>,
    ) {
        if (outDir.isBlank()) return
        val dir = File(outDir).apply { mkdirs() }
        File(dir, "index_ab_summary.csv").writeText(
            buildString {
                appendLine("impl,build_ms,query_p50_us,query_p95_us,cand_mean,e2e_p50_us,e2e_p95_us,e2e_max_us")
                appendLine("brute(r55d),0,,,,${bruteE2e.p50Us},${bruteE2e.p95Us},${bruteE2e.maxUs}")
                appendLine(
                    "grid,$gridBuild,${gridQuery.p50Us},${gridQuery.p95Us},${gridQuery.meanCandidates}," +
                        "${gridE2e.p50Us},${gridE2e.p95Us},${gridE2e.maxUs}"
                )
                appendLine(
                    "strtree,$treeBuild,${treeQuery.p50Us},${treeQuery.p95Us},${treeQuery.meanCandidates}," +
                        "${treeE2e.p50Us},${treeE2e.p95Us},${treeE2e.maxUs}"
                )
            }
        )
        writeSweep(File(dir, "grid_sweep_small.csv"), sweepA)
        writeSweep(File(dir, "grid_sweep_mixed.csv"), sweepB)
        File(dir, "ab_log.txt").writeText(rows.joinToString("\n"))
        log("csv written to ${dir.absolutePath} (features=${features.size})")
    }

    private fun writeSweep(file: File, rows: List<DoubleArray>) {
        file.writeText(
            buildString {
                appendLine("target_per_cell,max_cells_per_feature,build_ms,overflow,registrations,cand_mean,p95_us")
                rows.forEach { r ->
                    appendLine(
                        r.joinToString(",") { v ->
                            if (v == v.toLong().toDouble()) v.toLong().toString()
                            else "%.4f".format(Locale.US, v)
                        }
                    )
                }
            }
        )
    }
}
