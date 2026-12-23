package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * 主库层（`LayerType.MAIN_DB`）等价元数据（阶段 2，P2-02：**不复用 `shpMeta`**）。
 *
 * 只活内存：主库层不落 `map_layers.json`（库即真相，`LayerRegistry.persistable` 过滤），
 * 每次 `MainDbBridge.loadMainDbLayers` 从库重读重建；`@Serializable` 只是沿用模型约定。
 *
 * 字段口径：
 * - [layerId]：库内 `layer.layer_id`（稳定键，`MapLayer.id = layerKey(layerId)`）；
 * - [geomType]：库内 `layer.geom_type`（POINT / LINE / POLYGON，单层单一几何）；
 * - [srid]：库内 `layer.srid`（定稿固定 4490）；
 * - [nameField]：业务名称字段名（**仅显示/属性，不是身份**——身份是 JONYID，P2-01/P2-03）；
 * - [featureCount]：写后刷新与采集面板展示用；
 * - [collectable]/[blockReason]：可采判定结果与只读置灰文案（规则见 `MapCollectRules`）；
 * - [rev]：并发修订号（meta 键 `rev:<layerId>`，每次追加/删除 +1；写前 CAS 比对）。
 */
@Serializable
data class MainDbLayerMeta(
    val layerId: Long,
    val geomType: String,
    val srid: Int = 4490,
    val nameField: String? = null,
    val featureCount: Int = 0,
    val collectable: Boolean = true,
    val blockReason: String? = null,
    val rev: Long = 0,
) {
    companion object {
        /** `MapLayer.id` 稳定键（阶段 2 钉死：不能用随机 UUID——写后刷新会踢掉采集态/选中态）。 */
        fun layerKey(layerId: Long): String = "maindb:$layerId"

        /** 并发修订号 meta 键（与 `meta` 表 KV 同库同事务）。 */
        fun revMetaKey(layerId: Long): String = "rev:$layerId"
    }
}
