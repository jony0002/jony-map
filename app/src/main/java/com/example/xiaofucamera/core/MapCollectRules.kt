package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapLayer

/**
 * 地图页「采集」按钮、可编辑图层选择栏与采集态工具栏规则（块1，R1 拍板 B1-6 / B1-7 / B1-10）。
 *
 * 口径：
 * - 底栏常驻「采集」（不叫「编辑」）；点开底部弹可编辑图层选择栏；
 * - 可编辑图层（块2a-1 R4 拍板 D）= 兼容 `LayerType.GEOJSON` + 新建 `LayerType.SHP` 层；
 *   - GEOJSON：空层也可选（首要素定几何类型，块1 行为不变）；
 *   - SHP：按扫描元数据 `shpMeta.collectable`（块3 拍板 2026-12-21：**空层放开可选/可手绘**；
 *     只读置灰仅 混合/Z·M、非 4490/未知、缺名称、缺 cpg/非 UTF-8）；旧数据无 meta 时退回
 *     2a-1 的 `features.isNotEmpty()`（空层置灰「空层 · 块3手绘开放」不假可用）；
 * - 选层后进**采集态**：常驻按钮（定位/图层/拍照/工具）隐藏，只留采集工具栏 + 退出；
 * - 块3：`手绘` 接活（点按切换开始/提交，规则见 [CollectAppendFlowRules]）；`轨迹` 仍占位
 *   「块3开放」；`回退` 有草稿才启用；`完成` 有未提交草稿时拒绝退出（不静默丢）。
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
        /**
         * 选中高亮（12-22 晚拍板，MapZone `CreateToolFragment.Q0` 同策略）：
         * 当前绘制方式高亮渲染（选中色），互斥单选——手绘默认选中，
         * 只有模式类工具（手绘/轨迹）会出现 true。
         */
        val selected: Boolean = false,
    )

    const val LABEL_DRAW = "手绘"
    const val LABEL_TRACK = "轨迹"
    const val LABEL_CENTER = "中心"
    const val LABEL_BACK = "回退"
    const val LABEL_DONE = "完成"

    /** 块3 起：手绘已接活（无占位提示）；轨迹仍归块3b 占位。 */
    const val HINT_TRACK_PLACEHOLDER = "块3开放"

    /** 旧数据无 shpMeta 的空 SHP 层在采集选层里的标注/点击提示（R4 拍板 D：不假可用）。 */
    const val HINT_SHP_EMPTY = "空层 · 块3手绘开放"

    /** 选层栏空态文案（B1-7 拍板原文）。 */
    const val EMPTY_LAYER_HINT = "暂无可编辑矢量图层，请先新建或导入"
    const val GO_LAYER_MANAGER = "去图层管理"

    /** 主库层只读置灰文案（阶段 2，P2-03：只读置灰仍保留混合/Z·M/非4490）。 */
    const val HINT_MAINDB_NOT_4490 = "非 EPSG:4490（只读，不转换）"
    const val HINT_MAINDB_UNSUPPORTED_GEOM = "混合/不支持的几何类型（只读，暂不支持采集）"
    const val HINT_MAINDB_ZM = "Z/M 几何（只读，暂不支持采集）"

    /** 阶段 3 R1（Q-FD-08）：迁移半成品层（`import_offset_<lid>` 非空）不可采不可编。 */
    const val HINT_MAINDB_INCOMPLETE = "迁移未完成，可重试"

    /** 阶段 3 R1（Q-FD-05/08）：旧 SHP 只读过渡窗——追加/删除/改名/删层统一拒绝文案。 */
    const val HINT_SHP_READONLY = "旧 SHP 图层只读（请先迁入主库）"

    /** 主库层可采的几何类型集合（存放于 `layer.geom_type`，单一 2D 几何）。 */
    val MAIN_DB_SUPPORTED_GEOMS = setOf("POINT", "LINE", "POLYGON")

    /**
     * 主库层可采判定（阶段 2，P2-03）：返回不可采原因（null = 可采）。
     *
     * 口径与 SHP 同一套「只读置灰」规则，差异两点（用户拍板）：
     * - **不要求 nameField**（身份是 JONYID，名称字段只作显示；缺失/空显示 `JONY<n>` 或「未命名」）；
     * - 空层（featureCount=0）可采（沿用块3「空层放开手绘」口径）。
     * 主库 schema 下层几何恒单一 4490，但混合/Z·M/非4490 三类分支保留（同一断言集）。
     */
    fun mainDbBlockReason(geomType: String, srid: Int): String? {
        val g = geomType.trim().uppercase()
        if (srid != 4490) return HINT_MAINDB_NOT_4490
        if (g == "MIXED") return HINT_MAINDB_UNSUPPORTED_GEOM
        if (g.endsWith("Z") || g.endsWith("ZM") || g.endsWith("M")) return HINT_MAINDB_ZM
        if (g !in MAIN_DB_SUPPORTED_GEOMS) return HINT_MAINDB_UNSUPPORTED_GEOM
        return null
    }

    /**
     * 12-22 拍板修订（编辑下拉=地图显示的可采 SHP 层）：加载的 SHP 层眼睛全部关闭时，
     * 点编辑按钮的提示文案（用户拍板原文）。
     */
    const val NO_EDITABLE_LAYER_HINT = "没有可以编辑的图层"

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
        // 主库层（阶段 2）：读 MainDbLayerMeta.collectable；旧内存态无 meta → false（不假可用）
        LayerType.MAIN_DB -> layer.mainDbMeta?.collectable ?: false
        else -> false
    }

    /**
     * 12-22 拍板修订：编辑下拉的图层范围 = 图层管理器里**眼睛打开**（地图显示中）的
     * 可采 SHP 层。MapZone `ShowEditableLayersPopupWindow` 同口径（G() 可编辑 + v() 可见）——
     * 用户拍板：加载 5 个 SHP 全部眼睛关闭时，点编辑按钮提示「没有可以编辑的图层」。
     * [isVisibleOf] 由调用方注入：SHP 层的眼睛状态存 [com.example.xiaofucamera.data.spot.VectorLayerPrefs]
     * （按层名），不在 [MapLayer.isVisible] 上。
     *
     * 阶段 2 扩围（P2-01/P2-03）：**只列可采主库层**（连同 SHP 可采层）；空层/只读置灰规则沿用。
     *
     * 阶段 3 R1（Q-FD-04/FD-D03 冻结）：**只列主库层**——旧 SHP 层进入只读过渡窗（可看可迁不可写），
     * 即使可见可采也不进采集选层。
     */
    fun editDropdownLayers(
        layers: List<MapLayer>,
        isVisibleOf: (MapLayer) -> Boolean = { it.isVisible },
    ): List<MapLayer> = layers.filter {
        it.type == LayerType.MAIN_DB && isVisibleOf(it) && isCollectable(it)
    }

    /**
     * 不可选原因提示（null = 可选或无提示）。块2a-3：SHP 优先读扫描元数据 [MapLayer.shpMeta]；
     * 旧数据无 meta 时退回 2a-1 的 `features` 判定（C-13，不假可用）。
     * 阶段 2：主库层读 [MapLayer.mainDbMeta]（blockReason）。
     */
    fun unavailableHint(layer: MapLayer): String? = when {
        layer.type == LayerType.MAIN_DB ->
            if (layer.mainDbMeta == null) HINT_SHP_EMPTY
            else if (layer.mainDbMeta.collectable) null else (layer.mainDbMeta.blockReason ?: HINT_MAINDB_UNSUPPORTED_GEOM)
        layer.type != LayerType.SHP -> null
        layer.shpMeta != null ->
            if (layer.shpMeta.collectable) null else (layer.shpMeta.blockReason ?: HINT_SHP_EMPTY)
        layer.features.isEmpty() -> HINT_SHP_EMPTY
        else -> null
    }

    /** 选层栏要素数：SHP 取 meta.featureCount，主库层取 mainDbMeta.featureCount，其余取内存要素数。 */
    fun featureCountOf(layer: MapLayer): Int = when (layer.type) {
        LayerType.MAIN_DB -> layer.mainDbMeta?.featureCount ?: layer.features.size
        else -> layer.shpMeta?.featureCount ?: layer.features.size
    }

    /**
     * 图层几何类型（采集面板图标/落点规则用）：SHP → shpMeta；主库层 → mainDbMeta.geomType；
     * 其余/无 meta → null（不崩）。
     */
    fun geometryTypeOf(layer: MapLayer): FeatureType? = when (layer.type) {
        LayerType.SHP -> layer.shpMeta?.geometryType
        LayerType.MAIN_DB -> when (layer.mainDbMeta?.geomType?.trim()?.uppercase()) {
            "POINT" -> FeatureType.POINT
            "LINE" -> FeatureType.LINE
            "POLYGON" -> FeatureType.POLYGON
            else -> null
        }
        else -> null
    }

    /**
     * 手绘落点/写回是否消费该图层（阶段 3 R1 冻结后只认主库层；旧 SHP 只读、KML/GEOJSON 不接编辑）。
     */
    fun isDrawableTarget(layer: MapLayer): Boolean = layer.type == LayerType.MAIN_DB

    /**
     * 采集态工具栏（块3；12-22 完成策略改版）。
     *
     * - DRAW：已接活（无占位提示；绘制开关——进入/暂停保留草稿，
     *   规则见 [CollectAppendFlowRules.onDrawToolClick]）；
     * - TRACK：占位可点，点击只提示「块3开放」不落点；
     * - CENTER：地图回当前定位居中；
     * - BACK：回退 = 空草稿禁用 / 有草稿撤上一顶点（由调用方传 `hasUndoableDraft`）；
     * - DONE：写回入口唯一在此——草稿非空 → 提交写回，成功后退出采集态（12-22 拍板，
     *   失败保草稿留采集态）；空草稿/未绘制直接退出。
     */
    /**
     * @param drawSelected 手绘是否处于选中态（12-22 晚拍板：选层后默认 true，
     *   UI 按 drawMode 传入；MapZone Q0 选中高亮同策略）
     */
    fun toolbar(hasUndoableDraft: Boolean = false, drawSelected: Boolean = false): List<CollectTool> = listOf(
        CollectTool(
            id = CollectToolId.DRAW,
            label = LABEL_DRAW,
            enabled = true,
            placeholderHint = null,
            selected = drawSelected,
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
