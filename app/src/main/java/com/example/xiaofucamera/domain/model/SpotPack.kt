package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Transient
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.Serializable

/**
 * spotpack 任务包（契约 v1，见 docs/spotpack_contract_v1.md）。
 *
 * properties 等无结构约束的字段用 [JsonElement] 全量保留：
 * 解析 → 内存 → 再序列化必须无损（含 null / 数值 / 嵌套结构），
 * 为日后「外业属性编辑回传」留数据基础（契约 §3）。
 *
 * 未知字段由解析器静默跳过（契约 §5：老解析器可忽略未知可选字段）。
 */
@Serializable
data class SpotPack(
    val version: Int,
    val packName: String,
    val originShpPath: String? = null,
    val createdAt: String? = null,
    val spots: List<Spot> = emptyList()
)

/**
 * 单个图斑。
 *
 * [properties] 是桌面端 SHP 属性表的完整镜像（解析端不得裁剪、不得假设字段集合固定）。
 * [geometry] 保留原始 GeoJSON geometry（type + coordinates），渲染时才提取外环，
 * 避免解析层对几何类型做有损转换。
 * [attributes] / [status] / [photos] 为契约 §6 的预留字段，v1 不解释、只保留。
 */
@Serializable
data class Spot(
    val spotId: String,
    val rawSpotId: String? = null,
    val centroid: SpotCentroid? = null,
    val geometry: SpotGeometry? = null,
    val properties: Map<String, JsonElement> = emptyMap(),
    val attributes: JsonElement? = null,
    val status: String? = null,
    val photos: JsonElement? = null
) {
    /**
     * 渲染/点内判定用的外环（r56b）。
     *
     * 存在理由：KML/KMZ 导入时 `featuresToSpotPack` 曾把每个多边形环**复制**成一份
     * `JsonArray` 树塞进 [geometry]（契约要求 GeoJSON 原样保留），而这份树随
     * `SpotRepository._packs` 常驻。1 万图斑 / 240 万顶点下就是数百万个
     * `JsonArray + JsonPrimitive`，实测把 402MB 堆直接打满（r56a 的两次 OOM）。
     *
     * 但 KML 派生的任务包**从不落盘**（`importPack` 只在内存里替换），它的几何本来
     * 就已经在 `MapLayer.features[].coordinates` 里了。这里直接**引用**同一份
     * `List<GeoCoordinate>`，零拷贝、零新增对象；[geometry] 保持 null。
     *
     * 位置刻意放在**类体**而不是构造参数：`data class` 的构造参数会进 `equals` /
     * `hashCode` / `toString`，一条 toString 就会把 240 个坐标打进日志。
     */
    @Transient
    var ring: List<GeoCoordinate>? = null
}

/** 质心（WGS84 经纬度），桌面端预计算；缺省时手机端用 geometry 顶点均值兜底。 */
@Serializable
data class SpotCentroid(
    val lon: Double,
    val lat: Double
)

/** GeoJSON geometry 原样保留：type = "Polygon" / "MultiPolygon" / "Point" / ... */
@Serializable
data class SpotGeometry(
    val type: String,
    val coordinates: JsonElement
)
