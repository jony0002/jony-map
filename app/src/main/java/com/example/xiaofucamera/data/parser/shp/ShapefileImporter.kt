package com.example.xiaofucamera.data.parser.shp

import com.example.xiaofucamera.core.SpotIdSanitizer
import com.example.xiaofucamera.core.geo.DouglasPeucker
import com.example.xiaofucamera.core.geo.PrjTransform
import com.example.xiaofucamera.data.parser.dbf.DbfFieldMeta
import com.example.xiaofucamera.data.parser.dbf.DbfReader
import com.example.xiaofucamera.data.parser.dbf.DbfSchema
import com.example.xiaofucamera.data.spot.SpotGeometryStore
import com.example.xiaofucamera.domain.model.VectorSpotLayer
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream

/**
 * SHP 直读编排器（v0.2）：shp + dbf + prj 三件套 → [VectorSpotLayer]。
 *
 * 大文件策略（验收基准 D:/data/test.shp = 307MB / 186,239 要素 / 1GB dbf）：
 * - 几何流式解析（单记录缓冲），导入期 DP 抽稀（投影米制，默认 1m），
 *   超内存预算自动加倍容差重来（≤4 次）；
 * - 属性**不整读**：DBF 只做「字段清单 → 唯一值数预览（有界）→ 选定字段
 *   逐要素取值」三次流扫，211 字段全镜像留给 spotpack 测试格式；
 * - prj 投影坐标经 [PrjTransform] 转 4326（GEOGCS 直通）。
 */
object ShapefileImporter {

    /** 默认导入抽稀容差（米，投影坐标系）。 */
    const val DEFAULT_TOLERANCE_M = 1.0

    /** 简化环总点数预算（2×Float=8B/点 → 8M 点 ≈ 64MB）。超出自动加容差重来。 */
    private const val POINT_BUDGET = 8_000_000

    class ShapefileException(reason: String) : Exception(reason)

    /**
     * 坐标系单位结论（r57a G5）。
     *
     * 此前只能靠 `PrjTransform.create().isPassthrough` 间接推断，UI/日志无法回答
     * "这个图层被转换过吗"，现场只能从抽稀结果反推（抽成 2 点 = 容差单位错了）。
     */
    enum class CrsUnits {
        /** 经纬度（GEOGCS 直通，含无 prj 但按度处理）→ 抽稀容差按"米 ÷ 每度米数"。 */
        DEGREE,

        /** 投影坐标（已转 WGS84）→ 抽稀容差直接用米。 */
        METER,

        /** 无 .prj 或无法识别 → 按原值直通，抽稀容差按度算（与 DEGREE 同路径）。 */
        UNKNOWN,
    }

    data class Probe(
        val featureCount: Int,
        val shapeType: Int,
        val bboxProjected: DoubleArray?, // minX,minY,maxX,maxY
        val prjWkt: String?,
        val dbfPath: File?,
        val shpPath: File,
        /** 同名 .cpg 编码声明文本（null = 无 cpg，编码走 LDID/降级链）。 */
        val cpgEncoding: String?,
        /** 坐标系单位结论（r57a G5；UNKNOWN = 无 prj 或无法识别）。 */
        val crsUnits: CrsUnits = CrsUnits.UNKNOWN,
        /**
         * DBF 字段布局（r57a G4：字段清单/下标/编码一次性算清，全 App 唯一来源）。
         * null = 无 .dbf（纯几何图层）。
         */
        val dbfSchema: DbfSchema? = null,
    ) {
        /** 字段清单（DBF 原序，字段名已按编码链解码）。 */
        val fields: List<DbfFieldMeta>
            get() = dbfSchema?.fields ?: emptyList()
    }

