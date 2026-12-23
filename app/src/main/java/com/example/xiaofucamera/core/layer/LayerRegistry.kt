package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.ShpLayerMeta
import java.io.File
import java.util.UUID

/**
 * 图层注册表合并规则（块2a-1，R4 补条 2 / 5；块2a-3 增扫描元数据写入）。
 *
 * 启动时扫 `JonyMap/data/`（[ScannedRef] 产出的有效图层引用）与 `map_layers.json`
 * 持久化列表合并——文件是真相，注册表是视图：
 * - 扫描到但列表里没有的 SHP 层 → 追加（重启后扫描出现）；
 * - 列表里的 SHP 层：磁盘仍在 → 保留 id/颜色/显隐，显示名与 [ShpLayerMeta] 以磁盘为准；
 *   磁盘缺失/半套（扫描不到）→ 从列表移除（半套文件不进列表）；
 * - 非 SHP 层（KML/KMZ/GEOJSON/任务包等）原样保留，不受扫描影响。
 */
object LayerRegistry {

    data class ScannedRef(
        val shpPath: String,
        val displayName: String,
        val meta: ShpLayerMeta? = null,
    )

    private fun normalize(path: String): String =
        path.replace('\\', '/').trimEnd('/').let { File(it).absolutePath.replace('\\', '/') }

    /**
     * 可持久化图层（写 map_layers.json 的过滤口径，V-2 真机 PLR-AL30/API31 实证，12-23）：
     * **主库层（MAIN_DB）不落 map_layers.json**——库即真相，主库层由 loadMainDbLayers 从
     * `<工程>.db` 现读。显隐切换/重命名/改 idField 等都走 updateMapLayers 全量保存；若不过滤，
     * 内存里的主库层会被写进 JSON 成"持久化副本"，下次启动持久化副本 + 库层叠加 → 列表与
     * 渲染重复累加（真机实证：4 次导入 + 多次显隐后 4 层变 8 行）。旧版本已污染的 JSON 在
     * loadMapLayers 读取时用本函数过滤即可自愈（merge 后会回写干净列表）。
     */
    fun persistable(layers: List<MapLayer>): List<MapLayer> =
        layers.filter { it.type != LayerType.MAIN_DB }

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
            result.add(
                layer.copy(
                    name = ref.displayName,
                    shpMeta = ref.meta ?: layer.shpMeta,
                )
            )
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
                    shpMeta = ref.meta,
                )
            )
        }
        return result
    }
}
