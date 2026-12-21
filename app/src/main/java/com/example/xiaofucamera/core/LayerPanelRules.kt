package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.VectorSpotLayer

/**
 * 图层管理面板的纯逻辑规则（v0.2.3 第 2 件）。
 *
 * 抽出来的理由：面板重构后「排序」「影像行可用性」「几何类型符号」都是有判断分支的
 * 逻辑，写在 Composable 里既无法单测、也容易在后续改动中悄悄回归。这里只放
 * 无副作用、无 Android 依赖的判定，Composable 直接调用。
 *
 * v0.2.3 三轮批复：面板下线「所有」行（全选眼睛/全选勾选），故 allOn/nextAllState
 * 已删除；保留的每个函数都有单测。
 */
object LayerPanelRules {

    /**
     * 显示顺序：`newestFirst=true`（默认，排序按钮已删即固定此值）时后添加的排在最上。
     *
     * 输入按「添加顺序」给出（列表尾部为最新），返回显示顺序。
     * 单项/空列表原样返回。
     */
    fun <T> ordered(items: List<T>, newestFirst: Boolean = true): List<T> =
        if (newestFirst) items.asReversed() else items

    /**
     * 影像行可用性。
     *
     * 「天地图影像标注」依赖天地图底图：底图不是天地图时该行灰显
     * （注记层没有可叠加的影像，开关点不出效果）。
     */
    fun annotationRowEnabled(baseLayerName: String): Boolean =
        baseLayerName == TIANDITU_IMAGERY

    /** 几何类型（行首符号口径）：点 / 线 / 面 / 栅格 / 未知。 */
    enum class ShapeKind { POINT, LINE, POLYGON, RASTER, UNKNOWN }

    /**
     * SHP shapeType → 几何类型（含 Z/M 变体：11/21 点，13/23 线，15/25 面）。
     *
     * 0 及其他值归 UNKNOWN：老任务包没有 shapeType 记录，不能猜成面。
     */
    fun shapeKind(shapeType: Int): ShapeKind = when (shapeType) {
        1, 11, 21 -> ShapeKind.POINT
        3, 13, 23 -> ShapeKind.LINE
        5, 15, 25 -> ShapeKind.POLYGON
        else -> ShapeKind.UNKNOWN
    }

    /** 「图层信息」里的类型文案。 */
    fun shapeKindLabel(shapeType: Int): String = when (shapeKind(shapeType)) {
        ShapeKind.POINT -> "SHP 点"
        ShapeKind.LINE -> "SHP 线"
        ShapeKind.POLYGON -> "SHP 面"
        else -> "矢量（类型未知）"
    }

    /**
     * r30：几何类型判定——**header 优先，header 未知时按要素真实几何兜底**。
     *
     * 起因：点图层被套了面模板（面积/周长/更多）。排查发现状态栏的 kind 只在
     * 「原始环读取成功」之后才赋值，读取失败就永远停在初值 UNKNOWN。用户批复
     * 「不能因来源老就套面模板」，故判定改为两段：
     * 1. shapeType 命中 1/3/5 系 → 直接采信；
     * 2. shapeType 缺失/为 0（老数据）→ 看要素环长度：
     *    - `2`（单点 `[lon,lat]`）→ **POINT**（点几何没有面积周长，也不该进量测）；
     *    - `>= 6` → POLYGON：线与面在环长度上无法可靠区分（闭合点可能被抽稀丢弃），
     *      面模板信息量最大，宁可多显示也不丢信息；
     *    - null（该要素没有几何）→ UNKNOWN。
     *
     * @param ringSize 该要素简化环的 float 个数（2=单点，≥6=环/折线）
     */
    fun shapeKindOrGeometry(shapeType: Int, ringSize: Int?): ShapeKind {
        val byHeader = shapeKind(shapeType)
        if (byHeader != ShapeKind.UNKNOWN) return byHeader
        return when {
            ringSize == null -> ShapeKind.UNKNOWN
            ringSize <= 2 -> ShapeKind.POINT
            else -> ShapeKind.POLYGON
        }
    }

    /**
     * r54d：要素几何类型 → 面板行首符号。
     *
     * 图标只看**要素本身的几何**，不看数据来源（KML/KMZ/SHP/任务包）——
     * 原实现给 KML 一律方框，线图层也长成面的样子，用户按图标判断图层类型会错。
     */
    fun shapeKindOf(type: FeatureType): ShapeKind = when (type) {
        FeatureType.POINT -> ShapeKind.POINT
        FeatureType.LINE -> ShapeKind.LINE
        FeatureType.POLYGON -> ShapeKind.POLYGON
    }

