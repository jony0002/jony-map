package com.example.xiaofucamera.data.spot

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * r30 根因回归锁：**点要素的原始环必须能读出来**。
 *
 * 缺陷原貌：`parseFirstRing` 在函数入口统一 `if (content.size < 44) return null`，
 * 而一条 Point 记录内容固定 20 字节（shapeType 4 + X 8 + Y 8）——点永远到不了
 * 下面的 Point 分支，`originalRing` 恒为 null，连带状态栏量测/坐标恒空、
 * 几何类型停在 UNKNOWN 套面模板（面积/周长/更多）。
 *
 * 本测试用**真实二进制 .shp 记录**（不是内存合成环）压这条链，改回去必红。
 */
class SpotGeometryStorePointRingTest {

    // ---------- .shp 构造工具 ----------

    /** 100 字节文件头 + 8 字节记录头 + 内容（记录头只写占位，解析不用）。 */
    private fun shpWithOneRecord(content: ByteArray): File {
        val bos = ByteArrayOutputStream()
        bos.write(ByteArray(100))
        val recHeader = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
        recHeader.putInt(1) // 记录号
        recHeader.putInt(content.size / 2) // 内容长度（16 位字）
        bos.write(recHeader.array())
        bos.write(content)
        val f = File.createTempFile("jony_point_", ".shp")
        f.deleteOnExit()
        f.writeBytes(bos.toByteArray())
        return f
    }

    /** Point 记录内容：20 字节。 */
    private fun pointContent(lon: Double, lat: Double): ByteArray {
        val b = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(1) // shapeType = Point
        b.putDouble(lon)
        b.putDouble(lat)
        return b.array()
    }

    /** Polygon 记录内容：闭合方环（4 点），44 + 4·parts + 16·points 字节。 */
    private fun polygonContent(lon: Double, lat: Double, d: Double): ByteArray {
        val pts = listOf(
            lon to lat, lon + d to lat, lon + d to lat + d, lon to lat + d
        )
        val b = ByteBuffer.allocate(44 + 4 + pts.size * 16).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(5) // shapeType = Polygon
        b.putDouble(lon); b.putDouble(lat); b.putDouble(lon + d); b.putDouble(lat + d) // bbox
        b.putInt(1) // numParts
        b.putInt(pts.size) // numPoints
        b.putInt(0) // parts[0] = 0
        pts.forEach { (x, y) ->
            b.putDouble(x); b.putDouble(y)
        }
        return b.array()
    }

    private fun storeFor(
        file: File,
        contentLen: Int,
        ring: FloatArray,
        shapeType: Int,
        lon: Double,
        lat: Double,
    ) = SpotGeometryStore(
        featureCount = 1,
        rings = listOf<FloatArray?>(ring),
        mbrs = listOf<FloatArray?>(floatArrayOf(lon.toFloat(), lat.toFloat(), lon.toFloat(), lat.toFloat())),
        centroids = doubleArrayOf(lon, lat),
        recordOffsets = intArrayOf(100), // 记录头起点（解析内部再 +8 跳过记录头）
        recordContentLens = intArrayOf(contentLen),
        shpPath = file.absolutePath,
        prjWkt = null, // 已是经纬度：不做投影变换，便于断言绝对值
        shapeType = shapeType,
    )

    // ---------- 用例 ----------

    @Test
    fun `点记录 20 字节也能读出原始环`() {
        val content = pointContent(114.512345, 29.401234)
        assertEquals("Point 记录内容必须是 20 字节", 20, content.size)
        val file = shpWithOneRecord(content)
        val store = storeFor(
            file, content.size,
            floatArrayOf(114.512345f, 29.401234f), shapeType = 1,
            lon = 114.512345, lat = 29.401234,
        )

        val ring = store.originalRing(0)

        assertNotNull("修复前这里恒为 null（入口 44 字节守卫误杀点记录）", ring)
        assertEquals(1, ring!!.size)
        assertEquals(29.401234, ring[0].latitude, 1e-9)
        assertEquals(114.512345, ring[0].longitude, 1e-9)
    }

    @Test
    fun `面记录仍按 parts 解析 长度守卫改动不影响面`() {
        val content = polygonContent(114.0, 29.0, 0.001)
        val file = shpWithOneRecord(content)
        val store = storeFor(
            file, content.size,
            floatArrayOf(114f, 29f, 114.001f, 29f, 114.001f, 29.001f, 114f, 29.001f),
            shapeType = 5, lon = 114.0, lat = 29.0,
        )

        val ring = store.originalRing(0)

        assertNotNull(ring)
        assertEquals(4, ring!!.size)
        assertEquals(29.0, ring[0].latitude, 1e-9)
        assertEquals(114.0, ring[0].longitude, 1e-9)
    }

    @Test
    fun `不支持的类型仍返回 null`() {
        val b = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(31) // 未支持的几何类型
        b.putDouble(114.0)
        b.putDouble(29.0)
        val file = shpWithOneRecord(b.array())
        val store = storeFor(
            file, 20, floatArrayOf(114f, 29f), shapeType = 31, lon = 114.0, lat = 29.0
        )

        assertNull(store.originalRing(0))
    }

    @Test
    fun `点要素的量测链路口径 单点环取坐标`() {
        // 与 MapScreen 调用点同源：内存环（size=2）→ (lat, lon)，无需读文件
        val store = storeFor(
            shpWithOneRecord(pointContent(114.5, 29.4)), 20,
            floatArrayOf(114.5f, 29.4f), shapeType = 1, lon = 114.5, lat = 29.4,
        )
        val (lat, lon) = com.example.xiaofucamera.core.SpotGeometryReadRules
            .pointOf(store.ringArray(0))!!
        assertEquals(29.4, lat, 1e-6)
        assertEquals(114.5, lon, 1e-6)
    }
}
