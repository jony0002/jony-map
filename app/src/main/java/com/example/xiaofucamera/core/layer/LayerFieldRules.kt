package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.domain.model.FeatureType
import java.util.Calendar
import java.util.Locale

/**
 * 图层字段/草稿/记录规则（块2a-1，R3 拍板 3 / R4 拍板 B、C 与补条）。
 *
 * 口径：
 * - 系统字段「名称」固定文本、不可删/改类型/改名；保留名 `名称 / id / fid / geometry`
 *   （英文大小写不敏感）用户不可用；
 * - 用户字段 DBF 列名按顺序 `F001…`（`F999` 后 `G001…`），显示名只进 sidecar；
 * - TEXT/DICT 默认 `C(254)`、可配 `1..254`；值按 **UTF-8 字节**校验，超长**拒绝**、
 *   不静默截断；校验 DBF 总记录长度与字段数；
 * - 日期严格 `yyyy-MM-dd`；字典层内静态选项；值必须在选项内；
 * - 记录布局：删除标记 `0x20`/`0x2A`，C 左对齐空格补、N 右对齐空格补、D `YYYYMMDD`、L `T/F/?`。
 */
object LayerFieldRules {

    const val SYSTEM_FIELD_NAME = "名称"
    const val SYSTEM_DBF_NAME = "NAME"
    const val MAX_DISPLAY_NAME_CHARS = 64
    const val MAX_FIELDS = 255
    const val MAX_RECORD_LENGTH = 65535
    const val MAX_HEADER_LENGTH = 65535
    const val MAX_OPTIONS = 50
    const val MAX_OPTION_CHARS = 64

    const val DELETE_FLAG_ACTIVE = 0x20
    const val DELETE_FLAG_DELETED = 0x2A

    private const val ILLEGAL_NAME_CHARS = "\\/:*?\"<>|"

    /** 保留名（去空白后比较；英文大小写不敏感）。 */
    val RESERVED_NAMES: List<String> = listOf("名称", "id", "fid", "geometry")

    /** 默认字段表：仅系统字段「名称」（TEXT，默认 254）。 */
    fun defaultFields(): List<LayerFieldDef> = listOf(
        LayerFieldDef(
            displayName = SYSTEM_FIELD_NAME,
            dbfName = SYSTEM_DBF_NAME,
            type = LayerFieldType.TEXT,
            length = LayerFieldType.DEFAULT_TEXT_LENGTH,
            decimals = 0,
            system = true,
        )
    )

    // ---- 名称校验 ----

    /** 图层显示名校验：null = 通过。 */
    fun validateLayerName(raw: String): String? {
        val name = raw.trim()
        if (name.isEmpty()) return "请输入图层名称"
        if (name.length > MAX_DISPLAY_NAME_CHARS) return "图层名称不能超过${MAX_DISPLAY_NAME_CHARS}个字符"
        if (name.any { it.code < 0x20 || it.code == 0x7F }) return "图层名称不能包含控制字符"
        return null
    }

    /** 字段显示名校验：null = 通过。 */
    fun validateDisplayName(raw: String): String? {
        val name = raw.trim()
        if (name.isEmpty()) return "字段名不能为空"
        if (name.length > MAX_DISPLAY_NAME_CHARS) return "字段名不能超过${MAX_DISPLAY_NAME_CHARS}个字符"
        if (name.any { it in ILLEGAL_NAME_CHARS || it.code < 0x20 || it.code == 0x7F }) {
            return "字段名不能包含 \\ / : * ? \" < > | 或控制字符"
        }
        if (RESERVED_NAMES.any { it.equals(name, ignoreCase = true) }) {
            return "「$name」为保留字段名，不可使用"
        }
        return null
    }

    // ---- 字段定义校验 ----

