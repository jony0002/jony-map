package com.example.xiaofucamera.core.geom

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.MapFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 点选预筛用的包围盒（r55d）。
 *
 * 这组用例守两件事：
 * 1. **口径**：`[minLon, minLat, maxLon, maxLat]`，经度在前（与 `SpotGeometryStore.bbox` 一致）；
 * 2. **含边界**：点在 MBR 边上必须算"可能命中"——排掉它就是把边界上的点击判成没点中。
 */
class FeatureBboxTest {

    @Test
    fun computesMinMaxInLonLatOrder() {
        val box = FeatureBbox.of(
            listOf(
                GeoCoordinate(29.0, 110.0),
                GeoCoordinate(30.0, 111.0),
                GeoCoordinate(28.5, 110.5),
            )
        )
        assertNotNull(box)
        // [minLon, minLat, maxLon, maxLat]
        assertEquals(110.0, box!![0], 0.0)
        assertEquals(28.5, box[1], 0.0)
        assertEquals(111.0, box[2], 0.0)
        assertEquals(30.0, box[3], 0.0)
    }

    @Test
    fun emptyGeometryHasNoBox() {
        assertNull(FeatureBbox.of(emptyList()))
    }

    @Test
    fun nonFiniteCoordinatesAreIgnored() {
        val box = FeatureBbox.of(
            listOf(
                GeoCoordinate(Double.NaN, 110.0),
                GeoCoordinate(29.0, 111.0),
            )
        )
        assertNotNull(box)
        assertEquals(29.0, box!![1], 0.0)
        assertEquals(111.0, box[0], 0.0)
        assertNull("全是非法坐标时不该给出一个假盒子", FeatureBbox.of(listOf(GeoCoordinate(Double.NaN, Double.NaN))))
    }

    @Test
    fun containsIsInclusiveOnEveryEdge() {
        val box = doubleArrayOf(110.0, 29.0, 111.0, 30.0)
        assertTrue(FeatureBbox.contains(box, 29.5, 110.5))
        // 四条边（含四个角）
        assertTrue(FeatureBbox.contains(box, 29.0, 110.5))
        assertTrue(FeatureBbox.contains(box, 30.0, 110.5))
        assertTrue(FeatureBbox.contains(box, 29.5, 110.0))
        assertTrue(FeatureBbox.contains(box, 29.5, 111.0))
        assertTrue(FeatureBbox.contains(box, 29.0, 110.0))
    }

    @Test
    fun containsRejectsOutsidePoints() {
        val box = doubleArrayOf(110.0, 29.0, 111.0, 30.0)
        assertFalse(FeatureBbox.contains(box, 29.5, 109.999))
        assertFalse(FeatureBbox.contains(box, 30.001, 110.5))
    }

    @Test
    fun malformedBoxFailsOpen() {
        // 形状不对时放行：宁可多算一次射线法，也不能把命中漏掉
        assertTrue(FeatureBbox.contains(doubleArrayOf(), 0.0, 0.0))
    }

    @Test
    fun featureCachesBoxAndRecomputesAfterCopy() {
        val feature = MapFeature(
            name = "f",
            type = FeatureType.POLYGON,
            coordinates = listOf(
                GeoCoordinate(29.0, 110.0),
                GeoCoordinate(30.0, 111.0),
                GeoCoordinate(29.5, 110.5),
            ),
        )
        val first = feature.bbox()
        assertNotNull(first)
        assertTrue("同一实例应复用缓存（同一数组对象）", first === feature.bbox())

        // copy() 出新要素后必须按新几何重算，不能继承旧盒子
        val moved = feature.copy(
            coordinates = listOf(
                GeoCoordinate(40.0, 120.0),
                GeoCoordinate(41.0, 121.0),
                GeoCoordinate(40.5, 120.5),
            )
        )
        val box = moved.bbox()!!
        assertEquals(120.0, box[0], 0.0)
        assertEquals(40.0, box[1], 0.0)
    }
}
