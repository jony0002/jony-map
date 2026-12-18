package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.ColumnarRow
import com.example.xiaofucamera.domain.model.ColumnarTable
import com.example.xiaofucamera.domain.model.MapLayer

/**
 * 图层属性列式化（r56b）：把每要素一份 `LinkedHashMap` 换成共享 [ColumnarTable] 的
 * [ColumnarRow]。
 *
 * ## 为什么单独一层而不是改解析器
 *
 * 解析器（KML/KMZ/SHP）产出的是"一行一个 Map"，那是解析过程最自然的形状，
 * 也是单测已经覆盖的形状。列式化是**存储形态**问题，放在解析之后做，解析器零改动、
 * 零回归风险；同一个函数既服务导入路径，也服务 v1 旧文件加载路径。
 *
 * ## 幂等
 *
 * 已经是列式的图层原样返回（`loadLayers` 读 v2 后本来就是这个形态），
 * 所以调用点可以无脑调，不需要先判断。
 *
 * ## 为什么 `copy()` 会丢缓存
 *
 * `MapFeature.labelAnchor` / `bboxCache` 是类体里的 `@Transient` 派生缓存，
 * `copy()` 出来的新实例缓存为空。这里刻意接受这一点：列式化只发生在导入与加载
 * （缓存本来就是空的），几何没变则重算结果恒定，不存在陈旧风险。
 */
object MapLayerColumnizer {

    /** 单层列式化；无属性或已列式时原样返回（同一实例，便于调用方做恒等判断）。 */
    fun columnize(layer: MapLayer): MapLayer {
        val features = layer.features
        if (features.isEmpty()) return layer
        if (features[0].extendedData is ColumnarRow) return layer
        val table = ColumnarTable.from(features.map { it.extendedData }) ?: return layer
        return layer.copy(
            features = features.mapIndexed { index, feature ->
                feature.copy(extendedData = table.row(index))
            }
        )
    }

    /** 批量列式化（整份图层列表一次过）。 */
    fun columnizeAll(layers: List<MapLayer>): List<MapLayer> {
        if (layers.isEmpty()) return layers
        var changed = false
        val result = ArrayList<MapLayer>(layers.size)
        for (layer in layers) {
            val columnized = columnize(layer)
            if (columnized !== layer) changed = true
            result.add(columnized)
        }
        return if (changed) result else layers
    }
}
