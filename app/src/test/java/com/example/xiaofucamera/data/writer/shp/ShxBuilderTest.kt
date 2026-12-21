package com.example.xiaofucamera.data.writer.shp

import com.example.xiaofucamera.data.parser.shp.ShpBytes
import com.example.xiaofucamera.testsupport.ShpTestFiles
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** SHX 索引重建单测（块2a-3：I-04 复用；块3 追加记录时同源）。 */
class ShxBuilderTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `重建SHX_头文件长度与每条偏移长度正确`() {
        val dir = tmp.newFolder("shx")
        val shp = File(dir, "点.shp")
        ShpTestFiles.writeShpPoints(shp, listOf(120.0 to 30.0, 120.1 to 30.1, 120.2 to 30.2))
        val shx = File(dir, "点.shx")
        ShxBuilder.rebuild(shp, shx)
        val bytes = shx.readBytes()
        assertEquals(100 + 8 * 3, bytes.size)
        // 头：magic 9994；文件长度 = 50 + 4×3 = 62 word
        assertEquals(9994, ShpBytes.beInt(bytes, 0))
        assertEquals(62, ShpBytes.beInt(bytes, 24))
        // 记录条目：每条内容 20B = 10 word；记录头起始 word 50 / 64 / 78
        val offsets = (0 until 3).map { ShpBytes.beInt(bytes, 100 + it * 8) }
        val lengths = (0 until 3).map { ShpBytes.beInt(bytes, 100 + it * 8 + 4) }
        assertEquals(listOf(50, 64, 78), offsets)
        assertEquals(listOf(10, 10, 10), lengths)
        // 第 1 条偏移处找记录头（be 记录号 1 + content len 10）
        val shpBytes = shp.readBytes()
        val recHeader = ByteBuffer.wrap(shpBytes, 50 * 2, 8).order(ByteOrder.BIG_ENDIAN)
        assertEquals(1, recHeader.int)
        assertEquals(10, recHeader.int)
    }

    @Test
    fun `空SHP重建SHX_头100字节记录数0`() {
        val dir = tmp.newFolder("shx_empty")
        val shp = File(dir, "空.shp")
        ShpTestFiles.writeShpPoints(shp, emptyList())
        val shx = File(dir, "空.shx")
        ShxBuilder.rebuild(shp, shx)
        val bytes = shx.readBytes()
        assertEquals(100, bytes.size)
        assertEquals(50, ShpBytes.beInt(bytes, 24))
    }
}
