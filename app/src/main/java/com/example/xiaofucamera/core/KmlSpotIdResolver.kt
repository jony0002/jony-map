package com.example.xiaofucamera.core

import com.example.xiaofucamera.data.parser.dbf.DbfUniqueStats
import com.example.xiaofucamera.domain.model.MapFeature

/**
 * KML/KMZ 图层的「图斑 ID 字段」解析 —— 与 SHP 走**同一套规则**（用户批复二·5a）。
 *
 * ## 属性来源（先摸清，实测三类都会出现）
 *
 * 1. `<ExtendedData><Data name="TBBH"><value>196</value></Data></ExtendedData>`
 *    —— OGC KML 标准写法，ArcGIS「图层转 KML」默认就是它；
 * 2. `<ExtendedData><SchemaData schemaUrl="#s"><SimpleData name="TBBH">196</SimpleData>`
 *    —— 带 Schema 的写法，字段名在 `SimpleData@name`；
 * 3. `<Schema><SimpleField name="TBBH" type="string"/>` —— 只声明字段名，
 *    某些导出器会把声明与数据分开放（要素里可能一个值都没有）。
 *
 * [KmlParser] 把 ①② 收进 `MapFeature.extendedData`、把 ③ 收进图层级
 * `attributeFields`，本对象负责把它们合成**字段清单**并给出唯一值统计。
 *
 * ## 为什么必须唯一值
 *
 * 与 DBF 完全同一条理由（见 `DbfUniqueStats`）：ID 重复会让归档目录合并、
 * 高亮/属性回查错位。判定沿用 [DbfUniqueStats.Exact]（同一份语义、同一份断言）。
 *
 * ## 无 ID 字段时的降级
 *
 * `idField == null/空白` → spotId 回到**要素名**（导入时的既有行为）。
 * 这是"没设字段也能点选拍照"的降级路径，也是老图层（idField 字段缺失）的兼容路径。
 */
object KmlSpotIdResolver {

    /** 与 DBF 预览同一上限（字段行显示 "500+"）。 */
    const val PREVIEW_CAP = DbfUniqueStats.PREVIEW_CAP

    /**
     * 字段清单（按出现顺序、去重）。
     *
     * 顺序口径与 SHP 一致：**不排序、不推荐**（用户裁定：真正的 ID 字段常在首位，
     * 排序只会把它挤下去）。声明在前（Schema 顺序）、数据键在后。
     *
     * @param declared 图层级声明字段（`<Schema><SimpleField name=...>`）
     */
    fun fieldNames(
        features: List<MapFeature>,
        declared: List<String> = emptyList(),
    ): List<String> {
        val out = LinkedHashSet<String>()
        declared.forEach { if (it.isNotBlank()) out.add(it.trim()) }
        features.forEach { feature ->
            feature.extendedData.keys.forEach { key ->
                if (key.isNotBlank()) out.add(key.trim())
            }
        }
        return out.toList()
    }

    /** 某字段的原始值（未清洗）；不存在/空白 → null。 */
    fun rawValue(feature: MapFeature, field: String): String? =
        feature.extendedData[field]?.trim()?.takeIf { it.isNotEmpty() }

    /**
     * 某字段在全部要素上的唯一值统计（内存、一遍扫）。
     *
     * 口径与 `DbfUniqueStats.exact` 完全一致：空值不计入唯一值、也不计入分母
     * （空值要素本就不可点选，不能因此把正常字段判成重复）。
     */
    fun uniqueStats(features: List<MapFeature>, field: String): DbfUniqueStats.Exact {
        val values = HashSet<String>()
        var nonBlank = 0
        features.forEach { feature ->
            val v = rawValue(feature, field) ?: return@forEach
            nonBlank++
            values.add(v)
        }
        return DbfUniqueStats.Exact(uniqueCount = values.size, nonBlankCount = nonBlank)
    }

    /**
     * 字段唯一值数预览（有界 [PREVIEW_CAP]，到顶即停）。
     *
     * 对话框里每行右侧的 "500+" 就取这里；与 `DbfUniqueStats.preview` 同一口径，
     * 只是数据源在内存里，不需要流扫文件。
     */
    fun previewCounts(features: List<MapFeature>, fields: List<String>): Map<String, Int> {
        val sets = fields.associateWith { HashSet<String>() }.toMutableMap()
        val saturated = HashSet<String>()
        for (feature in features) {
            for (field in fields) {
                if (field in saturated) continue
                val v = rawValue(feature, field) ?: continue
                val set = sets.getValue(field)
                set.add(v)
                if (set.size >= PREVIEW_CAP) saturated.add(field)
            }
            if (saturated.size == fields.size) break
        }
        return fields.associateWith { field ->
            if (field in saturated) PREVIEW_CAP else sets.getValue(field).size
        }
    }

