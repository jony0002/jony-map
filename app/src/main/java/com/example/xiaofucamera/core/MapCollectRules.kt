package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapLayer

/**
 * 地图页「采集」按钮、可编辑图层选择栏与采集态工具栏规则（块1，R1 拍板 B1-6 / B1-7 / B1-10）。
 *
 * 口径：
 * - 底栏常驻「采集」（不叫「编辑」）；点开底部弹可编辑图层选择栏；
 * - 可编辑图层（块2a-1 R4 拍板 D）= 兼容 `LayerType.GEOJSON` + 新建 `LayerType.SHP` 层；
 *   - GEOJSON：空层也可选（首要素定几何类型，块1 行为不变）；
 *   - SHP：**空层可见但不可选**（标注「空层 · 块3手绘开放」，点击只提示，不假可用）；
 *     非空 SHP 层可选；
 * - 选层后进**采集态**：常驻按钮（定位/图层/拍照/工具）隐藏，只留采集工具栏 + 退出；
 * - 块1 只做 UI + 选层：手绘 / 轨迹只占位提示「块3开放」不落点；回退在无草稿时禁用；
 *   完成 = 退出采集态回普通底栏。
 */
object MapCollectRules {

    /** 采集态工具栏 5 项（顺序固定 = 显示顺序）。 */
    enum class CollectToolId { DRAW, TRACK, CENTER, BACK, DONE }

    data class CollectTool(
        val id: CollectToolId,
        val label: String,
        val enabled: Boolean,
        /** 占位提示（非 null = 点击只提示、不执行功能；块1 手绘/轨迹走这里）。 */
        val placeholderHint: String? = null,
    )

    const val LABEL_DRAW = "手绘"
    const val LABEL_TRACK = "轨迹"
    const val LABEL_CENTER = "中心"
    const val LABEL_BACK = "回退"
    const val LABEL_DONE = "完成"

    /** 块1 占位提示（手绘归块3，轨迹归块3b）。 */
    const val HINT_DRAW_PLACEHOLDER = "块3开放"
    const val HINT_TRACK_PLACEHOLDER = "块3开放"

    /** 空 SHP 层在采集选层里的标注/点击提示（R4 拍板 D：不假可用）。 */
    const val HINT_SHP_EMPTY = "空层 · 块3手绘开放"

    /** 选层栏空态文案（B1-7 拍板原文）。 */
    const val EMPTY_LAYER_HINT = "暂无可编辑矢量图层，请先新建或导入"
    const val GO_LAYER_MANAGER = "去图层管理"

    /**
     * 可编辑图层（选层栏展示范围）：GEOJSON + 新建 SHP 层；KML/KMZ/PHOTO/SPOT_PACK 不列。
     * 注意：进入列表 ≠ 可选——SHP 空层不可选，见 [isCollectable] / [unavailableHint]。
     */
    fun editableLayers(layers: List<MapLayer>): List<MapLayer> =
        layers.filter { it.type == LayerType.GEOJSON || it.type == LayerType.SHP }

    /**
     * 是否可进入采集态：GEOJSON 恒可（空层首要素定类型）；SHP 按扫描元数据
     * （非空 + EPSG:4490 + 单一 2D 支持几何 + 有名称字段）；旧数据无 meta 时退回
     * 2a-1 的 `features.isNotEmpty()`（不假可用）。
     */
    fun isCollectable(layer: MapLayer): Boolean = when (layer.type) {
        LayerType.GEOJSON -> true
        LayerType.SHP -> layer.shpMeta?.collectable ?: layer.features.isNotEmpty()
        else -> false
    }

    /**
     * 不可选原因提示（null = 可选或无提示）。块2a-3：SHP 优先读扫描元数据 [MapLayer.shpMeta]；
     * 旧数据无 meta 时退回 2a-1 的 `features` 判定（C-13，不假可用）。
     */
    fun unavailableHint(layer: MapLayer): String? = when {
        layer.type != LayerType.SHP -> null
        layer.shpMeta != null ->
            if (layer.shpMeta.collectable) null else (layer.shpMeta.blockReason ?: HINT_SHP_EMPTY)
        layer.features.isEmpty() -> HINT_SHP_EMPTY
        else -> null
    }

    /** 选层栏要素数：SHP 取 meta.featureCount，其余取内存要素数。 */
    fun featureCountOf(layer: MapLayer): Int = layer.shpMeta?.featureCount ?: layer.features.size

    /**
     * 采集态工具栏（块1 骨架）。
     *
     * - DRAW / TRACK：占位可点，点击只提示「块3开放」不落点；
     * - CENTER：地图回当前定位居中；
     * - BACK：回退 = 空态禁用 / 有草稿撤销上一步（块1 无草稿，恒禁用；块3 传 true）；
     * - DONE：退出采集态回普通底栏。
     */
    fun toolbar(hasUndoableDraft: Boolean = false): List<CollectTool> = listOf(
        CollectTool(
            id = CollectToolId.DRAW,
            label = LABEL_DRAW,
            enabled = true,
            placeholderHint = HINT_DRAW_PLACEHOLDER,
        ),
        CollectTool(
            id = CollectToolId.TRACK,
            label = LABEL_TRACK,
            enabled = true,
            placeholderHint = HINT_TRACK_PLACEHOLDER,
        ),
        CollectTool(id = CollectToolId.CENTER, label = LABEL_CENTER, enabled = true),
        CollectTool(id = CollectToolId.BACK, label = LABEL_BACK, enabled = hasUndoableDraft),
        CollectTool(id = CollectToolId.DONE, label = LABEL_DONE, enabled = true),
    )
}
