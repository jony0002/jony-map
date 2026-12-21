package com.example.xiaofucamera.data.writer.shp

import com.example.xiaofucamera.core.layer.LayerFieldDef
import com.example.xiaofucamera.core.layer.LayerFieldRules
import com.example.xiaofucamera.core.layer.LayerFieldType
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile

/**
 * DBF 追加记录纯字节编码器（块3，2026-12-21 拍板 ③④⑤）。
 *
 * 口径（dBase III，原文件逐字节保留，只追加 1 条记录）：
 * - 头 0..31：**原样**复制（含头日期 1..3、LDID 等），只把 4..7 的 `recordCount` +1；
 * - 字段描述符区（32..headerLength-1，含 `0x0D`）：原样；
 * - 原记录区（headerLength .. headerLength + oldCount×recordLength）：**逐字节**保留（含删除标记/多字节）；
 * - 新记录：首字节 `0x20`（有效），每字段定长 `field.length` 字节：
 *   - 有值（仅名称字段）：TEXT/DICT 按 UTF-8 左对齐、右补 `0x20`；数值右对齐；日期 `YYYYMMDD`；逻辑 `T/F`；
 *   - 空值：**一律 `0x20` 全空格**（含日期/数值/逻辑；不写 NUL、不写 0、不写当前日期）；
 * - 文件尾：新记录之后固定写一个 `0x1A`；旧文件无 `0x1A` 时仅补尾标（旧记录区字节不变）。
 *
 * 校验（不通过抛 [IllegalArgumentException]，调用方在写前门已拦）：
 * - `headerLength == 32 + 32×字段数 + 1`、`recordLength == 1 + Σ字段长度`（不修复、不猜测尾部填充）；
 * - 原文件长度 = `recordsEnd`（无尾标）或 `recordsEnd + 1` 且尾字节 `0x1A`；
 * - 新记录长度 == `recordLength`、首字节非 `0x2A`。
 */
object DbfRecordEncoder {

    const val HEADER_BYTES = 32
    const val EOF_MARK = 0x1A
    const val DELETED_FLAG = 0x2A
    const val ACTIVE_FLAG = 0x20

    data class Layout(
        val headerLength: Int,
        val recordLength: Int,
        val recordCount: Int,
        /** 记录区末尾绝对偏移（= headerLength + recordCount×recordLength），不含尾 0x1A。 */
        val recordsEnd: Int,
        val hasEof: Boolean,
    )

    /** 新记录字节（1 删除标记 + 定长字段区）；空值全空格。 */
    fun encodeNewRecord(fields: List<LayerFieldDef>, values: List<String?>): ByteArray {
        require(values.size == fields.size) { "值数量与字段数不一致" }
        val record = ByteArray(LayerFieldRules.recordLengthOf(fields)) { ACTIVE_FLAG.toByte() }
        var offset = 1
        for (i in fields.indices) {
            val field = fields[i]
            val raw = values[i]?.takeIf { it.isNotEmpty() }
            LayerFieldRules.validateValue(field, raw)?.let { throw IllegalArgumentException(it) }
            if (raw != null) {
                val length = field.length
                when (field.type) {
                    LayerFieldType.TEXT, LayerFieldType.DICT -> {
                        val bytes = raw.toByteArray(Charsets.UTF_8)
                        require(bytes.size <= length) { "字段「${field.displayName}」超长：${bytes.size} > $length" }
                        bytes.copyInto(record, offset)
                    }
                    LayerFieldType.INTEGER, LayerFieldType.DECIMAL -> {
                        val text = raw.toByteArray(Charsets.US_ASCII)
                        require(text.size <= length) { "字段「${field.displayName}」数值超长" }
                        text.copyInto(record, offset + length - text.size)
                    }
                    LayerFieldType.DATE -> {
                        val text = raw.replace("-", "").toByteArray(Charsets.US_ASCII)
                        require(text.size == 8 && length >= 8) { "字段「${field.displayName}」日期长度不合法" }
                        text.copyInto(record, offset)
                    }
                    LayerFieldType.BOOLEAN -> {
                        record[offset] = when (raw) {
                            "T", "true" -> 'T'.code.toByte()
                            "F", "false" -> 'F'.code.toByte()
                            else -> throw IllegalArgumentException("「${field.displayName}」布尔值须为 T / F")
                        }
                    }
                }
            }
            offset += field.length
        }
        return record
    }

