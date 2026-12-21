package com.example.xiaofucamera.core.geometry

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 手绘几何校验器单测（块3，拍板 ⑥；E-01 ~ E-10）。
 *
 * 口径钉死：只校验与规范化、不修复（不 buffer(0)、不静默删点）；
 * 面自动闭合 + 外环顺时针；错误码与文案稳定。
 */
class EditGeometryTest {

    private fun pt(lon: Double, lat: Double) = GeoCoordinate(lat, lon)

    // E-01 空几何
    @Test
    fun `E-01 空几何拒绝`() {
        val check = EditGeometryValidator.validate(FeatureType.POINT, emptyList())
        assertTrue(check is GeometryCheck.Rejected)
        assertEquals(EditGeometryCode.EMPTY, (check as GeometryCheck.Rejected).error.code)
        assertEquals("空几何：请在地图上落点", check.error.message)
    }

    // E-02 坐标非法
    @Test
    fun `E-02 坐标越界拒绝`() {
        listOf(
            pt(200.0, 30.0),   // lon > 180
            pt(-181.0, 30.0),  // lon < -180
            pt(120.0, 95.0),   // lat > 90
            pt(120.0, -91.0),  // lat < -90
            pt(Double.NaN, 30.0),
        ).forEach { bad ->
            val check = EditGeometryValidator.validate(FeatureType.POINT, listOf(bad))
            assertTrue(check is GeometryCheck.Rejected)
            assertEquals(EditGeometryCode.INVALID_COORD, (check as GeometryCheck.Rejected).error.code)
        }
    }

    // E-03 点：恰好 1 点通过
    @Test
    fun `E-03 点要素单点通过_多点拒绝`() {
        val ok = EditGeometryValidator.validate(FeatureType.POINT, listOf(pt(120.0, 30.0)))
        assertTrue(ok is GeometryCheck.Ok)
        assertEquals(1, (ok as GeometryCheck.Ok).points.size)

        val multi = EditGeometryValidator.validate(
            FeatureType.POINT, listOf(pt(120.0, 30.0), pt(120.1, 30.1))
        )
        assertTrue(multi is GeometryCheck.Rejected)
        assertEquals(EditGeometryCode.TOO_FEW_POINTS, (multi as GeometryCheck.Rejected).error.code)
        assertTrue(multi.error.message.contains("1 个点"))
    }

    // E-04 线：≥2 点、零长度段拒绝
    @Test
    fun `E-04 线点数不足与相邻重合拒绝`() {
        val few = EditGeometryValidator.validate(FeatureType.LINE, listOf(pt(120.0, 30.0)))
        assertEquals(EditGeometryCode.TOO_FEW_POINTS, (few as GeometryCheck.Rejected).error.code)

        val dup = EditGeometryValidator.validate(
            FeatureType.LINE, listOf(pt(120.0, 30.0), pt(120.0, 30.0))
        )
        assertEquals(EditGeometryCode.ZERO_LENGTH, (dup as GeometryCheck.Rejected).error.code)
        assertEquals("相邻顶点重合（零长度段）", dup.error.message)
    }

    // E-05 线自相交/自接触拒绝（JTS isSimple）
    @Test
    fun `E-05 线自相交拒绝_简单线通过`() {
        // 8 字形自交
        val crossing = EditGeometryValidator.validate(
            FeatureType.LINE,
            listOf(pt(0.0, 0.0), pt(1.0, 1.0), pt(1.0, 0.0), pt(0.0, 1.0)),
        )
        assertEquals(EditGeometryCode.SELF_INTERSECTION, (crossing as GeometryCheck.Rejected).error.code)

        // 首尾相接（自接触）也拒绝
        val touching = EditGeometryValidator.validate(
            FeatureType.LINE,
            listOf(pt(0.0, 0.0), pt(1.0, 0.0), pt(1.0, 1.0), pt(0.0, 0.0)),
        )
        assertEquals(EditGeometryCode.SELF_INTERSECTION, (touching as GeometryCheck.Rejected).error.code)

        val simple = EditGeometryValidator.validate(
            FeatureType.LINE, listOf(pt(0.0, 0.0), pt(1.0, 0.0), pt(1.0, 1.0))
        )
        assertTrue(simple is GeometryCheck.Ok)
        assertNull((simple as GeometryCheck.Ok).points.last().altitude)
    }

