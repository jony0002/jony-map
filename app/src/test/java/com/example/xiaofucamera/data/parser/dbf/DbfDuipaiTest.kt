package com.example.xiaofucamera.data.parser.dbf

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.FileInputStream

/**
 * M1 验收：自研 DbfReader 与桌面端 geopandas/pyogrio 读 D:/data/test.shp
 * 属性表**字节级对拍**（186,239 要素 / 211 字段 / 1GB dbf）。
 *
 * 样本由 tools/dump_shp_attrs.py 生成（前 50 + 随机 20 + TB:油茶×6 /
 * TB:优势树种为果树×4 全量），落在 test resources 的 dbf_duipai_test.json。
 * 本机无 D:/data/test.dbf 时自动跳过（assumeTrue）。
 */
class DbfDuipaiTest {

    private val dbf = File("D:/data/test.dbf")

    @Test
    fun `与 geopandas 属性表逐值对拍`() {
        assumeTrue("本机无 D:/data/test.dbf，跳过对拍", dbf.exists())

        val json = Json
        val stream = javaClass.getResourceAsStream("/dbf_duipai_test.json")!!
        val root = json.parseToJsonElement(stream.bufferedReader().readText()).jsonObject
        val samples = root["samples"]!!.jsonArray.map { it.jsonObject }
        // JSON null（pandas NaN/None）必须还原为 Kotlin null，JsonNull.jsonPrimitive.content 会给 "null"
        fun jStr(o: kotlinx.serialization.json.JsonObject, key: String): String? =
            if (o[key] == null || o[key] is kotlinx.serialization.json.JsonNull) null
            else o[key]!!.jsonPrimitive.content
        assertTrue(samples.isNotEmpty())
        val targetOrdinals = samples.map { jStr(it, "_index")!!.toInt() }.toSet()

        val reader = DbfReader.open({ FileInputStream(dbf) })
        // 关键字段下标（test.dbf 211 字段中的 6 个）
        val cols = listOf("OBJECTID", "BSM", "TBBH", "DLBM", "DLMC", "BEIZHU")
        val idx = cols.map { c ->
            val i = reader.fieldIndexByName(c)
            check(i >= 0) { "字段缺失：$c" }
            i
        }.toIntArray()
        assertEquals(211, reader.header.fields.size)
        assertEquals(186239, reader.header.recordCount)

        val collected = HashMap<Int, Array<String?>>()
        reader.scan(idx) { ordinal, values ->
            if (ordinal in targetOrdinals) collected[ordinal] = values.copyOf()
            true
        }
        // 编码必须落在 GBK（v0.2.1 乱码批复：LDID 0x4D ∈ GBK 集 → GBK 排链首）
        assertEquals("GBK", reader.resolvedCharset!!.name().let { if (it == "GBK" || it == "GB18030") "GBK" else it })

        assertEquals("对拍行数不一致", samples.size, collected.size)
        var checked = 0
        for (s in samples) {
            val ordinal = s["_index"]!!.jsonPrimitive.content.toInt()
            val actual = collected[ordinal] ?: error("行 $ordinal 未取到")
            for ((ci, c) in cols.withIndex()) {
                val expected = jStr(s, c)
                val act = actual[ci]
                if (c == "OBJECTID") {
                    // 数值字段：geopandas int64 ↔ 原样字符串 "    123"
                    assertEquals("row $ordinal $c", expected, act?.trim()?.toIntOrNull()?.toString())
                } else {
                    assertEquals("row $ordinal $c", expected, act)
                }
                checked++
            }
        }
        assertTrue("比对值数为 0", checked > 0)
    }
}