    /** 用户字段 DBF 列名（index 从 1 起）：F001..F999 → G001..G999 → …（全 ASCII ≤10 字节）。 */
    fun userDbfName(index: Int): String {
        require(index >= 1) { "字段序号从 1 起" }
        val block = (index - 1) / 999
        val within = (index - 1) % 999 + 1
        val letter = ('F' + block)
        require(letter <= 'Z') { "字段数量超出 DBF 列名容量" }
        return "$letter" + within.toString().padStart(3, '0')
    }

    /** 按顺序分配 dbfName：系统字段 `NAME`，用户字段 `F001…`（不重复、全 ASCII ≤10 字节）。 */
    fun assignDbfNames(fields: List<LayerFieldDef>): List<LayerFieldDef> {
        var userIndex = 0
        return fields.map { f ->
            if (f.system) {
                f.copy(dbfName = SYSTEM_DBF_NAME)
            } else {
                userIndex++
                f.copy(dbfName = userDbfName(userIndex))
            }
        }
    }

    /** 单字段校验（不含与其它字段的重复检查）：null = 通过。 */
    fun validateField(field: LayerFieldDef): String? {
        val nameError = if (field.system) {
            if (field.displayName.trim() != SYSTEM_FIELD_NAME) "系统字段只能是「$SYSTEM_FIELD_NAME」"
            else if (field.type != LayerFieldType.TEXT) "系统字段「$SYSTEM_FIELD_NAME」固定为文本类型"
            else null
        } else {
            validateDisplayName(field.displayName)
        }
        if (nameError != null) return nameError

        val lengthError = when {
            field.type.lengthConfigurable ->
                if (field.length !in LayerFieldType.MIN_TEXT_LENGTH..LayerFieldType.MAX_TEXT_LENGTH) {
                    "「${field.displayName.trim()}」长度须在 ${LayerFieldType.MIN_TEXT_LENGTH}..${LayerFieldType.MAX_TEXT_LENGTH} 字节之间"
                } else null
            field.length != field.type.defaultLength ->
                "「${field.displayName.trim()}」长度固定为 ${field.type.defaultLength}"
            else -> null
        }
        if (lengthError != null) return lengthError

        if (field.decimals != field.type.defaultDecimals) {
            return "「${field.displayName.trim()}」小数位固定为 ${field.type.defaultDecimals}"
        }

        val optionsError = validateOptions(field)
        if (optionsError != null) return optionsError
        return null
    }

    /** 字典选项校验：仅 DICT 允许有选项，DICT 必须有非空去重选项。 */
    fun validateOptions(field: LayerFieldDef): String? {
        if (!field.type.supportsOptions) {
            return if (field.options.isNotEmpty()) "只有字典字段可设置选项" else null
        }
        val trimmed = field.options.map { it.trim() }
        if (trimmed.isEmpty()) return "字典字段「${field.displayName.trim()}」至少需要一个选项"
        if (trimmed.size > MAX_OPTIONS) return "字典选项不能超过${MAX_OPTIONS}项"
        if (trimmed.any { it.isEmpty() }) return "字典选项不能为空"
        if (trimmed.any { it.length > MAX_OPTION_CHARS }) return "字典选项不能超过${MAX_OPTION_CHARS}个字符"
        if (trimmed.distinct().size != trimmed.size) return "字典选项不能重复"
        return null
    }

