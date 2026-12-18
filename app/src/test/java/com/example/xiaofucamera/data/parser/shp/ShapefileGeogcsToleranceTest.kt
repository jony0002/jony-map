package com.example.xiaofucamera.data.parser.shp

import com.example.xiaofucamera.core.geo.PrjTransform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * 回归护栏（v0.2.2 r20）：**带 GEOGCS(.prj 经纬度) 的面图层不得被抽稀成 2 点**。
 *
 * 曾经的缺陷：`PrjTransform.create()` 对 GEOGCS 返回「直通变换器」（非 null），
 * 而 `parseGeometry` 只在 transformer 为 null 时才把米换算成度，于是 1m 容差被
 * 当成 **1 度**（≈111km）用于 DP —— 每个面塌陷成首末 2 点（ring.size=4），
 * 渲染护栏只认 ring.size==2（点）或 >=6（面），4 被跳过 → 真机上「1500 要素
 * 却一个都看不见」。实测 t1500.shp（1500 个面 / CGCS2000 经纬度）：修复前
 * ringSize 全为 4，修复后 6~数十点。
 */
class ShapefileGeogcsToleranceTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val geogcsWkt = "GEOGCS[\"GCS_China_Geodetic_Coordinate_System_2000\"," +
        "DATUM[\"D_China_2000\",SPHEROID[\"CGCS2000\",6378137.0,298.257222101]]," +
        "PRIMEM[\"Greenwich\",0.0],UNIT[\"Degree\",0.0174532925199433]]"

    /** 200m 见方的闭合面（0.002° ≈ 222m，远大于 1m 容差）。 */
    private fun writeSquareShp(file: File): File {
        DataOutputStream(FileOutputStream(file)).use { out ->
            val contentLen = 48 + 16 * 5
            val header = ByteArray(100)
            writeBeInt(header, 0, 9994)
            writeBeInt(header, 24, (100 + (8 + contentLen)) / 2)
            writeLeInt(header, 32, 5)
            writeLeDouble(header, 36, 114.0); writeLeDouble(header, 44, 30.0)
            writeLeDouble(header, 52, 114.002); writeLeDouble(header, 60, 30.002)
            out.write(header)
            val pts = listOf(
                114.0 to 30.0, 114.002 to 30.0, 114.002 to 30.002, 114.0 to 30.002, 114.0 to 30.0
            )
            val c = ByteArray(contentLen)
            writeLeInt(c, 0, 5)
            writeLeDouble(c, 4, 114.0); writeLeDouble(c, 12, 30.0)
            writeLeDouble(c, 20, 114.002); writeLeDouble(c, 28, 30.002)
            writeLeInt(c, 36, 1); writeLeInt(c, 40, 5); writeLeInt(c, 44, 0)
            pts.forEachIndexed { p, (x, y) ->
                writeLeDouble(c, 48 + p * 16, x)
                writeLeDouble(c, 48 + p * 16 + 8, y)
            }
            val rh = ByteArray(8)
            writeBeInt(rh, 0, 1); writeBeInt(rh, 4, contentLen / 2)
            out.write(rh); out.write(c)
        }
        return file
    }

    private fun writeDbf(file: File): File {
        val headerLength = 32 + 32 + 1
        val recordLength = 1 + 4
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x03, 0x63, 0x0C, 0x1F))
        fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
        fun le32(v: Int) = byteArrayOf(
            v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()
        )
        out.write(le32(1)); out.write(le16(headerLength)); out.write(le16(recordLength))
        repeat(16) { out.write(0) }; out.write(0); out.write(0x4D); repeat(2) { out.write(0) }
        out.write("CODE".toByteArray(Charsets.US_ASCII).copyOf(11))
        out.write('C'.code); repeat(4) { out.write(0) }
        out.write(4); out.write(0); repeat(14) { out.write(0) }
        out.write(0x0D)
        out.write(0x20)
        val cb = ByteArray(4) { 0x20 }; "P001".toByteArray().copyInto(cb)
        out.write(cb)
        file.writeBytes(out.toByteArray())
        return file
    }

    private fun writePrj(file: File): File {
        file.writeText(geogcsWkt)
        return file
    }

    @Test
    fun `GEOGCS面图层_不被抽稀成两点_可渲染可点选`() {
        val shp = writeSquareShp(tmp.newFile("geogcs.shp"))
        writeDbf(tmp.newFile("geogcs.dbf"))
        writePrj(tmp.newFile("geogcs.prj"))

        val layer = ShapefileImporter.build(shp, "CODE")
        assertEquals(1, layer.store.featureCount)

        val ring = layer.store.ringArray(0)
        assertNotNull("面要素几何不得为空", ring)
        // 关键断言：>=3 点（6 个 float）。2 点 = 被抽稀塌陷 → 渲染层跳过 → 整层隐形
        assertTrue(
            "面环点数=${ring!!.size / 2}，抽稀把面压成了 2 点（历史缺陷）",
            ring.size >= 6
        )
        // 坐标语义未被破坏（仍在通山县一带）
        assertEquals(114.0f, ring[0], 0.01f)
        assertEquals(30.0f, ring[1], 0.01f)

        // 面内点选仍命中（mbr/PIP 均依赖未塌陷的环）
        assertEquals(0, layer.store.hitTest(latitude = 30.001, longitude = 114.001))
    }

    @Test
    fun `无prj的经纬度面图层同样保持多点`() {
        val shp = writeSquareShp(tmp.newFile("noprj.shp"))
        writeDbf(tmp.newFile("noprj.dbf"))
        val layer = ShapefileImporter.build(shp, "CODE")
        val ring = layer.store.ringArray(0)
        assertNotNull(ring)
        assertTrue("无 prj 路径同样不得塌陷", ring!!.size >= 6)
    }

    @Test
    fun `容差单位_经纬度按度换算_真实投影用米`() {
        val perDegree = 1.0 / 111_320.0
        // 无 prj：按度换算
        assertEquals(perDegree, ShapefileImporter.simplificationTolerance(null, 1.0), 1e-12)
        // GEOGCS：PrjTransform 给的是直通对象（非 null），容差仍必须按度换算——历史缺陷点
        val geog = PrjTransform.create(geogcsWkt)
        assertTrue("GEOGCS(.prj 经纬度) 必须被识别为直通", geog.isPassthrough)
        assertEquals(perDegree, ShapefileImporter.simplificationTolerance(geog, 1.0), 1e-12)
        // 投影坐标系：容差就是米，不得再换算
        val proj = PrjTransform.create(
            "PROJCS[\"CGCS2000_3_Degree_GK_Zone_38\",GEOGCS[\"GCS_China_2000\"," +
                "DATUM[\"D_China_2000\",SPHEROID[\"CGCS2000\",6378137.0,298.257222101]]," +
                "PRIMEM[\"Greenwich\",0.0],UNIT[\"Degree\",0.0174532925199433]]," +
                "PROJECTION[\"Gauss_Kruger\"],PARAMETER[\"False_Easting\",38500000.0]," +
                "PARAMETER[\"False_Northing\",0.0],PARAMETER[\"Central_Meridian\",114.0]," +
                "PARAMETER[\"Scale_Factor\",1.0],PARAMETER[\"Latitude_Of_Origin\",0.0]," +
                "UNIT[\"Meter\",1.0]]"
        )
        assertTrue("投影坐标系不得判为直通", !proj.isPassthrough)
        assertEquals(1.0, ShapefileImporter.simplificationTolerance(proj, 1.0), 1e-12)
    }

    // ---- 小端/大端写入 ----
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
