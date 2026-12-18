package com.example.xiaofucamera.data.parser.dbf

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream

/**
 * 字段唯一值统计（v0.2.2 追加批次第 2 件：唯一值字段预检）。
 *
 * 背景：图斑 ID 字段必须是**唯一值**字段——ID 重复会让归档目录合并、高亮/属性
 * 回查错位（186k 样例 TBBH 唯一值仅 1578/186239）。
 *
 * 两条通道，成本差三个数量级，刻意分开：
 * - [preview]：raw 字节哈希 + 每字段有界 [PREVIEW_CAP]，用于字段列表的「500+」提示。
 *   一旦某字段达到上限即停止跟踪，因此实际只处理前几百条记录，**打开对话框时
 *   现场跑也不卡**（不解码、不建 String）。
 * - [exact]：单字段全量解码（走 [DbfReader] 的编码降级链），返回唯一值与
 *   非空记录数，用于「点确定」前的**硬校验**。单字段一遍流扫，500k 记录
 *   实测 < 10s（见 DbfUniqueStatsTest.perf_500k_singleField）。
 *
 * 语义与 GDAL/桌面端对齐：
 * - 只统计**有效记录**（首字节 '*' 的已删记录跳过）；
 * - 空值（纯空格/NUL/0x1A）**不计入**唯一值、也不计入分母——空值要素本就
 *   不可点选，不应因此把一个正常字段判成重复；
 * - 判定：`唯一值数 < 非空记录数` 即存在重复，重复值数 = 差值。
 *
 * ## r57a G4：布局与空值口径不再自算
 *
 * 字段偏移、字段名（含编码降级链解码）、记录长度一律取自 [DbfSchema.read]，
 * 「哪里算空」共用 [DbfSchema.meaningfulEnd]。此前本类自己累加字段偏移、直接用
 * 头里的 US_ASCII 字段名当键——GBK 中文字段名在字段对话框里查不到预览值
 * （列表用的是解码后的名，预览表用的是乱码名，键对不上）。
 */
object DbfUniqueStats {

    /** 预览上限（显示 500+）。 */
    const val PREVIEW_CAP = 500

    /** 精确统计结果。 */
    data class Exact(
        /** 去重后的非空值个数。 */
        val uniqueCount: Int,
        /** 非空记录数（分母）。 */
        val nonBlankCount: Int,
    ) {
        /** 重复值个数（同一值多出现一次计一个重复）。 */
        val duplicateCount: Int get() = (nonBlankCount - uniqueCount).coerceAtLeast(0)

        /** 是否可作唯一值字段（至少一个非空值且无重复）。 */
        val isUnique: Boolean get() = nonBlankCount > 0 && duplicateCount == 0
    }

    /**
     * 每字段唯一值数预览（有界 [PREVIEW_CAP]）。
     * @param cpgText 同名 .cpg 内容（null = 自动找同目录同名 .cpg）
     * @return 字段名（已按编码链解码，与字段对话框同名）→ min(唯一值数, PREVIEW_CAP)；空值不计。
     */
    fun preview(dbfFile: File, cpgText: String? = null): Map<String, Int> {
        val schema = DbfSchema.read(dbfFile, cpgText)
        val fields = schema.fields
        // null = 该字段已达上限，后续记录不再跟踪（预览成本随记录数快速衰减）
        val sets = arrayOfNulls<HashSet<Long>>(fields.size)
        for (i in fields.indices) sets[i] = HashSet()
        var active = fields.size

        BufferedInputStream(FileInputStream(dbfFile), 256 * 1024).use { input ->
            // 跳过已读过的头（重新读一遍，避免双流定位问题）
            val skip = ByteArray(schema.headerLength)
            var read = 0
            while (read < skip.size) {
                val n = input.read(skip, read, skip.size - read)
                if (n < 0) return emptyMap()
                read += n
            }
            val record = ByteArray(schema.recordLength)
            for (r in 0 until schema.recordCount) {
                if (!readFully(input, record)) break
                if (record[0] == '*'.code.toByte()) continue
                for (i in fields.indices) {
                    val set = sets[i] ?: continue
                    val f = fields[i]
                    val hash = hashTrimmed(record, f.offsetInRecord, f.length)
                    if (hash == EMPTY_HASH) continue
                    set.add(hash)
                    if (set.size >= PREVIEW_CAP) {
                        sets[i] = null
                        active--
                    }
                }
                if (active <= 0) break
            }
        }
        return fields.mapIndexed { i, f ->
            f.name to (sets[i]?.size ?: PREVIEW_CAP)
        }.toMap()
    }

    /**
     * 单字段精确唯一值统计（全量流扫，单字段解码）。
     * @param cpgText 同名 .cpg 编码声明（null = 按 LDID/降级链判，与导入同链）
     * @throws IllegalArgumentException 字段不存在
     */
    fun exact(dbfFile: File, fieldName: String, cpgText: String? = null): Exact {
        val reader = DbfReader.open({ FileInputStream(dbfFile) }, cpgText)
        val idx = reader.fieldIndexByName(fieldName)
        require(idx >= 0) { "字段不存在：$fieldName" }
        val values = HashSet<String>()
        var nonBlank = 0
        reader.scan(intArrayOf(idx)) { _, v ->
            val text = v[0]?.trim()
            if (!text.isNullOrEmpty()) {
                nonBlank++
                values.add(text)
            }
            true
        }
        return Exact(uniqueCount = values.size, nonBlankCount = nonBlank)
    }

    // ---- 内部 ----

    /** 空值哨兵（全空白字段返回它，调用方跳过）。 */
    private const val EMPTY_HASH = 0L

    /** 截断尾部空白后的 FNV-1a 64 哈希；全空白返回 [EMPTY_HASH]。 */
    private fun hashTrimmed(bytes: ByteArray, start: Int, len: Int): Long {
        val end = DbfSchema.meaningfulEnd(bytes, start, len) // 相对终点，-1 = 全空白
        if (end < 0) return EMPTY_HASH
        var h = -0x340d631b7bdddcdbL // FNV-1a 64 offset basis
        for (i in start until start + end) {
            h = h xor (bytes[i].toLong() and 0xFF)
            h *= 0x100000001b3L
        }
        return if (h == 0L) 1L else h
    }

    private fun readFully(input: BufferedInputStream, buffer: ByteArray): Boolean {
        var off = 0
        while (off < buffer.size) {
            val n = input.read(buffer, off, buffer.size - off)
            if (n < 0) return false
            off += n
        }
        return true
    }
}
