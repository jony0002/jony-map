package com.example.xiaofucamera.data.layer

import com.example.xiaofucamera.core.geometry.EditGeometry
import com.example.xiaofucamera.core.geometry.EditGeometryCode
import com.example.xiaofucamera.core.geometry.EditGeometryValidator
import com.example.xiaofucamera.core.geometry.GeometryCheck
import com.example.xiaofucamera.core.layer.CollectAppendRules
import com.example.xiaofucamera.core.layer.LayerFingerprint
import com.example.xiaofucamera.core.layer.LayerFileNaming
import com.example.xiaofucamera.core.layer.LayerSidecar
import com.example.xiaofucamera.core.layer.ShpImportRules
import com.example.xiaofucamera.data.parser.dbf.DbfHeader
import com.example.xiaofucamera.data.parser.dbf.DbfReader
import com.example.xiaofucamera.data.parser.shp.ShapefileImporter
import com.example.xiaofucamera.data.parser.shp.ShpRecordReader
import com.example.xiaofucamera.data.parser.shp.ShpShapeScanner
import com.example.xiaofucamera.data.writer.shp.DbfRecordEncoder
import com.example.xiaofucamera.data.writer.shp.ShpRecordEncoder
import com.example.xiaofucamera.data.writer.shp.ShxBuilder
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** 目录交换 journal（`data/.swap-<uuid>.json`）：启动恢复靠它把 `.bak`/`.tmp` 对回原层。 */
@Serializable
internal data class SwapJournal(
    val base: String,
    val tmp: String,
    val bak: String,
    val phase: String,
)

/**
 * SHP 图层追加写回编排器（块3，2026-12-21 拍板；只追加 1 条新要素）。
 *
 * 流程（全部在 [dataRoot] 下完成；`data/<层>/` 的六件组是唯一真相）：
 * 1. 启动恢复 [recoverPendingSwaps]（幂等）→ 并发单飞（同层同时只允许一次写，第二次 `BUSY`）；
 * 2. 几何校验 [EditGeometryValidator]（空几何/坐标非法/点数不足/相邻重合/自相交/零面积/类型不匹配）；
 * 3. 写前指纹 + 磁盘事实采集 → 写前门 [CollectAppendRules.checkWritable]（只读/文件组不一致/记录不一致/
 *    含删除记录/缺 cpg/非 UTF-8/缺 prj/非 4490 等一律拒绝，不改任何文件）；
 * 4. 新记录字段值（名称自动编号 `F0001` 递增，其余空值全空格）；
 * 5. 临时目录 `data/.tmp-<uuid>/` 写全六件（原记录区**逐字节**复制 + 新记录；shx 由 [ShxBuilder] 重建；
 *    dbf 流式追加；prj/cpg 原样；sidecar 仅 `updatedAt`）；
 * 6. 回读自检（probe / ShpRecordReader / SHX 条目 / DbfHeader / DbfReader / ShapefileImporter.build /
 *    LayerFeatureIndexer / 旧记录区逐字节比较）；
 * 7. 提交前钩子 + **指纹复检**（外部改动 → `FILE_CHANGED`，清临时不覆盖）；
 * 8. 目录交换：journal(prepared) → `data/<base>` → `data/.bak-<uuid>/` → journal(bak) → `.tmp` → `data/<base>`
 *    → 删 bak → 删 journal；任一步失败回滚/清理，**原六件组 md5 不变**；
 * 9. 成功返回 [Outcome.Appended]（调用方负责重建内存层 + `featureCount+1` + 缓存失效）。
 *
 * 大文件策略：shp/dbf 均流式复制/追加（不整文件读入内存）。
 */
