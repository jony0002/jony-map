package com.example.xiaofucamera.core.render

import com.example.xiaofucamera.domain.model.PointShape
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * r56c 几何与投影的纯函数测试。
 *
 * 这三个类决定「画在哪」——错了不是掉帧，是**图斑整体偏移/点被裁掉**，
 * 而且只在真机上看得出（模拟器 192MB 堆跑不了 1 万），所以必须在这里钉死。
 */
class RenderGeometryTest {

    // ---------------------------------------------------------------- GeoBounds

    @Test
    fun `expand 四边等距外扩`() {
        val b = GeoBounds(minLat = 10.0, minLon = 20.0, maxLat = 12.0, maxLon = 24.0)
        val e = b.expand(0.10)
        assertEquals(9.8, e.minLat, 1e-12)
        assertEquals(19.6, e.minLon, 1e-12)
        assertEquals(12.2, e.maxLat, 1e-12)
        assertEquals(24.4, e.maxLon, 1e-12)
    }

    @Test
    fun `零跨度视口外扩后仍包含原视口`() {
        val point = GeoBounds(29.6, 114.5, 29.6, 114.5)
        val e = point.expand(0.10)
        assertTrue(e.contains(29.6, 114.5))
        assertTrue(e.maxLat > e.minLat)
    }

    @Test
    fun `intersects 含边界且口径为经度在前`() {
        val b = GeoBounds(minLat = 0.0, minLon = 0.0, maxLat = 10.0, maxLon = 10.0)
        // [minLon, minLat, maxLon, maxLat]
        assertTrue(b.intersects(doubleArrayOf(-1.0, -1.0, 0.0, 0.0)))
        assertTrue(b.intersects(doubleArrayOf(10.0, 10.0, 20.0, 20.0)))
        assertTrue(b.intersects(doubleArrayOf(2.0, 2.0, 3.0, 3.0)))
        assertTrue(!b.intersects(doubleArrayOf(-5.0, -5.0, -0.01, -0.01)))
        assertTrue(!b.intersects(doubleArrayOf(10.01, 10.01, 20.0, 20.0)))
    }

    @Test
    fun `bbox 为 null 或形状不对时一律放行`() {
        val b = GeoBounds(0.0, 0.0, 1.0, 1.0)
        assertTrue(b.intersects(null))
        assertTrue(b.intersects(doubleArrayOf(1.0, 2.0)))
    }

    // ---------------------------------------------------------- MercatorProjector

    /** 造一个「100px / 度」的标定投影，锚点 (540, 1200)。 */
    private fun projector(lat0: Double = 29.6, lon0: Double = 114.5): MercatorProjector =
        MercatorProjector.calibrate(
            lat0 = lat0,
            lon0 = lon0,
            anchorX = 540.0,
            anchorY = 1200.0,
            probeX = 640.0,
            probeLonDelta = 1.0,
        ) ?: error("标定不该失败")

    @Test
    fun `经度方向线性且锚点落在锚点像素`() {
        val p = projector()
        val out = FloatArray(2)
        p.project(29.6, 114.5, out)
        assertEquals(540f, out[0], 1e-3f)
        assertEquals(1200f, out[1], 1e-3f)

        p.project(29.6, 115.5, out)
        assertEquals(640f, out[0], 1e-3f)

        p.project(29.6, 113.5, out)
        assertEquals(440f, out[0], 1e-3f)
    }

    @Test
    fun `纬度方向是墨卡托而非线性 - 高纬每度像素更多`() {        val p = projector(lat0 = 0.0, lon0 = 0.0)
        val out = FloatArray(2)
        p.project(0.0, 0.0, out)
        val y0 = out[1]
        p.project(1.0, 0.0, out)
        val dyAtEquator = kotlin.math.abs(y0 - out[1])
        p.project(59.0, 0.0, out)
        val y59 = out[1]
        p.project(60.0, 0.0, out)
        val dyAt60 = kotlin.math.abs(y59 - out[1])
        // 墨卡托缩放 = 1/cos(φ)：60°N 处约为赤道的 2 倍
        assertTrue("dyAt60=$dyAt60 dyAtEquator=$dyAtEquator", dyAt60 > dyAtEquator * 1.5f)
    }

    @Test
    fun `纬度递增时 y 递减`() {
        val p = projector()
        val out = FloatArray(2)
        p.project(29.0, 114.5, out)
        val south = out[1]
        p.project(30.0, 114.5, out)
        val north = out[1]
        assertTrue(north < south)
    }