    /** 解析并校验 DBF 头 32 字节 + 文件长度（字节数组版）。 */
    fun layoutOf(original: ByteArray, fields: List<LayerFieldDef>): Layout {
        require(original.size >= HEADER_BYTES) { "DBF 头不足 32 字节" }
        val headerLength = leU16(original, 8)
        val recordLength = leU16(original, 10)
        val recordCount = leU32(original, 4)
        require(headerLength == LayerFieldRules.headerLengthOf(fields.size)) {
            "DBF 头长度 $headerLength ≠ ${LayerFieldRules.headerLengthOf(fields.size)}"
        }
        require(recordLength == LayerFieldRules.recordLengthOf(fields)) {
            "DBF 记录长度 $recordLength ≠ ${LayerFieldRules.recordLengthOf(fields)}"
        }
        val endLong = headerLength.toLong() + recordCount.toLong() * recordLength
        require(endLong <= Int.MAX_VALUE) { "DBF 记录区超出 2GB 上限" }
        val recordsEnd = endLong.toInt()
        val hasEof = when {
            original.size == recordsEnd -> false
            original.size == recordsEnd + 1 && original[recordsEnd].toInt() and 0xFF == EOF_MARK -> true
            else -> throw IllegalArgumentException("DBF 文件长度 ${original.size} 与记录区末尾 $recordsEnd 不一致")
        }
        return Layout(headerLength, recordLength, recordCount, recordsEnd, hasEof)
    }

    /** 追加一条记录（字节数组版；单测与中小文件用）。 */
    fun appendRecord(original: ByteArray, fields: List<LayerFieldDef>, newRecord: ByteArray): ByteArray {
        val layout = layoutOf(original, fields)
        require(newRecord.size == layout.recordLength) {
            "新记录长度 ${newRecord.size} ≠ DBF 记录长度 ${layout.recordLength}"
        }
        require(newRecord[0].toInt() and 0xFF != DELETED_FLAG) { "新记录不能是删除标记" }
        val out = ByteArray(layout.recordsEnd + layout.recordLength + 1)
        System.arraycopy(original, 0, out, 0, layout.recordsEnd)
        writeLeInt(out, 4, layout.recordCount + 1)
        System.arraycopy(newRecord, 0, out, layout.recordsEnd, layout.recordLength)
        out[out.size - 1] = EOF_MARK.toByte()
        return out
    }

    /** 解析并校验磁盘 DBF 的布局（读取 32B 头 + 文件长度 + 尾标存在性）。 */
    fun layoutOfFile(file: File, fields: List<LayerFieldDef>): Layout {
        if (!file.isFile) throw IOException("找不到 .dbf：${file.absolutePath}")
        val header = ByteArray(HEADER_BYTES)
        FileInputStream(file).use { input ->
            if (!readFully(input, header, HEADER_BYTES)) throw IllegalArgumentException("DBF 头不足 32 字节")
        }
        val headerLength = leU16(header, 8)
        val recordLength = leU16(header, 10)
        val recordCount = leU32(header, 4)
        require(headerLength == LayerFieldRules.headerLengthOf(fields.size)) {
            "DBF 头长度 $headerLength ≠ ${LayerFieldRules.headerLengthOf(fields.size)}"
        }
        require(recordLength == LayerFieldRules.recordLengthOf(fields)) {
            "DBF 记录长度 $recordLength ≠ ${LayerFieldRules.recordLengthOf(fields)}"
        }
        val endLong = headerLength.toLong() + recordCount.toLong() * recordLength
        require(endLong <= Int.MAX_VALUE) { "DBF 记录区超出 2GB 上限" }
        val recordsEnd = endLong.toInt()
        val fileLength = file.length()
        val hasEof = when {
            fileLength == recordsEnd.toLong() -> false
            fileLength == recordsEnd + 1L -> {
                val eof = RandomAccessFile(file, "r").use { raf ->
                    raf.seek(recordsEnd.toLong())
                    raf.read()
                }
                require(eof == EOF_MARK) { "DBF 尾字节不是 0x1A" }
                true
            }
            else -> throw IllegalArgumentException("DBF 文件长度 $fileLength 与记录区末尾 $recordsEnd 不一致")
        }
        return Layout(headerLength, recordLength, recordCount, recordsEnd, hasEof)
    }