class ShpLayerAppender(
    private val dataRoot: File,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val hooks: Hooks = Hooks(),
) {

    /** 测试注入点（生产默认实现即真实 IO）。 */
    class Hooks(
        val writeBytes: (File, ByteArray) -> Unit = { file, bytes ->
            FileOutputStream(file).use { it.write(bytes) }
        },
        val copyFile: (File, File) -> Unit = { src, dst ->
            FileInputStream(src).use { input -> FileOutputStream(dst).use { out -> input.copyTo(out) } }
        },
        val rename: (File, File) -> Boolean = { from, to -> from.renameTo(to) },
        /** 临时目录写全之后、回读自检之前（测试注入损坏以触发自检失败）。 */
        val afterWrite: ((File) -> Unit)? = null,
        /** 回读自检通过之后、指纹复检/提交之前（测试注入外部改动 / 断言原文件未变）。 */
        val beforeCommit: (() -> Unit)? = null,
    )

    sealed class Outcome {
        data class Appended(
            val dirName: String,
            /** 新要素下标（0 起；= 追加前要素数）。 */
            val featureIndex: Int,
            /** 追加后总要素数。 */
            val featureCount: Int,
            val nameValue: String,
            val shpPath: String,
            val updatedSidecar: LayerSidecar,
            val elapsedMs: Long,
        ) : Outcome()

        data class Rejected(val error: EditGeometry) : Outcome()
    }

    /**
     * 追加 1 条要素到 `data/<dirName>/`。
     *
     * @param geometryType 草稿几何类型（必须与层几何类型一致）
     * @param points 顶点（经纬度；面为开环顶点列，校验器自动闭合 + 顺时针）
     */
    fun append(dirName: String, geometryType: FeatureType, points: List<GeoCoordinate>): Outcome {
        val startMs = System.currentTimeMillis()
        // 并发单飞先占位、恢复后置：恢复若在锁前跑，第二个并发调用者的
        // recoverPendingSwaps 会把第一个调用者尚在写的 .tmp 临时目录当孤儿清掉
        // （d007 F-07 实证）。崩溃残留恢复另有 scan()/load() 兜底，这里跳过不漏。
        if (!inFlight.add(dirName)) {
            return reject(dirName, EditGeometry(EditGeometryCode.BUSY, "该图层正在写入，请稍候"))
        }
        try {
            recoverPendingSwaps(dataRoot)
            val dir = File(dataRoot, dirName)
            if (!isDirectChildDir(dirName, dir)) {
                return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "图层目录非法"))
            }
            return appendLocked(dirName, dir, geometryType, points, startMs)
        } catch (e: Exception) {
            log("追加异常 dir=$dirName：${e.message ?: e.javaClass.simpleName}")
            return reject(dirName, EditGeometry(EditGeometryCode.IO_ERROR, "写入失败：${e.message ?: e.javaClass.simpleName}"))
        } finally {
            inFlight.remove(dirName)
        }
    }

    private fun appendLocked(
        dirName: String,
        dir: File,
        draftType: FeatureType,
        points: List<GeoCoordinate>,
        startMs: Long,
    ): Outcome {
        if (!dir.isDirectory) {
            return reject(dirName, EditGeometry(EditGeometryCode.FILE_CHANGED, "图层目录不存在或已被移除"))
        }
        val names = LayerFileNaming.groupFileNames(dirName)
        val sidecarFile = File(dir, LayerFileNaming.sidecarName(dirName))
        val sidecar = runCatching { LayerSidecar.decode(sidecarFile.readText(Charsets.UTF_8)) }.getOrNull()
            ?: return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "图层 sidecar 不可读（只读）"))

        // 1) 几何校验（类型匹配 sidecar 几何类型）
        val geometry = when (val check = EditGeometryValidator.validate(draftType, points, sidecar.geometryType)) {
            is GeometryCheck.Rejected -> return reject(dirName, check.error)
            is GeometryCheck.Ok -> check
        }

        // 2) 写前指纹（提交前还会再检一次）
        val beforeFingerprint = LayerFingerprint.computeForDir(dir)
            ?: return reject(dirName, EditGeometry(EditGeometryCode.FILE_CHANGED, "图层文件不可读或已被外部修改"))

        // 3) 磁盘事实采集
        val shpFile = File(dir, names[0])
        val shxFile = File(dir, names[1])
        val dbfFile = File(dir, names[2])
        if (!shpFile.isFile || !shxFile.isFile || !dbfFile.isFile) {
            return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "文件组不一致（缺 shp/shx/dbf，块3不修复）"))
        }
        val diskFiles = names.filter { File(dir, it).isFile }
        val shpScan = scanShp(shpFile)
        if (!shpScan.valid) {
            return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "文件组不一致（.shp 结构异常：${shpScan.reason}）"))
        }
        val probe = runCatching { ShapefileImporter.probe(shpFile) }.getOrNull()
            ?: return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "文件组不一致（SHP/DBF 无法读取）"))
        val schemaFields = probe.dbfSchema?.fields
            ?: return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "文件组不一致（DBF schema 缺失）"))
        val dbfHeader = runCatching { FileInputStream(dbfFile).use { DbfHeader.read(it) } }.getOrNull()
            ?: return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "文件组不一致（DBF 头不可读）"))
        val dbfLayout = runCatching { DbfRecordEncoder.layoutOfFile(dbfFile, sidecar.fields) }.getOrNull()
            ?: return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "文件组不一致（DBF 长度/头/尾标异常，块3不修复）"))
        val hasDeleted = runCatching { DbfRecordEncoder.hasDeletedRecord(dbfFile, sidecar.fields) }.getOrNull()
            ?: return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "文件组不一致（DBF 记录区不可读）"))
        val shxCount = scanShxCount(shxFile)
        val recordTypes = ShpShapeScanner.scanRecordShapeTypes(shpFile)
        val cpgText = probe.cpgEncoding
        val charsetName = runCatching {
            val reader = DbfReader.open({ FileInputStream(dbfFile) }, cpgText)
            reader.scan(null) { _, _ -> false }
            reader.resolvedCharset?.name()
        }.getOrNull()

        val facts = CollectAppendRules.DiskFacts(
            shapeType = shpScan.shapeType,
            recordShapeTypes = recordTypes,
            shpRecordCount = shpScan.count,
            shxRecordCount = shxCount,
            dbfVersion = dbfHeader.version,
            dbfRecordCount = dbfHeader.recordCount,
            dbfHeaderLength = dbfHeader.headerLength,
            dbfRecordLength = dbfHeader.recordLength,
            hasDeletedRecord = hasDeleted,
            prjWkt = probe.prjWkt,
            cpgText = cpgText,
            dbfCharsetName = charsetName,
            diskFiles = diskFiles,
            dbfFields = schemaFields.map {
                CollectAppendRules.FieldFact(it.name, it.type, it.length, it.decimalCount)
            },
        )
        CollectAppendRules.checkWritable(sidecar, facts)?.let { return reject(dirName, it) }

        val oldCount = shpScan.count
        val nameField = CollectAppendRules.nameFieldOf(sidecar)
            ?: return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, ShpImportRules.HINT_NO_NAME_FIELD))
        val nameIdx = probe.dbfSchema.indexOf(nameField)
        if (nameIdx < 0) {
            return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, ShpImportRules.HINT_NO_NAME_FIELD))
        }

        // 4) 新记录字段值（名称自动编号；其余空值）
        val existingNames = ArrayList<String?>()
        val scanError = runCatching {
            val reader = DbfReader.open({ FileInputStream(dbfFile) }, cpgText)
            reader.scan(intArrayOf(nameIdx)) { _, values ->
                existingNames.add(values[0])
                true
            }
        }.exceptionOrNull()
        if (scanError != null) {
            return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "DBF 名称列读取失败（只读）：${scanError.message}"))
        }
        val newValues = when (val result = CollectAppendRules.newRecordValues(sidecar.fields, nameField, existingNames)) {
            is CollectAppendRules.NewRecordResult.Invalid -> return reject(dirName, result.error)
            is CollectAppendRules.NewRecordResult.Ok -> result
        }
        val newRecordBytes = runCatching {
            DbfRecordEncoder.encodeNewRecord(sidecar.fields, newValues.values)
        }.getOrElse { e ->
            return reject(dirName, EditGeometry(EditGeometryCode.FIELD_INVALID, e.message ?: "字段值编码失败"))
        }

        // 5) 几何编码
        val encoded = runCatching {
            when (geometry.type) {
                FeatureType.POINT -> ShpRecordEncoder.encodePoint(geometry.points.first())
                FeatureType.LINE -> ShpRecordEncoder.encodePolyLine(geometry.points)
                FeatureType.POLYGON -> ShpRecordEncoder.encodePolygon(geometry.points)
            }
        }.getOrElse { e ->
            return reject(dirName, EditGeometry(EditGeometryCode.FIELD_INVALID, e.message ?: "几何编码失败"))
        }
        if (encoded.shapeType != shpScan.shapeType) {
            return reject(
                dirName,
                EditGeometry(
                    EditGeometryCode.TYPE_MISMATCH,
                    "几何类型不匹配（层 shapeType=${shpScan.shapeType}，草稿=${encoded.shapeType}）",
                ),
            )
        }
        val recordHeader = ShpRecordEncoder.encodeRecordHeader(oldCount + 1, encoded.content.size)
        val newShpBytes = shpScan.recordsEnd + ShpRecordEncoder.RECORD_HEADER_BYTES + encoded.content.size
        val newHeader = ShpRecordEncoder.patchHeader(shpScan.headerBytes, oldCount, newShpBytes, encoded.box)

        // 6) 临时目录写全
        val uuid = UUID.randomUUID().toString()
        val tempDir = File(dataRoot, LayerFileNaming.TEMP_DIR_PREFIX + uuid)
        val bakDir = File(dataRoot, "$BAK_PREFIX$uuid")
        val journalFile = File(dataRoot, "$JOURNAL_PREFIX$uuid$JOURNAL_SUFFIX")
        val tmpShp = File(tempDir, names[0])
        val tmpShx = File(tempDir, names[1])
        val tmpDbf = File(tempDir, names[2])
        val updatedSidecar = sidecar.copy(updatedAt = formatIsoOffset(nowMillis()))
        var swapStarted = false
        try {
            if (!tempDir.mkdirs()) throw IOException("无法创建临时目录")
            writeTempShp(shpFile, tmpShp, newHeader, shpScan.recordsEnd, recordHeader, encoded.content)
            ShxBuilder.rebuild(tmpShp, tmpShx)
            DbfRecordEncoder.appendRecordToFile(dbfFile, tmpDbf, sidecar.fields, newRecordBytes)
            if (File(dir, names[3]).isFile) hooks.copyFile(File(dir, names[3]), File(tempDir, names[3]))
            if (File(dir, names[4]).isFile) hooks.copyFile(File(dir, names[4]), File(tempDir, names[4]))
            hooks.writeBytes(
                File(tempDir, LayerFileNaming.sidecarName(dirName)),
                LayerSidecar.encode(updatedSidecar).toByteArray(Charsets.UTF_8),
            )
            hooks.afterWrite?.invoke(tempDir)

            // 7) 回读自检（reader 即规格）
            selfCheck(
                tempDir = tempDir,
                dirName = dirName,
                names = names,
                sidecar = sidecar,
                updatedSidecar = updatedSidecar,
                originalShp = shpFile,
                originalDbf = dbfFile,
                oldCount = oldCount,
                oldShpRecordsEnd = shpScan.recordsEnd,
                oldDbfLayout = dbfLayout,
                newContent = encoded.content,
                newRecordBytes = newRecordBytes,
                newBox = encoded.box,
                newHeader = newHeader,
                newNameField = nameField,
                newNameValue = newValues.nameValue,
                newRecordValues = newValues.values,
                oldShapeType = shpScan.shapeType,
                oldCpgText = cpgText,
            )

            // 8) 提交前钩子 + 指纹复检（外部改动拒绝写回不覆盖）
            hooks.beforeCommit?.invoke()
            val afterFingerprint = LayerFingerprint.computeForDir(dir)
            if (afterFingerprint == null || afterFingerprint != beforeFingerprint) {
                cleanupTemp(tempDir, journalFile)
                return reject(
                    dirName,
                    EditGeometry(EditGeometryCode.FILE_CHANGED, "图层文件已被外部修改，请重新进入采集"),
                )
            }

            // 9) 目录交换（journal 记录顺序：prepared → bak → 完成删 journal）
            writeJournal(journalFile, SwapJournal(dirName, tempDir.name, bakDir.name, "prepared"))
            if (!hooks.rename(dir, bakDir)) {
                cleanupTemp(tempDir, journalFile)
                return reject(dirName, EditGeometry(EditGeometryCode.IO_ERROR, "旧图层目录改名失败（原文件未改动）"))
            }
            swapStarted = true
            runCatching { writeJournal(journalFile, SwapJournal(dirName, tempDir.name, bakDir.name, "bak")) }
            if (!hooks.rename(tempDir, dir)) {
                val rolledBack = hooks.rename(bakDir, dir)
                cleanupTemp(tempDir, journalFile)
                log("追加失败 dir=$dirName：新目录就位失败，回滚=${if (rolledBack) "成功" else "失败"}")
                return reject(
                    dirName,
                    EditGeometry(
                        EditGeometryCode.IO_ERROR,
                        if (rolledBack) "新图层目录就位失败（已回滚原文件）" else "新图层目录就位失败且回滚失败（请重启应用恢复）",
                    ),
                )
            }
            // 成功：删备份与 journal（删备份失败则保留 journal 待启动恢复清理）
            val bakDeleted = runCatching { bakDir.deleteRecursively() }.getOrDefault(false)
            if (bakDeleted || !bakDir.exists()) {
                runCatching { journalFile.delete() }
            } else {
                log("追加成功但备份目录清理失败，保留 journal 待启动恢复：${bakDir.name}")
            }
            val elapsed = System.currentTimeMillis() - startMs
            log(
                "追加成功 dir=$dirName feature=${oldCount + 1}/$oldCount+1 name=${newValues.nameValue} " +
                    "type=${geometry.type} content=${encoded.content.size}B elapsed=${elapsed}ms"
            )
            return Outcome.Appended(
                dirName = dirName,
                featureIndex = oldCount,
                featureCount = oldCount + 1,
                nameValue = newValues.nameValue,
                shpPath = shpFile.absolutePath,
                updatedSidecar = updatedSidecar,
                elapsedMs = elapsed,
            )
        } catch (e: Exception) {
            // 失败回滚：已把旧目录让位但新目录未就位 → bak 回滚为原目录；其余清临时
            if (swapStarted && !dir.exists() && bakDir.exists()) {
                val rolledBack = runCatching { hooks.rename(bakDir, dir) }.getOrDefault(false)
                log("追加失败回滚 dir=$dirName：bak→base ${if (rolledBack) "成功" else "失败"}")
            }
            cleanupTemp(tempDir, journalFile)
            val message = e.message ?: e.javaClass.simpleName
            log("追加失败 dir=$dirName：$message")
            return reject(dirName, EditGeometry(EditGeometryCode.IO_ERROR, "写入失败：$message"))
        }
    }

    // ---- 回读自检 ----

    private fun selfCheck(
        tempDir: File,
        dirName: String,
        names: List<String>,
        sidecar: LayerSidecar,
        updatedSidecar: LayerSidecar,
        originalShp: File,
        originalDbf: File,
        oldCount: Int,
        oldShpRecordsEnd: Long,
        oldDbfLayout: DbfRecordEncoder.Layout,
        newContent: ByteArray,
        newRecordBytes: ByteArray,
        newBox: ShpRecordEncoder.Box,
        newHeader: ByteArray,
        newNameField: String,
        newNameValue: String,
        newRecordValues: List<String?>,
        oldShapeType: Int,
        oldCpgText: String?,
    ) {
        val newCount = oldCount + 1
        val tmpShp = File(tempDir, names[0])
        val tmpShx = File(tempDir, names[1])
        val tmpDbf = File(tempDir, names[2])
        val tmpSidecarFile = File(tempDir, LayerFileNaming.sidecarName(dirName))

        // A) SHP：长度 / 头 / 旧记录区逐字节 / 新记录
        val expectedShpBytes = oldShpRecordsEnd + 8 + newContent.size
        check(tmpShp.length() == expectedShpBytes) {
            "自检失败：新 .shp 长度 ${tmpShp.length()} ≠ 期望 $expectedShpBytes"
        }
        val header = ByteArray(ShpRecordEncoder.HEADER_BYTES)
        FileInputStream(tmpShp).use { readFullyOrThrow(it, header, 0, header.size) }
        check(header.contentEquals(newHeader)) { "自检失败：新 .shp 头与补丁头不一致" }
        check(beInt(header, 24).toLong() * 2 == expectedShpBytes) { "自检失败：.shp 头文件长度与文件大小不一致" }
        check(leInt(header, 32) == oldShapeType) { "自检失败：shapeType 被改动" }
        if (oldShpRecordsEnd > 100) {
            check(sameRange(originalShp, tmpShp, 100, oldShpRecordsEnd)) {
                "自检失败：原 .shp 记录区被改动（应为逐字节相同）"
            }
        }
        val lastRecordHeader = ByteArray(8)
        FileInputStream(tmpShp).use { input ->
            skipFullyOrThrow(input, oldShpRecordsEnd)
            readFullyOrThrow(input, lastRecordHeader, 0, 8)
        }
        check(beInt(lastRecordHeader, 0) == newCount) { "自检失败：新记录号 ${beInt(lastRecordHeader, 0)} ≠ $newCount" }
        check(beInt(lastRecordHeader, 4) == newContent.size / 2) { "自检失败：新记录内容长度头不一致" }
        // 自检用流必须显式关闭：ShpRecordReader.records 是 sequence{}（不拥有流），
        // 不 .use 会在 Windows 下锁住临时 .shp，导致清理/改名失败（d007 单测实证）。
        val tmpRecords = FileInputStream(tmpShp).use { input ->
            ShpRecordReader.records(input, tmpShp.name).toList()
        }
        check(tmpRecords.size == newCount) { "自检失败：.shp 记录数 ${tmpRecords.size} ≠ $newCount" }
        check(tmpRecords.last().content.contentEquals(newContent)) { "自检失败：新记录内容与编码不一致" }
        check(tmpRecords.last().offset - 8 == oldShpRecordsEnd) { "自检失败：新记录偏移不一致" }
        tmpRecords.forEachIndexed { i, rec ->
            val expectHeaderStart = if (i == 0) 100L else tmpRecords[i - 1].offset + tmpRecords[i - 1].content.size
            check(rec.offset - 8 == expectHeaderStart) { "自检失败：第 ${i + 1} 条记录不连续" }
        }

        // B) SHX：头长度 / 条目与 .shp 逐条对得上
        check(tmpShx.length() == 100L + 8L * newCount) { "自检失败：.shx 长度异常（${tmpShx.length()}）" }
        val shxBytes = tmpShx.readBytes()
        check(beInt(shxBytes, 0) == ShpRecordEncoder.MAGIC) { "自检失败：.shx magic 非法" }
        check(beInt(shxBytes, 24) == 50 + 4 * newCount) { "自检失败：.shx 头文件长度 ≠ 50+4N" }
        tmpRecords.forEachIndexed { i, rec ->
            val at = 100 + i * 8
            val offWords = beInt(shxBytes, at)
            val lenWords = beInt(shxBytes, at + 4)
            check(offWords.toLong() * 2 == rec.offset - 8) { "自检失败：.shx 第 ${i + 1} 条偏移与 .shp 不符" }
            check(lenWords * 2 == rec.content.size) { "自检失败：.shx 第 ${i + 1} 条长度与 .shp 不符" }
        }

        // C) DBF：头/字段描述符/旧记录区逐字节/新记录/尾 0x1A/读链回读
        val tmpDbfHeader = FileInputStream(tmpDbf).use { DbfHeader.read(it) }
        check(tmpDbfHeader.recordCount == newCount) { "自检失败：DBF 记录数 ${tmpDbfHeader.recordCount} ≠ $newCount" }
        check(tmpDbfHeader.headerLength == oldDbfLayout.headerLength) { "自检失败：DBF 头长度变化" }
        check(tmpDbfHeader.recordLength == oldDbfLayout.recordLength) { "自检失败：DBF 记录长度变化" }
        check(tmpDbfHeader.fields.size == sidecar.fields.size) { "自检失败：DBF 字段数变化" }
        tmpDbfHeader.fields.zip(sidecar.fields).forEach { (actual, expect) ->
            check(
                actual.name == expect.dbfName &&
                    actual.type == expect.type.dbfType &&
                    actual.length == expect.length &&
                    actual.decimalCount == expect.decimals
            ) { "自检失败：DBF 字段描述符被改动（${expect.displayName}）" }
        }
        val expectedDbfBytes = oldDbfLayout.recordsEnd.toLong() + oldDbfLayout.recordLength + 1
        check(tmpDbf.length() == expectedDbfBytes) { "自检失败：新 .dbf 长度 ${tmpDbf.length()} ≠ $expectedDbfBytes" }
        val tmpDbfBytes = tmpDbf.readBytes()
        check(tmpDbfBytes.last().toInt() and 0xFF == DbfRecordEncoder.EOF_MARK) { "自检失败：新 .dbf 缺尾标 0x1A" }
        check(
            tmpDbfBytes.copyOfRange(
                oldDbfLayout.recordsEnd,
                oldDbfLayout.recordsEnd + oldDbfLayout.recordLength,
            ).contentEquals(newRecordBytes)
        ) { "自检失败：新记录字节与编码不一致" }
        // 原头（除 recordCount）与原记录区逐字节比较
        val oldDbfHeader = ByteArray(oldDbfLayout.headerLength)
        FileInputStream(originalDbf).use { readFullyOrThrow(it, oldDbfHeader, 0, oldDbfLayout.headerLength) }
        check(
            tmpDbfBytes.copyOfRange(0, oldDbfLayout.headerLength).contentEquals(
                oldDbfHeader.copyOf().also { writeLeInt(it, 4, oldDbfLayout.recordCount + 1) }
            )
        ) { "自检失败：DBF 头除 recordCount 外被改动" }
        if (oldDbfLayout.recordCount > 0) {
            check(
                sameRange(
                    originalDbf, tmpDbf,
                    oldDbfLayout.headerLength.toLong(),
                    oldDbfLayout.recordsEnd.toLong(),
                )
            ) { "自检失败：原 DBF 记录区被改动（应为逐字节相同）" }
        }
        // DbfReader 全量回读：记录数 = 原 + 1，新记录字段值 = 写入值（名称有值，其余空）
        val readBack = ArrayList<Array<String?>>()
        val reader = DbfReader.open({ FileInputStream(tmpDbf) }, oldCpgText)
        reader.scan(null) { _, values ->
            readBack.add(values)
            true
        }
        check(readBack.size == newCount) { "自检失败：DbfReader 回读记录数 ${readBack.size} ≠ $newCount" }
        val last = readBack.last()
        sidecar.fields.forEachIndexed { i, field ->
            val expected = newRecordValues[i]?.takeIf { it.isNotEmpty() }
            val actual = last[i]
            check(actual == expected) {
                "自检失败：新记录字段「${field.displayName}」回读=$actual 期望=$expected"
            }
        }

        // D) sidecar 回读一致
        val tmpSidecar = runCatching { LayerSidecar.decode(tmpSidecarFile.readText(Charsets.UTF_8)) }.getOrNull()
        check(tmpSidecar == updatedSidecar) { "自检失败：sidecar 回读不一致" }

        // E) probe / build / 索引器（读取链回读）
        val probe = ShapefileImporter.probe(tmpShp)
        check(probe.featureCount == newCount) { "自检失败：probe 要素数 ${probe.featureCount} ≠ $newCount" }
        check(probe.shapeType == oldShapeType) { "自检失败：probe shapeType 变化" }
        check(probe.cpgEncoding == oldCpgText) { "自检失败：.cpg 声明变化" }
        val built = ShapefileImporter.build(tmpShp, newNameField)
        check(built.store.featureCount == newCount) { "自检失败：build 要素数 ${built.store.featureCount} ≠ $newCount" }
        check(built.spotIds.last() != null) { "自检失败：新要素名称字段回读为空（$newNameValue）" }
        val index = LayerFeatureIndexer.index(tmpShp)
        check(index.recordCount == newCount && !index.truncated) { "自检失败：索引器记录数/截断异常" }
        val lastRef = index.features.lastOrNull()
        check(lastRef != null && lastRef.fid == oldCount && lastRef.offset == oldShpRecordsEnd.toInt()) {
            "自检失败：索引器新要素偏移/fid 异常"
        }
        check(
            lastRef.minX == newBox.minX && lastRef.minY == newBox.minY &&
                lastRef.maxX == newBox.maxX && lastRef.maxY == newBox.maxY
        ) { "自检失败：索引器新要素 bbox 与编码不一致" }
    }

    // ---- 临时目录写入 / journal / 清理 ----

    private fun writeTempShp(
        original: File,
        target: File,
        newHeader: ByteArray,
        oldRecordsEnd: Long,
        recordHeader: ByteArray,
        content: ByteArray,
    ) {
        hooks.writeBytes(target, newHeader)
        FileInputStream(original).use { input ->
            skipFullyOrThrow(input, ShpRecordEncoder.HEADER_BYTES.toLong())
            FileOutputStream(target, true).use { out ->
                var left = oldRecordsEnd - ShpRecordEncoder.HEADER_BYTES
                val buf = ByteArray(64 * 1024)
                while (left > 0) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n <= 0) throw IOException("原 .shp 记录区提前结束")
                    out.write(buf, 0, n)
                    left -= n
                }
                out.write(recordHeader)
                out.write(content)
            }
        }
    }

    private fun writeJournal(file: File, journal: SwapJournal) {
        hooks.writeBytes(file, journalJson.encodeToString(SwapJournal.serializer(), journal).toByteArray(Charsets.UTF_8))
    }

    private fun cleanupTemp(tempDir: File, journalFile: File) {
        runCatching { if (tempDir.exists()) tempDir.deleteRecursively() }
        runCatching { if (journalFile.exists()) journalFile.delete() }
    }

    // ---- SHP / SHX 结构扫描（写前门） ----

    private data class ShpScan(
        val headerBytes: ByteArray,
        val shapeType: Int,
        val box: ShpRecordEncoder.Box,
        val fileLengthWords: Int,
        val count: Int,
        val recordsEnd: Long,
        val valid: Boolean,
        val reason: String?,
    )

    private fun scanShp(shpFile: File): ShpScan {
        val empty = ShpScan(ByteArray(0), 0, ShpRecordEncoder.Box(0.0, 0.0, 0.0, 0.0), 0, 0, 0L, false, "未知")
        val fileLen = shpFile.length()
        if (fileLen < ShpRecordEncoder.HEADER_BYTES) return empty.copy(reason = "文件不足 100 字节")
        val header = ByteArray(ShpRecordEncoder.HEADER_BYTES)
        FileInputStream(shpFile).use { raw ->
            val input = BufferedInputStream(raw, 64 * 1024)
            if (!readFully(input, header, 0, header.size)) return empty.copy(reason = "头不完整")
            if (beInt(header, 0) != ShpRecordEncoder.MAGIC) return empty.copy(reason = "magic 非法")
            val fileLenWords = beInt(header, 24)
            val shapeType = leInt(header, 32)
            val box = ShpRecordEncoder.readBox(header)
            var count = 0
            var pos = ShpRecordEncoder.HEADER_BYTES.toLong()
            val recHeader = ByteArray(8)
            while (true) {
                val first = input.read()
                if (first < 0) break
                recHeader[0] = first.toByte()
                if (!readFully(input, recHeader, 1, 7)) {
                    return ShpScan(header, shapeType, box, fileLenWords, count, pos, false, "记录头不完整")
                }
                val recordNo = beInt(recHeader, 0)
                val contentWords = beInt(recHeader, 4)
                if (contentWords <= 0 || contentWords > Int.MAX_VALUE / 2) {
                    return ShpScan(header, shapeType, box, fileLenWords, count, pos, false, "contentLen 非法")
                }
                if (recordNo != count + 1) {
                    return ShpScan(header, shapeType, box, fileLenWords, count, pos, false, "recordNo 非连续（期望 ${count + 1}，实际 $recordNo）")
                }
                val contentBytes = contentWords.toLong() * 2
                val recEnd = pos + 8 + contentBytes
                if (recEnd > fileLen) {
                    return ShpScan(header, shapeType, box, fileLenWords, count, pos, false, "记录超出文件长度")
                }
                if (!skipFully(input, contentBytes)) {
                    return ShpScan(header, shapeType, box, fileLenWords, count, pos, false, "记录内容不完整")
                }
                pos = recEnd
                count++
            }
            if (pos != fileLen) {
                return ShpScan(header, shapeType, box, fileLenWords, count, pos, false, "记录区末尾与文件长度不一致")
            }
            if (fileLenWords.toLong() * 2 != fileLen) {
                return ShpScan(header, shapeType, box, fileLenWords, count, pos, false, "头文件长度与文件大小不一致")
            }
            return ShpScan(header, shapeType, box, fileLenWords, count, pos, true, null)
        }
    }

    /** SHX 记录数：`(len-100)/8`，且头 magic/文件长度（50+4N）自洽；否则 -1。 */
    private fun scanShxCount(shxFile: File): Int {
        val len = shxFile.length()
        if (len < 100 || (len - 100) % 8 != 0L) return -1
        val count = ((len - 100) / 8).toInt()
        val header = ByteArray(100)
        FileInputStream(shxFile).use { input ->
            if (!readFully(input, header, 0, 100)) return -1
        }
        if (beInt(header, 0) != ShpRecordEncoder.MAGIC) return -1
        if (beInt(header, 24) != 50 + 4 * count) return -1
        return count
    }

    // ---- 字节/流工具 ----

    private fun readFully(input: InputStream, buf: ByteArray, off: Int, len: Int): Boolean {
        var read = 0
        while (read < len) {
            val n = input.read(buf, off + read, len - read)
            if (n <= 0) return false
            read += n
        }
        return true
    }

    private fun readFullyOrThrow(input: InputStream, buf: ByteArray, off: Int, len: Int) {
        if (!readFully(input, buf, off, len)) throw IOException("流提前结束")
    }

    private fun skipFully(input: InputStream, length: Long): Boolean {
        var remaining = length
        val sink = ByteArray(64 * 1024)
        while (remaining > 0) {
            val n = input.read(sink, 0, minOf(sink.size.toLong(), remaining).toInt())
            if (n <= 0) return false
            remaining -= n
        }
        return true
    }

    private fun skipFullyOrThrow(input: InputStream, length: Long) {
        if (!skipFully(input, length)) throw IOException("流提前结束（skip）")
    }

    /** 比较两文件 `[from, to)` 区间是否逐字节相同（流式，不整读）。 */
    private fun sameRange(a: File, b: File, from: Long, to: Long): Boolean {
        if (to < from) return false
        val len = (to - from).toInt()
        val bufA = ByteArray(64 * 1024)
        val bufB = ByteArray(64 * 1024)
        FileInputStream(a).use { inA ->
            FileInputStream(b).use { inB ->
                skipFullyOrThrow(inA, from)
                skipFullyOrThrow(inB, from)
                var left = len
                while (left > 0) {
                    val chunk = minOf(bufA.size, left)
                    if (!readFully(inA, bufA, 0, chunk) || !readFully(inB, bufB, 0, chunk)) return false
                    for (i in 0 until chunk) if (bufA[i] != bufB[i]) return false
                    left -= chunk
                }
            }
        }
        return true
    }

    private fun isDirectChildDir(dirName: String, dir: File): Boolean {
        if (dirName.isBlank() || dirName.startsWith(".") || dirName.startsWith(LayerFileNaming.TEMP_DIR_PREFIX)) return false
        if (dirName.contains('/') || dirName.contains('\\')) return false
        if (!dataRoot.isDirectory) return false
        return runCatching {
            dir.canonicalFile.parentFile?.canonicalPath == dataRoot.canonicalPath
        }.getOrDefault(false)
    }

    private fun formatIsoOffset(millis: Long): String =
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).format(Date(millis))

    private fun reject(dirName: String, error: EditGeometry): Outcome.Rejected {
        log("追加被拒 dir=$dirName code=${error.code} reason=${error.message}")
        return Outcome.Rejected(error)
    }

    private fun log(message: String) {
        runCatching { android.util.Log.i(TAG, message) }
    }

    private fun beInt(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)

    private fun leInt(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)

    private fun writeLeInt(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v shr 8) and 0xFF).toByte()
        b[off + 2] = ((v shr 16) and 0xFF).toByte()
        b[off + 3] = ((v shr 24) and 0xFF).toByte()
    }

    companion object {
        const val TAG = "XC_Append"
        private const val BAK_PREFIX = ".bak-"
        private const val JOURNAL_PREFIX = ".swap-"
        private const val JOURNAL_SUFFIX = ".json"

        private val journalJson = Json { ignoreUnknownKeys = true }

        /** 同层并发单飞（进程内）：双击/并发提交第二次直接 `BUSY`。 */
        private val inFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()

        /**
         * 启动/扫描/追加前的残留恢复（幂等）：
         * - 有 journal：`<base>` 在位 → 删残留 `.bak`/`.tmp` + journal；`<base>` 缺失且 `.bak` 在
         *   → `.bak` 回滚为 `<base>`、清 `.tmp` + journal；否则清 `.tmp` + journal；
         * - 无 journal 的 `.tmp-*` 目录：直接清理（隐藏半套，非真相）；
         * - 无 journal 的 `.bak-*`：保守保留（base 名未知，不猜不删；扫描器跳过）。
         */
        fun recoverPendingSwaps(dataRoot: File) {
            if (!dataRoot.isDirectory) return
            val children = dataRoot.listFiles() ?: return
            val journals = children.filter {
                it.isFile && it.name.startsWith(JOURNAL_PREFIX) && it.name.endsWith(JOURNAL_SUFFIX)
            }
            val referencedTmp = HashSet<String>()
            for (jf in journals) {
                val journal = runCatching {
                    journalJson.decodeFromString(SwapJournal.serializer(), jf.readText(Charsets.UTF_8))
                }.getOrNull()
                if (journal == null || !isSafeJournal(journal)) {
                    runCatching { jf.delete() }
                    logRecovery("恢复：坏 journal 已删除 ${jf.name}")
                    continue
                }
                referencedTmp.add(journal.tmp)
                val baseDir = File(dataRoot, journal.base)
                val tmpDir = File(dataRoot, journal.tmp)
                val bakDir = File(dataRoot, journal.bak)
                if (baseDir.exists()) {
                    val bakGone = if (bakDir.exists()) bakDir.deleteRecursively() else true
                    tmpDir.deleteRecursively()
                    if (bakGone && !bakDir.exists()) {
                        runCatching { jf.delete() }
                    }
                    logRecovery("恢复：base=${journal.base} 在位 → 清理残留 bak/tmp（phase=${journal.phase}）")
                } else if (bakDir.exists()) {
                    val rolled = bakDir.renameTo(baseDir)
                    if (rolled) {
                        tmpDir.deleteRecursively()
                        runCatching { jf.delete() }
                        logRecovery("恢复：base=${journal.base} 缺失 → bak 已回滚为原目录（phase=${journal.phase}）")
                    } else {
                        logRecovery("恢复失败：base=${journal.base} bak 回滚 rename 失败，保留 journal 待下次")
                    }
                } else if (tmpDir.exists()) {
                    tmpDir.deleteRecursively()
                    runCatching { jf.delete() }
                    logRecovery("恢复：base=${journal.base} 与 bak 均不存在 → 清理 tmp/journal")
                } else {
                    runCatching { jf.delete() }
                }
            }
            val after = dataRoot.listFiles() ?: return
            for (child in after) {
                if (!child.isDirectory) continue
                if (child.name.startsWith(LayerFileNaming.TEMP_DIR_PREFIX) && child.name !in referencedTmp) {
                    if (child.deleteRecursively()) logRecovery("恢复：清理无 journal 的临时目录 ${child.name}")
                }
            }
        }

        private fun isSafeJournal(journal: SwapJournal): Boolean {
            // tmp/bak 按设计以 "." 开头（.tmp-/.bak- 前缀检查已含）；只有 base 禁止
            // 以 "." 开头（防穿越/防把隐藏目录当图层）。12-21 修复：旧写法把
            // `plain()` 的"不以 . 开头"套在 tmp/bak 上，导致所有合法 journal 被判坏、
            // 恢复流程永不执行（d007 单测实证）。
            fun noTraversal(s: String) = s.isNotBlank() && !s.contains('/') && !s.contains('\\')
            return noTraversal(journal.base) && !journal.base.startsWith(".") &&
                noTraversal(journal.tmp) && journal.tmp.startsWith(LayerFileNaming.TEMP_DIR_PREFIX) &&
                noTraversal(journal.bak) && journal.bak.startsWith(BAK_PREFIX)
        }

        private fun logRecovery(message: String) {
            runCatching { android.util.Log.i(TAG, message) }
        }
    }
}