    /** 探测：校验三件套、读 shp/dbf 头与字段清单。dbf 缺失时仍可作纯几何图层（spotId 全空）。 */
    fun probe(shpFile: File): Probe {
        require(shpFile.exists()) { "SHP 文件不存在：${shpFile.absolutePath}" }
        val header = ByteArray(100)
        FileInputStream(shpFile).use { check(it.read(header) == 100) { "SHP 头不完整" } }
        val magic = ShpBytes.beInt(header, 0)
        if (magic != 9994) throw ShapefileException("不是合法的 .shp（magic=$magic）")
        val shapeType = ShpBytes.leInt(header, 32)
        val bbox = doubleArrayOf(
            ShpBytes.leDouble(header, 36), ShpBytes.leDouble(header, 44), ShpBytes.leDouble(header, 52), ShpBytes.leDouble(header, 60),
        )
        val prjFile = sibling(shpFile, "prj")
        val prjWkt = prjFile?.takeIf { it.exists() }?.readText()?.trim()
        val dbfPath = sibling(shpFile, "dbf")
        // v0.2.1 乱码修复：读同名 .cpg 编码声明（SAF/zip 拷贝链已带上该文件）
        val cpgText = sibling(shpFile, "cpg")?.takeIf { it.exists() }
            ?.runCatching { readText().trim() }?.getOrNull()?.takeIf { it.isNotBlank() }
        // r57a G4：字段清单/偏移/编码一次读成 schema——此前为「字段清单 + 字段下标」
        // 把同一个 .dbf 打开两三遍（DbfHeaderSafe 每次 open 一个 DbfReader）
        val dbfSchema = if (dbfPath != null && dbfPath.exists()) {
            DbfSchema.read(dbfPath, cpgText)
        } else null
        val featureCount = countFeatures(shpFile)
        // G5：坐标系结论一次算清，日志里直接可读（现场判"抽成 2 点"的根因不用再反推）
        val crsUnits = resolveCrsUnits(prjWkt)
        android.util.Log.i(
            "XC_Import",
            "SHP「${shpFile.name}」坐标系=" + when (crsUnits) {
                CrsUnits.DEGREE -> "经纬度（GEOGCS 直通，容差按度换算）"
                CrsUnits.METER -> "投影坐标（已转 WGS84，容差按米）"
                CrsUnits.UNKNOWN -> "未识别（无 .prj 或无法解析，按原值直通）"
            } + " 要素=$featureCount"
        )
        return Probe(
            featureCount, shapeType, bbox, prjWkt, dbfPath, shpFile, cpgText, crsUnits, dbfSchema
        )
    }

    // 原 scanUniqueCounts()（每字段唯一值数预览）已在质检 C6 删除：
    // 换 ID 字段的路径改为「只重扫 dbf」，不再需要唯一值统计。

