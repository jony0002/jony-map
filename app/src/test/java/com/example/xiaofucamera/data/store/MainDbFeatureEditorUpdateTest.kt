package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.core.MapCollectRules
import com.example.xiaofucamera.core.MapSpotKey
import com.example.xiaofucamera.core.PhotoLegacyKeyResolver
import com.example.xiaofucamera.core.SpotPhotoDirectory
import com.example.xiaofucamera.core.geometry.EditGeometryCode
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MainDbLayerMeta
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.SelectedSpot
import com.example.xiaofucamera.testsupport.FakeMainDb
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 阶段 3 G1 属性更新编排单测（T-G1-15~34；纸面 §5.2/§5.3）。
 *
 * 钉死：单字段 UPDATE（只写 c_<fieldId>+updated_at）、rev CAS、单事务（update+meta+audit）、
 * 写后回读自检、失败全回滚、只读层不可编、改 NAME 不动 JONYID/照片键、保存后单层重读刷新 rev。
 */
class MainDbFeatureEditorUpdateTest {

    private fun pt(lon: Double, lat: Double) = GeoCoordinate(lat, lon)
    private val polygon = listOf(pt(0.0, 0.0), pt(1.0, 0.0), pt(1.0, 1.0))
    private val ts = "2026-12-23T16:00:00+08:00"

    private fun fields(): List<FieldDefRow> = listOf(
        FieldDefRow(fieldId = 1, name = "NAME", type = "TEXT", length = 254, ord = 0),
        FieldDefRow(fieldId = 2, name = "数量", type = "INTEGER", length = 10, ord = 1),
        FieldDefRow(fieldId = 3, name = "系数", type = "DECIMAL", length = 10, ord = 2),
        FieldDefRow(fieldId = 4, name = "日期", type = "DATE", ord = 3),
        FieldDefRow(fieldId = 5, name = "地类", type = "DICT", ord = 4, dictId = 100L),
        FieldDefRow(fieldId = 6, name = "标记", type = "BOOLEAN", ord = 5),
        FieldDefRow(fieldId = 7, name = "备注", type = "TEXT", required = true, ord = 6),
    )

    private fun baseAttrs(): Map<Long, String?> = mapOf(
        1L to "老名称",
        2L to "12",
        3L to "12.30",
        4L to "2026-01-01",
        5L to "乔木",
        6L to "T",
        7L to "备注",
    )

    private fun insertRow(
        db: FakeMainDb,
        lid: Long,
        jonyid: Long,
        attrs: Map<Long, String?>,
    ) {
        db.insertFeatureBatch(
            layerId = lid,
            rows = listOf(
                FeatureInsert(
                    jonyid = jonyid,
                    geom = WkbCodec.encode(FeatureType.POLYGON, polygon)!!,
                    attrs = attrs,
                    createdAt = "t0",
                    updatedAt = "t0",
                )
            ),
            columns = emptyList(),
            bboxFallback = false,
        )
    }

    private fun setupEmpty(
        geomType: String = "POLYGON",
        srid: Int = 4490,
    ): Pair<FakeMainDb, Long> {
        val db = FakeMainDb()
        db.registerDict(
            100L,
            listOf(
                DictEntryRow(100L, "02", "乔木", ord = 2),
                DictEntryRow(100L, "01", "灌木", ord = 1),
            ),
        )
        val lid = db.registerLayer("小班", geomType, "NAME", "import", fields(), "t")
        if (srid != 4490 || geomType != "POLYGON") {
            db.layers[lid] = db.layers[lid]!!.copy(geomType = geomType, srid = srid)
        }
        return db to lid
    }

    private fun setup(
        geomType: String = "POLYGON",
        srid: Int = 4490,
    ): Pair<FakeMainDb, Long> {
        val (db, lid) = setupEmpty(geomType, srid)
        insertRow(db, lid, 1L, baseAttrs())
        return db to lid
    }

