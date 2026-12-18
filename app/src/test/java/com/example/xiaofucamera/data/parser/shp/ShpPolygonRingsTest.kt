package com.example.xiaofucamera.data.parser.shp

import com.example.xiaofucamera.data.parser.ShpParser
import com.example.xiaofucamera.domain.model.FeatureType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * SHP 面记录的多环口径（r57a 决策点 2，用户已批：**洞丢弃 + 计数**）。
 *
 * 收敛前两侧都是"取第一个环"：遇到"洞在前"或"多外环"的导出，会把洞当成整个地块
 * （面积偏小、洞里也命中），而且静默发生——日志里查不到。KML 侧早就是"丢弃 + 计数"，
 * 这组用例把 SHP 侧钉到同一口径上。
 *
 * 已知道取舍（与 KML 一致，不做洞的 PIP 扣除）：洞被丢弃后，**洞内点位仍判为命中该图斑**。
 * 这里显式断言它，避免以后有人把它当 bug 修成"另一种洞语义"而破坏与 KML 的一致性。
 */
class ShpPolygonRingsTest {

    @get:Rule
    val tmp = TemporaryFolder()

    // ---- 构造 ----

    /** 外环（顺时针，Y 向上有向面积为负）：200m 见方。 */
    private val outerCw = listOf(
        114.000 to 30.000,
        114.000 to 30.002,
        114.002 to 30.002,
        114.002 to 30.000,
        114.000 to 30.000,
    )

    /** 洞（逆时针）：外环中间 100m 见方。 */
    private val holeCcw = listOf(
        114.0005 to 30.0005,
        114.0015 to 30.0005,
        114.0015 to 30.0015,
        114.0005 to 30.0015,
        114.0005 to 30.0005,
    )

    private fun polygonContent(rings: List<List<Pair<Double, Double>>>): ByteArray {
        val numParts = rings.size
        val numPoints = rings.sumOf { it.size }
        val size = 44 + numParts * 4 + numPoints * 16
        val b = ByteArray(size)
        writeLeInt(b, 0, 5) // shapeType = Polygon
        writeLeInt(b, 36, numParts)
        writeLeInt(b, 40, numPoints)
        var partAt = 44
        var pointStart = 0
        for (r in rings) {
            writeLeInt(b, partAt, pointStart)
            partAt += 4
            pointStart += r.size
        }
        var p = 44 + numParts * 4
        for (r in rings) {
            for ((x, y) in r) {
                writeLeDouble(b, p, x)
                writeLeDouble(b, p + 8, y)
                p += 16
            }
        }
        return b
    }

    private fun writeShp(file: File, content: ByteArray): File {
        DataOutputStreamCompat(file).use { out ->
            val header = ByteArray(100)
            writeBeInt(header, 0, 9994)
            writeBeInt(header, 24, (100 + 8 + content.size) / 2)
            writeLeInt(header, 32, 5)
            writeLeDouble(header, 36, 114.0)
            writeLeDouble(header, 44, 30.0)
            writeLeDouble(header, 52, 114.002)
            writeLeDouble(header, 60, 30.002)
            out.write(header)
            val rh = ByteArray(8)
            writeBeInt(rh, 0, 1)
            writeBeInt(rh, 4, content.size / 2)
            out.write(rh)
            out.write(content)
        }
        return file
    }