    /**
     * 构建图层。@param idField 图斑 ID 字段（**不存在时降级**，见 [onIdFieldFallback]）；
     * dbf 缺失或 idField 为空串时所有要素 spotId=null（纯渲染图层）。
     * @param persistedEncoding 已持久化的 DBF 编码（重启恢复链路传入，免重判）。
     * @param onIdFieldFallback 传入的字段在 dbf 中不存在时的降级回调
     *   （原字段名, 实际改用字段）。**不抛错**——同名图层复用旧字段配置
     *   （如 t1500 点数据记了 NAME、面数据没有 NAME）此前会让整次导入硬失败，
     *   用户看到的只有「SHP 建层失败」，数据其实完好。降级到第一个字段
     *   （DBF 原序，通常即 OBJECTID/FID 类唯一值字段）可让图层立即可用。
     */
    fun build(
        shpFile: File,
        idField: String?,
        simplifyToleranceM: Double = DEFAULT_TOLERANCE_M,
        persistedEncoding: String? = null,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        onIdFieldFallback: ((requested: String, used: String) -> Unit)? = null,
    ): VectorSpotLayer {
        val probe = probe(shpFile)
        val prjWkt = probe.prjWkt
        // ⚠️ GEOGCS（CGCS2000/WGS84 经纬度）拿到的是「直通变换器」——坐标单位是度。
        // 这里统一降级为 null，让 parseGeometry 走「米 → 度」容差换算；否则 1m 容差
        // 会当成 1 度（≈111km）用在 DP 上，任何面都被压成 2 点后隐形。
        val transformer = prjWkt?.let {
            runCatching { PrjTransform.create(it) }
                .getOrElse { e ->
                    // 决策点 3（已批）：未知 .prj 仍**拒绝导入**（对齐林地通"不猜"），
                    // 但错误信息升级成"原因 + 支持范围 + 现场怎么解"，不再只丢一句
                    // "prj 解析失败"。导入入口是 Toast「SHP 读取失败：${'$'}{it.message}」。
                    throw ShapefileException(
                        "无法识别 .prj 坐标系（${e.message}）。" +
                            "本 App 只支持经纬度（GEOGCS）与 CGCS2000/Beijing54/Xian80 " +
                            "高斯-克吕格、WebMercator 投影；请在 ArcGIS/QGIS 中转换为 " +
                            "CGCS2000 地理坐标系后重新导入，或随 .shp 提供正确的 .prj 文件。"
                    )
                }
        }?.takeIf { !it.isPassthrough }
        var effectiveIdField = idField
        var idIdx = -1
        // r57a G4：字段下标从 probe 带出的 schema 取（此前每次 DbfHeaderSafe.fieldIndex
        // 都重开一遍 .dbf，一次导入最多开三遍同一个文件）
        val schema = probe.dbfSchema
        if (!idField.isNullOrBlank() && schema != null) {
            idIdx = schema.indexOf(idField)
            if (idIdx < 0) {
                // 修复项 1（v0.2.2/r22）：字段不存在 → 回退第一个字段，不再硬失败
                val fallback = schema.fields.firstOrNull()?.name
                if (fallback == null) {
                    // dbf 存在但字段清单为空（空表/头损坏）：退纯渲染层
                    effectiveIdField = null
                } else {
                    idIdx = schema.indexOf(fallback)
                    effectiveIdField = fallback.takeIf { idIdx >= 0 }
                    if (idIdx >= 0) onIdFieldFallback?.invoke(idField, fallback)
                }
            }
        }

        // 几何解析（超预算自动加容差重来，≤4 次）
        var tolerance = simplifyToleranceM
        var built: GeometryBuild? = null
        repeat(4) {
            built = parseGeometry(shpFile, probe.featureCount, transformer, tolerance, onProgress)
            if (built!!.totalPoints <= POINT_BUDGET) return@repeat
            tolerance *= 4
            built = null
        }
        val geo = built ?: throw ShapefileException("几何数据过大，即使最大抽稀仍超内存预算")

        // ID 字段逐要素取值（dbf 有效记录序号 = shp 要素序号）
        val spotIds = arrayOfNulls<String>(probe.featureCount)
        val rawIds = arrayOfNulls<String>(probe.featureCount)
        // v0.2.1 乱码修复：编码一次性解析——重启恢复传 persistedEncoding 直接用；
        // 新导入用「首记录探测」解析（scan 回调立即 false，单记录成本），持久化到图层
        var resolvedEncoding: String? = persistedEncoding
        if (probe.dbfPath != null && idIdx >= 0) {
            val reader = DbfReader.open({ FileInputStream(probe.dbfPath) }, probe.cpgEncoding)
            reader.scan(intArrayOf(idIdx)) { ordinal, values ->
                if (ordinal >= probe.featureCount) return@scan false
                val raw = values[0]?.trim()
                rawIds[ordinal] = raw
                spotIds[ordinal] = raw?.takeIf { it.isNotEmpty() }
                    ?.let { SpotIdSanitizer.sanitizeSpotId(it) }
                true
            }
            resolvedEncoding = reader.resolvedCharset?.name()
        } else if (probe.dbfPath != null && resolvedEncoding == null) {
            // 纯渲染层也要解析编码：属性页仍需读全字段
            runCatching {
                val reader = DbfReader.open({ FileInputStream(probe.dbfPath) }, probe.cpgEncoding)
                reader.scan(null) { _, _ -> false }
                reader.resolvedCharset?.name()
            }.getOrNull()?.let { resolvedEncoding = it }
        }

        val store = SpotGeometryStore(
            featureCount = probe.featureCount,
            rings = geo.rings,
            mbrs = geo.mbrs,
            centroids = geo.centroids,
            recordOffsets = geo.offsets,
            recordContentLens = geo.contentLens,
            shpPath = shpFile.absolutePath,
            prjWkt = prjWkt,
            shapeType = probe.shapeType,
        )
        store.finalizeBbox()
        return VectorSpotLayer(
            layerName = SpotIdSanitizer.sanitizeSegment(shpFile.nameWithoutExtension),
            sourceName = shpFile.name,
            idField = effectiveIdField ?: "",
            spotIds = spotIds,
            rawSpotIds = rawIds,
            store = store,
            dbfEncoding = resolvedEncoding,
        )
    }

