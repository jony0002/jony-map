package com.example.xiaofucamera.core.geom

import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JTS 点面判定（相机页/地图页图斑命中的算法底座）。
 *
 * 这些断言同时钉住三件容易"改坏又没人发现"的事：
 * 1. **算法来源是 JTS**：边界点算命中（`covers` 语义）——手写射线法在边界上
 *    通常返回 false 或未定义，本测试会红；
 * 2. 凹多边形不按凸包近似：L 形缺口里的点必须判"不在"；
 * 3. 退化/空环不崩、不误判（点选是热路径，异常会直接闪退）。
 */
class JtsPointInPolygonTest {

    private fun ring(vararg lonLat: Double): List<GeoCoordinate> {
        require(lonLat.size % 2 == 0)
        return (0 until lonLat.size / 2).map {
            GeoCoordinate(latitude = lonLat[it * 2 + 1], longitude = lonLat[it * 2])
        }
    }

    // 100°E~101°E / 30°N~31°N 的方块（不带闭合尾点）
    private val square = ring(
        100.0, 30.0,
        101.0, 30.0,
        101.0, 31.0,
        100.0, 31.0,
    )

    @Test
    fun inside_and_outside() {
        assertTrue(JtsPointInPolygon.isInside(square, latitude = 30.5, longitude = 100.5))
        assertFalse(JtsPointInPolygon.isInside(square, latitude = 30.5, longitude = 102.0))
        assertFalse(JtsPointInPolygon.isInside(square, latitude = 32.0, longitude = 100.5))
    }

    @Test
    fun boundaryCountsAsHit() {
        // 四个角 + 四条边中点：covers 语义下都算命中（外业点在田埂上不该判"没命中"）
        assertTrue(JtsPointInPolygon.isInside(square, latitude = 30.0, longitude = 100.0))
        assertTrue(JtsPointInPolygon.isInside(square, latitude = 31.0, longitude = 101.0))
        assertTrue(JtsPointInPolygon.isInside(square, latitude = 30.5, longitude = 100.0))
        assertTrue(JtsPointInPolygon.isInside(square, latitude = 30.0, longitude = 100.5))
    }

    @Test
    fun concaveNotchIsOutside() {
        // L 形：缺角在**右下**（x 100.5~101 / y 30~30.5）——
        // 顶点走向 底(左半) → 上 → 右 → 上 → 顶 → 左边，包围的是"左列 + 右上块"
        val lShape = ring(
            100.0, 30.0,
            100.5, 30.0,
            100.5, 30.5,
            101.0, 30.5,
            101.0, 31.0,
            100.0, 31.0,
        )
        // 左列内部
        assertTrue(JtsPointInPolygon.isInside(lShape, latitude = 30.2, longitude = 100.2))
        // 右上块内部
        assertTrue(JtsPointInPolygon.isInside(lShape, latitude = 30.9, longitude = 100.9))
        // 缺角内（落在外接矩形里，但不属于多边形）——凸包近似会误判为命中
        assertFalse(JtsPointInPolygon.isInside(lShape, latitude = 30.2, longitude = 100.9))
        assertFalse(JtsPointInPolygon.isInside(lShape, latitude = 31.1, longitude = 100.9))
    }

    @Test
    fun closedAndOpenRingsAgree() {
        val closed = square + square.first()
        assertTrue(JtsPointInPolygon.isInside(closed, latitude = 30.5, longitude = 100.5))
        assertFalse(JtsPointInPolygon.isInside(closed, latitude = 32.0, longitude = 100.5))
    }

    @Test
    fun degenerateRingReturnsFalseWithoutThrowing() {
        assertFalse(JtsPointInPolygon.isInside(emptyList(), 30.0, 100.0))
        assertFalse(JtsPointInPolygon.isInside(ring(100.0, 30.0, 100.1, 30.1), 30.0, 100.0))
        // 全部点重合：面积 0，JTS 会抛 TopologyException，必须被兜成 false
        val repeated = ring(100.0, 30.0, 100.0, 30.0, 100.0, 30.0)
        assertFalse(JtsPointInPolygon.isInside(repeated, 30.0, 100.0))
    }

    @Test
    fun floatRingOverloadMatchesListOverload() {
        // SpotGeometryStore 的简化环布局：2*i=lon, 2*i+1=lat
        val packed = floatArrayOf(100f, 30f, 101f, 30f, 101f, 31f, 100f, 31f)
        assertTrue(JtsPointInPolygon.isInside(packed, latitude = 30.5, longitude = 100.5))
        assertFalse(JtsPointInPolygon.isInside(packed, latitude = 30.5, longitude = 102.0))
        assertTrue(JtsPointInPolygon.isInside(packed, latitude = 30.0, longitude = 100.0))
        // 顶点不足（3 个点 = 6 个 float 才是最小环）
        assertFalse(
            JtsPointInPolygon.isInside(floatArrayOf(100f, 30f, 101f, 30f), 30.0, 100.5)
        )
    }
}
