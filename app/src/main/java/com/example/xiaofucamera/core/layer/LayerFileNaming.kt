package com.example.xiaofucamera.core.layer

import java.io.File

/**
 * 图层目录/文件命名规则（块2a-1，R4 拍板 A）。
 *
 * 口径：
 * - 目录名 = sanitized 图层名 + 唯一后缀（`_2`、`_3`…），**创建后固定**；
 * - 改名只改 sidecar 显示名（`name`），不迁移目录、不改文件名；
 * - 非法字符 `\ / : * ? " < > |` 与控制字符 → `_`；首尾空白与点号裁剪；
 * - 空名兜底 `layer`；Windows 保留名（CON/PRN/AUX/NUL/COM1-9/LPT1-9）后缀 `_`；
 * - 目录内固定五件套 `<base>.shp/.shx/.dbf/.prj/.cpg` + sidecar `<base>.jony.json`。
 */
object LayerFileNaming {

    const val FALLBACK_BASE = "layer"
    const val MAX_BASE_CHARS = 80
    const val SIDECAR_SUFFIX = ".jony.json"
    const val TEMP_DIR_PREFIX = ".tmp-"

    /** 五件套扩展名（顺序固定 = sidecar `files` 顺序）。 */
    val GROUP_EXTENSIONS: List<String> = listOf("shp", "shx", "dbf", "prj", "cpg")

    private const val ILLEGAL_CHARS = "\\/:*?\"<>|"
    private val RESERVED_WINDOWS_NAMES: Set<String> = buildSet {
        addAll(listOf("CON", "PRN", "AUX", "NUL"))
        for (i in 1..9) {
            add("COM$i")
            add("LPT$i")
        }
    }

    /** 图层显示名 → 安全目录基名（保留中文）。 */
    fun sanitize(raw: String): String {
        val trimmed = raw.trim().trim('.', ' ')
        val sb = StringBuilder(trimmed.length)
        for (ch in trimmed) {
            sb.append(
                when {
                    ch in ILLEGAL_CHARS -> '_'
                    ch.code < 0x20 || ch.code == 0x7F -> '_'
                    else -> ch
                }
            )
        }
        var base = sb.toString().trim().trim('.', ' ')
        if (base.length > MAX_BASE_CHARS) {
            base = base.take(MAX_BASE_CHARS).trimEnd(' ', '.')
        }
        if (base.isEmpty()) base = FALLBACK_BASE
        if (base.uppercase() in RESERVED_WINDOWS_NAMES) base = "${base}_"
        return base
    }

    /** 在 [dataRoot] 下取第一个未占用的目录名：base → base_2 → base_3 … */
    fun uniqueDirName(dataRoot: File, base: String): String {
        if (!File(dataRoot, base).exists()) return base
        var i = 2
        while (true) {
            val candidate = "${base}_$i"
            if (!File(dataRoot, candidate).exists()) return candidate
            i++
        }
    }

    fun fileName(base: String, ext: String): String = "$base.$ext"

    fun sidecarName(base: String): String = "$base$SIDECAR_SUFFIX"

    /** 组内五件套文件名（顺序 = shp/shx/dbf/prj/cpg）。 */
    fun groupFileNames(base: String): List<String> = GROUP_EXTENSIONS.map { fileName(base, it) }

    /** 组内全部文件名（五件套 + sidecar）。 */
    fun allFileNames(base: String): List<String> = groupFileNames(base) + sidecarName(base)
}
