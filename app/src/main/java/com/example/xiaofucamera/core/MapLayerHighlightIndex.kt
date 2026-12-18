package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.SelectedSpot

/**
 * 「选中图斑 → KML/KMZ 渲染层要素下标」（高亮压顶用）。
 *
 * 与 [MapLayerSpotRing.resolve] 是同一件事的两个出口：那个取几何给 AR 环，
 * 这个取下标给 `FeatureOverlay.highlightIndex`。两处必须**同一个匹配规则**，
 * 否则会出现"环画在 B、高亮在 A"。
 *
 * 为什么优先用下标（v0.2.4 r38 真机实测）：ArcGIS 导出的 KMZ 要素常常没有名字，
 * 全部叫 "0"（样例 6 个面全同）。只按名字回查只能命中第一个同名要素，
 * 用户点中第三个面却高亮第一个面。下标是点选时直传的**几何身份**，名字只决定归档目录。
 *
 * 纯函数、无 Android 依赖——放 core 里才做得了单测（原先内联在 CameraScreen 私有
 * 顶层函数里，一并两个调用点）。
 */
object MapLayerHighlightIndex {

    /** @return 要素下标；-1 = 无高亮（未选中 / 非本层 / 找不到要素） */
    fun indexOf(layer: MapLayer, selection: SelectedSpot?): Int {
        if (selection == null || selection.packName != layer.name) return -1
        // 1) 下标直取：r52 起**不再限定面**——点/线同样要高亮（旧实现只认 POLYGON，
        //    真机表现是"点线选中了却没有任何视觉反馈"，用户判定为假选中）。
        selection.featureIndex?.let { idx ->
            val feature = layer.features.getOrNull(idx)
            if (feature != null) return idx
        }
        // 2) spotId 回查兜底：旧持久化数据没有下标；同值多要素时只能取第一个。
        //    spotId 的取法与点选/AR 环完全同源（设了 ID 字段就是字段值，否则要素名），
        //    否则"用字段值归档、用名字高亮"会各指一个要素。
        return layer.features.indexOfFirst { feature ->
            KmlSpotIdResolver.spotIdOf(feature, layer.idField) == selection.spotId
        }
    }
}
