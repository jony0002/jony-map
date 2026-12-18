package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.SelectedSpot
import com.example.xiaofucamera.domain.model.VectorSpotLayer

/**
 * 选中要素下标解析（v0.2.2 追加批次第 1 件，Bug A 根治点）。
 *
 * 背景：`SelectedSpot` 只有图层名 + spotId，UI 一律用 `spotIds.indexOfFirst`
 * 回查。ID 字段不唯一时（186k 样例 TBBH 全库唯一值 1578/186239，`#97815` 的
 * TBBH=196 有 217 个同值要素），回查命中的是**导入序第一个同值要素**，
 * 高亮画到 22km 外、属性/量测/PIP 全部取错图斑。
 *
 * 规则（单一来源，渲染/属性/量测/PIP 共用）：
 * 1. `featureIndex` 非空且 `spotIds[featureIndex] == spotId` → 直接用（点选直传）；
 * 2. 否则按 ID 回查兜底（旧 spotpack / 旧持久化 / 图层被替换后下标失效）；
 * 3. 都失败 → -1（调用方按「无选中要素」处理）。
 */
object SelectedFeatureResolver {

    fun indexOf(selection: SelectedSpot?, layer: VectorSpotLayer): Int =
        indexOf(selection, layer.layerName, layer.spotIds)

    /** 纯数组版本（单测可直接构造，无需几何仓储）。 */
    fun indexOf(selection: SelectedSpot?, layerName: String, spotIds: Array<String?>): Int {
        val sel = selection ?: return -1
        if (sel.packName != layerName) return -1
        val direct = sel.featureIndex
        if (direct != null && direct in spotIds.indices && spotIds[direct] == sel.spotId) {
            return direct
        }
        return spotIds.indexOfFirst { it == sel.spotId }
    }
}
