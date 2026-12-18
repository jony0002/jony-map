package com.example.xiaofucamera.data.parser.shp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * R3 换 ID 字段重建：几何复用（store 同实例）+ 只重扫 dbf 取新字段值。
 */
class ShapefileRebuildIdFieldTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** 写 3 个方形 Polygon 的 SHP（真实坐标，可被 build 解析）。 */
    private fun writeShp(file: File): File {
        DataOutputStream(FileOutputStream(file)).use { out ->
            val pointSize = 16
            val contentLen = 48 + pointSize * 5 // 5 顶点闭合方形
            val header = ByteArray(100)
            writeBeInt(header, 0, 9994)
            writeBeInt(header, 24, (100 + 3 * (8 + contentLen)) / 2)
            writeLeInt(header, 32, 5)
            out.write(header)
            for (i in 0 until 3) {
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

    /** 最小 DBF：两个字段（CODE 4C + NAME 8C），n 条记录。 */
    private fun writeDbf(file: File, rows: List<Pair<String, String>>): File {
        val fields = listOf(Triple("CODE", 'C', 4), Triple("NAME", 'C', 8))
        val headerLength = 32 + 32 * fields.size + 1
        val recordLength = 1 + fields.sumOf { it.third }
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x03, 0x63, 0x0C, 0x1F))
        fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
        fun le32(v: Int) = byteArrayOf(
            v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()
        )
        out.write(le32(rows.size)); out.write(le16(headerLength)); out.write(le16(recordLength))
        repeat(16) { out.write(0) }; out.write(0); out.write(0x4D); repeat(2) { out.write(0) }
        fields.forEach { (name, type, len) ->
            out.write(name.toByteArray(Charsets.US_ASCII).copyOf(11))
            out.write(type.code); repeat(4) { out.write(0) }
            out.write(len); out.write(0); repeat(14) { out.write(0) }
        }
        out.write(0x0D)
        rows.forEach { (code, name) ->
            out.write(0x20)
            val cb = ByteArray(4) { 0x20 }; code.toByteArray().copyInto(cb)
            // GBK 编码（与运行时编码链一致；马尾松 GBK=6B ≤ 8）
            val nb = ByteArray(8) { 0x20 }
            name.toByteArray(java.nio.charset.Charset.forName("GBK")).copyInto(nb)
            out.write(cb); out.write(nb)
        }
        file.writeBytes(out.toByteArray())
        return file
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

    @Test
    fun `换字段重建_几何store同实例_spotIds随新字段`() {
        val shp = writeShp(tmp.newFile("plot.shp"))
        writeDbf(tmp.newFile("plot.dbf"), listOf("A-01" to "油茶", "A-02" to "马尾松", "B-01" to "湿地松"))
        val layer = ShapefileImporter.build(shp, "CODE")
        assertEquals("CODE", layer.idField)
        assertEquals(listOf("A-01", "A-02", "B-01"), layer.selectableIndices.map { layer.spotIds[it] })

        val rebuilt = ShapefileImporter.rebuildIdField(layer, "NAME")
        assertTrue("store 必须复用同一实例", rebuilt.store === layer.store)
        assertEquals("NAME", rebuilt.idField)
        assertEquals(listOf("油茶", "马尾松", "湿地松"), rebuilt.selectableIndices.map { rebuilt.spotIds[it] })
        // 原图层不受影响（不可变快照语义）
        assertEquals("CODE", layer.idField)
    }

    @Test
    fun `空字段名退回纯渲染层`() {
        val shp = writeShp(tmp.newFile("plot2.shp"))
        writeDbf(tmp.newFile("plot2.dbf"), listOf("A-01" to "油茶"))
        val layer = ShapefileImporter.build(shp, "CODE")
        val rebuilt = ShapefileImporter.rebuildIdField(layer, "")
        assertEquals("", rebuilt.idField)
        assertTrue(rebuilt.selectableIndices.isEmpty())
    }
}
