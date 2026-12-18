package com.example.xiaofucamera.data.spot

import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.VectorSpotLayer

/**
 * 「哪些图层该画 / 该被点中」的**唯一判定处**。
 *
 * 地图页与相机页（大地图 + 缩略图）都必须用这里的函数过滤，禁止各自写一份
 * `filter { ... }`：v0.2.3 之前相机页压根没接图层数据，而各页若再各写一份
 * 可见性判断，"地图上看得到、相机页看不到"这类断线会再次以另一种形式出现。
 *
 * 口径（与图层管理面板一致）：
 * - 未登记的图层默认 visible=true / selectable=true（[VectorLayerPrefs.Flags] 的默认值）；
 * - 点选要求 **visible && selectable**——看不见的层不该被点到（Bug B 结论）；
 * - KML/任务包渲染层只看 [MapLayer.isVisible]（它们没有可选项，选择语义统一在图层面板）。
 */
object MapLayerDisplayRules {

    /** 需要渲染的 SHP 图层（按原顺序）。 */
    fun visibleVectorLayers(
        layers: List<VectorSpotLayer>,
        flags: Map<String, VectorLayerPrefs.Flags>,
    ): List<VectorSpotLayer> = layers.filter { flags[it.layerName]?.visible != false }

    /** 参与点选命中的 SHP 图层（按原顺序）。 */
    fun selectableVectorLayers(
        layers: List<VectorSpotLayer>,
        flags: Map<String, VectorLayerPrefs.Flags>,
    ): List<VectorSpotLayer> = layers.filter {
        val f = flags[it.layerName]
        f == null || (f.visible && f.selectable)
    }

    /** 需要渲染的 KML/KMZ/任务包图层（按原顺序）。 */
    fun visibleMapLayers(layers: List<MapLayer>): List<MapLayer> = layers.filter { it.isVisible }

    /**
     * 参与点选命中的 KML/KMZ/任务包图层（v0.2.4 批复三：与 SHP 同一套两开关语义）。
     *
     * 两个语义**分开**，不许互相顶替：
     * - 眼睛 = 渲染显示（[MapLayer.isVisible]，落在 map_layers.json）；
     * - 勾选 = 参与点选/拍照（[VectorLayerPrefs.Flags.selectable]，与 SHP 共用同一份偏好表）。
     *
     * 判据与 SHP 一致：**看得见才能被点到**（`isVisible && selectable`）。
     * 未登记的图层按默认 selectable=true 处理。
     */
    fun selectableMapLayers(
        layers: List<MapLayer>,
        flags: Map<String, VectorLayerPrefs.Flags>,
    ): List<MapLayer> = layers.filter { isSelectable(it, flags) }

    /** 单层判定（点选命中处按图层名回调，避免每层都重算整表）。 */
    fun isSelectable(layer: MapLayer, flags: Map<String, VectorLayerPrefs.Flags>): Boolean {
        if (!layer.isVisible) return false
        return flags[layer.name]?.selectable != false
    }
}
