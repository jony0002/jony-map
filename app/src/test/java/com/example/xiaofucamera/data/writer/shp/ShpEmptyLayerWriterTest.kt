package com.example.xiaofucamera.data.writer.shp

import com.example.xiaofucamera.core.geo.PrjTransform
import com.example.xiaofucamera.core.layer.LayerCrs
import com.example.xiaofucamera.core.layer.LayerDraft
import com.example.xiaofucamera.core.layer.LayerFieldDef
import com.example.xiaofucamera.core.layer.LayerFieldRules
import com.example.xiaofucamera.core.layer.LayerFieldType
import com.example.xiaofucamera.core.layer.LayerFileNaming
import com.example.xiaofucamera.core.layer.LayerSidecar
import com.example.xiaofucamera.data.parser.ShpParser
import com.example.xiaofucamera.data.parser.dbf.DbfHeader
import com.example.xiaofucamera.data.parser.dbf.DbfSchema
import com.example.xiaofucamera.data.parser.dbf.ShpEncodingDetector
import com.example.xiaofucamera.data.parser.shp.ShapefileImporter
import com.example.xiaofucamera.domain.model.FeatureType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 最小空 SHP writer 单测 + 回读契约校验（块2a-1，W-01 ~ W-18）。 */
class ShpEmptyLayerWriterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val fixedNow = 1_766_000_000_000L

    private fun user(
        name: String,
        type: LayerFieldType = LayerFieldType.TEXT,
        length: Int = type.defaultLength,
        options: List<String> = emptyList(),
    ) = LayerFieldDef(
        displayName = name,
        dbfName = "",
        type = type,
        length = length,
        decimals = type.defaultDecimals,
        options = options,
    )

    private fun draft(
        name: String = "小班边界",
        type: FeatureType = FeatureType.POLYGON,
        users: List<LayerFieldDef> = emptyList(),
    ) = LayerDraft(name, type, LayerFieldRules.defaultFields() + users)

    private fun sampleDraft(type: FeatureType = FeatureType.POLYGON) = draft(
        name = "小班边界",
        type = type,
        users = listOf(
            user("小班号", LayerFieldType.TEXT, 50),
            user("面积", LayerFieldType.DECIMAL),
            user("调查日期", LayerFieldType.DATE),
            user("地类", LayerFieldType.DICT, 100, listOf("乔木林地", "灌木林地")),
            user("是否公益林", LayerFieldType.BOOLEAN),
        )
    )

    private fun dataRoot(): File = tmp.newFolder("JonyMap").let { File(it, "data") }

    private fun write(d: LayerDraft = sampleDraft(), root: File = dataRoot()) =
        ShpEmptyLayerWriter.write(d, root, fixedNow)

    @Test
    fun `W-01_02 SHP头100字节_三类型shapeType与文件大小`() {
        mapOf(FeatureType.POINT to 1, FeatureType.LINE to 3, FeatureType.POLYGON to 5).forEach { (type, shape) ->
            val root = tmp.newFolder("root_${type.name}")
            val written = write(sampleDraft(type), root)
            val shp = written.files.first { it.extension == "shp" }
            assertEquals(100L, shp.length())
            val bytes = shp.readBytes()
            val be = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
            assertEquals(9994, be.getInt(0))
            assertEquals(50, be.getInt(24))
            val le = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            assertEquals(1000, le.getInt(28))
            assertEquals(shape, le.getInt(32))
            for (off in 36 until 100 step 8) {
                assertEquals(0.0, le.getDouble(off), 0.0)
            }
        }
    }

    @Test
    fun `W-03 SHX头100字节_与SHP同shapeType`() {
        val written = write(sampleDraft(FeatureType.LINE))
        val shx = written.files.first { it.extension == "shx" }
        assertEquals(100L, shx.length())
        val bytes = shx.readBytes()
        assertEquals(9994, ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).getInt(0))
        assertEquals(50, ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).getInt(24))
        assertEquals(1000, ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(28))
        assertEquals(3, ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(32))
    }

    @Test
    fun `W-04_05_06 DBF头_字段描述符_终止符_EOF_大小`() {
        val written = write()
        val dbf = written.files.first { it.extension == "dbf" }
        val fields = written.sidecar.fields
        assertEquals(6, fields.size)
        val headerLength = 32 + 32 * fields.size + 1
        val recordLength = 1 + fields.sumOf { it.length }
        assertEquals((headerLength + 1).toLong(), dbf.length())

        val header = FileInputStream(dbf).use { DbfHeader.read(it) }
        assertEquals(0x03, header.version)
        assertEquals(0, header.recordCount)
        assertEquals(headerLength, header.headerLength)
        assertEquals(recordLength, header.recordLength)
        assertEquals(0, header.ldid)
        assertEquals(fields.size, header.fields.size)
        header.fields.zip(fields).forEach { (actual, expected) ->
            assertEquals(expected.dbfName, actual.name)
            assertEquals(expected.type.dbfType, actual.type)
            assertEquals(expected.length, actual.length)
            assertEquals(expected.decimals, actual.decimalCount)
        }

        val bytes = dbf.readBytes()
        // 字段名 11 字节 NUL 填充
        val firstDesc = 32
        assertEquals("NAME", String(bytes, firstDesc, 11, Charsets.US_ASCII).trimEnd('\u0000'))
        assertEquals(0x0D.toByte(), bytes[headerLength - 1])
        assertEquals(0x1A.toByte(), bytes[bytes.size - 1])
        assertEquals(0, bytes[29].toInt())
    }

    @Test
    fun `W-07 列名NAME与F001起_ASCII不超过10字节`() {
        val written = write()
        assertEquals(listOf("NAME", "F001", "F002", "F003", "F004", "F005"), written.sidecar.fields.map { it.dbfName })
        written.sidecar.fields.forEach {
            assertTrue(it.dbfName.length <= 10)
            assertTrue(it.dbfName.all { c -> c.code in 0x21..0x7E })
        }
        assertEquals(listOf("名称", "小班号", "面积", "调查日期", "地类", "是否公益林"), written.sidecar.fields.map { it.displayName })
    }

    @Test
    fun `W-08 prj为CGCS2000_WKT_PrjTransform直通`() {
        val written = write()
        val prj = written.files.first { it.extension == "prj" }
        assertEquals(LayerCrs.ESRI_WKT, prj.readText(Charsets.UTF_8))
        val transformer = PrjTransform.create(prj.readText())
        assertTrue(transformer.isPassthrough)
    }

    @Test
    fun `W-09 cpg为UTF-8无BOM_编码探测cpg权威`() {
        val written = write()
        val cpg = written.files.first { it.extension == "cpg" }
        assertEquals(5L, cpg.length())
        assertEquals("UTF-8", cpg.readText(Charsets.US_ASCII))
        val detected = ShpEncodingDetector.detect(cpg.readText().trim(), 0)
        assertTrue(detected.cpgAuthoritative)
        assertEquals("UTF-8", detected.encoding)
        assertEquals("UTF-8", ShpEncodingDetector.encodingChain(detected).first())
    }

    @Test
    fun `W-10_11_12_13 回读全链路_六文件齐_probe与schema一致`() {
        val written = write()
        assertEquals(6, written.files.size)
        assertEquals(6, written.dir.listFiles()!!.size)
        val shp = written.files.first { it.extension == "shp" }
        val probe = ShapefileImporter.probe(shp)
        assertEquals(0, probe.featureCount)
        assertEquals(5, probe.shapeType)
        assertEquals("UTF-8", probe.cpgEncoding)
        assertNotNull(probe.prjWkt)
        assertEquals(ShapefileImporter.CrsUnits.DEGREE, probe.crsUnits)
        val schema = probe.dbfSchema!!
        assertEquals(0, schema.recordCount)
        assertEquals(1 + written.sidecar.fields.sumOf { it.length }, schema.recordLength)
        assertEquals(written.sidecar.fields.size, schema.fields.size)
        schema.fields.zip(written.sidecar.fields).forEach { (a, b) ->
            assertEquals(b.dbfName, a.name)
            assertEquals(b.type.dbfType, a.type)
            assertEquals(b.length, a.length)
            assertEquals(b.decimals, a.decimalCount)
        }
        // ShpParser 读空 SHP 返回空列表不抛
        val parsed = shp.inputStream().use { ShpParser.parse(it, shp.name) }
        assertTrue(parsed.isEmpty())
        // DbfSchema.read 直接读
        val dbfSchema = DbfSchema.read(written.files.first { it.extension == "dbf" })
        assertEquals(0, dbfSchema.recordCount)
        assertEquals(1 + written.sidecar.fields.sumOf { it.length }, dbfSchema.recordLength)
        assertEquals(written.sidecar.fields.map { it.dbfName }, dbfSchema.fields.map { it.name })
    }

    @Test
    fun `W-14 点线面三类型各写一遍均通过回读`() {
        listOf(FeatureType.POINT to 1, FeatureType.LINE to 3, FeatureType.POLYGON to 5).forEach { (type, shape) ->
            val root = tmp.newFolder("types_${type.name}")
            val written = write(sampleDraft(type), root)
            val probe = ShapefileImporter.probe(written.files.first { it.extension == "shp" })
            assertEquals(shape, probe.shapeType)
            assertEquals(0, probe.featureCount)
            assertEquals(type, LayerSidecar.decode(File(written.dir, "${written.baseName}.jony.json").readText()).geometryType)
        }
    }

    @Test
    fun `W-15 写入中途失败_清理临时目录不留半成品`() {
        val root = dataRoot()
        var count = 0
        val error = runCatching {
            ShpEmptyLayerWriter.writeWith(sampleDraft(), root, fixedNow) { file, bytes ->
                count++
                if (count == 3) throw java.io.IOException("模拟磁盘满")
                file.writeBytes(bytes)
            }
        }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error is java.io.IOException)
        // 没有 .tmp-* 残留，也没有目标目录
        val leftovers = root.listFiles()?.toList().orEmpty()
        assertTrue("残留：$leftovers", leftovers.isEmpty())
    }

    @Test
    fun `W-15b 草稿非法_不落任何文件`() {
        val root = dataRoot()
        val error = runCatching {
            write(draft(name = " "), root)
        }.exceptionOrNull()
        assertNotNull(error)
        assertTrue(error is IllegalArgumentException)
        assertTrue(root.listFiles()?.isEmpty() ?: true)
    }

    @Test
    fun `W-16 同名层写第二遍_目录_2不覆盖首层`() {
        val root = dataRoot()
        val first = write(draft(name = "小班", users = emptyList()), root)
        val second = write(draft(name = "小班", users = listOf(user("编号"))), root)
        assertEquals("小班", first.baseName)
        assertEquals("小班_2", second.baseName)
        assertFalse(first.dir == second.dir)
        val firstSidecar = LayerSidecar.decode(File(first.dir, "小班.jony.json").readText())
        assertEquals(1, firstSidecar.fields.size)
        val secondSidecar = LayerSidecar.decode(File(second.dir, "小班_2.jony.json").readText())
        assertEquals(2, secondSidecar.fields.size)
        // 首层文件未被覆盖
        assertEquals(first.sidecar.fields, firstSidecar.fields)
    }

    @Test
    fun `W-18 新建流程只产生六件_无GeoJSON无db`() {
        val written = write()
        val names = written.dir.listFiles()!!.map { it.name }.sorted()
        assertEquals(
            listOf(
                "小班边界.cpg", "小班边界.dbf", "小班边界.jony.json",
                "小班边界.prj", "小班边界.shp", "小班边界.shx",
            ).sorted(),
            names,
        )
        assertFalse(names.any { it.endsWith(".geojson") || it.endsWith(".db") || it.endsWith(".sqlite") })
        assertFalse(written.dir.listFiles()!!.any { it.isDirectory })
    }

    @Test
    fun `W-17 sidecar写入内容与磁盘文件一致`() {
        val written = write()
        val sidecarFile = File(written.dir, LayerFileNaming.sidecarName(written.baseName))
        val decoded = LayerSidecar.decode(sidecarFile.readText(Charsets.UTF_8))
        assertEquals("小班边界", decoded.name)
        assertEquals(FeatureType.POLYGON, decoded.geometryType)
        assertEquals("EPSG:4490", decoded.crs)
        assertEquals("UTF-8", decoded.dbfEncoding)
        assertEquals(LayerFileNaming.groupFileNames("小班边界"), decoded.files)
        assertEquals(written.sidecar.fields, decoded.fields)
        assertTrue(decoded.createdAt.isNotBlank())
        assertEquals(decoded.createdAt, decoded.updatedAt)
        assertTrue(Regex("^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(Z|[+-]\\d{2}:\\d{2})$").matches(decoded.createdAt))
    }
}
