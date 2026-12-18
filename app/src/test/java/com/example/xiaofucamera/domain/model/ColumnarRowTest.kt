package com.example.xiaofucamera.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 列存属性（r56b）：`ColumnarRow` 必须与旧的 `LinkedHashMap` 在**读语义**上逐项等价，
 * 否则 `LabelRenderer` / `SymbolResolver` / 属性面板会静默变空。
 */
class ColumnarRowTest {

    private fun table(vararg rows: Map<String, String>) =
        ColumnarTable.from(rows.toList()) ?: error("测试数据不该为空")

    @Test
    fun `get 与 keys 与 size 与普通 Map 一致`() {
        val source = mapOf("A" to "x", "B" to "y")
        val row = table(source, mapOf("A" to "z")).row(0)
        assertEquals("x", row["A"])
        assertEquals("y", row["B"])
        assertEquals(2, row.size)
        assertEquals(setOf("A", "B"), row.keys)
        assertEquals(listOf("x", "y"), row.values.toList())
        assertEquals(source, row.toMap())
    }

    @Test
    fun `缺失字段返回 null 且 containsKey 为 false`() {
        val row = table(mapOf("A" to "x"), mapOf("A" to "y", "B" to "z")).row(0)
        assertNull(row["B"])
        assertFalse(row.containsKey("B"))
        assertFalse(row.containsKey("压根没这列"))
        assertEquals(1, row.size)
    }

    @Test
    fun `空串是有值，不是缺失`() {
        val row = table(mapOf("A" to "")).row(0)
        assertEquals("", row["A"])
        assertTrue(row.containsKey("A"))
        assertEquals(1, row.size)
    }

    @Test
    fun `多行共享同一张表，各行互不串味`() {
        val t = table(mapOf("A" to "x", "B" to "y"), mapOf("A" to "p"))
        assertEquals("x", t.row(0)["A"])
        assertEquals("y", t.row(0)["B"])
        assertEquals("p", t.row(1)["A"])
        assertNull(t.row(1)["B"])
    }

    @Test
    fun `字符串池去重：相同值只存一份`() {
        val t = table(
            mapOf("DLMC" to "乔木林地"),
            mapOf("DLMC" to "乔木林地"),
            mapOf("DLMC" to "灌木林地"),
        )
        assertEquals(2, t.pool.size)
        assertTrue(t.row(0)["DLMC"] === t.row(1)["DLMC"])
    }

    @Test
    fun `字段顺序等于首次出现顺序`() {
        val t = table(
            mapOf("B" to "1", "A" to "2"),
            mapOf("C" to "3", "A" to "4"),
        )
        // 表级：整层的字段并集，按首次出现排序
        assertEquals(listOf("B", "A", "C"), t.fields)
        // 行级：只列这一行真有值的字段，顺序仍跟随表级字段顺序（不是"这一行的写入顺序"）
        assertEquals(listOf("B", "A"), t.row(0).keys.toList())
        assertEquals(listOf("A", "C"), t.row(1).keys.toList())
    }

    @Test
    fun `equals 跨存储形态成立（ColumnarRow 与普通 Map）`() {
        val plain = mapOf("A" to "x", "B" to "y")
        val row = table(plain).row(0)
        assertEquals(plain, row)
        assertEquals(row, plain)
        assertEquals(plain.hashCode(), row.hashCode())
    }

    @Test
    fun `equals 按 Map 语义：内容相同即相等，内容不同不相等`() {
        // 同一张表的两行内容一样 → 必须相等（Map 契约；MapFeature 是 data class，
        // 属性表参与 equals，这里若抄"不同行就 false"的近路会破坏 distinct/断言）
        val same = table(mapOf("A" to "x"), mapOf("A" to "x"))
        assertEquals(same.row(0), same.row(1))
        // 内容不同 → 不相等
        val different = table(mapOf("A" to "x"), mapOf("A" to "y"))
        assertFalse(different.row(0) == different.row(1))
    }

    @Test
    fun `全空属性返回 null 表（不造空表）`() {
        assertNull(ColumnarTable.from(listOf(emptyMap(), emptyMap())))
        assertNull(ColumnarTable.from(emptyList()))
    }

    @Test
    fun `列长度与行数不一致时构造即失败`() {
        try {
            // 两列长度不同（2 与 1）：行数无法确定，必须当场炸，不能等到取行时数组越界
            ColumnarTable(listOf("A", "B"), listOf("x"), listOf(IntArray(2), IntArray(1)))
            error("应当抛异常")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("长度"))
        }
    }

    @Test
    fun `字段数与列数不一致时构造即失败`() {
        try {
            ColumnarTable(listOf("A", "B"), listOf("x"), listOf(IntArray(1)))
            error("应当抛异常")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("字段数"))
        }
    }

    @Test
    fun `toMap 与 entries 物化结果一致`() {
        val plain = mapOf("A" to "x", "B" to "y")
        val row = table(plain).row(0)
        assertEquals(plain, row.entries.associate { it.key to it.value })
        assertEquals(plain, row.toMap())
    }
}
