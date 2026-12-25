package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.core.MapCollectRules
import com.example.xiaofucamera.core.layer.LayerRegistry
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 阶段 3 R1（Q-FD-01~16 / T-FD-03/04/07/08/09/10/23/24/32）源码钉。
 *
 * 冻结口径：导入/新建唯一进主库；旧 SHP 只读（可看可迁不可写）；无 flag、无问询框；
 * 迁移入口与半成品提示接线齐全；照片目录不碰；map_layers.json 不写 MAIN_DB。
 */
class ShpFreezeSourceTest {

    private fun src(rel: String): String {
        val candidates = listOf(
            "app/src/main/java/com/example/xiaofucamera/$rel",
            "src/main/java/com/example/xiaofucamera/$rel",
        )
        return candidates.map { File(it) }.firstOrNull { it.isFile }?.readText()
            ?: error("找不到源码 $rel（cwd=${File(".").absolutePath}）")
    }

    private val vm: String by lazy { src("presentation/viewmodel/AppViewModel.kt") }
    private val mapScreen: String by lazy { src("presentation/screen/MapScreen.kt") }
    private val panel: String by lazy { src("presentation/screen/LayerManagerPanel.kt") }
    private val settings: String by lazy { src("presentation/screen/SettingsScreen.kt") }
    private val navHost: String by lazy { src("presentation/navigation/AppNavHost.kt") }
    private val bridge: String by lazy { src("data/store/MainDbBridge.kt") }
    private val migrator: String by lazy { src("data/store/ShpToMainDbMigrator.kt") }
    private val editor: String by lazy { src("data/store/MainDbFeatureEditor.kt") }
    private val rules: String by lazy { src("core/MapCollectRules.kt") }

    @Test
    fun `T-FD-03 旧 SHP 追加与删除一律拒绝_不调 Appender_Deleter`() {
        val appendFn = vm.substringAfter("fun appendFeatureToShp(").substringBefore("/**")
        assertTrue(appendFn.contains("if (layer.type == LayerType.MAIN_DB)"))
        assertTrue(appendFn.contains("appendFeatureToMainDb(layer, type, points, onResult)"))
        assertTrue(appendFn.contains("AppendFeatureResult.Rejected("))
        assertTrue(appendFn.contains("EditGeometryCode.NOT_COLLECTABLE.name"))
        assertTrue(appendFn.contains("旧 SHP 图层只读（请先迁入主库）"))
        assertFalse(appendFn.contains("ShpLayerAppender"))
        assertFalse(appendFn.contains("ShpLayerDeleter"))
        assertFalse(appendFn.contains("layerCacheManager()"))

        val deleteFn = vm.substringAfter("fun deleteFeatureFromShp(").substringBefore("/**")
        assertTrue(deleteFn.contains("if (layer.type == LayerType.MAIN_DB)"))
        assertTrue(deleteFn.contains("deleteFeatureFromMainDb(layer, selection, onResult)"))
        assertTrue(deleteFn.contains("DeleteFeatureResult.Rejected("))
        assertTrue(deleteFn.contains("EditGeometryCode.NOT_COLLECTABLE.name"))
        assertTrue(deleteFn.contains("旧 SHP 图层只读（请先迁入主库）"))
        assertFalse(deleteFn.contains("ShpLayerAppender"))
        assertFalse(deleteFn.contains("ShpLayerDeleter"))

        assertEquals("旧 SHP 图层只读（请先迁入主库）", MapCollectRules.HINT_SHP_READONLY)
    }

    @Test
    fun `T-FD-04 旧 SHP 不可重命名_不可移除_不可改ID_守卫在删改前_源目录不删`() {
        // 移除：SHP 拒绝分支在真正删目录代码之前，并直接 return
        val removeHead = vm.substringAfter("fun removeMapLayer(").substringBefore("val remaining")
        assertTrue(removeHead.contains("if (layer.type == LayerType.MAIN_DB)"))
        assertTrue(removeHead.contains("LayerType.SHP"))
        assertTrue(removeHead.contains("只读，禁止移除图层（请先迁入主库）"))
        assertTrue(removeHead.contains("return"))
        assertFalse(removeHead.contains("shpLayerStore"))
        assertFalse(removeHead.contains("delete"))

        // 重命名：SHP 拒绝分支在改名落盘代码之前
        val renameFn = vm.substringAfter("fun renameMapLayer(")
        val guardAt = renameFn.indexOf("只读，禁止重命名（请先迁入主库）")
        val writeAt = renameFn.indexOf("shpLayerStore.renameDisplayName")
        assertTrue("重命名守卫必须在落盘前", guardAt in 0 until writeAt)
        assertTrue(renameFn.substring(0, guardAt).contains("LayerType.SHP"))

        // 改 ID 字段：SHP 拒绝分支在写入前
        val idFn = vm.substringAfter("fun setMapLayerIdField(").substringBefore("val updated =")
        assertTrue(idFn.contains("只读，禁止改 ID 字段（请先迁入主库）"))
        assertTrue(idFn.contains("return"))
    }

