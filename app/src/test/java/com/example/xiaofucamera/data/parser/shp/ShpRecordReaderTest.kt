package com.example.xiaofucamera.data.parser.shp

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * r57a：`ShpRecordReader` 的行为锁（未接线，纯 JVM）。
 *
 * 夹具是手写二进制（不依赖 GDAL）：文件头 100B + 每条 8B 记录头 + content。
 * 断言的重点是**偏移**——点选原始环要靠它按偏移重读，偏 8 字节就会读到记录头。
 */
class ShpRecordReaderTest {

    private fun pointContent(lon: Double, lat: Double): ByteArray =
        ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(1)          // shapeType = Point
            putDouble(lon)
            putDouble(lat)
        }.array()

    /** PolyLine：type + bbox(4 double) + numParts + numPoints + parts + points。 */
    private fun polylineContent(vararg xy: Double): ByteArray {
        require(xy.size % 2 == 0)
        val points = xy.size / 2
        val buffer = ByteBuffer.allocate(4 + 32 + 4 + 4 + 4 + points * 16)
            .order(ByteOrder.LITTLE_ENDIAN)
        buffer.putInt(3)                       // shapeType = PolyLine
        repeat(4) { buffer.putDouble(0.0) }    // bbox 不参与本测试
        buffer.putInt(1)                       // numParts
        buffer.putInt(points)                  // numPoints
        buffer.putInt(0)                       // parts[0]
        for (i in 0 until points) {
            buffer.putDouble(xy[i * 2])
            buffer.putDouble(xy[i * 2 + 1])
        }
        return buffer.array()
    }

    private fun shpWith(vararg contents: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val header = ByteBuffer.allocate(100).order(ByteOrder.BIG_ENDIAN)
        header.putInt(ShpRecordReader.FILE_MAGIC)
        repeat(5) { header.putInt(0) }
        header.putInt(0)                       // file length（读取端不看）
        header.putInt(1000)                    // version
        header.putInt(1)                       // shape type
        out.write(header.array())
        contents.forEachIndexed { index, content ->
            val recordHeader = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
            recordHeader.putInt(index + 1)
            recordHeader.putInt(content.size / 2)
            out.write(recordHeader.array())
            out.write(content)
        }
        return out.toByteArray()
    }

    @Test
    fun yieldsRecordsWithAbsoluteContentOffsets() {
        val point = pointContent(110.25, 29.5)
        val line = polylineContent(110.0, 29.0, 110.1, 29.1)
        val bytes = shpWith(point, line)

        val records = ShpRecordReader.records(ByteArrayInputStream(bytes)).toList()

        assertEquals(2, records.size)
        assertEquals(0, records[0].index)
        assertEquals(1, records[1].index)
        // 第一条 content 紧跟 100B 文件头 + 8B 记录头
        assertEquals(108L, records[0].offset)
        // 第二条 = 108 + 20 + 8
        assertEquals(136L, records[1].offset)
        assertArrayEquals(point, records[0].content)
        assertArrayEquals(line, records[1].content)
    }

    @Test
    fun stopsQuietlyWhenLastRecordIsTruncated() {
        val point = pointContent(110.0, 29.0)
        val line = polylineContent(110.0, 29.0, 110.1, 29.1)
        val full = shpWith(point, line)
        // 截掉最后 4 字节：第二条记录头声明 80B，但只够 76B
        val truncated = full.copyOf(full.size - 4)

        val records = ShpRecordReader.records(ByteArrayInputStream(truncated)).toList()

        assertEquals(1, records.size)
        assertArrayEquals(point, records[0].content)
    }

    @Test
    fun badMagicYieldsEmptySequence() {
        val bytes = ByteArray(100) // magic 全 0
        assertTrue(ShpRecordReader.records(ByteArrayInputStream(bytes)).toList().isEmpty())
    }

    @Test
    fun emptyStreamYieldsEmptySequence() {
        assertTrue(ShpRecordReader.records(ByteArrayInputStream(ByteArray(0))).toList().isEmpty())
    }

    @Test
    fun readAtReturnsExactContentSlice() {
        val point = pointContent(110.25, 29.5)
        val line = polylineContent(110.0, 29.0, 110.1, 29.1)
        val file = File.createTempFile("shp_reader", ".shp").apply {
            writeBytes(shpWith(point, line))
            deleteOnExit()
        }

        assertArrayEquals(point, ShpRecordReader.readAt(file, 108L, point.size))
        assertArrayEquals(line, ShpRecordReader.readAt(file, 136L, line.size))
    }

    @Test
    fun readAtRejectsOutOfRangeAndBadLength() {
        val file = File.createTempFile("shp_reader_bad", ".shp").apply {
            writeBytes(shpWith(pointContent(110.0, 29.0)))
            deleteOnExit()
        }

        assertNull(ShpRecordReader.readAt(file, -1L, 20))
        assertNull(ShpRecordReader.readAt(file, 108L, 0))
        assertNull(ShpRecordReader.readAt(file, 108L, Int.MAX_VALUE))
        assertNull(ShpRecordReader.readAt(file, 10_000L, 20))
    }

    @Test
    fun readAtRejectsMissingFile() {
        val missing = File("definitely-not-exists-${System.nanoTime()}.shp")
        assertNull(ShpRecordReader.readAt(missing, 108L, 20))
    }
}
