package com.example.xiaofucamera.data.parser.dbf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/**
 * v0.2.2 追加批次第 2 件：唯一值字段预检体系单测。
 *
 * 覆盖：预览（有界/空值/已删记录）、精确统计（重复值/空值/唯一）、
 * 以及 500k 记录单字段性能抽测（目标 <10s，证明预检不卡导入）。
 */
class DbfUniqueStatsTest {

    private fun tempDbf(): File =
        File(System.getProperty("java.io.tmpdir"), "dbf_${UUID.randomUUID()}.dbf")

    /** 最小 DBF 写入器（dBase III：无 memo，字符/数值字段均按空格左填充）。 */
    private fun writeDbf(
        file: File,
        fields: List<Triple<String, Char, Int>>,
        rows: List<List<String?>>,
        deletedRows: Set<Int> = emptySet(),
    ) {
        val headerLen = 32 + 32 * fields.size + 1
        val recordLen = 1 + fields.sumOf { it.third }
        val out = ByteArrayOutputStream()
        val head = ByteArray(32)
        head[0] = 0x03
        head[4] = (rows.size and 0xFF).toByte()
        head[5] = ((rows.size shr 8) and 0xFF).toByte()
        head[6] = ((rows.size shr 16) and 0xFF).toByte()
        head[7] = ((rows.size shr 24) and 0xFF).toByte()
        head[8] = (headerLen and 0xFF).toByte()
        head[9] = ((headerLen shr 8) and 0xFF).toByte()
        head[10] = (recordLen and 0xFF).toByte()
        head[11] = ((recordLen shr 8) and 0xFF).toByte()
        head[29] = 0x4D // LDID = 简体中文
        out.write(head)
        fields.forEach { (name, type, len) ->
            val d = ByteArray(32)
            val nb = name.toByteArray(Charsets.US_ASCII)
            nb.copyInto(d, 0, 0, minOf(11, nb.size))
            d[11] = type.code.toByte()
            d[16] = len.toByte()
            out.write(d)
        }
        out.write(0x0D)
        rows.forEachIndexed { index, row ->
            out.write(if (index in deletedRows) '*'.code else ' '.code)
            fields.forEachIndexed { f, (_, _, len) ->
                val v = row.getOrNull(f) ?: ""
                val bytes = v.toByteArray(Charsets.UTF_8)
                val padded = ByteArray(len) { ' '.code.toByte() }
                bytes.copyInto(padded, 0, 0, minOf(len, bytes.size))
                out.write(padded)
            }
        }
        out.write(0x1A)
        file.writeBytes(out.toByteArray())
    }

    @Test
    fun preview_cappedAndIgnoresBlankAndDeleted() {
        val file = tempDbf()
        try {
            val fields = listOf(
                Triple("TBBH", 'C', 8),
                Triple("NAME", 'C', 10),
            )
            // TBBH 只有 3 个值（其中一条已删记录不参与统计）；NAME 全空
            val rows = listOf(
                listOf("1", null),
                listOf("2", null),
                listOf("1", null),
                listOf("3", null),
                listOf("1", null),
            )
            writeDbf(file, fields, rows, deletedRows = setOf(4))
            val preview = DbfUniqueStats.preview(file)
            // 有效记录：1、2、1、3 → 唯一值 1/2/3
            assertEquals(3, preview["TBBH"])
            // 全空字段不计入
            assertEquals(0, preview["NAME"])
        } finally {
            file.delete()
        }
    }

    @Test
    fun exact_detectsDuplicatesAndCountsThem() {
        val file = tempDbf()
        try {
            val fields = listOf(Triple("TBBH", 'C', 8))
            // 6 条记录：196 出现 3 次，其余唯一 → 唯一值 4，重复值 2
            val rows = listOf(
                listOf("196"), listOf("196"), listOf("197"),
                listOf("198"), listOf("196"), listOf("199"),
            )
            writeDbf(file, fields, rows)
            val exact = DbfUniqueStats.exact(file, "TBBH")
            assertEquals(4, exact.uniqueCount)
            assertEquals(6, exact.nonBlankCount)
            assertEquals(2, exact.duplicateCount)
            assertFalse(exact.isUnique)
        } finally {
            file.delete()
        }
    }

    @Test
    fun exact_uniqueFieldPassesAndBlanksAreIgnored() {
        val file = tempDbf()
        try {
            val fields = listOf(Triple("YSDM", 'C', 12))
            val rows = listOf(
                listOf("A1"), listOf(null), listOf("A2"), listOf(""), listOf("A3"),
            )
            writeDbf(file, fields, rows)
            val exact = DbfUniqueStats.exact(file, "YSDM")
            assertEquals(3, exact.uniqueCount)
            assertEquals(3, exact.nonBlankCount) // 空值不进分母
            assertEquals(0, exact.duplicateCount)
            assertTrue(exact.isUnique)
        } finally {
            file.delete()
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun exact_unknownFieldThrows() {
        val file = tempDbf()
        try {
            writeDbf(file, listOf(Triple("A", 'C', 4)), listOf(listOf("x")))
            DbfUniqueStats.exact(file, "不存在")
        } finally {
            file.delete()
        }
    }

    @Test
    fun perf_500k_singleField() {
        val file = tempDbf()
        try {
            val fields = listOf(
                Triple("TBBH", 'C', 12),
                Triple("NAME", 'C', 20),
                Triple("BEIZHU", 'C', 20),
            )
            val n = 500_000
            val rows = (0 until n).map { i ->
                listOf("BH${i % 1578}", "名称${i % 100}", null)
            }
            writeDbf(file, fields, rows)
            val started = System.currentTimeMillis()
            val exact = DbfUniqueStats.exact(file, "TBBH")
            val cost = System.currentTimeMillis() - started
            println("500k 单字段唯一值统计耗时 ${cost}ms（唯一值 ${exact.uniqueCount}）")
            assertEquals(1578, exact.uniqueCount)
            assertEquals(n, exact.nonBlankCount)
            assertTrue("单字段唯一值统计超 10s：${cost}ms", cost < 10_000)
        } finally {
            file.delete()
        }
    }
}
