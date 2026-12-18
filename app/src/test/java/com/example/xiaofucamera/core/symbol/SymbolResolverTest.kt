package com.example.xiaofucamera.core.symbol

import com.example.xiaofucamera.domain.model.FeatureStyle
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LineType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.PointShape
import com.example.xiaofucamera.domain.model.SymbolRenderType
import com.example.xiaofucamera.domain.model.SymbolSet
import com.example.xiaofucamera.domain.model.SymbolStyle
import com.example.xiaofucamera.domain.model.UniqueValueStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 符号解析（r55a）。
 *
 * 核心保护的是两件事：
 * 1. **老图层逐像素不变**：没有符号时解析结果必须与 r52 的绘制算式逐项相等
 *    （不是"差不多"，是同一个算式同一顺序的浮点结果）；
 * 2. **新符号的字段按几何分流**：面读 `polygon*`、线读 `line*`、点读 `point*`，
 *    且 mm → px 只走 [SymbolUnits]。
 */
class SymbolResolverTest {

    private val density = 2.75f
    private val delta = 1e-4f

    private fun feature(
        type: FeatureType,
        style: FeatureStyle? = null,
        attrs: Map<String, String> = emptyMap(),
    ) = MapFeature(
        id = "f1",
        name = "要素",
        type = type,
        coordinates = listOf(GeoCoordinate(0.0, 0.0)),
        style = style,
        extendedData = attrs,
    )

    // ---- 老路径（r52 等价性）----

    @Test
    fun legacyWithoutFeatureStyle_usesLayerColorAndLegacyDefaults() {
        val layerColor = 0xFF112233.toInt()
        val sym = SymbolResolver.legacy(feature(FeatureType.POLYGON), layerColor, density)

        assertEquals(layerColor, sym.strokeColor)
        // 原算式：density * (style?.strokeWidth ?: 2.5f)
        assertEquals(density * 2.5f, sym.strokeWidthPx, delta)
        // 原算式：没有要素样式时用主色叠 25% 透明
        assertEquals((layerColor and 0x00FFFFFF) or 0x40000000, sym.fillColor)
        assertTrue(sym.filled)
        assertEquals(LineType.SOLID, sym.lineType)
        assertEquals(PointShape.CIRCLE, sym.pointShape)
        // 点：半径 6dp、填充=主色、白色 1.5dp 外圈
        assertEquals(density * 6f, sym.pointRadiusPx, delta)
        assertEquals(layerColor, sym.pointFillColor)
        assertEquals(0xFFFFFFFF.toInt(), sym.pointBorderColor)
        assertEquals(density * 1.5f, sym.pointBorderWidthPx, delta)
    }

    @Test
    fun legacyWithFeatureStyle_keepsFileStyleVerbatim() {
        // KML 自带 Style 的图层：颜色/线宽/填充都听文件的，一个都不许改
        val style = FeatureStyle(
            strokeColor = 0xFFE53935.toInt(),
            strokeWidth = 4.2f,
            fillColor = 0x80FF9800.toInt(),
        )
        val sym = SymbolResolver.legacy(feature(FeatureType.POLYGON, style), 0xFF0000FF.toInt(), density)

        assertEquals(0xFFE53935.toInt(), sym.strokeColor)
        assertEquals(density * 4.2f, sym.strokeWidthPx, delta)
        // 有样式时**不叠** 25% alpha：原实现直接取 style.fillColor
        assertEquals(0x80FF9800.toInt(), sym.fillColor)
        // 点的填充跟随主色（原 dotPaint.color = color）
        assertEquals(0xFFE53935.toInt(), sym.pointFillColor)
    }

    @Test
    fun legacyNeverRunsMmConversion() {
        // 老路径若被"顺手改成" mm 换算，差值 ≈ 6.3 倍 —— 这条专门守它
        val sym = SymbolResolver.legacy(feature(FeatureType.LINE), 0xFF000000.toInt(), density)
        assertEquals(density * 2.5f, sym.strokeWidthPx, delta)
        assertTrue("老路径线宽必须仍是 dp 口径，不是 mm", sym.strokeWidthPx > density * 2f)
    }

