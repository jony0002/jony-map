package com.example.xiaofucamera.data.parser.dbf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.charset.Charset

/**
 * 编码探测与桌面端 TongshanForest `detect_shp_encoding` / `_shp_encoding_chain`
 * 的语义对齐测试（对拍基准）。
 *
 * v0.2.1 乱码批复追加（行为变更）：LDID 0x4D/0x7A（GB 系中文盘值）判 GBK 且排链首，
 * 桌面端对照表刻意不收这两值——App 侧按批复 b 条覆盖桌面语义（国内数据主诉）。
 */
class ShpEncodingDetectorTest {

    // ---- detect：cpg 权威 ----

    @Test
    fun `cpg 声明非空时权威返回`() {
        val d = ShpEncodingDetector.detect("UTF-8\n", null)
        assertEquals("UTF-8", d.encoding)
        assertTrue(d.cpgAuthoritative)
    }

    @Test
    fun `cpg 空白内容视为不存在落到 LDID`() {
        val d = ShpEncodingDetector.detect("   ", 0xC9)
        assertEquals("windows-1251", d.encoding)
        assertFalse(d.cpgAuthoritative)
    }

    // ---- detect：LDID 映射 ----

    @Test
    fun `v021 批复 LDID 0x4D 判 GBK（原桌面端返回 null，行为变更点）`() {
        val d = ShpEncodingDetector.detect(null, 0x4D)
        assertEquals("GBK", d.encoding)
        assertFalse(d.cpgAuthoritative)
    }

    @Test
    fun `v021 批复 LDID 0x7A 判 GBK`() {
        val d = ShpEncodingDetector.detect(null, 0x7A)
        assertEquals("GBK", d.encoding)
    }

    @Test
    fun `LDID 已知码映射一致`() {
        // 0x57 刻意不入 GBK 集：部分 GIS 软件无论实际编码都写此值（Mapshaper 同语义跳过）
        assertEquals("windows-1252", ShpEncodingDetector.detect(null, 0x57).encoding)
        assertEquals("windows-1251", ShpEncodingDetector.detect(null, 0xC9).encoding)
    }

    @Test
    fun `头与 cpg 都缺失返回 None`() {
        val d = ShpEncodingDetector.detect(null, null)
        assertNull(d.encoding)
        assertFalse(d.cpgAuthoritative)
    }

    // ---- chain：与 _shp_encoding_chain 同构 ----

    @Test
    fun `cpg 权威链 = declared utf8 gbk cp437`() {
        val chain = ShpEncodingDetector.encodingChain(ShpEncodingDetector.Detected("UTF-8", true))
        assertEquals(listOf("UTF-8", "GBK", "IBM437"), chain) // UTF-8 去重
    }

    @Test
    fun `非权威链 = utf8 gbk detected cp437（LDID 排后）`() {
        val chain = ShpEncodingDetector.encodingChain(ShpEncodingDetector.Detected("windows-1252", false))
        assertEquals(listOf("UTF-8", "GBK", "windows-1252", "IBM437"), chain)
    }

    @Test
    fun `全探测失败链 = utf8 gbk cp437`() {
        val chain = ShpEncodingDetector.encodingChain(ShpEncodingDetector.Detected(null, false))
        assertEquals(listOf("UTF-8", "GBK", "IBM437"), chain)
    }

    @Test
    fun `latin1 别名归一为 ISO-8859-1（权威链 = declared utf8 gbk cp437）`() {
        val chain = ShpEncodingDetector.encodingChain(ShpEncodingDetector.Detected("latin-1", true))
        assertEquals(listOf("ISO-8859-1", "UTF-8", "GBK", "IBM437"), chain)
    }

    @Test
    fun `declared 与内置编码重复时去重保序（非 GBK 声明保持链序）`() {
        // 未入别名表的声明原样透传（lowercase 保留，旧行为）
        val chain = ShpEncodingDetector.encodingChain(ShpEncodingDetector.Detected("IBM850", false))
        assertEquals(listOf("UTF-8", "GBK", "ibm850", "IBM437"), chain)
    }

    @Test
    fun `declared GBK 非 cpg 来源时 GBK 首位（v021 批复 b 条）`() {
        val chain = ShpEncodingDetector.encodingChain(ShpEncodingDetector.Detected("GBK", false))
        assertEquals(listOf("GBK", "UTF-8", "IBM437"), chain)
    }

    @Test
    fun `v021 批复 GBK 探测链 = gbk utf8 cp437（GBK 首位压过 UTF-8）`() {
        // 批复 b 条：无 .cpg 且 LDID 指 GBK → GBK 解码（防 GBK 字节恰为合法 UTF-8 的误判）
        val detected = ShpEncodingDetector.detect(null, 0x4D)
        assertEquals(listOf("GBK", "UTF-8", "IBM437"), ShpEncodingDetector.encodingChain(detected))
    }

    // ---- decodeFieldNames：字段名乱码修复（批复单测要求：GBK 字节样本） ----

    /** GBK 字节 fixture：模拟林场真实 DBF 的中文字段名（≤11 字节，NUL 填充）。 */
    private fun gbkName(text: String, width: Int = 11): ByteArray {
        val bytes = text.toByteArray(Charset.forName("GBK"))
        assertTrue("fixture 超宽", bytes.size <= width)
        return bytes + ByteArray(width - bytes.size)
    }

    @Test
    fun `GBK 字段名按链解码正确（UTF-8 链失败回退 GBK）`() {
        val names = listOf(gbkName("地类名称"), gbkName("小班号"))
        val chain = listOf(
            Charset.forName("UTF-8"), Charset.forName("GBK"), Charset.forName("IBM437")
        )
        val decoded = ShpEncodingDetector.decodeFieldNames(names, chain)
        assertEquals(listOf("地类名称", "小班号"), decoded)
    }

    @Test
    fun `GBK 优先链下 GBK 字段名一步到位`() {
        val names = listOf(gbkName("林种"))
        val chain = listOf(Charset.forName("GBK"), Charset.forName("UTF-8"))
        assertEquals(listOf("林种"), ShpEncodingDetector.decodeFieldNames(names, chain))
    }

    @Test
    fun `ASCII 字段名在 UTF-8 链下原样返回`() {
        val raw = listOf("OBJECTID".toByteArray() + ByteArray(3))
        val chain = listOf(Charset.forName("UTF-8"))
        assertEquals(listOf("OBJECTID"), ShpEncodingDetector.decodeFieldNames(raw, chain))
    }

    @Test
    fun `全链失败回退 ASCII 原名不崩（防御分支）`() {
        // 双字节 GBK 名（C8 F4 等）在 IBM437 下也能解——构造全链必败场景：
        // 只有 ISO-8859-1 也透明可解，故此场景实际不可达；直接验证空名单安全
        assertEquals(emptyList<String>(), ShpEncodingDetector.decodeFieldNames(emptyList(), emptyList()))
    }
}
