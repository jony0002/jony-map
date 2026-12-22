package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.testsupport.FakeMainDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 发号器（T-D03：每层独立序列、持久化、删除不复用；T-D01 field_id 不复用）。 */
class SeqAllocatorTest {

    @Test
    fun `T-D03 新层从 1 起且幂等初始化`() {
        val db = FakeMainDb()
        val layerId = db.registerLayer("L", "POLYGON", null, "import", emptyList(), "t")
        SeqAllocator.initIfAbsent(db, layerId)
        SeqAllocator.initIfAbsent(db, layerId)
        assertEquals(1L, SeqAllocator(db, layerId).peek())
    }

    @Test
    fun `T-D03 逐个发号连续推进且 max_used 同步`() {
        val db = FakeMainDb()
        val layerId = db.registerLayer("L", "POINT", null, "import", emptyList(), "t")
        SeqAllocator.initIfAbsent(db, layerId)
        val seq = SeqAllocator(db, layerId)
        assertEquals(1L, seq.allocate())
        assertEquals(2L, seq.allocate())
        assertEquals(3L, seq.peek())
        assertEquals(SeqRow(3, 2), db.readSeq(layerId))
    }

    @Test
    fun `T-D03 批量发号范围连续且 seq 一次推进`() {
        val db = FakeMainDb()
        val layerId = db.registerLayer("L", "POLYGON", null, "import", emptyList(), "t")
        SeqAllocator.initIfAbsent(db, layerId)
        val range = SeqAllocator(db, layerId).allocateRange(5)
        assertEquals(1L..5L, range)
        assertEquals(SeqRow(6, 5), db.readSeq(layerId))
    }

    @Test
    fun `T-D03 各层序列独立（跨层可重复，复合键区分）`() {
        val db = FakeMainDb()
        val a = db.registerLayer("A", "POINT", null, "import", emptyList(), "t")
        val b = db.registerLayer("B", "POINT", null, "import", emptyList(), "t")
        SeqAllocator.initIfAbsent(db, a)
        SeqAllocator.initIfAbsent(db, b)
        SeqAllocator(db, a).allocateRange(3)
        assertEquals(1L, SeqAllocator(db, b).peek())
        assertEquals(4L, SeqAllocator(db, a).peek())
    }

    @Test
    fun `T-D03 删除不复用：seq 只增，回滚也不复用已提交号`() {
        val db = FakeMainDb()
        val layerId = db.registerLayer("L", "POINT", null, "import", emptyList(), "t")
        SeqAllocator.initIfAbsent(db, layerId)
        val seq = SeqAllocator(db, layerId)
        seq.allocateRange(10) // 1..10 已用（模拟随后被删除的要素）
        db.beginTransaction()
        SeqAllocator(db, layerId).allocate() // 11（事务内）
        db.endTransaction(commit = false)    // 回滚：11 未提交可复用（事务语义）
        assertEquals(11L, seq.peek())
        // 已提交的 1..10 绝不复用：next_id=11 只增；maxUsed=10（11 未提交，不算已用）
        assertFalse(db.readSeq(layerId)!!.nextId <= 10)
        assertEquals(SeqRow(11, 10), db.readSeq(layerId))
    }

    @Test
    fun `T-D01 field_id 全库递增不复用`() {
        val db = FakeMainDb()
        val alloc = FieldIdAllocator(db)
        assertEquals(1L, alloc.allocate())
        assertEquals(2L, alloc.allocate())
        assertEquals(2L, alloc.currentMax())
        // 模拟"字段删除后"再发号：不回收
        assertEquals(3L, alloc.allocate())
        assertNull(db.getMeta("not_exist_key"))
        assertTrue(db.getMeta(FieldIdAllocator.META_KEY) == "3")
    }
}
