package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.domain.model.FeatureType
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * 图层 sidecar（`<图层>.jony.json`，块2a-1，R3 拍板 2 / R4 补条 4；块2a-3 增导入分支）。
 *
 * **sidecar 是真相的一部分**：SHP 无法内嵌字段显示名/字典/系统字段映射/坐标系，
 * 这些全部落在这里；SQLite/R-tree 只是派生缓存（2a-2），可重建。
 *
 * 约定：
 * - `schema = "jony.layer.v1"`，未知 schema 拒绝；
 * - `origin`：`NEW`（2a-1 新建空层，缺省兼容旧文件）/ `IMPORTED`（2a-3 导入注册层）；
 * - `NEW`：`crs = "EPSG:4490"` 为权威声明；`files` 固定五项；字段走新建层规则；
 * - `IMPORTED`：`crs` 为 `EPSG:4490` / `NOT_4490` / `UNKNOWN`（`.prj` 结论，不转换）；
 *   `files` 为实际存在的组文件（必有 shp/shx/dbf，prj/cpg 可缺）；字段沿用 DBF 原字段
 *   （列名/长度/小数位原样，无系统字段要求）；`nameField` = 选定名称字段的 dbfName（可空）；
 * - `fields` 顺序 = DBF 字段描述符顺序，`dbfName ↔ displayName` 为唯一映射。
 */
@Serializable
data class LayerSidecar(
    val schema: String = SCHEMA,
    val name: String,
    val geometryType: FeatureType,
    val crs: String = LayerCrs.EPSG,
    val dbfEncoding: String = LayerCrs.DBF_ENCODING,
    val files: List<String> = emptyList(),
    val fields: List<LayerFieldDef> = emptyList(),
    val createdAt: String = "",
    val updatedAt: String = "",
    val origin: String = ORIGIN_NEW,
    val nameField: String? = null,
) {
    companion object {
        const val SCHEMA = "jony.layer.v1"
        const val ORIGIN_NEW = "NEW"
        const val ORIGIN_IMPORTED = "IMPORTED"

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
            prettyPrint = true
        }

        fun encode(sidecar: LayerSidecar): String = json.encodeToString(LayerSidecar.serializer(), sidecar)

        /** 解码；schema 不认/JSON 损坏/缺必填字段返回 null（调用方按不可用处理）。 */
        fun decodeOrNull(text: String): LayerSidecar? {
            val parsed = runCatching { json.decodeFromString(LayerSidecar.serializer(), text) }.getOrNull()
                ?: return null
            if (parsed.schema != SCHEMA) return null
            return parsed
        }

        /** 解码并校验；失败抛 [IllegalArgumentException]（message 可直接展示/打日志）。 */
        fun decode(text: String): LayerSidecar {
            val parsed = runCatching { json.decodeFromString(LayerSidecar.serializer(), text) }.getOrElse {
                throw IllegalArgumentException("sidecar 解析失败：${it.message}")
            }
            if (parsed.schema != SCHEMA) {
                throw IllegalArgumentException("不支持的 sidecar schema：${parsed.schema}")
            }
            validate(parsed)?.let { throw IllegalArgumentException(it) }
            return parsed
        }

        /** sidecar 语义校验：null = 通过。按 `origin` 分流（NEW 行为与 2a-1 逐位一致）。 */
        fun validate(sidecar: LayerSidecar): String? {
            if (sidecar.schema != SCHEMA) return "不支持的 sidecar schema：${sidecar.schema}"
            LayerFieldRules.validateLayerName(sidecar.name)?.let { return it }
            if (sidecar.geometryType != FeatureType.POINT &&
                sidecar.geometryType != FeatureType.LINE &&
                sidecar.geometryType != FeatureType.POLYGON
            ) {
                return "不支持的几何类型：${sidecar.geometryType}"
            }
            if (sidecar.dbfEncoding.isBlank()) return "DBF 编码声明不能为空"
            return when (sidecar.origin) {
                ORIGIN_NEW -> {
                    if (sidecar.crs != LayerCrs.EPSG) return "不支持的坐标系声明：${sidecar.crs}"
                    if (sidecar.dbfEncoding != LayerCrs.DBF_ENCODING) {
                        return "不支持的 DBF 编码声明：${sidecar.dbfEncoding}"
                    }
                    if (sidecar.files.size != LayerFileNaming.GROUP_EXTENSIONS.size) {
                        return "sidecar files 必须为五件套（${LayerFileNaming.GROUP_EXTENSIONS.joinToString("/")}）"
                    }
                    LayerFieldRules.validateFields(sidecar.fields)?.let { return it }
                    null
                }
                ORIGIN_IMPORTED -> {
                    if (!LayerCrsRules.isValidSidecarCrs(sidecar.crs)) {
                        return "不支持的坐标系声明：${sidecar.crs}"
                    }
                    val exts = sidecar.files.mapNotNull { it.substringAfterLast('.', "").lowercase().takeIf { e -> e.isNotEmpty() } }
                    if (sidecar.files.size !in 3..LayerFileNaming.GROUP_EXTENSIONS.size) {
                        return "导入层 files 必须为实际存在的组文件（至少 shp/shx/dbf）"
                    }
                    if (exts.size != sidecar.files.size || exts.toSet().size != exts.size) {
                        return "导入层 files 含重复或非法文件名"
                    }
                    if (!exts.containsAll(listOf("shp", "shx", "dbf"))) {
                        return "导入层 files 必须包含 shp/shx/dbf"
                    }
                    if (exts.any { it !in LayerFileNaming.GROUP_EXTENSIONS }) {
                        return "导入层 files 只能包含 shp/shx/dbf/prj/cpg"
                    }
                    LayerFieldRules.validateImportedFields(sidecar.fields)?.let { return it }
                    val nameField = sidecar.nameField
                    if (!nameField.isNullOrBlank() && sidecar.fields.none { it.dbfName == nameField }) {
                        return "sidecar nameField「$nameField」不在字段表中"
                    }
                    null
                }
                else -> "不支持的 sidecar origin：${sidecar.origin}"
            }
        }
    }
}
