package com.example.xiaofucamera.data.writer.shp

import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * SHP 纯字节编码器单测（块3；B-01 ~ B-06）。
 * 断言按 ESRI Shapefile 白皮书字节布局，不读文件系统。
 */
class ShpRecordEncoderTest {

    private fun pt(lon: Double, lat: Double) = GeoCoordinate(lat, lon)

    private fun leInt(b: ByteArray, off: Int): Int =
        ByteBuffer.wrap(b, off, 4).order(ByteOrder.LITTLE_ENDIAN).int

    private fun leDouble(b: ByteArray, off: Int): Double =
        ByteBuffer.wrap(b, off, 8).order(ByteOrder.LITTLE_ENDIAN).double

    private fun beInt(b: ByteArray, off: Int): Int =
        ByteBuffer.wrap(b, off, 4).order(ByteOrder.BIG_ENDIAN).int

    // B-01 点：20B content，X=lon / Y=lat，bbox 退化为点
    @Test
    fun `B-01 点编码`() {
        val e = ShpRecordEncoder.encodePoint(pt(120.5, 30.25))
        assertEquals(ShpRecordEncoder.SHAPE_POINT, e.shapeType)
        assertEquals(20, e.content.size)
        assertEquals(1, leInt(e.content, 0))
        assertEquals(120.5, leDouble(e.content, 4), 0.0)
        assertEquals(30.25, leDouble(e.content, 12), 0.0)
        assertEquals(120.5, e.box.minX, 0.0)
        assertEquals(30.25, e.box.minY, 0.0)
    }

    // B-02 线：48+16n 布局（Box/NumParts=1/NumPoints/Parts[0]=0/Points）
    @Test
    fun `B-02 线编码布局`() {
        val pts = listOf(pt(0.0, 0.0), pt(1.0, 2.0), pt(3.0, 4.0))
        val e = ShpRecordEncoder.encodePolyLine(pts)
        assertEquals(ShpRecordEncoder.SHAPE_POLYLINE, e.shapeType)
        assertEquals(48 + 16 * 3, e.content.size)
        assertEquals(3, leInt(e.content, 0))
        assertEquals(0.0, e.box.minX, 0.0)
        assertEquals(0.0, e.box.minY, 0.0)
        assertEquals(3.0, e.box.maxX, 0.0)
        assertEquals(4.0, e.box.maxY, 0.0)
        assertEquals(1, leInt(e.content, 36)) // NumParts
        assertEquals(3, leInt(e.content, 40)) // NumPoints
        assertEquals(0, leInt(e.content, 44)) // Parts[0]
        assertEquals(1.0, leDouble(e.content, 48 + 16), 0.0)
        assertEquals(2.0, leDouble(e.content, 48 + 24), 0.0)
    }

    // B-03 面：闭合环 + 长度；开环/少点拒绝
    @Test
    fun `B-03 面编码要求闭合`() {
        val ring = listOf(pt(0.0, 0.0), pt(1.0, 0.0), pt(1.0, 1.0), pt(0.0, 0.0))
        val e = ShpRecordEncoder.encodePolygon(ring)
        assertEquals(ShpRecordEncoder.SHAPE_POLYGON, e.shapeType)
        assertEquals(48 + 16 * 4, e.content.size)
        assertEquals(5, leInt(e.content, 0))

        val open = listOf(pt(0.0, 0.0), pt(1.0, 0.0), pt(1.0, 1.0))
        assertTrue(runCatching { ShpRecordEncoder.encodePolygon(open) }.isFailure)
        val short = listOf(pt(0.0, 0.0), pt(1.0, 0.0))
        assertTrue(runCatching { ShpRecordEncoder.encodePolyLine(short.dropLast(1)) }.isFailure)
    }

    // B-04 记录头：BE recordNo（1 起）+ BE contentLen（word 数）
    @Test
    fun `B-04 记录头编码`() {
        val header = ShpRecordEncoder.encodeRecordHeader(7, 20)
        assertEquals(8, header.size)
        assertEquals(7, beInt(header, 0))
        assertEquals(10, beInt(header, 4))
        // 奇数字节内容拒绝（word 对齐）
        assertTrue(runCatching { ShpRecordEncoder.encodeRecordHeader(7, 21) }.isFailure)
        assertTrue(runCatching { ShpRecordEncoder.encodeRecordHeader(7, 0) }.isFailure)
    }

