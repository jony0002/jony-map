package com.example.xiaofucamera.data.parser.shp

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * countFeatures 回归：SHP 记录长度可变，文件长度推不出记录数。
 * 曾按 (fileLen-100)/16 估算导致 1GB 真实文件得 1919 万要素 → OOM。
 * 正确语义：优先 DBF 头记录数；无 dbf 时流式遍历记录头。
 */
class ShapefileCountTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** 合成 Polygon SHP：nRec 条记录，每条 numPts 个顶点。 */
    private fun writeShp(file: File, records: List<Int>): File {
        DataOutputStream(FileOutputStream(file)).use { out ->
            val contents = records.map { numPts ->
                val contentLen = 48 + 16 * numPts // type(4)+bbox(32)+numParts(4)+numPoints(4)+part(4)+pts(16n)
                ByteArray(contentLen).also { b ->
                    writeLeInt(b, 0, 5) // Polygon
                    // bbox 4 doubles 全 0 即可
                    writeLeInt(b, 36, 1) // numParts
                    writeLeInt(b, 40, numPts)
                    writeLeInt(b, 44, 0) // part[0]
                }
            }
            var totalLen = 100
            contents.forEach { totalLen += 8 + it.size }

            val header = ByteArray(100)
            writeBeInt(header, 0, 9994)
            writeBeInt(header, 24, totalLen / 2) // 文件长度（16-bit words）
            writeLeInt(header, 32, 5) // shape type
            out.write(header)

            contents.forEachIndexed { i, content ->
                val rh = ByteArray(8)
                writeBeInt(rh, 0, i + 1)
                writeBeInt(rh, 4, content.size / 2)
                out.write(rh)
                out.write(content)
            }
        }
        return file
    }

    /** 最小 DBF：32 字节头，记录数在偏移 4（LE u32）。 */
    private fun writeDbf(file: File, recordCount: Int): File {
        val header = ByteArray(32)
        writeLeInt(header, 4, recordCount)
        header[0] = 0x03
        FileOutputStream(file).use { it.write(header) }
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

    @Test
    fun `记录数取自DBF头_可变记录长度不受文件长度误导`() {
        val shp = writeShp(tmp.newFile("a.shp"), listOf(3, 500, 42)) // 记录长度差异巨大
        writeDbf(tmp.newFile("a.dbf"), 3)
        assertEquals(3, ShapefileImporter.countFeatures(shp))
    }

    @Test
    fun `无DBF时流式遍历记录头计数`() {
        val shp = writeShp(tmp.newFile("b.shp"), listOf(10, 10, 10, 10, 7))
        assertEquals(5, ShapefileImporter.countFeatures(shp))
    }

    @Test
    fun `大点数记录不影响计数`() {
        // 单条 9000 点记录（≈144KB 内容）：按旧公式 (len-100)/16 会算出 ~9000 条
        val shp = writeShp(tmp.newFile("c.shp"), listOf(9000))
        writeDbf(tmp.newFile("c.dbf"), 1)
        assertEquals(1, ShapefileImporter.countFeatures(shp))
    }

    @Test
    fun `空记录表返回0`() {
        val shp = writeShp(tmp.newFile("d.shp"), emptyList())
        assertEquals(0, ShapefileImporter.countFeatures(shp))
    }
}
