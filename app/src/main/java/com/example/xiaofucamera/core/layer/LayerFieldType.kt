package com.example.xiaofucamera.core.layer

/**
 * 图层字段类型（块2a-1，R3 拍板 3 / R4 补条 C）。
 *
 * 六类：文本 / 整数 / 小数 / 日期 / 字典 五类为必选，布尔为可选（模型/DBF 支持，
 * 新建对话框默认不出现在类型选择器里）。
 *
 * DBF 映射（唯一来源，writer 与校验都读这里）：
 * - TEXT   → C，默认 254，可配 1..254
 * - INTEGER→ N(10,0)
 * - DECIMAL→ N(19,6)
 * - DATE   → D(8,0)
 * - DICT   → C，默认 254，可配 1..254（选项存 sidecar）
 * - BOOLEAN→ L(1,0)
 */
enum class LayerFieldType(
    val label: String,
    val dbfType: Char,
    val defaultLength: Int,
    val defaultDecimals: Int,
    val lengthConfigurable: Boolean,
    val supportsOptions: Boolean = false,
) {
    TEXT("文本", 'C', 254, 0, true),
    INTEGER("整数", 'N', 10, 0, false),
    DECIMAL("小数", 'N', 19, 6, false),
    DATE("日期", 'D', 8, 0, false),
    DICT("字典", 'C', 254, 0, true, supportsOptions = true),
    BOOLEAN("布尔", 'L', 1, 0, false);

    companion object {
        const val MIN_TEXT_LENGTH = 1
        const val MAX_TEXT_LENGTH = 254
        const val DEFAULT_TEXT_LENGTH = 254

        /** 新建对话框默认展示的类型（布尔可选，不进选择器）。 */
        val pickerValues: List<LayerFieldType> = listOf(TEXT, INTEGER, DECIMAL, DATE, DICT)

        fun fromName(name: String): LayerFieldType? =
            entries.firstOrNull { it.name.equals(name, ignoreCase = true) }
    }
}