    // E-06 面：自动闭合 + 顺时针规范化（拍板 ⑥）
    @Test
    fun `E-06 面自动闭合且外环顺时针`() {
        // 逆时针输入（lon 增 → lat 增 回到原点 = 有向面积为正）
        val ccw = listOf(pt(0.0, 0.0), pt(1.0, 0.0), pt(1.0, 1.0))
        val check = EditGeometryValidator.validate(FeatureType.POLYGON, ccw)
        assertTrue(check is GeometryCheck.Ok)
        val pts = (check as GeometryCheck.Ok).points
        // 首尾相同（闭合）
        assertEquals(pts.first(), pts.last())
        // 顺时针：闭合环有向面积 < 0
        val ring = pts.dropLast(1)
        assertTrue(EditGeometryValidator.signedArea(ring) < 0)
        // 起点不变（只反转后续顺序）
        assertEquals(ccw.first(), pts.first())
        // 输入不突变：原 list 未被修改
        assertEquals(3, ccw.size)
    }

    // E-07 面零面积/点数不足（相邻重合先于去重计数：ZERO_LENGTH 先报）
    @Test
    fun `E-07 面零面积与点数不足拒绝`() {
        val zero = EditGeometryValidator.validate(
            FeatureType.POLYGON, listOf(pt(0.0, 0.0), pt(1.0, 0.0), pt(2.0, 0.0))
        )
        assertEquals(EditGeometryCode.ZERO_AREA, (zero as GeometryCheck.Rejected).error.code)

        val two = EditGeometryValidator.validate(FeatureType.POLYGON, listOf(pt(0.0, 0.0), pt(1.0, 1.0)))
        assertEquals(EditGeometryCode.TOO_FEW_POINTS, (two as GeometryCheck.Rejected).error.code)

        // 3 点中有相邻重合 → 先报 ZERO_LENGTH（拍板 ⑥：相邻重合拒，不静默删点）
        val dupTri = EditGeometryValidator.validate(
            FeatureType.POLYGON, listOf(pt(0.0, 0.0), pt(1.0, 1.0), pt(1.0, 1.0))
        )
        assertEquals(EditGeometryCode.ZERO_LENGTH, (dupTri as GeometryCheck.Rejected).error.code)
    }

    // E-08 面自相交拒绝（非对称蝶形，避开对称蝶形有向面积恰为 0 的退化形态）；已闭合输入先去尾
    @Test
    fun `E-08 面自相交拒绝_已闭合输入归一`() {
        val bow = EditGeometryValidator.validate(
            FeatureType.POLYGON,
            listOf(pt(0.0, 0.0), pt(3.0, 1.0), pt(3.0, 0.0), pt(0.0, 2.0), pt(0.0, 0.0)),
        )
        assertEquals(EditGeometryCode.SELF_INTERSECTION, (bow as GeometryCheck.Rejected).error.code)
    }

    // E-09 类型不匹配（层几何 vs 草稿几何）
    @Test
    fun `E-09 类型不匹配拒绝`() {
        val check = EditGeometryValidator.validate(
            FeatureType.LINE, listOf(pt(0.0, 0.0), pt(1.0, 1.0)), expectedType = FeatureType.POLYGON
        )
        assertEquals(EditGeometryCode.TYPE_MISMATCH, (check as GeometryCheck.Rejected).error.code)
        assertTrue(check.error.message.contains("面"))
        assertTrue(check.error.message.contains("线"))
    }

    // E-10 相邻重合段在线中间也拦；samePoint ±0.0 语义
    @Test
    fun `E-10 线中间重合段拒绝_同点判定`() {
        val dup = EditGeometryValidator.validate(
            FeatureType.LINE,
            listOf(pt(0.0, 0.0), pt(1.0, 0.0), pt(1.0, 0.0), pt(1.0, 1.0)),
        )
        assertEquals(EditGeometryCode.ZERO_LENGTH, (dup as GeometryCheck.Rejected).error.code)

        assertTrue(EditGeometryValidator.samePoint(pt(0.0, 0.0), pt(-0.0, 0.0)))
        assertFalse(EditGeometryValidator.samePoint(pt(0.0, 0.0), pt(1e-12, 0.0)))

        // 顺时针输入直接通过（不再反转）
        val cw = listOf(pt(0.0, 0.0), pt(0.0, 1.0), pt(1.0, 1.0))
        val ok = EditGeometryValidator.validate(FeatureType.POLYGON, cw)
        assertTrue(ok is GeometryCheck.Ok)
        val pts = (ok as GeometryCheck.Ok).points
        assertEquals(cw.first(), pts.first())
        assertTrue(EditGeometryValidator.signedArea(pts.dropLast(1)) < 0)
    }
}