    /**
     * 流式追加：`source` → `target`（不整文件读入内存）。
     *
     * 写 = 原头（recordCount+1）+ 原字段描述符 + 原记录区（逐字节）+ 新记录 + `0x1A`。
     */
    fun appendRecordToFile(
        source: File,
        target: File,
        fields: List<LayerFieldDef>,
        newRecord: ByteArray,
    ): Layout {
        val layout = layoutOfFile(source, fields)
        require(newRecord.size == layout.recordLength) {
            "新记录长度 ${newRecord.size} ≠ DBF 记录长度 ${layout.recordLength}"
        }
        require(newRecord[0].toInt() and 0xFF != DELETED_FLAG) { "新记录不能是删除标记" }
        val header = ByteArray(layout.headerLength)
        FileInputStream(source).use { input ->
            if (!readFully(input, header, layout.headerLength)) throw IllegalArgumentException("DBF 头不完整")
            writeLeInt(header, 4, layout.recordCount + 1)
            BufferedOutputStream(FileOutputStream(target)).use { out ->
                out.write(header)
                // 原记录区：source[headerLength, recordsEnd) 逐字节复制
                val remaining = (layout.recordsEnd - layout.headerLength).toLong()
                val buf = ByteArray(64 * 1024)
                var left = remaining
                while (left > 0) {
                    val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                    if (n <= 0) throw IOException("DBF 记录区提前结束（剩余 $left 字节）")
                    out.write(buf, 0, n)
                    left -= n
                }
                out.write(newRecord)
                out.write(EOF_MARK)
            }
        }
        return layout
    }

    /** 读全部记录首字节判断是否有删除标记 `0x2A`（流式跳过记录体）。 */
    fun hasDeletedRecord(dbfFile: File, fields: List<LayerFieldDef>): Boolean {
        val layout = layoutOfFile(dbfFile, fields)
        if (layout.recordCount == 0) return false
        BufferedInputStream(FileInputStream(dbfFile), 64 * 1024).use { input ->
            if (!skipFully(input, layout.headerLength.toLong())) throw IOException("DBF 头不完整")
            val flag = ByteArray(1)
            for (i in 0 until layout.recordCount) {
                if (!readFully(input, flag, 1)) throw IOException("DBF 记录区提前结束（第 ${i + 1} 条）")
                if (flag[0].toInt() and 0xFF == DELETED_FLAG) return true
                if (!skipFully(input, (layout.recordLength - 1).toLong())) {
                    throw IOException("DBF 记录区提前结束（第 ${i + 1} 条）")
                }
            }
        }
        return false
    }

    private fun readFully(input: java.io.InputStream, buffer: ByteArray, length: Int): Boolean {
        var off = 0
        while (off < length) {
            val n = input.read(buffer, off, length - off)
            if (n <= 0) return false
            off += n
        }
        return true
    }

    private fun skipFully(input: java.io.InputStream, length: Long): Boolean {
        var remaining = length
        val sink = ByteArray(64 * 1024)
        while (remaining > 0) {
            val n = input.read(sink, 0, minOf(sink.size.toLong(), remaining).toInt())
            if (n <= 0) return false
            remaining -= n
        }
        return true
    }

    private fun leU16(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

    private fun leU32(b: ByteArray, off: Int): Int =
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
}