    /**
     * r54d：一整层的要素几何类型 → 行首符号。
     *
     * 规则：
     * - 空层 → UNKNOWN（没有要素可判，不猜）；
     * - 全部同类型 → 该类型（点/线/面图层的常态）；
     * - 混合层 → 取要素数最多的那种；**并列**（如 1 点 1 线）→ UNKNOWN，
     *   否则图标会随要素在文件里的顺序摇摆，同一个图层两次打开长不一样。
     */
    fun shapeKindOfFeatures(types: List<FeatureType>): ShapeKind {
        if (types.isEmpty()) return ShapeKind.UNKNOWN
        val counts = types.groupingBy { shapeKindOf(it) }.eachCount()
        val max = counts.values.max()
        val winners = counts.filterValues { it == max }.keys
        return if (winners.size == 1) winners.first() else ShapeKind.UNKNOWN
    }

    /** 影像组固定三条：标注 / 天地图影像 / 在线（ArcGIS）。 */
    const val IMAGERY_ROW_COUNT = 3

    /** 与 MapBaseLayer.TIANDITU_IMAGERY.name 一致（此处用字符串避免 domain 依赖倒挂）。 */
    const val TIANDITU_IMAGERY = "TIANDITU_IMAGERY"

    /** 「矢量和影像」组计数 = 矢量直读层 + 通用图层 + 在线影像三条；与折叠状态无关。 */
    fun vectorGroupCount(vectorCount: Int, legacyCount: Int): Int =
        vectorCount + legacyCount + IMAGERY_ROW_COUNT

    /**
     * 块2a-3 单行规则：运行时 SHP 直读层（[VectorSpotLayer]）若已被某个
     * `MapLayer(SHP)`（同 `shpPath` 或同名）接管，则面板不再重复渲染它——
     * SHP 层在「矢量和影像」组只出一行（来自 `layers` 的 `MapLayer(SHP)`）。
     *
     * 旧私有 `files/vector_import` 的存量层没有对应 `MapLayer(SHP)` → 仍以运行时行显示（只读）。
     */
    fun runtimeLayersWithoutShpCounterpart(
        vectorLayers: List<VectorSpotLayer>,
        layers: List<MapLayer>,
    ): List<VectorSpotLayer> {
        val managedPaths = layers
            .filter { it.type == LayerType.SHP && !it.filePath.isNullOrBlank() }
            .map { normalizeShpPath(it.filePath.orEmpty()) }
            .toSet()
        val managedNames = layers.filter { it.type == LayerType.SHP }.map { it.name }.toSet()
        return vectorLayers.filter { rt ->
            val path = rt.store.shpPath?.let(::normalizeShpPath)
            val byPath = path != null && path in managedPaths
            val byName = rt.layerName in managedNames
            !byPath && !byName
        }
    }

    private fun normalizeShpPath(path: String): String =
        path.replace('\\', '/').trimEnd('/')

    /** 面板两个可折叠分组（块2a-1 收口：只做展开/折叠，不动数据逻辑）。 */
    enum class Group { VECTOR, PHOTO }

    /** 分组折叠默认值：两组都默认展开（与 2a-1 之前表现逐位一致）。 */
    const val DEFAULT_GROUP_EXPANDED = true

    /**
     * 图层管理面板的折叠状态（纯 Kotlin，无 Compose 依赖，JVM 可测）。
     *
     * 口径：
     * - 默认两组都展开；
     * - 点击只翻转**本组**布尔，另一组不受影响；
     * - 折叠只决定组内行是否渲染（[rowsVisible]），不改图层列表/顺序/计数等数据逻辑；
     * - 状态只活在面板 UI（`rememberSaveable`），不落盘、不进 `map_layers.json`。
     */
    data class GroupExpansion(
        val vectorExpanded: Boolean = DEFAULT_GROUP_EXPANDED,
        val photoExpanded: Boolean = DEFAULT_GROUP_EXPANDED,
    ) {
        fun toggle(group: Group): GroupExpansion = when (group) {
            Group.VECTOR -> copy(vectorExpanded = !vectorExpanded)
            Group.PHOTO -> copy(photoExpanded = !photoExpanded)
        }

        fun isExpanded(group: Group): Boolean = when (group) {
            Group.VECTOR -> vectorExpanded
            Group.PHOTO -> photoExpanded
        }

        /** 组内行是否渲染：折叠 = 全部隐藏；数据与计数仍按原样计算。 */
        fun rowsVisible(group: Group): Boolean = isExpanded(group)
    }
}
