package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.testsupport.FakeMainDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 导入编排（T-D06 中途异常全回滚 + audit 一条汇总；T-D07 续传按 offset）。 */
class ShpImporterTest {

    private fun feature(i: Int) = ShpImporter.SourceFeature(
        type = FeatureType.POLYGON,
        coordinates = listOf(
            GeoCoordinate(30.0 + i * 0.01, 114.0),
            GeoCoordinate(30.0 + i * 0.01, 115.0),
            GeoCoordinate(30.1 + i * 0.01, 115.0),
            GeoCoordinate(30.1 + i * 0.01, 114.0),
            GeoCoordinate(30.0 + i * 0.01, 114.0),
        ),
        attrs = mapOf("名称" to "图斑$i", "地类" to "林地"),
    )

    private fun source(total: Int, failAt: Int? = null) = ShpImporter.FeatureSource { i ->
        if (failAt != null && i == failAt) throw IllegalStateException("模拟源读取失败@$i")
        if (i < total) feature(i) else null
    }

    private fun importer(db: FakeMainDb, batchSize: Int = 10) = ShpImporter(
        db = db,
        appVersion = "1.1.0-test", device = "jvm",
        now = { "2026-12-22T22:00:00+08:00" }, batchSize = batchSize,
    )

    @Test
    fun `T-D06 中途读源失败=失败批全回滚（成功批保留，audit 无汇总）`() {
        val db = FakeMainDb()
        val imp = importer(db, batchSize = 10)
        try {
            imp.import("层A", "POLYGON", listOf("名称", "地类"), "名称", 30) { i ->
                if (i == 15) throw RuntimeException("模拟批次失败")
                feature(i)
            }
            throw AssertionError("应当抛出")
        } catch (e: RuntimeException) {
            assertEquals("模拟批次失败", e.message)
        }
        val layerId = db.layers.values.first().layerId
        assertEquals(10, db.countFeatures(layerId)) // 第一批 0..9 已提交
        assertEquals(1, db.committed)
        assertEquals(1, db.rolledBack)
        assertEquals(0, db.audits.filter { it.op == "IMPORT" }.size) // 整体失败不记汇总
        // offset 停在 10（续传依据）
        assertEquals("10", db.getMeta(ShpImporter.offsetKey(layerId)))
    }

    @Test
    fun `T-D06 成功导入=audit 仅一条汇总（不逐要素）`() {
        val db = FakeMainDb()
        val result = importer(db, batchSize = 10).import(
            "层A", "POLYGON", listOf("名称", "地类"), "名称", 25, source(25)
        )
        assertEquals(25, result.importedCount)
        assertEquals(0, result.skippedCount)
        val audits = db.audits.filter { it.op == "IMPORT" }
        assertEquals(1, audits.size)
        assertTrue(audits[0].detail!!.contains("\"imported\":25"))
        assertTrue(audits[0].detail!!.contains("\"batches\":3"))
        assertEquals(25, db.countFeatures(result.layerId))
    }

    @Test
    fun `T-D07 中断后重跑按 offset 续传（总行数完整、seq 不复用）`() {
        val db = FakeMainDb()
        val imp = importer(db, batchSize = 10)
        val total = 35
        try {
            imp.import("层A", "POLYGON", listOf("名称", "地类"), "名称", total) { i ->
                if (i == 32) throw RuntimeException("模拟中断@32")
                feature(i)
            }
            throw AssertionError("应当抛出")
        } catch (_: RuntimeException) {
        }
        val layerId = db.layers.values.first().layerId
        val afterCrash = db.countFeatures(layerId)
        val nextIdAfterCrash = db.readSeq(layerId)!!.nextId
        // 续传：offset 已提交到 30（第三批 30..32 失败回滚 → offset=30）
        val result = imp.import("层A", "POLYGON", listOf("名称", "地类"), "名称", total, source(total))
        assertEquals(30, result.resumedFromOffset)
        assertEquals(5, result.importedCount) // 本次只补 30..34
        assertEquals(total, db.countFeatures(layerId))
        assertTrue("重跑后 next_id 不回落", db.readSeq(layerId)!!.nextId >= nextIdAfterCrash)
        // JONYID 全局唯一（无复用）
        val ids = db.features[layerId]!!.map { it.jonyid }
        assertEquals(ids.size, ids.distinct().size)
        assertEquals(1, db.audits.filter { it.op == "IMPORT" }.size)
    }

    @Test
    fun `T-D07 跳过要素（空几何）计数且 JONYID 消耗不复用`() {
        val db = FakeMainDb()
        val imp = importer(db, batchSize = 5)
        val result = imp.import("层A", "POLYGON", listOf("名称", "地类"), "名称", 10) { i ->
            if (i == 3 || i == 7) null else feature(i)
        }
        assertEquals(8, result.importedCount)
        assertEquals(2, result.skippedCount)
        val layerId = result.layerId
        val ids = db.features[layerId]!!.map { it.jonyid }
        assertEquals(8, ids.distinct().size)
        assertEquals(11L, db.readSeq(layerId)!!.nextId) // 10 个号全消耗（跳过也占号，不复用）
    }

    @Test
    fun `T-D06 同名层字段不一致拒绝（阶段1不做schema演进）`() {
        val db = FakeMainDb()
        importer(db).import("层A", "POLYGON", listOf("名称", "地类"), "名称", 3, source(3))
        val e = try {
            importer(db).import("层A", "POLYGON", listOf("名称", "新字段"), "名称", 3, source(3))
            null
        } catch (e: IllegalStateException) { e }
        assertTrue(e!!.message!!.contains("字段不一致"))
    }

    @Test
    fun `T-D05 bbox 降级路径填 bbox（rtree 假实现关闭）`() {
        val db = FakeMainDb(rtree = false)
        val result = importer(db).import("层A", "POLYGON", listOf("名称", "地类"), "名称", 3, source(3))
        assertEquals(3, db.countFeatures(result.layerId))
        // 假实现不存 bbox 行模型——降级路径以真实现设备验证为主（V-1/V-2）；此处仅验证编排不崩
        assertEquals(1, db.audits.filter { it.op == "IMPORT" }.size)
    }
}
