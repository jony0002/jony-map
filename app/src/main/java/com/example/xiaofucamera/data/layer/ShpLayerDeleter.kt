package com.example.xiaofucamera.data.layer

import com.example.xiaofucamera.core.geometry.EditGeometry
import com.example.xiaofucamera.core.geometry.EditGeometryCode
import com.example.xiaofucamera.core.layer.CollectAppendRules
import com.example.xiaofucamera.core.layer.LayerFileNaming
import com.example.xiaofucamera.core.layer.LayerFingerprint
import com.example.xiaofucamera.core.layer.LayerSidecar
import com.example.xiaofucamera.data.parser.dbf.DbfHeader
import com.example.xiaofucamera.data.parser.dbf.DbfReader
import com.example.xiaofucamera.data.parser.shp.ShapefileImporter
import com.example.xiaofucamera.data.parser.shp.ShpRecordReader
import com.example.xiaofucamera.data.parser.shp.ShpShapeScanner
import com.example.xiaofucamera.data.writer.shp.DbfRecordEncoder
import com.example.xiaofucamera.data.writer.shp.ShpRecordEncoder
import com.example.xiaofucamera.data.writer.shp.ShxBuilder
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

/**
 * SHP 图层要素删除编排器（12-22 晚拍板：选中图斑/点可删除；一次删 1 条）。
 *
 * 与 [ShpLayerAppender] 同一条安全交换链路（六件组唯一真相，全部在 [dataRoot] 下完成）：
 * 1. 启动恢复 [ShpLayerAppender.recoverPendingSwaps]（幂等）→ 同层并发单飞（第二次 `BUSY`）；
 * 2. 写前指纹 + 磁盘事实采集 → 写前门 [CollectAppendRules.checkWritable]（与追加同一套只读门，
 *    只读/文件组不一致/记录不一致/含删除记录/缺 cpg/非 UTF-8 等一律拒绝，不改任何文件）；
 * 3. 下标门：`0 <= featureIndex < shp 实际记录数`；
 * 4. 临时目录 `data/.tmp-<uuid>/` 写全六件：
 *    - .shp：头补丁（文件长度 + 剩余要素 bbox）+ 剩余记录**重编号**（1..N-1，内容字节不变）；
 *    - .shx：[ShxBuilder.rebuild] 重建；
 *    - .dbf：头 `recordCount-1`（LE@4），记录区跳过被删记录，其余字节原样，尾 0x1A；
 *    - prj/cpg 原样；sidecar 仅 `updatedAt`（要素数不落 sidecar，featureCount 权威在 shp/dbf）；
 * 5. 回读自检（probe / ShpRecordReader / SHX / DbfHeader / DbfReader / LayerFeatureIndexer /
 *    剩余记录内容逐一比对 / 剩余名称逐一比对）；
 * 6. 提交前指纹复检（外部改动 → `FILE_CHANGED`，清临时不覆盖）；
 * 7. 目录交换（journal prepared→bak→完成，与追加共用同一 journal 格式与恢复逻辑）；
 * 8. 成功返回 [Outcome.Deleted]（调用方负责重建内存层 + `featureCount-1` + 缓存失效 + 清选中）。
 *
 * 大文件策略：shp/dbf 均流式复制（不整文件读入内存）。
 */
