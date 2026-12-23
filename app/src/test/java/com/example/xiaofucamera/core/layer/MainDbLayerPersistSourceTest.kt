package com.example.xiaofucamera.core.layer

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 主库层不落 map_layers.json 源码钉（V-2 真机 PLR-AL30 / Android 12 / API 31 实证，12-23）：
 *
 * 真机现象：导入主库后在图层管理切显隐 / 重命名 → `onLayerVisibleChange` 走
 * `updateMapLayers(全量 layers)` → `saveLayers(layers)` 把内存里的 MAIN_DB 层写进
 * `map_layers.json`；下次启动 `loadMapLayers` 把持久化副本 + `loadMainDbLayers()` 库层
 * 叠加 → 图层列表/渲染重复累加（4 次导入 + 多次显隐后 4 层变 8 行；删库后副本仍渲染）。
 *
 * 纪律：AppViewModel 所有 saveLayers 调用与 loadLayers 读取必须经 LayerRegistry.persistable
 * （过滤 MAIN_DB）。本测试对 AppViewModel.kt 做源码钉。
 */
class MainDbLayerPersistSourceTest {

    private val source: String by lazy {
        val candidates = listOf(
            "src/main/java/com/example/xiaofucamera/presentation/viewmodel/AppViewModel.kt",
            "app/src/main/java/com/example/xiaofucamera/presentation/viewmodel/AppViewModel.kt",
        )
        val file = candidates.map { File(it) }.firstOrNull { it.isFile }
            ?: error("AppViewModel.kt 不在预期位置（candidates=$candidates；cwd=${File(".").absolutePath}）")
        file.readText()
    }

    private fun codeLines(): List<Pair<Int, String>> =
        source.lineSequence().withIndex()
            .map { (idx, line) -> (idx + 1) to line.substringBefore("//") }
            .filter { it.second.isNotBlank() }
            .toList()

    @Test
    fun `loadLayers 读取必须经 persistable 过滤主库层副本`() {
        val idx = codeLines().indexOfFirst { "mapLayerRepository.loadLayers()" in it.second }
        assertTrue("未找到 mapLayerRepository.loadLayers()", idx >= 0)
        val context = codeLines().subList(maxOf(0, idx - 2), minOf(idx + 3, codeLines().size))
            .joinToString("\n") { it.second }
        assertTrue(
            "loadLayers() 未用 LayerRegistry.persistable 过滤（旧版本污染 JSON 无法自愈）：\n$context",
            context.contains("persistable"),
        )
    }

    @Test
    fun `saveLayers 不得裸传含主库层的全量列表`() {
        val offenders = codeLines().filter { (_, line) ->
            Regex("""saveLayers\(\s*(layers|remaining|merged)\s*\)""").containsMatchIn(line)
        }
        assertTrue(
            "AppViewModel 出现未过滤的 saveLayers 调用（会把 MAIN_DB 写入 map_layers.json）：\n" +
                offenders.joinToString("\n") { (n, line) -> "  L$n: ${line.trim()}" },
            offenders.isEmpty(),
        )
        assertFalse(
            "saveLayers 调用点应经 LayerRegistry.persistable 过滤",
            codeLines().none { it.second.contains("persistable") },
        )
    }

    // ---- 阶段 2（d017 / 钉死④）扩围：选中 / 追加 / 删除 / 显隐后保存都不得把 MAIN_DB 写进 map_layers.json ----

    /** 取出所有 `saveLayers(...)` 的配对实参文本（多行安全），返回 (行号, 实参)。 */
    private fun saveLayersArgs(): List<Pair<Int, String>> {
        val out = mutableListOf<Pair<Int, String>>()
        var from = 0
        while (true) {
            val i = source.indexOf("saveLayers(", from)
            if (i < 0) break
            var depth = 0
            var j = i + "saveLayers".length
            val start = j
            while (j < source.length) {
                when (source[j]) {
                    '(' -> depth++
                    ')' -> {
                        depth--
                        if (depth == 0) break
                    }
                }
                j++
            }
            val line = source.substring(0, i).count { it == '\n' } + 1
            out += line to source.substring(start, minOf(j + 1, source.length))
            from = j + 1
        }
        return out
    }

