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
}
