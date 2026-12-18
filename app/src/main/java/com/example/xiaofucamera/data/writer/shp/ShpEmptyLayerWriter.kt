package com.example.xiaofucamera.data.writer.shp

import com.example.xiaofucamera.core.geo.PrjTransform
import com.example.xiaofucamera.core.layer.LayerCrs
import com.example.xiaofucamera.core.layer.LayerDirectory
import com.example.xiaofucamera.core.layer.LayerDraft
import com.example.xiaofucamera.core.layer.LayerFieldDef
import com.example.xiaofucamera.core.layer.LayerFieldRules
import com.example.xiaofucamera.core.layer.LayerFieldType
import com.example.xiaofucamera.core.layer.LayerFileNaming
import com.example.xiaofucamera.core.layer.LayerSidecar
import com.example.xiaofucamera.data.parser.ShpParser
import com.example.xiaofucamera.data.parser.shp.ShapefileImporter
import com.example.xiaofucamera.domain.model.FeatureType
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * 最小空 SHP 图层 writer（块2a-1，R3 拍板 / R4 补条 C、5）。
 *
 * 写一个**空层**（0 要素）到 `JonyMap/data/<base>/`：
 * `<base>.shp` / `<base>.shx`（100 B 头，0 记录）、`<base>.dbf`（dBase III 空表）、
 * `<base>.prj`（CGCS2000 经纬度 ESRI WKT）、`<base>.cpg`（UTF-8）、
 * `<base>.jony.json`（sidecar，真相的一部分）。
 *
 * 原子化：先写 `data/.tmp-<uuid>/`，写完全部文件并**回读自检**通过后再整目录
 * `renameTo(data/<base>)`；任何一步失败都清理临时目录，不留半成品。
 * 半套文件不会进列表（扫描器只认完整六件，见 ShpLayerStore）。
 *
 * ⛔ 不写 GeoJSON、不建 SQLite/R-tree（2a-2 才做）；⛔ 不写记录（手绘归块3）。
 */
object ShpEmptyLayerWriter {

    /** SHP 头固定 100 字节（File Length = 50 个 16-bit word）。 */
    const val HEADER_BYTES = 100
    const val HEADER_LENGTH_WORDS = 50
    const val VERSION = 1000
    const val MAGIC = 9994

    data class Written(
        val dir: File,
        val baseName: String,
        val files: List<File>,
        val sidecar: LayerSidecar,
    )

    /**
     * 新建空 SHP 图层。
     *
     * @throws IllegalArgumentException 草稿校验失败（message 可直接展示）
     * @throws IOException 目录/文件写入失败（临时目录已清理）
     */
    fun write(
        draft: LayerDraft,
        dataRoot: File,
        nowMillis: Long = System.currentTimeMillis(),
    ): Written = writeWith(draft, dataRoot, nowMillis) { file, bytes ->
        FileOutputStream(file).use { it.write(bytes) }
    }

