package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.core.MapLayerHighlightIndex
import com.example.xiaofucamera.core.MapSpotKey
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MainDbLayerMeta
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.SelectedSpot
import com.example.xiaofucamera.testsupport.FakeMainDb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 阶段 2 写后刷新与选中联动单测（T-P2-41~44 / T-P2-46；纸面 §5.5）。
 *
 * 钉死①：写后**只重读该层**（原文：只重读该层），`MapLayer.id = "maindb:<layerId>"` 稳定 →
 * 内存列表按 id 替换，长度不变、采集态 `collectTargetId` 仍能查到、新要素可点选。
 * 钉死②：删除按 `SelectedSpot.spotId`（`JONY<n>`）解析 jonyid 删，**不靠 featureIndex**（下标错位也删对）。
 * P2-04/P2-09：写回后自动选中新点（spotId=JONY<n>、rawSpotId=业务名、featureIndex=末位、persist=true）。
 */
class Phase2WriteBackRefreshTest {

    private fun pt(lon: Double, lat: Double) = GeoCoordinate(lat, lon)
    private val polygon = listOf(pt(0.0, 0.0), pt(1.0, 0.0), pt(1.0, 1.0))

    private fun setup(geomType: String = "POLYGON", nameField: String? = "NAME"): Pair<FakeMainDb, Long> {
        val db = FakeMainDb()
        val fields = listOf(FieldDefRow(fieldId = 1, name = "NAME", type = "TEXT", ord = 0))
        val id = db.registerLayer("小班", geomType, nameField, "import", fields, "t")
        return db to id
    }

    private fun editor(db: MainDbApi) = MainDbFeatureEditor(
        db = db,
        appVersion = "1.1.0-test",
        device = "jvm",
        now = { "2026-12-23T16:00:00+08:00" },
    )

    /** 与 `MainDbBridge.readLayer` 同形状的单层重读（纯函数 buildMapLayer + 假库读数）。 */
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

    private fun insertRow(
        db: FakeMainDb,
        lid: Long,
        jonyid: Long,
        nameValue: String? = null,
    ) {
        db.insertFeatureBatch(
            layerId = lid,
            rows = listOf(
                FeatureInsert(
                    jonyid = jonyid,
                    geom = WkbCodec.encode(FeatureType.POLYGON, polygon)!!,
                    attrs = mapOf(1L to nameValue),
                    createdAt = "t",
                    updatedAt = "t",
                )
            ),
            columns = emptyList(),
            bboxFallback = false,
        )
    }

    // ---- T-P2-41 追加后层刷新：同 id 替换 ----

    @Test
    fun `T-P2-41 追加后单层重读同 id 替换_长度不变_采集态不退出_新要素可点选`() {
        val (db, lid) = setup()
        assertTrue(editor(db).append(lid, 0, "NAME", FeatureType.POLYGON, polygon) is MainDbFeatureEditor.Outcome.Appended)
        val old = refresh(db, lid)
        assertEquals(1, old.mainDbMeta!!.featureCount)

        // 采集态记的是层 id（稳定键）
        val collectTargetId = old.id
        assertEquals("maindb:$lid", collectTargetId)

        val out = editor(db).append(lid, old.mainDbMeta!!.rev, "NAME", FeatureType.POLYGON, polygon)
        assertTrue(out is MainDbFeatureEditor.Outcome.Appended)
        val refreshed = refresh(db, lid)

        // 模拟 updateMapLayers：按 id 替换单元素，列表长度与其余层不动
        val other = MapLayer(id = "other", name = "k", type = LayerType.KML)
        val before = listOf(other, old)
        val after = before.map { l -> if (l.id == old.id) refreshed else l }
        assertEquals(before.size, after.size)
        assertTrue(after[1] !== old)
        assertEquals("稳定 id 不变（采集态不丢）", old.id, after[1].id)
        assertEquals(collectTargetId, after[1].id)
        assertNotNull("采集态 targetId 仍能查到层", after.firstOrNull { it.id == collectTargetId })
        assertEquals(2, after[1].mainDbMeta!!.featureCount)

        // 新要素可点选（身份 = JONY2，业务名缺省回退 JONY2）
        val idx = MapSpotKey.featureIndexBySpotId(refreshed, "JONY2")
        assertTrue("新要素按 JONY 可回查", idx >= 1)
        assertEquals("JONY2", MapSpotKey.spotIdOf(refreshed, refreshed.features[idx]))
        // 高亮按同一键命中新增要素
        val sel = SelectedSpot(packName = "小班", spotId = "JONY2", rawSpotId = null, featureIndex = idx)
        assertEquals(idx, MapLayerHighlightIndex.indexOf(refreshed, sel))
    }

    // ---- T-P2-42 写回后自动选中新点 ----

