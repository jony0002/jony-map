package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * SHP 图层扫描元数据（块2a-3，2026-12-21 拍板 A~G）。
 *
 * 挂在 [MapLayer.shpMeta]（仅 `LayerType.SHP` 使用，默认 null 兼容旧 `map_layers.json`）：
 * - 几何/要素数/坐标系结论/可采集状态全部来自磁盘扫描（文件是真相）；
 * - `features` 仍保持空（不把几何塞进 map_layers.json）；
 * - `origin`：`NEW`（2a-1 新建空层）/ `IMPORTED`（2a-3 导入注册层）；
 * - `crsClass`：`EPSG:4490` / `NOT_4490` / `UNKNOWN`；
 * - `collectable=false` 时 [blockReason] 为选层栏置灰/点击提示文案；
 * - `nameField`：导入层映射名称字段的 DBF 列名（缺名称字段为 null）。
 */
@Serializable
data class ShpLayerMeta(
    val featureCount: Int = 0,
    val geometryType: FeatureType = FeatureType.POINT,
    val shapeType: Int = 0,
    val crsClass: String = "UNKNOWN",
    val crsLabel: String = "",
    val origin: String = "NEW",
    val collectable: Boolean = false,
    val blockReason: String? = null,
    val nameField: String? = null,
)