    private fun editor(db: MainDbApi) = MainDbFeatureEditor(
        db = db,
        appVersion = "1.1.3-test",
        device = "jvm",
        now = { ts },
    )

    private fun rejected(out: MainDbFeatureEditor.Outcome): MainDbFeatureEditor.Outcome.Rejected {
        assertTrue("期望 Rejected，实际=$out", out is MainDbFeatureEditor.Outcome.Rejected)
        return out as MainDbFeatureEditor.Outcome.Rejected
    }

    private fun refresh(db: FakeMainDb, lid: Long): MapLayer {
        val lr = db.layers[lid]!!
        return MainDbBridge.buildMapLayer(
            layer = lr,
            defs = db.listFieldDefs(lid),
            rows = db.queryViewport(lid, -1e9, -1e9, 1e9, 1e9, 1000, 0),
            featureCount = db.countFeatures(lid),
            rev = db.getMeta(MainDbLayerMeta.revMetaKey(lid))?.toLongOrNull() ?: 0L,
        )
    }

    // ---- T-G1-15 正常改 TEXT ----

    @Test
    fun `T-G1-15 改 TEXT 成功_单字段更新_rev_audit_不存新值`() {
        val (db, lid) = setup()
        val before = db.findFeatureByJonyId(lid, 1L)!!
        val out = editor(db).updateField(lid, 0, 1L, 1L, "新名称")
        assertTrue(out is MainDbFeatureEditor.Outcome.Updated)
        val updated = out as MainDbFeatureEditor.Outcome.Updated
        assertEquals(1L, updated.jonyid)
        assertEquals(1L, updated.fieldId)
        assertEquals("NAME", updated.fieldName)
        assertEquals("新名称", updated.newValue)

        val after = db.findFeatureByJonyId(lid, 1L)!!
        assertEquals("新名称", after.attrs[1L])
        // 其它字段原值不变（整行 attrs 对比：只改 field 1）
        val expectedAttrs = HashMap<Long, String?>(before.attrs).also { it[1L] = "新名称" }
        assertEquals(expectedAttrs, after.attrs)
        // fid/jonyid/geom 不变、count 不变
        assertEquals(before.fid, after.fid)
        assertEquals(before.jonyid, after.jonyid)
        assertArrayEquals(before.geom, after.geom)
        assertEquals(1, db.countFeatures(lid))
        // updated_at 写入（Fake 记录）
        assertEquals(ts, db.lastUpdateUpdatedAt)
        // rev 0 → 1
        assertEquals("1", db.getMeta("rev:$lid"))
        // audit：1 条 UPDATE，detail 记 jonyid/fid/field/fieldId/rev/source，不存大 diff（G1-04 甲）
        assertEquals(1, db.audits.size)
        val audit = db.audits[0]
        assertEquals("UPDATE", audit.op)
        assertEquals(MainDbFeatureEditor.OP_UPDATE, audit.op)
        assertEquals(lid, audit.layerId)
        assertEquals(1L, audit.fid)
        assertEquals(1L, audit.jonyid)
        assertEquals("1.1.3-test", audit.appVersion)
        assertEquals("jvm", audit.device)
        val detail = audit.detail!!
        assertTrue(detail.contains("\"jonyid\":1"))
        assertTrue(detail.contains("\"fid\":1"))
        assertTrue(detail.contains("\"field\":\"NAME\""))
        assertTrue(detail.contains("\"fieldId\":1"))
        assertTrue(detail.contains("\"rev\":1"))
        assertTrue(detail.contains("\"source\":\"attr-edit\""))
        assertFalse("audit 不存新值大 diff", detail.contains("新名称"))
        // 单事务提交、无回滚
        assertEquals(1, db.committed)
        assertEquals(0, db.rolledBack)
    }

    // ---- T-G1-16 改 NAME ----

