package com.example.xiaofucamera.data.parser.dbf

import java.io.BufferedInputStream
import java.io.InputStream
import java.nio.charset.Charset

/**
 * DBF 流式读取器——大文件策略：任何时刻内存中只有一个记录缓冲
 * （D:/data/test.dbf 为 1GB/186239 记录/211 字段，绝不能整文件读入）。
 *
 * 编码语义与桌面端对齐（见 [ShpEncodingDetector]）：按降级链依次整文件尝试，
 * 任一字段切片出现 malformed/unmappable 即切换下一编码从头再来——等价于
 * 桌面端 `gpd.read_file(path, encoding=enc)` 逐编码重试、全失败返回 None。
 * 末位 IBM437/ISO-8859-1 字节透明，实际总能成功。
 *
 * ## r57a G4：字段/编码/类型逻辑不再在本类
 *
 * 本类只剩**顺序 I/O 策略**（一次读满一条记录、已删记录跳过、提前终止）。
 * 记录内偏移、字段名解码、编码链、空值判定、严格解码全部在 [DbfSchema]——
 * 与随机读的 [DbfAttributeReader] 共用同一份，避免「一侧修了另一侧没修」。
 */
class DbfReader private constructor(
    val header: DbfHeader,
    private val streamFactory: () -> InputStream,
    cpgText: String?,
) {
    /** 编码降级链（cpg 权威 / LDID 映射，末位字节透明兜底）。 */
    val chain: List<Charset> = DbfSchema.chain(header.ldid, cpgText)

    /** 字段布局 + 取值口径（唯一来源；[fields] 是它的视图）。 */
    val schema: DbfSchema = DbfSchema.of(header, DbfSchema.decodeFields(header, chain))

    /**
     * 字段清单（v0.2.1 乱码修复）：字段名已按 [chain] 重解码
     * （[ShpEncodingDetector.decodeFieldNames]，US_ASCII 旧名仅兜底）。
     * 调用方一律读本属性，勿直用 [header.fields]。
     */
    val fields: List<DbfFieldMeta>
        get() = schema.fields

    /** 实际采用的编码（首次 scan 后确定；null = 尚未扫描）。 */
    var resolvedCharset: Charset? = null
        private set

    fun fieldIndexByName(name: String): Int = schema.indexOf(name)

    /**
     * 流式扫描记录。已删除记录（首字节 '*'）整体跳过，不进回调也不进序号。
     *
     * @param fieldIndexes 需要取值的字段下标；null = 全字段。
     * @param onRecord (ordinal 从 0 计的有效记录序号, 值数组) 返回 false 提前终止。
     * 空值（纯空格/NUL）返回 null；数值字段不做类型转换，原样字符串交调用方。
     * @throws java.io.IOException 读失败（流断/记录越界）
     * @throws IllegalStateException 全部编码尝试失败（理论不可达，末位字节透明）
     */
    fun scan(
        fieldIndexes: IntArray?,
        onRecord: (ordinal: Int, values: Array<String?>) -> Boolean,
    ) {
        var attempt = 0
        while (attempt < chain.size) {
            val charset = chain[attempt]
            try {
                scanOnce(charset, fieldIndexes, onRecord)
                resolvedCharset = charset
                return
            } catch (_: DbfCharsetMismatchException) {
                attempt++
            }
        }
        throw IllegalStateException("DBF 编码降级链全部失败：${chain.map { it.name() }}")
    }

    private fun scanOnce(
        charset: Charset,
        fieldIndexes: IntArray?,
        onRecord: (ordinal: Int, values: Array<String?>) -> Boolean,
    ) {
        streamFactory().use { raw ->
            val input = BufferedInputStream(raw, 64 * 1024)
            val reRead = DbfHeader.read(input)
            check(reRead.recordCount == this.header.recordCount && reRead.recordLength == this.header.recordLength) {
                "DBF 流与打开时的头不一致（同一文件被替换？）"
            }
            // 切片/空值/严格解码统一走 schema（偏移与 DbfAttributeReader 同源）
            val record = ByteArray(header.recordLength)
            var ordinal = 0
            for (r in 0 until header.recordCount) {
                if (!readFully(input, record)) return
                // 已删除记录（首字节 '*'）跳过：GDAL/geopandas 同样不返回已删记录
                if (record[0] == '*'.code.toByte()) continue
                val values = schema.decode(record, charset, fieldIndexes)
                if (!onRecord(ordinal, values)) return
                ordinal++
            }
        }
    }

    private fun readFully(input: InputStream, buffer: ByteArray): Boolean {
        var off = 0
        while (off < buffer.size) {
            val n = input.read(buffer, off, buffer.size - off)
            if (n < 0) return false // 记录区提前结束（损坏/截断），按 EOF 停止
            off += n
        }
        return true
    }

    companion object {
        /**
         * 打开 DBF。@param streamFactory 每次编码重试都会重新打开流；
         * @param cpgText 同名 .cpg 文件内容（null = 不存在；编码链随 LDID 走）。
         */
        fun open(streamFactory: () -> InputStream, cpgText: String? = null): DbfReader {
            // 块3（12-21）：读头流必须显式关闭——此前 streamFactory() 的流交给
            // DbfHeader.read 后无人 close，Windows 下句柄不释放会锁住文件，
            // 直接导致「追加后目录改名/删除失败」（d007 单测实证）。
            val header = streamFactory().use { DbfHeader.read(it) }
            return DbfReader(header, streamFactory, cpgText)
        }
    }
}
