package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** WKB 编解码往返（T-D04：ISO WKB 无 GPKG 头，EPSG:4490 语义=经纬度直存）。 */
class WkbCodecTest {

    private val ring = listOf(
        GeoCoordinate(30.0, 114.0),
        GeoCoordinate(30.0, 115.0),
        GeoCoordinate(31.0, 115.0),
        GeoCoordinate(31.0, 114.0),
        GeoCoordinate(30.0, 114.0),
    )

    @Test
    fun `T-D04 Point 往返`() {
        val wkb = WkbCodec.encode(FeatureType.POINT, listOf(GeoCoordinate(30.5, 114.5)))
        assertNotNull(wkb)
        val (type, coords) = WkbCodec.decode(wkb!!)!!
        assertEquals(FeatureType.POINT, type)
        assertEquals(1, coords.size)
        assertEquals(114.5, coords[0].longitude, 1e-12)
        assertEquals(30.5, coords[0].latitude, 1e-12)
    }

    @Test
    fun `T-D04 LineString 往返`() {
        val line = listOf(
            GeoCoordinate(30.0, 114.0), GeoCoordinate(30.1, 114.1), GeoCoordinate(30.2, 114.2),
        )
        val wkb = WkbCodec.encode(FeatureType.LINE, line)!!
        val (type, coords) = WkbCodec.decode(wkb)!!
        assertEquals(FeatureType.LINE, type)
        assertEquals(3, coords.size)
        assertArrayEquals(line.map { it.longitude }.toDoubleArray(), coords.map { it.longitude }.toDoubleArray(), 1e-12)
        assertArrayEquals(line.map { it.latitude }.toDoubleArray(), coords.map { it.latitude }.toDoubleArray(), 1e-12)
    }

    @Test
    fun `T-D04 Polygon 往返（未闭合输入自动闭合）`() {
        val open = ring.dropLast(1)
        val wkb = WkbCodec.encode(FeatureType.POLYGON, open)!!
        val (type, coords) = WkbCodec.decode(wkb)!!
        assertEquals(FeatureType.POLYGON, type)
        assertEquals(5, coords.size) // 4 顶点 + 闭合点
        assertEquals(coords.first().longitude, coords.last().longitude, 1e-12)
        assertEquals(coords.first().latitude, coords.last().latitude, 1e-12)
    }

    @Test
    fun `T-D04 ISO WKB 无 GPKG 8 字节头`() {
        val wkb = WkbCodec.encode(FeatureType.POINT, listOf(GeoCoordinate(0.0, 0.0)))!!
        assertFalse(String(wkb, 0, 2, Charsets.US_ASCII) == "GP") // GPKG magic 不在主库 WKB
        // XDR 大端：首字节 byteOrder=0，第 2..5 字节几何类型（Point=1，大端低字节在末位）
        assertEquals(0, wkb[0].toInt())
        assertEquals(0, wkb[1].toInt()); assertEquals(0, wkb[2].toInt()); assertEquals(0, wkb[3].toInt())
        assertEquals(1, wkb[4].toInt())
    }

    @Test
    fun `T-D04 空几何与不足要素返回 null（导入侧跳过口径）`() {
        assertNull(WkbCodec.encode(FeatureType.POINT, emptyList()))
        assertNull(WkbCodec.encode(FeatureType.LINE, listOf(GeoCoordinate(0.0, 0.0))))
        assertNull(WkbCodec.encode(FeatureType.POLYGON, listOf(GeoCoordinate(0.0, 0.0))))
        assertNull(WkbCodec.decode(byteArrayOf(1, 2, 3)))
    }

    @Test
    fun `T-D04 大量坐标往返一致（批量导入代表性）`() {
        val pts = (0 until 1000).map { GeoCoordinate(30.0 + it * 0.001, 114.0 + it * 0.001) }
        val wkb = WkbCodec.encode(FeatureType.LINE, pts)!!
        val (_, back) = WkbCodec.decode(wkb)!!
        assertEquals(pts.size, back.size)
        assertEquals(pts.last().longitude, back.last().longitude, 1e-12)
    }
}
