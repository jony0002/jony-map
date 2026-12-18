package com.example.xiaofucamera.data.parser.dbf

import java.io.InputStream

/**
 * DBF（dBase III/IV，Shapefile 属性表）文件头与字段描述符。
 *
 * 二进制布局（Xbase 规格）：
 * - 0    版本字节（0x03=dBase III 无备忘，0x30=Visual FoxPro 等）
 * - 1-3  最后更新日期 YYMMDD
 * - 4-7  记录数（LE uint32）
 * - 8-9  头长度（LE uint16，= 32 + 32*字段数 + 1）
 * - 10-11 记录长度（LE uint16，= 1 删除标记 + Σ字段长度）
 * - 12-27 保留
 * - 28   事务一致性标志
 * - 29   编码标记 LDID（语言驱动 ID，编码探测用）
 * - 30-31 保留
 * - 32 起 每字段 32 字节描述符，直到 0x0D 终止符：
 *   0-10 字段名（NUL 填充），11 类型（'C'/'N'/'F'/'D'/'L'/'M'），
 *   12-15 数据地址（忽略），16 长度，17 小数位，18-30 保留，31 工作区 ID
 */
data class DbfHeader(
    val version: Int,
    val recordCount: Int,
    val headerLength: Int,
    val recordLength: Int,
    val ldid: Int,
    val fields: List<DbfField>,
) {
    companion object {
        const val FIXED_HEADER_SIZE = 32
        const val FIELD_DESCRIPTOR_SIZE = 32

        /** 从流中读完整头（消费 headerLength 字节，流停在首记录）。 */
        fun read(input: InputStream): DbfHeader {
            val fixed = readFully(input, FIXED_HEADER_SIZE, "不足 32 字节头")
            val headerLength = readU16(fixed, 8)
            require(headerLength > FIXED_HEADER_SIZE) { "DBF 头长度异常：$headerLength" }
            val descriptorBytes = readFully(input, headerLength - FIXED_HEADER_SIZE, "头不完整")

            val fields = buildList {
                var off = 0
                while (off < descriptorBytes.size && descriptorBytes[off] != 0x0D.toByte()) {
                    require(off + FIELD_DESCRIPTOR_SIZE <= descriptorBytes.size) { "DBF 字段描述符越界" }
                    add(
                        DbfField(
                            name = String(descriptorBytes, off, 11, Charsets.US_ASCII)
                                .substringBefore('\u0000').trim(),
                            type = (descriptorBytes[off + 11].toInt() and 0xFF).toChar(),
                            length = descriptorBytes[off + 16].toInt() and 0xFF,
                            decimalCount = descriptorBytes[off + 17].toInt() and 0xFF,
                            // v0.2.1 乱码修复：保留原始 11 字节名（NUL 填充），
                            // 供 [ShpEncodingDetector.decodeFieldNames] 按降级链重解码；
                            // US_ASCII 的 name 只是回退兜底
                            nameBytes = descriptorBytes.copyOfRange(off, off + 11),
                        )
                    )
                    off += FIELD_DESCRIPTOR_SIZE
                }
            }
            require(fields.isNotEmpty()) { "DBF 无字段描述符" }
            val recordLength = readU16(fixed, 10)
            val declaredSum = 1 + fields.sumOf { it.length }
            // 某些生成器会在记录尾部补字节；以头声明的 recordLength 为准，但差值过大判损坏
            require(recordLength >= declaredSum) {
                "DBF 记录长度 $recordLength 小于字段之和 $declaredSum"
            }
            return DbfHeader(
                version = fixed[0].toInt() and 0xFF,
                recordCount = readU32(fixed, 4),
                headerLength = headerLength,
                recordLength = recordLength,
                ldid = fixed[29].toInt() and 0xFF,
                fields = fields,
            )
        }

        private fun readU16(b: ByteArray, off: Int): Int =
            (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)

        /**
         * Java 8 兼容的定长读满循环。
         *
         * 前实现用 `InputStream.readNBytes`：该方法 Android 13（API 33）才进平台，
         * API 28 真机（Mate 9）上 NoSuchMethodError——「模拟器全绿、真机必挂」的
         * 第二颗 API 版本炸弹（第一颗是 915a2f1 的 isExternalStorageManager）。
         * 读不满时抛出的错误语义与原 readNBytes+require 一致（消息对齐原文案）。
         */
        private fun readFully(input: InputStream, size: Int, what: String): ByteArray {
            val buf = ByteArray(size)
            var off = 0
            while (off < size) {
                val n = input.read(buf, off, size - off)
                require(n > 0) { "DBF 文件过短（$what）" }
                off += n
            }
            return buf
        }

        private fun readU32(b: ByteArray, off: Int): Int =
            (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8) or
                ((b[off + 2].toInt() and 0xFF) shl 16) or ((b[off + 3].toInt() and 0xFF) shl 24)
    }
}

/** DBF 字段描述符。 */
data class DbfField(
    val name: String,
    /** 'C' 文本 / 'N' 'F' 数值 / 'D' 日期 / 'L' 逻辑 / 'M' 备忘（按 C 兜底） */
    val type: Char,
    val length: Int,
    val decimalCount: Int,
    /** 原始 11 字节名（NUL 填充；v0.2.1 乱码修复：按降级链重解码的字节源）。 */
    val nameBytes: ByteArray = ByteArray(0),
)
