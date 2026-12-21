package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.ShpLayerMeta
import java.util.Locale

/**
 * SHP 导入分类与字段映射规则（块2a-3，2026-12-21 拍板 A~G，纯函数）。
 *
 * - 字段：沿用 DBF 原字段（不重排/不改列名/不新增列），C→TEXT、N(0)→INTEGER、
 *   N(>0)/F→DECIMAL、D→DATE、L→BOOLEAN、未知类型→TEXT（不丢值）；字典不产生 DICT；
 * - 名称字段（拍板 A）：首选第一个 C 类型字段；无文本字段 → null（只读，原因文案写明）；
 * - 坐标系（拍板 B）：只认 EPSG:4490，其余只读、不转换；
 * - 几何（拍板 C）：混合 / Z·M / 不支持类型 → 可导入查看但只读、不可采集；
 * - 空层（0 要素）：块2a-3 置灰「空层 · 块3手绘开放」；**块3 拍板（2026-12-21）放开**——
 *   空层按其余门（2D 单一几何 / EPSG:4490 / 名称字段 / cpg=UTF-8）判定，全过即可选可手绘首要素；
 * - `.cpg` 编码（块3 拍板 ⑤）：缺 cpg 或 cpg 非 UTF-8 → 只读拒绝（不替补、不转码）。
 */
object ShpImportRules {

    const val HINT_SHP_EMPTY = "空层 · 块3手绘开放"
    const val HINT_CRS_NOT_4490 = "非 EPSG:4490（只读，不转换）"
    const val HINT_CRS_UNKNOWN = "坐标系无法识别（只读）"
    const val HINT_GEOM_MIXED = "混合/不支持的几何类型（只读）"
    const val HINT_GEOM_ZM = "Z/M 几何（只读，暂不支持采集）"
    const val HINT_NO_NAME_FIELD = "缺名称字段，块3追加时新增NAME"
    const val HINT_CPG_MISSING = "缺 .cpg（只读，不补）"
    const val HINT_CPG_NOT_UTF8 = "DBF 编码非 UTF-8（只读，不转码）"

    /** `.cpg` 文本是否声明 UTF-8（忽略大小写/空白；接受 `UTF-8` / `UTF8`）。 */
    fun isUtf8Cpg(cpgText: String?): Boolean {
        val normalized = cpgText?.trim()?.replace("-", "")?.replace("_", "")?.replace(" ", "")
            ?.uppercase(Locale.ROOT)
        return normalized == "UTF8"
    }

    /** DBF 字段描述符的最小只读输入（避免 core 依赖 data.parser）。 */
    data class SourceField(
        val name: String,
        val type: Char,
        val length: Int,
        val decimals: Int,
    )

    data class ImportClassification(
        val geometryType: FeatureType,
        val shapeType: Int,
        val featureCount: Int,
        val crsClass: LayerCrsRules.CrsClass,
        val homogeneous2D: Boolean,
        val hasZM: Boolean,
        val unsupportedGeometry: Boolean,
        val nameField: String?,
        val collectable: Boolean,
        val blockReason: String?,
    ) {
        fun toMeta(origin: String): ShpLayerMeta = ShpLayerMeta(
            featureCount = featureCount,
            geometryType = geometryType,
            shapeType = shapeType,
            crsClass = crsClass.sidecarValue,
            crsLabel = crsClass.label,
            origin = origin,
            collectable = collectable,
            blockReason = blockReason,
            nameField = nameField,
        )
    }

    /** SHP 头 shapeType → 几何类型（Z/M 变体归其 2D 基类；不支持类型给兜底，由分类判只读）。 */
    fun geometryTypeOf(shapeType: Int): FeatureType = when (shapeType) {
        3, 13, 23 -> FeatureType.LINE
        5, 15, 25, 31 -> FeatureType.POLYGON
        else -> FeatureType.POINT
    }

    /** 是否为 Z/M 变体（11/13/15/21/23/25 及 18/28 等 Z/M 变体）。 */
    fun isZm(shapeType: Int): Boolean =
        shapeType in setOf(11, 13, 15, 18, 21, 23, 25, 28)

    /** 2a-3 可采集的 2D 几何：点 1 / 线 3 / 面 5。 */
    fun is2DSupported(shapeType: Int): Boolean =
        shapeType == 1 || shapeType == 3 || shapeType == 5

