package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapLayer

/**
 * 地图页「采集」按钮、可编辑图层选择栏与采集态工具栏规则（块1，R1 拍板 B1-6 / B1-7 / B1-10）。
 *
 * 口径：
 * - 底栏常驻「采集」（不叫「编辑」）；点开底部弹可编辑图层选择栏；
 * - 可编辑图层 = `LayerType.GEOJSON`（点/线/面；空层也可选，首要素定几何类型）；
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

    /** 选层栏空态文案（B1-7 拍板原文）。 */
    const val EMPTY_LAYER_HINT = "暂无可编辑矢量图层，请先新建或导入"
    const val GO_LAYER_MANAGER = "去图层管理"

    /** 可编辑图层：只列点/线/面 GEOJSON；KML/KMZ/SHP/PHOTO/SPOT_PACK 一律不列。 */
    fun editableLayers(layers: List<MapLayer>): List<MapLayer> =
        layers.filter { it.type == LayerType.GEOJSON }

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