    @Test
    fun nullSymbolSetFallsBackToLegacy() {
        val f = feature(FeatureType.POINT)
        val legacy = SymbolResolver.legacy(f, 0xFF123456.toInt(), density)
        assertEquals(legacy, SymbolResolver.resolve(null, f, 0xFF123456.toInt(), density))
    }

    // ---- 新路径（mm 符号）----

    @Test
    fun polygonReadsPolygonFields() {
        val style = SymbolStyle(
            polygonBorderColor = 0xFF2E7D32.toInt(),
            polygonBorderWidthMm = 0.5f,
            polygonFillColor = 0x33E53935,
            polygonFilled = false,
        )
        val sym = SymbolResolver.fromStyle(style, FeatureType.POLYGON, density)

        assertEquals(0xFF2E7D32.toInt(), sym.strokeColor)
        assertEquals(SymbolUnits.mmToPx(0.5f, density), sym.strokeWidthPx, delta)
        assertEquals(0x33E53935, sym.fillColor)
        assertFalse("空心面必须传下去，否则'只画边界'的配置没效果", sym.filled)
    }

    @Test
    fun lineReadsLineFieldsIncludingDashType() {
        val style = SymbolStyle(
            lineColor = 0xFF6D4C41.toInt(),
            lineWidthMm = 1.0f,
            lineType = LineType.DASH_DOT,
        )
        val sym = SymbolResolver.fromStyle(style, FeatureType.LINE, density)

        assertEquals(0xFF6D4C41.toInt(), sym.strokeColor)
        assertEquals(SymbolUnits.mmToPx(1.0f, density), sym.strokeWidthPx, delta)
        assertEquals(LineType.DASH_DOT, sym.lineType)
    }

    @Test
    fun pointSizeIsDiameterAndBecomesRadius() {
        val style = SymbolStyle(
            pointShape = PointShape.TRIANGLE,
            pointSizeMm = 1.8f,
            pointFillColor = 0xFF00FF00.toInt(),
            pointBorderColor = 0xFF000000.toInt(),
            pointBorderWidthMm = 0.3f,
        )
        val sym = SymbolResolver.fromStyle(style, FeatureType.POINT, density)

        // 配置里点大小是**直径**，半径必须是一半；写成同值会让点大一倍
        assertEquals(SymbolUnits.mmToPointPx(1.8f, density) / 2f, sym.pointRadiusPx, delta)
        assertEquals(PointShape.TRIANGLE, sym.pointShape)
        assertEquals(0xFF00FF00.toInt(), sym.pointFillColor)
        assertEquals(0xFF000000.toInt(), sym.pointBorderColor)
        assertEquals(SymbolUnits.mmToPx(0.3f, density), sym.pointBorderWidthPx, delta)
    }

    @Test
    fun zeroBorderWidthMeansNoBorderDrawn() {
        val sym = SymbolResolver.fromStyle(SymbolStyle(pointBorderWidthMm = 0f), FeatureType.POINT, density)
        // mmToPx 有 1px 下限，所以 0 也会变成 1px —— 这是刻意的：
        // 想让边完全消失得靠"不画"，而不是靠 0 宽（0 宽在部分 Canvas 实现里会画成发丝线）
        assertTrue(sym.pointBorderWidthPx >= SymbolUnits.MIN_STROKE_PX)
        assertTrue(sym.drawPointBorder)
    }

    @Test
    fun iconWithoutAssetFallsBackToCircle() {
        // ICON 但没配图标：解析层就折成圆形，绘制层永远不会拿到"画不出来"的样式
        assertEquals(
            PointShape.CIRCLE,
            SymbolResolver.effectivePointShape(SymbolStyle(pointShape = PointShape.ICON, pointIcon = null)),
        )
        assertEquals(
            PointShape.CIRCLE,
            SymbolResolver.effectivePointShape(SymbolStyle(pointShape = PointShape.ICON, pointIcon = "  ")),
        )
        assertEquals(
            PointShape.ICON,
            SymbolResolver.effectivePointShape(SymbolStyle(pointShape = PointShape.ICON, pointIcon = "ic_poi_pine")),
        )
    }

