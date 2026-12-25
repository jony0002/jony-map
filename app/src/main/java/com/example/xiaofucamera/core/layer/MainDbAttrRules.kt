package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.core.MapCollectRules
import com.example.xiaofucamera.data.store.FeatureRow
import com.example.xiaofucamera.data.store.FieldDefRow
import com.example.xiaofucamera.data.store.LayerRow
import com.example.xiaofucamera.domain.model.MainDbAttrEditModel
import com.example.xiaofucamera.domain.model.MainDbAttrField
import java.math.BigDecimal

/**
 * 主库属性编辑规则（阶段 3 G1，纸面 §2.2）：**只调 [LayerFieldRules]**，不写第二份校验实现。
 *
 * - 类型/字典/日期/UTF-8 字节长度（超长拒绝不截断）一律复用 [LayerFieldRules.validateValue]；
 * - 本对象只补主库侧缺口：必填（`field_def.required`）判空、`field_def` → [LayerFieldDef] 映射、
 *   字段级只读原因（未知类型 / DICT 无选项 / 层只读）、回读比较用规范值 [canonical]。
 *
 * 不改 [LayerFieldRules] 本体（SHP/DBF 既有调用与单测零波及）。
 */
object MainDbAttrRules {

    /** 字段级只读原因文案（与纸面 §2.2 一致）。 */
    const val HINT_FIELD_TYPE_UNSUPPORTED = "字段类型不受支持（只读）"
    const val HINT_DICT_OPTIONS_MISSING = "字典选项缺失（只读）"
    const val HINT_LAYER_READONLY = "只读"

    /** 必填为空文案（可直接展示）。 */
    fun requiredMessage(field: LayerFieldDef): String =
        "「${field.displayName.trim()}」为必填，不能为空"

    /**
     * 主库 `field_def` 行 → [LayerFieldRules] 的字段模型。
     * 未知类型 → null（字段不可编，由 [fieldReadOnlyReason] 给原因）。
     */
    fun toLayerFieldDef(row: FieldDefRow, dictLabels: List<String>?): LayerFieldDef? {
        val type = LayerFieldType.fromName(row.type) ?: return null
        return LayerFieldDef(
            displayName = row.alias?.takeIf { it.isNotBlank() } ?: row.name,
            type = type,
            length = row.length ?: type.defaultLength,
            decimals = type.defaultDecimals,
            options = if (type == LayerFieldType.DICT) dictLabels.orEmpty() else emptyList(),
            system = false,
        )
    }

    /**
     * 单字段编辑校验：null = 通过；非 null = 可直接展示的文案。
     *
     * 口径（G1-01 甲 / G1-03 甲）：
     * 1) 空值判定 `raw.trim().isEmpty()`：必填 → 拒绝；非必填 → 通过（写 NULL）；
     * 2) 非空原样写（不静默 trim）→ 交给 [LayerFieldRules.validateValue]（原文案透传）。
     */
    fun validateEdit(field: LayerFieldDef, raw: String?, required: Boolean): String? {
        if (raw == null || raw.trim().isEmpty()) {
            return if (required) requiredMessage(field) else null
        }
        return LayerFieldRules.validateValue(field, raw)
    }

    /**
     * 字段级只读原因：null = 可编。
     *
     * @param layerEditable 层是否可编（`MapCollectRules.mainDbBlockReason(...) == null`）
     * @param layerReason 层只读原因（`mainDbBlockReason` 原文；null 时用「只读」兜底）
     * @param dictLabels 该字段字典条目 label（DICT 用；null/空 → 字典选项缺失不可编）
     */
    fun fieldReadOnlyReason(
        row: FieldDefRow,
        layerEditable: Boolean,
        layerReason: String?,
        dictLabels: List<String>? = null,
    ): String? {
        if (!layerEditable) return layerReason ?: HINT_LAYER_READONLY
        val type = LayerFieldType.fromName(row.type) ?: return HINT_FIELD_TYPE_UNSUPPORTED
        if (type == LayerFieldType.DICT && (row.dictId == null || dictLabels.isNullOrEmpty())) {
            return HINT_DICT_OPTIONS_MISSING
        }
        return null
    }

    /**
     * 输入归一（G1-01 甲）：`trim()` 后为空视为「清空」（写 NULL）；非空**原样返回**
     * （不静默改用户输入）。
     */
    fun normalizeInput(raw: String?): String? = raw?.takeIf { it.trim().isNotEmpty() }

    /**
     * 主库要素属性编辑模型（G1 读取模型单一来源；[loadMainDbAttrModel] 与单测共用）。
     *
     * @param layer 库内图层行
     * @param defs 该层 `field_def`（调用方按 `ord` 升序）
     * @param feature 当前要素行
     * @param rev `meta["rev:<layerId>"]`
     * @param dictProvider dictId → label 列表（按 ord；无条目返回空列表）
     */
    fun buildEditModel(
        layer: LayerRow,
        defs: List<FieldDefRow>,
        feature: FeatureRow,
        rev: Long,
        dictProvider: (Long) -> List<String>,
        /** 阶段 3 R1（Q-FD-08）：迁移半成品层（`import_offset_<lid>` 非空）不可编，blockReason 给提示。 */
        incomplete: Boolean = false,
    ): MainDbAttrEditModel {
        val baseBlock = MapCollectRules.mainDbBlockReason(layer.geomType, layer.srid)
        val block = baseBlock ?: if (incomplete) MapCollectRules.HINT_MAINDB_INCOMPLETE else null
        val layerEditable = block == null
        val fields = defs.map { row ->
            val type = LayerFieldType.fromName(row.type)
            val dictLabels: List<String>? = if (type == LayerFieldType.DICT) {
                row.dictId?.let { id -> dictProvider(id) }
            } else null
            val reason = fieldReadOnlyReason(row, layerEditable, block, dictLabels)
            MainDbAttrField(
                fieldId = row.fieldId,
                name = row.name,
                typeLabel = type?.label ?: row.type,
                value = feature.attrs[row.fieldId],
                required = row.required,
                options = if (type == LayerFieldType.DICT) dictLabels.orEmpty() else emptyList(),
                editable = layerEditable && reason == null,
                readOnlyReason = reason,
                fieldType = type?.name ?: row.type.uppercase(),
            )
        }
        val nameField = layer.nameField?.takeIf { it.isNotBlank() }
        val nameFieldId = nameField?.let { nf -> defs.firstOrNull { it.name == nf }?.fieldId }
        return MainDbAttrEditModel(
            layerName = layer.name,
            layerId = layer.layerId,
            jonyid = feature.jonyid,
            rev = rev,
            nameField = nameField,
            nameValue = nameFieldId?.let { feature.attrs[it] },
            editable = layerEditable,
            blockReason = block,
            fields = fields,
        )
    }

    /**
     * 回读比较用的规范值（写什么、读回来什么算一致）：
     * - TEXT / DICT / DATE / BOOLEAN：原样（空串归一为 null）；
     * - INTEGER：`"007"` ↔ `"7"`；
     * - DECIMAL：`"12.30"` ≡ `"12.3"`、`"12"` ≡ `"12.0"`（BigDecimal 去尾零后用普通计数法）。
     */
    fun canonical(field: LayerFieldDef, value: String?): String? {
        if (value.isNullOrEmpty()) return null
        return when (field.type) {
            LayerFieldType.INTEGER -> value.trim().toLongOrNull()?.toString() ?: value
            LayerFieldType.DECIMAL -> runCatching {
                BigDecimal(value.trim()).stripTrailingZeros().toPlainString()
            }.getOrDefault(value)
            else -> value
        }
    }
}
