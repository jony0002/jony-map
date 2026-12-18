package com.example.xiaofucamera.data.parser.dbf

import java.io.ByteArrayInputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.charset.Charset

/**
 * DBF 随机属性读取器（v0.2 R2 属性页）。
 *
 * 硬约束：**不缓存全表**——1GB dbf（186,239 记录 × 211 字段）教训。
 * 内存中只持头部元数据（字段描述符 + 记录长度，211 字段 ≈ 数 KB），
 * 属性值按「记录定位 + 偏移现场读」单条获取：
 * - 有效记录序号（与 shp 要素序号一致，已删记录不占序号）优先按
 *   `headerLength + ordinal × recordLength` 直读（无删除标记的常态 O(1)）；
 * - 直读位是删除标记（'*'）时回退顺序扫（跳过已删记录计数），正确性优先。
 *
 * ## r57a G4：字段/编码/类型逻辑不再在本类
 *
 * 本类只剩**随机 I/O 策略**（seek + 单条读 + 错位回退顺序扫）。字段偏移、
 * 字段名解码、编码链、空值判定、严格解码全部在 [DbfSchema]，与流扫的
 * [DbfReader] 同一份——这是「同一份 DBF 在导入路径与属性页逐字段一致」的前提。
 *
 * 编码输入也统一：未持久化编码时按**同名 .cpg**（若存在）→ LDID 判链，
 * 与导入期 `ShapefileImporter.probe` 读 .cpg 的口径一致（此前这里只按 LDID，
 * 有 .cpg 的图层在属性页会与导入期解出不同的字段名）。
 */
class DbfAttributeReader private constructor(
    private val header: DbfHeader,
    private val dbfFile: File,
    /** 导入期一次性解析并持久化的编码（null = 未持久化，走降级链现场判）。 */
    persistedEncoding: String? = null,
) {
    /**
     * 编码降级链（v0.2.1 乱码修复）：导入期已持久化编码 → 直接采用
     * （一次解析全周期复用，批复「不要每次读都转」），末位补字节透明兜底；
     * 未持久化（旧图层/无 dbf 编码）→ cpg 声明 / LDID 现场判。
     */
    private val chain: List<Charset> = DbfSchema.chain(
        header.ldid,
        DbfSchema.siblingCpg(dbfFile),
        persistedEncoding,
    )

    /** 字段布局 + 取值口径（唯一来源；[fields] 是它的视图）。 */
    val schema: DbfSchema = DbfSchema.of(header, DbfSchema.decodeFields(header, chain))

    /**
     * 字段清单（v0.2.1 乱码修复）：字段名按 [chain] 重解码——
     * 旧实现 US_ASCII 硬解，GBK 中文字段名（如「地类名称」）必乱码。
     */
    val fields: List<DbfFieldMeta>
        get() = schema.fields

    /** 字段名 → 下标（大小写不敏感；-1 = 无）。 */
    fun fieldIndexByName(name: String): Int = schema.indexOf(name)

    /**
     * 读一条有效记录的全部字段值（DBF 原序，与 [fields] 等长）。
     * @param ordinal 有效记录序号（0 起，已删记录不占序号）
     * @param expectField 期望校验的字段下标（-1 = 不校验）
     * @param expectValue 该字段的期望值（调用方来自导入期逐要素取值的 raw 值，
     *   已 trim）。文件存在删除标记时「物理位 ≠ 有效序号」，快路径直读会
     *   错位——校验不匹配即回退顺序扫（正确性优先）。
     * 纯空格/NUL 字段返回 null。
     * @throws IllegalArgumentException 序号为负
     * @throws IllegalStateException 记录区提前结束 / 编码链全失败
     */
    fun readRecord(
        ordinal: Int,
        expectField: Int = -1,
        expectValue: String? = null,
    ): Array<String?> {
        require(ordinal >= 0) { "记录序号不能为负：$ordinal" }
        var attempt = 0
        while (attempt < chain.size) {
            val charset = chain[attempt]
            try {
                return readRecordOnce(ordinal, charset, expectField, expectValue)
            } catch (_: DbfCharsetMismatchException) {
                attempt++
            }
        }
        throw IllegalStateException("DBF 编码降级链全部失败：${chain.map { it.name() }}")
    }

    private fun readRecordOnce(
        ordinal: Int,
        charset: Charset,
        expectField: Int,
        expectValue: String?,
    ): Array<String?> {
        RandomAccessFile(dbfFile, "r").use { raf ->
            val fastPos = header.headerLength.toLong() + ordinal.toLong() * header.recordLength
            if (fastPos + header.recordLength <= raf.length()) {
                raf.seek(fastPos)
                val record = ByteArray(header.recordLength)
                raf.readFully(record)
                if (record[0] != DELETED.toByte()) {
                    val decoded = schema.decode(record, charset)
                    if (expectField < 0 ||
                        decoded.getOrNull(expectField)?.trim() == expectValue
                    ) {
                        return decoded
                    }
                    // 校验不匹配：物理位错位（存在已删记录），顺序扫兜底
                }
            }
            return readSequential(ordinal, charset)
        }
    }

    private fun readSequential(ordinal: Int, charset: Charset): Array<String?> {
        RandomAccessFile(dbfFile, "r").use { raf ->
            raf.seek(header.headerLength.toLong())
            val record = ByteArray(header.recordLength)
            var valid = 0
            while (valid <= ordinal) {
                if (raf.read(record) < header.recordLength) {
                    throw IllegalStateException("DBF 记录区提前结束（目标序号 $ordinal）")
                }
                if (record[0] == DELETED.toByte()) continue
                if (valid == ordinal) return schema.decode(record, charset)
                valid++
            }
            throw IllegalStateException("DBF 记录定位失败（序号 $ordinal）")
        }
    }

    companion object {
        private const val DELETED = 0x2A // '*'

        /**
         * 打开（dbf 头只读一次；之后每次 [readRecord] 一次 seek+read）。
         * @param persistedEncoding 导入期持久化的 DBF 编码（null = 现场按 cpg/LDID 降级链判）
         */
        fun open(dbfFile: File, persistedEncoding: String? = null): DbfAttributeReader {
            val header = RandomAccessFile(dbfFile, "r").use { raf ->
                val head = ByteArray(0x10000)
                val n = raf.read(head)
                DbfHeader.read(ByteArrayInputStream(head, 0, n))
            }
            return DbfAttributeReader(header, dbfFile, persistedEncoding)
        }
    }
}
