package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.core.geometry.EditGeometryCode
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.testsupport.FakeMainDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 阶段 2 主库写回编排单测（T-P2-02~14；纸面 §5.1）。
 *
 * 钉死：单事务（seq/feat/rev/audit 同提交，回滚全回滚）、JONYID 每层独立 seq 删除不复用、
 * rev CAS 防并发、写后回读自检、删除保留照片（不碰文件系统）与 seq。
 */
class MainDbFeatureEditorTest {

    private fun pt(lon: Double, lat: Double) = GeoCoordinate(lat, lon)
    private val polygon = listOf(pt(0.0, 0.0), pt(1.0, 0.0), pt(1.0, 1.0))
    private val line = listOf(pt(0.0, 0.0), pt(1.0, 0.0), pt(1.0, 1.0))
    private val single = listOf(pt(0.0, 0.0))

    private fun setup(
        geomType: String = "POLYGON",
        nameField: String? = "NAME",
    ): Pair<FakeMainDb, Long> {
        val db = FakeMainDb()
        val fields = listOf(FieldDefRow(fieldId = 1, name = "NAME", type = "TEXT", ord = 0))
        val id = db.registerLayer("L", geomType, nameField, "import", fields, "t")
        return db to id
    }

    private fun editor(db: MainDbApi) = MainDbFeatureEditor(
        db = db,
        appVersion = "1.1.0-test",
        device = "jvm",
        now = { "2026-12-23T16:00:00+08:00" },
    )

    // ---- T-P2-02/03 FakeMainDb 新接口 ----

    @Test
    fun `T-P2-02 假实现按 jonyid 读单条_命中与未命中`() {
        val (db, lid) = setup()
        val out = editor(db).append(lid, 0, "NAME", FeatureType.POLYGON, polygon)
        assertTrue(out is MainDbFeatureEditor.Outcome.Appended)
        val stored = db.findFeatureByJonyId(lid, 1L)
        assertNotNull(stored)
        assertEquals(1L, stored!!.jonyid)
        assertNotNull(WkbCodec.decode(stored.geom))
        assertNull(stored.attrs[1L])
        assertNull(db.findFeatureByJonyId(lid, 99L))
    }

    @Test
    fun `T-P2-03 假实现按 jonyid 删并在缺失时返回 false`() {
        val (db, lid) = setup()
        editor(db).append(lid, 0, "NAME", FeatureType.POLYGON, polygon)
        assertTrue(db.deleteFeatureByJonyId(lid, 1L))
        assertEquals(0, db.countFeatures(lid))
        assertEquals(1, db.deleteCalls)
        assertTrue(!db.deleteFeatureByJonyId(lid, 1L))
    }

    // ---- T-P2-04 追加成功（点/线/面）----

    @Test
    fun `T-P2-04 追加面成功_jonyid_seq_audit_rev 同事务`() {
        val (db, lid) = setup()
        val out = editor(db).append(lid, 0, "NAME", FeatureType.POLYGON, polygon)
        assertTrue(out is MainDbFeatureEditor.Outcome.Appended)
        val appended = out as MainDbFeatureEditor.Outcome.Appended
        assertEquals(1L, appended.jonyid)
        assertEquals(1, appended.featureCount)
        assertNull(appended.nameValue)
        // seq：每层独立、allocate 同事务推进
        assertEquals(SeqRow(2, 1), db.readSeq(lid))
        // rev：写前 0 → 写后 1
        assertEquals("1", db.getMeta("rev:$lid"))
        // audit：操作级一条 APPEND，带 jonyid 与 detail
        assertEquals(1, db.audits.size)
        val audit = db.audits[0]
        assertEquals("APPEND", audit.op)
        assertEquals(lid, audit.layerId)
        assertEquals(1L, audit.jonyid)
        assertTrue(audit.detail!!.contains("\"jonyid\":1"))
        assertTrue(audit.detail!!.contains("\"source\":\"hand-draw\""))
        assertEquals("1.1.0-test", audit.appVersion)
        assertEquals("jvm", audit.device)
        assertEquals(1, db.committed)
        assertEquals(0, db.rolledBack)
    }

