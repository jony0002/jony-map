package com.example.xiaofucamera.core.layer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** bbox 查询纯规则单测（块2a-2 §5.3：Q-01 ~ Q-03）。 */
class LayerCacheQueryTest {

    private fun feat(fid: Int, minX: Double, minY: Double, maxX: Double, maxY: Double) =
        CachedFeatureRef(fid, minX, minY, maxX, maxY, offset = fid * 100, contentLen = 20)

    @Test
    fun `Q-01 bbox 相交边界 包含 相离 零面积不丢`() {
        val box = feat(0, 0.0, 0.0, 10.0, 10.0)
        val b1 = LayerCacheQuery.normalize(10.0, 0.0, 20.0, 10.0)!!
        assertTrue("相接算命中", LayerCacheQuery.intersects(box, b1))
        assertTrue("包含", LayerCacheQuery.intersects(box, LayerCacheQuery.normalize(2.0, 2.0, 3.0, 3.0)!!))
        assertTrue("相交", LayerCacheQuery.intersects(box, LayerCacheQuery.normalize(-5.0, -5.0, 5.0, 5.0)!!))
        assertFalse("相离", LayerCacheQuery.intersects(box, LayerCacheQuery.normalize(20.0, 20.0, 30.0, 30.0)!!))
        val point = feat(1, 5.0, 5.0, 5.0, 5.0)
        assertTrue("零面积要素被包含", LayerCacheQuery.intersects(point, LayerCacheQuery.normalize(0.0, 0.0, 10.0, 10.0)!!))
        assertTrue("零面积查询点命中", LayerCacheQuery.intersects(box, LayerCacheQuery.normalize(5.0, 5.0, 5.0, 5.0)!!))
        assertFalse("零面积查询点在外部", LayerCacheQuery.intersects(box, LayerCacheQuery.normalize(50.0, 50.0, 50.0, 50.0)!!))
    }

    @Test
    fun `Q-02 入参反向自动规范化 NaN与无限返回空`() {
        val normalized = LayerCacheQuery.normalize(10.0, 20.0, 0.0, 5.0)
        assertNotNull(normalized)
        assertEquals(0.0, normalized!!.minX, 0.0)
        assertEquals(5.0, normalized.minY, 0.0)
        assertEquals(10.0, normalized.maxX, 0.0)
        assertEquals(20.0, normalized.maxY, 0.0)
        assertNull(LayerCacheQuery.normalize(Double.NaN, 0.0, 1.0, 1.0))
        assertNull(LayerCacheQuery.normalize(0.0, Double.POSITIVE_INFINITY, 1.0, 1.0))
        assertNull(LayerCacheQuery.normalize(0.0, 0.0, Double.NEGATIVE_INFINITY, 1.0))
        // 入参非法 → 查询按空结果处理（不放行）
        assertNull(LayerCacheQuery.normalize(Double.NaN, Double.NaN, Double.NaN, Double.NaN))
    }

    @Test
    fun `Q-03 结果按 fid 升序 且外扩预筛后精确过滤与暴力扫描一致`() {
        val features = listOf(
            feat(5, 100.0, 30.0, 100.000001, 30.000001),
            feat(1, 99.0, 29.0, 101.0, 31.0),
            feat(3, 100.5, 30.5, 100.6, 30.6),
            feat(2, 120.0, 40.0, 121.0, 41.0),
        )
        val bbox = LayerCacheQuery.normalize(100.0, 30.0, 100.5, 30.5)!!
        val sorted = LayerCacheQuery.filterSorted(features.reversed(), bbox)
        assertEquals(listOf(1, 3, 5), sorted.map { it.fid })
        // 模拟 R-tree：外扩预筛（float 精度）+ double 精确过滤 == 暴力扫描
        val exp = LayerCacheQuery.expandForRtree(bbox)
        assertTrue(exp.minX <= bbox.minX && exp.maxX >= bbox.maxX && exp.minY <= bbox.minY && exp.maxY >= bbox.maxY)
        val candidates = features.filter { LayerCacheQuery.intersects(it, exp) }
        val viaRtree = LayerCacheQuery.filterSorted(candidates, bbox)
        assertEquals(LayerCacheQuery.filterSorted(features, bbox), viaRtree)
        // 阈值边界：位于 100.000001 的点在扩大后的浮点窗口内仍被精确过滤保留
        assertTrue(viaRtree.any { it.fid == 5 })
    }
}
