package com.example.xiaofucamera.data.store

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 阶段 2 落码前钉死的四条源码钉（decisions §2.39「落码前钉死」；纸面 §8 风险表）。
 *
 * ① 稳定身份：MapLayer.id 随机 UUID 不用于采集/选中态（主库层用 `maindb:<layerId>`，写后刷新采集态不丢）；
 * ② SHP 分支一行不动：AppViewModel 按 `type == MAIN_DB` 分流走 MainDbFeatureEditor，不误调 SHP 写回；
 * ③ JONYID 不复用 / 同事务 feat+seq+audit / rev CAS / 写后回读自检 / 失败回滚；
 * ④ map_layers.json 污染防回归：选中/追加/删除/显隐后保存都不写 MAIN_DB 进 map_layers.json。
 */
class Phase2SourcePinTest {

    private fun read(rel: String): String {
        val candidates = listOf("src/main/java/com/example/xiaofucamera/$rel", "app/src/main/java/com/example/xiaofucamera/$rel")
        val f = candidates.map { File(it) }.firstOrNull { it.isFile }
            ?: error("源文件不在预期位置：$rel（cwd=${File(".").absolutePath}）")
        return f.readText()
    }

    private fun stripComments(src: String): String =
        src.lineSequence().map { it.substringBefore("//") }.joinToString("\n")

    private val vm: String by lazy { stripComments(read("presentation/viewmodel/AppViewModel.kt")) }
    private val mapScreen: String by lazy { stripComments(read("presentation/screen/MapScreen.kt")) }
    private val editor: String by lazy { stripComments(read("data/store/MainDbFeatureEditor.kt")) }
    private val projectDb: String by lazy { stripComments(read("data/store/ProjectDb.kt")) }
    private val layerPanel: String by lazy { stripComments(read("presentation/screen/LayerManagerPanel.kt")) }

    // ---- ① 稳定身份（钉死①） ----

    @Test
    fun `P2-钉死1 主库层稳定 id 与 meta 写入加载链`() {
        val bridge = stripComments(read("data/store/MainDbBridge.kt"))
        assertTrue(bridge.contains("id = MainDbLayerMeta.layerKey(layer.layerId)"))
        assertTrue(bridge.contains("jonyid = row.jonyid"))
        // 单层重读入口存在（写后只刷新一层，不整体重建）
        assertTrue(bridge.contains("fun loadMainDbLayer("))
        // AppViewModel 写后用单层重读并按稳定 id 替换（采集态 collectTargetId 不丢）
        val appendDb = vm.substringAfter("private fun appendFeatureToMainDb(")
            .substringBefore("private fun deleteFeatureFromMainDb(")
        assertTrue(appendDb.contains("loadMainDbLayer(appContext, layer.name)"))
        assertTrue(appendDb.contains("if (l.id == layer.id) refreshed else l"))
        assertFalse("写后不得整体 loadMapLayers（会重建 id 踢掉采集态）", appendDb.contains("loadMapLayers()"))
        // 选中态自动落到 JONY 身份键
        assertTrue(appendDb.contains("MapSpotKey.jonySpotId(outcome.jonyid)"))
        // 删除后同样按稳定 id 替换
        val deleteDb = vm.substringAfter("private fun deleteFeatureFromMainDb(")
            .substringBefore("private fun jonyidOf(")
        assertTrue(deleteDb.contains("if (l.id == layer.id) refreshed else l"))
    }

    // ---- ② SHP 分支一行不动（钉死②） ----