    /**
     * 要素的归档 spotId。
     *
     * @param idField 选定字段；null/空白 = 无字段，降级到要素名
     * @return null = **不可选**（只有连要素名都拿不到时才成立）
     *
     * ## 空值回退（v0.2.4 真机反馈修复）
     *
     * 旧语义：设了 ID 字段但该要素此字段为空 → 返回 null = 不可选，与 SHP
     * `spotIds[i] == null` 完全同义。**真机实测这个语义有副作用**：idtest.kml 三个
     * 图斑，第三个只有 `<name>104</name>` 和 MC、没有 TBBH，于是它**整块点不中**，
     * 用户看到的是"三个图斑有一个坏了"，而界面上没有任何提示（点选循环里
     * `?: return@forEachIndexed` 是静默的）。
     *
     * 现在：字段值取不到就**回退要素名**。理由 ——
     * - KML 的 `<name>` 是天然可用的标识（ArcGIS 导出常把编号写进 name，本例正是 104）；
     * - 归档目录名必须有东西，回退名比"整块不可选"更有用；
     * - 只有 name 也空时才真的没法定名。
     *
     * 注意：回退来的 ID 不算**稳定标识**，`AppViewModel.hasStableSpotId` 仍只认
     * "设了 ID 字段"，所以这类图斑的选中不落库（重启不恢复），属预期降级。
     */
    fun spotIdOf(feature: MapFeature, idField: String?): String? {
        if (idField.isNullOrBlank()) return spotIdFromName(feature)
        val raw = rawValue(feature, idField) ?: return spotIdFromName(feature)
        return SpotIdSanitizer.sanitizeSpotId(raw)
    }

    /**
     * 无字段 / 字段空值时的降级 ID：要素名清洗后仍为空才返回 null。
     *
     * 不用 `sanitize("")` 的 "SPOT" 兜底 —— 那会让同一层里所有无名称要素合并成
     * 同一个 spotId（归档目录撞车），比"不可选"更糟。
     */
    private fun spotIdFromName(feature: MapFeature): String? {
        val name = feature.name.trim()
        if (name.isEmpty()) return null
        return SpotIdSanitizer.sanitizeSpotId(name)
    }

    /**
     * 原始值（属性页/对照展示用）；无字段或字段空值时回退要素名。
     *
     * 与 [spotIdOf] 保持同一套回退口径——否则会出现"用 name 归档、属性页却显示空"的分裂。
     */
    fun rawSpotIdOf(feature: MapFeature, idField: String?): String? {
        if (idField.isNullOrBlank()) return feature.name
        return rawValue(feature, idField) ?: feature.name.trim().takeIf { it.isNotEmpty() }
    }

    /** 按 spotId 找要素下标（首个匹配；-1 = 无）。恢复选中/重建索引用。 */
    fun featureIndexBySpotId(
        features: List<MapFeature>,
        idField: String?,
        spotId: String,
    ): Int = features.indexOfFirst { spotIdOf(it, idField) == spotId }

    /**
     * 校验「下标 + spotId」是否自洽（重启恢复/重新导入后的唯一可信判据）。
     *
     * 语义与 SHP 的 `SelectedFeatureResolver` 一致：**下标优先**，但必须校验
     * `spotIdOf(features[index]) == spotId`——图层被重新导出后要素顺序可能变，
     * 只信下标会把高亮/AR 环指到别的图上。
     */
    fun isIndexConsistent(
        features: List<MapFeature>,
        idField: String?,
        index: Int,
        spotId: String,
    ): Boolean {
        val feature = features.getOrNull(index) ?: return false
        return spotIdOf(feature, idField) == spotId
    }
}

/**
 * KML/KMZ 导入时的 ID 字段决策与校验（v0.2.4 批复二·5a「与 SHP 同一套对话框与规则」）。
 *
 * 抽成纯规则的理由：这两件事以前会直接长在 Composable 里（`when { fields.isEmpty() … }`
 * 与 `if (!r.isUnique) 拒绝`），既没法单测，也容易在"导入"和"图层管理改字段"两条
 * 入口上写出两份不一致的判断。SHP 侧的同一套判断在 [DbfUniqueStats.Exact]。
 */
object KmlIdFieldRules {

    /** 导入时的字段决策。 */
    sealed class ImportDecision {
        /** 没有属性字段（纯几何 KML）→ 直接建层，spotId 退回要素名。 */
        data object NoFields : ImportDecision()

        /** 记忆字段仍在本图层里 → 静默采用（与 SHP R3「不再弹字段问询」一致）。 */
        data class UseRemembered(val field: String) : ImportDecision()

        /** 有字段但没记忆 / 记忆已失效 → 弹「选择图斑 ID 字段」。 */
        data object AskUser : ImportDecision()
    }

    /** 字段不可用的原因（与 SHP 的 `FieldReject` 同形）。 */
    data class Problem(
        val field: String,
        val duplicates: Int,
        val allBlank: Boolean,
    )

    /**
     * @param fields 本图层可用字段（[KmlSpotIdResolver.fieldNames] 的顺序）
     * @param remembered 同一份记忆 `v11_spot_id_fields` 里该图层上次选的字段
     */
    fun decideImport(fields: List<String>, remembered: String?): ImportDecision = when {
        fields.isEmpty() -> ImportDecision.NoFields
        remembered != null && remembered in fields -> ImportDecision.UseRemembered(remembered)
        else -> ImportDecision.AskUser
    }

    /** @return null = 可作为 ID 字段；否则给出拒绝原因 */
    fun validate(features: List<MapFeature>, field: String): Problem? {
        val stat = KmlSpotIdResolver.uniqueStats(features, field)
        return when {
            stat.nonBlankCount == 0 -> Problem(field, duplicates = 0, allBlank = true)
            !stat.isUnique -> Problem(field, duplicates = stat.duplicateCount, allBlank = false)
            else -> null
        }
    }
}
