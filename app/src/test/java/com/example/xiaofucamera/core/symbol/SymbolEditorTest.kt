package com.example.xiaofucamera.core.symbol

import com.example.xiaofucamera.domain.model.LineType
import com.example.xiaofucamera.domain.model.PointShape
import com.example.xiaofucamera.domain.model.SymbolStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [SymbolEditor] 的边界规则（r55b）。
 *
 * 这些用例钉的都是"错了不崩、但画出来是错的"那类行为：线宽归零、点大小超界、
 * 透明度被写成 0、选了图标却没图标。
 */
class SymbolEditorTest {

    // ---- 线宽/大小钳制 ----

    @Test
    fun widthIsClampedIntoRange() {
        assertEquals(0f, SymbolEditor.clampWidthMm(-3f), 1e-6f)
        assertEquals(SymbolEditor.MAX_WIDTH_MM, SymbolEditor.clampWidthMm(99f), 1e-6f)
        assertEquals(0.3f, SymbolEditor.clampWidthMm(0.3f), 1e-6f)
    }

    @Test
    fun widthNaNBecomesZeroInsteadOfStayingNaN() {
        // 滑块异常会给出 NaN；NaN 直接进 Paint.strokeWidth 会让整条线画不出来
        assertEquals(0f, SymbolEditor.clampWidthMm(Float.NaN), 1e-6f)
    }

    @Test
    fun pointSizeIsClampedAndNeverZero() {
        // 0mm 的点等于"要素消失"，所以下限不是 0
        assertEquals(SymbolEditor.MIN_POINT_SIZE_MM, SymbolEditor.clampPointSizeMm(0f), 1e-6f)
        assertEquals(SymbolEditor.MAX_POINT_SIZE_MM, SymbolEditor.clampPointSizeMm(100f), 1e-6f)
        assertEquals(SymbolEditor.MIN_POINT_SIZE_MM, SymbolEditor.clampPointSizeMm(Float.NaN), 1e-6f)
    }

    // ---- 透明度 ----

    @Test
    fun withAlphaKeepsRgb() {
        val red = 0xFFE53935.toInt()
        val half = SymbolEditor.withAlpha(red, 128)
        assertEquals(128, SymbolEditor.alphaOf(half))
        // RGB 一个 bit 都不能动：只调透明度不该顺手改颜色
        assertEquals(0x00E53935, half and 0x00FFFFFF)
    }

    @Test
    fun alphaIsClampedToByteRange() {
        val c = 0x80123456.toInt()
        assertEquals(255, SymbolEditor.alphaOf(SymbolEditor.withAlpha(c, 999)))
        assertEquals(0, SymbolEditor.alphaOf(SymbolEditor.withAlpha(c, -5)))
    }

    // ---- 填充开关 ----

    @Test
    fun turningFillOffKeepsColor() {
        // 现场会"先留着配色看一眼空心效果"，关填充不该把颜色一起清掉
        val style = SymbolStyle().copy(polygonFillColor = 0xFF00FF00.toInt(), polygonFilled = true)
        val off = SymbolEditor.withPolygonFilled(style, false)
        assertFalse(off.polygonFilled)
        assertEquals(0xFF00FF00.toInt(), off.polygonFillColor)
    }

    // ---- 点形状 / 图标 ----

    @Test
    fun selectingIconShapeWithoutIconIsIgnored() {
        // 没选图标就点"图标"：保持原形状，而不是切成一个无从绘制的状态
        val style = SymbolStyle().copy(pointShape = PointShape.CIRCLE, pointIcon = null)
        val after = SymbolEditor.withPointShape(style, PointShape.ICON)
        assertEquals(PointShape.CIRCLE, after.pointShape)
    }

