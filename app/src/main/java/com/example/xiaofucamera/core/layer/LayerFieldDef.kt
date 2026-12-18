package com.example.xiaofucamera.core.layer

import kotlinx.serialization.Serializable

/**
 * 图层字段定义（块2a-1）。
 *
 * - [displayName]：界面/属性显示名（中文、长名均可），只存 sidecar 与记录值；
 * - [dbfName]：DBF 字段名（ASCII ≤10 字节，系统字段 `NAME`，用户字段 `F001…`）；
 * - [length]/[decimals]：DBF 字段长度/小数位（按字节校验，超长拒绝不静默截断）；
 * - [options]：字典静态选项（仅 DICT 有值，存 sidecar）；
 * - [system]：系统字段「名称」恒 true（不可删/改类型/改名）。
 */
@Serializable
data class LayerFieldDef(
    val displayName: String,
    val dbfName: String = "",
    val type: LayerFieldType,
    val length: Int = type.defaultLength,
    val decimals: Int = type.defaultDecimals,
    val options: List<String> = emptyList(),
    val system: Boolean = false,
) {
    /** 是否按 UTF-8 字节长度约束（C 类字段）。 */
    val lengthInBytes: Boolean get() = type == LayerFieldType.TEXT || type == LayerFieldType.DICT
}
