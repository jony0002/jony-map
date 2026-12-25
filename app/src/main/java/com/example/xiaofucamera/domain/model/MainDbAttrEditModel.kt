package com.example.xiaofucamera.domain.model

/**
 * 主库属性编辑读取模型（阶段 3 G1，纸面 §2.5）——**内存态，不落盘**。
 *
 * 单一来源：主库层属性 tab 直接渲染本模型（JONYID 行 + 字段原值），
 * 避免「显示值」与「编辑值」两处不一致；非主库层仍走 `readVectorAttributes` 合成表不变。
 */
data class MainDbAttrField(
    val fieldId: Long,
    val name: String,
    /** 类型显示名（`LayerFieldType.label`；未知类型回退原始 type）。 */
    val typeLabel: String,
    val value: String?,
    val required: Boolean,
    /** DICT 非空（label 列表，按 ord）；其余 empty。 */
    val options: List<String>,
    val editable: Boolean,
    val readOnlyReason: String?,
    /** 原始字段类型（`TEXT`/`INTEGER`/`DECIMAL`/`DATE`/`DICT`/`BOOLEAN`，大写；对话框分支用）。 */
    val fieldType: String = "",
)

data class MainDbAttrEditModel(
    val layerName: String,
    val layerId: Long,
    val jonyid: Long,
    val rev: Long,
    val nameField: String?,
    val nameValue: String?,
    /** 层是否可编（只读/混合/Z·M/非 4490 → false）。 */
    val editable: Boolean,
    /** 层只读原因（`MapCollectRules.mainDbBlockReason` 原文；可编时 null）。 */
    val blockReason: String?,
    val fields: List<MainDbAttrField>,
)
