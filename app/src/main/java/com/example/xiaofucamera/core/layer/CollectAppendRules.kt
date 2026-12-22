package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.core.geometry.EditGeometry
import com.example.xiaofucamera.core.geometry.EditGeometryCode
import java.util.Locale

/** 手绘追加结果（UI 层消费：成功带新要素数/名称，失败带可展示原因）。 */
sealed class AppendFeatureResult {
    data class Appended(val featureCount: Int, val nameValue: String) : AppendFeatureResult()
    data class Rejected(val code: String, val message: String) : AppendFeatureResult()
}

/**
 * 要素删除结果（12-22 晚拍板：选中图斑/点可删除；UI 层消费）。
 * 成功带删除后总要素数（删除的下标 = 调用入参，不重复携带）。
 */
sealed class DeleteFeatureResult {
    data class Deleted(val featureCount: Int) : DeleteFeatureResult()
    data class Rejected(val code: String, val message: String) : DeleteFeatureResult()
}

/**
 * 采集手绘追加写回的可写门与字段取值规则（块3，2026-12-21 拍板）。
 *
 * 口径：
 * - 写前门 = 2a-3 可采门（块3 已放开空层，只读仅 混合/Z·M、非 4490/未知、缺名称、缺 cpg/非 UTF-8）
 *   + 编码复检（DBF 读链须为 UTF-8）+ 文件组一致 + 字段表与 DBF 描述符一致 + DBF 头/记录长度一致
 *   + shp/shx/dbf 记录数一致且无删除标记（`0x2A`）+ 名称字段存在且为文本；
 * - 字段值：名称字段自动编号 `F0001` 递增（`max(已有最大 F 号, 已有要素数) + 1`，碰撞递增；
 *   按 **UTF-8 字节 ≤ 列宽** 校验，`F%04d` 放不下退 `F%d`，仍放不下/全满 → `FIELD_INVALID`）；
 *   其余字段一律空值（写 DBF 时全空格 `0x20`，不写 NUL/0，不弹表单）；
 * - 所有判断为纯函数，不碰文件系统（磁盘事实由调用方采集）。
 */
object CollectAppendRules {

    const val NAME_PREFIX = "F"
    const val NAME_MIN_DIGITS = 4
    private const val NAME_MAX_ATTEMPTS = 10_000
    private val NAME_PATTERN = Regex("^[Ff](\\d+)$")

    /** DBF 字段描述符的最小只读事实（避免 core 依赖 data.parser）。 */
    data class FieldFact(
        val name: String,
        val type: Char,
        val length: Int,
        val decimals: Int,
    )

    /** 写前门的磁盘事实（由 [com.example.xiaofucamera.data.layer.ShpLayerAppender] 采集）。 */
    data class DiskFacts(
        val shapeType: Int,
        val recordShapeTypes: Set<Int>,
        val shpRecordCount: Int,
        val shxRecordCount: Int,
        val dbfVersion: Int,
        val dbfRecordCount: Int,
        val dbfHeaderLength: Int,
        val dbfRecordLength: Int,
        val hasDeletedRecord: Boolean,
        val prjWkt: String?,
        val cpgText: String?,
        val dbfCharsetName: String?,
        val diskFiles: List<String>,
        val dbfFields: List<FieldFact>,
    )

    sealed class NewRecordResult {
        data class Ok(val values: List<String?>, val nameField: String, val nameValue: String) : NewRecordResult()
        data class Invalid(val error: EditGeometry) : NewRecordResult()
    }

    /**
     * 名称字段（dbfName）解析：sidecar 显式声明优先；新建层（NEW）沿用 2a-3 推导
     * （系统字段存在时取 `NAME`）；导入层无显式声明 → null。结果必须存在于字段表。
     */
    fun nameFieldOf(sidecar: LayerSidecar): String? {
        val explicit = sidecar.nameField?.takeIf { it.isNotBlank() }
        if (explicit != null) {
            return explicit.takeIf { name -> sidecar.fields.any { it.dbfName == name } }
        }
        if (sidecar.origin != LayerSidecar.ORIGIN_IMPORTED && sidecar.fields.any { it.system }) {
            return LayerFieldRules.SYSTEM_DBF_NAME.takeIf { name -> sidecar.fields.any { it.dbfName == name } }
        }
        return null
    }