    @Test
    fun `T-G1-16 改 NAME_只写 c_nameFieldId_不动 jonyid 与其他字段`() {
        val (db, lid) = setup()
        val before = db.findFeatureByJonyId(lid, 1L)!!
        val out = editor(db).updateField(lid, 0, 1L, 1L, "小班甲")
        assertTrue(out is MainDbFeatureEditor.Outcome.Updated)
        val after = db.findFeatureByJonyId(lid, 1L)!!
        assertEquals(1L, after.jonyid)
        assertEquals("小班甲", after.attrs[1L])
        assertEquals("12", after.attrs[2L])
        assertEquals("12.30", after.attrs[3L])
        assertEquals("2026-01-01", after.attrs[4L])
        assertEquals("乔木", after.attrs[5L])
        assertEquals("T", after.attrs[6L])
        assertEquals("备注", after.attrs[7L])
        assertEquals(before.attrs.keys, after.attrs.keys)
    }

    // ---- T-G1-17 清空非必填字段 ----

    @Test
    fun `T-G1-17 清空非必填写 NULL_空白也归一为清空`() {
        val (db, lid) = setup()
        val out = editor(db).updateField(lid, 0, 1L, 2L, "")
        assertTrue(out is MainDbFeatureEditor.Outcome.Updated)
        assertNull((out as MainDbFeatureEditor.Outcome.Updated).newValue)
        assertNull(db.findFeatureByJonyId(lid, 1L)!!.attrs[2L])
        // 空白串同样视为清空
        val out2 = editor(db).updateField(lid, 1, 1L, 5L, "   ")
        assertTrue(out2 is MainDbFeatureEditor.Outcome.Updated)
        assertNull(db.findFeatureByJonyId(lid, 1L)!!.attrs[5L])
        assertEquals("2", db.getMeta("rev:$lid"))
    }

    // ---- T-G1-18 清空必填字段 ----

    @Test
    fun `T-G1-18 清空必填拒绝_零写入`() {
        val (db, lid) = setup()
        val out = editor(db).updateField(lid, 0, 1L, 7L, "")
        val rej = rejected(out)
        assertEquals(EditGeometryCode.FIELD_INVALID, rej.error.code)
        assertTrue(rej.error.message.contains("「备注」为必填，不能为空"))
        assertEquals("备注", db.findFeatureByJonyId(lid, 1L)!!.attrs[7L])
        assertNull(db.getMeta("rev:$lid"))
        assertTrue(db.audits.isEmpty())
        assertEquals(0, db.updateCalls)
    }

    // ---- T-G1-19 校验失败（超长/日期错/整数非法） ----

    @Test
    fun `T-G1-19 校验失败拒绝_原文案_零写入`() {
        val (db, lid) = setup()
        val before = db.findFeatureByJonyId(lid, 1L)!!

        val tooLong = rejected(editor(db).updateField(lid, 0, 1L, 1L, "中".repeat(85)))
        assertEquals(EditGeometryCode.FIELD_INVALID, tooLong.error.code)
        assertTrue(tooLong.error.message.contains("不自动截断"))

        val badDate = rejected(editor(db).updateField(lid, 0, 1L, 4L, "2026-02-30"))
        assertEquals(EditGeometryCode.FIELD_INVALID, badDate.error.code)
        assertTrue(badDate.error.message.contains("yyyy-MM-dd"))

        val badInt = rejected(editor(db).updateField(lid, 0, 1L, 2L, "1.2"))
        assertEquals(EditGeometryCode.FIELD_INVALID, badInt.error.code)
        assertTrue(badInt.error.message.contains("须为整数"))

        val notInDict = rejected(editor(db).updateField(lid, 0, 1L, 5L, "草地"))
        assertEquals(EditGeometryCode.FIELD_INVALID, notInDict.error.code)
        assertTrue(notInDict.error.message.contains("不在字典选项中"))

        // 零写入、rev 不变、无 audit
        assertEquals(before.attrs, db.findFeatureByJonyId(lid, 1L)!!.attrs)
        assertNull(db.getMeta("rev:$lid"))
        assertTrue(db.audits.isEmpty())
        assertEquals(0, db.updateCalls)
        assertEquals(0, db.rolledBack)
    }

