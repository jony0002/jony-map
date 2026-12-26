package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.data.writer.shp.ShpRecordEncoder
import com.example.xiaofucamera.data.writer.shp.ShxBuilder
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import java.io.File

/**
 * 主库导出器：**SHP / KML 双出口**（12-23 拍板收敛，原 GeoJSON/GPKG/SHP 三出口裁撤为二），
 * 导出动作产物不回写主库。
 *
 * - SHP：自组五件（shp+shx+dbf+prj+cpg）到目标目录；属性经 field_def 映射还原业务字段名
 *   （拍板 T-D01；12-23 拍板「文件组完整」补 .prj/.cpg）；
 * - KML：OGC KML 2.2，属性进 ExtendedData（自家 KmlParser 可回读），4490 经纬度直出
 *   （与现有 KML 链同一处理）；
 * - ~~GeoJSON~~：toGeoJson 保留为既有能力（单测在），**不进导出 UI**；
 * - ~~GPKG~~：toGpkgModel 保留为结构建模（无文件写出器），**不进导出 UI**（12-23 拍板，
 *   原 V-3 pyogrio 直读挂账随之作废）。
 *
 * JVM 单测：SHP 五件往返 + KML parse 回读往返。
 */
class MainDbExporter(
    private val db: MainDbApi,
    /** keyset 分页页大小（默认 [READ_PAGE_SIZE]；单测可注入小页验证翻页）。 */
    private val readPageSize: Int = READ_PAGE_SIZE,
    /** 单次全量读取保护上限（默认 [MAX_EXPORT_ROWS]；超限显式抛错，不静默截断）。 */
    private val maxReadRows: Int = MAX_EXPORT_ROWS,
) {

    init {
        require(readPageSize > 0) { "readPageSize 必须 > 0" }
        require(maxReadRows > 0) { "maxReadRows 必须 > 0" }
    }

    /** 导出要素行（geom 已解码）。 */
    data class ExportFeature(
        val jonyid: Long,
        val type: FeatureType,
        val coordinates: List<GeoCoordinate>,
        /** 业务字段名 → 值（经 field_def 还原）。 */
        val attrs: Map<String, String?>,
    )

    /**
     * 全量读取（导出源）：按 `fid` **keyset 分页**（`fid > lastFid ORDER BY fid LIMIT n`，
     * Q-PERF-05 甲；1M 尾页 0.006s vs OFFSET 0.198s）。
     *
     * ⚠️ Q-PERF-02：原实现 `offset > MAX_EXPORT_ROWS` 只是 `break`——先装载 ~50.5 万对象
     * 再**静默截断**；现改为**超限显式拒绝**（`IllegalStateException`），不再少导无提示。
     * 导出前置上限（SHP 单层 20 万 / KML 合计 10 万）由 [exportLimitError] 先拒。
     *
     * @throws IllegalStateException 读取行数超过 [maxReadRows]
     */
    fun readAll(layerId: Long): List<ExportFeature> {
        val defs = db.listFieldDefs(layerId).associateBy { it.fieldId }
        val out = ArrayList<ExportFeature>()
        var afterFid = 0L
        var readRows = 0L
        while (true) {
            // 全量导出走 bbox 全域查询 keyset 分页（limit/afterFid 语义由真实现保证）
            val rows = db.queryViewportAfterFid(layerId, -1e9, -1e9, 1e9, 1e9, readPageSize, afterFid)
            if (rows.isEmpty()) break
            readRows += rows.size
            if (readRows > maxReadRows) {
                throw IllegalStateException(
                    "主库图层要素数超过单次读取上限 $maxReadRows，已拒绝读取（不静默截断）；请改用 db 格式或分图层导出"
                )
            }
            for (row in rows) {
                val decoded = WkbCodec.decode(row.geom) ?: continue
                out += ExportFeature(
                    jonyid = row.jonyid,
                    type = decoded.first,
                    coordinates = decoded.second,
                    attrs = row.attrs.mapKeys { defs[it.key]?.name ?: "c_${it.key}" },
                )
            }
            afterFid = rows.last().fid
            if (rows.size < readPageSize) break
        }
        return out
    }

    // ---- GeoJSON ----

    fun toGeoJson(features: List<ExportFeature>): String = buildString {
        append("{\"type\":\"FeatureCollection\",\"features\":[")
        features.forEachIndexed { i, f ->
            if (i > 0) append(',')
            append("{\"type\":\"Feature\",\"geometry\":")
            append(geometryJson(f))
            append(",\"properties\":{\"jonyid\":")
            append(f.jonyid)
            for ((k, v) in f.attrs) {
                append(',')
                append(AuditDetailPolicy.jsonString(k))
                append(':')
                if (v == null) append("null") else append(AuditDetailPolicy.jsonString(v))
            }
            append("}}")
        }
        append("]}")
    }

    private fun geometryJson(f: ExportFeature): String {
        val coords = f.coordinates.joinToString(",") { "[${fmt(it.longitude)},${fmt(it.latitude)}]" }
        return when (f.type) {
            FeatureType.POINT -> "{\"type\":\"Point\",\"coordinates\":[${fmt(f.coordinates.first().longitude)},${fmt(f.coordinates.first().latitude)}]}"
            FeatureType.LINE -> "{\"type\":\"LineString\",\"coordinates\":[$coords]}"
            FeatureType.POLYGON -> "{\"type\":\"Polygon\",\"coordinates\":[[$coords]]}"
        }
    }

    private fun fmt(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()

    // ---- KML（12-23 拍板：导出收敛 SHP+KML 双格式）----

    /**
     * KML 2.2 文本（EPSG:4490 经纬度直出，与 KML 链同一处理）。
     *
     * - 多层合成单文件（12-23 拍板 MapZone 式多选导出）：Placemark **平铺在 Document 下**
     *   （自家 KmlParser 不识别 Folder 嵌套——回读判据要求写的能被自己读回），层名进
     *   每个要素的 ExtendedData「图层」属性；
     * - Placemark name = `JONY<jonyid>`（与主库加载链 nameField 兜底同口径）；
     * - 属性进 `ExtendedData/Data[name]/value`（OGC 标准写法，JVM 往返单测以 parse 回验）；
     * - Polygon 单外环直出（主库导入侧洞已丢弃并计数，导出同口径）。
     */
    fun toKmlDocument(groups: List<Pair<String, List<ExportFeature>>>): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        append("<kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document>")
        for ((layerName, features) in groups) {
            if (features.isEmpty()) continue
            appendKmlPlacemarks(features, layerName)
        }
        append("</Document></kml>")
    }

    private fun StringBuilder.appendKmlPlacemarks(features: List<ExportFeature>, layerName: String) {
        for (f in features) {
            append("<Placemark><name>")
            append(xmlEscape("JONY${f.jonyid}"))
            append("</name>")
            when (f.type) {
                FeatureType.POINT -> {
                    val c = f.coordinates.first()
                    append("<Point><coordinates>${fmt(c.longitude)},${fmt(c.latitude)}</coordinates></Point>")
                }
                FeatureType.LINE -> {
                    append("<LineString><tessellate>1</tessellate><coordinates>")
                    append(coordsCsv(f.coordinates))
                    append("</coordinates></LineString>")
                }
                FeatureType.POLYGON -> {
                    append("<Polygon><tessellate>1</tessellate><outerBoundaryIs><LinearRing><coordinates>")
                    append(coordsCsv(f.coordinates))
                    append("</coordinates></LinearRing></outerBoundaryIs></Polygon>")
                }
            }
            append("<ExtendedData>")
            append("<Data name=\"图层\"><value>")
            append(xmlEscape(layerName))
            append("</value></Data>")
            append("<Data name=\"jonyid\"><value>${f.jonyid}</value></Data>")
            for ((k, v) in f.attrs) {
                append("<Data name=\"")
                append(xmlEscape(k))
                append("\"><value>")
                append(if (v == null) "" else xmlEscape(v))
                append("</value></Data>")
            }
            append("</ExtendedData></Placemark>")
        }
    }

    private fun coordsCsv(coords: List<GeoCoordinate>): String =
        coords.joinToString(" ") { "${fmt(it.longitude)},${fmt(it.latitude)}" }

    private fun xmlEscape(s: String): String = s
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    // ---- GPKG ----

    /**
     * 组装 GPKG 文件（SQLite 本体由真实现落盘；这里产出「建表 SQL + geom BLOB 行」
     * 供 [MainDbApi] 风格的写入方使用——真实现=ProjectDb.executeSql/bulkInsert）。
     */
    data class GpkgModel(
        val ddl: List<String>,
        val srsRows: List<List<Any?>>,
        val contentsRow: List<Any?>,
        val geomColumnsRow: List<Any?>,
        val tableName: String,
        val features: List<GpkgFeature>,
    ) {
        data class GpkgFeature(val jonyid: Long, val geomBlob: ByteArray, val attrs: Map<String, String?>)
    }

    /**
     * 组装 GPKG 三元表模型（仅建模；⚠️ 12-23 拍板：导出格式收敛 SHP+KML，GPKG 不进
     * 导出 UI——本方法保留为结构建模/单测用，无文件写出器。要素表 DDL 无属性列，
     * attrs 不落（真要 GPKG 需先补属性列与写出器，另立工单）。
     */
    fun toGpkgModel(layerName: String, features: List<ExportFeature>): GpkgModel {
        val table = "feat_${sanitizeTable(layerName)}"
        val ddl = listOf(
            "CREATE TABLE gpkg_spatial_ref_sys (srs_name TEXT NOT NULL, srs_id INTEGER NOT NULL PRIMARY KEY, organization TEXT NOT NULL, organization_coordsys_id INTEGER, definition TEXT NOT NULL, description TEXT)",
            "CREATE TABLE gpkg_contents (table_name TEXT NOT NULL PRIMARY KEY, data_type TEXT NOT NULL, identifier TEXT UNIQUE, description TEXT DEFAULT '', last_change DATETIME NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')), min_x DOUBLE, min_y DOUBLE, max_x DOUBLE, max_y DOUBLE, srs_id INTEGER)",
            "CREATE TABLE gpkg_geometry_columns (table_name TEXT NOT NULL, column_name TEXT NOT NULL, geometry_type_name TEXT NOT NULL, srs_id INTEGER NOT NULL, z TINYINT NOT NULL, m TINYINT NOT NULL)",
            "CREATE TABLE $table (fid INTEGER PRIMARY KEY AUTOINCREMENT, jonyid INTEGER NOT NULL, geom BLOB NOT NULL, UNIQUE(jonyid))",
        )
        val srs = listOf(
            listOf("CGCS2000 geographic 2D", 4490, "EPSG", 4490,
                "GEOGCS[\"CGCS2000\",DATUM[\"China_2000\",SPHEROID[\"CGCS2000\",6378137,298.257222101]],PRIMEM[\"Greenwich\",0],UNIT[\"degree\",0.0174532925199433]]", "EPSG:4490"),
            listOf("Undefined geographic SRS", 0, "NONE", -1, "Undefined geographic SRS", "undefined"),
        )
        val bbox = featuresBbox(features)
        val contents = listOf<Any?>(
            table, "features", layerName, "JonyMap 主库导出",
            "2026-01-01T00:00:00.000Z", bbox[0], bbox[2], bbox[1], bbox[3], 4490,
        )
        val geomType = when (features.firstOrNull()?.type) {
            FeatureType.POINT -> "POINT"
            FeatureType.LINE -> "LINESTRING"
            else -> "POLYGON"
        }
        val geomCols = listOf<Any?>(table, "geom", geomType, 4490, 0, 0)
        val gpkgFeatures = features.map { f ->
            val wkb = WkbCodec.encode(f.type, f.coordinates)!!
            GpkgModel.GpkgFeature(f.jonyid, gpkgHeader(4490) + wkb, f.attrs)
        }
        return GpkgModel(ddl, srs, contents, geomCols, table, gpkgFeatures)
    }

    /** GPKG geom BLOB 头：'G''P' + version 0 + flags 0（envelope none, XDR）+ srs_id 大端 4 字节。 */
    fun gpkgHeader(srsId: Int): ByteArray {
        val h = ByteArray(8)
        h[0] = 'G'.code.toByte(); h[1] = 'P'.code.toByte()
        h[2] = 0
        h[3] = 0
        h[4] = ((srsId shr 24) and 0xFF).toByte()
        h[5] = ((srsId shr 16) and 0xFF).toByte()
        h[6] = ((srsId shr 8) and 0xFF).toByte()
        h[7] = (srsId and 0xFF).toByte()
        return h
    }

    private fun featuresBbox(features: List<ExportFeature>): DoubleArray {
        var minLon = Double.MAX_VALUE; var maxLon = -Double.MAX_VALUE
        var minLat = Double.MAX_VALUE; var maxLat = -Double.MAX_VALUE
        for (f in features) for (c in f.coordinates) {
            if (c.longitude < minLon) minLon = c.longitude
            if (c.longitude > maxLon) maxLon = c.longitude
            if (c.latitude < minLat) minLat = c.latitude
            if (c.latitude > maxLat) maxLat = c.latitude
        }
        if (features.isEmpty()) return doubleArrayOf(0.0, 0.0, 0.0, 0.0)
        return doubleArrayOf(minLon, maxLon, minLat, maxLat)
    }

    fun sanitizeTable(name: String): String =
        name.map { if (it.isLetterOrDigit() || it == '_') it else '_' }.joinToString("")
            .takeIf { it.isNotEmpty() && !it.first().isDigit() } ?: "layer"

    // ---- SHP ----

    /**
     * 自组 SHP 文件组（五件：shp/shx/dbf/prj/cpg——12-23 拍板「SHP 导出文件组完整」：
     * 原 README 只出三件，.prj 缺失会让桌面/QGIS 当成无 CRS 的裸几何；.cpg 声明 UTF-8
     * 防中文字段值乱码）。属性列经 field_def 还原业务名；DBF 头按 dBase III 自组（32+32N+1）。
     */
    fun writeShp(
        features: List<ExportFeature>,
        fields: List<FieldDefRow>,
        targetBase: File,
    ): List<File> {
        if (features.isEmpty()) throw IllegalArgumentException("导出要素为空")
        val shapeType = when (features.first().type) {
            FeatureType.POINT -> 1
            FeatureType.LINE -> 3
            FeatureType.POLYGON -> 5
        }
        // .shp：100 字节头（bbox 回填）+ 逐记录（ByteArrayOutputStream 组装，不可变 ByteArray 无 +=）
        val records = features.map { f ->
            ShpRecordEncoder.run {
                when (f.type) {
                    FeatureType.POINT -> encodePoint(f.coordinates.first())
                    FeatureType.LINE -> encodePolyLine(f.coordinates)
                    FeatureType.POLYGON -> encodePolygon(f.coordinates)
                }
            }
        }
        val header = ShpRecordEncoder.buildEmptyHeader(shapeType)
        fillHeaderBbox(header, records.map { it.box })
        val shpBuf = java.io.ByteArrayOutputStream(100 + records.size * 256)
        shpBuf.write(header)
        var offsetWords = 50
        records.forEachIndexed { i, enc ->
            shpBuf.write(ShpRecordEncoder.encodeRecordHeader(i + 1, enc.content.size))
            shpBuf.write(enc.content)
            if (enc.content.size % 2 == 1) shpBuf.write(0) // 记录按 2 字节对齐
            offsetWords += 4 + (enc.content.size + 1) / 2
        }
        val shp = shpBuf.toByteArray()
        writeBeInt(shp, 24, offsetWords)
        val shpFile = File(targetBase.parentFile, targetBase.name + ".shp")
        shpFile.writeBytes(shp)
        ShxBuilder.rebuild(shpFile, File(targetBase.parentFile, targetBase.name + ".shx"))
        // .dbf：dBase III 自组（字段=业务名截 10 字节 ASCII 化；值全 TEXT 口径）
        val dbfFile = File(targetBase.parentFile, targetBase.name + ".dbf")
        dbfFile.writeBytes(buildDbf(features, fields))
        // .prj：主库 srid=4490（CGCS2000 经纬度）——与 GPKG srs 定义同源同串
        val prjFile = File(targetBase.parentFile, targetBase.name + ".prj")
        prjFile.writeText(CGCS2000_WKT)
        // .cpg：DBF 编码声明（值全 TEXT UTF-8 写出）
        val cpgFile = File(targetBase.parentFile, targetBase.name + ".cpg")
        cpgFile.writeText("UTF-8")
        return listOf(
            shpFile,
            File(targetBase.parentFile, targetBase.name + ".shx"),
            dbfFile,
            prjFile,
            cpgFile,
        )
    }

    /** EPSG:4490 WKT（CGCS2000 geographic 2D；与 [toGpkgModel] srs 行 definition 同串）。 */
    val CGCS2000_WKT: String =
        "GEOGCS[\"CGCS2000\",DATUM[\"China_2000\",SPHEROID[\"CGCS2000\",6378137,298.257222101]]," +
            "PRIMEM[\"Greenwich\",0],UNIT[\"degree\",0.0174532925199433]]"

    private fun fillHeaderBbox(header: ByteArray, boxes: List<ShpRecordEncoder.Box>) {
        val minLon = boxes.minOf { it.minX }; val maxLon = boxes.maxOf { it.maxX }
        val minLat = boxes.minOf { it.minY }; val maxLat = boxes.maxOf { it.maxY }
        putBeDouble(header, 36, minLon); putBeDouble(header, 44, minLat)
        putBeDouble(header, 52, maxLon); putBeDouble(header, 60, maxLat)
    }

    /** dBase III 空库构建（32 头 + 32N 字段描述 + 0x0D + N 条全 TEXT 记录 + 0x1A）。 */
    fun buildDbf(features: List<ExportFeature>, fields: List<FieldDefRow>): ByteArray {
        val colNames = asciiColumnNames(fields)
        val headerLength = 32 + 32 * fields.size + 1
        val recordLength = 1 + colNames.sumOf { it.second }
        val count = features.size
        val out = ByteArray(headerLength + recordLength * count + 1)
        out[0] = 0x03 // dBase III
        out[1] = 126; out[2] = 1; out[3] = 1 // YYMMDD 占位
        writeLeInt(out, 4, count)
        out[8] = (headerLength and 0xFF).toByte(); out[9] = ((headerLength shr 8) and 0xFF).toByte()
        out[10] = (recordLength and 0xFF).toByte(); out[11] = ((recordLength shr 8) and 0xFF).toByte()
        var off = 32
        for ((name, len) in colNames) {
            val nm = name.toByteArray(Charsets.US_ASCII)
            nm.copyInto(out, off, 0, minOf(10, nm.size))
            out[off + 11] = 'C'.code.toByte() // 全 TEXT
            out[off + 16] = (len and 0xFF).toByte()
            off += 32
        }
        out[off] = 0x0D
        var rec = headerLength
        for (f in features) {
            out[rec] = 0x20
            var cur = rec + 1
            for ((name, len) in colNames) {
                val raw = f.attrs[name]?.takeIf { it.isNotEmpty() }
                if (raw != null) {
                    val bytes = raw.toByteArray(Charsets.UTF_8)
                    val n = minOf(len, bytes.size)
                    System.arraycopy(bytes, 0, out, cur, n)
                }
                cur += len
            }
            rec += recordLength
        }
        out[out.size - 1] = 0x1A
        return out
    }

    /** 业务字段名 → ASCII 列名（≤10 字节；非 ASCII 用 f<ord> 占位），返回 (名, 长度)。 */
    fun asciiColumnNames(fields: List<FieldDefRow>): List<Pair<String, Int>> =
        fields.mapIndexed { i, def ->
            val ascii = def.name.filter { it.code in 33..126 && it != '"' && it != '\'' }.take(10)
            val name = if (ascii.isNotEmpty()) ascii else "f${i + 1}"
            // 值长度：按本层实际值最大 UTF-8 字节（上限 240）
            name to (def.length ?: 60).coerceIn(1, 240)
        }

    private fun writeLeInt(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte(); b[off + 1] = ((v shr 8) and 0xFF).toByte()
        b[off + 2] = ((v shr 16) and 0xFF).toByte(); b[off + 3] = ((v shr 24) and 0xFF).toByte()
    }
    private fun writeBeInt(b: ByteArray, off: Int, v: Int) {
        b[off] = ((v shr 24) and 0xFF).toByte(); b[off + 1] = ((v shr 16) and 0xFF).toByte()
        b[off + 2] = ((v shr 8) and 0xFF).toByte(); b[off + 3] = (v and 0xFF).toByte()
    }
    private fun putBeDouble(b: ByteArray, off: Int, v: Double) {
        val bits = java.lang.Double.doubleToLongBits(v)
        for (i in 0 until 8) b[off + i] = ((bits shr ((7 - i) * 8)) and 0xFF).toByte()
    }

    companion object {
        /** 全量读取保护上限：超过**显式拒绝**（原为 `offset >` 后 `break` 静默截断）。 */
        const val MAX_EXPORT_ROWS = 500_000

        /** 流式化前 SHP 单层导出上限（Q-PERF-02 拍板 20 万；100k 4.7s 成功 / 300k OOM）。 */
        const val MAX_EXPORT_SHP_ROWS = 200_000

        /**
         * 流式化前 KML 导出上限（所选图层合计；Q-PERF-02 拍板 10 万）。
         * ⚠️ 模拟器 192MB 堆实测 100,000 行即 OOM（`appendKmlPlacemarks:139`）；
         * 本上限只挡 `> 100,000`，等号仍可能 OOM——流式化（Q-PERF-01）后按实测上调。
         */
        const val MAX_EXPORT_KML_ROWS = 100_000

        /** keyset 分页页大小（与既有分页同量级）。 */
        const val READ_PAGE_SIZE = 5000

        /**
         * 导出规模前置校验（Q-PERF-02，流式化前）：
         * - SHP：**单层**要素数 > [MAX_EXPORT_SHP_ROWS] → 拒绝；
         * - KML：所选图层要素**合计** > [MAX_EXPORT_KML_ROWS] → 拒绝；
         * - db：不限（整库副本 `VACUUM INTO` 流式写盘；模拟器 1M 实测 29.1s 成功）。
         *
         * @return 可直接展示给现场的拒绝文案；`null` = 放行。
         */
        fun exportLimitError(format: String, layerCounts: List<Pair<String, Int>>): String? = when (format) {
            MainDbBridge.ExportFormat.SHP -> layerCounts.firstOrNull { it.second > MAX_EXPORT_SHP_ROWS }?.let { (name, n) ->
                "图层「$name」要素数 $n 超过 SHP 单层导出上限 $MAX_EXPORT_SHP_ROWS（流式导出前限制），已拒绝导出；请改用 db 格式或拆分图层"
            }
            MainDbBridge.ExportFormat.KML -> {
                val total = layerCounts.sumOf { it.second.toLong() }
                if (total > MAX_EXPORT_KML_ROWS) {
                    "所选图层要素合计 $total 超过 KML 导出上限 $MAX_EXPORT_KML_ROWS（流式导出前限制），已拒绝导出；请改用 SHP/db 格式或减少导出图层"
                } else null
            }
            else -> null
        }
    }
}
