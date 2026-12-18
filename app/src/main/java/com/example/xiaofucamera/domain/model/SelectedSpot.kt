package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * 当前选定的外业图斑（契约 docs/spotpack_contract_v1.md）。
 *
 * 持久化的标识字段：图层基名 + 图斑 ID；v0.2.2 追加批次起增加
 * [featureIndex]（要素下标）——ID 字段可能不唯一（186k 样例 TBBH 唯一值仅
 * 1578/186239），仅凭 ID 回查会把高亮/属性/量测/PIP 指到 22km 外的同值要素。
 *
 * 语义：
 * - [featureIndex] != null：点选命中时直传的要素下标，消费方优先采用。
 *   SHP 直读层与 KML/KMZ 渲染层都适用（v0.2.4 r38 起 KML 也带下标：
 *   ArcGIS 导出的 KMZ 要素名可能全同，只按名字回查会让高亮/AR 环固定指到第 0 个要素）；
 * - [featureIndex] == null：旧 spotpack 路径 / 旧持久化数据，按 ID 回查兜底。
 *
 * 重启恢复：图层按同一 shp 重解析，要素顺序稳定；消费方仍须校验
 * `spotIds[featureIndex] == spotId`，不匹配时回退 ID 回查（防图层被替换）。
 */
@Serializable
data class SelectedSpot(
    val packName: String,
    val spotId: String,
    val rawSpotId: String? = null,
    /** 要素下标（v0.2.2 追加批次）；null = 按 ID 回查兜底。 */
    val featureIndex: Int? = null,
)