    /**
     * 写前可写门：null = 可写；否则返回拒绝原因（不写任何文件）。
     *
     * 顺序：2a-3 分类门（含几何/坐标系/名称/cpg）→ 几何类型与 sidecar 一致 → 编码复检 →
     * 文件组一致 → 字段表一致 → DBF 头/记录长度 → 记录数一致且无删除标记 → 名称字段为文本。
     */
    fun checkWritable(sidecar: LayerSidecar, facts: DiskFacts): EditGeometry? {
        val nameField = nameFieldOf(sidecar)
        val crsClass = LayerCrsRules.resolveForSidecar(sidecar.origin, facts.prjWkt, sidecar.crs)
        val classification = ShpImportRules.classify(
            shapeType = facts.shapeType,
            recordShapeTypes = facts.recordShapeTypes,
            featureCount = facts.dbfRecordCount,
            crsClass = crsClass,
            nameField = nameField,
            cpgText = facts.cpgText,
        )
        if (!classification.collectable) {
            return reject(EditGeometryCode.NOT_COLLECTABLE, classification.blockReason ?: "图层不可写（只读）")
        }
        if (classification.geometryType != sidecar.geometryType) {
            return reject(EditGeometryCode.NOT_COLLECTABLE, "图层几何类型与 .shp 头不一致（只读）")
        }
        // 编码复检（classify 已按 cpg 判；这里再钉 DBF 读链结论，防 cpg 声明与读链不一致）
        val cpgText = facts.cpgText
        if (cpgText.isNullOrBlank()) {
            return reject(EditGeometryCode.NOT_COLLECTABLE, ShpImportRules.HINT_CPG_MISSING)
        }
        if (!ShpImportRules.isUtf8Cpg(cpgText)) {
            return reject(EditGeometryCode.NOT_COLLECTABLE, ShpImportRules.HINT_CPG_NOT_UTF8)
        }
        val charset = facts.dbfCharsetName
        if (charset != null && !charset.equals("UTF-8", ignoreCase = true)) {
            return reject(EditGeometryCode.NOT_COLLECTABLE, "DBF 编码非 UTF-8（只读，块3不转码）")
        }
        // 文件组一致（sidecar.files ↔ 磁盘实际组文件）
        val exts = facts.diskFiles.map { it.substringAfterLast('.', "").lowercase(Locale.ROOT) }.toSet()
        if (!exts.containsAll(listOf("shp", "shx", "dbf"))) {
            return reject(EditGeometryCode.NOT_COLLECTABLE, "文件组不一致（缺 shp/shx/dbf，块3不修复）")
        }
        if (sidecar.files.toSet() != facts.diskFiles.toSet()) {
            return reject(EditGeometryCode.NOT_COLLECTABLE, "文件组不一致（块3不修复，请重新导入）")
        }
        // 字段表一致（sidecar ↔ DBF 描述符）
        if (facts.dbfFields.size != sidecar.fields.size) {
            return reject(EditGeometryCode.NOT_COLLECTABLE, "文件组不一致（字段数与 DBF 描述符不一致）")
        }
        facts.dbfFields.forEachIndexed { index, fact ->
            val expect = sidecar.fields[index]
            if (fact.name != expect.dbfName ||
                fact.type != expect.type.dbfType ||
                fact.length != expect.length ||
                fact.decimals != expect.decimals
            ) {
                return reject(
                    EditGeometryCode.NOT_COLLECTABLE,
                    "文件组不一致（字段「${expect.displayName}」与 DBF 描述符不一致）",
                )
            }
        }
        // DBF 版本/头/记录长度（不修复：非 dBase III 或记录长度与字段之和不一致则拒绝）
        if (facts.dbfVersion != 0x03) {
            return reject(EditGeometryCode.NOT_COLLECTABLE, "DBF 版本非 dBase III（只读，块3不追加）")
        }
        if (facts.dbfHeaderLength != LayerFieldRules.headerLengthOf(sidecar.fields.size)) {
            return reject(EditGeometryCode.NOT_COLLECTABLE, "文件组不一致（DBF 头长度异常，块3不修复）")
        }
        if (facts.dbfRecordLength != LayerFieldRules.recordLengthOf(sidecar.fields)) {
            return reject(EditGeometryCode.NOT_COLLECTABLE, "文件组不一致（DBF 记录长度与字段不一致）")
        }
        // 记录一致性 + 无删除标记
        if (facts.shpRecordCount != facts.dbfRecordCount ||
            facts.shxRecordCount != facts.dbfRecordCount ||
            facts.hasDeletedRecord
        ) {
            return reject(
                EditGeometryCode.NOT_COLLECTABLE,
                "shp/shx/dbf 记录数不一致或含删除记录（块3不修复）",
            )
        }
        // 名称字段：存在且为文本
        val nameFieldDef = nameField?.let { n -> sidecar.fields.firstOrNull { it.dbfName == n } }
            ?: return reject(EditGeometryCode.NOT_COLLECTABLE, ShpImportRules.HINT_NO_NAME_FIELD)
        if (nameFieldDef.type != LayerFieldType.TEXT) {
            return reject(EditGeometryCode.NOT_COLLECTABLE, "名称字段不是文本类型（只读，块3不追加）")
        }
        return null
    }

