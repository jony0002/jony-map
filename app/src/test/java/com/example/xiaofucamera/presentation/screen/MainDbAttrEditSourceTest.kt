package com.example.xiaofucamera.presentation.screen

import com.example.xiaofucamera.data.store.MainDbFeatureEditor
import com.example.xiaofucamera.data.store.MainDbSchema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 阶段 3 G1 源码钉（T-G1-35~44；纸面 §5.4/§5.5）。
 *
 * 钉死：非主库属性页只读路径不删（默认参数保逐位不变）、保存传模型 rev、入口仅可编行可点、
 * 只读原因上屏、不写 photo_ref、schema v1/PRAGMA/A10 SQL 纪律、SHP 链路零改动、不写 map_layers.json。
 */
class MainDbAttrEditSourceTest {

    private fun read(rel: String): String {
        val candidates = listOf("src/main/java/com/example/xiaofucamera/$rel", "app/src/main/java/com/example/xiaofucamera/$rel")
        val f = candidates.map { File(it) }.firstOrNull { it.isFile }
            ?: error("源文件不在预期位置：$rel（cwd=${File(".").absolutePath}）")
        return f.readText()
    }

    private fun stripComments(src: String): String =
        src.replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
            .lineSequence().map { it.substringBefore("//") }.joinToString("\n")

    private val screen: String by lazy { stripComments(read("presentation/screen/SpotAttributeScreen.kt")) }
    private val projectDb: String by lazy { stripComments(read("data/store/ProjectDb.kt")) }
    private val editor: String by lazy { stripComments(read("data/store/MainDbFeatureEditor.kt")) }
    private val vm: String by lazy { stripComments(read("presentation/viewmodel/AppViewModel.kt")) }
    private val nav: String by lazy { stripComments(read("presentation/navigation/AppNavHost.kt")) }
    private val rules: String by lazy { stripComments(read("core/layer/MainDbAttrRules.kt")) }

    // ---- T-G1-35 只读路径不删 + 新参数默认值 ----

    @Test
    fun `T-G1-35 属性页旧只读路径保留_新参数默认 null或false`() {
        assertTrue("旧属性加载调用必须在", screen.contains("onLoadAttributes(layerName, featureIndex)"))
        assertTrue("旧 AttributeTable 必须在", screen.contains("AttributeTable("))
        assertTrue(screen.contains("isMainDbLayer: Boolean = false"))
        assertTrue(screen.contains("onLoadMainDbAttr: (suspend (layerName: String, spotId: String) -> MainDbAttrEditModel?)? = null"))
        assertTrue(screen.contains("onSaveMainDbAttr: ((layerName: String, spotId: String, expectRev: Long, fieldId: Long, raw: String?, onDone: (Boolean, String?) -> Unit) -> Unit)? = null"))
        // 非主库分支仍回旧表（条件渲染，不改旧函数）
        assertTrue(screen.contains("else {\n                    AttributeTable(attributes, loadingError)"))
        // 导航：仅主库层置 true，并传两个主库回调
        assertTrue(nav.contains("isMainDbLayer = attrLayer?.type =="))
        assertTrue(nav.contains("onLoadMainDbAttr = appViewModel::loadMainDbAttrModel"))
        assertTrue(nav.contains("onSaveMainDbAttr = appViewModel::saveMainDbAttrField"))
    }

    // ---- T-G1-36 保存判据：传模型 rev + 可编才渲染入口 ----

    @Test
    fun `T-G1-36 保存传模型 expectRev_可编且可编字段才可点`() {
        val saveCall = screen.substringAfter("onSaveMainDbAttr(").substringBefore(") { ok, err ->")
        assertTrue(saveCall.contains("modelForEdit.rev"))
        assertTrue(saveCall.contains("editingField.fieldId"))
        assertTrue(saveCall.contains("raw"))
        assertTrue(screen.contains("val clickable = model.editable && field.editable"))
        assertTrue(screen.contains(".then(if (clickable) Modifier.clickable { onEdit(field) } else Modifier)"))
        // 保存成功 → 关框 + tick++ 重读（拿新 rev）；失败 → 框内红字不关框
        assertTrue(screen.contains("mainDbTick++"))
        assertTrue(screen.contains("mainDbSaveError = err ?: \"保存失败\""))
        assertTrue(screen.contains("LaunchedEffect(isMainDbLayer, layerName, spotId, mainDbTick)"))
        // 对话框只有单字段（不出现批量/属性表入口）
        assertFalse(screen.contains("批量"))
    }