    @Test
    fun `T-P2-04b 追加点与线成功`() {
        val (dbP, lidP) = setup("POINT")
        val outP = editor(dbP).append(lidP, 0, null, FeatureType.POINT, single)
        assertTrue(outP is MainDbFeatureEditor.Outcome.Appended)
        assertEquals(1, dbP.countFeatures(lidP))

        val (dbL, lidL) = setup("LINE")
        val outL = editor(dbL).append(lidL, 0, "NAME", FeatureType.LINE, line)
        assertTrue(outL is MainDbFeatureEditor.Outcome.Appended)
        assertEquals(1, dbL.countFeatures(lidL))
    }

    // ---- T-P2-05/06 几何拒绝 ----

    @Test
    fun `T-P2-05 类型不符拒绝且零改动`() {
        val (db, lid) = setup("POLYGON")
        val out = editor(db).append(lid, 0, "NAME", FeatureType.POINT, single)
        assertTrue(out is MainDbFeatureEditor.Outcome.Rejected)
        assertEquals(
            EditGeometryCode.TYPE_MISMATCH,
            (out as MainDbFeatureEditor.Outcome.Rejected).error.code,
        )
        assertEquals(0, db.countFeatures(lid))
        assertNull(db.readSeq(lid))
        assertTrue(db.audits.isEmpty())
        assertNull(db.getMeta("rev:$lid"))
    }

    @Test
    fun `T-P2-06 点数不足拒绝（线1点_面2点）`() {
        val (dbL, lidL) = setup("LINE")
        val lineOut = editor(dbL).append(lidL, 0, "NAME", FeatureType.LINE, single)
        assertEquals(
            EditGeometryCode.TOO_FEW_POINTS,
            (lineOut as MainDbFeatureEditor.Outcome.Rejected).error.code,
        )
        val (dbP, lidP) = setup("POLYGON")
        val polyOut = editor(dbP).append(
            lidP, 0, "NAME", FeatureType.POLYGON, listOf(pt(0.0, 0.0), pt(1.0, 0.0))
        )
        assertEquals(
            EditGeometryCode.TOO_FEW_POINTS,
            (polyOut as MainDbFeatureEditor.Outcome.Rejected).error.code,
        )
    }

    // ---- T-P2-07 事务中途失败 ----

    @Test
    fun `T-P2-07 插入抛异常全回滚_seq 不推进_无 audit`() {
        val (db, lid) = setup()
        db.failNextInsert = true
        val out = editor(db).append(lid, 0, "NAME", FeatureType.POLYGON, polygon)
        assertTrue(out is MainDbFeatureEditor.Outcome.Rejected)
        assertEquals(
            EditGeometryCode.IO_ERROR,
            (out as MainDbFeatureEditor.Outcome.Rejected).error.code,
        )
        assertEquals(0, db.countFeatures(lid))
        assertNull(db.readSeq(lid))
        assertTrue(db.audits.isEmpty())
        assertNull(db.getMeta("rev:$lid"))
        assertEquals(1, db.rolledBack)
    }

    // ---- T-P2-08 回读自检失败不静默成功 ----

    @Test
    fun `T-P2-08 写后回读找不到要素_拒绝而非静默成功`() {
        val (db, lid) = setup()
        val hideFind = object : MainDbApi by db {
            override fun findFeatureByJonyId(layerId: Long, jonyid: Long): FeatureRow? = null
        }
        val out = editor(hideFind).append(lid, 0, "NAME", FeatureType.POLYGON, polygon)
        assertTrue(out is MainDbFeatureEditor.Outcome.Rejected)
        val rejected = out as MainDbFeatureEditor.Outcome.Rejected
        assertEquals(EditGeometryCode.IO_ERROR, rejected.error.code)
        assertTrue(rejected.error.message.contains("回读自检"))
    }

    // ---- T-P2-09 删除成功 ----

