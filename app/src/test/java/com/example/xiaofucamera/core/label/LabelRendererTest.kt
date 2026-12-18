package com.example.xiaofucamera.core.label

import com.example.xiaofucamera.core.PointInPolygon
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LabelAlign
import com.example.xiaofucamera.domain.model.LabelSpec
import com.example.xiaofucamera.domain.model.MapFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 标注的纯计算部分：锚点 / 显隐 / 钳制 / 取值（r53）。
 *
 * 这些用例的意义：把"标注会不会画到图斑外""旋转后文字会不会出画布"这类问题
 * 关在 JVM 里，不用靠真机肉眼试。
 */
class LabelRendererTest {

    /** 现场纬度（通山）：档位判定要用，取个真实值避免 cos(0) 的边界巧合。 */
    private val TEST_LAT = 29.6

    private fun feature(
        type: FeatureType,
        vararg points: Pair<Double, Double>,
        attrs: Map<String, String> = emptyMap(),
        name: String = "要素",
    ) = MapFeature(
        name = name,
        type = type,
        coordinates = points.map { GeoCoordinate(it.first, it.second) },
        extendedData = attrs,
    )

    @Test
    fun pointAnchorIsTheCoordinateItself() {
        val f = feature(FeatureType.POINT, 29.6050 to 114.4850)
        val anchor = LabelRenderer.anchorOf(f)!!
        assertEquals(29.6050, anchor.latitude, 1e-9)
        assertEquals(114.4850, anchor.longitude, 1e-9)
    }

    @Test
    fun lineAnchorIsMidpointByLengthNotByVertexIndex() {
        // 第一段 0.01 度、第二段 0.001 度：按长度中点在 0.0055，按顶点中点会是 0.01
        val f = feature(
            FeatureType.LINE,
            0.0 to 0.0,
            0.0 to 0.01,
            0.0 to 0.011,
        )
        val anchor = LabelRenderer.anchorOf(f)!!
        assertEquals(0.0055, anchor.longitude, 1e-4)
        assertEquals(0.0, anchor.latitude, 1e-9)
    }

    @Test
    fun concavePolygonAnchorStaysInsideTheRing() {
        // L 形：bbox 中心 (1,1) 与顶点均值 (1,1) 都落在凹口边界上，
        // 必须靠扫描线把它推到内部（期望经度 0.5）。
        val ring = listOf(
            GeoCoordinate(0.0, 0.0),
            GeoCoordinate(0.0, 2.0),
            GeoCoordinate(1.0, 2.0),
            GeoCoordinate(1.0, 1.0),
            GeoCoordinate(2.0, 1.0),
            GeoCoordinate(2.0, 0.0),
        )
        val f = MapFeature(name = "L", type = FeatureType.POLYGON, coordinates = ring)
        val anchor = LabelRenderer.anchorOf(f)!!
        assertEquals(0.5, anchor.longitude, 1e-6)
        assertTrue(
            "内点必须在环内",
            PointInPolygon.isInside(ring, anchor.latitude, anchor.longitude),
        )
    }

    @Test
    fun emptyGeometryHasNoAnchor() {
        assertNull(LabelRenderer.anchorOf(feature(FeatureType.POINT)))
        assertNull(LabelRenderer.anchorOf(feature(FeatureType.LINE)))
        assertNull(LabelRenderer.anchorOf(feature(FeatureType.POLYGON)))
    }

    // ---- 锚点缓存（r54d） ----

    @Test
    fun anchorIsComputedOnceAndCachedOnTheFeature() {
        val f = feature(FeatureType.POLYGON, 0.0 to 0.0, 0.0 to 1.0, 1.0 to 1.0, 1.0 to 0.0)
        assertNull("首次取用前不应有缓存", f.labelAnchor)
        val first = LabelRenderer.anchorOf(f)!!
        assertSame("第二次必须直接命中缓存（同一个对象）", first, LabelRenderer.anchorOf(f))
        assertSame("缓存必须写回要素本身", first, f.labelAnchor)
    }

    @Test
    fun cachedAnchorEqualsUncachedComputation() {
        // 缓存不能改变数值：命中缓存与现算必须逐位一致
        val ring = listOf(
            GeoCoordinate(0.0, 0.0),
            GeoCoordinate(0.0, 2.0),
            GeoCoordinate(1.0, 2.0),
            GeoCoordinate(1.0, 1.0),
            GeoCoordinate(2.0, 1.0),
            GeoCoordinate(2.0, 0.0),
        )
        val f = MapFeature(name = "L", type = FeatureType.POLYGON, coordinates = ring)
        val uncached = LabelRenderer.computeAnchor(f)!!
        val cached = LabelRenderer.anchorOf(f)!!
        assertEquals(uncached.latitude, cached.latitude, 0.0)
        assertEquals(uncached.longitude, cached.longitude, 0.0)
    }

