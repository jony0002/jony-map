package com.example.xiaofucamera.data.parser.dbf

import com.example.xiaofucamera.data.parser.shp.ShpBytes
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * DBF 字段布局 + 取值口径的**唯一实现**（r57a G4：接线完成）。
 *
 * ## 这一层负责什么
 *
 * 「一个 DBF 的字段长什么样、某个字段的字节怎么变成字符串」全部在这里：
 * - **记录内偏移**（[DbfFieldMeta.offsetInRecord]）：首字节是删除标记，故从 1 起累加；
 * - **类型归类**（[DbfFieldMeta.kind]）与**图斑 ID 候选**（[idCandidates]）；
 * - **字段名解码**（[decodeFields]）：按编码降级链重解码，US_ASCII 旧名只作兜底；
 * - **编码降级链**（[chain]）：cpg 权威 / LDID 映射 / 导入期持久化编码三条来源统一在此裁决；
 * - **字段值解码**（[decode] / [decodeValue]）：空值语义（纯空格/NUL/0x1A）+ 严格解码
 *   （malformed 即抛 [DbfCharsetMismatchException]，由调用方换下一编码重来）；
 * - **记录数**（[recordCountOf]）：SHP 记录与 DBF 记录一一对应，要素数优先取这里。
 *
 * ## 为什么必须收成一处（G4 的动机）
 *
 * 接线前同一套规则写了两三份：`DbfReader.scanOnce` 自己累加字段偏移、
 * `DbfAttributeReader.fieldOffsets` 再累加一遍、`DbfUniqueStats.preview` 第三次，
 * 而字段名解码与 `decodeField` 在流扫/随机读里是**逐行复制**的两份。
 * 结果是改一处漏两处——最典型的是字段名乱码修复只改了流扫侧，
 * 属性页/唯一值预览仍按 US_ASCII 直读，同一份 DBF 在两条路径上字段名不一致。
 *
 * 现在两条读取路径只保留**各自的 I/O 策略**（顺序流扫 / 随机定位），
 * 字段、编码、类型、空值判定一律走本对象。新增一个字段类型（例如 FoxPro 的
 * `'T'` DateTime）只需要在本文件的 [kindOf] 里加一行，两条路径同时生效。
 *
 * ## 边界（不做什么）
 * - **不读记录区**：本对象只描述布局与解码单条记录，遍历仍由调用方负责
 *   （大文件策略：任何时刻内存里只有一条记录缓冲）；
 * - **不改 [DbfHeader]**：header 是二进制头的一一映射，本对象是它的**解释层**；
 * - **不做值类型转换**：数值/日期一律原样返回字符串（历史口径，UI 与归档目录名
 *   都按原串用），[DbfFieldMeta.kind] 目前只影响归类与 ID 候选。
 *
 * @property recordCount 有效记录数（含已删除标记的记录，与 [DbfHeader] 一致）
 * @property recordLength 单条记录字节数（含首字节删除标记）
 * @property fields 字段元数据，顺序 = DBF 原序（= 记录内物理顺序）
 * @property headerLength 头长度（跳过记录区用；0 = 未提供）
 */
