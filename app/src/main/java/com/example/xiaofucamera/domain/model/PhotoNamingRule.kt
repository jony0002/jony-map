package com.example.xiaofucamera.domain.model

/**
 * 照片命名规则。
 * 还原自 jadx 反编译产物 PhotoNamingRule.java（枚举常量顺序、显示名与示例说明照抄，Companion.fromString 一并还原）。
 */
enum class PhotoNamingRule(val displayName: String, val description: String) {
    DATE_TIME("默认命名（日期时间）", "JonyMap_2024-01-01-12-30-45-123"),
    FOLDER_NUMBER("文件夹名-数字编号", "文件夹名-1, 文件夹名-2, 文件夹名-3..."),
    FOLDER_LETTER("文件夹名-字母编号", "文件夹名-A, 文件夹名-B, 文件夹名-C...");

    companion object {
        /**
         * 按枚举名反序列化；未匹配到时回退到 DATE_TIME（与原产物一致）。
         */
        fun fromString(value: String): PhotoNamingRule =
            entries.firstOrNull { it.name == value } ?: DATE_TIME
    }
}