    @Test
    fun emptyGeometryNeverCachesAJunkAnchor() {
        // 空几何算不出锚点，不能把 null "钉死"成永久不可画，也不能写脏缓存
        val f = feature(FeatureType.POLYGON)
        assertNull(LabelRenderer.anchorOf(f))
        assertNull(f.labelAnchor)
    }

    @Test
    fun zoomInsideTheRangeIsVisibleIncludingBothBounds() {
        val spec = LabelSpec(enabled = true, minZoom = 12f, maxZoom = 18f)
        assertTrue(LabelRenderer.isVisible(12.0, TEST_LAT, spec))
        assertTrue(LabelRenderer.isVisible(15.0, TEST_LAT, spec))
        assertTrue(LabelRenderer.isVisible(18.0, TEST_LAT, spec))
    }

    @Test
    fun zoomOutsideTheRangeIsHidden() {
        val spec = LabelSpec(enabled = true, minZoom = 12f, maxZoom = 18f)
        assertFalse(LabelRenderer.isVisible(11.9, TEST_LAT, spec))
        assertFalse(LabelRenderer.isVisible(18.1, TEST_LAT, spec))
    }

    @Test
    fun disabledSpecIsNeverVisible() {
        val spec = LabelSpec(enabled = false, minZoom = 0f, maxZoom = 30f)
        assertFalse(LabelRenderer.isVisible(15.0, TEST_LAT, spec))
    }

    @Test
    fun leftEdgeIsClampedToMargin() {
        // 文字中心在画布外左侧：左边界必须停在 margin=8
        assertEquals(8f, LabelRenderer.clampLeft(0f, 100f, 400f, 8f), 1e-6f)
    }

    @Test
    fun rightEdgeIsClampedSoTextStaysInside() {
        // 400 画布、100 宽、右侧留 8 → 最大左边界 292
        assertEquals(292f, LabelRenderer.clampLeft(400f, 100f, 400f, 8f), 1e-6f)
    }

    @Test
    fun centeredTextIsNotMoved() {
        assertEquals(150f, LabelRenderer.clampLeft(200f, 100f, 400f, 8f), 1e-6f)
    }

    @Test
    fun oversizedTextStillKeepsLeftMarginInsteadOfThrowing() {
        assertEquals(8f, LabelRenderer.clampLeft(200f, 900f, 400f, 8f), 1e-6f)
    }

    @Test
    fun textComesFromExtendedDataAndMissingFieldIsEmpty() {
        val t = LabelTemplate.parse("{FID}")
        val f = feature(FeatureType.POINT, 0.0 to 0.0, attrs = mapOf("FID" to "3"))
        assertEquals("3", LabelRenderer.textOf(f, t))

        val missing = feature(FeatureType.POINT, 0.0 to 0.0, attrs = emptyMap())
        assertEquals("", LabelRenderer.textOf(missing, t))
    }

    @Test
    fun nameVariableUsesFeatureNameButAttributeWins() {
        val f = feature(FeatureType.POINT, 0.0 to 0.0, name = "北坡小班")
        assertEquals("北坡小班", LabelRenderer.textOf(f, LabelTemplate.parse("{name}")))

        val withAttr = feature(
            FeatureType.POINT, 0.0 to 0.0, name = "北坡小班",
            attrs = mapOf("name" to "属性名"),
        )
        assertEquals("属性名", LabelRenderer.textOf(withAttr, LabelTemplate.parse("{name}")))
    }

    // ---- r54：对齐口径 ----

    @Test
    fun centerAlignIsExactlyTheOldClampLeft() {
        // 兼容性红线：默认对齐必须与 r53 逐位相同，否则所有已存图层的标注会整体位移
        val expected = LabelRenderer.clampLeft(500f, 80f, 1000f, 4f)
        val actual = LabelRenderer.leftOf(500f, 80f, LabelAlign.CENTER, 1000f, 4f)
        assertEquals(expected, actual, 0f)
    }

    @Test
    fun centerAlignSubtractsHalfTextWidth() {
        assertEquals(460f, LabelRenderer.leftOf(500f, 80f, LabelAlign.CENTER, 1000f, 4f), 1e-4f)
    }

    @Test
    fun leftAlignStartsAtAnchorWithoutHalfWidthOffset() {
        assertEquals(500f, LabelRenderer.leftOf(500f, 80f, LabelAlign.LEFT, 1000f, 4f), 1e-4f)
    }

    @Test
    fun leftAlignClampsToLeftMargin() {
        assertEquals(4f, LabelRenderer.leftOf(-30f, 80f, LabelAlign.LEFT, 1000f, 4f), 1e-4f)
    }

