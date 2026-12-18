package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapLayer
import java.io.File
import java.util.UUID

/**
 * 图层注册表合并规则（块2a-1，R4 补条 2 / 5）。
 *
 * 2a-1 不建 SQLite/R-tree：启动时扫 `JonyMap/data/`（[LayerStoreScan] 产出的
 * 有效图层引用）与 `map_layers.json` 持久化列表合并——文件是真相，注册表是视图：
 * - 扫描到但列表里没有的 SHP 层 → 追加（重启后扫描出现）；
 * - 列表里的 SHP 层：磁盘仍在 → 保留 id/颜色/显隐，显示名以 sidecar 为准；
 *   磁盘缺失/半套（扫描不到）→ 从列表移除（半套文件不进列表）；
 * - 非 SHP 层（KML/KMZ/GEOJSON/任务包等）原样保留，不受扫描影响。
 */
object LayerRegistry {

    data class ScannedRef(
        val shpPath: String,
        val displayName: String,
    )

    private fun normalize(path: String): String =
        path.replace('\\', '/').trimEnd('/').let { File(it).absolutePath.replace('\\', '/') }

    fun merge(persisted: List<MapLayer>, scanned: List<ScannedRef>): List<MapLayer> {
        val scannedByPath = LinkedHashMap<String, ScannedRef>()
        for (ref in scanned) scannedByPath[normalize(ref.shpPath)] = ref
        val used = HashSet<String>()
        val result = ArrayList<MapLayer>(persisted.size + scanned.size)
        for (layer in persisted) {
            if (layer.type != LayerType.SHP) {
                result.add(layer)
                continue
            }
            val path = layer.filePath?.let(::normalize) ?: continue
            val ref = scannedByPath[path] ?: continue
            used.add(path)
            result.add(layer.copy(name = ref.displayName))
        }
        for ((path, ref) in scannedByPath) {
            if (path in used) continue
            result.add(
                MapLayer(
                    id = UUID.randomUUID().toString(),
                    name = ref.displayName,
                    type = LayerType.SHP,
                    filePath = ref.shpPath,
                    features = emptyList(),
                )
            )
        }
        return result
    }
}