    /**
     * 绝对量级钉子（r56c 首版回归）。
     *
     * 墨卡托是**等角**投影：在锚点纬度处，经/纬两个方向的像素尺度必须相等
     * （都等于 `pxPerDegLon / cos φ0`）。首版把纬度系数写成 `× π/180` 而不是
     * `× 180/π`，纬度被压缩 3283 倍，真机上所有图斑压成 1 像素高的横线，
     * 而下面的用例当时全绿——它们只断言了「单调」「高纬更多」这类相对性质。
     */
    @Test
    fun `锚点纬度处纬度尺度等于经度尺度除以 cos`() {
        val pxPerDeg = 100.0 // projector() 的标定：1 度 = 100px
        // 用 0.001° 的微元取导数：等角性只在锚点处逐点成立，
        // 跨 1° 时墨卡托自身的非线性会把 45° 处的比值拉到 1.1%（不是实现错）。
        val d = 0.001
        for (lat0 in listOf(0.0, 29.6, 45.0)) {
            val p = projector(lat0 = lat0, lon0 = 0.0)
            val out = FloatArray(2)
            p.project(lat0, 0.0, out)
            val y0 = out[1]
            p.project(lat0 + d, 0.0, out)
            val dy = kotlin.math.abs(y0 - out[1]).toDouble()
            val expected = pxPerDeg / kotlin.math.cos(Math.toRadians(lat0)) * d
            assertEquals("lat0=$lat0 dy=$dy expected=$expected", expected, dy, expected * 0.01)
        }
    }

    @Test
    fun `小范围图斑不会在纬度方向压平`() {
        // 0.001 度 ≈ 111m：正确实现下 100px/度 的投影约 0.115px；
        // 首版（压缩 3283 倍）只有 3.5e-6px，任何多边形都会退化成一条线。
        val p = projector(lat0 = 29.6, lon0 = 114.5)
        val out = FloatArray(2)
        p.project(29.600, 114.5, out)
        val y0 = out[1]
        p.project(29.601, 114.5, out)
        val dy = kotlin.math.abs(y0 - out[1])
        assertTrue("dy=$dy 应约 0.115px", dy > 0.1f && dy < 0.13f)
    }

    @Test
    fun `极点附近钳到 85 度不产生 NaN`() {
        val p = projector(lat0 = 0.0, lon0 = 0.0)
        val out = FloatArray(2)
        p.project(89.9, 0.0, out)
        assertTrue(out[1].isFinite())
        p.project(-89.9, 0.0, out)
        assertTrue(out[1].isFinite())
    }

    @Test
    fun `标定失败返回 null 而不是抛异常`() {
        assertNull(MercatorProjector.calibrate(29.6, 114.5, 540.0, 1200.0, 640.0, 0.0))
        assertNull(MercatorProjector.calibrate(29.6, 114.5, 540.0, 1200.0, 540.0, 1.0))
        assertNull(MercatorProjector.calibrate(Double.NaN, 114.5, 540.0, 1200.0, 640.0, 1.0))
        assertNotNull(MercatorProjector.calibrate(29.6, 114.5, 540.0, 1200.0, 640.0, 1.0))
    }

    @Test
    fun `经度反算与正投影互逆`() {
        val p = projector()
        val out = FloatArray(2)
        p.project(29.6, 115.0, out)
        assertEquals(115.0, p.longitudeAt(out[0]), 1e-9)
    }

    // ------------------------------------------------------- PointShapeGeometry

    @Test
    fun `方形点四顶点以中心对称`() {
        val v = PointShapeGeometry.vertices(PointShape.SQUARE, 100f, 200f, 10f)
        assertEquals(8, v.size)
        assertEquals(90f, v[0], 1e-6f)
        assertEquals(190f, v[1], 1e-6f)
        assertEquals(110f, v[2], 1e-6f)
        assertEquals(210f, v[7], 1e-6f)
    }

    @Test
    fun `长方形点高宽比 0_6`() {
        val v = PointShapeGeometry.vertices(PointShape.RECTANGLE, 0f, 0f, 10f)
        // 宽 20（x 从 -10 到 10），高 12（y 从 -6 到 6）
        assertEquals(-10f, v[0], 1e-6f)
        assertEquals(-6f, v[1], 1e-6f)
        assertEquals(10f, v[4], 1e-6f)
        assertEquals(6f, v[5], 1e-6f)
    }

    @Test
    fun `三角点尖朝上且底边在下`() {
        val v = PointShapeGeometry.vertices(PointShape.TRIANGLE, 0f, 0f, 10f)
        assertEquals(0f, v[0], 1e-6f)
        assertEquals(-10f, v[1], 1e-6f)
        assertEquals(5f, v[3], 1e-6f)
    }

    @Test
    fun `圆与图标没有多边形顶点`() {
        assertEquals(0, PointShapeGeometry.vertices(PointShape.CIRCLE, 0f, 0f, 10f).size)
        assertEquals(0, PointShapeGeometry.vertices(PointShape.ICON, 0f, 0f, 10f).size)
    }
}
