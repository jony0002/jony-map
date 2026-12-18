package com.example.xiaofucamera.data.parser.dbf

import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * SHP 属性表编码探测——与桌面端 TongshanForest `data_helpers.detect_shp_encoding`
 * 及 `_shp_encoding_chain` 同语义对齐（对拍验收的基准语义）。
 *
 * 桌面端语义（tongshan_forest/modules/gis_viewer/data_helpers.py:51/184）：
 * 1. `detect`：同路径 .cpg sidecar 存在且非空 → (声明值, authoritative=true)；
 *    否则读 dbf 头 30 字节取 LDID 字节（offset 29）查映射表（表里无 GBK 码，
 *    0x4D 等常见中文盘值不在表内 → None）；
 * 2. `chain`：构建编码降级链——
 *    - cpg 权威：[declared, utf-8, gbk, cp437]
 *    - 非 cpg：  [utf-8, gbk, detected?, cp437]（LDID 映射排在 utf-8/gbk 之后，
 *      注释明言 "utf-8/gbk 更可靠"）
 *    - latin-1/latin1 别名归一为 ISO-8859-1；去重保序。
 * cp437 可解码任意字节，保证读取不崩溃；全失败由调用方处理为优雅错误。
 *
 * Java 侧差异说明：JVM 无 cp437（Android ICU 有 IBM437），取 IBM437，
 * 类加载失败时回退 ISO-8859-1（同为字节透明、永不失败，语义等价）。
 */
object ShpEncodingDetector {

    /** dbf 头 LDID 字节（offset 29）→ 编码。与桌面端 `_LDID_ENCODINGS` 逐项一致。 */
    private val LDID_ENCODINGS: Map<Int, String> = mapOf(
        0x01 to "IBM437",
        0x02 to "IBM850",
        0x03 to "windows-1252",
        0x57 to "windows-1252",
        0x64 to "IBM852",
        0x65 to "IBM866",
        0x66 to "IBM865",
        0x6A to "IBM737",
        0x6B to "IBM857",
        0x6C to "IBM860",
        0x6E to "IBM863",
        0x6F to "IBM864",
        0xC8 to "windows-1250",
        0xC9 to "windows-1251",
        0xCA to "windows-1254",
        0xCB to "windows-1253",
        0xCC to "windows-1257",
    )

    /**
     * v0.2.1 林场字段乱码批复追加：GB 系 LDID 集（GIS StackExchange 权威码表：
     * 0x4D=77「Chinese GBK (PRC)」、0x7A=122「PRC GBK」）。桌面端对照表刻意
     * 不收 GBK 码（utf-8/gbk 排序更可靠的注释），但国内数据 LDID=0x4D 高发，
     * 且 UTF-8 严格解码偶发「GBK 字节恰好合法 UTF-8」的误判——这两值命中时
     * GBK **排链首**（v0.2.1 批复 b 条：无 .cpg 且头标志指 GBK → 按 GBK 解码）。
     * 0x57（87）刻意不入集：部分 GIS 软件无论实际编码都写此值（Mapshaper 同
     * 语义跳过），维持桌面端 windows-1252 映射不变。
     */
    val LDID_GBK: Set<Int> = setOf(0x4D, 0x7A)

    /** 桌面端 `_READ_ENCODING_ALIASES`：latin-1/latin1 → ISO-8859-1（pyogrio 误名归一）。 */
    private val READ_ENCODING_ALIASES: Map<String, String> = mapOf(
        "latin-1" to "ISO-8859-1",
        "latin1" to "ISO-8859-1",
        // py 编码名 → JVM 标准名
        "utf-8" to "UTF-8", "utf8" to "UTF-8",
        "gbk" to "GBK", "gb2312" to "GBK", "cp936" to "GBK", "gb18030" to "GB18030",
        "cp437" to "IBM437",
        "ansi" to "GBK", // 中文 Windows 的 ANSI 即 GBK 系；桌面端该声明会读取失败落到后续，此处提前归一
    )

    data class Detected(val encoding: String?, val cpgAuthoritative: Boolean)

