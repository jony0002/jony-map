package com.example.xiaofucamera.core.layer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 阶段 3 R1（Q-FD-11 / T-FD-13）：SHP/SHX 结构检查纯函数。
 *
 * 口径：从 `ShpLayerAppender.scanShp` / `ShpLayerDeleter.scanShp` 抄出，判定次序与文案逐字一致；
 * 非法夹具 `recordNo=[1,1]`（`xiaoban4490` 同结构）必须报「recordNo 非连续（期望 2，实际 1）」，**不放宽**。
 */
class ShpStructureCheckTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun writePointShp(file: File, recordNos: List<Int>, headerType: Int = 1, innerType: Int = 1) {
        val contents = recordNos.map {
            ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(innerType).putDouble(114.0).putDouble(30.0).array()
        }
        val total = 100 + contents.sumOf { 8 + it.size }
        val bytes = ByteArray(total)
        val be = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        be.putInt(0, 9994)
        be.putInt(24, total / 2)
        val le = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        le.putInt(28, 1000)
        le.putInt(32, headerType)
        le.putDouble(36, 114.0)
        le.putDouble(44, 30.0)
        le.putDouble(52, 114.0)
        le.putDouble(60, 30.0)
        var off = 100
        contents.forEachIndexed { i, c ->
            be.putInt(off, recordNos[i])
            be.putInt(off + 4, c.size / 2)
            System.arraycopy(c, 0, bytes, off + 8, c.size)
            off += 8 + c.size
        }
        file.writeBytes(bytes)
    }

    private fun writeShx(file: File, count: Int, magic: Int = 9994) {
        val bytes = ByteArray(100 + 8 * count)
        val be = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        be.putInt(0, magic)
        be.putInt(24, 50 + 4 * count)
        file.writeBytes(bytes)
    }

    @Test
    fun `T-FD-13 recordNo 1_2 合法通过_shx 记录数一致`() {
        val dir = tmp.newFolder("ok")
        val shp = File(dir, "层.shp")
        writePointShp(shp, listOf(1, 2))
        writeShx(File(dir, "层.shx"), 2)
        val scan = ShpStructureCheck.scanShp(shp)
        assertTrue(scan.valid)
        assertNull(scan.reason)
        assertEquals(2, scan.count)
        assertEquals(1, scan.shapeType)
        assertEquals(2, ShpStructureCheck.scanShxCount(File(dir, "层.shx")))
        assertNull(ShpMigrationRules.checkStructure(dir, "层"))
    }

    @Test
    fun `T-FD-13 recordNo 1_1 拒绝原文案_不放宽`() {
        val dir = tmp.newFolder("bad_record_no")
        val shp = File(dir, "层.shp")
        writePointShp(shp, listOf(1, 1))
        writeShx(File(dir, "层.shx"), 2)
        val scan = ShpStructureCheck.scanShp(shp)
        assertFalse(scan.valid)
        assertEquals("recordNo 非连续（期望 2，实际 1）", scan.reason)
        assertEquals(1, scan.count)
        val msg = ShpMigrationRules.checkStructure(dir, "层")
        assertEquals("文件组不一致（.shp 结构异常：recordNo 非连续（期望 2，实际 1））", msg)
    }

    @Test
    fun `P3 shx 记录数不一致或结构异常拒绝`() {
        val dir = tmp.newFolder("shx_bad")
        val shp = File(dir, "层.shp")
        writePointShp(shp, listOf(1, 2))
        // 记录数不一致
        writeShx(File(dir, "层.shx"), 1)
        assertEquals(
            "文件组不一致（.shx 记录数 1 与 .shp 记录数 2 不一致）",
            ShpMigrationRules.checkStructure(dir, "层"),
        )
        // 长度非 8 字节对齐 → -1
        File(dir, "层.shx").writeBytes(ByteArray(103))
        assertEquals(-1, ShpStructureCheck.scanShxCount(File(dir, "层.shx")))
        assertEquals("文件组不一致（.shx 结构异常）", ShpMigrationRules.checkStructure(dir, "层"))
        // magic 非法 → -1
        writeShx(File(dir, "层.shx"), 2, magic = 1234)
        assertEquals(-1, ShpStructureCheck.scanShxCount(File(dir, "层.shx")))
        // 文件头长度字段不自洽 → -1
        val shx = File(dir, "层.shx")
        writeShx(shx, 2)
        val bytes = shx.readBytes()
        ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).putInt(24, 50 + 4 * 3)
        shx.writeBytes(bytes)
        assertEquals(-1, ShpStructureCheck.scanShxCount(shx))
    }

    @Test
    fun `P3 其余结构异常原文案保持`() {
        val dir = tmp.newFolder("struct")
        val short = File(dir, "short.shp")
        short.writeBytes(ByteArray(50))
        assertEquals("文件不足 100 字节", ShpStructureCheck.scanShp(short).reason)

        val magic = File(dir, "magic.shp")
        writePointShp(magic, listOf(1))
        val mb = magic.readBytes()
        ByteBuffer.wrap(mb).order(ByteOrder.BIG_ENDIAN).putInt(0, 1234)
        magic.writeBytes(mb)
        assertEquals("magic 非法", ShpStructureCheck.scanShp(magic).reason)

        val truncated = File(dir, "trunc.shp")
        writePointShp(truncated, listOf(1, 2))
        truncated.writeBytes(truncated.readBytes().copyOf(truncated.length().toInt() - 5))
        assertEquals("记录超出文件长度", ShpStructureCheck.scanShp(truncated).reason)

        val lenMismatch = File(dir, "len.shp")
        writePointShp(lenMismatch, listOf(1))
        val lb = lenMismatch.readBytes()
        ByteBuffer.wrap(lb).order(ByteOrder.BIG_ENDIAN).putInt(24, lb.size / 2 + 3)
        lenMismatch.writeBytes(lb)
        assertEquals("头文件长度与文件大小不一致", ShpStructureCheck.scanShp(lenMismatch).reason)
    }
}