    @Test
    fun `T-P2-09 删除成功_audit DELETE_保留 seq 不动`() {
        val (db, lid) = setup()
        editor(db).append(lid, 0, "NAME", FeatureType.POLYGON, polygon)
        editor(db).append(lid, 1, "NAME", FeatureType.POLYGON, polygon)
        val seqBefore = db.readSeq(lid)
        assertEquals(SeqRow(3, 2), seqBefore)
        val out = editor(db).delete(lid, expectRev = 2, jonyid = 1L)
        assertTrue(out is MainDbFeatureEditor.Outcome.Deleted)
        val deleted = out as MainDbFeatureEditor.Outcome.Deleted
        assertEquals(1, deleted.featureCount)
        assertEquals(1L, deleted.deletedFid)
        // seq 不动（删除不复用、不回收）
        assertEquals(seqBefore, db.readSeq(lid))
        assertEquals("3", db.getMeta("rev:$lid"))
        assertEquals(3, db.audits.size)
        val audit = db.audits.last()
        assertEquals("DELETE", audit.op)
        assertEquals(1L, audit.jonyid)
        assertEquals(1L, audit.fid)
        assertTrue(audit.detail!!.contains("\"jonyid\":1"))
        assertTrue(audit.detail!!.contains("\"fid\":1"))
        assertNull(db.findFeatureByJonyId(lid, 1L))
        assertNotNull(db.findFeatureByJonyId(lid, 2L))
    }

    @Test
    fun `T-P2-09b 删除带业务名的要素_audit detail 记 name`() {
        val (db, lid) = setup()
        // 预置一条带 NAME=F001 的要素（模拟导入存量）
        db.insertFeatureBatch(
            lid,
            listOf(
                FeatureInsert(
                    jonyid = 1L,
                    geom = WkbCodec.encode(FeatureType.POLYGON, polygon)!!,
                    attrs = mapOf(1L to "F001"),
                    bbox = doubleArrayOf(0.0, 1.0, 0.0, 1.0),
                    createdAt = "t",
                    updatedAt = "t",
                )
            ),
            listOf(MainDbSchema.FeatureColumn(1, "TEXT")),
            false,
        )
        val out = editor(db).delete(lid, expectRev = 0, jonyid = 1L)
        assertTrue(out is MainDbFeatureEditor.Outcome.Deleted)
        assertEquals("F001", (out as MainDbFeatureEditor.Outcome.Deleted).deletedName)
        assertTrue(db.audits.last().detail!!.contains("\"name\":\"F001\""))
    }

    // ---- T-P2-10 删除不存在 ----

    @Test
    fun `T-P2-10 删除不存在 jonyid 拒绝且零改动`() {
        val (db, lid) = setup()
        editor(db).append(lid, 0, "NAME", FeatureType.POLYGON, polygon)
        val before = db.audits.size
        val out = editor(db).delete(lid, expectRev = 1, jonyid = 99L)
        assertTrue(out is MainDbFeatureEditor.Outcome.Rejected)
        assertEquals(
            EditGeometryCode.NOT_FOUND,
            (out as MainDbFeatureEditor.Outcome.Rejected).error.code,
        )
        assertEquals(before, db.audits.size)
        assertEquals(1, db.countFeatures(lid))
        assertEquals("1", db.getMeta("rev:$lid"))
    }

    // ---- T-P2-11 删除事务失败 ----

    @Test
    fun `T-P2-11 删除抛异常回滚_行仍在`() {
        val (db, lid) = setup()
        editor(db).append(lid, 0, "NAME", FeatureType.POLYGON, polygon)
        db.failNextDelete = true
        val out = editor(db).delete(lid, expectRev = 1, jonyid = 1L)
        assertTrue(out is MainDbFeatureEditor.Outcome.Rejected)
        assertEquals(
            EditGeometryCode.IO_ERROR,
            (out as MainDbFeatureEditor.Outcome.Rejected).error.code,
        )
        assertNotNull(db.findFeatureByJonyId(lid, 1L))
        assertEquals(1, db.countFeatures(lid))
        assertEquals(1, db.audits.size) // 仍只有 APPEND
        assertEquals("1", db.getMeta("rev:$lid"))
    }