    /**
     * 对齐 `detect_shp_encoding`：cpg 优先（权威），否则 LDID 映射。
     * v0.2.1 追加：ldid ∈ [LDID_GBK] → 直接判 GBK（批复 b 条）。
     *
     * @param cpgText .cpg 文件文本（ascii 读取，null = 文件不存在）
     * @param ldid dbf 头 offset 29 的 LDID 字节值（null = 头不可得）
     */
    fun detect(cpgText: String?, ldid: Int?): Detected {
        if (!cpgText.isNullOrBlank()) {
            return Detected(cpgText.trim(), cpgAuthoritative = true)
        }
        if (ldid != null && ldid in LDID_GBK) {
            return Detected("GBK", cpgAuthoritative = false)
        }
        if (ldid != null) {
            val mapped = LDID_ENCODINGS[ldid]
            if (mapped != null) return Detected(mapped, cpgAuthoritative = false)
        }
        return Detected(null, cpgAuthoritative = false)
    }

    /**
     * 对齐 `_shp_encoding_chain`：构建降级链（去重保序）。
     * v0.2.1 批复 b 条：非 cpg 来源且判 GBK（LDID=0x4D/0x7A）→ GBK 排链首，
     * 压过 UTF-8（防「GBK 字节恰好合法 UTF-8」的误判；cpg 权威声明不变）。
     * @return JVM charset 名有序列表；末位保证为永不失败的字符透明编码。
     */
    fun encodingChain(detected: Detected): List<String> {
        val declared = detected.encoding?.lowercase()?.let { READ_ENCODING_ALIASES[it] ?: it }
        val base = when {
            detected.cpgAuthoritative && declared != null ->
                mutableListOf(declared, "UTF-8", "GBK", neverFailCharset())
            declared == "GBK" ->
                mutableListOf("GBK", "UTF-8", neverFailCharset())
            else ->
                mutableListOf<String>().apply {
                    add("UTF-8")
                    add("GBK")
                    if (declared != null) add(declared)
                    add(neverFailCharset())
                }
        }
        return base.distinct()
    }

    /**
     * 字节透明、永不失败的末位编码（JVM 无 cp437 → IBM437，类加载失败回退 ISO-8859-1）。
     *
     * r57a G4 起对外可见：[DbfSchema.chain] 在「导入期已持久化编码」时也要补这个末位，
     * 两处必须是同一个选择，不能各写一份。
     */
    internal fun neverFailCharset(): String =
        if (runCatching { Charset.forName("IBM437") }.isSuccess) "IBM437" else "ISO-8859-1"

    /**
     * v0.2.1 林场字段乱码修复：DBF 字段描述符里的字段名按降级链解码。
     * 旧实现 DbfHeader 用 US_ASCII 硬解 → GBK 中文字段名全部乱码（字段值
     * 走链不受影响，故「字段名乱、值正常」）。字段名 ≤11 字节且数量少，
     * 逐链尝试严格解码成本可忽略：首个能**全部**无错解码的 charset 胜出；
     * 全失败回退 ASCII 原名（旧行为，不崩）。
     */
    fun decodeFieldNames(rawNames: List<ByteArray>, chain: List<Charset>): List<String> {
        if (rawNames.isEmpty()) return emptyList()
        for (charset in chain) {
            try {
                val decoded = rawNames.map { raw ->
                    val end = raw.indexOf(0) // NUL 截断（字段名 NUL 填充）
                    val payload = if (end >= 0) raw.copyOf(end) else raw
                    val decoder = charset.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                    decoder.decode(java.nio.ByteBuffer.wrap(payload)).toString().trim()
                }
                return decoded // 严格解码全程无错，本链胜出
            } catch (_: java.nio.charset.CharacterCodingException) {
                // 任一字段名解码失败 → 换链下一编码（与字段值降级同语义）
            }
        }
        // 不可达：末位链是字节透明编码，永成功；防御性兜底
        return rawNames.map { String(it, Charsets.US_ASCII).substringBefore('\u0000').trim() }
    }
}
