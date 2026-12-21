package com.example.xiaofucamera.data.writer.shp

import com.example.xiaofucamera.core.layer.LayerFieldDef
import com.example.xiaofucamera.core.layer.LayerFieldRules
import com.example.xiaofucamera.core.layer.LayerFieldType
import com.example.xiaofucamera.testsupport.ShpTestFiles
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * DBF 追加记录纯字节编码器单测（块3，拍板 ③④⑤；B-08 ~ B-12）。
 *
 * 拍板口径钉死：
 * - DBF 头日期（1..3）保留原值，只改 recordCount（4..7）；
 * - 旧记录区逐字节不变；空值全空格（不写 NUL/0/当前日期）；
 * - 旧文件无 0x1A 时只补尾标。
 */
class DbfRecordEncoderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val fields = listOf(
        LayerFieldDef(displayName = "名称", dbfName = "NAME", type = LayerFieldType.TEXT, length = 20),
        LayerFieldDef(displayName = "数量", dbfName = "CNT", type = LayerFieldType.INTEGER, length = 10),
        LayerFieldDef(displayName = "日期", dbfName = "DT", type = LayerFieldType.DATE, length = 8),
    )

    private val dbfSpec = ShpTestFiles.DbfSpec(
        fields = listOf(
            ShpTestFiles.DbfSpec.Field("NAME", 'C', 20),
            ShpTestFiles.DbfSpec.Field("CNT", 'N', 10),
            ShpTestFiles.DbfSpec.Field("DT", 'D', 8),
        ),
        rows = listOf(listOf("甲", "12", "2026-12-21"), listOf("乙", "3", " ")),
    )

    private fun newRecord(name: String? = null, cnt: String? = null, dt: String? = null): ByteArray =
        DbfRecordEncoder.encodeNewRecord(fields, listOf(name, cnt, dt))

    // B-08 新记录编码：首字节 0x20；有值左/右对齐；空值全空格（含日期/数值）
    @Test
    fun `B-08 新记录编码_空值全空格`() {
        val record = newRecord("F0001")
        assertEquals(LayerFieldRules.recordLengthOf(fields), record.size)
        assertEquals(0x20, record[0].toInt() and 0xFF)
        // 名称左对齐 + 右补空格
        assertEquals("F0001", String(record, 1, 5, Charsets.UTF_8))
        for (i in 6 until 21) assertEquals(0x20.toByte(), record[i])
        // 数值空 = 全空格（不写 0）
        for (i in 21 until 31) assertEquals(0x20.toByte(), record[i])
        // 日期空 = 全空格（不写当天日期）
        for (i in 31 until 39) assertEquals(0x20.toByte(), record[i])
        // 有值记录：名称左、数值右
        val full = newRecord("F0002", cnt = "42", dt = "2026-12-21")
        assertEquals("F0002", String(full, 1, 5, Charsets.UTF_8))
        assertEquals("42", String(full, 29, 2, Charsets.US_ASCII))
        assertEquals("20261221", String(full, 31, 8, Charsets.US_ASCII))
        // 超长拒绝（不截断）
        assertThrows(IllegalArgumentException::class.java) { newRecord("一二三四五六七八九十甲乙丙") }
        // 记录号不一致拒绝
        assertThrows(IllegalArgumentException::class.java) {
            DbfRecordEncoder.encodeNewRecord(fields, listOf("F0001"))
        }
    }

    // B-09 layout 校验：头长/记录长/文件长度/尾标
    @Test
    fun `B-09 layout校验`() {
        val file = tmp.newFile("a.dbf")
        ShpTestFiles.writeDbf(file, dbfSpec)
        val layout = DbfRecordEncoder.layoutOfFile(file, fields)
        assertEquals(LayerFieldRules.headerLengthOf(fields.size), layout.headerLength)
        assertEquals(LayerFieldRules.recordLengthOf(fields), layout.recordLength)
        assertEquals(2, layout.recordCount)
        assertEquals(true, layout.hasEof)
        assertEquals(
            (layout.headerLength + 2 * layout.recordLength).toLong(),
            layout.recordsEnd.toLong(),
        )

        // 无尾标（老文件）也接受
        val noEof = tmp.newFile("b.dbf")
        noEof.writeBytes(file.readBytes().dropLast(1).toByteArray())
        val layout2 = DbfRecordEncoder.layoutOfFile(noEof, fields)
        assertFalse(layout2.hasEof)
        assertEquals(layout2.recordsEnd.toLong(), noEof.length())

        // 尾字节不是 0x1A → 拒绝；长度异常 → 拒绝
        val badTail = tmp.newFile("c.dbf")
        val bytes = file.readBytes()
        bytes[bytes.size - 1] = 0x00
        badTail.writeBytes(bytes)
        assertThrows(IllegalArgumentException::class.java) { DbfRecordEncoder.layoutOfFile(badTail, fields) }

        val extra = tmp.newFile("d.dbf")
        extra.writeBytes(file.readBytes() + byteArrayOf(0x20))
        assertThrows(IllegalArgumentException::class.java) { DbfRecordEncoder.layoutOfFile(extra, fields) }

        // 头长度与字段数不符 → 拒绝
        val wrongHeader = tmp.newFile("e.dbf")
        wrongHeader.writeBytes(file.readBytes())
        assertThrows(IllegalArgumentException::class.java) {
            DbfRecordEncoder.layoutOfFile(wrongHeader, fields.dropLast(1))
        }
    }

    // B-10 流式追加：头只改 recordCount（日期保留）、旧记录区逐字节不变、尾部一个 0x1A
    @Test
    fun `B-10 流式追加_头日期保留_旧记录逐字节不变`() {
        val source = tmp.newFile("s.dbf")
        ShpTestFiles.writeDbf(source, dbfSpec)
        val original = source.readBytes()
        val record = newRecord("F0003")

        val target = File(tmp.root, "t.dbf")
        val layout = DbfRecordEncoder.appendRecordToFile(source, target, fields, record)
        assertEquals(2, layout.recordCount)

        val result = target.readBytes()
        assertEquals((layout.recordsEnd + layout.recordLength + 1).toLong(), result.size.toLong())
        // 头：除 recordCount（4..7）外逐字节一致（含头日期 1..3、LDID 29）
        for (i in 0 until 32) {
            if (i in 4..7) continue
            assertEquals("header byte $i", original[i], result[i])
        }
        // recordCount = 3（LE）
        assertEquals(
            3,
            (result[4].toInt() and 0xFF) or ((result[5].toInt() and 0xFF) shl 8) or
                ((result[6].toInt() and 0xFF) shl 16) or ((result[7].toInt() and 0xFF) shl 24),
        )
        // 字段描述符区 + 原记录区逐字节不变
        assertArrayEquals(original.copyOfRange(32, layout.recordsEnd), result.copyOfRange(32, layout.recordsEnd))
        // 新记录落在 recordsEnd
        assertArrayEquals(record, result.copyOfRange(layout.recordsEnd, layout.recordsEnd + layout.recordLength))
        // 恰一个尾标 0x1A
        assertEquals(0x1A, result.last().toInt() and 0xFF)

        // 字节数组版等价
        val viaArray = DbfRecordEncoder.appendRecord(original, fields, record)
        assertArrayEquals(result, viaArray)
    }

    // B-11 旧 DBF 无尾标：只补一个 0x1A，旧记录不变
    @Test
    fun `B-11 旧文件无尾标只补尾标`() {
        val source = tmp.newFile("n.dbf")
        ShpTestFiles.writeDbf(source, dbfSpec)
        val noEof = tmp.newFile("n2.dbf")
        val original = source.readBytes().dropLast(1).toByteArray()
        noEof.writeBytes(original)

        val target = File(tmp.root, "n3.dbf")
        DbfRecordEncoder.appendRecordToFile(noEof, target, fields, newRecord("F0002"))
        val result = target.readBytes()
        // 原字节逐字节保留，只有两处合法变化：头 4..7 的 recordCount +1、末尾补一个 0x1A
        assertArrayEquals(original.copyOfRange(0, 4), result.copyOfRange(0, 4))
        assertArrayEquals(original.copyOfRange(8, original.size), result.copyOfRange(8, original.size))
        // recordCount = 原 2 + 1 = 3（LE）
        assertEquals(
            3,
            (result[4].toInt() and 0xFF) or ((result[5].toInt() and 0xFF) shl 8) or
                ((result[6].toInt() and 0xFF) shl 16) or ((result[7].toInt() and 0xFF) shl 24),
        )
        assertEquals(0x1A, result.last().toInt() and 0xFF)
    }

    // B-12 删除标记扫描
    @Test
    fun `B-12 删除标记扫描`() {
        val file = tmp.newFile("d.dbf")
        ShpTestFiles.writeDbf(file, dbfSpec)
        assertFalse(DbfRecordEncoder.hasDeletedRecord(file, fields))

        // 首记录标 0x2A（模拟外部删除）
        val deleted = tmp.newFile("d2.dbf")
        val bytes = file.readBytes()
        bytes[DbfRecordEncoder.layoutOfFile(file, fields).headerLength] = DbfRecordEncoder.DELETED_FLAG.toByte()
        deleted.writeBytes(bytes)
        assertTrue(DbfRecordEncoder.hasDeletedRecord(deleted, fields))

        // 空表恒 false
        val empty = tmp.newFile("d3.dbf")
        ShpTestFiles.writeDbf(empty, ShpTestFiles.DbfSpec(dbfSpec.fields, emptyList()))
        assertFalse(DbfRecordEncoder.hasDeletedRecord(empty, fields))
    }
}