    /** 取 [fromAnchor] 之后到 [toAnchor] 之前的源码片段。 */
    private fun slice(fromAnchor: String, toAnchor: String): String {
        val a = source.indexOf(fromAnchor)
        assertTrue("缺少起点锚点：$fromAnchor", a >= 0)
        val b = source.indexOf(toAnchor, a + fromAnchor.length)
        assertTrue("缺少终点锚点：$toAnchor（在 $fromAnchor 之后）", b > a)
        return source.substring(a, b)
    }

    @Test
    fun `阶段2 所有 saveLayers 实参仍经 persistable（含显隐_移除_新增入口）`() {
        val calls = saveLayersArgs()
        assertTrue("saveLayers 调用点不应少于 3 处（updateMapLayers/移除/导入合并）", calls.size >= 3)
        val offenders = calls.filter { (_, args) -> !args.contains("persistable") }
        assertTrue(
            "出现未过滤 MAIN_DB 的 saveLayers 调用（会把主库层写进 map_layers.json）：\n" +
                offenders.joinToString("\n") { (n, args) ->
                    "  L$n: saveLayers${args.replace("\n", " ").take(140)}"
                },
            offenders.isEmpty(),
        )
    }

    @Test
    fun `阶段2 显隐记忆写独立 prefs 不写 map_layers_json`() {
        val upd = slice("fun updateMapLayers(", "private fun List<MapLayer>.shpDirNames()")
        assertTrue(
            "显隐变化必须写主库独立 prefs（MainDbBridge.setLayerHidden）",
            upd.contains("MainDbBridge.setLayerHidden(appContext, current.name, !current.isVisible)"),
        )
        assertTrue("落盘仍经 persistable 过滤", upd.contains("LayerRegistry.persistable(layers)"))
        // 显隐分支内不得出现任何直接落盘（只在 setLayerHidden 里写 prefs）
        val branch = upd.substringAfter("val mainLayers = layers.filter").substringBefore("val previousShpDirs")
        assertFalse("显隐分支不得调 saveLayers", branch.contains("saveLayers"))
        assertFalse("显隐分支不得碰 mapLayerRepository", branch.contains("mapLayerRepository"))
        // prefs 键独立于 map_layers.json
        assertFalse("主库显隐不得写回 map_layers.json 生成副本", branch.contains("map_layers.json\""))
    }

    @Test
    fun `阶段2 主库选中_追加_删除路径不落 map_layers_json`() {
        // 选中持久化：写 settings（selected_spot），不写图层文件
        val sel = slice("private suspend fun applySpotSelection(", "v0.2.2 子项③")
        assertTrue("选中持久化应写 selected_spot", sel.contains("settingsRepository.saveSelectedSpot"))
        assertFalse("选中路径不得 saveLayers", sel.contains("saveLayers"))
        assertFalse("选中路径不得碰 mapLayerRepository", sel.contains("mapLayerRepository"))

        // 追加：单事务写库后只做单层重读 + updateMapLayers（内部 persistable）
        val append = slice("private fun appendFeatureToMainDb(", "private fun deleteFeatureFromMainDb(")
        assertTrue(append.contains("MainDbFeatureEditor("))
        assertTrue(append.contains("MainDbBridge.loadMainDbLayer(appContext, layer.name)"))
        assertTrue("单层重读后按稳定 id 替换内存元素", append.contains("if (l.id == layer.id) refreshed else l"))
        assertFalse("主库追加不得走 SHP 写回", append.contains("ShpLayerAppender"))
        assertFalse("主库追加不得直接 saveLayers", append.contains("saveLayers"))
        assertFalse("主库追加不得直接写 mapLayerRepository", append.contains("mapLayerRepository"))

        // 删除：同样不落 map_layers.json，不回收 seq，不碰照片目录
        val del = slice("private fun deleteFeatureFromMainDb(", "private fun jonyidOf(")
        assertTrue(del.contains("MainDbFeatureEditor("))
        assertTrue(del.contains("MainDbBridge.loadMainDbLayer(appContext, layer.name)"))
        assertFalse("主库删除不得走 SHP 写回", del.contains("ShpLayerDeleter"))
        assertFalse("主库删除不得直接 saveLayers", del.contains("saveLayers"))
        assertFalse("主库删除不得直接写 mapLayerRepository", del.contains("mapLayerRepository"))
        assertFalse("主库删除不得碰照片目录", del.contains("SpotPhotoDirectory"))
    }
}