    // ---- T-G1-37 只读原因上屏 + 不可编行无 clickable ----

    @Test
    fun `T-G1-37 只读原因渲染_不可编字段行无点击`() {
        assertTrue(screen.contains("\"只读：\${model.blockReason ?: \"只读\"}\""))
        assertTrue(screen.contains("if (!model.editable)"))
        assertTrue(screen.contains("if (!field.editable && field.readOnlyReason != null)"))
        assertTrue(screen.contains("\"只读：\${field.readOnlyReason}\""))
        // 行级 clickable 由 clickable 变量门控（不可编行拼的是 Modifier，不带 clickable）
        assertFalse(screen.contains("Row(\n                    modifier = Modifier\n                        .fillMaxWidth()\n                        .background(\n                            if (index % 2 == 0) MaterialTheme.colorScheme.surface\n                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f)\n                        )\n                        .clickable { onEdit(field) }"))
        // 对话框取消/保存中不可 dismiss
        assertTrue(screen.contains("enabled = !saving"))
        assertTrue(screen.contains("onDismissRequest = { if (!saving) onCancel() }"))
    }

    // ---- T-G1-38 不写 photo_ref ----

    @Test
    fun `T-G1-38 G1 新文件与改动不写 photo_ref`() {
        val g1Files = mapOf(
            "MainDbAttrRules.kt" to rules,
            "MainDbAttrEditModel.kt" to stripComments(read("domain/model/MainDbAttrEditModel.kt")),
            "MainDbFeatureEditor.kt" to editor,
            "SpotAttributeScreen.kt" to screen,
        )
        for ((name, src) in g1Files) {
            assertFalse("$name 不得出现 photo_ref", src.contains("photo_ref"))
        }
        // ProjectDb 仅在既有 deleteLayer 里有 photo_ref（G1 不改清层）；updateFeatureAttr 区间不得出现
        val updateFn = projectDb.substringAfter("override fun updateFeatureAttr(")
            .substringBefore("override fun listDict(")
        assertFalse(updateFn.contains("photo_ref"))
        val vmNew = vm.substringAfter("suspend fun loadMainDbAttrModel(")
            .substringBefore("fun removeMapLayer(")
        assertFalse(vmNew.contains("photo_ref"))
    }

    // ---- T-G1-39 schema 不变 ----

    @Test
    fun `T-G1-39 schema 仍 v1_DDL 零改动`() {
        assertEquals(1, MainDbSchema.SCHEMA_VERSION)
        val schema = stripComments(read("data/store/MainDbSchema.kt"))
        assertTrue(schema.contains("const val SCHEMA_VERSION = 1"))
        assertFalse(schema.contains("SCHEMA_VERSION = 2"))
        // 特征表 DDL 模板仍按 c_<field_id> 生成
        assertTrue(schema.contains("c_\${it.fieldId} \${it.sqlType}"))
    }

    // ---- T-G1-40 PRAGMA 纪律 ----

    @Test
    fun `T-G1-40 新增 SQL 无 PRAGMA_新增方法用 compileStatement 与 executeUpdateDelete`() {
        val updateFn = projectDb.substringAfter("override fun updateFeatureAttr(")
            .substringBefore("override fun listDict(")
        assertFalse(updateFn.contains("PRAGMA"))
        assertTrue(updateFn.contains("compileStatement("))
        assertTrue(updateFn.contains("executeUpdateDelete()"))
        val listDictFn = projectDb.substringAfter("override fun listDict(")
            .substringBefore("private fun tableHasBbox(")
        assertFalse(listDictFn.contains("PRAGMA"))
        assertTrue(listDictFn.contains("ORDER BY ord"))
        // ProjectDb 既有 PRAGMA 基线仍在（rawQuery 形态）
        assertTrue(Regex("""rawQuery\s*\(\s*"PRAGMA""").findAll(projectDb).count() >= 4)
    }

    // ---- T-G1-41 A10 SQL 兼容 ----

    @Test
    fun `T-G1-41 普通 UPDATE 无 UPSERT 无 RETURNING`() {
        val updateFn = projectDb.substringAfter("override fun updateFeatureAttr(")
            .substringBefore("override fun listDict(")
        assertFalse(updateFn.contains("ON CONFLICT"))
        assertFalse(updateFn.contains("RETURNING"))
        assertFalse(updateFn.contains("UPSERT"))
        assertTrue(updateFn.contains("UPDATE feat_\$layerId SET c_\$fieldId=?, updated_at=? WHERE jonyid=?"))
    }