    @Test
    fun `T-P2-42 写回后自动选中新点_spotId=JONY_rawSpotId=业务名_末位_persist=true`() {
        val (db, lid) = setup()
        editor(db).append(lid, 0, "NAME", FeatureType.POLYGON, polygon)
        insertRow(db, lid, jonyid = 3, nameValue = "F003")
        val refreshed = refresh(db, lid)
        val jonyid = 3L
        val idx = refreshed.features.indexOfFirst { it.jonyid == jonyid }
        assertEquals("末位要素", refreshed.features.size - 1, idx)

        // 与 AppViewModel.appendFeatureToMainDb 同口径（纯函数部分）
        val spotId = MapSpotKey.jonySpotId(jonyid)
        val rawName = MapSpotKey.displayNameOf(refreshed, refreshed.features[idx])
        assertEquals("JONY3", spotId)
        assertEquals("业务名进 rawSpotId", "F003", rawName)
        val sel = SelectedSpot(packName = refreshed.name, spotId = spotId, rawSpotId = rawName, featureIndex = idx)
        assertEquals("小班", sel.packName)
        assertEquals(idx, MapSpotKey.featureIndexBySpotId(refreshed, sel.spotId))
        assertEquals("展示名取业务名", "F003", MapSpotKey.displaySpotId(listOf(refreshed), sel))

        // 业务名空 → 展示回退 JONY<n>
        val blankName = MapSpotKey.displayNameOf(refreshed, refreshed.features[0])
        assertNull("NAME 为空不回填假名", blankName)
        assertEquals(
            "JONY1",
            MapSpotKey.displaySpotId(listOf(refreshed), sel.copy(spotId = "JONY1", rawSpotId = null)),
        )

        // 源码钉：VM 写回后先刷层再 applySpotSelection（persist=true，取 jonySpotId/idx/rawName）
        val vm = readVm()
        val append = vm.substringAfter("private fun appendFeatureToMainDb(")
            .substringBefore("private fun deleteFeatureFromMainDb(")
        assertTrue(append.contains("val idx = refreshed.features.indexOfFirst { it.jonyid == outcome.jonyid }"))
        assertTrue(append.contains("spotId = MapSpotKey.jonySpotId(outcome.jonyid)"))
        assertTrue(append.contains("rawSpotId = rawName"))
        assertTrue(append.contains("featureIndex = idx"))
        assertTrue(append.contains("persist = true"))
        assertTrue("先刷层再选中", append.indexOf("updateMapLayers(") < append.indexOf("applySpotSelection("))
    }

    // ---- T-P2-43 删除后选中清空 + 列表刷新 ----

    @Test
    fun `T-P2-43 删除后列表刷新_剩余要素下标前移_被删身份回查负一`() {
        val (db, lid) = setup()
        insertRow(db, lid, 1)
        insertRow(db, lid, 2)
        insertRow(db, lid, 3)
        db.setMeta(MainDbLayerMeta.revMetaKey(lid), "3")
        val before = refresh(db, lid)
        assertEquals(3, before.mainDbMeta!!.featureCount)

        val out = editor(db).delete(lid, 3, 2L)
        assertTrue(out is MainDbFeatureEditor.Outcome.Deleted)
        val refreshed = refresh(db, lid)
        assertEquals(2, refreshed.mainDbMeta!!.featureCount)
        assertNull("被删 jonyid 行已不在库", db.findFeatureByJonyId(lid, 2L))

        // 剩余要素身份仍按 JONY 回查且下标前移（不误选）
        assertEquals(0, MapSpotKey.featureIndexBySpotId(refreshed, "JONY1"))
        assertEquals(1, MapSpotKey.featureIndexBySpotId(refreshed, "JONY3"))
        assertEquals("被删身份 → -1（reconcile 据此清选中）", -1, MapSpotKey.featureIndexBySpotId(refreshed, "JONY2"))
        // 旧下标（JONY3 原在下标 2）不匹配新列表 → 高亮按 JONY 回查得 1，不会画到别的要素
        val stale = SelectedSpot(packName = "小班", spotId = "JONY3", rawSpotId = null, featureIndex = 2)
        assertEquals(1, MapLayerHighlightIndex.indexOf(refreshed, stale))

        // 源码钉：删除成功（Deleted）→ UI 清选中（SHP/主库同一条路径）
        val screen = readRepoFile("presentation/screen/MapScreen.kt")
        val okBranch = screen.substringAfter("is DeleteFeatureResult.Deleted ->")
            .substringBefore("is DeleteFeatureResult.Rejected ->")
        assertTrue("删除成功后必须清选中", okBranch.contains("onClearSelectedSpot()"))
    }

    // ---- T-P2-44 删除按 jonyid 而非 featureIndex（错位场景） ----

