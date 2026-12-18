package com.example.xiaofucamera.core.geom

import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 点面判定的几何鲁棒性（v0.2.4 批复三·3：多段环 / 自相交 / 未闭合 / 退化）。
 *
 * 背景：真机报「idtest 三个图斑有一个点不中」。经查那是 ID 字段空值语义问题
 * （见 `KmlSpotIdResolverTest.spotId_fallsBackToFeatureName_whenFieldValueBlank`），
 * **不是**几何问题。但既然排查到了这里，就把几何边角案例的行为钉住，避免
 * 下次再靠"点一下试试"来判断：
 *
 * - 未闭合环：必须能用（导入数据首尾是否闭合不可控，JTS 硬要求闭合）；
 * - 自相交（bowtie）：JTS 能构造但 `covers` 不可靠/可能抛异常，修复策略是
 *   无效则 `buffer(0)` 规范化后重判；
 * - 退化（所有点重合、共线零面积）：返回 false 且不抛异常（点击热路径不许崩）；
 * - 边界点：算命中（用 `covers` 而非 `contains`，外业多半点在田埂上）。
 */
class JtsPointInPolygonRobustnessTest {

    private fun ring(vararg lonLat: Double) = (0 until lonLat.size / 2).map { i ->
        GeoCoordinate(latitude = lonLat[2 * i + 1], longitude = lonLat[2 * i])
    }

    /** 一个 1x1 的正方形（经度 119~119.01、纬度 29~29.01）。 */
    private val square = ring(
        119.00, 29.00,
        119.01, 29.00,
        119.01, 29.01,
        119.00, 29.01,
        119.00, 29.00,
    )

    @Test
    fun closedRing_insideAndOutside() {
        assertTrue(JtsPointInPolygon.isInside(square, 29.005, 119.005))
        assertFalse(JtsPointInPolygon.isInside(square, 29.5, 119.5))
    }

    @Test
    fun unclosedRing_stillWorks() {
        // 导入数据常不闭合；旧版本没补闭合点会抛 IllegalArgumentException 被吞成 false
        val open = square.dropLast(1)
        assertTrue(JtsPointInPolygon.isInside(open, 29.005, 119.005))
        assertFalse(JtsPointInPolygon.isInside(open, 29.5, 119.5))
    }

    @Test
    fun boundaryPoint_countsAsInside() {
        // 口径：covers（边界算命中），不是 contains
        assertTrue(JtsPointInPolygon.isInside(square, 29.005, 119.00))
        assertTrue(JtsPointInPolygon.isInside(square, 29.00, 119.00))
    }

    /**
     * 自接触环（顶点重复出现一次，JTS 判 `isValid == false`）：判定结果必须**符合预期**。
     *
     * 环：左下 → 中心 → 右下 → 右上 → 中心 → 左上 → 左下，中心点出现两次。
     * `buffer(0)` 会把它修成左右两个三角形（实测网格确认）。
     *
     * ⚠️ **诚实说明（变异验证发现）**：把规范化分支短路掉之后，这条用例仍然通过——
     * 因为 JTS 对无效几何的 `covers` 未定义行为在这个例子上碰巧给出了正确答案。
     * 也就是说本用例只保证"结果对"，**不能**作为"规范化分支生效"的证据；
     * 那个职责由 [degenerateRings_returnFalseWithoutThrowing]（短路后变红）和
     * [bowtieRing_repairKeepsOneLobeAndDropsTheOther]（短路后变红）承担。
     */
    @Test
    fun selfTouchRing_isRepairedByNormalization() {
        val selfTouch = ring(
            119.000, 29.000,
            119.005, 29.005,
            119.010, 29.000,
            119.010, 29.010,
            119.005, 29.005,
            119.000, 29.010,
            119.000, 29.000,
        )
        // 两个三角形各自的内部点都必须命中——修复前（对无效几何直接 covers）这里不可靠
        assertTrue("左三角内部", JtsPointInPolygon.isInside(selfTouch, 29.008, 119.001))
        assertTrue("右三角内部", JtsPointInPolygon.isInside(selfTouch, 29.008, 119.009))
        // 两三角之间的空档不能命中（规范化不能把判定放大成"整块命中"）
        assertFalse("中间空档", JtsPointInPolygon.isInside(selfTouch, 29.009, 119.005))
        assertFalse(JtsPointInPolygon.isInside(selfTouch, 29.5, 119.5))
    }