data class DbfSchema(
    val recordCount: Int,
    val recordLength: Int,
    val fields: List<DbfFieldMeta>,
    val headerLength: Int = 0,
) {

    /** 按名取字段下标（大小写不敏感）；无则 -1。 */
    fun indexOf(name: String): Int =
        fields.indexOfFirst { it.name.equals(name, ignoreCase = true) }

    /**
     * 可作图斑 ID 的字段，**按推荐度排序**。
     *
     * 规则（与现场经验一致）：文本/数值、长度 1..64、字段名不像几何/面积等派生列。
     * 排序：短文本优先（编号类通常 ≤ 20 字符）→ 原序稳定。
     * 只是**候选**：是否唯一值要另扫（[DbfUniqueStats]），本层不做值统计。
     */
    fun idCandidates(): List<DbfFieldMeta> =
        fields.filter { it.isIdCandidate }
            .sortedWith(compareBy({ it.length > 20 }, { it.index }))

    /** 字段长度之和 + 删除标记，应与 [recordLength] 相等（不等 = 头部/描述符损坏）。 */
    fun declaredRecordLength(): Int = DELETE_FLAG_BYTES + fields.sumOf { it.length }

    /** 头部自洽性：声明记录长度不小于字段之和（某些生成器尾部补字节，允许更大）。 */
    fun isConsistent(): Boolean = recordLength >= declaredRecordLength()

    /**
     * 记录缓冲 → 字段值（**唯一取值实现**）。
     *
     * 流扫（[DbfReader]）与随机读（[DbfAttributeReader]）都调这里，所以切片口径
     * 只可能有一份：偏移来自 [DbfFieldMeta.offsetInRecord]，空值/严格解码在
     * [DbfFieldMeta.decodeValue]。
     *
     * @param record 长度必须 ≥ [recordLength] 的记录缓冲（首字节删除标记已被调用方判断）
     * @param targets 需要的字段下标；null = 全字段（返回数组与 [fields] 等长）
     * @throws DbfCharsetMismatchException 任一字段切片按 [charset] 严格解码失败
     */
    fun decode(
        record: ByteArray,
        charset: Charset,
        targets: IntArray? = null,
    ): Array<String?> {
        if (targets == null) {
            return Array(fields.size) { i -> fields[i].decodeValue(record, charset) }
        }
        require(targets.all { it in fields.indices }) { "字段下标越界" }
        return Array(targets.size) { k -> fields[targets[k]].decodeValue(record, charset) }
    }

    companion object {
        /** 记录首字节：删除标记（' ' 有效 / '*' 已删除）。 */
        const val DELETE_FLAG_BYTES = 1

        /** 空值判定字节：空格 / NUL / DOS 文件结束符（GDAL 同样当空）。 */
        private const val BLANK_SPACE = 0x20
        private const val BLANK_NUL = 0x00
        private const val BLANK_EOF = 0x1A

        /** 从已解析的头构建 schema（字段名须已按编码降级链解码，见 [decodeFields]）。 */
        fun of(header: DbfHeader, decodedFields: List<DbfField>? = null): DbfSchema {
            val src = decodedFields ?: header.fields
            var offset = DELETE_FLAG_BYTES
            val metas = src.mapIndexed { i, f ->
                val meta = DbfFieldMeta(
                    index = i,
                    name = f.name,
                    type = f.type,
                    length = f.length,
                    decimalCount = f.decimalCount,
                    offsetInRecord = offset,
                )
                offset += f.length
                meta
            }
            return DbfSchema(header.recordCount, header.recordLength, metas, header.headerLength)
        }

        /**
         * 读一个 .dbf 文件的 schema（字段清单/偏移/编码一次算清）。
         *
         * 这是 `ShapefileImporter` 与字段对话框的**唯一入口**——此前它们各自
         * `DbfReader.open(...).fields` / `DbfReader.open(...).fieldIndexByName(...)`，
         * 一个对话框要为「字段清单 + 字段下标」把同一个文件打开两三遍。
         *
         * @param cpgText 同名 .cpg 内容；null = 自动找同目录同名 .cpg
         */
        fun read(dbfFile: File, cpgText: String? = null): DbfSchema {
            val header = FileInputStream(dbfFile).use { raw ->
                DbfHeader.read(BufferedInputStream(raw, 64 * 1024))
            }
            val chain = chain(header.ldid, cpgText ?: siblingCpg(dbfFile))
            return of(header, decodeFields(header, chain))
        }

        /**
         * 编码降级链（**唯一实现**）。
         *
         * 三条来源的优先级与历史口径一致：
         * 1. [persistedEncoding]（导入期已解析并持久化）→ 直接采用，末位补字节透明兜底
         *    （批复「不要每次读都转」）；
         * 2. 否则按 cpg 声明 / LDID 走 [ShpEncodingDetector] 的降级链（末位永失败不了）。
         */
        fun chain(
            ldid: Int,
            cpgText: String?,
            persistedEncoding: String? = null,
        ): List<Charset> {
            val names = if (persistedEncoding != null &&
                runCatching { Charset.forName(persistedEncoding) }.isSuccess
            ) {
                listOf(persistedEncoding, ShpEncodingDetector.neverFailCharset())
            } else {
                ShpEncodingDetector.encodingChain(ShpEncodingDetector.detect(cpgText, ldid))
            }
            return names.distinct().map { Charset.forName(it) }
        }

        /**
         * 字段名按 [chain] 重解码（**唯一实现**）。
         *
         * v0.2.1 乱码修复：`DbfHeader` 里用 US_ASCII 硬解的 `name` 只是兜底，
         * GBK 中文字段名（如「地类名称」）必须按降级链重解码。
         */
        fun decodeFields(header: DbfHeader, chain: List<Charset>): List<DbfField> =
            header.fields.map { f ->
                val decoded = ShpEncodingDetector.decodeFieldNames(listOf(f.nameBytes), chain)
                    .firstOrNull()
                if (decoded != null && decoded.isNotBlank()) f.copy(name = decoded) else f
            }

        /**
         * 字段切片内最后一个「有意义」字节的**相对终点**（不含）；-1 = 全空白。
         *
         * 尾部空格/NUL/0x1A 在 DBF 里是填充，不是值的一部分（GDAL 同语义）。
         * 公开是因为唯一值预览要按原始字节哈希（不解码、不建 String），
         * 但「哪里算空」必须与取值同一口径，否则预览与精确统计会打架。
         */
        fun meaningfulEnd(bytes: ByteArray, offset: Int, length: Int): Int {
            var end = -1
            for (i in 0 until length) {
                val b = bytes[offset + i].toInt() and 0xFF
                if (b != BLANK_SPACE && b != BLANK_NUL && b != BLANK_EOF) end = i + 1
            }
            return end
        }

        /**
         * 单个字段切片 → 字符串（**唯一解码实现**）。
         *
         * 严格模式：任何 malformed/unmappable 都抛 [DbfCharsetMismatchException]，
         * 由调用方换降级链下一编码整文件重扫——等价于桌面端
         * `gpd.read_file(path, encoding=enc)` 逐编码重试。
         */
        fun decodeValue(
            bytes: ByteArray,
            offset: Int,
            length: Int,
            charset: Charset,
        ): String? {
            val end = meaningfulEnd(bytes, offset, length)
            if (end < 0) return null
            val payload = bytes.copyOfRange(offset, offset + end)
            val decoder = charset.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            return try {
                decoder.decode(ByteBuffer.wrap(payload)).toString()
            } catch (_: Exception) {
                throw DbfCharsetMismatchException()
            }
        }

        /**
         * 读 DBF 头里的记录数（LE u32 @4），拿不到/为 0 返回 null。
         *
         * 只读 32 字节：SHP 记录长度可变，文件长度推不出记录数（曾按
         * `(fileLen-100)/16` 估出 1919 万 → OOM）。这里刻意**不**要求完整头可解析，
         * 头损坏时返回 null 让调用方退回流式数记录。
         */
        fun recordCountOf(dbfFile: File): Int? = runCatching {
            val header = ByteArray(DbfHeader.FIXED_HEADER_SIZE)
            FileInputStream(dbfFile).use { check(it.read(header) == header.size) { "DBF 头不完整" } }
            ShpBytes.leInt(header, 4)
        }.getOrNull()?.takeIf { it > 0 }

        /** 同目录同名 .cpg 文本（null = 无文件/为空）。 */
        fun siblingCpg(dbfFile: File): String? =
            File(dbfFile.parentFile, dbfFile.nameWithoutExtension + ".cpg")
                .takeIf { it.exists() }
                ?.runCatching { readText().trim() }
                ?.getOrNull()
                ?.takeIf { it.isNotBlank() }
    }
}

