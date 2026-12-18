package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.MapLayer

/**
 * 从「KML/KMZ/任务包渲染层」取图斑外环。
 *
 * 为什么需要它（v0.2.4 现场断线）：
 * 点选一个 KML 图斑后，外环原本只从**图斑任务包**（`SpotRepository.findSpot`）取；
 * 而任务包是纯内存态（重启即空），渲染层却落在 `map_layers.json` 里持久化。
 * 于是出现"地图上明明有图斑、能选中、但 AR 环画不出来"的断线——实测日志：
 * `AR 环解析失败：layer=测试林班 spot=大班-1`。
 *
 * 渲染层本身就持着要素坐标，是这种情况下唯一可用的几何来源。匹配规则与导入时一致：
 * 要素名清洗后即 spotId（见 `MapScreen.featuresToSpotPack`），因此按同一规则反查。
 *
 * v0.2.4 r38（真机实测）：**要素名不唯一时名字回查会张冠李戴**。ArcGIS 导出的 KMZ
 * 常常 6 个面全叫 "0"，名字回查只能取到第一个同名要素——表现为「点中 B、AR 环画的是 A」。
 * 因此优先用点选时直传的要素下标（[resolve] 的 featureIndex 参数），名字回查只作兜底。
 */
object MapLayerSpotRing {

    /**
     * @param featureIndex 点选直传的要素下标（[com.example.xiaofucamera.domain.model.SelectedSpot.featureIndex]）；
     *   非空且合法时直接取该要素，不再按名字猜。为 null（旧持久化 / 任务包链路）才回退名字匹配。
     * @return 可渲染外环；找不到 / 非面 / 顶点不足均返回 null
     */
    fun resolve(
        layers: List<MapLayer>,
        layerName: String,
        spotId: String,
        featureIndex: Int? = null,
    ): List<GeoCoordinate>? {
        val layer = layers.firstOrNull { it.name == layerName } ?: return null
        // 1) 下标直取：只在"确实是面且顶点够"时采用，否则继续按名字兜底
        featureIndex?.let { idx ->
            val byIndex = layer.features.getOrNull(idx)
                ?.takeIf { it.type == FeatureType.POLYGON }
                ?.coordinates
                ?.takeIf { it.isRenderableRing() }
            if (byIndex != null) return byIndex
        }
        // 2) spotId 回查兜底（旧持久化数据没有下标；同值多要素时只能取第一个）。
        //    spotId 取法与点选/高亮同源（设了 ID 字段 = 字段值，否则要素名）。
        val feature = layer.features.firstOrNull {
            it.type == FeatureType.POLYGON &&
                KmlSpotIdResolver.spotIdOf(it, layer.idField) == spotId
        } ?: return null
        return feature.coordinates.takeIf { it.isRenderableRing() }
    }
}