    // ---- T-G1-20 只读层/混合/Z·M/非 4490 ----

    @Test
    fun `T-G1-20 只读层_混合_ZM_非4490 不可编_零写入`() {
        val cases = listOf(
            Triple("POLYGON", 4326, MapCollectRules.HINT_MAINDB_NOT_4490),
            Triple("POLYGON", 3857, MapCollectRules.HINT_MAINDB_NOT_4490),
            Triple("MIXED", 4490, MapCollectRules.HINT_MAINDB_UNSUPPORTED_GEOM),
            Triple("POLYGONZ", 4490, MapCollectRules.HINT_MAINDB_ZM),
            Triple("POINTM", 4490, MapCollectRules.HINT_MAINDB_ZM),
            Triple("CIRCLE", 4490, MapCollectRules.HINT_MAINDB_UNSUPPORTED_GEOM),
        )
        for ((geom, srid, expected) in cases) {
            val (db, lid) = setupVariant(geom, srid)
            val rej = rejected(editor(db).updateField(lid, 0, 1L, 1L, "新"))
            assertEquals("$geom/$srid", EditGeometryCode.NOT_COLLECTABLE, rej.error.code)
            assertEquals("$geom/$srid", expected, rej.error.message)
            assertEquals("x", db.findFeatureByJonyId(lid, 1L)!!.attrs[1L])
            assertNull(db.getMeta("rev:$lid"))
            assertTrue(db.audits.isEmpty())
            assertEquals(0, db.updateCalls)
        }
        // 层不存在
        val (db2, _) = setup()
        val missing = rejected(editor(db2).updateField(999L, 0, 1L, 1L, "新"))
        assertEquals(EditGeometryCode.NOT_COLLECTABLE, missing.error.code)
        assertEquals("主库图层不存在（只读）", missing.error.message)
    }

    private fun setupVariant(geomType: String, srid: Int): Pair<FakeMainDb, Long> {
        val db = FakeMainDb()
        val lid = db.registerLayer("小班", geomType, "NAME", "import", fields(), "t")
        db.layers[lid] = db.layers[lid]!!.copy(geomType = geomType, srid = srid)
        insertRow(db, lid, 1L, mapOf(1L to "x"))
        return db to lid
    }

    // ---- T-G1-21 字段不存在 ----

    @Test
    fun `T-G1-21 字段不存在拒绝_零写入`() {
        val (db, lid) = setup()
        val rej = rejected(editor(db).updateField(lid, 0, 1L, 99L, "x"))
        assertEquals(EditGeometryCode.FIELD_INVALID, rej.error.code)
        assertEquals("字段不存在", rej.error.message)
        assertNull(db.getMeta("rev:$lid"))
        assertTrue(db.audits.isEmpty())
        assertEquals(0, db.updateCalls)
    }

    // ---- T-G1-22 jonyid 不存在 ----

    @Test
    fun `T-G1-22 jonyid 不存在拒绝_事务回滚_无 audit`() {
        val (db, lid) = setup()
        val rej = rejected(editor(db).updateField(lid, 0, 99L, 1L, "新"))
        assertEquals(EditGeometryCode.NOT_FOUND, rej.error.code)
        assertTrue(rej.error.message.contains("要素不存在"))
        assertEquals(1, db.rolledBack)
        assertEquals(0, db.committed)
        assertNull(db.getMeta("rev:$lid"))
        assertTrue(db.audits.isEmpty())
        assertEquals("老名称", db.findFeatureByJonyId(lid, 1L)!!.attrs[1L])
    }

    // ---- T-G1-23 CAS ----