    /**
     * 构造新记录字段值：仅名称字段有值（自动编号），其余字段 null（空值 → DBF 全空格）。
     *
     * @param existingNames 该层现有全部记录的原始名称值（可含空白/空值）
     */
    fun newRecordValues(
        fields: List<LayerFieldDef>,
        nameField: String?,
        existingNames: Collection<String?>,
    ): NewRecordResult {
        val field = nameField?.let { n -> fields.firstOrNull { it.dbfName == n } }
            ?: return NewRecordResult.Invalid(
                reject(EditGeometryCode.FIELD_INVALID, ShpImportRules.HINT_NO_NAME_FIELD)
            )
        if (field.type != LayerFieldType.TEXT) {
            return NewRecordResult.Invalid(
                reject(EditGeometryCode.FIELD_INVALID, "名称字段不是文本类型（只读，块3不追加）")
            )
        }
        val candidate = nextNameCandidate(existingNames, field)
            ?: return NewRecordResult.Invalid(
                reject(
                    EditGeometryCode.FIELD_INVALID,
                    "「${field.displayName.trim()}」自动编号超出列宽 ${field.length} 字节，无法生成唯一名称",
                )
            )
        val values = fields.map { f -> if (f.dbfName == field.dbfName) candidate else null }
        for (i in fields.indices) {
            LayerFieldRules.validateValue(fields[i], values[i])?.let { error ->
                return NewRecordResult.Invalid(reject(EditGeometryCode.FIELD_INVALID, error))
            }
        }
        return NewRecordResult.Ok(values, field.dbfName, candidate)
    }

    /**
     * 下一可用名称：`max(已有最大 F 号, 已有非空名称数) + 1` 起步，与已有名称碰撞（忽略大小写）
     * 或超列宽时递增；`F%04d` 放不下时退 `F%d`；无可用候选返回 null。
     */
    fun nextNameCandidate(existingNames: Collection<String?>, field: LayerFieldDef): String? {
        val existing = existingNames.mapNotNull { it?.trim()?.takeIf { s -> s.isNotEmpty() } }
        val occupied = existing.map { it.uppercase(Locale.ROOT) }.toHashSet()
        if (formatName(1, field.length) == null) return null
        val maxNumber = existing.mapNotNull { nameNumber(it) }.maxOrNull() ?: 0
        var number = maxOf(maxNumber, existing.size) + 1
        if (number < 1) number = 1
        var attempts = 0
        while (attempts < NAME_MAX_ATTEMPTS) {
            val name = formatName(number, field.length)
            if (name != null &&
                name.uppercase(Locale.ROOT) !in occupied &&
                LayerFieldRules.validateValue(field, name) == null
            ) {
                return name
            }
            number++
            attempts++
        }
        return null
    }

    private fun nameNumber(value: String): Int? {
        val m = NAME_PATTERN.matchEntire(value.trim()) ?: return null
        return m.groupValues[1].toIntOrNull()
    }

    /** 编号 → 候选名（按 UTF-8 字节 ≤ [maxBytes]）：优先 `F%04d`，放不下退 `F%d`，仍放不下 null。 */
    fun formatName(number: Int, maxBytes: Int): String? {
        val padded = NAME_PREFIX + number.toString().padStart(NAME_MIN_DIGITS, '0')
        if (LayerFieldRules.utf8ByteLength(padded) <= maxBytes) return padded
        val short = NAME_PREFIX + number
        if (LayerFieldRules.utf8ByteLength(short) <= maxBytes) return short
        return null
    }

    private fun reject(code: EditGeometryCode, message: String) = EditGeometry(code, message)
}