    // B-05 头补丁：fileLength=bytes/2；bbox union；原空层/旧 box 非法 → 新 box；Z/M 段保留
    @Test
    fun `B-05 头补丁`() {
        val original = ByteArray(100)
        val be = ByteBuffer.wrap(original).order(ByteOrder.BIG_ENDIAN)
        be.putInt(0, ShpRecordEncoder.MAGIC)
        be.putInt(24, 150) // 300B
        val le = ByteBuffer.wrap(original).order(ByteOrder.LITTLE_ENDIAN)
        le.putInt(28, ShpRecordEncoder.VERSION)
        le.putInt(32, 1)
        le.putDouble(36, 10.0); le.putDouble(44, 20.0)
        le.putDouble(52, 30.0); le.putDouble(60, 40.0)
        // Z/M 区（68..99）填标记值
        for (i in 68 until 100) original[i] = (i % 251).toByte()

        val newBox = ShpRecordEncoder.Box(5.0, 6.0, 7.0, 8.0)
        // 旧层已有要素且 box 合法 → union
        val patched = ShpRecordEncoder.patchHeader(original, oldFeatureCount = 2, newFileBytes = 400, newBox = newBox)
        assertEquals(400 / 2, beInt(patched, 24))
        assertEquals(200, beInt(patched, 24))
        assertEquals(5.0, leDouble(patched, 36), 0.0)
        assertEquals(6.0, leDouble(patched, 44), 0.0)
        assertEquals(30.0, leDouble(patched, 52), 0.0)
        assertEquals(40.0, leDouble(patched, 60), 0.0)
        // Z/M 段逐字节不变
        assertArrayEquals(original.copyOfRange(68, 100), patched.copyOfRange(68, 100))
        assertEquals(1, leInt(patched, 32))
        assertEquals(ShpRecordEncoder.MAGIC, beInt(patched, 0))

        // 旧层 0 要素 → 新 box 直写
        val patchedEmpty = ShpRecordEncoder.patchHeader(original, oldFeatureCount = 0, newFileBytes = 400, newBox = newBox)
        assertEquals(5.0, leDouble(patchedEmpty, 36), 0.0)
        assertEquals(8.0, leDouble(patchedEmpty, 60), 0.0)

        // 旧 box 非法（min>max）→ 新 box 直写
        val bad = original.copyOf()
        ByteBuffer.wrap(bad).order(ByteOrder.LITTLE_ENDIAN).putDouble(36, 99.0)
        val patchedBad = ShpRecordEncoder.patchHeader(bad, oldFeatureCount = 2, newFileBytes = 400, newBox = newBox)
        assertEquals(5.0, leDouble(patchedBad, 36), 0.0)
    }

    // B-06 Box 工具与空层头
    @Test
    fun `B-06 Box工具与空层头`() {
        val a = ShpRecordEncoder.Box(0.0, 0.0, 1.0, 1.0)
        val b = ShpRecordEncoder.Box(-1.0, -2.0, 0.5, 0.5)
        val u = a.union(b)
        assertEquals(-1.0, u.minX, 0.0)
        assertEquals(-2.0, u.minY, 0.0)
        assertEquals(1.0, u.maxX, 0.0)
        assertEquals(1.0, u.maxY, 0.0)
        assertTrue(a.isValid())
        assertFalse(ShpRecordEncoder.Box(2.0, 0.0, 1.0, 1.0).isValid())
        assertTrue(ShpRecordEncoder.Box(0.0, 0.0, 0.0, 0.0).isAllZero)

        val empty = ShpRecordEncoder.buildEmptyHeader(5)
        assertEquals(100, empty.size)
        assertEquals(ShpRecordEncoder.MAGIC, beInt(empty, 0))
        assertEquals(50, beInt(empty, 24))
        assertEquals(ShpRecordEncoder.VERSION, leInt(empty, 28))
        assertEquals(5, leInt(empty, 32))
    }
}