    /**
     * 经典 bowtie（两个三角形绕向相反）。
     *
     * 实测 JTS 1.19（2026-11-30）：原始 `area == 0`、`isValid == false`；`buffer(0)` 得到
     * 一块**实心**几何（2.5e-5 度²），只保留与顶点绕向一致的那个"瓣"（右侧三角），
     * 反向那瓣被丢弃。
     *
     * 所以策略是"能修则修、修不出的部分就是修不出"——不猜区域、不整块静默 false。
     * 这条用例把两块的行为都钉住，避免将来有人以为自相交"应该整块可命中"。
     */
    @Test
    fun bowtieRing_repairKeepsOneLobeAndDropsTheOther() {
        val bowtie = ring(
            119.000, 29.000,
            119.010, 29.010,
            119.010, 29.000,
            119.000, 29.010,
            119.000, 29.000,
        )
        // 保留侧（右侧三角）内部可命中
        assertTrue("保留瓣内部应命中", JtsPointInPolygon.isInside(bowtie, 29.007, 119.009))
        // 被丢弃的那一瓣不命中（数据本身是错的，不替用户猜）
        assertFalse("反向瓣不命中", JtsPointInPolygon.isInside(bowtie, 29.008, 119.001))
        // 不误放大
        assertFalse(JtsPointInPolygon.isInside(bowtie, 29.5, 119.5))
    }

    @Test
    fun degenerateRings_returnFalseWithoutThrowing() {
        // 所有顶点重合
        val collapsed = ring(119.0, 29.0, 119.0, 29.0, 119.0, 29.0, 119.0, 29.0)
        assertFalse("顶点全重合不能命中", JtsPointInPolygon.isInside(collapsed, 29.0, 119.0))
        // 共线零面积：**实测 JTS 认为这种环 isValid == true**（没有自相交就不算无效），
        // 于是 covers 会把线上任意查询点判成命中——必须靠面积判据拦下来，
        // 否则一条线会被当成面，现场表现为"随便点哪都选中它"。
        val collinear = ring(119.0, 29.0, 119.01, 29.0, 119.02, 29.0, 119.0, 29.0)
        assertFalse("共线零面积环不能命中", JtsPointInPolygon.isInside(collinear, 29.0, 119.005))
        // 顶点不足
        assertFalse(JtsPointInPolygon.isInside(ring(119.0, 29.0, 119.01, 29.0), 29.0, 119.005))
        assertFalse(JtsPointInPolygon.isInside(emptyList(), 29.0, 119.0))
    }

    @Test
    fun concavePolygon_excludesNotch() {
        // 凹多边形（C 形）：凹口内的点不能误判命中——射线法最容易在这里错
        val cShape = ring(
            119.000, 29.000,
            119.030, 29.000,
            119.030, 29.010,
            119.010, 29.010,
            119.010, 29.020,
            119.030, 29.020,
            119.030, 29.030,
            119.000, 29.030,
            119.000, 29.000,
        )
        assertTrue(JtsPointInPolygon.isInside(cShape, 29.005, 119.005))
        assertFalse("凹口内部不该命中", JtsPointInPolygon.isInside(cShape, 29.015, 119.020))
    }

    @Test
    fun compactFloatArrayOverload_matchesListOverload() {
        // SpotGeometryStore 的简化环走 FloatArray 重载（不做 isValid 预检），
        // 结果必须与 List 重载一致，否则相机页与大图层页会判得不一样。
        val flat = FloatArray(square.size * 2)
        square.forEachIndexed { i, p ->
            flat[2 * i] = p.longitude.toFloat()
            flat[2 * i + 1] = p.latitude.toFloat()
        }
        assertTrue(JtsPointInPolygon.isInside(flat, 29.005, 119.005))
        assertFalse(JtsPointInPolygon.isInside(flat, 29.5, 119.5))
    }
}