    /**
     * 换 ID 字段重建（v0.2 R3：字段选择迁到图层管理后唯一的换字段通道）。
     *
     * 刻意**不重解析几何**：[SpotGeometryStore]（简化环/MBR/质心/记录偏移）
     * 原样复用（不可变对象，新旧图层共享安全），只重扫 dbf 取新字段逐要素值
     * ——186k/1GB 文件从「建层 4.5min」降到「单次 dbf 流扫」。dbf 缺失时抛
     * [ShapefileException]（纯几何层换不了字段）。
     */
    fun rebuildIdField(layer: VectorSpotLayer, idField: String): VectorSpotLayer {
        val shpFile = File(layer.store.shpPath ?: throw ShapefileException("图层无 .shp 来源"))
        val dbfPath = sibling(shpFile, "dbf")?.takeIf { it.exists() }
            ?: throw ShapefileException("未找到同名 .dbf，无法设置图斑字段")
        val n = layer.store.featureCount
        if (idField.isBlank()) {
            // 退回纯渲染层
            return VectorSpotLayer(
                layer.layerName, layer.sourceName, "", arrayOfNulls(n), arrayOfNulls(n),
                layer.store, layer.dbfEncoding,
            )
        }
        val cpgText = sibling(shpFile, "cpg")?.takeIf { it.exists() }
            ?.runCatching { readText().trim() }?.getOrNull()?.takeIf { it.isNotBlank() }
        // r57a G4：字段清单与下标同源（DbfSchema），错误信息里的「可用字段」也来自它
        val schema = DbfSchema.read(dbfPath, cpgText)
        val idIdx = schema.indexOf(idField)
        if (idIdx < 0) {
            // 修复项 2（v0.2.2/r22）：错误信息带可用字段，不再只说「不存在」
            val available = schema.fields.take(8).joinToString("、") { it.name }
            throw ShapefileException(
                "ID 字段「$idField」不存在于本图层" +
                    (if (available.isBlank()) "" else "（可用字段：$available…）")
            )
        }
        val spotIds = arrayOfNulls<String>(n)
        val rawIds = arrayOfNulls<String>(n)
        val reader = DbfReader.open({ FileInputStream(dbfPath) }, cpgText)
        reader.scan(intArrayOf(idIdx)) { ordinal, values ->
            if (ordinal >= n) return@scan false
            val raw = values[0]?.trim()
            rawIds[ordinal] = raw
            spotIds[ordinal] = raw?.takeIf { it.isNotEmpty() }
                ?.let { SpotIdSanitizer.sanitizeSpotId(it) }
            true
        }
        return VectorSpotLayer(
            layer.layerName, layer.sourceName, idField, spotIds, rawIds, layer.store,
            layer.dbfEncoding ?: reader.resolvedCharset?.name(),
        )
    }

    // ---- 内部：几何流式解析 ----

    private class GeometryBuild(
        val rings: List<FloatArray?>,
        val mbrs: List<FloatArray?>,
        val centroids: DoubleArray,
        val offsets: IntArray,
        val contentLens: IntArray,
        val totalPoints: Long,
    )

    private fun parseGeometry(
        shpFile: File,
        expected: Int,
        transformer: PrjTransform.Transformer?,
        toleranceM: Double,
        onProgress: (Int, Int) -> Unit,
    ): GeometryBuild {
        // 容差单位跟坐标单位走：投影坐标用米；经纬度（含 GEOGCS 直通）必须换算成度
        val tol = simplificationTolerance(transformer, toleranceM)
        val rings = ArrayList<FloatArray?>(expected)
        val mbrs = ArrayList<FloatArray?>(expected)
        val centroids = DoubleArray(expected * 2)
        val offsets = IntArray(expected)
        val contentLens = IntArray(expected)
        var totalPoints = 0L
        var droppedRings = 0
        var featuresWithHoles = 0
        var index = 0
        // r57a G1/G2：记录遍历（magic/记录头/长度/32MB 上限/截断）全部交给 ShpRecordReader，
        // 本函数只做「content → 投影 + 抽稀 → 紧凑环」。offsets 仍是**记录头起始偏移**
        // （SpotGeometryStore 读原始环时 seek(offset+8)），所以这里要减掉 8 字节记录头。
        FileInputStream(shpFile).use { raw ->
            val input = BufferedInputStream(raw, 128 * 1024)
            for (record in ShpRecordReader.records(input, shpFile.name)) {
                if (index >= expected) break
                if (record.index != index) {
                    // 只有在"单条记录被 32MB 上限跳过"时才会发生：此时要素下标与 dbf 记录号错位，
                    // 归档目录/属性都会指错。宁可当场报出来，也不静默错位。
                    android.util.Log.w(
                        "XC_Shp",
                        "${shpFile.name}：记录下标错位（期望 $index，实际 ${record.index}），" +
                            "前面有记录被跳过，要素下标与 dbf 可能不再一一对应"
                    )
                }
                offsets[index] = (record.offset - 8L).toInt()
                contentLens[index] = record.content.size
                val parsedRing = extractOuterRing(record.content, tol, transformer)
                val ring = parsedRing.ring
                if (parsedRing.droppedRings > 0) {
                    droppedRings += parsedRing.droppedRings
                    featuresWithHoles++
                }
                rings.add(ring)
                mbrs.add(ring?.let { mbrOf(it) })
                if (ring != null) {
                    var sx = 0.0
                    var sy = 0.0
                    val n = ring.size / 2
                    for (p in ring.indices step 2) {
                        sx += ring[p]; sy += ring[p + 1]
                    }
                    centroids[index * 2] = sx / n
                    centroids[index * 2 + 1] = sy / n
                    totalPoints += n
                }
                index++
                if (index % 2000 == 0) onProgress(index, expected)
            }
            onProgress(index, expected)
            // r57a 决策点 2：洞丢弃 + 计数，按图层汇总打一条（逐要素打会刷爆 logcat）
            if (droppedRings > 0) {
                android.util.Log.i(
                    "XC_Import",
                    "SHP「${shpFile.name}」丢弃 $droppedRings 个内环/附加环" +
                        "（$featuresWithHoles 个要素带洞）：按外环判定，洞内点位仍会判为命中该图斑"
                )
            }
            // 要素数与声明不符时按实际截断/补空
            val actual = index
            return GeometryBuild(
                rings = rings.take(actual),
                mbrs = mbrs.take(actual),
                centroids = centroids.copyOf(actual * 2),
                offsets = offsets.copyOf(actual),
                contentLens = contentLens.copyOf(actual),
                totalPoints = totalPoints,
            )
        }
    }

