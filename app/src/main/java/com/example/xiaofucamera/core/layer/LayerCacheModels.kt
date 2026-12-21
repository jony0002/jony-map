package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.domain.model.ShpLayerMeta

/**
 * 图层缓存（块2a-2）纯数据模型。
 *
 * 口径（2026-12-21 拍板 A~G）：
 * - **真相 = `JonyMap/data/<图层>/` 的五件套 + sidecar**；SQLite 只是派生缓存，可删可重建；
 * - 缓存行必须能把 [ShpLayerMeta] 原样还原（collectable/blockReason/nameField/crsLabel 都入表），
 *   否则「删缓存重建后只读/可采状态与删前一致」不成立；
 * - 要素表只存 `fid / bbox / offset / contentLen`，**不存几何与属性**；
 * - [CachedLayer.files] 保留导入层可缺 prj/cpg 的实际清单。
 */
data class CachedLayer(
    val dirName: String,
    val displayName: String,
    val meta: ShpLayerMeta,
    /** `EPSG:4490` / `NOT_4490` / `UNKNOWN`（= meta.crsClass，单独落列便于查询）。 */
    val crs: String,
    /** `NEW` / `IMPORTED`。 */
    val origin: String,
    val files: List<String>,
    val fingerprint: String,
    val indexedAt: Long = 0L,
) {
    val geometryType: String get() = meta.geometryType.name
    val shapeType: Int get() = meta.shapeType
    val featureCount: Int get() = meta.featureCount
}

/** 字段缓存（与 sidecar `fields` 同步，ordinal = DBF 描述符顺序，0 起）。 */
data class CachedField(
    val dirName: String,
    val ordinal: Int,
    val dbfName: String,
    val displayName: String,
    /** [LayerFieldType.name]（TEXT / INTEGER / DECIMAL / DATE / DICT / BOOLEAN）。 */
    val type: String,
    val length: Int,
    val decimals: Int,
    val options: List<String> = emptyList(),
    val isSystem: Boolean = false,
)

/**
 * 要素定位记录（不存几何/属性）。
 *
 * - [fid]：SHP 记录序号（0 起，与 `SpotGeometryStore` 同口径）；
 * - [offset]：**记录头起始字节偏移**（`SpotGeometryStore` 读原始环时 `seek(offset + 8)`）；
 * - [contentLen]：记录内容字节数（不含 8 字节记录头）；
 * - bbox 为文件原值（只声明不转换）。
 */
data class CachedFeatureRef(
    val fid: Int,
    val minX: Double,
    val minY: Double,
    val maxX: Double,
    val maxY: Double,
    val offset: Int,
    val contentLen: Int,
)

/** 缓存统计（日志与验收用；[enabled] = 本轮缓存是否生效）。 */
data class LayerCacheStats(
    val layerCount: Int = 0,
    val fieldCount: Int = 0,
    val featureCount: Int = 0,
    val rtreeAvailable: Boolean = false,
    val rtreeRows: Int = 0,
    val schemaVersion: Int = 0,
    val enabled: Boolean = false,
    val buildElapsedMs: Long = 0L,
    val degradedReason: String? = null,
)

/** 库文件打开/校验状态。 */
enum class LayerCacheState {
    /** 库文件不存在 → 新建（并全量重建）。 */
    MISSING,

    /** 可用。 */
    OK,

    /** `PRAGMA user_version` 与 [LayerCacheSchemaVersion] 不符 → 删库重建。 */
    SCHEMA_MISMATCH,

    /** 打不开 / `quick_check` 非 ok / 必需表缺失 → 删库重建。 */
    CORRUPT,
}

/** 当前 schema 版本（与 `data/layer/LayerCacheSchema.VERSION` 同源，避免 core 依赖 Android）。 */
const val LayerCacheSchemaVersion: Int = 1
