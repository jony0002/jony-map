package com.example.xiaofucamera.core

import com.example.xiaofucamera.core.layer.LayerFieldRules
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapLayer

/**
 * 图层管理底部四项规则（块1，R1 拍板 UQ-07 / UQ-09 / B1-8）。
 *
 * 口径：
 * - 四项固定顺序：新建 / 导入 / 添加 / 导出；原右上「+」归导入并移到底部；
 * - 图层库（块2a 落库/缓存）与图层管理器（块1 UI + 语义）分离：本规则只描述管理器入口，
 *   不读写库/缓存（无 SQLite / 文件 IO 依赖）；
 * - 新建（块2a-1 起）：弹 NewLayerDialog（名称 + 点/线/面 + 字段表）→ 空 SHP 文件组 + sidecar；
 * - 导入：复用现有 picker / `VectorImportParser` 链路；
 * - 添加：数据源 = 图层库（块2a 前无库层 → 不可用）；
 * - 导出：目标层必须是非空 GEOJSON（`GeoJson3D.parse` 要求 `features` 非空，空层禁用）。
 */
object LayerManagerBarRules {

    enum class ItemId { NEW, IMPORT, ADD, EXPORT }

    data class Item(
        val id: ItemId,
        val label: String,
        val enabled: Boolean,
        val description: String,
    )

    const val LABEL_NEW = "新建"
    const val LABEL_IMPORT = "导入"
    const val LABEL_ADD = "添加"
    const val LABEL_EXPORT = "导出"

    const val DESC_NEW = "新建空矢量图层（SHP：点 / 线 / 面）"
    const val DESC_IMPORT = "导入矢量文件（SHP / KMZ / ZIP / GeoJSON 等）"
    const val DESC_ADD = "从图层库添加图层到地图（图层库块2a开放）"
    const val DESC_EXPORT = "导出目标图层为 GeoJSON（空层不可导出；SHP 导出后置）"

    /** 「添加」不可用时的说明（B1-8：块2a 前占位）。 */
    const val HINT_ADD_UNAVAILABLE = "图层库将在块2a开放"

    /** 可导出的层：GEOJSON 且非空（空层导出必被 `GeoJson3D.parse` 拒绝）。 */
    fun exportableLayers(layers: List<MapLayer>): List<MapLayer> =
        layers.filter { exportEnabled(it) }

    fun exportEnabled(layer: MapLayer?): Boolean =
        layer != null && layer.type == LayerType.GEOJSON && layer.features.isNotEmpty()

    /**
     * 底部四项（顺序固定）。enabled 判据：
     * - 新建：恒可（不依赖选中/文件状态；名称空在对话框里拦）；
     * - 导入：`!importing && !vectorLayerBusy`（与现有导入一致）；
     * - 添加：图层库有层（块2a 前恒 false）；
     * - 导出：存在非空 GEOJSON 层。
     */
    fun items(
        importing: Boolean,
        vectorLayerBusy: Boolean,
        exportableCount: Int,
        hasLibraryLayers: Boolean = false,
    ): List<Item> = listOf(
        Item(ItemId.NEW, LABEL_NEW, enabled = true, description = DESC_NEW),
        Item(
            ItemId.IMPORT,
            LABEL_IMPORT,
            enabled = !importing && !vectorLayerBusy,
            description = DESC_IMPORT,
        ),
        Item(ItemId.ADD, LABEL_ADD, enabled = hasLibraryLayers, description = DESC_ADD),
        Item(ItemId.EXPORT, LABEL_EXPORT, enabled = exportableCount > 0, description = DESC_EXPORT),
    )

    /** 新建图层名称校验：null = 通过；否则返回错误文案。 */
    fun validateNewLayerName(raw: String, existing: List<String>): String? {
        val name = raw.trim()
        if (name.isEmpty()) return "请输入图层名称"
        LayerFieldRules.validateLayerName(name)?.let { return it }
        if (name in existing) return "已有同名图层"
        return null
    }
}
