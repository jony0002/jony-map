package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.SelectedSpot

/**
 * 图斑身份键的唯一裁决处（阶段 2，P2-01）。
 *
 * ## 为什么要有这一层
 *
 * 点选 / 高亮 / AR 环 / 属性回查 / 选中恢复 / 照片目录全部用同一个键 `spotId`。
 * 阶段 1 的主库层走 KML 口径：`idField = nameField` → spotId = 业务值（F 号），
 * 业务值为空又回退 `feature.name`（「JONY<n>」）——**同一层两种身份**，且业务值
 * 可空/可重，不是合适的主键。阶段 2 起主库层统一为系统键 **`JONY<jonyid>`**：
 *
 * - `LayerType.MAIN_DB` → `JONY<feature.jonyid>`（jonyid 缺失 → null，不猜名字）；
 * - 其余层（KML/KMZ/任务包…）→ 原样委托 [KmlSpotIdResolver]（逐位不变）。
 *
 * `MapFeature.name` 仍保留业务名（显示用，缺失回退 `JONY<n>`），**不参与身份**。
 * 照片目录由 [ArchivePathResolver] 直接取 `spotId` 推导 → `DCIM/JonyMap/<层>/JONY<n>/`。
 */
object MapSpotKey {

    const val JONY_PREFIX = "JONY"

    /** JONYID → 稳定身份键字符串。 */
    fun jonySpotId(jonyid: Long): String = "$JONY_PREFIX$jonyid"

    /**
     * 要素身份键（唯一判定）。
     * @return 主库层要素缺 `jonyid`（异常形态，正常加载必填）→ null（不可选，不猜名字）；
     *   非主库层与 [KmlSpotIdResolver.spotIdOf] 逐例等价。
     */
    fun spotIdOf(layer: MapLayer, feature: MapFeature): String? =
        if (layer.type == LayerType.MAIN_DB) {
            feature.jonyid?.let(::jonySpotId)
        } else {
            KmlSpotIdResolver.spotIdOf(feature, layer.idField)
        }

    /**
     * 业务名原始值（显示 / 旧 F 号目录只读映射用，**不参与身份**）。
     * - 主库层：`nameField` 字段值（未设字段/空值 → null；显示回退 [spotIdOf]）；
     * - 非主库层：与 [KmlSpotIdResolver.rawSpotIdOf] 一致。
     */
    fun rawSpotIdOf(layer: MapLayer, feature: MapFeature): String? =
        if (layer.type == LayerType.MAIN_DB) {
            val field = layer.mainDbMeta?.nameField ?: layer.idField
            if (field.isNullOrBlank()) null else KmlSpotIdResolver.rawValue(feature, field)
        } else {
            KmlSpotIdResolver.rawSpotIdOf(feature, layer.idField)
        }

    /** 按身份键查要素下标（首个匹配；-1 = 无）。 */
    fun featureIndexBySpotId(layer: MapLayer, spotId: String): Int =
        if (layer.type == LayerType.MAIN_DB) {
            layer.features.indexOfFirst { feature -> feature.jonyid?.let(::jonySpotId) == spotId }
        } else {
            KmlSpotIdResolver.featureIndexBySpotId(layer.features, layer.idField, spotId)
        }

    /**
     * 「图层名 + 身份键」是否稳定到可持久化（冷启动恢复用）。
     * 主库层：JONYID 由库 seq 保证稳定（删除不复用）→ 恒 true；
     * 非主库层：沿用旧口径（SHP 直读层 / 设了 idField 的渲染层）。
     */
    fun isStableKey(layer: MapLayer): Boolean =
        layer.type == LayerType.MAIN_DB || !layer.idField.isNullOrBlank()

    /**
     * 选中态展示名（P2-09）：主库层显示业务名，缺失/空回退 `JONY<n>`；
     * 非主库层原样返回 `selection.spotId`（行为不变）。
     */
    fun displaySpotId(layers: List<MapLayer>, selection: SelectedSpot): String {
        val layer = layers.firstOrNull { it.name == selection.packName }
        if (layer != null && layer.type == LayerType.MAIN_DB) {
            return selection.rawSpotId?.trim()?.takeIf { it.isNotEmpty() } ?: selection.spotId
        }
        return selection.spotId
    }

    /**
     * 主库层选中态的业务名（供 `applySpotSelection` 落 `SelectedSpot.rawSpotId`）。
     * 业务名为空 → null（展示时回退 `JONY<n>`）。
     */
    fun displayNameOf(layer: MapLayer, feature: MapFeature): String? {
        if (layer.type != LayerType.MAIN_DB) return null
        val field = layer.mainDbMeta?.nameField ?: layer.idField
        if (field.isNullOrBlank()) return null
        return KmlSpotIdResolver.rawValue(feature, field)
    }
}
