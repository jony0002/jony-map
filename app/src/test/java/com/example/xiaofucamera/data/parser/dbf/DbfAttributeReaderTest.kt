package com.example.xiaofucamera.data.parser.dbf

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * R2 DBF 随机属性读取：记录定位 + 偏移现场读单条（不缓存全表）。
 * 覆盖：快路径直读、已删记录回退顺序扫、DBF 原序全字段、GBK 编码链。
 */
class DbfAttributeReaderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** 写一个 dBase III dbf：3 个 C 字段，records 逐条给（首元素为删除标记位真值）。 */
    private fun writeDbf(
        file: File,
        fieldSpecs: List<Triple<String, Char, Int>>,
        records: List<Pair<Boolean, List<String?>>>, // (已删, 字段值)
        ldid: Int = 0,
    ) {
        val headerLength = 32 + 32 * fieldSpecs.size + 1
        val recordLength = 1 + fieldSpecs.sumOf { it.third }
        val out = java.io.ByteArrayOutputStream()
        out.write(byteArrayOf(0x03, 0x63, 0x0C, 0x1F)) // 版本 + 日期
        fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
        fun le32(v: Int) = byteArrayOf(
            v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()
        )
        out.write(le32(records.size))
        out.write(le16(headerLength))
        out.write(le16(recordLength))
        repeat(16) { out.write(0) } // 12-27 保留
        out.write(0)               // 28 事务一致性标志
        out.write(ldid)            // 29 LDID（语言驱动 ID）
        repeat(2) { out.write(0) } // 30-31 保留
        fieldSpecs.forEach { (name, type, len) ->
            val nameBytes = name.toByteArray(Charsets.US_ASCII).copyOf(11)
            out.write(nameBytes)
            out.write(type.code)
            repeat(4) { out.write(0) } // 数据地址
            out.write(len)
            out.write(0) // 小数位
            repeat(14) { out.write(0) } // 保留 + 工作区
        }
        out.write(0x0D)
        val charset = Charsets.ISO_8859_1 // 逐字节写（内容由调用方按 GBK 编码好）
        records.forEach { (deleted, values) ->
            out.write(if (deleted) 0x2A else 0x20)
            values.forEachIndexed { i, v ->
                val buf = ByteArray(fieldSpecs[i].third) { 0x20 }
                if (v != null) {
                    val b = v.toByteArray(Charsets.ISO_8859_1)
                    b.copyInto(buf)
                }
                out.write(buf)
            }
        }
        file.writeBytes(out.toByteArray())
    }

    @Test
    fun `快路径直读 无删除记录`() {
        val f = tmp.newFile("a.dbf")
        writeDbf(
            f,
            listOf(Triple("DM", 'C', 4), Triple("NAME", 'C', 8)),
            listOf(
                false to listOf("0001", "alpha"),
                false to listOf("0002", "beta"),
                false to listOf("0003", "gamma"),
            ),
        )
        val reader = DbfAttributeReader.open(f)
        assertEquals(2, reader.fields.size)
        assertEquals("DM", reader.fields[0].name)
        assertEquals("NAME", reader.fields[1].name)
        assertArrayEquals(
            arrayOf("0002", "beta"),
            reader.readRecord(1),
        )
        assertArrayEquals(
            arrayOf("0003", "gamma"),
            reader.readRecord(2),
        )
    }

    @Test
    fun `已删记录回退顺序扫 有效序号不含删除位`() {
        val f = tmp.newFile("b.dbf")
        writeDbf(
            f,
            listOf(Triple("ID", 'C', 3)),
            listOf(
                false to listOf("r0"),
                true to listOf("del"),
                false to listOf("r1"),
                false to listOf("r2"),
            ),
        )
        val reader = DbfAttributeReader.open(f)
        // 无校验时：序号 1 直读位是删除标记 → 顺序扫得 r1 ✓
        assertArrayEquals(arrayOf("r1"), reader.readRecord(1))
        // ⚠️ 无校验时序号 2 的快路径物理位是 r1（错位）——这正是必须带期望值的原因
        assertArrayEquals(arrayOf("r1"), reader.readRecord(2))
        // 带期望值校验：错位即回退顺序扫 → 正确返回 r2
        assertArrayEquals(arrayOf("r2"), reader.readRecord(2, expectField = 0, expectValue = "r2"))
        assertArrayEquals(arrayOf("r1"), reader.readRecord(1, expectField = 0, expectValue = "r1"))
    }

    @Test
    fun `空值字段返回 null 与纯空格语义`() {
        val f = tmp.newFile("c.dbf")
        writeDbf(
            f,
            listOf(Triple("A", 'C', 3), Triple("B", 'C', 3)),
            listOf(false to listOf("x", null)),
        )
        val reader = DbfAttributeReader.open(f)
        val rec = reader.readRecord(0)
        assertEquals("x", rec[0])
        assertEquals(null, rec[1])
    }

    @Test
    fun `GBK 中文经编码链正确解码`() {
        val f = tmp.newFile("d.dbf")
        // GBK 字节直接按 ISO_8859_1 逐字节落盘（writeDbf 的透传语义）
        val cn = "油茶".toByteArray(java.nio.charset.Charset.forName("GBK"))
            .joinToString("") { it.toInt().and(0xFF).toChar().toString() }
        writeDbf(
            f,
            listOf(Triple("BZ", 'C', 8)),
            listOf(false to listOf(cn)),
        )
        val reader = DbfAttributeReader.open(f)
        assertEquals("油茶", reader.readRecord(0)[0])
    }

    @Test(expected = IllegalArgumentException::class)
    fun `负序号抛参数异常`() {
        val f = tmp.newFile("e.dbf")
        writeDbf(f, listOf(Triple("A", 'C', 2)), listOf(false to listOf("v")))
        DbfAttributeReader.open(f).readRecord(-1)
    }
}