    /** 字段表整体校验（要求已分配 dbfName 或由调用方先 assignDbfNames）：null = 通过。 */
    fun validateFields(fields: List<LayerFieldDef>): String? {
        if (fields.isEmpty()) return "字段表不能为空（至少包含系统字段「$SYSTEM_FIELD_NAME」）"
        if (fields.size > MAX_FIELDS) return "字段数量不能超过${MAX_FIELDS}个"
        val first = fields.first()
        if (!first.system || first.displayName.trim() != SYSTEM_FIELD_NAME) {
            return "首个字段必须是系统字段「$SYSTEM_FIELD_NAME」"
        }
        val systemCount = fields.count { it.system }
        if (systemCount != 1) return "只能有一个系统字段「$SYSTEM_FIELD_NAME」"

        val seenDisplay = HashSet<String>()
        val seenDbf = HashSet<String>()
        for (field in fields) {
            val error = validateField(field)
            if (error != null) return error
            val displayKey = field.displayName.trim().lowercase(Locale.ROOT)
            if (!seenDisplay.add(displayKey)) return "字段名「${field.displayName.trim()}」重复"
            val dbf = field.dbfName
            if (dbf.isBlank() || dbf.length > 10 || dbf.any { it.code !in 0x21..0x7E }) {
                return "字段「${field.displayName.trim()}」的 DBF 列名不合法（须为 ≤10 字节 ASCII）"
            }
            if (!seenDbf.add(dbf.uppercase(Locale.ROOT))) return "DBF 列名「$dbf」重复"
        }
        val recordLength = recordLengthOf(fields)
        if (recordLength > MAX_RECORD_LENGTH) {
            return "DBF 记录长度 $recordLength 超过上限 $MAX_RECORD_LENGTH"
        }
        val headerLength = headerLengthOf(fields.size)
        if (headerLength > MAX_HEADER_LENGTH) {
            return "DBF 头长度 $headerLength 超过上限 $MAX_HEADER_LENGTH"
        }
        return null
    }

    /**
     * 导入层字段表校验（块2a-3，`origin=IMPORTED`）：null = 通过。
     *
     * 与新建层 [validateFields] 的差异：允许**无系统字段**、允许原 DBF 列名（非 `F001`）、
     * 允许源长度/小数位；仍校验：显示名非空唯一、DBF 列名非空唯一（≤10 字符）、
     * 字段数 ≤255、记录/头长度上限。⛔ 不改写 DBF 结构，只做校验。
     */
    fun validateImportedFields(fields: List<LayerFieldDef>): String? {
        if (fields.isEmpty()) return "字段表不能为空"
        if (fields.size > MAX_FIELDS) return "字段数量不能超过${MAX_FIELDS}个"
        val seenDisplay = HashSet<String>()
        val seenDbf = HashSet<String>()
        for (field in fields) {
            val name = field.displayName.trim()
            if (name.isEmpty()) return "字段名不能为空"
            if (name.length > MAX_DISPLAY_NAME_CHARS) return "字段名不能超过${MAX_DISPLAY_NAME_CHARS}个字符"
            if (name.any { it.code < 0x20 || it.code == 0x7F }) return "字段名不能包含控制字符"
            val displayKey = name.lowercase(Locale.ROOT)
            if (!seenDisplay.add(displayKey)) return "字段名「$name」重复"
            val dbf = field.dbfName
            if (dbf.isBlank() || dbf.length > 10 || dbf.any { it.code < 0x20 || it.code == 0x7F }) {
                return "字段「$name」的 DBF 列名不合法（须为 ≤10 字节非控制字符）"
            }
            if (!seenDbf.add(dbf.uppercase(Locale.ROOT))) return "DBF 列名「$dbf」重复"
            if (field.length !in 1..255) return "字段「$name」长度须在 1..255 之间"
            if (field.decimals !in 0..15 || field.decimals > field.length) {
                return "字段「$name」小数位不合法"
            }
            if (field.options.isNotEmpty()) return "字段「$name」为导入原字段，不支持字典选项"
        }
        val recordLength = recordLengthOf(fields)
        if (recordLength > MAX_RECORD_LENGTH) {
            return "DBF 记录长度 $recordLength 超过上限 $MAX_RECORD_LENGTH"
        }
        val headerLength = headerLengthOf(fields.size)
        if (headerLength > MAX_HEADER_LENGTH) {
            return "DBF 头长度 $headerLength 超过上限 $MAX_HEADER_LENGTH"
        }
        return null
    }

    /** DBF 头长度 = 32 + 32×字段数 + 1（终止符 0x0D）。 */
    fun headerLengthOf(fieldCount: Int): Int = 32 + 32 * fieldCount + 1

    /** DBF 记录长度 = 1（删除标记）+ Σ字段长度。 */
    fun recordLengthOf(fields: List<LayerFieldDef>): Int = 1 + fields.sumOf { it.length }