/**
 * 字段切片按当前编码严格解码失败 → 调用方换降级链下一编码重来。
 *
 * 收成一处的原因：这是**控制流**（不是错误上报），两个读取器的 try/catch 必须
 * 捕同一个类型，否则一侧换编码、另一侧把乱码当成功。
 */
class DbfCharsetMismatchException : IOException("charset mismatch")

/** 字段类型归类（DBF 类型码的语义化；未知类型按 [OTHER] 保留，不丢字段）。 */
enum class FieldKind {
    TEXT,     // 'C' 字符
    NUMBER,   // 'N' 数值 / 'F' 浮点
    DATE,     // 'D' 日期 YYYYMMDD / 'T' 日期时间（FoxPro）
    LOGICAL,  // 'L' 逻辑 T/F
    MEMO,     // 'M' 备忘（正文在 .dbt，本 App 不读）
    OTHER,    // 其它/未知
}

/** 类型码 → 归类（**唯一映射点**：新增字段类型只改这里）。 */
private fun kindOf(type: Char): FieldKind = when (type.uppercaseChar()) {
    'C' -> FieldKind.TEXT
    'N', 'F' -> FieldKind.NUMBER
    'D', 'T' -> FieldKind.DATE
    'L' -> FieldKind.LOGICAL
    'M' -> FieldKind.MEMO
    else -> FieldKind.OTHER
}

/**
 * 单个字段的元数据。
 *
 * @property offsetInRecord 该字段值在记录缓冲里的起始下标（记录首字节是删除标记，故从 1 起）
 */
data class DbfFieldMeta(
    val index: Int,
    val name: String,
    val type: Char,
    val length: Int,
    val decimalCount: Int,
    val offsetInRecord: Int,
) {
    val kind: FieldKind
        get() = kindOf(type)

    /**
     * 能否作图斑 ID 候选：只收文本/数值、长度 1..64。
     *
     * 为什么排除日期/逻辑/备忘：日期会重复（同一天造多个图斑）、逻辑只有两个值、
     * 备忘正文不在 .dbf 里。长度 > 64 的字段基本是备注/坐标串，做目录名会爆。
     */
    val isIdCandidate: Boolean
        get() = (kind == FieldKind.TEXT || kind == FieldKind.NUMBER) && length in 1..64

    /**
     * 本字段在一条记录里的值（空值 → null）。
     *
     * 偏移与空值/严格解码口径都在 [DbfSchema]，这里只做「按字段切片」这一件事，
     * 保证任何调用方都拿不到第二套切片规则。
     */
    fun decodeValue(record: ByteArray, charset: Charset): String? =
        DbfSchema.decodeValue(record, offsetInRecord, length, charset)
}