    /** 环解析结果：[ring] 为投影后紧凑环，[droppedRings] 为被丢弃的洞/附加环数。 */
    private class RingResult(val ring: FloatArray?, val droppedRings: Int = 0)

    /**
     * 记录内容 → 外环，抽稀 + 投影变换 → [lon,lat,...] FloatArray。
     *
     * r57a 决策点 2（已批）：Polygon 改走 [ShpPolygonRings]——按环序 + 有向面积判外环，
     * 洞**丢弃并计数**（与 KML 侧同口径）。此前是"取第一个环"，遇到洞在前或多外环的导出
     * 会把洞当成整个地块（面积偏小、洞里也命中），且静默发生。
     */
    private fun extractOuterRing(
        content: ByteArray,
        tol: Double,
        transformer: PrjTransform.Transformer?,
    ): RingResult {
        if (content.size < 8) return RingResult(null)
        val shapeType = ShpBytes.leInt(content, 0)
        return when (shapeType) {
            1, 11, 21 -> { // Point
                if (content.size < 20) return RingResult(null)
                val (lon, lat) = transformPoint(
                    ShpBytes.leDouble(content, 4), ShpBytes.leDouble(content, 12), transformer
                )
                RingResult(floatArrayOf(lon.toFloat(), lat.toFloat()))
            }
            3, 13, 23 -> { // PolyLine：取第一条段（既有行为不变）
                if (content.size < 44) return RingResult(null)
                val numParts = ShpBytes.leInt(content, 36)
                val numPoints = ShpBytes.leInt(content, 40)
                if (numParts <= 0 || numPoints <= 0) return RingResult(null)
                val pointsStart = 44 + numParts * 4
                val partEnd = if (numParts > 1) ShpBytes.leInt(content, 48) else numPoints
                val n = minOf(partEnd, numPoints)
                var xy = DoubleArray(n * 2)
                for (p in 0 until n) {
                    val base = pointsStart + p * 16
                    if (base + 16 > content.size) {
                        xy = xy.copyOf(p * 2)
                        break
                    }
                    xy[2 * p] = ShpBytes.leDouble(content, base)
                    xy[2 * p + 1] = ShpBytes.leDouble(content, base + 8)
                }
                RingResult(finishRing(xy, tol, transformer))
            }
            5, 15, 25 -> { // Polygon：外环判定 + 洞计数
                val rings = ShpPolygonRings.split(content) ?: return RingResult(null)
                RingResult(finishRing(rings.outer, tol, transformer), rings.dropped)
            }
            else -> RingResult(null) // NullShape / MultiPoint 等不进图斑几何
        }
    }