    @Test
    fun simpleSetUsesDefaultStyleOnly() {
        // r55a：唯一值字段先落模型不接逻辑 —— SIMPLE 下必须恒用 defaultStyle，
        // 别被 valueStyles 里残留的配置影响（否则 r55c 之前就出现"颜色莫名变了"）
        val set = SymbolSet(
            renderType = SymbolRenderType.SIMPLE,
            uniqueField = "地类",
            defaultStyle = SymbolStyle(lineColor = 0xFF00BCD4.toInt()),
        )
        val sym = SymbolResolver.resolve(set, feature(FeatureType.LINE), 0xFF000000.toInt(), density)
        assertEquals(0xFF00BCD4.toInt(), sym.strokeColor)
    }

    @Test
    fun symbolOverridesFeatureStyle() {
        // 设了符号就以符号为准：KML 自带样式不再覆盖用户意图
        val f = feature(
            FeatureType.POLYGON,
            FeatureStyle(strokeColor = 0xFFFF0000.toInt(), strokeWidth = 9f, fillColor = 0xFFFF00FF.toInt()),
        )
        val set = SymbolSet(defaultStyle = SymbolStyle(polygonBorderColor = 0xFF0000FF.toInt()))
        val sym = SymbolResolver.resolve(set, f, 0xFF000000.toInt(), density)
        assertEquals(0xFF0000FF.toInt(), sym.strokeColor)
    }

    // ---- 图标 id 透传（r55b） ----

    @Test
    fun iconIdIsPassedThroughWhenShapeIsIcon() {
        // 绘制端要按 id 去查 drawable；解析层不传就等于"图标永远画不出来"
        val f = feature(FeatureType.POINT)
        val set = SymbolSet(
            defaultStyle = SymbolStyle(pointShape = PointShape.ICON, pointIcon = "ic_poi_conifer"),
        )
        val sym = SymbolResolver.resolve(set, f, 0xFF000000.toInt(), density)
        assertEquals(PointShape.ICON, sym.pointShape)
        assertEquals("ic_poi_conifer", sym.pointIconId)
    }

    @Test
    fun iconIdIsDroppedWhenShapeIsNotIcon() {
        // 形状已被切成圆（用户在 UI 里换了形状），残留 id 不能继续带着走
        val f = feature(FeatureType.POINT)
        val set = SymbolSet(
            defaultStyle = SymbolStyle(pointShape = PointShape.CIRCLE, pointIcon = "ic_poi_conifer"),
        )
        val sym = SymbolResolver.resolve(set, f, 0xFF000000.toInt(), density)
        assertEquals(PointShape.CIRCLE, sym.pointShape)
        assertNull(sym.pointIconId)
    }

    @Test
    fun iconShapeWithoutIconFoldsToCircleAndCarriesNoId() {
        val f = feature(FeatureType.POINT)
        val set = SymbolSet(defaultStyle = SymbolStyle(pointShape = PointShape.ICON, pointIcon = null))
        val sym = SymbolResolver.resolve(set, f, 0xFF000000.toInt(), density)
        assertEquals(PointShape.CIRCLE, sym.pointShape)
        assertNull(sym.pointIconId)
    }