    @Test
    fun `T-G1-23 rev CAS 不等拒绝_零写入`() {
        val (db, lid) = setup()
        db.setMeta("rev:$lid", "2")
        val rej = rejected(editor(db).updateField(lid, 0, 1L, 1L, "新"))
        assertEquals(EditGeometryCode.CONCURRENT_MODIFIED, rej.error.code)
        assertEquals("图层已被其他操作修改（rev=2，内存=0），请刷新后重试", rej.error.message)
        assertEquals("老名称", db.findFeatureByJonyId(lid, 1L)!!.attrs[1L])
        assertEquals("2", db.getMeta("rev:$lid"))
        assertTrue(db.audits.isEmpty())
        assertEquals(0, db.updateCalls)
        assertEquals(0, db.transactions)
    }

    // ---- T-G1-24 事务中途失败 ----

    @Test
    fun `T-G1-24 update 抛异常_attrs_rev_audit 全回滚`() {
        val (db, lid) = setup()
        val before = db.findFeatureByJonyId(lid, 1L)!!
        db.failNextUpdate = true
        val rej = rejected(editor(db).updateField(lid, 0, 1L, 1L, "新名称"))
        assertEquals(EditGeometryCode.IO_ERROR, rej.error.code)
        assertTrue(rej.error.message.contains("更新失败"))
        assertTrue(rej.error.message.contains("模拟属性更新失败"))
        assertEquals(before.attrs, db.findFeatureByJonyId(lid, 1L)!!.attrs)
        assertNull(db.lastUpdateUpdatedAt)
        assertNull(db.getMeta("rev:$lid"))
        assertTrue(db.audits.isEmpty())
        assertEquals(1, db.rolledBack)
        assertEquals(0, db.committed)
    }

    // ---- T-G1-25 影响 0 行 ----

    @Test
    fun `T-G1-25 update 影响 0 行_拒绝且回滚`() {
        val (db, lid) = setup()
        db.updateReturnsFalse = true
        val rej = rejected(editor(db).updateField(lid, 0, 1L, 1L, "新名称"))
        assertEquals(EditGeometryCode.NOT_FOUND, rej.error.code)
        assertNull(db.getMeta("rev:$lid"))
        assertTrue(db.audits.isEmpty())
        assertEquals(1, db.rolledBack)
        assertEquals("老名称", db.findFeatureByJonyId(lid, 1L)!!.attrs[1L])
    }

    // ---- T-G1-26 回读自检失败注入 ----

    @Test
    fun `T-G1-26 写入未落 attrs_回读自检失败_不静默成功`() {
        val (db, lid) = setup()
        db.updateSkipsPersist = true
        val rej = rejected(editor(db).updateField(lid, 0, 1L, 1L, "新名称"))
        assertEquals(EditGeometryCode.IO_ERROR, rej.error.code)
        assertEquals("更新后回读自检失败（字段值不一致）", rej.error.message)
        assertEquals(1, db.updateCalls)
        assertEquals("老名称", db.findFeatureByJonyId(lid, 1L)!!.attrs[1L])
    }

    // ---- T-G1-27 连续两次更新 ----

    @Test
    fun `T-G1-27 连续两次更新_rev 递进_audit 两条_旧 rev 拒`() {
        val (db, lid) = setup()
        assertTrue(editor(db).updateField(lid, 0, 1L, 1L, "第一次") is MainDbFeatureEditor.Outcome.Updated)
        assertEquals("1", db.getMeta("rev:$lid"))
        assertTrue(editor(db).updateField(lid, 1, 1L, 1L, "第二次") is MainDbFeatureEditor.Outcome.Updated)
        assertEquals("2", db.getMeta("rev:$lid"))
        assertEquals(2, db.audits.size)
        assertEquals("第二次", db.findFeatureByJonyId(lid, 1L)!!.attrs[1L])
        // expectRev=0 此时必须拒
        val rej = rejected(editor(db).updateField(lid, 0, 1L, 1L, "第三次"))
        assertEquals(EditGeometryCode.CONCURRENT_MODIFIED, rej.error.code)
        assertEquals("第二次", db.findFeatureByJonyId(lid, 1L)!!.attrs[1L])
        assertEquals(2, db.audits.size)
    }

    // ---- T-G1-28 更新后 append/delete ----