    /** 测试用入口：可注入字节写钩子模拟中途 IO 失败（验证失败清理）。 */
    internal fun writeWith(
        draft: LayerDraft,
        dataRoot: File,
        nowMillis: Long,
        writeBytes: (File, ByteArray) -> Unit,
    ): Written {
        val prepared = LayerFieldRules.prepareDraft(draft)
        if (!LayerDirectory.ensureDir(dataRoot)) {
            throw IOException("无法创建图层目录：${dataRoot.absolutePath}")
        }
        val safeBase = LayerFileNaming.sanitize(prepared.name)
        val timestamp = formatIsoOffset(nowMillis)
        val files = buildFiles(prepared, timestamp, nowMillis)

        var attempt = 0
        while (true) {
            attempt++
            if (attempt > 200) throw IOException("无法分配唯一图层目录名：$safeBase")
            val base = LayerFileNaming.uniqueDirName(dataRoot, safeBase)
            val tempDir = File(dataRoot, LayerFileNaming.TEMP_DIR_PREFIX + UUID.randomUUID())
            try {
                if (!tempDir.mkdirs()) throw IOException("无法创建临时目录：${tempDir.absolutePath}")
                val names = LayerFileNaming.allFileNames(base)
                // 文件名用目标 base，内容按 base 生成 sidecar/files
                val finalSidecar = files.sidecar.copy(files = LayerFileNaming.groupFileNames(base))
                val payloads = LinkedHashMap<String, ByteArray>()
                payloads[names[0]] = files.shp
                payloads[names[1]] = files.shx
                payloads[names[2]] = files.dbf
                payloads[names[3]] = files.prj
                payloads[names[4]] = files.cpg
                payloads[names[5]] = LayerSidecar.encode(finalSidecar).toByteArray(Charsets.UTF_8)
                for ((name, bytes) in payloads) {
                    writeBytes(File(tempDir, name), bytes)
                }
                // 写后回读自检（reader 即规格；失败即视为本次写入失败，清理临时目录）
                selfCheck(File(tempDir, names[0]), prepared.geometryType, finalSidecar)
                val target = File(dataRoot, base)
                if (target.exists()) {
                    // 并发/竞态：目标刚被占用 → 清理后换下一个唯一后缀重试
                    tempDir.deleteRecursively()
                    continue
                }
                if (!tempDir.renameTo(target)) {
                    throw IOException("临时目录改名失败：${target.absolutePath}")
                }
                val finalFiles = LayerFileNaming.allFileNames(base).map { File(target, it) }
                return Written(target, base, finalFiles, finalSidecar)
            } catch (e: Exception) {
                tempDir.deleteRecursively()
                if (e is IllegalArgumentException) throw e
                throw if (e is IOException) e else IOException("写入空 SHP 图层失败：${e.message}", e)
            }
        }
    }

    // ---- 内容构建（纯函数，单测可直接调字节） ----

    private class FilePayloads(
        val shp: ByteArray,
        val shx: ByteArray,
        val dbf: ByteArray,
        val prj: ByteArray,
        val cpg: ByteArray,
        val sidecar: LayerSidecar,
    )

    private fun buildFiles(prepared: LayerDraft, timestamp: String, nowMillis: Long): FilePayloads {
        val shapeType = shapeTypeOf(prepared.geometryType)
        val dbf = buildDbf(prepared.fields, nowMillis)
        val sidecar = LayerSidecar(
            schema = LayerSidecar.SCHEMA,
            name = prepared.name,
            geometryType = prepared.geometryType,
            crs = LayerCrs.EPSG,
            dbfEncoding = LayerCrs.DBF_ENCODING,
            files = emptyList(), // 由调用方按最终 base 填充
            fields = prepared.fields,
            createdAt = timestamp,
            updatedAt = timestamp,
        )
        return FilePayloads(
            shp = buildHeader(shapeType),
            shx = buildHeader(shapeType),
            dbf = dbf,
            prj = LayerCrs.ESRI_WKT.toByteArray(Charsets.UTF_8),
            cpg = LayerCrs.CPG_TEXT.toByteArray(Charsets.US_ASCII),
            sidecar = sidecar,
        )
    }

    /** 几何类型 → SHP shapeType（2D：点 1 / 线 3 / 面 5）。 */
    fun shapeTypeOf(geometryType: FeatureType): Int = when (geometryType) {
        FeatureType.POINT -> 1
        FeatureType.LINE -> 3
        FeatureType.POLYGON -> 5
    }

    /** 100 字节 SHP/SHX 空层头（大端：magic/fileLength；小端：version/shapeType；bbox/Z/M 全 0）。 */
    fun buildHeader(shapeType: Int): ByteArray {
        val header = ByteArray(HEADER_BYTES)
        writeBeInt(header, 0, MAGIC)
        writeBeInt(header, 24, HEADER_LENGTH_WORDS)
        writeLeInt(header, 28, VERSION)
        writeLeInt(header, 32, shapeType)
        // 36..99 bbox / Z / M 全 0.0（空层无范围）
        return header
    }