    @Test
    fun polygonBorderIsAlwaysSolidEvenWhenLineTypeIsDashed() {
        // r55b 真机缺陷：同一图层里线设点划线，面的边框也被画成一段段虚线。
        // 根因是绘制端的 strokePaint 跨要素复用，面分支没有把线型清零。
        // 面本来就没有"线型"这个字段，所以解析层直接折回实线，绘制端不必关心。
        val style = SymbolStyle(lineType = LineType.DASH_DOT)
        val poly = SymbolResolver.resolve(
            SymbolSet(defaultStyle = style), feature(FeatureType.POLYGON), 0xFF000000.toInt(), density
        )
        assertEquals(LineType.SOLID, poly.lineType)

        // 同一份 style 给线要素时，线型必须保留（不能顺手把线也改成实线）
        val line = SymbolResolver.resolve(
            SymbolSet(defaultStyle = style), feature(FeatureType.LINE), 0xFF000000.toInt(), density
        )
        assertEquals(LineType.DASH_DOT, line.lineType)
    }

    // ---- 唯一值（r55c）----

    private fun uniqueSet(): SymbolSet = SymbolSet(
        renderType = SymbolRenderType.UNIQUE,
        uniqueField = "地类",
        valueStyles = listOf(
            UniqueValueStyle(value = "乔木林", name = "乔木", style = SymbolStyle(polygonBorderColor = 0xFF112233.toInt())),
            UniqueValueStyle(value = "", name = "空", style = SymbolStyle(polygonBorderColor = 0xFF445566.toInt())),
        ),
        defaultStyle = SymbolStyle(polygonBorderColor = 0xFFAABBCC.toInt()),
    )

    @Test
    fun uniqueMatchesValueAndUsesItsOwnStyle() {
        val f = feature(FeatureType.POLYGON, attrs = mapOf("地类" to "乔木林"))
        val sym = SymbolResolver.resolve(uniqueSet(), f, 0xFF000000.toInt(), density)
        assertEquals(0xFF112233.toInt(), sym.strokeColor)
    }

    @Test
    fun uniqueEmptyValueIsARealCategoryNotAFallback() {
        // 空值是合法分类：现场"这个格子没填"本身就是要单独配色的那一类
        val f = feature(FeatureType.POLYGON, attrs = mapOf("地类" to ""))
        val sym = SymbolResolver.resolve(uniqueSet(), f, 0xFF000000.toInt(), density)
        assertEquals(0xFF445566.toInt(), sym.strokeColor)
    }

    @Test
    fun uniqueMissingFieldFallsBackToEmptyCategory() {
        // 缺键与空串同归 ""：KML 里"没有这个 Data"和"Data 是空的"是同一件现场事实
        val f = feature(FeatureType.POLYGON, attrs = emptyMap())
        val sym = SymbolResolver.resolve(uniqueSet(), f, 0xFF000000.toInt(), density)
        assertEquals(0xFF445566.toInt(), sym.strokeColor)
    }

    @Test
    fun uniqueUnmatchedValueFallsBackToDefaultStyleNotLegacy() {
        // 未命中必须回默认符号，不能跳回老路径去读 KML Style ——
        // 否则同一图层会出现两种画法（一半听用户、一半听文件）
        val f = feature(
            FeatureType.POLYGON,
            style = FeatureStyle(strokeColor = 0xFFFF0000.toInt()),
            attrs = mapOf("地类" to "灌木林"),
        )
        val sym = SymbolResolver.resolve(uniqueSet(), f, 0xFF000000.toInt(), density)
        assertEquals(0xFFAABBCC.toInt(), sym.strokeColor)
    }

    @Test
    fun uniqueWithoutFieldIsTreatedAsSimple() {
        // 字段被清空但 renderType 还残留 UNIQUE（旧配置 / 手工编辑）→ 按默认符号画，
        // 而不是去查一个空键
        val set = uniqueSet().copy(uniqueField = null)
        val f = feature(FeatureType.POLYGON, attrs = mapOf("地类" to "乔木林"))
        val sym = SymbolResolver.resolve(set, f, 0xFF000000.toInt(), density)
        assertEquals(0xFFAABBCC.toInt(), sym.strokeColor)
    }