    @Test
    fun `T-G1-28 更新后追加删除_用新 rev_且不影响 seq`() {
        val (db, lid) = setupEmpty()
        // 先用编辑器追加一条（jonyid=1，rev=1）
        assertTrue(editor(db).append(lid, 0, "NAME", FeatureType.POLYGON, polygon) is MainDbFeatureEditor.Outcome.Appended)
        assertEquals(SeqRow(2, 1), db.readSeq(lid))
        assertEquals("1", db.getMeta("rev:$lid"))
        // 更新属性：rev 2，seq 不变
        assertTrue(editor(db).updateField(lid, 1, 1L, 1L, "新名") is MainDbFeatureEditor.Outcome.Updated)
        assertEquals("2", db.getMeta("rev:$lid"))
        assertEquals("UPDATE 不影响 seq", SeqRow(2, 1), db.readSeq(lid))
        // 更新后用新 rev 追加 → 成功，jonyid 2，rev 3
        val appended = editor(db).append(lid, 2, "NAME", FeatureType.POLYGON, polygon)
        assertTrue(appended is MainDbFeatureEditor.Outcome.Appended)
        assertEquals(2L, (appended as MainDbFeatureEditor.Outcome.Appended).jonyid)
        assertEquals("3", db.getMeta("rev:$lid"))
        assertEquals(SeqRow(3, 2), db.readSeq(lid))
        // 更新后用新 rev 删除（rev 3）→ 成功，rev 4
        val deleted = editor(db).delete(lid, 3, 1L)
        assertTrue(deleted is MainDbFeatureEditor.Outcome.Deleted)
        assertEquals("4", db.getMeta("rev:$lid"))
    }

    // ---- T-G1-29 保存后单层重读：同 id 替换、采集态不丢 ----

    @Test
    fun `T-G1-29 保存后单层重读同 id 替换_采集态不丢`() {
        val (db, lid) = setup()
        val before = refresh(db, lid)
        val collectTargetId = before.id
        assertEquals("maindb:$lid", collectTargetId)
        assertTrue(editor(db).updateField(lid, 0, 1L, 1L, "新名称") is MainDbFeatureEditor.Outcome.Updated)
        val refreshed = refresh(db, lid)
        val other = MapLayer(id = "other", name = "k", type = LayerType.KML)
        val list = listOf(other, before)
        val after = list.map { l -> if (l.id == before.id) refreshed else l }
        assertEquals(2, after.size)
        assertEquals(before.id, after[1].id)
        assertNotNull("采集态 targetId 仍命中", after.firstOrNull { it.id == collectTargetId })
        assertEquals(1, after[1].mainDbMeta!!.featureCount)
        assertEquals("新名称", after[1].features[0].name)

        // 源码钉：saveMainDbAttrField 单层重读按 id 替换，不整体 loadMapLayers（不踢采集态）
        val fn = saveFn(readVm())
        assertTrue(fn.contains("MainDbBridge.loadMainDbLayer(appContext, layer.name)"))
        assertTrue(fn.contains("if (l.id == layer.id) refreshed else l"))
        assertFalse("不得整体 loadMapLayers（会重建 id 踢掉采集态）", fn.contains("loadMapLayers()"))
    }

    // ---- T-G1-30 选中态：spotId 仍 JONY<n>、rawSpotId 随 NAME 更新并持久化 ----