    // ---- 草稿校验/归一 ----

    /**
     * 新建草稿校验并归一：分配 dbfName、校验名称/类型/字段表。
     * @throws IllegalArgumentException 校验失败（message 可直接展示）
     */
    fun prepareDraft(draft: LayerDraft): LayerDraft {
        validateLayerName(draft.name)?.let { throw IllegalArgumentException(it) }
        if (draft.geometryType != FeatureType.POINT &&
            draft.geometryType != FeatureType.LINE &&
            draft.geometryType != FeatureType.POLYGON
        ) {
            throw IllegalArgumentException("请选择图层几何类型（点 / 线 / 面）")
        }
        val cleaned = draft.fields.map { f ->
            f.copy(
                displayName = f.displayName.trim(),
                options = if (f.type.supportsOptions) f.options.map { it.trim() } else emptyList(),
            )
        }
        val normalized = assignDbfNames(cleaned)
        validateFields(normalized)?.let { throw IllegalArgumentException(it) }
        return draft.copy(name = draft.name.trim(), fields = normalized)
    }

    // ---- 值校验 ----

    /** UTF-8 字节长度。 */
    fun utf8ByteLength(value: String): Int = value.toByteArray(Charsets.UTF_8).size

    /**
     * 显式按字符边界截断 UTF-8 前缀（**仅供显式确认场景**；写入校验一律用
     * [validateValue] 拒绝超长，⛔ 不静默截断）。
     */
    fun truncateUtf8AtCharBoundary(value: String, maxBytes: Int): String {
        if (maxBytes <= 0) return ""
        if (utf8ByteLength(value) <= maxBytes) return value
        val sb = StringBuilder()
        var used = 0
        var i = 0
        while (i < value.length) {
            val cp = value.codePointAt(i)
            val charCount = Character.charCount(cp)
            val bytes = String(Character.toChars(cp)).toByteArray(Charsets.UTF_8).size
            if (used + bytes > maxBytes) break
            sb.appendCodePoint(cp)
            used += bytes
            i += charCount
        }
        return sb.toString()
    }

    /** 字段值校验：null/空串视为空值（允许）；超长/格式错返回错误文案。 */
    fun validateValue(field: LayerFieldDef, value: String?): String? {
        if (value.isNullOrEmpty()) return null
        val label = field.displayName.trim()
        return when (field.type) {
            LayerFieldType.TEXT -> {
                val bytes = utf8ByteLength(value)
                if (bytes > field.length) {
                    "「$label」文本超过 ${field.length} 字节（当前 $bytes 字节），不自动截断"
                } else null
            }
            LayerFieldType.DICT -> {
                val bytes = utf8ByteLength(value)
                when {
                    bytes > field.length ->
                        "「$label」文本超过 ${field.length} 字节（当前 $bytes 字节），不自动截断"
                    value !in field.options ->
                        "「$label」的值「$value」不在字典选项中"
                    else -> null
                }
            }
            LayerFieldType.INTEGER -> {
                val pattern = Regex("^-?\\d+$")
                when {
                    !pattern.matches(value) -> "「$label」须为整数"
                    value.length > field.length -> "「$label」整数位数超过 ${field.length} 位"
                    value.toLongOrNull() == null -> "「$label」整数超出范围"
                    else -> null
                }
            }
            LayerFieldType.DECIMAL -> {
                val pattern = Regex("^-?\\d+(\\.\\d+)?$")
                when {
                    !pattern.matches(value) -> "「$label」须为小数"
                    value.substringAfter('.', "").length > field.decimals ->
                        "「$label」小数位超过 ${field.decimals} 位"
                    value.length > field.length -> "「$label」数值长度超过 ${field.length} 位"
                    else -> null
                }
            }
            LayerFieldType.DATE -> {
                if (!isValidIsoDate(value)) "「$label」日期须为 yyyy-MM-dd 且真实存在" else null
            }
            LayerFieldType.BOOLEAN -> {
                if (value != "T" && value != "F" && value != "true" && value != "false") {
                    "「$label」布尔值须为 T / F"
                } else null
            }
        }
    }

