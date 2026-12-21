package com.example.xiaofucamera.data.layer

import com.example.xiaofucamera.data.parser.shp.ShpRecordReader
import com.example.xiaofucamera.testsupport.ShpTestFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** 要素 bbox/偏移索引器单测（块2a-2 §5.4：E-01 ~ E-05）。 */
class LayerFeatureIndexerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `E-01 点线面 offset 与 contentLen 与 ShpRecordReader 一致`() {
        val pointShp = File(tmp.newFolder("p"), "p.shp")
        ShpTestFiles.writeShpPoints(pointShp, listOf(120.0 to 30.0, 120.1 to 30.1))
        val lineShp = File(tmp.newFolder("l"), "l.shp")
        ShpTestFiles.writeShpPolyline(
            lineShp,
            listOf(listOf(120.0 to 30.0, 121.0 to 31.0), listOf(119.0 to 29.0, 119.5 to 29.5)),
        )
        val polyShp = File(tmp.newFolder("a"), "a.shp")
        ShpTestFiles.writeShpPolygon(
            polyShp,
            listOf(
                listOf(120.0 to 30.0, 120.0 to 31.0, 121.0 to 31.0, 121.0 to 30.0, 120.0 to 30.0),
                listOf(122.0 to 32.0, 122.0 to 33.0, 123.0 to 33.0, 123.0 to 32.0, 122.0 to 32.0),
            ),
        )

        for (shp in listOf(pointShp, lineShp, polyShp)) {
            val records = FileInputStream(shp).use { ShpRecordReader.records(it, shp.name).toList() }
            val indexed = LayerFeatureIndexer.index(shp)
            assertEquals("${shp.name} 记录数", records.size, indexed.features.size)
            assertEquals(records.size, indexed.recordCount)
            assertFalse(indexed.truncated)
            assertEquals(0, indexed.skippedNoBbox)
            for (i in records.indices) {
                val rec = records[i]
                val f = indexed.features[i]
                assertEquals("fid", i, f.fid)
                assertEquals("offset=${shp.name}#$i", rec.offset - 8L, f.offset.toLong())
                assertEquals("contentLen=${shp.name}#$i", rec.content.size, f.contentLen)
            }
            // 首条记录头恒在 100 字节处
            assertEquals(100, indexed.features.first().offset)
        }
    }

    @Test
    fun `E-02 bbox 等于记录坐标范围`() {
        val pointShp = File(tmp.newFolder("p2"), "p2.shp")
        ShpTestFiles.writeShpPoints(pointShp, listOf(120.0 to 30.0, 120.1 to 30.1))
        val points = LayerFeatureIndexer.index(pointShp).features
        assertEquals(120.0, points[0].minX, 0.0)
        assertEquals(30.0, points[0].minY, 0.0)
        assertEquals(120.0, points[0].maxX, 0.0)
        assertEquals(30.0, points[0].maxY, 0.0)
        assertEquals(120.1, points[1].maxX, 1e-9)
        assertEquals(30.1, points[1].maxY, 1e-9)

        val lineShp = File(tmp.newFolder("l2"), "l2.shp")
        ShpTestFiles.writeShpPolyline(lineShp, listOf(listOf(120.0 to 30.0, 121.5 to 31.25)))
        val line = LayerFeatureIndexer.index(lineShp).features.single()
        assertEquals(120.0, line.minX, 0.0)
        assertEquals(30.0, line.minY, 0.0)
        assertEquals(121.5, line.maxX, 0.0)
        assertEquals(31.25, line.maxY, 0.0)

        val polyShp = File(tmp.newFolder("a2"), "a2.shp")
        ShpTestFiles.writeShpPolygon(
            polyShp,
            listOf(listOf(120.0 to 30.0, 120.0 to 32.0, 123.0 to 32.0, 123.0 to 30.0, 120.0 to 30.0)),
        )
        val poly = LayerFeatureIndexer.index(polyShp).features.single()
        assertEquals(120.0, poly.minX, 0.0)
        assertEquals(30.0, poly.minY, 0.0)
        assertEquals(123.0, poly.maxX, 0.0)
        assertEquals(32.0, poly.maxY, 0.0)
    }

    @Test
    fun `E-03 空层 0 行不报错`() {
        val shp = File(tmp.newFolder("empty"), "empty.shp")
        ShpTestFiles.writeShpPoints(shp, emptyList())
        val result = LayerFeatureIndexer.index(shp)
        assertTrue(result.features.isEmpty())
        assertEquals(0, result.recordCount)
        assertFalse(result.truncated)
        assertEquals(0, result.skippedNoBbox)
    }

    @Test
    fun `E-04 截断安静停在完整记录 坏 magic 拒绝 NullShape 跳过不错位`() {
        val shp = File(tmp.newFolder("trunc"), "trunc.shp")
        ShpTestFiles.writeShpPoints(shp, listOf(120.0 to 30.0, 121.0 to 31.0))
        assertEquals(156L, shp.length())
        RandomAccessFile(shp, "rw").use { it.setLength(138L) }
        val truncated = LayerFeatureIndexer.index(shp)
        assertEquals(1, truncated.features.size)
        assertTrue(truncated.truncated)
        assertEquals(0, truncated.features[0].fid)

        val bad = File(tmp.newFolder("bad"), "bad.shp")
        bad.writeBytes(ByteArray(100))
        try {
            LayerFeatureIndexer.index(bad)
            fail("坏 magic 应拒绝")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message!!.contains("magic"))
        }

        // NullShape(0) 在首位：跳过该行但 fid 前进，后续点要素 fid=1
        val nullShp = File(tmp.newFolder("null"), "null.shp")
        val nullContent = ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(0).array()
        val pointContent = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(1).putDouble(120.0).putDouble(30.0).array()
        ShpTestFiles.writeShpRaw(nullShp, 1, listOf(nullContent, pointContent), listOf(120.0, 30.0))
        val mixed = LayerFeatureIndexer.index(nullShp)
        assertEquals(1, mixed.features.size)
        assertEquals(1, mixed.skippedNoBbox)
        assertEquals(1, mixed.features[0].fid)
    }

    @Test
    fun `E-05 不修改源 shp 字节与 mtime`() {
        val shp = File(tmp.newFolder("ro"), "ro.shp")
        ShpTestFiles.writeShpPoints(shp, listOf(120.0 to 30.0, 121.0 to 31.0, 122.0 to 32.0))
        shp.setLastModified(1_700_000_123_000L)
        val before = shp.readBytes()
        val mtimeBefore = shp.lastModified()
        val r1 = LayerFeatureIndexer.index(shp)
        val r2 = LayerFeatureIndexer.index(shp)
        assertEquals(3, r1.features.size)
        assertEquals(r1, r2)
        assertTrue(before.contentEquals(shp.readBytes()))
        assertEquals(mtimeBefore, shp.lastModified())
    }
}
