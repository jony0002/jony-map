package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.core.layer.LayerDraft
import com.example.xiaofucamera.core.layer.LayerFieldDef
import com.example.xiaofucamera.core.layer.LayerFieldRules
import com.example.xiaofucamera.core.layer.LayerFieldType
import com.example.xiaofucamera.core.layer.ShpMigrationRules
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.testsupport.FakeMainDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 阶段 3 R1（Q-FD-01 / T-FD-05 / T-FD-06）：新建 = 注册主库空层（不建 SHP 文件、不落 data/<层>/）。
 *
 * 口径：校验沿用 `LayerFieldRules.prepareDraft`；单事务内 FieldIdAllocator + registerLayer(source=create)
 * + SeqAllocator.initIfAbsent + audit(CREATE)；失败整体回滚不落半成品。
 */
class MainDbLayerCreatorTest {

    private fun draft(
        name: String = "新建层",
        geom: FeatureType = FeatureType.POLYGON,
        extra: List<LayerFieldDef> = listOf(
            LayerFieldDef(displayName = "地类", type = LayerFieldType.TEXT, length = 20)
        ),
    ) = LayerDraft(name = name, geometryType = geom, fields = LayerFieldRules.defaultFields() + extra)

    @Test
    fun `T-FD-05 createEmptyLayer 成功_层行_字段_空表_seq0_audit CREATE`() {
        val db = FakeMainDb()
        val created = MainDbLayerCreator.createEmptyLayer(
            db, draft(), appVersion = "1.2.0-test", device = "jvm",
            now = { "2026-12-25T10:00:00+08:00" },
        )
        val layer = db.layers.getValue(created.layerId)
        assertEquals("新建层", layer.name)
        assertEquals("POLYGON", layer.geomType)
        assertEquals(4490, layer.srid)
        assertEquals("NAME", layer.nameField)
        assertEquals(MainDbLayerCreator.SOURCE_CREATE, layer.source)
        assertEquals("2026-12-25T10:00:00+08:00", layer.createdAt)

        val defs = db.listFieldDefs(created.layerId)
        assertEquals(listOf("NAME", "F001"), defs.map { it.name })
        assertEquals(listOf("名称", "地类"), defs.map { it.alias })
        assertEquals(listOf("TEXT", "TEXT"), defs.map { it.type })
        assertEquals(listOf(0, 1), defs.map { it.ord })
        assertEquals(listOf(1L, 2L), defs.map { it.fieldId })
        // 系统字段「名称」TEXT 默认 C(254)；用户字段按草稿声明 20
        assertEquals(listOf(254, 20), defs.map { it.length })
        assertEquals("2", db.getMeta(FieldIdAllocator.META_KEY))

        // 空要素表 + seq 0 起点
        assertEquals(0, db.countFeatures(created.layerId))
        assertEquals(SeqRow(nextId = 1, maxUsedId = 0), db.readSeq(created.layerId))
        assertTrue(db.tableNames().contains("feat_${created.layerId}"))

        val audits = db.listAudit(created.layerId, ShpMigrationRules.OP_CREATE)
        assertEquals(1, audits.size)
        val detail = audits[0].detail!!
        assertTrue(detail.contains("\"layer\":\"新建层\""))
        assertTrue(detail.contains("\"geom\":\"POLYGON\""))
        assertTrue(detail.contains("\"srid\":4490"))
        assertTrue(detail.contains("\"nameField\":\"NAME\""))
        assertEquals("1.2.0-test", audits[0].appVersion)
        assertEquals("jvm", audits[0].device)

        assertEquals(1, db.transactions)
        assertEquals(1, db.committed)
        assertEquals(0, db.rolledBack)
        assertEquals(created.layerId, created.layerId)
        assertEquals(2, created.fieldCount)
        assertEquals("NAME", created.nameField)
    }

    @Test
    fun `T-FD-05 同名层拒绝且不新增层与 audit`() {
        val db = FakeMainDb()
        MainDbLayerCreator.createEmptyLayer(db, draft("重名层"), now = { "t" })
        val e = try {
            MainDbLayerCreator.createEmptyLayer(db, draft("重名层"), now = { "t" })
            null
        } catch (e: IllegalArgumentException) {
            e
        }
        assertNotNull(e)
        assertEquals("图层「重名层」已存在", e!!.message)
        assertEquals(1, db.layers.size)
        assertEquals(1, db.audits.size)
        assertEquals(1, db.committed)
    }

    @Test
    fun `T-FD-06 名称与字段非法沿用 prepareDraft 拒绝_不落库`() {
        val db = FakeMainDb()
        // 空名
        val e1 = try {
            MainDbLayerCreator.createEmptyLayer(db, draft("  "), now = { "t" })
            null
        } catch (e: IllegalArgumentException) {
            e
        }
        assertNotNull(e1)
        assertEquals("请输入图层名称", e1!!.message)
        // 无字段（缺系统字段「名称」）
        val e2 = try {
            MainDbLayerCreator.createEmptyLayer(
                db, LayerDraft("无字段", FeatureType.POINT, emptyList()), now = { "t" }
            )
            null
        } catch (e: IllegalArgumentException) {
            e
        }
        assertNotNull(e2)
        assertFalse(e2!!.message.isNullOrBlank())
        // 字段名为保留名（fid）拒绝
        val badField = LayerFieldDef(displayName = "fid", type = LayerFieldType.TEXT, length = 10)
        val e3 = try {
            MainDbLayerCreator.createEmptyLayer(
                db,
                LayerDraft("坏字段", FeatureType.POINT, LayerFieldRules.defaultFields() + badField),
                now = { "t" },
            )
            null
        } catch (e: IllegalArgumentException) {
            e
        }
        assertNotNull(e3)
        assertTrue(e3!!.message!!.contains("保留字段名"))
        // 全部未落库
        assertEquals(0, db.layers.size)
        assertEquals(0, db.audits.size)
        assertEquals(0, db.transactions)
        assertEquals(null, db.getMeta(FieldIdAllocator.META_KEY))
    }
}