class ShpLayerDeleter(
    private val dataRoot: File,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val hooks: Hooks = Hooks(),
) {

    /** 测试注入点（与 [ShpLayerAppender.Hooks] 同形）。 */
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
        data class Deleted(
            val dirName: String,
            /** 被删除的要素下标（0 起，调用入参回传）。 */
            val deletedIndex: Int,
            /** 删除后总要素数。 */
            val featureCount: Int,
            val shpPath: String,
            val updatedSidecar: LayerSidecar,
            val elapsedMs: Long,
        ) : Outcome()

        data class Rejected(val error: EditGeometry) : Outcome()
    }

    /** 删除 1 条要素（`featureIndex` 0 起，与点选/属性页同一套下标口径）。 */
    fun delete(dirName: String, featureIndex: Int): Outcome {
        val startMs = System.currentTimeMillis()
        if (!deleterInFlight.add(dirName)) {
            return reject(dirName, EditGeometry(EditGeometryCode.BUSY, "该图层正在写入，请稍候"))
        }
        try {
            ShpLayerAppender.recoverPendingSwaps(dataRoot)
            val dir = File(dataRoot, dirName)
            if (!isDirectChildDir(dirName, dir)) {
                return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "图层目录非法"))
            }
            return deleteLocked(dirName, dir, featureIndex, startMs)
        } catch (e: Exception) {
            log("删除异常 dir=$dirName：${e.message ?: e.javaClass.simpleName}")
            return reject(dirName, EditGeometry(EditGeometryCode.IO_ERROR, "删除失败：${e.message ?: e.javaClass.simpleName}"))
        } finally {
            deleterInFlight.remove(dirName)
        }
    }

    private fun deleteLocked(
        dirName: String,
        dir: File,
        featureIndex: Int,
        startMs: Long,
    ): Outcome {
        if (!dir.isDirectory) {
            return reject(dirName, EditGeometry(EditGeometryCode.FILE_CHANGED, "图层目录不存在或已被移除"))
        }
        val names = LayerFileNaming.groupFileNames(dirName)
        val sidecarFile = File(dir, LayerFileNaming.sidecarName(dirName))
        val sidecar = runCatching { LayerSidecar.decode(sidecarFile.readText(Charsets.UTF_8)) }.getOrNull()
            ?: return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "图层 sidecar 不可读（只读）"))

        // 1) 写前指纹（提交前还会再检一次）
        val beforeFingerprint = LayerFingerprint.computeForDir(dir)
            ?: return reject(dirName, EditGeometry(EditGeometryCode.FILE_CHANGED, "图层文件不可读或已被外部修改"))

        // 2) 磁盘事实采集（与追加同一套）
        val shpFile = File(dir, names[0])
        val shxFile = File(dir, names[1])
        val dbfFile = File(dir, names[2])
        if (!shpFile.isFile || !shxFile.isFile || !dbfFile.isFile) {
            return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "文件组不一致（缺 shp/shx/dbf，不修复）"))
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
            ?: return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "文件组不一致（DBF 长度/头/尾标异常，不修复）"))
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

        // 3) 下标门（shp 实际记录数为准）
        val oldCount = shpScan.count
        if (featureIndex < 0 || featureIndex >= oldCount) {
            return reject(
                dirName,
                EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "要素下标越界（$featureIndex，共 $oldCount 条）"),
            )
        }

        // 名称列现值（自检用：剩余记录名称逐一比对）
        val nameField = CollectAppendRules.nameFieldOf(sidecar)
            ?: return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "图层无名称字段（只读）"))
        val nameIdx = probe.dbfSchema.indexOf(nameField)
        if (nameIdx < 0) {
            return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "名称字段不在 DBF 中（只读）"))
        }
        val existingNames = ArrayList<String?>()
        val scanError = runCatching {
            val reader = DbfReader.open({ FileInputStream(dbfFile) }, cpgText)
            reader.scan(intArrayOf(nameIdx)) { _, values ->
                existingNames.add(values[0])
                true
            }
        }.exceptionOrNull()
        if (scanError != null || existingNames.size != oldCount) {
            return reject(dirName, EditGeometry(EditGeometryCode.NOT_COLLECTABLE, "DBF 名称列读取失败（只读）"))
        }

        // 4) 临时目录写全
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
            val remaining = writeTempShp(shpFile, tmpShp, featureIndex)
            val newHeader = remaining.header
            ShxBuilder.rebuild(tmpShp, tmpShx)
            writeTempDbf(dbfFile, tmpDbf, dbfLayout, featureIndex)
            if (File(dir, names[3]).isFile) hooks.copyFile(File(dir, names[3]), File(tempDir, names[3]))
            if (File(dir, names[4]).isFile) hooks.copyFile(File(dir, names[4]), File(tempDir, names[4]))
            hooks.writeBytes(
                File(tempDir, LayerFileNaming.sidecarName(dirName)),
                LayerSidecar.encode(updatedSidecar).toByteArray(Charsets.UTF_8),
            )
            hooks.afterWrite?.invoke(tempDir)

            // 5) 回读自检（reader 即规格）
            selfCheck(
                tempDir = tempDir,
                dirName = dirName,
                names = names,
                sidecar = sidecar,
                updatedSidecar = updatedSidecar,
                originalShp = shpFile,
                originalDbf = dbfFile,
                oldCount = oldCount,
                deletedIndex = featureIndex,
                newHeader = newHeader,
                remainingCount = oldCount - 1,
                oldShapeType = shpScan.shapeType,
                oldCpgText = cpgText,
                oldDbfLayout = dbfLayout,
                existingNames = existingNames,
                nameIdx = nameIdx,
            )

            // 6) 提交前钩子 + 指纹复检（外部改动拒绝写回不覆盖）
            hooks.beforeCommit?.invoke()
            val afterFingerprint = LayerFingerprint.computeForDir(dir)
            if (afterFingerprint == null || afterFingerprint != beforeFingerprint) {
                cleanupTemp(tempDir, journalFile)
                return reject(
                    dirName,
                    EditGeometry(EditGeometryCode.FILE_CHANGED, "图层文件已被外部修改，请重试"),
                )
            }

            // 7) 目录交换（与追加同一 journal 协议）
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
                log("删除失败 dir=$dirName：新目录就位失败，回滚=${if (rolledBack) "成功" else "失败"}")
                return reject(
                    dirName,
                    EditGeometry(
                        EditGeometryCode.IO_ERROR,
                        if (rolledBack) "新图层目录就位失败（已回滚原文件）" else "新图层目录就位失败且回滚失败（请重启应用恢复）",
                    ),
                )
            }
            val bakDeleted = runCatching { bakDir.deleteRecursively() }.getOrDefault(false)
            if (bakDeleted || !bakDir.exists()) {
                runCatching { journalFile.delete() }
            } else {
                log("删除成功但备份目录清理失败，保留 journal 待启动恢复：${bakDir.name}")
            }
            val elapsed = System.currentTimeMillis() - startMs
            log(
                "删除成功 dir=$dirName feature=${featureIndex} 剩余=${oldCount - 1} " +
                    "shpContent=${remaining.totalContentBytes}B elapsed=${elapsed}ms"
            )
            return Outcome.Deleted(
                dirName = dirName,
                deletedIndex = featureIndex,
                featureCount = oldCount - 1,
                shpPath = shpFile.absolutePath,
                updatedSidecar = updatedSidecar,
                elapsedMs = elapsed,
            )
        } catch (e: Exception) {
            if (swapStarted && !dir.exists() && bakDir.exists()) {
                val rolledBack = runCatching { hooks.rename(bakDir, dir) }.getOrDefault(false)
                log("删除失败回滚 dir=$dirName：bak→base ${if (rolledBack) "成功" else "失败"}")
            }
            cleanupTemp(tempDir, journalFile)
            val message = e.message ?: e.javaClass.simpleName
            log("删除失败 dir=$dirName：$message")
            return reject(dirName, EditGeometry(EditGeometryCode.IO_ERROR, "删除失败：$message"))
        }
    }

    // ---- 临时目录写入 ----

    private data class RemainingShp(val header: ByteArray, val totalContentBytes: Int)

    /**
     * 写临时 .shp：头补丁（文件长度 + 剩余要素 bbox 并集；无剩余 → 全 0 bbox 与空层口径一致）
     * + 剩余记录重编号（1..N-1），被删记录跳过，其余记录内容字节不变。
     */
    private fun writeTempShp(original: File, target: File, deletedIndex: Int): RemainingShp {
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        var hasRemaining = false
        var totalContentBytes = 0
        // 先扫一遍：算剩余 bbox 与新文件长度
        FileInputStream(original).use { input ->
            val buffered = BufferedInputStream(input, 64 * 1024)
            skipFullyOrThrow(buffered, ShpRecordEncoder.HEADER_BYTES.toLong())
            val recHeader = ByteArray(8)
            var index = 0
            while (readFully(buffered, recHeader, 0, 8)) {
                val contentBytes = beInt(recHeader, 4) * 2
                if (index != deletedIndex) {
                    val content = ByteArray(contentBytes)
                    if (!readFully(buffered, content, 0, contentBytes)) {
                        throw IOException("原 .shp 记录区提前结束")
                    }
                    val box = contentBoxOf(content)
                    if (box != null) {
                        hasRemaining = true
                        if (box.minX < minX) minX = box.minX
                        if (box.minY < minY) minY = box.minY
                        if (box.maxX > maxX) maxX = box.maxX
                        if (box.maxY > maxY) maxY = box.maxY
                    }
                    totalContentBytes += 8 + contentBytes
                } else {
                    if (!skipFully(buffered, contentBytes.toLong())) {
                        throw IOException("原 .shp 记录内容不完整")
                    }
                }
                index++
            }
        }
        val newFileBytes = ShpRecordEncoder.HEADER_BYTES + totalContentBytes
        val header = ByteArray(ShpRecordEncoder.HEADER_BYTES)
        FileInputStream(original).use { readFullyOrThrow(it, header, 0, ShpRecordEncoder.HEADER_BYTES) }
        val newHeader = header.copyOf().also {
            writeBeInt(it, 24, (newFileBytes / 2).toInt())
            val box = if (hasRemaining) {
                ShpRecordEncoder.Box(minX, minY, maxX, maxY)
            } else {
                ShpRecordEncoder.Box(0.0, 0.0, 0.0, 0.0)
            }
            writeLeDouble(it, 36, box.minX)
            writeLeDouble(it, 44, box.minY)
            writeLeDouble(it, 52, box.maxX)
            writeLeDouble(it, 60, box.maxY)
        }
        hooks.writeBytes(target, newHeader)
        // 再流一遍：写剩余记录（重编号）
        FileInputStream(original).use { input ->
            val buffered = BufferedInputStream(input, 64 * 1024)
            skipFullyOrThrow(buffered, ShpRecordEncoder.HEADER_BYTES.toLong())
            FileOutputStream(target, true).use { out ->
                val recHeader = ByteArray(8)
                var newRecordNo = 1
                var index = 0
                while (readFully(buffered, recHeader, 0, 8)) {
                    val contentBytes = beInt(recHeader, 4) * 2
                    if (index != deletedIndex) {
                        val content = ByteArray(contentBytes)
                        if (!readFully(buffered, content, 0, contentBytes)) {
                            throw IOException("原 .shp 记录区提前结束")
                        }
                        out.write(ShpRecordEncoder.encodeRecordHeader(newRecordNo, contentBytes))
                        out.write(content)
                        newRecordNo++
                    } else {
                        if (!skipFully(buffered, contentBytes.toLong())) {
                            throw IOException("原 .shp 记录内容不完整")
                        }
                    }
                    index++
                }
            }
        }
        return RemainingShp(newHeader, totalContentBytes)
    }

    /** 写临时 .dbf：头 `recordCount-1`（其余字节原样），记录区跳过被删记录，尾 0x1A。 */
    private fun writeTempDbf(original: File, target: File, layout: DbfRecordEncoder.Layout, deletedIndex: Int) {
        val header = ByteArray(layout.headerLength)
        FileInputStream(original).use { readFullyOrThrow(it, header, 0, layout.headerLength) }
        hooks.writeBytes(target, header.copyOf().also { writeLeInt(it, 4, layout.recordCount - 1) })
        FileInputStream(original).use { input ->
            skipFullyOrThrow(input, layout.headerLength.toLong())
            FileOutputStream(target, true).use { out ->
                val record = ByteArray(layout.recordLength)
                var index = 0
                var left = layout.recordCount
                while (left > 0) {
                    if (!readFully(input, record, 0, layout.recordLength)) {
                        throw IOException("原 .dbf 记录区提前结束")
                    }
                    if (index != deletedIndex) out.write(record)
                    index++
                    left--
                }
                out.write(DbfRecordEncoder.EOF_MARK)
            }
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
        deletedIndex: Int,
        newHeader: ByteArray,
        remainingCount: Int,
        oldShapeType: Int,
        oldCpgText: String?,
        oldDbfLayout: DbfRecordEncoder.Layout,
        existingNames: List<String?>,
        nameIdx: Int,
    ) {
        val tmpShp = File(tempDir, names[0])
        val tmpShx = File(tempDir, names[1])
        val tmpDbf = File(tempDir, names[2])
        val tmpSidecarFile = File(tempDir, LayerFileNaming.sidecarName(dirName))

        // A) SHP：长度 / 头 / 剩余记录（重编号 + 内容与原记录逐一比对）
        val tmpShpRecords = FileInputStream(tmpShp).use { input ->
            ShpRecordReader.records(input, tmpShp.name).toList()
        }
        val originalRecords = FileInputStream(originalShp).use { input ->
            ShpRecordReader.records(input, originalShp.name).toList()
        }
        val expectRecords = originalRecords.filterIndexed { i, _ -> i != deletedIndex }
        check(tmpShpRecords.size == remainingCount) {
            "自检失败：.shp 剩余记录数 ${tmpShpRecords.size} ≠ $remainingCount"
        }
        val expectedBytes: Long = ShpRecordEncoder.HEADER_BYTES.toLong() +
            tmpShpRecords.sumOf { (ShpRecordEncoder.RECORD_HEADER_BYTES + it.content.size).toLong() }
        check(tmpShp.length() == expectedBytes) {
            "自检失败：新 .shp 长度 ${tmpShp.length()} ≠ 期望 $expectedBytes"
        }
        val header = ByteArray(ShpRecordEncoder.HEADER_BYTES)
        FileInputStream(tmpShp).use { readFullyOrThrow(it, header, 0, ShpRecordEncoder.HEADER_BYTES) }
        check(header.contentEquals(newHeader)) { "自检失败：新 .shp 头与补丁头不一致" }
        check(beInt(header, 24).toLong() * 2 == expectedBytes) { "自检失败：.shp 头文件长度与文件大小不一致" }
        check(leInt(header, 32) == oldShapeType) { "自检失败：shapeType 被改动" }
        tmpShpRecords.forEachIndexed { i, rec ->
            check(rec.content.contentEquals(expectRecords[i].content)) {
                "自检失败：第 ${i + 1} 条记录内容与原记录（跳过被删后）不一致"
            }
        }
        tmpShpRecords.forEachIndexed { i, rec ->
            val expectHeaderStart = if (i == 0) 100L else tmpShpRecords[i - 1].offset + tmpShpRecords[i - 1].content.size
            check(rec.offset - 8 == expectHeaderStart) { "自检失败：第 ${i + 1} 条记录不连续" }
        }

        // B) SHX：条目与 .shp 逐条对得上
        check(tmpShx.length() == 100L + 8L * remainingCount) { "自检失败：.shx 长度异常（${tmpShx.length()}）" }
        val shxBytes = tmpShx.readBytes()
        check(beInt(shxBytes, 0) == ShpRecordEncoder.MAGIC) { "自检失败：.shx magic 非法" }
        check(beInt(shxBytes, 24) == 50 + 4 * remainingCount) { "自检失败：.shx 头文件长度 ≠ 50+4N" }
        tmpShpRecords.forEachIndexed { i, rec ->
            val at = 100 + i * 8
            val offWords = beInt(shxBytes, at)
            val lenWords = beInt(shxBytes, at + 4)
            check(offWords.toLong() * 2 == rec.offset - 8) { "自检失败：.shx 第 ${i + 1} 条偏移与 .shp 不符" }
            check(lenWords * 2 == rec.content.size) { "自检失败：.shx 第 ${i + 1} 条长度与 .shp 不符" }
        }

        // C) DBF：头（除 recordCount）/剩余记录区逐字节/尾标/读链回读
        val tmpDbfHeader = FileInputStream(tmpDbf).use { DbfHeader.read(it) }
        check(tmpDbfHeader.recordCount == remainingCount) { "自检失败：DBF 记录数 ${tmpDbfHeader.recordCount} ≠ $remainingCount" }
        check(tmpDbfHeader.headerLength == oldDbfLayout.headerLength) { "自检失败：DBF 头长度变化" }
        check(tmpDbfHeader.recordLength == oldDbfLayout.recordLength) { "自检失败：DBF 记录长度变化" }
        check(tmpDbfHeader.fields.size == sidecar.fields.size) { "自检失败：DBF 字段数变化" }
        val expectedDbfBytes: Long = (oldDbfLayout.headerLength + remainingCount * oldDbfLayout.recordLength + 1).toLong()
        check(tmpDbf.length() == expectedDbfBytes) { "自检失败：新 .dbf 长度 ${tmpDbf.length()} ≠ $expectedDbfBytes" }
        val tmpDbfBytes = tmpDbf.readBytes()
        check(tmpDbfBytes.last().toInt() and 0xFF == DbfRecordEncoder.EOF_MARK) { "自检失败：新 .dbf 缺尾标 0x1A" }
        val originalDbfBytes = originalDbf.readBytes()
        // 原 DBF 头（除 recordCount）逐字节相同
        check(
            tmpDbfBytes.copyOfRange(0, oldDbfLayout.headerLength).contentEquals(
                originalDbfBytes.copyOfRange(0, oldDbfLayout.headerLength).also {
                    writeLeInt(it, 4, oldDbfLayout.recordCount - 1)
                }
            )
        ) { "自检失败：DBF 头除 recordCount 外被改动" }
        // 剩余记录区逐字节：原 [0,del) + 原 [del+1,end) == 新全记录区
        val beforeDel = oldDbfLayout.headerLength + deletedIndex * oldDbfLayout.recordLength
        val afterDelStart = beforeDel + oldDbfLayout.recordLength
        check(
            tmpDbfBytes.copyOfRange(oldDbfLayout.headerLength, beforeDel)
                .contentEquals(originalDbfBytes.copyOfRange(oldDbfLayout.headerLength, beforeDel))
        ) { "自检失败：被删记录之前的 DBF 记录区被改动" }
        val tailLen = oldDbfLayout.recordsEnd - afterDelStart
        if (tailLen > 0) {
            check(
                tmpDbfBytes.copyOfRange(beforeDel, beforeDel + tailLen)
                    .contentEquals(originalDbfBytes.copyOfRange(afterDelStart, oldDbfLayout.recordsEnd))
            ) { "自检失败：被删记录之后的 DBF 记录区被改动" }
        }
        // DbfReader 回读：剩余名称逐一比对
        val readBack = ArrayList<String?>()
        val reader = DbfReader.open({ FileInputStream(tmpDbf) }, oldCpgText)
        reader.scan(intArrayOf(nameIdx)) { _, values ->
            readBack.add(values[0])
            true
        }
        check(readBack.size == remainingCount) { "自检失败：DbfReader 回读记录数 ${readBack.size} ≠ $remainingCount" }
        val expectNames = existingNames.filterIndexed { i, _ -> i != deletedIndex }
        check(readBack == expectNames) { "自检失败：剩余记录名称列与原值不一致" }

        // D) sidecar 回读一致
        val tmpSidecar = runCatching { LayerSidecar.decode(tmpSidecarFile.readText(Charsets.UTF_8)) }.getOrNull()
        check(tmpSidecar == updatedSidecar) { "自检失败：sidecar 回读不一致" }

        // E) probe / 索引器（读取链回读）
        val probe = ShapefileImporter.probe(tmpShp)
        check(probe.featureCount == remainingCount) { "自检失败：probe 要素数 ${probe.featureCount} ≠ $remainingCount" }
        check(probe.shapeType == oldShapeType) { "自检失败：probe shapeType 变化" }
        check(probe.cpgEncoding == oldCpgText) { "自检失败：.cpg 声明变化" }
        val index = LayerFeatureIndexer.index(tmpShp)
        check(index.recordCount == remainingCount && !index.truncated) { "自检失败：索引器记录数/截断异常" }
    }

    // ---- journal / 清理 / 扫描工具（与 ShpLayerAppender 同口径） ----

    private fun writeJournal(file: File, journal: SwapJournal) {
        hooks.writeBytes(file, journalJson.encodeToString(SwapJournal.serializer(), journal).toByteArray(Charsets.UTF_8))
    }

    private fun cleanupTemp(tempDir: File, journalFile: File) {
        runCatching { if (tempDir.exists()) tempDir.deleteRecursively() }
        runCatching { if (journalFile.exists()) journalFile.delete() }
    }

    private data class ShpScan(
        val headerBytes: ByteArray,
        val shapeType: Int,
        val fileLengthWords: Int,
        val count: Int,
        val valid: Boolean,
        val reason: String?,
    )

    private fun scanShp(shpFile: File): ShpScan {
        val empty = ShpScan(ByteArray(0), 0, 0, 0, false, "未知")
        val fileLen = shpFile.length()
        if (fileLen < ShpRecordEncoder.HEADER_BYTES) return empty.copy(reason = "文件不足 100 字节")
        val header = ByteArray(ShpRecordEncoder.HEADER_BYTES)
        FileInputStream(shpFile).use { raw ->
            val input = BufferedInputStream(raw, 64 * 1024)
            if (!readFully(input, header, 0, header.size)) return empty.copy(reason = "头不完整")
            if (beInt(header, 0) != ShpRecordEncoder.MAGIC) return empty.copy(reason = "magic 非法")
            val fileLenWords = beInt(header, 24)
            val shapeType = leInt(header, 32)
            var count = 0
            var pos = ShpRecordEncoder.HEADER_BYTES.toLong()
            val recHeader = ByteArray(8)
            while (true) {
                val first = input.read()
                if (first < 0) break
                recHeader[0] = first.toByte()
                if (!readFully(input, recHeader, 1, 7)) {
                    return ShpScan(header, shapeType, fileLenWords, count, false, "记录头不完整")
                }
                val recordNo = beInt(recHeader, 0)
                val contentWords = beInt(recHeader, 4)
                if (contentWords <= 0 || contentWords > Int.MAX_VALUE / 2) {
                    return ShpScan(header, shapeType, fileLenWords, count, false, "contentLen 非法")
                }
                if (recordNo != count + 1) {
                    return ShpScan(header, shapeType, fileLenWords, count, false, "recordNo 非连续（期望 ${count + 1}，实际 $recordNo）")
                }
                val contentBytes = contentWords.toLong() * 2
                val recEnd = pos + 8 + contentBytes
                if (recEnd > fileLen) {
                    return ShpScan(header, shapeType, fileLenWords, count, false, "记录超出文件长度")
                }
                if (!skipFully(input, contentBytes)) {
                    return ShpScan(header, shapeType, fileLenWords, count, false, "记录内容不完整")
                }
                pos = recEnd
                count++
            }
            if (pos != fileLen) {
                return ShpScan(header, shapeType, fileLenWords, count, false, "记录区末尾与文件长度不一致")
            }
            if (fileLenWords.toLong() * 2 != fileLen) {
                return ShpScan(header, shapeType, fileLenWords, count, false, "头文件长度与文件大小不一致")
            }
            return ShpScan(header, shapeType, fileLenWords, count, true, null)
        }
    }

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

    /** 记录内容 → bbox（点取 X/Y 自身；线/面取内容自带 box）；判不出返回 null。 */
    private fun contentBoxOf(content: ByteArray): ShpRecordEncoder.Box? {
        if (content.size < 4) return null
        return when (leInt(content, 0)) {
            ShpRecordEncoder.SHAPE_POINT ->
                if (content.size < 20) null
                else {
                    val x = leDouble(content, 4)
                    val y = leDouble(content, 12)
                    ShpRecordEncoder.Box(x, y, x, y)
                }
            ShpRecordEncoder.SHAPE_POLYLINE, ShpRecordEncoder.SHAPE_POLYGON ->
                if (content.size < 36) null
                else ShpRecordEncoder.Box(
                    leDouble(content, 4), leDouble(content, 12),
                    leDouble(content, 20), leDouble(content, 28),
                )
            else -> null
        }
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
        log("删除被拒 dir=$dirName code=${error.code} reason=${error.message}")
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

    private fun leDouble(b: ByteArray, off: Int): Double {
        var v = 0L
        for (i in 7 downTo 0) v = (v shl 8) or (b[off + i].toLong() and 0xFF)
        return Double.fromBits(v)
    }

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

    private fun writeLeDouble(b: ByteArray, off: Int, v: Double) {
        val bits = java.lang.Double.doubleToLongBits(v)
        for (i in 0 until 8) {
            b[off + i] = ((bits shr (8 * i)) and 0xFF).toByte()
        }
    }

    companion object {
        const val TAG = "XC_Append"
        private const val BAK_PREFIX = ".bak-"
        private const val JOURNAL_PREFIX = ".swap-"
        private const val JOURNAL_SUFFIX = ".json"

        private val journalJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

        /** 删除的进程内同层并发单飞（与追加独立；UI 层另有 appendBusy 护栏）。 */
        private val deleterInFlight: MutableSet<String> = ConcurrentHashMap.newKeySet()
    }
}
