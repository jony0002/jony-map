package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.data.writer.shp.ShpRecordEncoder
import com.example.xiaofucamera.data.writer.shp.ShxBuilder
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import java.io.File

/**
 * 主库导出器（阶段 1 范围 4）：GeoJSON / GPKG / SHP 三出口，导出动作产物不回写主库。
 *
 * - GeoJSON：RFC 7946，属性原样（业务字段名），WGS84 直出（EPSG:4490≈CGCS2000 经纬度，
 *   与 WGS84 在本应用精度口径内直通，与现有 KML/GeoJSON 链同一处理）；
 * - GPKG：OGC 标准三元表（gpkg_spatial_ref_sys/gpkg_contents/gpkg_geometry_columns）+
 *   要素表（geom BLOB = GPKG 8 字节头 + ISO WKB，EPSG:4490）；桌面端 pyogrio 直读
 *   （桌面白名单分支=桌面仓独立工单）；
 * - SHP：自组六件（shp 逐记录+ShxBuilder.rebuild+自组 DBF 头）到目标目录；
 *   属性经 field_def 映射还原业务字段名（拍板 T-D01）。
 *
 * JVM 单测 T-D08：三出口往返（字段/几何/坐标一致）。
 */
class MainDbExporter(
    private val db: MainDbApi,
) {

    /** 导出要素行（geom 已解码）。 */
    data class ExportFeature(
        val jonyid: Long,
        val type: FeatureType,
        val coordinates: List<GeoCoordinate>,
        /** 业务字段名 → 值（经 field_def 还原）。 */
        val attrs: Map<String, String?>,
    )

    /** 全量导出源（视口导出=先 queryViewport 再组行，同构）。 */
    fun readAll(layerId: Long): List<ExportFeature> {
        val defs = db.listFieldDefs(layerId).associateBy { it.fieldId }
        val out = ArrayList<ExportFeature>()
        val limit = 5000
        var offset = 0
        while (true) {
            // 全量导出走 bbox 全域查询分页（limit/offset 语义由真实现保证）
            val rows = db.queryViewport(layerId, -1e9, -1e9, 1e9, 1e9, limit, offset)
            if (rows.isEmpty()) break
            for (row in rows) {
                val decoded = WkbCodec.decode(row.geom) ?: continue
                out += ExportFeature(
                    jonyid = row.jonyid,
                    type = decoded.first,
                    coordinates = decoded.second,
                    attrs = row.attrs.mapKeys { defs[it.key]?.name ?: "c_${it.key}" },
                )
            }
            offset += rows.size
            if (rows.size < limit) break
            if (offset > MAX_EXPORT_ROWS) break // 上限保护（50 万）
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

    fun toGpkgModel(layerName: String, features: List<ExportFeature>): GpkgModel {
        val table = "feat_${sanitizeTable(layerName)}"
        val ddl = listOf(
            "CREATE TABLE gpkg_spatial_ref_sys (srs_name TEXT NOT NULL, srs_id INTEGER NOT NULL PRIMARY KEY, organization TEXT NOT NULL, organization_coordsys_id INTEGER, definition TEXT NOT NULL, description TEXT)",
            "CREATE TABLE gpkg_contents (table_name TEXT NOT NULL PRIMARY KEY, data_type TEXT NOT NULL, identifier TEXT UNIQUE, description TEXT DEFAULT '', last_change DATETIME NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ','now')), min_x DOUBLE, min_y DOUBLE, max_x DOUBLE, max_y DOUBLE, srs_id INTEGER)",
            "CREATE TABLE gpkg_geometry_columns (table_name TEXT NOT NULL, column_name TEXT NOT NULL, geometry_type_name TEXT NOT NULL, srs_id INTEGER NOT NULL, z TINYINT NOT NULL, m TINYINT NOT NULL)",
            "CREATE TABLE $table (fid INTEGER PRIMARY KEY AUTOINCREMENT, jonyid INTEGER NOT NULL, geom BLOB NOT NULL" +
                (if (features.isEmpty()) "" else "") + ", UNIQUE(jonyid))",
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
        return GpkgModel(ddl, srs, contents, geomCols, table, gpkgFeatures)    }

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
     * 自组 SHP 六件（不含 sidecar/prj——导出交换件；.prj 补 WKT 由调用方可选）。
     * 属性列经 field_def 还原业务名；DBF 头按 dBase III 自组（32+32N+1）。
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
        return listOf(shpFile, File(targetBase.parentFile, targetBase.name + ".shx"), dbfFile)
    }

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
        const val MAX_EXPORT_ROWS = 500_000
    }
}
