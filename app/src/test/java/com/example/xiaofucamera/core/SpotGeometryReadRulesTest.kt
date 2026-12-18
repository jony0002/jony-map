package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * r30：选中要素几何读取口径。
 *
 * 起因回归——点图层状态栏显示「层名 + id + 量测中… + 更多」且坐标为空：
 * 点要素的原始环读不出来（`parseFirstRing` 入口长度守卫挡掉 20 字节点记录），
 * 几何类型又只在读环成功后才赋值，于是停在 UNKNOWN → 套面模板。
 *
 * 这里锁住两件事：点是**同步取内存单点**、点**不进量测**。
 */
class SpotGeometryReadRulesTest {

    @Test
    fun `单点环取坐标为纬度在前`() {
        // ring 布局：2i=lon, 2i+1=lat
        val ring = floatArrayOf(114.512345f, 29.401234f)
        val (lat, lon) = SpotGeometryReadRules.pointOf(ring)!!
        assertEquals(29.401234, lat, 1e-6)
        assertEquals(114.512345, lon, 1e-6)
    }

    @Test
    fun `非单点环不当作点`() {
        // 面/线环（≥6 个 float）必须返回 null，避免把面锚点误当点坐标
        assertNull(SpotGeometryReadRules.pointOf(floatArrayOf(1f, 2f, 3f, 4f, 5f, 6f)))
        assertNull(SpotGeometryReadRules.pointOf(floatArrayOf(1f)))
        assertNull(SpotGeometryReadRules.pointOf(null))
        assertNull(SpotGeometryReadRules.pointOf(floatArrayOf()))
    }
}