    @Test
    fun `P2-钉死2 追加入口按 type 分流_主库走编辑器_SHP 只读拒绝`() {
        val appendFn = vm.substringAfter("fun appendFeatureToShp(")
            .substringBefore("private fun appendFeatureToMainDb(")
        // 分流在主库分支最前（早于 SHP 只读拒绝逻辑）
        val branchIdx = appendFn.indexOf("if (layer.type == LayerType.MAIN_DB)")
        val shpIdx = appendFn.indexOf("AppendFeatureResult.Rejected")
        assertTrue("主库分流必须先于 SHP 只读拒绝", branchIdx in 0 until shpIdx)
        assertTrue(appendFn.contains("appendFeatureToMainDb(layer, type, points, onResult)"))
        // 阶段 3 R1（Q-FD-04/FD-D03）：旧 SHP 只读过渡窗——追加一律拒绝，不碰任何文件
        assertTrue(appendFn.contains("AppendFeatureResult.Rejected("))
        assertTrue(appendFn.contains("EditGeometryCode.NOT_COLLECTABLE.name"))
        assertFalse("旧 SHP 不再走字节写回", appendFn.contains("ShpLayerAppender"))
        assertFalse("旧 SHP 不再走 SHP 根与重建", appendFn.contains("ShpDataRoot.from"))
        assertFalse("旧 SHP 不再失效图层缓存", appendFn.contains("layerCacheManager()"))

        // 主库分支不碰 SHP 写回资产
        val mainDbFn = vm.substringAfter("private fun appendFeatureToMainDb(")
            .substringBefore("private fun deleteFeatureFromMainDb(")
        assertFalse(mainDbFn.contains("ShpLayerAppender"))
        assertFalse(mainDbFn.contains("ShpDataRoot"))
        assertFalse(mainDbFn.contains("layerCacheManager"))
        assertTrue(mainDbFn.contains("MainDbFeatureEditor("))
        assertTrue(mainDbFn.contains("layerId = meta.layerId"))
    }

    @Test
    fun `P2-钉死2b 删除入口按 type 分流_主库按 JONYID_SHP 只读拒绝`() {
        val deleteFn = vm.substringAfter("fun deleteFeatureFromShp(")
            .substringBefore("private fun appendFeatureToMainDb(")
        val branchIdx = deleteFn.indexOf("if (layer.type == LayerType.MAIN_DB)")
        val shpIdx = deleteFn.indexOf("DeleteFeatureResult.Rejected")
        assertTrue("主库分流必须先于 SHP 只读拒绝", branchIdx in 0 until shpIdx)
        assertTrue(deleteFn.contains("deleteFeatureFromMainDb(layer, selection, onResult)"))
        // 阶段 3 R1（Q-FD-04/FD-D03）：旧 SHP 只读过渡窗——删除一律拒绝，不碰任何文件
        assertTrue(deleteFn.contains("DeleteFeatureResult.Rejected("))
        assertTrue(deleteFn.contains("EditGeometryCode.NOT_COLLECTABLE.name"))
        assertFalse("旧 SHP 不再走字节删除", deleteFn.contains("ShpLayerDeleter"))
        assertFalse("旧 SHP 不再失效图层缓存", deleteFn.contains("layerCacheManager()"))
        // P2-10：签名带 SelectedSpot（layerId+jonyid 来源），不靠层名反查
        val sig = vm.substringAfter("fun deleteFeatureFromShp(").substringBefore(") {")
        assertTrue(sig.contains("selection: SelectedSpot"))
        val mainDbDelete = vm.substringAfter("private fun deleteFeatureFromMainDb(")
            .substringBefore("private fun jonyidOf(")
        assertTrue(mainDbDelete.contains("jonyidOf(selection.spotId)"))
        assertTrue(mainDbDelete.contains("layerId = meta.layerId"))
        assertTrue(mainDbDelete.contains("expectRev = meta.rev"))
        assertTrue(mainDbDelete.contains("jonyid = jonyid"))
        assertFalse("主库删除不得用层名反查库层", mainDbDelete.contains("findLayerByName"))
        assertFalse(mainDbDelete.contains("ShpLayerDeleter"))
        assertFalse(mainDbDelete.contains("layerCacheManager"))
    }

    // ---- ③ 事务/seq/audit/CAS/自检（钉死③） ----