    @Test
    fun `T-FD-03b 半成品层三写入口全拒并给统一提示`() {
        val count = Regex("if \\(ShpImporter\\.isIncomplete\\(db, layerId\\)\\)").findAll(editor).count()
        assertTrue("append/delete/updateField 三处都要拦半成品（实际 $count）", count >= 3)
        assertTrue(editor.contains("MapCollectRules.HINT_MAINDB_INCOMPLETE"))
        assertEquals("迁移未完成，可重试", MapCollectRules.HINT_MAINDB_INCOMPLETE)
        // 属性模型（buildEditModel）与加载层（buildMapLayer）同样置只读 + 原因
        val attrRules = src("core/layer/MainDbAttrRules.kt")
        assertTrue(attrRules.contains("if (incomplete) MapCollectRules.HINT_MAINDB_INCOMPLETE"))
        assertTrue(bridge.contains("incomplete = ShpImporter.isIncomplete(db, layer.layerId)"))
        assertTrue(bridge.contains("if (incomplete) MapCollectRules.HINT_MAINDB_INCOMPLETE"))
    }

    @Test
    fun `T-FD-07 导入唯一去向主库_无 SHP 导入入口与问询框`() {
        assertFalse(mapScreen.contains("startShpBuild"))
        assertFalse(mapScreen.contains("导入为 SHP 图层"))
        assertFalse(mapScreen.contains("pendingShpDestination"))
        assertFalse(mapScreen.contains("pendingShpConflict"))
        assertFalse(mapScreen.contains("finishShpImport"))
        assertFalse(mapScreen.contains("ShpDestinationChoice"))
        assertFalse(mapScreen.contains("mainDbImportFlag"))
        // 三处导入（SAF 拷贝 / API<29 直路径 / ZIP）全部走 onMainDbImport
        assertTrue(Regex("onMainDbImport\\(").findAll(mapScreen).count() >= 3)
        assertTrue(mapScreen.contains("已导入工程主库"))
        assertTrue(mapScreen.contains("主库导入失败："))
        // 新建 = 主库空层
        assertTrue(mapScreen.contains("onNewLayer = { draft ->"))
        assertTrue(mapScreen.contains("onCreateMainDbLayer("))
        assertTrue(mapScreen.contains("已新建图层"))
        // 面板底部主库导出不再依赖 flag
        assertTrue(mapScreen.contains("layers.any { it.type == com.example.xiaofucamera.domain.model.LayerType.MAIN_DB }"))
    }

    @Test
    fun `T-FD-08 导入同名冲突拒绝文案_半成品才允许续传`() {
        val fn = bridge.substringAfter("fun importShpToMainDb(").substringBefore("private fun geometryOf(")
        val checkAt = fn.indexOf("findLayerByName(displayName)")
        val importAt = fn.indexOf("importer.import(")
        assertTrue("同名检查在导入前", checkAt in 0 until importAt)
        assertTrue(fn.contains("if (existing != null && !ShpImporter.isIncomplete(db, existing.layerId))"))
        assertTrue(fn.contains("已存在主库（不覆盖；请先在图层管理处理）"))
        assertTrue(fn.contains("throw IllegalStateException("))
        // 空层（0 要素）不再被拒（Q-FD-07）
        assertFalse(fn.contains("SHP 无可用要素"))
    }

    @Test
    fun `T-FD-09 ZIP 含 SHP 直走主库导入_不落 data 目录`() {
        val zipStart = mapScreen.indexOf("is SafShpCopier.ZipImport.Success ->")
        assertTrue(zipStart > 0)
        val zipRegion = mapScreen.substring(zipStart, minOf(mapScreen.length, zipStart + 3500))
        assertTrue(zipRegion.contains("onMainDbImport("))
        assertTrue(zipRegion.contains("set.shpFile"))
        assertFalse(zipRegion.contains("startShpBuild"))
        assertFalse(zipRegion.contains("finishShpImport"))
        // 成功与失败分支都清 staging
        assertTrue(zipRegion.contains("zipImporter.cleanupStaging(zipStaging)"))
    }

    @Test
    fun `T-FD-10 map_layers_json 不写 MAIN_DB_各类保存都过 persistable`() {
        val mainLayer = MapLayer(id = "maindb:1", name = "主库层", type = LayerType.MAIN_DB)
        val shp = MapLayer(name = "旧SHP", type = LayerType.SHP)
        val kml = MapLayer(name = "kml", type = LayerType.KML)
        assertEquals(
            listOf("旧SHP", "kml"),
            LayerRegistry.persistable(listOf(mainLayer, shp, kml)).map { it.name },
        )
        // 迁移成功路径：saveLayers 只写 persistable 后的剩余列表
        val migrateFn = vm.substringAfter("fun migrateShpLayerToMainDb(")
            .substringBefore("private fun disposeArchiveDir(")
        assertTrue(migrateFn.contains("LayerRegistry.persistable(remaining)"))
        assertTrue(migrateFn.contains("mapLayerRepository.saveLayers("))
    }