    @Test
    fun `T-G1-30 选中态 spotId 仍 JONY_rawSpotId 随 NAME 更新并落库`() {
        val (db, lid) = setup()
        assertTrue(editor(db).updateField(lid, 0, 1L, 1L, "小班甲") is MainDbFeatureEditor.Outcome.Updated)
        val refreshed = refresh(db, lid)
        val idx = MapSpotKey.featureIndexBySpotId(refreshed, "JONY1")
        assertTrue(idx >= 0)
        val feature = refreshed.features[idx]
        assertEquals("JONY1", MapSpotKey.spotIdOf(refreshed, feature))
        assertEquals("小班甲", MapSpotKey.displayNameOf(refreshed, feature))
        val sel = SelectedSpot(packName = "小班", spotId = "JONY1", rawSpotId = MapSpotKey.displayNameOf(refreshed, feature), featureIndex = idx)
        assertEquals("JONY1", sel.spotId)
        assertEquals("小班甲", sel.rawSpotId)

        val fn = saveFn(readVm())
        assertTrue(fn.contains("rawSpotId = rawName"))
        assertTrue(fn.contains("settingsRepository.saveSelectedSpot(json.encodeToString(next))"))
        assertTrue(fn.contains("val next = current.copy("))
        assertFalse("不得改写身份键 spotId", fn.contains("spotId = MapSpotKey"))
        assertFalse("不得重拼 JONY 键", fn.contains("jonySpotId("))
    }

    // ---- T-G1-31 保存后 rev 刷新 ----

    @Test
    fun `T-G1-31 保存后刷新层 rev 与库一致_再次保存不误触 CAS`() {
        val (db, lid) = setup()
        assertTrue(editor(db).updateField(lid, 0, 1L, 1L, "第一") is MainDbFeatureEditor.Outcome.Updated)
        val refreshed = refresh(db, lid)
        assertEquals(1L, refreshed.mainDbMeta!!.rev)
        assertEquals(1L, db.getMeta("rev:$lid")!!.toLong())
        // 第二次用刷新后的 rev 通过
        val second = editor(db).updateField(lid, refreshed.mainDbMeta!!.rev, 1L, 1L, "第二")
        assertTrue(second is MainDbFeatureEditor.Outcome.Updated)
        assertEquals("2", db.getMeta("rev:$lid"))
    }

    // ---- T-G1-32 改非 NAME 字段：rawSpotId 不变 ----

    @Test
    fun `T-G1-32 改非 NAME 字段_rawSpotId 与照片键不变`() {
        val (db, lid) = setup()
        assertTrue(editor(db).updateField(lid, 0, 1L, 2L, "99") is MainDbFeatureEditor.Outcome.Updated)
        val refreshed = refresh(db, lid)
        val idx = MapSpotKey.featureIndexBySpotId(refreshed, "JONY1")
        assertEquals("老名称", MapSpotKey.displayNameOf(refreshed, refreshed.features[idx]))
        assertEquals("JONY1", MapSpotKey.spotIdOf(refreshed, refreshed.features[idx]))
        assertEquals("99", db.findFeatureByJonyId(lid, 1L)!!.attrs[2L])
    }

    // ---- T-G1-33 属性模型读取 ----

    @Test
    fun `T-G1-33 属性模型_字段顺序取值_rev 一致_只读层带原因`() {
        val (db, lid) = setup()
        val layer = db.layers[lid]!!
        val model = com.example.xiaofucamera.core.layer.MainDbAttrRules.buildEditModel(
            layer = layer,
            defs = db.listFieldDefs(lid),
            feature = db.findFeatureByJonyId(lid, 1L)!!,
            rev = 0,
            dictProvider = { id -> db.listDict(id).map { it.label } },
        )
        assertEquals(listOf("NAME", "数量", "系数", "日期", "地类", "标记", "备注"), model.fields.map { it.name })
        assertEquals("老名称", model.fields[0].value)
        assertEquals("12", model.fields[1].value)
        assertEquals(listOf("灌木", "乔木"), model.fields[4].options)
        assertTrue(model.fields[6].required)
        assertTrue(model.editable)
        assertEquals(0L, model.rev)
        // rev 与库一致（更新后重读）
        assertTrue(editor(db).updateField(lid, 0, 1L, 1L, "新名称") is MainDbFeatureEditor.Outcome.Updated)
        val after = com.example.xiaofucamera.core.layer.MainDbAttrRules.buildEditModel(
            layer = layer,
            defs = db.listFieldDefs(lid),
            feature = db.findFeatureByJonyId(lid, 1L)!!,
            rev = db.getMeta("rev:$lid")!!.toLong(),
            dictProvider = { id -> db.listDict(id).map { it.label } },
        )
        assertEquals(1L, after.rev)
        assertEquals("新名称", after.nameValue)
        // 只读层模型：带 blockReason，字段全不可编
        val (dbRo, lidRo) = setup(srid = 4326)
        val ro = com.example.xiaofucamera.core.layer.MainDbAttrRules.buildEditModel(
            layer = dbRo.layers[lidRo]!!,
            defs = dbRo.listFieldDefs(lidRo),
            feature = dbRo.findFeatureByJonyId(lidRo, 1L)!!,
            rev = 0,
            dictProvider = { id -> dbRo.listDict(id).map { it.label } },
        )
        assertFalse(ro.editable)
        assertEquals(MapCollectRules.HINT_MAINDB_NOT_4490, ro.blockReason)
        assertTrue(ro.fields.none { it.editable })
    }