    @Test
    fun leftAlignClampsToRightEdge() {
        // 锚点 980 + 宽 80 会出右边界 → 收到 canvasWidth - width - margin
        assertEquals(916f, LabelRenderer.leftOf(980f, 80f, LabelAlign.LEFT, 1000f, 4f), 1e-4f)
    }

    @Test
    fun alignNeverThrowsWhenTextWiderThanCanvas() {
        // min > max 的经典坑：文字比画布宽时只保证左边距，不许抛异常
        assertEquals(4f, LabelRenderer.leftOf(500f, 2000f, LabelAlign.CENTER, 1000f, 4f), 1e-4f)
        assertEquals(4f, LabelRenderer.leftOf(500f, 2000f, LabelAlign.LEFT, 1000f, 4f), 1e-4f)
    }

    // ---- r54b：段模型取值 ----

    @Test
    fun fieldsModeTakesEachSegmentIndependently() {
        val f = feature(
            FeatureType.POINT, 0.0 to 0.0,
            attrs = mapOf("TBBH" to "12", "XZQDM" to "4212"),
        )
        val spec = LabelSpec(fields = listOf("TBBH", "XZQDM"), labelCount = 2)
        assertEquals(listOf("12", "4212"), LabelRenderer.textsOf(f, spec))
    }

    @Test
    fun fieldsModeKeepsEmptySegmentAsPlaceholder() {
        // 空段必须保留占位：否则 3 段会退化成 2 段，布局突然从"1上2下"变成"上下堆叠"
        val f = feature(
            FeatureType.POINT, 0.0 to 0.0,
            attrs = mapOf("A" to "甲", "C" to "丙"),
        )
        val spec = LabelSpec(fields = listOf("A", "B", "C"), labelCount = 3)
        assertEquals(listOf("甲", "", "丙"), LabelRenderer.textsOf(f, spec))
    }

    @Test
    fun fieldsModeWithAllValuesEmptyDrawsNothing() {
        val f = feature(FeatureType.POINT, 0.0 to 0.0, attrs = emptyMap())
        val spec = LabelSpec(fields = listOf("A", "B"), labelCount = 2)
        assertTrue(LabelRenderer.textsOf(f, spec).isEmpty())
    }

    @Test
    fun blankFieldEntriesStillCountAsDeclaredSegments() {
        // r54c 口径修正：段数由**用户声明的 labelCount**决定，不由"填了几个"决定。
        // 选了 4 段只填 2 个 → 仍是 4 段（两行两列），空段留空串占位；
        // 原实现按填了的段计数，会让布局从"两行两列"塌成"上下两行"。
        val f = feature(FeatureType.POINT, 0.0 to 0.0, attrs = mapOf("A" to "甲", "B" to "乙"))
        val spec = LabelSpec(fields = listOf("A", "B", "", "  "), labelCount = 4)
        assertEquals(listOf("甲", "乙", "", ""), LabelRenderer.textsOf(f, spec))
    }

    @Test
    fun threeDeclaredSegmentsKeepThreeSlotsEvenIfMiddleIsBlank() {
        // "三段没分数线"的真机现象根因：中途留空时 texts.size 塌成 2，分数线判定就失效
        val f = feature(FeatureType.POINT, 0.0 to 0.0, attrs = mapOf("A" to "甲"))
        val spec = LabelSpec(fields = listOf("A", "", "A"), labelCount = 3)
        val texts = LabelRenderer.textsOf(f, spec)
        assertEquals(listOf("甲", "", "甲"), texts)
        assertTrue(LabelLayout.hasRowDivider(texts))
    }

    @Test
    fun fourDeclaredSegmentsGetDividerEvenWhenTailIsBlank() {
        // r54e：4 段留空也仍是两行两列 → 中间必须有分隔线（不能退回"无线"）
        val f = feature(FeatureType.POINT, 0.0 to 0.0, attrs = mapOf("A" to "甲", "B" to "乙"))
        val spec = LabelSpec(fields = listOf("A", "B", "C", "D"), labelCount = 4)
        val texts = LabelRenderer.textsOf(f, spec)
        assertEquals(listOf("甲", "乙", "", ""), texts)
        assertTrue(LabelLayout.hasRowDivider(texts))
    }

    @Test
    fun twoDeclaredSegmentsStaySingleRowWithoutDivider() {
        // 2 段同行（r54d 用户裁定）不受 r54e 影响：单行、无分隔线
        val f = feature(FeatureType.POINT, 0.0 to 0.0, attrs = mapOf("A" to "甲", "B" to "乙"))
        val spec = LabelSpec(fields = listOf("A", "B"), labelCount = 2)
        val texts = LabelRenderer.textsOf(f, spec)
        assertEquals(1, LabelLayout.rowsOf(texts).size)
        assertTrue(!LabelLayout.hasRowDivider(texts))
    }

