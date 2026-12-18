package com.example.xiaofucamera.data.parser.dbf

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.charset.Charset

/**
 * DbfReader 行为测试：合成 DBF 字节流（GBK / UTF-8 / 删除标记 / 空值 /
 * 编码降级重试 / 字段子集 / 提前终止）。
 */
class DbfReaderTest {

    /** 构造 dBase III DBF 字节（版本 0x03），字段与记录按给定编码写入。 */
    private fun buildDbf(
        fields: List<Triple<String, Char, Int>>, // name, type, length
        records: List<Pair<Boolean, List<String?>>>, // (deleted, values)
        charset: Charset,
        ldid: Int = 0x00,
    ): ByteArray {
        val headerLen = 32 + fields.size * 32 + 1
        val recordLen = 1 + fields.sumOf { it.third }
        val out = ArrayList<Byte>(headerLen + records.size * recordLen + 1)

        fun le16(v: Int) = listOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte())
        fun le32(v: Int) = listOf(
            (v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(),
            ((v shr 16) and 0xFF).toByte(), ((v shr 24) and 0xFF).toByte()
        )

        out.add(0x03)
        out.addAll(listOf(0x1E.toByte(), 0x0A.toByte(), 0x1F.toByte())) // 2026-10-31
        out.addAll(le32(records.size))
        out.addAll(le16(headerLen))
        out.addAll(le16(recordLen))
        repeat(16) { out.add(0) } // 12-27 保留
        out.add(0)               // 28 事务一致性标志
        out.add(ldid.toByte())   // 29 LDID
        repeat(2) { out.add(0) } // 30-31 保留

        for ((name, type, length) in fields) {
            val nameBytes = name.toByteArray(Charsets.US_ASCII).copyOf(11)
            out.addAll(nameBytes.toList())
            out.add(type.toByte())
            repeat(4) { out.add(0) } // 数据地址
            out.add(length.toByte())
            out.add(0) // 小数位
            repeat(14) { out.add(0) }
        }
        out.add(0x0D)

        for ((deleted, values) in records) {
            out.add(if (deleted) '*'.code.toByte() else ' '.code.toByte())
            for ((i, v) in values.withIndex()) {
                val length = fields[i].third
                val raw = when (v) {
                    null -> ByteArray(length) { 0x20 }
                    else -> {
                        val b = v.toByteArray(charset)
                        require(b.size <= length) { "值超字段宽：$v" }
                        val buf = ByteArray(length) { 0x20 }
                        b.copyInto(buf)
                        buf
                    }
                }
                out.addAll(raw.toList())
            }
        }
        out.add(0x1A)
        return out.toByteArray()
    }

    private fun streamFactory(bytes: ByteArray): () -> java.io.InputStream = {
        ByteArrayInputStream(bytes)
    }

    @Test
    fun `头解析-字段与记录数`() {
        val bytes = buildDbf(
            fields = listOf(Triple("BEIZHU", 'C', 10), Triple("TBBH", 'C', 8)),
            records = listOf(false to listOf("油茶", "0001")),
            charset = Charsets.UTF_8,
        )
        val reader = DbfReader.open(streamFactory(bytes))
        assertEquals(0x03, reader.header.version)
        assertEquals(1, reader.header.recordCount)
        assertEquals(2, reader.header.fields.size)
        assertEquals("BEIZHU", reader.header.fields[0].name)
        assertEquals(10, reader.header.fields[0].length)
    }

    @Test
    fun `GBK 中文按降级链落在 GBK`() {
        val bytes = buildDbf(
            fields = listOf(Triple("DLMC", 'C', 12)),
            records = listOf(false to listOf("乔木林地"), false to listOf("油茶")),
            charset = Charset.forName("GBK"),
        )
        val reader = DbfReader.open(streamFactory(bytes))
        val got = mutableListOf<String?>()
        reader.scan(intArrayOf(reader.fieldIndexByName("DLMC"))) { _, v ->
            got.add(v[0]); true
        }
        // "乔木林地" 的 GBK 字节（C7C4...）首对即非法 UTF-8（C7 后需 10xxxxxx 续字节）→ 必落 GBK
        assertEquals(listOf("乔木林地", "油茶"), got)
        assertEquals(Charset.forName("GBK"), reader.resolvedCharset)
    }