    // ---- T-G1-34 改 NAME 后旧 F 目录合并键（G1-06 甲） ----

    @Test
    fun `T-G1-34 改 NAME 后旧 F 目录不再合并_JONY 目录仍显示`() {
        val root = Files.createTempDirectory("g1_legacy").toFile()
        try {
            val newDir = SpotPhotoDirectory.spotPhotoDir(root, "小班/JONY1")
            val oldDir = SpotPhotoDirectory.spotPhotoDir(root, "小班/F001")
            newDir.mkdirs()
            oldDir.mkdirs()
            File(newDir, "new.jpg").writeBytes(byteArrayOf(1, 2, 3))
            File(oldDir, "old.jpg").writeBytes(byteArrayOf(4, 5, 6))

            // 改名前（rawSpotId=F001）：JONY 目录 + 旧 F 目录只读合并
            val beforeDirs = PhotoLegacyKeyResolver.readDirs(root, "小班", "JONY1", "F001", true)
            assertEquals(2, beforeDirs.size)
            assertEquals(2, PhotoLegacyKeyResolver.listPhotos(root, "小班", "JONY1", "F001", true).size)

            // 改名后（rawSpotId=新名称，G1-06 甲）：旧 F 目录不再合并；JONY 目录仍显示
            val afterDirs = PhotoLegacyKeyResolver.readDirs(root, "小班", "JONY1", "新名称", true)
            assertEquals(1, afterDirs.size)
            assertEquals(newDir.absolutePath, afterDirs[0].absolutePath)
            val afterPhotos = PhotoLegacyKeyResolver.listPhotos(root, "小班", "JONY1", "新名称", true)
            assertEquals(listOf("new.jpg"), afterPhotos.map { it.name })

            // 照片键 spotId 本身仍是 JONY1（不受改名影响）
            val (db, lid) = setup()
            assertTrue(editor(db).updateField(lid, 0, 1L, 1L, "新名称") is MainDbFeatureEditor.Outcome.Updated)
            val refreshed = refresh(db, lid)
            val idx = MapSpotKey.featureIndexBySpotId(refreshed, "JONY1")
            assertTrue(idx >= 0)
            assertEquals("新名称", MapSpotKey.displayNameOf(refreshed, refreshed.features[idx]))
            assertFalse(newDir.exists() && !newDir.isDirectory)
        } finally {
            root.deleteRecursively()
        }
    }

    // ---- 工具 ----

    private fun readVm(): String {
        val candidates = listOf(
            "src/main/java/com/example/xiaofucamera/presentation/viewmodel/AppViewModel.kt",
            "app/src/main/java/com/example/xiaofucamera/presentation/viewmodel/AppViewModel.kt",
        )
        val f = candidates.map { File(it) }.firstOrNull { it.isFile }
            ?: error("AppViewModel.kt 不在预期位置（cwd=${File(".").absolutePath}）")
        return f.readText()
    }

    private fun saveFn(vm: String): String =
        vm.substringAfter("fun saveMainDbAttrField(").substringBefore("fun removeMapLayer(")
}
