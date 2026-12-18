package com.example.xiaofucamera.data.parser.dbf

import com.example.xiaofucamera.data.parser.shp.ShapefileImporter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.charset.Charset

/**
 * r57a G4 验收：**同一份 DBF 在三条消费路径上逐字段一致**。
 *
 * 三条路径分别是：
 * 1. 导入路径 `ShapefileImporter.build`（图斑 ID / 归档目录名的来源，流扫）；
 * 2. 属性页路径 `DbfAttributeReader`（随机定位 + 单条读）；
 * 3. 唯一值预览 `DbfUniqueStats.preview`（按原始字节哈希，不建 String）。
 *
 * 接线前这三处各自算字段偏移、各自解码字段名、各自判空：改一处漏两处，
 * 典型症状是「导入期字段名正常、属性页/字段对话框乱码」或「ID 值差一位」。
 * 本用例把三处钉在同一份 [DbfSchema] 上：任何一处再长出私有逻辑，
 * 这里就会分裂。
 *
 * 特意构造的坑：
 * - 字段名与字段值都是 **GBK**（US_ASCII 直读必乱码，必须走编码降级链）；
 * - 中间夹一条**已删除记录**（'*'），有效序号与物理位错位——属性页快路径会读错行；
 * - 数值字段带**前导空格**（DBF 右对齐），只有尾部填充该被裁掉。
 */
class DbfTwoPathConsistencyTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val gbk: Charset = Charset.forName("GBK")

    /** 写 [count] 个方形面（每格 100×100，坐标即经纬度，无 prj）。 */
    private fun writeShp(file: File, count: Int): File {
        DataOutputStream(FileOutputStream(file)).use { out ->
            val contentLen = 48 + 16 * 5
            val header = ByteArray(100)
            writeBeInt(header, 0, 9994)
            writeBeInt(header, 24, (100 + count * (8 + contentLen)) / 2)
            writeLeInt(header, 32, 5)
            out.write(header)
            for (i in 0 until count) {
                val x0 = i * 100.0
                val pts = listOf(
                    x0 to 0.0, x0 + 100 to 0.0, x0 + 100 to 100.0, x0 to 100.0, x0 to 0.0
                )
                val c = ByteArray(contentLen)
                writeLeInt(c, 0, 5)
                writeLeDouble(c, 4, x0); writeLeDouble(c, 12, 0.0)
                writeLeDouble(c, 20, x0 + 100); writeLeDouble(c, 28, 100.0)
                writeLeInt(c, 36, 1); writeLeInt(c, 40, 5); writeLeInt(c, 44, 0)
                pts.forEachIndexed { p, (x, y) ->
                    writeLeDouble(c, 48 + p * 16, x)
                    writeLeDouble(c, 48 + p * 16 + 8, y)
                }
                val rh = ByteArray(8)
                writeBeInt(rh, 0, i + 1)
                writeBeInt(rh, 4, contentLen / 2)
                out.write(rh); out.write(c)
            }
        }
        return file
    }

    /**
     * 写 dBase III DBF：字段名/字段值一律按 [gbk] 落盘，LDID=0x4D（简体中文）。
     * @param rows 每条记录 = (是否已删除, 各字段值；null = 全空白)
     */
    private fun writeDbf(
        file: File,
        fields: List<Triple<String, Char, Int>>,
        rows: List<Pair<Boolean, List<String?>>>,
    ): File {
        val headerLength = 32 + 32 * fields.size + 1
        val recordLength = 1 + fields.sumOf { it.third }
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x03, 0x63, 0x0C, 0x1F))
        fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
        fun le32(v: Int) = byteArrayOf(
            v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()
        )
        out.write(le32(rows.size)); out.write(le16(headerLength)); out.write(le16(recordLength))
        repeat(16) { out.write(0) }   // 12-27 保留
        out.write(0)                  // 28 事务一致性标志
        out.write(0x4D)               // 29 LDID = 简体中文（GBK 排链首）
        repeat(2) { out.write(0) }    // 30-31 保留
        fields.forEach { (name, type, len) ->
            val nameBytes = name.toByteArray(gbk)
            require(nameBytes.size <= 11) { "字段名超 11 字节：$name" }
            out.write(nameBytes.copyOf(11)) // NUL 填充
            out.write(type.code); repeat(4) { out.write(0) }
            out.write(len); out.write(0); repeat(14) { out.write(0) }
        }
        out.write(0x0D)
        rows.forEach { (deleted, values) ->
            out.write(if (deleted) 0x2A else 0x20)
            values.forEachIndexed { i, v ->
                val len = fields[i].third
                val buf = ByteArray(len) { 0x20 }
                if (v != null) {
                    val b = v.toByteArray(gbk)
                    require(b.size <= len) { "值超字段宽：$v" }
                    b.copyInto(buf)
                }
                out.write(buf)
            }
        }
        out.write(0x1A)
        file.writeBytes(out.toByteArray())
        return file
    }

    private val fields = listOf(
        Triple("图斑号", 'C', 8),
        Triple("地类名称", 'C', 12),
        Triple("面积", 'N', 10),
    )

    private val rows = listOf(
        false to listOf<String?>("A001", "乔木林地", "  12.5"),
        true to listOf<String?>("DEL", "已删除", "0"),   // 已删记录：不占有效序号
        false to listOf<String?>("A002", "油茶", "3.75"),
    )

    @Test
    fun `同一份DBF_导入路径与属性路径逐字段一致`() {
        val shp = writeShp(tmp.newFile("t.shp"), count = 2)
        val dbf = writeDbf(tmp.newFile("t.dbf"), fields, rows)

        // ---- ① 字段清单：名称（GBK 中文）、类型、长度、记录内偏移、归类必须完全同源 ----
        val attr = DbfAttributeReader.open(dbf)
        val stream = DbfReader.open({ FileInputStream(dbf) })
        assertEquals(listOf("图斑号", "地类名称", "面积"), attr.fields.map { it.name })
        assertEquals("两条路径字段清单必须逐字段一致", attr.fields, stream.fields)
        assertEquals("布局（含偏移/头长/记录数）必须一致", attr.schema, stream.schema)

        // ---- ② 取值：流扫 vs 随机读，逐记录逐字段 ----
        val streamed = ArrayList<Array<String?>>()
        stream.scan(null) { _, v -> streamed += v.copyOf(); true }
        assertEquals("已删记录不占序号", 2, streamed.size)
        assertEquals(listOf("A001", "A002"), streamed.map { it[0] })
        assertEquals(listOf("乔木林地", "油茶"), streamed.map { it[1] })
        assertEquals("数值字段只裁尾部填充，前导空格保留", "  12.5", streamed[0][2])
        for (i in streamed.indices) {
            // 带期望值校验：文件有已删记录时物理位 ≠ 有效序号，快路径错位必须回退顺序扫
            val byAttr = attr.readRecord(i, expectField = 0, expectValue = streamed[i][0])
            assertArrayEquals("第 $i 条记录逐字段不一致", streamed[i], byAttr)
        }

        // ---- ③ 导入路径（归档/点选用）与属性页是同一个值 ----
        val layer = ShapefileImporter.build(shp, "图斑号")
        assertEquals("导入期 ID 必须与属性页一致", listOf("A001", "A002"),
            layer.selectableIndices.map { layer.spotIds[it] })
        for (i in streamed.indices) {
            val byAttr = attr.readRecord(i, expectField = 0, expectValue = layer.rawSpotIds[i])[0]?.trim()
            assertEquals("第 $i 条记录导入期 rawSpotId 与属性页不一致", layer.rawSpotIds[i], byAttr)
        }
    }

    @Test
    fun `唯一值预览的字段名与字段清单同源`() {
        val dbf = writeDbf(tmp.newFile("u.dbf"), fields, rows)
        val preview = DbfUniqueStats.preview(dbf)
        // 预览按字段名作键，字段对话框按 DbfAttributeReader.fields 取名查值——
        // 两边名不一致（旧实现预览用 US_ASCII 乱码名）就会「每行都显示 0」
        assertEquals(setOf("图斑号", "地类名称", "面积"), preview.keys)
        assertEquals(2, preview["图斑号"])   // A001 / A002（已删记录不参与）
        assertEquals(2, preview["地类名称"])
    }

    /**
     * G4 的「只改一处」实证：`'T'`（FoxPro 日期时间）是接线前**未归类**的类型码。
     *
     * 归到 [FieldKind.DATE] 只改了 `DbfSchema.kt` 的 `kindOf` 一行，两条读取路径
     * 同时看到 DATE——因为它们都不持有类型判断，只持有一个 [DbfSchema]。
     * 若哪天有人把类型映射抄回读取器，本用例会在其中一侧变红。
     */
    @Test
    fun `新增类型T_两条路径同时归为DATE`() {
        val dbf = writeDbf(
            tmp.newFile("t_date.dbf"),
            fields = listOf(Triple("RQ", 'T', 8), Triple("NAME", 'C', 8)),
            rows = listOf(false to listOf<String?>("20231205", "abc")),
        )
        val schema = DbfSchema.read(dbf)
        assertEquals(FieldKind.DATE, schema.fields[0].kind)

        val stream = DbfReader.open({ FileInputStream(dbf) })
        val attr = DbfAttributeReader.open(dbf)
        assertEquals("流扫路径必须同时生效", FieldKind.DATE, stream.schema.fields[0].kind)
        assertEquals("随机读路径必须同时生效", FieldKind.DATE, attr.schema.fields[0].kind)
        assertEquals(schema.fields, stream.schema.fields)
        assertEquals(schema.fields, attr.schema.fields)
        // 归类不改取值口径：值仍原样返回
        var streamed: String? = null
        stream.scan(intArrayOf(0)) { _, x -> streamed = x[0]; false }
        assertEquals("20231205", streamed)
        assertEquals("20231205", attr.readRecord(0)[0])
    }

    // ---- 小端/大端写入（与既有 shp 测试同一写法） ----

    private fun writeLeInt(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v shr 8) and 0xFF).toByte()
        b[off + 2] = ((v shr 16) and 0xFF).toByte()
        b[off + 3] = ((v shr 24) and 0xFF).toByte()
    }

    private fun writeBeInt(b: ByteArray, off: Int, v: Int) {
        b[off] = ((v shr 24) and 0xFF).toByte()
        b[off + 1] = ((v shr 16) and 0xFF).toByte()
        b[off + 2] = ((v shr 8) and 0xFF).toByte()
        b[off + 3] = (v and 0xFF).toByte()
    }

    private fun writeLeDouble(b: ByteArray, off: Int, v: Double) {
        val bits = java.lang.Double.doubleToLongBits(v)
        for (i in 0 until 8) b[off + i] = (bits shr (8 * i)).toByte()
    }
}