    @Test
    fun fieldsHavePriorityOverTemplate() {
        val f = feature(FeatureType.POINT, 0.0 to 0.0, name = "要素名", attrs = mapOf("FID" to "9"))
        val spec = LabelSpec(
            template = "{name}",
            fields = listOf("FID"),
            labelCount = 1,
        )
        assertEquals(listOf("9"), LabelRenderer.textsOf(f, spec))
    }

    @Test
    fun emptyFieldsFallBackToTemplate() {
        val f = feature(FeatureType.POINT, 0.0 to 0.0, name = "要素名")
        val spec = LabelSpec(template = "{name}", fields = emptyList(), labelCount = 1)
        assertEquals(listOf("要素名"), LabelRenderer.textsOf(f, spec))
    }

    // ---- r54b：档位显隐 ----

    @Test
    fun tierVisibilityUsesScaleDenominatorNotRawZoom() {
        // 村级档 1:2.5万 ~ 1:25万；在该纬度反查出对应的 zoom 边界，两端都必须可见
        val spec = LabelSpec(enabled = true, scaleTierId = ScaleTiers.ID_VILLAGE)

        val zoomAtLo = ScaleRatio.zoomForDenominator(25_000.0, TEST_LAT)
        val zoomAtHi = ScaleRatio.zoomForDenominator(250_000.0, TEST_LAT)
        assertTrue("放大端边界必须可见", LabelRenderer.isVisible(zoomAtLo, TEST_LAT, spec))
        assertTrue("缩小端边界必须可见", LabelRenderer.isVisible(zoomAtHi, TEST_LAT, spec))

        // 跨过边界一档就必须消失（各放大/缩小 0.5 级）
        assertFalse(LabelRenderer.isVisible(zoomAtLo + 0.5, TEST_LAT, spec))
        assertFalse(LabelRenderer.isVisible(zoomAtHi - 0.5, TEST_LAT, spec))
    }

    @Test
    fun allTierIsVisibleAtAnyZoom() {
        val spec = LabelSpec(enabled = true, scaleTierId = ScaleTiers.ID_ALL)
        listOf(0.0, 5.0, 15.0, 22.0, 30.0).forEach { zoom ->
            assertTrue("zoom=$zoom 应可见", LabelRenderer.isVisible(zoom, TEST_LAT, spec))
        }
    }

    @Test
    fun tierIsIgnoredWhenDisabled() {
        val spec = LabelSpec(enabled = false, scaleTierId = ScaleTiers.ID_ALL)
        assertFalse(LabelRenderer.isVisible(15.0, TEST_LAT, spec))
    }

    // ---- 锚点出屏判定（r54f） ----

    /** 画布 1080×2000，容差 16dp×3 = 48px。 */
    private fun onScreen(x: Float, y: Float, tol: Float = 48f) =
        LabelRenderer.isAnchorOnScreen(x, y, 1080f, 2000f, tol)

    @Test
    fun anchorInsideViewportIsDrawn() {
        assertTrue(onScreen(540f, 1000f))
        // 四个内角都要算在屏内（不能把边界写成开区间）
        assertTrue(onScreen(0f, 0f))
        assertTrue(onScreen(1080f, 2000f))
    }

    @Test
    fun anchorOutsideViewportIsNotDrawn() {
        // 左右上下各超出容差带 → 整条跳过，不做钳制
        assertFalse(onScreen(-49f, 1000f))
        assertFalse(onScreen(1129f, 1000f))
        assertFalse(onScreen(540f, -49f))
        assertFalse(onScreen(540f, 2049f))
    }

    @Test
    fun anchorInsideToleranceBandIsStillDrawn() {
        // 容差带（屏幕外 48px 以内）：图斑看着还贴在边上，标注要留着
        assertTrue(onScreen(-30f, 1000f))
        assertTrue(onScreen(1110f, 1000f))
        assertTrue(onScreen(540f, -30f))
        assertTrue(onScreen(540f, 2030f))
        // 恰好压在容差边界上仍算在屏内
        assertTrue(onScreen(-48f, 1000f))
        assertTrue(onScreen(1128f, 2000f))
    }

    @Test
    fun negativeToleranceIsTreatedAsZero() {
        // 脏参数不能把容差变成"向内缩"
        assertTrue(LabelRenderer.isAnchorOnScreen(0f, 0f, 1080f, 2000f, -100f))
        assertFalse(LabelRenderer.isAnchorOnScreen(-1f, 0f, 1080f, 2000f, -100f))
    }
}