    @Test
    fun `T-FD-23 迁移成功后清运行时层_清单_偏好_缓存并重载主库层`() {
        val migrateFn = vm.substringAfter("fun migrateShpLayerToMainDb(")
            .substringBefore("private fun disposeArchiveDir(")
        assertTrue(migrateFn.contains("ShpToMainDbMigrator("))
        assertTrue(migrateFn.contains("layerCacheManager().invalidateLayer(dirName)"))
        assertTrue(migrateFn.contains("spotRepository.removeVectorLayer(rt.layerName)"))
        assertTrue(migrateFn.contains("vectorLayerManifest.remove(rt.layerName)"))
        assertTrue(migrateFn.contains("vectorLayerPrefs.remove(layer.name)"))
        assertTrue(migrateFn.contains("loadMapLayers()"))
        assertTrue(migrateFn.contains("onDone(true, null)"))
        // 失败分支同样重载（半成品状态上屏）并原样回报原因
        assertTrue(migrateFn.contains("onDone(false, outcome.reason)"))
    }

    @Test
    fun `T-FD-24 迁移路径不触碰照片目录_图片归档规则不变`() {
        assertFalse(migrator.contains("photomark"))
        assertFalse(migrator.contains("SpotPhotoDirectory"))
        assertFalse(migrator.contains("disposeArchiveDir"))
        val migrateFn = vm.substringAfter("fun migrateShpLayerToMainDb(")
            .substringBefore("private fun disposeArchiveDir(")
        assertFalse(migrateFn.contains("disposeArchiveDir"))
        assertFalse(migrateFn.contains("SpotPhotoDirectory"))
        assertFalse(migrateFn.contains("photomark"))
        assertFalse(migrateFn.contains("photoMark"))
        assertFalse(migrateFn.contains("deleteRecursively"))
    }

    @Test
    fun `T-FD-32 源码钉_旧SHP只读文案_导入新建唯一去向_UI入口与开关已撤`() {
        // 旧 SHP 只读常量与文案
        assertTrue(rules.contains("const val HINT_SHP_READONLY = \"旧 SHP 图层只读（请先迁入主库）\""))
        assertTrue(rules.contains("const val HINT_MAINDB_INCOMPLETE = \"迁移未完成，可重试\""))
        // 冻结规则：下拉只列 MAIN_DB；手绘目标只认 MAIN_DB
        assertTrue(rules.contains("it.type == LayerType.MAIN_DB && isVisibleOf(it) && isCollectable(it)"))
        // 设置页：实验开关已撤
        assertFalse(settings.contains("实验：工程主库"))
        assertFalse(settings.contains("mainDbImportFlag"))
        assertFalse(settings.contains("onToggleMainDbImport"))
        // 桥：flag 全撤
        assertFalse(bridge.contains("flagEnabled"))
        assertFalse(bridge.contains("setFlag"))
        assertTrue(bridge.contains("fun createEmptyLayer("))
        // 导航接线：新建与迁移都接 ViewModel
        assertTrue(navHost.contains("onCreateMainDbLayer = { draft, onDone, onError ->"))
        assertTrue(navHost.contains("appViewModel.createMainDbLayer(draft, onDone, onError)"))
        assertTrue(navHost.contains("onMigrateShpLayer = { layer, onDone ->"))
        assertTrue(navHost.contains("appViewModel.migrateShpLayerToMainDb(layer, onDone)"))
        assertFalse(navHost.contains("mainDbImportFlag"))
        // 图层面板：旧 SHP 行只读 + 「迁入主库」入口 + 确认框 + 半成品提示
        assertTrue(panel.contains("onMigrateShpLayer: (MapLayer, (Boolean, String?) -> Unit) -> Unit"))
        assertTrue(panel.contains("add(LayerMenuItem(\"迁入主库\")"))
        assertTrue(panel.contains("将旧 SHP 图层「${'$'}{migrate.name}」迁入工程主库"))
        assertTrue(panel.contains("archive/shp/"))
        assertTrue(panel.contains("开始迁移"))
        assertTrue(panel.contains("旧 SHP 只读（可迁入主库）"))
        assertTrue(panel.contains("\"迁移未完成\""))
        assertTrue(mapScreen.contains("onMigrateShpLayer = onMigrateShpLayer"))
        // 半成品 UI 提示文案来自同一常量（MapCollectRules.HINT_MAINDB_INCOMPLETE）
        val incompleteHandled = panel.contains("HINT_MAINDB_INCOMPLETE") ||
            panel.contains("MapCollectRules.HINT_MAINDB_INCOMPLETE")
        assertTrue(incompleteHandled)
        assertNotNull(MapCollectRules.unavailableHint(
            MapLayer(
                name = "半成品",
                type = LayerType.MAIN_DB,
                mainDbMeta = com.example.xiaofucamera.domain.model.MainDbLayerMeta(
                    layerId = 1, geomType = "POINT", srid = 4490, nameField = null,
                    featureCount = 1, collectable = false,
                    blockReason = MapCollectRules.HINT_MAINDB_INCOMPLETE,
                ),
            )
        ))
    }
}