    @Test
    fun uniqueDoesNotTrimValues() {
        // 值就是值：" 01" 与 "01" 是两类。trim 等于替用户改数据
        val set = uniqueSet().copy(
            valueStyles = listOf(UniqueValueStyle(value = "01", style = SymbolStyle(polygonBorderColor = 0xFF010101.toInt()))),
        )
        val f = feature(FeatureType.POLYGON, attrs = mapOf("地类" to " 01"))
        val sym = SymbolResolver.resolve(set, f, 0xFF000000.toInt(), density)
        assertEquals("带空格的值不该命中 '01'", 0xFFAABBCC.toInt(), sym.strokeColor)
    }

    // ---- AR 环色（r55c）----

    @Test
    fun arRingColorsFollowResolvedSymbolPerGeometry() {
        val set = uniqueSet()
        val poly = SymbolResolver.ringColors(
            set, feature(FeatureType.POLYGON, attrs = mapOf("地类" to "乔木林"))
        )!!
        assertEquals(0xFF112233.toInt(), poly.strokeArgb)
        assertEquals("面的环填充取面填充色", set.valueStyles.first().style.polygonFillColor, poly.fillArgb)

        val line = SymbolResolver.ringColors(
            SymbolSet(defaultStyle = SymbolStyle(lineColor = 0xFF6D4C41.toInt())),
            feature(FeatureType.LINE)
        )!!
        assertEquals(0xFF6D4C41.toInt(), line.strokeArgb)
        assertEquals("线没有填充面，填充跟描边同色", line.strokeArgb, line.fillArgb)

        val point = SymbolResolver.ringColors(
            SymbolSet(defaultStyle = SymbolStyle(pointFillColor = 0xFF1E88E5.toInt())),
            feature(FeatureType.POINT)
        )!!
        assertEquals(0xFF1E88E5.toInt(), point.strokeArgb)
    }

    @Test
    fun arRingColorsAreNullWithoutSymbolSoLegacyMagentaStays() {
        // null = "该图层没设符号"，调用端沿用旧品红；若这里返回某个默认色，
        // 老图层的 AR 环会在升级后悄悄变色
        assertNull(SymbolResolver.ringColors(null, feature(FeatureType.POLYGON)))
    }

    // ---- v0.2.7：AR 环与 2D 选中态同源（现场 UX 问题④）----

    @Test
    fun arRingStrokeAlwaysUsesSelectionColor() {
        // 第 3 次上桥实测：桥线（无符号 → 回落品红）看着对，KML 线（咖啡符号）AR 里仍是咖啡。
        // 根因不是"选中事件没广播"——AR 只画选中要素，本来就该用选中色。
        val magenta = SelectionColors.SELECTED_STROKE_ARGB

        // 设了咖啡色符号的线：2D 选中是紫，AR 也必须紫
        val line = SymbolResolver.arRingColors(
            SymbolSet(defaultStyle = SymbolStyle(lineColor = 0xFF6D4C41.toInt())),
            feature(FeatureType.LINE)
        )
        assertEquals("线要素的 AR 描边必须是选中色", magenta, line.strokeArgb)
        // 但填充保留符号色：以后要恢复填充时，仍能认出这是哪个图层
        assertEquals(0xFF6D4C41.toInt(), line.fillArgb)

        // 面：符号色同样不参与描边
        val poly = SymbolResolver.arRingColors(
            uniqueSet(),
            feature(FeatureType.POLYGON, attrs = mapOf("地类" to "乔木林"))
        )
        assertEquals(magenta, poly.strokeArgb)

        // 没设符号的老图层：描边/填充都是选中色（与 2D 完全一致）
        val legacy = SymbolResolver.arRingColors(null, feature(FeatureType.POLYGON))
        assertEquals(magenta, legacy.strokeArgb)
        assertEquals(magenta, legacy.fillArgb)
    }

    @Test
    fun selectionColorIsTheR52Magenta() {
        // 这个值是现场所有既有截图证据的基准，改它等于让历史截图与新版对不上
        assertEquals(0xFFFF00FF.toInt(), SelectionColors.SELECTED_STROKE_ARGB)
        assertEquals(6f, SelectionColors.SELECTED_STROKE_WIDTH_DP, 0f)
    }
}