    // ---- T-P2-12 rev CAS 防并发 ----

    @Test
    fun `T-P2-12 修订号不匹配拒绝_追加与删除都拒且零写入`() {
        val (db, lid) = setup()
        editor(db).append(lid, 0, "NAME", FeatureType.POLYGON, polygon) // rev 0→1
        val auditsBefore = db.audits.size

        val staleAppend = editor(db).append(lid, 0, "NAME", FeatureType.POLYGON, polygon)
        assertTrue(staleAppend is MainDbFeatureEditor.Outcome.Rejected)
        assertEquals(
            EditGeometryCode.CONCURRENT_MODIFIED,
            (staleAppend as MainDbFeatureEditor.Outcome.Rejected).error.code,
        )
        assertEquals(1, db.countFeatures(lid))
        assertEquals("1", db.getMeta("rev:$lid"))
        assertEquals(auditsBefore, db.audits.size)

        val staleDelete = editor(db).delete(lid, expectRev = 5, jonyid = 1L)
        assertTrue(staleDelete is MainDbFeatureEditor.Outcome.Rejected)
        assertEquals(
            EditGeometryCode.CONCURRENT_MODIFIED,
            (staleDelete as MainDbFeatureEditor.Outcome.Rejected).error.code,
        )
        assertEquals(1, db.countFeatures(lid))
        assertEquals(auditsBefore, db.audits.size)

        // 修订号对齐后成功
        val ok = editor(db).delete(lid, expectRev = 1, jonyid = 1L)
        assertTrue(ok is MainDbFeatureEditor.Outcome.Deleted)
        assertEquals("2", db.getMeta("rev:$lid"))
    }

    // ---- T-P2-13 删除不复用 JONYID ----

    @Test
    fun `T-P2-13 删除后再追加_JONYID 不复用`() {
        val (db, lid) = setup()
        editor(db).append(lid, 0, "NAME", FeatureType.POLYGON, polygon) // JONY1
        editor(db).delete(lid, expectRev = 1, jonyid = 1L)
        val out = editor(db).append(lid, 2, "NAME", FeatureType.POLYGON, polygon)
        assertTrue(out is MainDbFeatureEditor.Outcome.Appended)
        assertEquals(2L, (out as MainDbFeatureEditor.Outcome.Appended).jonyid)
        assertEquals(SeqRow(3, 2), db.readSeq(lid))
    }

    // ---- T-P2-14 连续追加 seq 推进与回滚不推进 ----

    @Test
    fun `T-P2-14 两连追加_seq 1到2_失败那次不推进`() {
        val (db, lid) = setup()
        editor(db).append(lid, 0, "NAME", FeatureType.POLYGON, polygon)
        editor(db).append(lid, 1, "NAME", FeatureType.POLYGON, polygon)
        assertEquals(SeqRow(3, 2), db.readSeq(lid))
        db.failNextInsert = true
        val failed = editor(db).append(lid, 2, "NAME", FeatureType.POLYGON, polygon)
        assertTrue(failed is MainDbFeatureEditor.Outcome.Rejected)
        // 回滚：seq 仍 (3,2)，rev 仍 "2"，audit 仍 2 条
        assertEquals(SeqRow(3, 2), db.readSeq(lid))
        assertEquals("2", db.getMeta("rev:$lid"))
        assertEquals(2, db.audits.size)
    }

    // ---- 只读/不可采层拒绝 ----

    @Test
    fun `T-P2-14b 层不存在拒_NOT_COLLECTABLE`() {
        val (db, _) = setup()
        val out = editor(db).append(999L, 0, "NAME", FeatureType.POLYGON, polygon)
        assertTrue(out is MainDbFeatureEditor.Outcome.Rejected)
        assertEquals(
            EditGeometryCode.NOT_COLLECTABLE,
            (out as MainDbFeatureEditor.Outcome.Rejected).error.code,
        )
    }
}