    @Test
    fun `P2-钉死3 编辑器单事务含 seq_feat_rev_audit 与回读自检`() {
        val appendFn = editor.substringAfter("fun append(").substringBefore("fun delete(")
        assertTrue(appendFn.contains("db.beginTransaction()"))
        assertTrue(appendFn.contains("SeqAllocator(db, layerId).allocate()"))
        assertTrue(appendFn.contains("db.insertFeatureBatch(layerId, listOf(row)"))
        assertTrue(appendFn.contains("db.setMeta(revKey, (curRev + 1).toString())"))
        assertTrue(appendFn.contains("op = OP_APPEND"))
        assertTrue(appendFn.contains("db.endTransaction(true)"))
        assertTrue(appendFn.contains("runCatching { db.endTransaction(false) }"))
        assertTrue("写前 CAS", appendFn.contains("if (curRev != expectRev)"))
        assertTrue("写后回读自检", appendFn.contains("db.findFeatureByJonyId(layerId, jonyid)"))
        assertTrue(EDITOR_CONSTANTS_CHECK())

        val deleteFn = editor.substringAfter("fun delete(").substringBefore("private fun reject(")
        assertTrue(deleteFn.contains("db.beginTransaction()"))
        assertTrue(deleteFn.contains("db.deleteFeatureByJonyId(layerId, jonyid)"))
        assertTrue(deleteFn.contains("op = OP_DELETE"))
        assertTrue(deleteFn.contains("if (curRev != expectRev)"))
        assertTrue(deleteFn.contains("db.endTransaction(true)"))
        assertTrue(deleteFn.contains("runCatching { db.endTransaction(false) }"))
        assertTrue(deleteFn.contains("db.findFeatureByJonyId(layerId, jonyid)"))
        assertFalse("删除不回收 seq（不得 writeSeq）", deleteFn.contains("writeSeq"))
        assertFalse("删除不碰照片目录/文件", deleteFn.contains("SpotPhotoDirectory"))
        assertFalse("删除不碰文件系统", deleteFn.contains("File("))
        assertTrue(editor.contains("const val OP_APPEND = \"APPEND\""))
        assertTrue(editor.contains("const val OP_DELETE = \"DELETE\""))
    }

    private fun EDITOR_CONSTANTS_CHECK(): Boolean =
        editor.contains("db.insertAudit(") && editor.contains("AuditDetailPolicy.clamp(detail)")

    @Test
    fun `T-P2-01 ProjectDb 新方法签名与普通 SQL_无 PRAGMA 无新语法`() {
        assertTrue(projectDb.contains("override fun findFeatureByJonyId(layerId: Long, jonyid: Long): FeatureRow?"))
        assertTrue(projectDb.contains("override fun deleteFeatureByJonyId(layerId: Long, jonyid: Long): Boolean"))
        assertTrue(projectDb.contains("WHERE jonyid=? LIMIT 1"))
        assertTrue(projectDb.contains("DELETE FROM feat_\$layerId WHERE jonyid=?"))
        assertTrue(projectDb.contains("executeUpdateDelete() > 0"))
        assertTrue(projectDb.contains("val table = \"feat_\$layerId\""))
    }

    @Test
    fun `P2-钉死3b 新增 SQL 只用普通 SELECT_DELETE_不含 PRAGMA 与新语法`() {
        val findFn = projectDb.substringAfter("override fun findFeatureByJonyId(")
            .substringBefore("override fun deleteFeatureByJonyId(")
        val deleteFn = projectDb.substringAfter("override fun deleteFeatureByJonyId(")
            .substringBefore("private fun tableHasBbox(")
        assertFalse(findFn.contains("PRAGMA"))
        assertFalse(deleteFn.contains("PRAGMA"))
        assertFalse("A10 SQLite 3.22 无 RETURNING", deleteFn.contains("RETURNING"))
        assertFalse(deleteFn.contains("ON CONFLICT"))
        assertTrue(findFn.contains("FROM \$table WHERE jonyid=?"))
        assertTrue(deleteFn.contains("DELETE FROM feat_"))
        // 删除影响行数用 executeUpdateDelete（不依赖 changes() 跨连接）
        assertTrue(deleteFn.contains("executeUpdateDelete"))
    }

    // ---- ④ map_layers.json 污染防回归（钉死④） ----

