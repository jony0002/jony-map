package com.example.xiaofucamera.data.parser

import com.example.xiaofucamera.domain.model.FeatureType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * SHP 逐条流式读取（r55d）。
 *
 * 原来整文件 `readBytes()` 再按偏移切记录；现在改成"读 100 字节头 → 循环读 8 字节记录头
 * → 读 contentBytes"。这类改动最容易错的是**偏移/长度单位**（记录长度是 16-bit word，
 * 要 ×2），错了不会抛异常，只会解析出 0 个要素或者读出乱码坐标，所以用内存里造的
 * 最小 SHP 把"一个点记录"钉死。
 */
class ShpParserStreamTest {

    /** 最小 SHP：100 字节文件头（magic=9994 大端）+ 1 条 Point 记录。 */
    private fun singlePointShp(lon: Double, lat: Double): ByteArray {
        val out = ByteArrayOutputStream()
        val header = ByteBuffer.allocate(100).order(ByteOrder.BIG_ENDIAN)
        header.putInt(9994)          // file code
        header.putInt(0); header.putInt(0); header.putInt(0); header.putInt(0); header.putInt(0)
        header.putInt(0)             // file length（解析器不看）
        header.putInt(1000)          // version
        header.putInt(1)             // shape type = Point
        out.write(header.array())

        val content = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
        content.putInt(1)            // shapeType = Point
        content.putDouble(lon)
        content.putDouble(lat)

        val recordHeader = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
        recordHeader.putInt(1)       // record number
        recordHeader.putInt(10)      // content length = 10 words = 20 bytes
        out.write(recordHeader.array())
        out.write(content.array())
        return out.toByteArray()
    }

    @Test
    fun parsesSinglePointRecordFromStream() {
        val features = ShpParser.parse(ByteArrayInputStream(singlePointShp(110.25, 29.5)), "测试层")
        assertEquals(1, features.size)
        assertEquals(FeatureType.POINT, features[0].type)
        assertEquals("测试层-1", features[0].name)
        val c = features[0].coordinates.single()
        assertEquals(29.5, c.latitude, 0.0)
        assertEquals(110.25, c.longitude, 0.0)
    }

    @Test
    fun rejectsFileWithoutMagic() {
        val bytes = ByteArray(100) // magic 全 0
        assertTrue(ShpParser.parse(ByteArrayInputStream(bytes), "x").isEmpty())
    }

    @Test
    fun truncatedRecordStopsWithoutCrash() {
        // 记录头声明 20 字节内容，但只给 8 字节 → 必须安静停下（原来靠数组越界 break）
        val full = singlePointShp(110.0, 29.0)
        val truncated = full.copyOf(full.size - 10)
        assertTrue(ShpParser.parse(ByteArrayInputStream(truncated), "x").isEmpty())
    }

    @Test
    fun emptyStreamYieldsEmptyList() {
        assertTrue(ShpParser.parse(ByteArrayInputStream(ByteArray(0)), "x").isEmpty())
    }
}
