package com.example.xiaofucamera.data.parser.shp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * r57a G4 收口时对**已批口径**的回归钉桩（数据库层统一不得把它们改掉）。
 *
 * 两条都是用户批复过的现场语义，且都发生在「建层」这一步：
 *
 * 1. **未知 .prj 拒绝导入 + 消息升级**（r57a 决策点 3）：仍不猜坐标系，但错误信息必须
 *    同时给出「原因 / 支持范围 / 怎么解」——现场看到的不能只是一句「prj 解析失败」。
 * 2. **面洞丢弃 + 计数**（r57a 决策点 2）：多环面只取外环，洞不参与几何；
 *    代价是洞内点位仍判为命中该图斑（与 KML 侧同一取舍，显式钉死）。
 *
 * 本文件只加断言、不改既有用例（G4 验收口径②：既有 147 条一条不改）。
 */
class ShapefileSchemaPolicyTest {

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

    /** Polygon 记录内容：box(32B) + numParts + numPoints + parts[] + points[]。 */
    private fun polygonContent(rings: List<List<Pair<Double, Double>>>): ByteArray {
        val numParts = rings.size
        val numPoints = rings.sumOf { it.size }
        val b = ByteArray(44 + numParts * 4 + numPoints * 16)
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
        DataOutputStream(FileOutputStream(file)).use { out ->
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

    /** 单字段 CODE 的 DBF（与既有 shp 测试同一最小形态）。 */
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

    // ---- ① 未知 .prj：拒绝 + 消息三要素 ----

    @Test
    fun `未知prj拒绝导入_消息含原因支持范围与解法`() {
        val shp = writeShp(tmp.newFile("badprj.shp"), polygonContent(listOf(outerCw)))
        writeDbf(tmp.newFile("badprj.dbf"))
        // 既无 GEOGCS 也无 PROJCS 关键字（注意：说明文字里也不能出现这两个词，
        // PrjTransform 是按关键字判类型的）
        tmp.newFile("badprj.prj").writeText("FOO[\"x\"]")

        val e = assertThrows(ShapefileImporter.ShapefileException::class.java) {
            ShapefileImporter.build(shp, "CODE")
        }
        val msg = e.message.orEmpty()
        // 原因
        assertTrue("必须说明原因：$msg", msg.contains("无法识别 .prj 坐标系"))
        // 支持范围
        assertTrue("必须给出支持范围（经纬度）：$msg", msg.contains("GEOGCS"))
        assertTrue("必须给出支持范围（投影）：$msg", msg.contains("CGCS2000"))
        assertTrue("必须给出支持范围（WebMercator）：$msg", msg.contains("WebMercator"))
        // 怎么解
        assertTrue("必须给出解法（转换工具）：$msg", msg.contains("ArcGIS") || msg.contains("QGIS"))
        assertTrue("必须给出解法（重新导入）：$msg", msg.contains("重新导入"))
    }

    // ---- ② 面洞：只取外环，洞丢弃（洞内仍判命中，与 KML 同取舍） ----

    @Test
    fun `带洞面只取外环_洞被丢弃且洞内仍判命中`() {
        // 洞放**第一个**环：旧实现「取第一个环」会把洞当成整个地块（面积偏小）
        val content = polygonContent(listOf(holeCcw, outerCw))
        val shp = writeShp(tmp.newFile("hole.shp"), content)
        writeDbf(tmp.newFile("hole.dbf"))

        val layer = ShapefileImporter.build(shp, "CODE")
        assertEquals(1, layer.store.featureCount)
        val ring = layer.store.ringArray(0)
        assertNotNull("面要素几何不得为空", ring)
        assertTrue("外环至少 3 点（6 个 float）", ring!!.size >= 6)

        // 外环的 x 必须到 114.002；若取到的是洞，最大 x 只有 114.0015
        val maxX = (ring.indices step 2).maxOf { ring[it] }
        assertEquals("取到的必须是外环（洞在前也不能取第一个环）", 114.002f, maxX, 1e-5f)

        // 显式钉死已批取舍：洞被丢弃后，洞内点位仍判为命中该图斑（与 KML 一致）
        assertEquals("洞内点位仍判命中（不做洞的 PIP 扣除）", 0, layer.store.hitTest(30.001, 114.001))
        // 外环外侧不命中（hitTest 的 null = 不在任何图斑内）
        assertNull("环外点位不命中", layer.store.hitTest(30.003, 114.001))
    }

    // ---- 字节序写入 ----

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