    /** 抽稀 + 投影 → 紧凑 FloatArray；点数不足 3 时返回 null（点要素是 1 点，单独放过）。 */
    private fun finishRing(
        xy: DoubleArray,
        tol: Double,
        transformer: PrjTransform.Transformer?,
    ): FloatArray? {
        // 点要素（1 点）不抽稀、不参与"至少 3 点"判断
        if (xy.size == 2) {
            val (lon, lat) = transformPoint(xy[0], xy[1], transformer)
            return floatArrayOf(lon.toFloat(), lat.toFloat())
        }
        if (xy.size < 6) return null
        val simplified = DouglasPeucker.simplify(xy, tol)
        // 兜底：抽稀后不足 3 点 → 渲染层无法成面（ring.size 只认 2 或 ≥6，4 会被
        // 护栏跳过，整层看起来「一个要素都没有」）。此时退回未抽稀原环：宁可多点，
        // 也不能让要素消失。极小面（不足 1m）正常就会落到这条分支。
        val source = if (simplified.size >= 6) simplified else xy
        val out = FloatArray(source.size)
        for (p in source.indices step 2) {
            val (lon, lat) = transformPoint(source[p], source[p + 1], transformer)
            out[p] = lon.toFloat()
            out[p + 1] = lat.toFloat()
        }
        return out
    }

    private fun transformPoint(
        x: Double, y: Double, transformer: PrjTransform.Transformer?,
    ): Pair<Double, Double> = transformer?.toWgs84(x, y) ?: (x to y)

    private fun mbrOf(ring: FloatArray): FloatArray {
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (p in ring.indices step 2) {
            val x = ring[p]; val y = ring[p + 1]
            if (x < minX) minX = x
            if (y < minY) minY = y
            if (x > maxX) maxX = x
            if (y > maxY) maxY = y
        }
        return floatArrayOf(minX, minY, maxX, maxY)
    }

    /**
     * 抽稀容差换算：transformer 为 null（无 prj 或 GEOGCS 直通）时坐标单位是**度**，
     * 米制容差需除以每度米数；真实投影变换时坐标单位是米，容差直用。
     *
     * ⚠️ 判据必须是「有没有真变换」，不能是「transformer 是否为 null」——GEOGCS 拿到的
     * 是直通对象（非 null），历史上因此把 1m 容差当 1 度（≈111km）用，整层被抽稀成 2 点。
     */
    /** .prj 文本 → 坐标系单位结论（G5）。无法识别时返回 UNKNOWN，不抛错——probe 要宽容。 */
    internal fun resolveCrsUnits(prjWkt: String?): CrsUnits {
        if (prjWkt.isNullOrBlank()) return CrsUnits.UNKNOWN
        return runCatching { PrjTransform.create(prjWkt) }.fold(
            onSuccess = { if (it.isPassthrough) CrsUnits.DEGREE else CrsUnits.METER },
            onFailure = { CrsUnits.UNKNOWN },
        )
    }

    internal fun simplificationTolerance(
        transformer: PrjTransform.Transformer?,
        toleranceM: Double,
    ): Double = if (transformer == null || transformer.isPassthrough) {
        toleranceM / com.example.xiaofucamera.core.geo.GeoConstants.METERS_PER_DEGREE_LAT
    } else {
        toleranceM
    }

    internal fun countFeatures(shpFile: File): Int {
        // ⚠️ SHP 记录长度可变，文件长度推不出记录数（曾按 (fileLen-100)/16 估算 1GB
        // 文件得 1919 万，DoubleArray(expected*2) 直接 OOM——分配大小恰为整个文件字节
        // 数）。规范上 shp 记录与 dbf 记录一一对应：优先读 DBF 头记录数（LE u32 @4，O(1)）。
        // r57a G4：这次读取也收进 DbfSchema（DBF 头的字节序口径只有一处）
        sibling(shpFile, "dbf")?.takeIf { it.exists() }?.let { dbf ->
            DbfSchema.recordCountOf(dbf)?.let { return it }
        }
        // 退化（无 dbf）：流式遍历记录头计数——每记录只读 8 字节头，seek 跳过内容
        var count = 0
        FileInputStream(shpFile).use { raw ->
            val input = BufferedInputStream(raw, 128 * 1024)
            val header = ByteArray(100)
            if (!ShpBytes.readFully(input, header, header.size)) return 0
            val recHeader = ByteArray(8)
            while (ShpBytes.readFully(input, recHeader, recHeader.size)) {
                val contentLen = ShpBytes.beInt(recHeader, 4) * 2
                if (contentLen <= 0) break
                var skipped = 0
                while (skipped < contentLen) {
                    val n = input.skip((contentLen - skipped).toLong())
                    if (n <= 0L) return count
                    skipped += n.toInt()
                }
                count++
            }
        }
        return count
    }

    private fun sibling(shp: File, ext: String): File? =
        File(shp.parentFile, shp.nameWithoutExtension + "." + ext).takeIf { it.exists() }
}