    /**
     * DBF 原字段 → sidecar 字段定义（不重排；显示名去空白/去重；字典不产生 DICT）。
     */
    fun mapFields(source: List<SourceField>): List<LayerFieldDef> {
        val used = HashSet<String>()
        return source.mapIndexed { index, f ->
            val rawName = f.name.trim().ifEmpty { "字段${index + 1}" }
            var display = rawName
            var suffix = 2
            while (!used.add(display.lowercase(Locale.ROOT))) {
                display = "${rawName}_$suffix"
                suffix++
            }
            val upper = f.type.uppercaseChar()
            val type = when (upper) {
                'C' -> LayerFieldType.TEXT
                'N' -> if (f.decimals > 0) LayerFieldType.DECIMAL else LayerFieldType.INTEGER
                'F' -> LayerFieldType.DECIMAL
                'D' -> LayerFieldType.DATE
                'L' -> LayerFieldType.BOOLEAN
                else -> LayerFieldType.TEXT
            }
            val srcLen = if (f.length in 1..255) f.length else LayerFieldType.DEFAULT_TEXT_LENGTH
            val decimals = when (type) {
                LayerFieldType.DECIMAL -> f.decimals.coerceIn(1, 15)
                else -> 0
            }
            val length = when (type) {
                LayerFieldType.DECIMAL -> maxOf(srcLen, decimals + 2).coerceAtMost(255)
                else -> srcLen
            }
            LayerFieldDef(
                displayName = display.take(LayerFieldRules.MAX_DISPLAY_NAME_CHARS),
                dbfName = f.name,
                type = type,
                length = length,
                decimals = decimals,
                options = emptyList(),
                system = false,
            )
        }
    }

    /** 拍板 A：缺名称字段优先映射首个文本（C）字段的 dbfName；无文本字段 → null。 */
    fun nameFieldOf(fields: List<LayerFieldDef>, source: List<SourceField>): String? {
        val idx = source.indexOfFirst { it.type.uppercaseChar() == 'C' }
        if (idx < 0) return null
        return fields.getOrNull(idx)?.dbfName?.takeIf { it.isNotBlank() }
    }

    /**
     * 导入分类（几何/坐标系/名称字段/编码 → 可采集与否 + 原因）。
     *
     * 块3 拍板（2026-12-21）：
     * - 空层（`featureCount == 0`）**不再**以「空层」置灰——按 shapeType 2D 单一几何 +
     *   坐标系 + 名称字段 + cpg 门判定（全过即可选，手绘追加首要素）；
     * - 只读置灰仅：混合/Z·M、非 4490/坐标系无法识别、缺名称字段、缺 cpg/非 UTF-8；
     * - 判定顺序：Z·M → 混合/不支持 → 非4490 → 未知 → 缺名称 → 缺 cpg → cpg 非 UTF-8。
     *
     * @param recordShapeTypes `.shp` 记录头扫描到的实际 shapeType 集合（用于混合/Z·M 判定；空层为空集）
     * @param cpgText `.cpg` 文本（null/空 = 缺失；UTF-8 判定见 [isUtf8Cpg]）
     */
    fun classify(
        shapeType: Int,
        recordShapeTypes: Set<Int>,
        featureCount: Int,
        crsClass: LayerCrsRules.CrsClass,
        nameField: String?,
        cpgText: String?,
    ): ImportClassification {
        val geometryType = geometryTypeOf(shapeType)
        val hasZM = isZm(shapeType) || recordShapeTypes.any { isZm(it) }
        val nonNull = recordShapeTypes.filter { it != 0 }.toSet()
        val nullMixed = recordShapeTypes.contains(0) && nonNull.isNotEmpty()
        val homogeneous2D = if (featureCount == 0) {
            // 块3：空层只有 .shp 头 shapeType 可依据（无记录）；2D 支持类型且非 Z·M 即几何门通过
            is2DSupported(shapeType) && !hasZM
        } else {
            is2DSupported(shapeType) && !hasZM && !nullMixed &&
                nonNull.size == 1 && nonNull.first() == shapeType
        }
        val unsupported = !homogeneous2D

        val reason: String? = when {
            hasZM -> HINT_GEOM_ZM
            !homogeneous2D -> HINT_GEOM_MIXED
            crsClass == LayerCrsRules.CrsClass.NOT_4490 -> HINT_CRS_NOT_4490
            crsClass == LayerCrsRules.CrsClass.UNKNOWN -> HINT_CRS_UNKNOWN
            nameField.isNullOrBlank() -> HINT_NO_NAME_FIELD
            cpgText.isNullOrBlank() -> HINT_CPG_MISSING
            !isUtf8Cpg(cpgText) -> HINT_CPG_NOT_UTF8
            else -> null
        }
        return ImportClassification(
            geometryType = geometryType,
            shapeType = shapeType,
            featureCount = featureCount,
            crsClass = crsClass,
            homogeneous2D = homogeneous2D,
            hasZM = hasZM,
            unsupportedGeometry = unsupported,
            nameField = nameField,
            collectable = reason == null,
            blockReason = reason,
        )
    }
}