    // ---- T-G1-42 SHP 链路零改动 ----

    @Test
    fun `T-G1-42 SHP 写回器不引用 G1_属性页默认对 SHP 只读`() {
        for (rel in listOf("data/layer/ShpLayerAppender.kt", "data/layer/ShpLayerDeleter.kt")) {
            val src = stripComments(read(rel))
            assertFalse("$rel 不得引用 G1 属性编辑", src.contains("MainDbAttr"))
            assertFalse("$rel 不得引用 updateFeatureAttr", src.contains("updateFeatureAttr"))
        }
        val appender = stripComments(read("data/layer/ShpLayerAppender.kt"))
        assertTrue(appender.contains("scanShp"))
        // isMainDbLayer 默认 false → SHP/KML 层属性页仍走只读表
        assertTrue(screen.contains("isMainDbLayer: Boolean = false"))
        // 导航只在 MAIN_DB 时为 true
        assertTrue(nav.contains("isMainDbLayer = attrLayer?.type =="))
        val idx = nav.indexOf("isMainDbLayer = attrLayer?.type ==")
        assertTrue(nav.substring(idx, idx + 120).contains("LayerType.MAIN_DB"))
        // SpotAttributeScreen 不引用 SHP 写回器
        assertFalse(screen.contains("ShpLayerAppender"))
        assertFalse(screen.contains("ShpLayerDeleter"))
    }

    // ---- T-G1-43 主库层不写 map_layers.json ----

    @Test
    fun `T-G1-43 属性保存不写 map_layers_json_主库层仍 persistable 过滤`() {
        val saveFn = vm.substringAfter("fun saveMainDbAttrField(").substringBefore("fun removeMapLayer(")
        assertFalse(saveFn.contains("saveLayers"))
        assertFalse(saveFn.contains("mapLayerRepository"))
        assertTrue(saveFn.contains("updateMapLayers("))
        assertTrue(vm.contains("LayerRegistry.persistable(layers)"))
        val loadFn = vm.substringAfter("suspend fun loadMainDbAttrModel(").substringBefore("fun saveMainDbAttrField(")
        assertFalse(loadFn.contains("saveLayers"))
        assertFalse(loadFn.contains("updateMapLayers"))
        assertTrue(loadFn.contains("MainDbAttrRules.buildEditModel("))
    }

    // ---- T-G1-44 UPDATE 列白名单与编排纪律 ----

    @Test
    fun `T-G1-44 更新只动属性列与 updated_at_编排不碰 seq 与几何`() {
        assertEquals("UPDATE", MainDbFeatureEditor.OP_UPDATE)
        assertEquals("APPEND", MainDbFeatureEditor.OP_APPEND)
        assertEquals("DELETE", MainDbFeatureEditor.OP_DELETE)
        val updateFn = editor.substringAfter("fun updateField(").substringBefore("private fun bboxOf(")
        assertTrue(updateFn.contains("db.beginTransaction()"))
        assertTrue(updateFn.contains("db.updateFeatureAttr("))
        assertTrue(updateFn.contains("db.setMeta(revKey, (curRev + 1).toString())"))
        assertTrue(updateFn.contains("op = OP_UPDATE"))
        assertTrue(updateFn.contains("db.endTransaction(true)"))
        assertTrue(updateFn.contains("runCatching { db.endTransaction(false) }"))
        assertTrue(updateFn.contains("if (curRev != expectRev)"))
        assertTrue(updateFn.contains("更新后回读自检失败（字段值不一致）"))
        assertFalse("更新不得碰 seq", updateFn.contains("writeSeq"))
        assertFalse("更新不得碰 SeqAllocator", updateFn.contains("SeqAllocator"))
        assertFalse("更新不得插入/删除要素", updateFn.contains("deleteFeatureByJonyId"))
        assertFalse(updateFn.contains("insertFeatureBatch"))
        assertFalse(updateFn.contains("photo_ref"))
        // 字段校验走 MainDbAttrRules（不写第二实现）
        assertTrue(updateFn.contains("MainDbAttrRules.validateEdit("))
        assertTrue(updateFn.contains("MapCollectRules.mainDbBlockReason("))
    }
}