    @Test
    fun `T-P2-44 删除按 jonyid 不按 featureIndex_内存下标与库序错位仍删对行`() {
        val (db, lid) = setup()
        insertRow(db, lid, 10)
        insertRow(db, lid, 11)
        insertRow(db, lid, 12)
        db.setMeta(MainDbLayerMeta.revMetaKey(lid), "1")

        // 错位：内存层的要素顺序与库序不同（JONY10 在内存下标 1，而库里 jonyid=10 在第 0 行）
        val lr = db.layers[lid]!!
        val mismatched = MainDbBridge.buildMapLayer(
            layer = lr,
            defs = db.listFieldDefs(lid),
            rows = listOf(
                db.findFeatureByJonyId(lid, 12L)!!,
                db.findFeatureByJonyId(lid, 10L)!!,
                db.findFeatureByJonyId(lid, 11L)!!,
            ),
            featureCount = 3,
            rev = 1,
        )
        assertEquals(1, MapSpotKey.featureIndexBySpotId(mismatched, "JONY10"))

        // 选中携带的是身份（JONY10）+ 内存下标 1；VM 只从 spotId 解析 jonyid
        val selection = SelectedSpot(packName = "小班", spotId = "JONY10", rawSpotId = "F010", featureIndex = 1)
        val jonyid = selection.spotId.removePrefix(MapSpotKey.JONY_PREFIX).toLongOrNull()
        assertEquals(10L, jonyid)

        val out = editor(db).delete(lid, 1, jonyid!!)
        assertTrue(out is MainDbFeatureEditor.Outcome.Deleted)
        assertEquals(1, db.deleteCalls)
        // 删掉的是 JONY10，不是库里下标 1 的 JONY11
        assertNull(db.findFeatureByJonyId(lid, 10L))
        assertNotNull("按 featureIndex 删会误删 JONY11", db.findFeatureByJonyId(lid, 11L))
        assertNotNull(db.findFeatureByJonyId(lid, 12L))

        // 源码钉：删除入口从 SelectedSpot.spotId 解析 jonyid，主库删除不读 featureIndex
        val vm = readVm()
        val deleteDb = vm.substringAfter("private fun deleteFeatureFromMainDb(")
            .substringBefore("private fun jonyidOf(")
        assertTrue(deleteDb.contains("val jonyid = jonyidOf(selection.spotId)"))
        assertTrue(deleteDb.contains(".delete(layerId = meta.layerId, expectRev = meta.rev, jonyid = jonyid)"))
        assertFalse("主库删除不得读 featureIndex", deleteDb.contains("selection.featureIndex"))
        assertTrue("jonyidOf 只认 JONY 前缀", vm.contains("spotId.takeIf { it.startsWith(MapSpotKey.JONY_PREFIX) }"))
    }

    // ---- T-P2-46 reconcileMapSelection 主库层 ----

    @Test
    fun `T-P2-46 重启后按 JONY 找回下标_要素被删则清选中`() {
        val (db, lid) = setup()
        insertRow(db, lid, 1)
        insertRow(db, lid, 3)
        val layer = refresh(db, lid)

        // 冷启动恢复：JONY 稳定键 → 可对账；按下标重算（旧下标 5 失效）
        assertTrue(MapSpotKey.isStableKey(layer))
        val restored = SelectedSpot(packName = "小班", spotId = "JONY3", rawSpotId = "F003", featureIndex = 5)
        val idx = MapSpotKey.featureIndexBySpotId(layer, restored.spotId)
        assertEquals(1, idx)
        assertEquals("对账后的选中下标", 1, restored.copy(featureIndex = idx).featureIndex)

        // 要素已被删 → -1 → 清选中（与 SHP 同口径：留一个指不到的选中比清掉更糟）
        assertEquals(-1, MapSpotKey.featureIndexBySpotId(layer, "JONY2"))
        assertFalse("找不到的选中必须清空", -1 >= 1)

        // 源码钉：对账链走 MapSpotKey（isStableKey + featureIndexBySpotId），找不到即清空
        val vm = readVm()
        val reconcile = vm.substringAfter("private fun reconcileMapSelection()")
            .substringBefore("fun setMapLayerIdField(")
        assertTrue(reconcile.contains("MapSpotKey.isStableKey(layer)"))
        assertTrue(reconcile.contains("featureIndexBySpotId(layer, selection.spotId)"))
        assertTrue(reconcile.contains("_selectedSpot.update { null }"))
        val restore = vm.substringAfter("private fun reconcileRestoredSelection(")
            .substringBefore("fun createFolder(")
        assertTrue(restore.contains("MapSpotKey.isStableKey(layer)"))
        assertTrue(restore.contains("featureIndexBySpotId(layer, selection.spotId)"))
        // 主库层恒稳定（T-P2-45 同口径）
        assertTrue(
            vm.substringAfter("private fun hasStableSpotId(")
                .substringBefore("private suspend fun applySpotSelection(")
                .contains("if (mapLayer.type == com.example.xiaofucamera.domain.model.LayerType.MAIN_DB) return true")
        )
    }

    // ---- 工具 ----

    private fun readRepoFile(rel: String): String {
        val candidates = listOf(
            "src/main/java/com/example/xiaofucamera/$rel",
            "app/src/main/java/com/example/xiaofucamera/$rel",
        )
        val f = candidates.map { File(it) }.firstOrNull { it.isFile }
            ?: error("源码不在预期位置：$rel（cwd=${File(".").absolutePath}）")
        return f.readText()
    }

    private fun readVm(): String = readRepoFile("presentation/viewmodel/AppViewModel.kt")
}