    @Test
    fun `UTF-8 文件首选 UTF-8 成功`() {
        val bytes = buildDbf(
            fields = listOf(Triple("DLMC", 'C', 12)),
            records = listOf(false to listOf("油茶")),
            charset = Charsets.UTF_8,
        )
        val reader = DbfReader.open(streamFactory(bytes))
        var first: String? = null
        reader.scan(intArrayOf(0)) { _, v -> first = v[0]; false } // 立即终止
        assertEquals("油茶", first)
        assertEquals(Charsets.UTF_8, reader.resolvedCharset)
    }

    @Test
    fun `删除标记记录整体跳过且序号连续`() {
        val bytes = buildDbf(
            fields = listOf(Triple("BH", 'C', 3)),
            records = listOf(
                false to listOf("001"),
                true to listOf("999"), // 已删除
                false to listOf("002"),
            ),
            charset = Charsets.US_ASCII,
        )
        val reader = DbfReader.open(streamFactory(bytes))
        val got = mutableListOf<Pair<Int, String?>>()
        reader.scan(intArrayOf(0)) { o, v -> got.add(o to v[0]); true }
        assertEquals(listOf(0 to "001", 1 to "002"), got)
    }

    @Test
    fun `空值返回 null`() {
        val bytes = buildDbf(
            fields = listOf(Triple("A", 'C', 5), Triple("B", 'N', 9)),
            records = listOf(false to listOf(null, null)),
            charset = Charsets.US_ASCII,
        )
        val reader = DbfReader.open(streamFactory(bytes))
        var values: Array<String?>? = null
        reader.scan(null) { _, v -> values = v; false }
        assertNull(values!![0])
        assertNull(values!![1])
    }

    @Test
    fun `全字段扫描顺序与值一致`() {
        val bytes = buildDbf(
            fields = listOf(Triple("C1", 'C', 4), Triple("N1", 'N', 6), Triple("C2", 'C', 8)),
            records = listOf(false to listOf("abcd", "123.5", "xyz")),
            charset = Charsets.US_ASCII,
        )
        val reader = DbfReader.open(streamFactory(bytes))
        var values: Array<String?>? = null
        reader.scan(null) { _, v -> values = v; false }
        assertArrayEquals(arrayOf("abcd", "123.5", "xyz"), values)
    }

    @Test
    fun `非法字节切编码后重扫成功`() {
        // latin-1 高位字节（0xC0 0x80 组合在 UTF-8 非法）→ 应落到 GBK（0xC0 0x80 在 GBK 非法）
        // 直接用 GBK 独有非法 UTF-8 序列 "中文" 的 GBK 字节（D6D0 CEC4）
        val bytes = buildDbf(
            fields = listOf(Triple("TXT", 'C', 8)),
            records = listOf(false to listOf("中文")),
            charset = Charset.forName("GBK"),
            ldid = 0x00,
        )
        val reader = DbfReader.open(streamFactory(bytes))
        var first: String? = null
        reader.scan(intArrayOf(0)) { _, v -> first = v[0]; false }
        assertEquals("中文", first)
        assertEquals(Charset.forName("GBK"), reader.resolvedCharset)
    }

    @Test
    fun `IBM437 永不失败的兜底可达`() {
        // 单字节 0x80：UTF-8 非法（续字节缺失）、GBK 非法（0x80 非合法前导）→ 必落 IBM437（映射 €）
        val bytes = buildDbf(
            fields = listOf(Triple("TXT", 'C', 4)),
            records = listOf(false to listOf("")),
            charset = Charsets.ISO_8859_1,
        )
        val reader = DbfReader.open(streamFactory(bytes))
        var first: String? = null
        reader.scan(intArrayOf(0)) { _, v -> first = v[0]; false }
        assertEquals("Ç", first) // cp437 的 0x80 = Ç
        assertEquals(Charset.forName("IBM437"), reader.resolvedCharset)
    }
}
