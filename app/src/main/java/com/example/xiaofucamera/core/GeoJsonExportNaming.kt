package com.example.xiaofucamera.core

/**
 * 块1（R2 拍板 1）：GeoJSON 导出文件名规则。
 *
 * 背景：旧实现用 SAF `CreateDocument("application/json")` + 建议名 `<图层名>.geojson`，
 * 模拟器实测系统（DocumentsUI）把扩展名追加成 `<图层名>.geojson.json`。
 *
 * 规则：
 * - MIME 改为 `application/geo+json`（RFC 7946 注册类型），建议名恒为 `<安全图层名>.geojson`；
 * - 若系统仍追加 `.json`，保存后按 [dedupedName] 把显示名改回 `<图层名>.geojson`；
 * - 本对象只做**纯字符串规则**（可单测），不触碰 ContentResolver。
 */
object GeoJsonExportNaming {

    /** RFC 7946 GeoJSON 媒体类型。 */
    const val MIME_TYPE: String = "application/geo+json"

    /** 导出文件扩展名（含点）。 */
    const val EXTENSION: String = ".geojson"

    /** 兜底名（图层名为空/全是非法字符时使用）。 */
    const val FALLBACK_NAME: String = "layer"

    private val ILLEGAL_CHARS = Regex("""[\\/:*?"<>|\u0000-\u001F]""")

    /**
     * 建议文件名：清洗非法字符 → 去已有 `.geojson` / `.json` 后缀 → 补 `.geojson`。
     * 例：`test1` → `test1.geojson`；`a/b` → `a_b.geojson`；`x.geojson` → `x.geojson`；` ` → `layer.geojson`。
     */
    fun suggestedName(layerName: String): String {
        var core = ILLEGAL_CHARS.replace(layerName.trim(), "_").trim('.', ' ')
        // 循环剥离已有后缀：x.geojson.json → x.geojson → x（避免叠成 x.geojson.geojson）
        while (true) {
            core = when {
                core.endsWith(EXTENSION, ignoreCase = true) -> core.dropLast(EXTENSION.length)
                core.endsWith(".json", ignoreCase = true) -> core.dropLast(".json".length)
                else -> break
            }.trim('.', ' ')
        }
        if (core.isBlank() || core.all { it == '_' }) core = FALLBACK_NAME
        return core + EXTENSION
    }

    /**
     * 系统是否在建议名后追加了 `.json`（`<name>.geojson` → `<name>.geojson.json`）。
     */
    fun isDuplicateJsonSuffix(actualName: String, requestedName: String): Boolean =
        actualName.equals(requestedName + ".json", ignoreCase = true)

    /**
     * 把被系统追加的 `.json` 去掉：`<name>.geojson.json` → `<name>.geojson`；其余原样返回。
     */
    fun dedupedName(actualName: String): String =
        if (actualName.endsWith(EXTENSION + ".json", ignoreCase = true)) {
            actualName.dropLast(".json".length).dropLast(EXTENSION.length) + EXTENSION
        } else {
            actualName
        }
}