    /** dBase III 空表：32 B 头 + 32 B×n 描述符 + 0x0D + 0x1A。 */
    fun buildDbf(fields: List<LayerFieldDef>, nowMillis: Long): ByteArray {
        val headerLength = LayerFieldRules.headerLengthOf(fields.size)
        val recordLength = LayerFieldRules.recordLengthOf(fields)
        val out = ByteArray(headerLength + 1)
        out[0] = 0x03
        val cal = Calendar.getInstance(Locale.ROOT)
        cal.timeInMillis = nowMillis
        out[1] = ((cal.get(Calendar.YEAR) - 1900) and 0xFF).toByte()
        out[2] = ((cal.get(Calendar.MONTH) + 1) and 0xFF).toByte()
        out[3] = (cal.get(Calendar.DAY_OF_MONTH) and 0xFF).toByte()
        writeLeInt(out, 4, 0) // recordCount = 0
        writeLeU16(out, 8, headerLength)
        writeLeU16(out, 10, recordLength)
        // 12..27 reserved 0, 28 transaction 0, 29 LDID 0x00（编码由 .cpg 权威声明 UTF-8）
        out[29] = LayerCrs.LDID.toByte()
        // 30..31 reserved 0
        var offset = 32
        for (field in fields) {
            val nameBytes = field.dbfName.toByteArray(Charsets.US_ASCII)
            require(nameBytes.size <= 10) { "DBF 列名超过 10 字节：${field.dbfName}" }
            nameBytes.copyInto(out, offset)
            out[offset + 11] = field.type.dbfType.code.toByte()
            // 12..15 data address = 0
            out[offset + 16] = (field.length and 0xFF).toByte()
            out[offset + 17] = (field.decimals and 0xFF).toByte()
            offset += 32
        }
        out[offset] = 0x0D
        out[out.size - 1] = 0x1A
        return out
    }

    // ---- 写后回读自检 ----

    private fun selfCheck(shp: File, geometryType: FeatureType, sidecar: LayerSidecar) {
        val probe = ShapefileImporter.probe(shp)
        if (probe.featureCount != 0) throw IOException("自检失败：空层要素数应为 0（实际 ${probe.featureCount}）")
        val expectedShape = shapeTypeOf(geometryType)
        if (probe.shapeType != expectedShape) {
            throw IOException("自检失败：shapeType ${probe.shapeType} ≠ $expectedShape")
        }
        if (probe.cpgEncoding != LayerCrs.CPG_TEXT) {
            throw IOException("自检失败：.cpg=${probe.cpgEncoding}")
        }
        if (probe.prjWkt.isNullOrBlank()) throw IOException("自检失败：.prj 缺失/为空")
        val transformer = runCatching { PrjTransform.create(probe.prjWkt) }.getOrElse {
            throw IOException("自检失败：.prj 不可识别（${it.message}）")
        }
        if (!transformer.isPassthrough) throw IOException("自检失败：.prj 应为 GEOGCS 直通")
        val schemaFields = probe.dbfSchema?.fields ?: throw IOException("自检失败：DBF schema 缺失")
        if (schemaFields.size != sidecar.fields.size) {
            throw IOException("自检失败：DBF 字段数 ${schemaFields.size} ≠ sidecar ${sidecar.fields.size}")
        }
        schemaFields.zip(sidecar.fields).forEach { (actual, expected) ->
            if (actual.name != expected.dbfName ||
                actual.type != expected.type.dbfType ||
                actual.length != expected.length ||
                actual.decimalCount != expected.decimals
            ) {
                throw IOException(
                    "自检失败：字段 ${expected.displayName} DBF(${actual.name},${actual.type}," +
                        "${actual.length},${actual.decimalCount}) ≠ 期望(${expected.dbfName}," +
                        "${expected.type.dbfType},${expected.length},${expected.decimals})"
                )
            }
        }
        // ShpParser 读空 SHP 应返回空列表不抛
        val parsed = shp.inputStream().use { ShpParser.parse(it, shp.name) }
        if (parsed.isNotEmpty()) throw IOException("自检失败：ShpParser 读出 ${parsed.size} 条记录")
    }

    // ---- 字节工具 ----

    private fun formatIsoOffset(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date(millis))

    private fun writeBeInt(b: ByteArray, off: Int, v: Int) {
        b[off] = ((v shr 24) and 0xFF).toByte()
        b[off + 1] = ((v shr 16) and 0xFF).toByte()
        b[off + 2] = ((v shr 8) and 0xFF).toByte()
        b[off + 3] = (v and 0xFF).toByte()
    }

    private fun writeLeInt(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v shr 8) and 0xFF).toByte()
        b[off + 2] = ((v shr 16) and 0xFF).toByte()
        b[off + 3] = ((v shr 24) and 0xFF).toByte()
    }

    private fun writeLeU16(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v shr 8) and 0xFF).toByte()
    }
}