    /** 严格 `yyyy-MM-dd` 且为真实日期（拒 2026-02-30、2026/01/01、2026-1-1）。 */
    fun isValidIsoDate(value: String): Boolean {
        if (!Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(value)) return false
        val y = value.substring(0, 4).toIntOrNull() ?: return false
        val m = value.substring(5, 7).toIntOrNull() ?: return false
        val d = value.substring(8, 10).toIntOrNull() ?: return false
        if (m !in 1..12 || d !in 1..31) return false
        val cal = Calendar.getInstance(Locale.ROOT)
        cal.isLenient = false
        return runCatching {
            cal.clear()
            cal.set(y, m - 1, d)
            cal.get(Calendar.YEAR) == y && cal.get(Calendar.MONTH) == m - 1 && cal.get(Calendar.DAY_OF_MONTH) == d
        }.getOrDefault(false)
    }

    // ---- 记录布局（块3 写记录用；2a-1 只定规则并单测） ----

    /**
     * 单条 DBF 记录编码（不含删除标记以外的行结束符）。
     *
     * - `C`：左对齐、右侧补 `0x20`；UTF-8 字节数超长 → 抛 [IllegalArgumentException]（不截断）
     * - `N`：右对齐、左侧补 `0x20`；`D`：`YYYYMMDD`（空值 8 空格）；`L`：`T`/`F`/`?`
     * - 空值：C/N/D 全空格，L 为 `?`
     *
     * @param values 与 [fields] 等长；null/空串 = 空值
     * @param deleted true = 删除标记 `0x2A`，否则 `0x20`
     */
    fun encodeRecord(
        fields: List<LayerFieldDef>,
        values: List<String?>,
        deleted: Boolean = false,
    ): ByteArray {
        require(values.size == fields.size) { "值数量与字段数不一致" }
        val record = ByteArray(recordLengthOf(fields))
        record[0] = (if (deleted) DELETE_FLAG_DELETED else DELETE_FLAG_ACTIVE).toByte()
        var offset = 1
        for (i in fields.indices) {
            val field = fields[i]
            val raw = values[i]?.takeIf { it.isNotEmpty() }
            validateValue(field, raw)?.let { throw IllegalArgumentException(it) }
            val length = field.length
            when (field.type) {
                LayerFieldType.TEXT, LayerFieldType.DICT -> {
                    val bytes = (raw ?: "").toByteArray(Charsets.UTF_8)
                    bytes.copyInto(record, offset)
                    for (p in offset + bytes.size until offset + length) record[p] = 0x20
                }
                LayerFieldType.INTEGER, LayerFieldType.DECIMAL -> {
                    val text = raw ?: ""
                    val start = offset + length - text.length
                    for (p in offset until start) record[p] = 0x20
                    text.toByteArray(Charsets.US_ASCII).copyInto(record, start)
                }
                LayerFieldType.DATE -> {
                    val text = raw?.replace("-", "") ?: " ".repeat(length)
                    text.toByteArray(Charsets.US_ASCII).copyInto(record, offset)
                }
                LayerFieldType.BOOLEAN -> {
                    record[offset] = when (raw) {
                        "T", "true" -> 'T'.code.toByte()
                        "F", "false" -> 'F'.code.toByte()
                        else -> '?'.code.toByte()
                    }
                }
            }
            offset += length
        }
        return record
    }

    // ---- 变更纪律 ----

    /** 系统字段不可删。 */
    fun canDeleteField(field: LayerFieldDef): Boolean = !field.system

    /** 系统字段不可改名。 */
    fun canRenameField(field: LayerFieldDef): Boolean = !field.system

    /** 有要素禁改字段类型（空层可改；系统字段恒不可改）。 */
    fun canChangeFieldType(field: LayerFieldDef, featureCount: Int): Boolean =
        !field.system && featureCount == 0
}
