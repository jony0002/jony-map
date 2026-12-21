package com.example.xiaofucamera.core.layer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 缓存增量计划单测（块2a-2 §5.1：P-03 ~ P-09）。 */
class LayerCachePlannerTest {

    private fun prev(vararg pairs: Pair<String, String>) =
        pairs.map { LayerCachePlanner.Previous(it.first, it.second) }

    private fun disk(vararg pairs: Pair<String, String>) =
        pairs.map { LayerCachePlanner.Disk(it.first, it.second) }

    @Test
    fun `P-03 新增目录不在缓存中判 UPSERT`() {
        val plan = LayerCachePlanner.plan(emptyList(), disk("A" to "fa", "B" to "fb"))
        assertEquals(listOf("A", "B"), plan.upsert)
        assertTrue(plan.reuse.isEmpty())
        assertTrue(plan.delete.isEmpty())
        assertFalse(plan.rebuildAll)
    }

    @Test
    fun `P-04 目录消失判 DELETE`() {
        val plan = LayerCachePlanner.plan(
            prev("A" to "fa", "B" to "fb"),
            disk("A" to "fa"),
        )
        assertEquals(listOf("B"), plan.delete)
        assertEquals(listOf("A"), plan.reuse)
        assertTrue(plan.upsert.isEmpty())
    }

    @Test
    fun `P-05 指纹未变判 REUSE`() {
        val plan = LayerCachePlanner.plan(
            prev("A" to "fa", "B" to "fb"),
            disk("A" to "fa", "B" to "fb"),
        )
        assertEquals(listOf("A", "B"), plan.reuse)
        assertTrue(plan.upsert.isEmpty())
        assertTrue(plan.delete.isEmpty())
    }

    @Test
    fun `P-06 单层指纹变只重扫该层 其它层仍复用`() {
        val plan = LayerCachePlanner.plan(
            prev("A" to "fa", "B" to "fb", "C" to "fc"),
            disk("A" to "fa", "B" to "fb2", "C" to "fc"),
        )
        assertEquals(listOf("A", "C"), plan.reuse)
        assertEquals(listOf("B"), plan.upsert)
        assertTrue(plan.delete.isEmpty())
    }

    @Test
    fun `P-07 首次启动空缓存全部 UPSERT_空磁盘为空计划`() {
        val all = LayerCachePlanner.plan(emptyList(), disk("A" to "fa", "B" to "fb"))
        assertEquals(listOf("A", "B"), all.upsert)
        assertEquals(2, all.upsert.size)
        val none = LayerCachePlanner.plan(emptyList(), emptyList())
        assertTrue(none.isEmpty)
    }

    @Test
    fun `P-08 计划确定性 输入乱序结果一致`() {
        val p1 = LayerCachePlanner.plan(
            prev("C" to "fc", "A" to "fa", "B" to "fb"),
            disk("B" to "fb2", "C" to "fc", "D" to "fd", "A" to "fa"),
        )
        val p2 = LayerCachePlanner.plan(
            prev("A" to "fa", "B" to "fb", "C" to "fc"),
            disk("A" to "fa", "C" to "fc", "B" to "fb2", "D" to "fd"),
        )
        assertEquals(p1, p2)
        assertEquals(listOf("A", "C"), p1.reuse)
        assertEquals(listOf("B", "D"), p1.upsert)
    }

    @Test
    fun `P-09 schema 版本不符整库重建 不做增量`() {
        val plan = LayerCachePlanner.plan(
            prev("A" to "fa", "B" to "fb", "GONE" to "fg"),
            disk("A" to "fa", "B" to "fb"),
            schemaMatches = false,
        )
        assertTrue(plan.rebuildAll)
        assertTrue(plan.reuse.isEmpty())
        assertEquals(listOf("A", "B"), plan.upsert)
        assertEquals(listOf("GONE"), plan.delete)
    }
}
