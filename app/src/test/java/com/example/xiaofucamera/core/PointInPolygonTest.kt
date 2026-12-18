package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 点在多边形（射线法）与距离工具单测。
 */
class PointInPolygonTest {

    // 正方形环（不闭合末点也可）：lon 114.0~114.1, lat 29.6~29.7
    private val square = listOf(
        GeoCoordinate(29.6, 114.0),
        GeoCoordinate(29.6, 114.1),
        GeoCoordinate(29.7, 114.1),
        GeoCoordinate(29.7, 114.0)
    )

    @Test
    fun `正方形内部点判定为真`() {
        assertTrue(PointInPolygon.isInside(square, 29.65, 114.05))
    }

    @Test
    fun `正方形外部点判定为假`() {
        assertFalse(PointInPolygon.isInside(square, 29.8, 114.05))
        assertFalse(PointInPolygon.isInside(square, 29.65, 113.9))
    }

    @Test
    fun `凹多边形凹口处判定为假`() {
        // U 形（开口朝上）：凹口内(29.66)在外，U 体内在
        val uShape = listOf(
            GeoCoordinate(29.60, 114.00),
            GeoCoordinate(29.60, 114.10),
            GeoCoordinate(29.70, 114.10),
            GeoCoordinate(29.70, 114.06),
            GeoCoordinate(29.64, 114.06),
            GeoCoordinate(29.64, 114.04),
            GeoCoordinate(29.70, 114.04),
            GeoCoordinate(29.70, 114.00)
        )
        assertTrue(PointInPolygon.isInside(uShape, 29.62, 114.02)) // U 体左下
        assertFalse(PointInPolygon.isInside(uShape, 29.68, 114.05)) // 凹口
    }

    @Test
    fun `少于3个点的环一律为假`() {
        assertFalse(PointInPolygon.isInside(emptyList(), 29.65, 114.05))
        assertFalse(
            PointInPolygon.isInside(
                listOf(GeoCoordinate(29.6, 114.0), GeoCoordinate(29.7, 114.1)),
                29.65, 114.05
            )
        )
    }

    @Test
    fun `经纬度对重载使用GeoJSON顺序`() {
        assertTrue(PointInPolygon.isInside(square, 114.05 to 29.65))
        assertFalse(PointInPolygon.isInside(square, 114.05 to 29.80))
    }

    @Test
    fun `Haversine距离与已知值吻合`() {
        // 同一经度差 1 度纬度 ≈ 111.19km
        val d = PointInPolygon.distanceMeters(29.0, 114.0, 30.0, 114.0)
        assertEquals(111_194.9, d, 500.0)
        // 零距离
        assertEquals(0.0, PointInPolygon.distanceMeters(29.0, 114.0, 29.0, 114.0), 1e-9)
    }

    @Test
    fun `距离格式化分档`() {
        assertEquals("0m", PointInPolygon.formatDistance(0.4))
        assertEquals("850m", PointInPolygon.formatDistance(850.4))
        assertEquals("1km", PointInPolygon.formatDistance(1000.0))
        assertEquals("1.2km", PointInPolygon.formatDistance(1234.0))
        assertEquals("12km", PointInPolygon.formatDistance(12_040.0))
    }
}
