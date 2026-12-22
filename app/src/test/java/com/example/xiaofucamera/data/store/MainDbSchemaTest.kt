package com.example.xiaofucamera.data.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** DDL 模板（T-D01 幂等/列名 c_；T-D05 两形态 WHERE 同断言集；T-D15 映射还原）。 */
class MainDbSchemaTest {

    private val cols = listOf(
        MainDbSchema.FeatureColumn(1, "TEXT"),
        MainDbSchema.FeatureColumn(2, "REAL"),
        MainDbSchema.FeatureColumn(3, "INTEGER"),
    )

    @Test
    fun `T-D01 固定 DDL 全部幂等（IF NOT EXISTS）`() {
        assertTrue(MainDbSchema.FIXED_DDL.all { it.contains("IF NOT EXISTS") })
        assertTrue(MainDbSchema.FIXED_INDEX_DDL.all { it.contains("IF NOT EXISTS") })
        assertEquals(9, MainDbSchema.FIXED_DDL.size) // meta/layer/field_def/dict/seq/photo_ref/rule/audit/backup_log
    }

    @Test
    fun `T-D01 动态要素表 DDL 幂等且列名=c_fieldId`() {
        for (bboxFallback in listOf(true, false)) {
            val ddls = MainDbSchema.featureTableDdl(7, cols, bboxFallback)
            assertTrue(ddls[0].contains("CREATE TABLE IF NOT EXISTS feat_7"))
            assertTrue(ddls[0].contains("c_1 TEXT"))
            assertTrue(ddls[0].contains("c_2 REAL"))
            assertTrue(ddls[0].contains("c_3 INTEGER"))
            assertTrue(ddls[0].contains("jonyid INTEGER NOT NULL"))
            assertTrue(ddls[0].contains("geom BLOB NOT NULL"))
            assertTrue(ddls[0].contains("minx REAL NOT NULL DEFAULT 0")) // bbox 列恒加
            assertTrue(ddls.any { it.contains("CREATE UNIQUE INDEX IF NOT EXISTS ux_7_jonyid") })
        }
    }

    @Test
    fun `T-D05 rtree 与 bbox 降级 WHERE 同断言集（同序参数）`() {
        val rtree = MainDbSchema.viewportWhere(true, "feat_7", hasBboxColumns = true)
        val bbox = MainDbSchema.viewportWhere(false, "feat_7", hasBboxColumns = true)
        val none = MainDbSchema.viewportWhere(false, "feat_7", hasBboxColumns = false)
        // 参数序一致：maxLon,minLon,maxLat,minLat（两形态 4 个 ?）
        assertEquals(rtree.count { it == '?' }, bbox.count { it == '?' })
        assertEquals(4, bbox.count { it == '?' })
        assertTrue(MainDbSchema.viewportWhereHasArgs(rtree))
        assertTrue(MainDbSchema.viewportWhereHasArgs(bbox))
        assertFalse(MainDbSchema.viewportWhereHasArgs(none))
        // 比较方向同义：要素 bbox ≤/>= 查询 bbox（含于视口即命中）
        assertTrue(rtree.contains("minx<=?") && rtree.contains("maxx>=?"))
        assertTrue(bbox.contains("minx<=?") && bbox.contains("maxx>=?"))
    }

    @Test
    fun `T-D15 类型映射与列还原语义（列名→field_def→业务名，模拟桌面端契约）`() {
        assertEquals("TEXT", MainDbSchema.sqlTypeOf("text"))
        assertEquals("INTEGER", MainDbSchema.sqlTypeOf("INTEGER"))
        assertEquals("REAL", MainDbSchema.sqlTypeOf("double"))
        assertEquals("TEXT", MainDbSchema.sqlTypeOf("DATE")) // DATE 按 TEXT 存 ISO
        // 桌面端契约：c_<field_id> 查 field_def 还原业务名
        val defs = listOf(FieldDefRow(1, "名称", type = "TEXT", ord = 0), FieldDefRow(2, "地类", type = "TEXT", ord = 1))
        val byId = defs.associateBy { it.fieldId }
        assertEquals("名称", byId[1L]!!.name)
        assertEquals("地类", byId[2L]!!.name)
        assertTrue(byId.values.all { MainDbSchema.sqlTypeOf(it.type) == "TEXT" })
    }
}