    private fun writeDbf(file: File): File {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x03, 0x63, 0x0C, 0x1F))
        fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
        fun le32(v: Int) = byteArrayOf(
            v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()
        )
        out.write(le32(1))
        out.write(le16(32 + 32 + 1))
        out.write(le16(1 + 4))
        repeat(16) { out.write(0) }
        out.write(0); out.write(0x4D); repeat(2) { out.write(0) }
        out.write("CODE".toByteArray(Charsets.US_ASCII).copyOf(11))
        out.write('C'.code); repeat(4) { out.write(0) }
        out.write(4); out.write(0); repeat(14) { out.write(0) }
        out.write(0x0D)
        out.write(0x20)
        val cb = ByteArray(4) { 0x20 }
        "P001".toByteArray().copyInto(cb)
        out.write(cb)
        file.writeBytes(out.toByteArray())
        return file
    }

    // ---- split ----

    @Test
    fun `单环 直接认作外环 不计数`() {
        val rings = ShpPolygonRings.split(polygonContent(listOf(outerCw)))
        assertNotNull(rings)
        assertEquals(0, rings!!.dropped)
        assertEquals(outerCw.size * 2, rings.outer.size)
    }

    @Test
    fun `洞在前 也按有向面积认出外环（不取第一个环）`() {
        val rings = ShpPolygonRings.split(polygonContent(listOf(holeCcw, outerCw)))
        assertNotNull(rings)
        assertEquals("另一个环必须被计数丢弃", 1, rings!!.dropped)
        // 取到的是大环：x 最大值应到 114.002（洞只到 114.0015）
        val maxX = (rings.outer.indices step 2).maxOf { rings.outer[it] }
        assertEquals(114.002, maxX, 1e-9)
    }

    @Test
    fun `两个顺时针环（多外环）取面积最大的 另一个计入丢弃`() {
        val smallCw = listOf(
            114.0002 to 30.0002,
            114.0002 to 30.0004,
            114.0004 to 30.0004,
            114.0004 to 30.0002,
            114.0002 to 30.0002,
        )
        val rings = ShpPolygonRings.split(polygonContent(listOf(smallCw, outerCw)))
        assertNotNull(rings)
        assertEquals(1, rings!!.dropped)
        val maxX = (rings.outer.indices step 2).maxOf { rings.outer[it] }
        assertEquals("必须取大环，不能取第一个", 114.002, maxX, 1e-9)
    }

    @Test
    fun `结构损坏或点数不足返回 null`() {
        assertNull(ShpPolygonRings.split(ByteArray(10)))
        val twoPoints = listOf(listOf(114.0 to 30.0, 114.001 to 30.001))
        assertNull(ShpPolygonRings.split(polygonContent(twoPoints)))
    }

    // ---- 端到端：解析器 / 导入器 ----

    @Test
    fun `ShpParser 带洞面只输出外环 且要素数不变`() {
        val shp = writeShp(tmp.newFile("hole.shp"), polygonContent(listOf(outerCw, holeCcw)))
        val features = FileInputStreamCompat.readAll(shp).let { ShpParser.parse(it, "洞测试") }
        assertEquals("一记录一要素：洞不得变成独立图斑", 1, features.size)
        val f = features[0]
        assertEquals(FeatureType.POLYGON, f.type)
        assertEquals("只留外环 5 点", outerCw.size, f.coordinates.size)
        assertEquals(114.000, f.coordinates[0].longitude, 1e-9)
        assertEquals(30.000, f.coordinates[0].latitude, 1e-9)
    }

    @Test
    fun `导入器带洞面按外环建层 洞内点位仍判命中（与 KML 同取舍）`() {
        val shp = writeShp(tmp.newFile("hole_build.shp"), polygonContent(listOf(outerCw, holeCcw)))
        writeDbf(tmp.newFile("hole_build.dbf"))
        val layer = ShapefileImporter.build(shp, "CODE")
        assertEquals(1, layer.store.featureCount)
        val ring = layer.store.ringArray(0)
        assertNotNull(ring)
        assertTrue("外环不得被抽稀塌陷", ring!!.size >= 6)
        // 外环内（非洞）命中
        assertEquals(0, layer.store.hitTest(latitude = 30.0002, longitude = 114.0002))
        // 洞中心：**仍判命中**——洞被丢弃，本项目不做洞的 PIP 扣除（与 KML 一致）
        assertEquals(0, layer.store.hitTest(latitude = 30.001, longitude = 114.001))
    }

    // ---- G5：坐标系单位结论 ----

    @Test
    fun `坐标系单位结论 经纬度_投影_未知`() {
        val geogcs = "GEOGCS[\"GCS_China_Geodetic_Coordinate_System_2000\"," +
            "DATUM[\"D_China_2000\",SPHEROID[\"CGCS2000\",6378137.0,298.257222101]]," +
            "PRIMEM[\"Greenwich\",0.0],UNIT[\"Degree\",0.0174532925199433]]"
        assertEquals(
            ShapefileImporter.CrsUnits.DEGREE,
            ShapefileImporter.resolveCrsUnits(geogcs),
        )
        val projected = "PROJCS[\"CGCS2000_3_Degree_GK_Zone_38\",GEOGCS[\"GCS_China_2000\"," +
            "DATUM[\"D_China_2000\",SPHEROID[\"CGCS2000\",6378137.0,298.257222101]]," +
            "PRIMEM[\"Greenwich\",0.0],UNIT[\"Degree\",0.0174532925199433]]," +
            "PROJECTION[\"Gauss_Kruger\"],PARAMETER[\"False_Easting\",38500000.0]," +
            "PARAMETER[\"False_Northing\",0.0],PARAMETER[\"Central_Meridian\",114.0]," +
            "PARAMETER[\"Scale_Factor\",1.0],PARAMETER[\"Latitude_Of_Origin\",0.0]," +
            "UNIT[\"Meter\",1.0]]"
        assertEquals(
            ShapefileImporter.CrsUnits.METER,
            ShapefileImporter.resolveCrsUnits(projected),
        )
        assertEquals(ShapefileImporter.CrsUnits.UNKNOWN, ShapefileImporter.resolveCrsUnits(null))
        assertEquals(ShapefileImporter.CrsUnits.UNKNOWN, ShapefileImporter.resolveCrsUnits("FOO[\"x\"]"))
    }

    // ---- 字节写入 ----

    private class DataOutputStreamCompat(file: File) : AutoCloseable {
        private val out = FileOutputStream(file)
        fun write(b: ByteArray) = out.write(b)
        override fun close() = out.close()
    }

    private object FileInputStreamCompat {
        fun readAll(file: File): java.io.InputStream = file.inputStream()
    }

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