    @Test
    fun selectingGeometricShapeClearsIcon() {
        // r55c：形状格与图标格互斥。留着 pointIcon 不生效却是配置里的矛盾状态
        val style = SymbolStyle().copy(pointShape = PointShape.ICON, pointIcon = "ic_poi_guard")
        val after = SymbolEditor.withPointShape(style, PointShape.SQUARE)
        assertEquals(PointShape.SQUARE, after.pointShape)
        assertNull(after.pointIcon)
    }

    @Test
    fun selectingIconShapeWithExistingIconSwitchesBack() {
        // 曾经选过图标、后来切成三角（icon 被清）→ 再点"图标"没有图标可用，保持三角；
        // 但若配置里还带着图标 id（旧数据），点"图标"要能切回去
        val legacy = SymbolStyle().copy(pointShape = PointShape.TRIANGLE, pointIcon = "ic_poi_water")
        val after = SymbolEditor.withPointShape(legacy, PointShape.ICON)
        assertEquals(PointShape.ICON, after.pointShape)
        assertEquals("ic_poi_water", after.pointIcon)
    }

    @Test
    fun pickingIconSwitchesShapeAndRaisesSizeToReadable() {
        // 图标小于推荐尺寸时细节全糊；自动抬到 6mm
        val style = SymbolStyle().copy(pointSizeMm = 2.0f)
        val after = SymbolEditor.withPointIcon(style, "ic_poi_conifer")
        assertEquals(PointShape.ICON, after.pointShape)
        assertEquals("ic_poi_conifer", after.pointIcon)
        assertEquals(SymbolEditor.ICON_RECOMMENDED_SIZE_MM, after.pointSizeMm, 1e-6f)
    }

    @Test
    fun pickingIconDoesNotShrinkUserSize() {
        // 用户已经把点调到 12mm，选图标不该把它压回 6mm
        val style = SymbolStyle().copy(pointSizeMm = 12f)
        val after = SymbolEditor.withPointIcon(style, "ic_poi_fire")
        assertEquals(12f, after.pointSizeMm, 1e-6f)
    }

    @Test
    fun clearingIconFallsBackToCircle() {
        val style = SymbolStyle().copy(pointShape = PointShape.ICON, pointIcon = "ic_poi_fire")
        val after = SymbolEditor.withPointIcon(style, null)
        assertEquals(PointShape.CIRCLE, after.pointShape)
        assertNull(after.pointIcon)
    }

    @Test
    fun blankIconIdIsTreatedAsClearing() {
        val style = SymbolStyle().copy(pointShape = PointShape.ICON, pointIcon = "ic_poi_fire")
        val after = SymbolEditor.withPointIcon(style, "  ")
        assertNull(after.pointIcon)
        assertEquals(PointShape.CIRCLE, after.pointShape)
    }

    // ---- 线型 ----

    @Test
    fun lineTypeAndWidthGoThroughEditor() {
        var style = SymbolStyle()
        style = SymbolEditor.withLineType(style, LineType.DASH_DOT)
        style = SymbolEditor.withLineWidth(style, 1.5f)
        assertEquals(LineType.DASH_DOT, style.lineType)
        assertEquals(1.5f, style.lineWidthMm, 1e-6f)
    }

    @Test
    fun pointBorderWidthZeroIsAllowed() {
        // 0 = 不画描边，是合法值；不能像"点大小"那样抬到下限
        val style = SymbolEditor.withPointBorderWidth(SymbolStyle(), 0f)
        assertEquals(0f, style.pointBorderWidthMm, 1e-6f)
    }

    @Test
    fun colorSettersOnlyTouchTheirOwnField() {
        // 五个颜色 setter 各管各的：改线色不能顺手把面填充色也改了
        val base = SymbolStyle()
        val after = SymbolEditor.withLineColor(base, 0xFF00FF00.toInt())
        assertEquals(0xFF00FF00.toInt(), after.lineColor)
        assertEquals(base.polygonFillColor, after.polygonFillColor)
        assertEquals(base.pointFillColor, after.pointFillColor)
        assertTrue(after.polygonFilled)
    }
}