    @Test
    fun `P2-钉死4 所有 saveLayers 调用仍经 persistable 过滤主库层`() {
        val lines = vm.lines()
        val callIdx = lines.withIndex().filter { "saveLayers(" in it.value }
        assertTrue("应至少保留 saveLayers 调用点", callIdx.isNotEmpty())
        for ((idx, line) in callIdx) {
            val window = lines.subList(maxOf(0, idx - 3), minOf(lines.size, idx + 4)).joinToString("\n")
            assertTrue(
                "L${idx + 1} 的 saveLayers 未包 persistable：$line",
                window.contains("persistable"),
            )
        }
        // 主库写回/显隐路径不直接写 map_layers.json
        val appendDb = vm.substringAfter("private fun appendFeatureToMainDb(")
            .substringBefore("private fun deleteFeatureFromMainDb(")
        assertFalse(appendDb.contains("saveLayers"))
        val deleteDb = vm.substringAfter("private fun deleteFeatureFromMainDb(")
            .substringBefore("private fun jonyidOf(")
        assertFalse(deleteDb.contains("saveLayers"))
        // 显隐记忆写独立 prefs（updateMapLayers 中调用 setLayerHidden）
        val updateFn = vm.substringAfter("fun updateMapLayers(")
            .substringBefore("private fun List<MapLayer>.shpDirNames(")
        assertTrue(updateFn.contains("MainDbBridge.setLayerHidden(appContext, current.name, !current.isVisible)"))
        assertTrue(updateFn.contains("LayerRegistry.persistable"))
    }

    @Test
    fun `P2-钉死4b 主库层在图层管理只读_重命名改字段删层禁用`() {
        // ViewModel 三道护栏
        assertTrue(
            vm.substringAfter("fun removeMapLayer(").take(800)
                .contains("if (layer.type == LayerType.MAIN_DB)")
        )
        assertTrue(
            vm.substringAfter("fun setMapLayerIdField(").take(600)
                .contains("if (layer.type == LayerType.MAIN_DB)")
        )
        assertTrue(
            vm.substringAfter("fun renameMapLayer(").take(600)
                .contains("if (layer.type == LayerType.MAIN_DB)")
        )
        // 面板菜单：ID 字段/重命名/移除图层三项在主库层不出现
        val menuRegion = layerPanel.substringAfter("val legacyFlags = vectorLayerPrefs[layer.name]")
            .substringBefore("// 在线影像：只需要眼睛")
        assertTrue(menuRegion.contains("if (layer.type != LayerType.MAIN_DB) {"))
        assertFalse(
            "主库层分支下不得出现裸 onLayerRemove(layer)",
            menuRegion.substringBefore("if (layer.type != LayerType.MAIN_DB) {").contains("onLayerRemove(layer)"),
        )
    }

    // ---- 点选/选中/删除接线（MapScreen） ----

    @Test
    fun `P2-MapScreen 删除传 SelectedSpot_主子库层可删_采集判定含主库层`() {
        assertTrue(mapScreen.contains("onDeleteFeature: ("))
        val deleteParam = mapScreen.substringAfter("onDeleteFeature: (").substringBefore(") -> Unit")
        assertTrue(deleteParam.contains("selection: SelectedSpot"))
        assertTrue(mapScreen.contains("onDeleteFeature(delLayer, delIndex, pending.selection)"))
        assertTrue(mapScreen.contains("pendingDelete = PendingDelete(target, sel.featureIndex ?: -1, sel)"))
        assertTrue(mapScreen.contains("attrMapLayer?.takeIf { it.type == LayerType.MAIN_DB && it.mainDbMeta != null }"))
        assertTrue(mapScreen.contains("MapCollectRules.isDrawableTarget(target)"))
        assertFalse(mapScreen.contains("target.type == LayerType.SHP) {\n                if (appendBusy)"))
    }

    // ---- 属性页旧键只读合并 ----

    @Test
    fun `P2-属性页 照片栏走 PhotoLegacyKeyResolver_非主库层不映射`() {
        val attrScreen = stripComments(read("presentation/screen/SpotAttributeScreen.kt"))
        assertTrue(attrScreen.contains("PhotoLegacyKeyResolver.listPhotos("))
        assertTrue(attrScreen.contains("allowLegacyPhotoKeys"))
        val nav = stripComments(read("presentation/navigation/AppNavHost.kt"))
        assertTrue(nav.contains("val attrAllowLegacy = attrLayer?.type =="))
        assertTrue(nav.contains("allowLegacyPhotoKeys = attrAllowLegacy"))
    }
}
