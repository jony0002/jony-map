package com.example.xiaofucamera.core.label

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LabelAlign
import com.example.xiaofucamera.domain.model.LabelSpec
import com.example.xiaofucamera.domain.model.MapFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 标注设置的纯逻辑（r54）。
 *
 * 这些用例盯的全是"错了不崩、但会静默画错"的规则：
 * 字号被拖到 0（画不出来）、模板被清空（整层标注消失）、
 * 可见区间倒挂（永远不可见）、背景预设对不上（UI 选中态错乱）。
 */
class LabelSpecEditorTest {

    private fun spec() = LabelSpec.defaultFor("FID")

    private fun featureOf(vararg keys: String) = MapFeature(
        name = "要素",
        type = FeatureType.POINT,
        coordinates = listOf(GeoCoordinate(29.6, 114.4)),
        extendedData = keys.associateWith { "v" },
    )

    // ---- 字号钳制 ----

    @Test
    fun textSizeBelowFloorIsClampedToEight() {
        assertEquals(8f, LabelSpecEditor.clampTextSize(0f), 1e-6f)
        assertEquals(8f, LabelSpecEditor.clampTextSize(-3f), 1e-6f)
        assertEquals(8f, LabelSpecEditor.clampTextSize(7.9f), 1e-6f)
    }

    @Test
    fun textSizeAboveCeilingIsClampedToTwentyFour() {
        assertEquals(24f, LabelSpecEditor.clampTextSize(99f), 1e-6f)
        assertEquals(24f, LabelSpecEditor.clampTextSize(24.1f), 1e-6f)
    }

    @Test
    fun textSizeInsideRangeIsUntouched() {
        assertEquals(12f, LabelSpecEditor.clampTextSize(12f), 1e-6f)
        assertEquals(8f, LabelSpecEditor.clampTextSize(8f), 1e-6f)
        assertEquals(24f, LabelSpecEditor.clampTextSize(24f), 1e-6f)
    }

    @Test
    fun withTextSizeGoesThroughTheClamp() {
        assertEquals(8f, LabelSpecEditor.withTextSize(spec(), 1f).textSizeSp, 1e-6f)
        assertEquals(24f, LabelSpecEditor.withTextSize(spec(), 100f).textSizeSp, 1e-6f)
    }

    // ---- 模板 ----

    @Test
    fun blankTemplateKeepsPreviousValue() {
        val before = spec().copy(template = "{fid}")
        assertEquals("{fid}", LabelSpecEditor.withTemplate(before, "").template)
        assertEquals("{fid}", LabelSpecEditor.withTemplate(before, "   ").template)
        assertEquals("{fid}", LabelSpecEditor.withTemplate(before, "\n\t").template)
    }

    @Test
    fun templateIsTrimmedBeforeSaving() {
        assertEquals("{fid}", LabelSpecEditor.withTemplate(spec(), "  {fid}  ").template)
    }

    @Test
    fun templateForFieldWrapsNonEmptyField() {
        assertEquals("{TBBH}", LabelSpecEditor.templateForField("TBBH"))
        assertEquals("{TBBH}", LabelSpecEditor.templateForField("  TBBH  "))
    }

    @Test
    fun templateForBlankFieldFallsBackToName() {
        assertEquals("{name}", LabelSpecEditor.templateForField(null))
        assertEquals("{name}", LabelSpecEditor.templateForField(""))
        assertEquals("{name}", LabelSpecEditor.templateForField("   "))
    }

    // ---- 字段列表 ----

    @Test
    fun fieldsStartWithNameThenUnionOfAttributes() {
        val fields = LabelSpecEditor.fieldsOf(
            listOf(
                featureOf("fid", "TBBH"),
                featureOf("fid", "XZQDM"),
            )
        )
        assertEquals(listOf("name", "fid", "TBBH", "XZQDM"), fields)
    }

    @Test
    fun fieldsAreDedupedPreservingFirstSeenOrder() {
        val fields = LabelSpecEditor.fieldsOf(
            listOf(featureOf("b", "a"), featureOf("a", "c"))
        )
        assertEquals(listOf("name", "b", "a", "c"), fields)
    }

    @Test
    fun blankAttributeKeysAreDropped() {
        val fields = LabelSpecEditor.fieldsOf(listOf(featureOf("fid", "", "   ")))
        assertEquals(listOf("name", "fid"), fields)
    }

    @Test
    fun layerWithoutAttributesStillOffersName() {
        assertEquals(listOf("name"), LabelSpecEditor.fieldsOf(listOf(featureOf())))
        assertEquals(listOf("name"), LabelSpecEditor.fieldsOf(emptyList()))
    }

    // ---- 描边 ----

    @Test
    fun haloOnRestoresDefaultWidthAndWhite() {
        val off = spec().copy(haloWidth = 0f, haloColor = 0xFF00FF00.toInt())
        val on = LabelSpecEditor.withHalo(off, true)
        assertEquals(2.5f, on.haloWidth, 1e-6f)
        assertEquals(0xFFFFFFFF.toInt(), on.haloColor)
    }

    @Test
    fun haloOffZeroesWidthOnly() {
        val on = spec()
        val off = LabelSpecEditor.withHalo(on, false)
        // 宽度归零 = 绘制侧不画；颜色保留，重新打开时颜色不被莫名重置
        assertEquals(0f, off.haloWidth, 1e-6f)
        assertEquals(on.haloColor, off.haloColor)
    }

    // ---- 背景 ----

    @Test
    fun backgroundModesMapToDistinctArgbs() {
        val none = LabelSpecEditor.withBackground(spec(), LabelSpecEditor.BackgroundMode.NONE)
        val white = LabelSpecEditor.withBackground(spec(), LabelSpecEditor.BackgroundMode.WHITE)
        val dark = LabelSpecEditor.withBackground(spec(), LabelSpecEditor.BackgroundMode.DARK)

        assertNull(none.background)
        assertEquals(0xF2FFFFFF.toInt(), white.background)
        assertEquals(0x99000000.toInt(), dark.background)
    }

    @Test
    fun modeOfRecognizesPresets() {
        assertEquals(
            LabelSpecEditor.BackgroundMode.NONE,
            LabelSpecEditor.modeOf(spec().copy(background = null))
        )
        assertEquals(
            LabelSpecEditor.BackgroundMode.WHITE,
            LabelSpecEditor.modeOf(spec().copy(background = 0xF2FFFFFF.toInt()))
        )
        assertEquals(
            LabelSpecEditor.BackgroundMode.DARK,
            LabelSpecEditor.modeOf(spec().copy(background = 0x99000000.toInt()))
        )
    }

    @Test
    fun modeOfUnknownColorIsNone() {
        // 预设之外的颜色（手改 json / 未来新增预设）不显示选中态，但不能崩
        assertEquals(
            LabelSpecEditor.BackgroundMode.NONE,
            LabelSpecEditor.modeOf(spec().copy(background = 0xFF123456.toInt()))
        )
    }

    // ---- 缩放区间 ----

    @Test
    fun zoomRangeIsClampedToLimits() {
        val out = LabelSpecEditor.withZoomRange(spec(), -5f, 99f)
        assertEquals(0f, out.minZoom, 1e-6f)
        assertEquals(30f, out.maxZoom, 1e-6f)
    }

    @Test
    fun invertedZoomRangeKeepsMaxAndPullsMinUp() {
        // 倒挂时保留 max、把 min 拉到 max —— 反过来会让整层突然消失
        val out = LabelSpecEditor.withZoomRange(spec(), 20f, 15f)
        assertEquals(15f, out.minZoom, 1e-6f)
        assertEquals(15f, out.maxZoom, 1e-6f)
    }

    @Test
    fun equalZoomRangeIsAllowed() {
        val out = LabelSpecEditor.withZoomRange(spec(), 12f, 12f)
        assertEquals(12f, out.minZoom, 1e-6f)
        assertEquals(12f, out.maxZoom, 1e-6f)
    }

    @Test
    fun normalZoomRangePassesThrough() {
        val out = LabelSpecEditor.withZoomRange(spec(), 10f, 18f)
        assertEquals(10f, out.minZoom, 1e-6f)
        assertEquals(18f, out.maxZoom, 1e-6f)
    }

    // ---- 对齐 ----

    @Test
    fun alignSwitchRoundTrips() {
        assertEquals(LabelAlign.LEFT, LabelSpecEditor.withAlign(spec(), LabelAlign.LEFT).align)
        assertEquals(
            LabelAlign.CENTER,
            LabelSpecEditor.withAlign(spec().copy(align = LabelAlign.LEFT), LabelAlign.CENTER).align
        )
    }

    // ---- 其它字段保持 ----

    @Test
    fun editingOneFieldKeepsTheRest() {
        val base = spec().copy(
            textSizeSp = 14f,
            color = 0xFFD32F2F.toInt(),
            background = 0xF2FFFFFF.toInt(),
            offsetX = 3f,
            offsetY = -8f,
        )
        val edited = LabelSpecEditor.withTemplate(base, "{TBBH}")
        assertEquals(14f, edited.textSizeSp, 1e-6f)
        assertEquals(0xFFD32F2F.toInt(), edited.color)
        assertEquals(0xF2FFFFFF.toInt(), edited.background)
        assertEquals(3f, edited.offsetX, 1e-6f)
        assertEquals(-8f, edited.offsetY, 1e-6f)
        assertTrue(edited.enabled)
        assertFalse(edited.template.isEmpty())
    }

    // ---- 段模型（r54b） ----

    @Test
    fun labelCountIsClampedToFourAtMost() {
        // 只有 1~4 段，没有 0 段（0 段的语义是"不显示"，已由开关承担）
        assertEquals(4, LabelSpecEditor.withLabelCount(spec(), 9).labelCount)
        assertEquals(4, LabelSpecEditor.withLabelCount(spec(), 4).labelCount)
        assertEquals(1, LabelSpecEditor.withLabelCount(spec(), 0).labelCount)
        assertEquals(1, LabelSpecEditor.withLabelCount(spec(), -3).labelCount)
    }

    @Test
    fun labelCountResizesFieldListBothWays() {
        val two = spec().copy(template = "", fields = listOf("A", "B"), labelCount = 2)

        // 加段：保留已有两段，补空串
        val grown = LabelSpecEditor.withLabelCount(two, 4)
        assertEquals(listOf("A", "B", "", ""), grown.fields)

        // 减段：截断到前两段
        val shrunk = LabelSpecEditor.withLabelCount(grown, 2)
        assertEquals(listOf("A", "B"), shrunk.fields)
    }

    @Test
    fun firstSwitchToFieldsModeCarriesSingleTemplateVariable() {
        // 原本 template={FID} 的图层，点"2 个字段"后 {FID} 不该消失
        val base = spec().copy(template = "{FID}", fields = emptyList(), labelCount = 1)
        val out = LabelSpecEditor.withLabelCount(base, 2)
        assertEquals(listOf("FID", ""), out.fields)
    }

    @Test
    fun multiVariableTemplateIsNotSquashedIntoOneSegment() {
        // {A}-{B} 是两个变量，硬塞进一段会渲染成整串而不是两段——留空更诚实
        val base = spec().copy(template = "{A}-{B}", fields = emptyList(), labelCount = 1)
        val out = LabelSpecEditor.withLabelCount(base, 2)
        assertEquals(listOf("", ""), out.fields)
    }

    @Test
    fun pureLiteralTemplateIsNotCarriedIntoFields() {
        val base = spec().copy(template = "地块", fields = emptyList(), labelCount = 1)
        assertEquals(listOf("", ""), LabelSpecEditor.withLabelCount(base, 2).fields)
    }

    @Test
    fun withFieldBeyondCurrentCountIsIgnored() {
        // UI 不会出现，但脏数据进来不能把 labelCount 与 fields 搞成不同长度
        val two = LabelSpecEditor.withLabelCount(spec(), 2)
        val out = LabelSpecEditor.withField(two, 3, "X")
        assertEquals(two, out)
        assertEquals(2, out.fields.size)
    }

    @Test
    fun withFieldTrimsAndKeepsOtherSegments() {
        val two = LabelSpecEditor.withField(
            LabelSpecEditor.withLabelCount(spec(), 2), 0, "  TBBH  "
        )
        val both = LabelSpecEditor.withField(two, 1, "XZQDM")
        assertEquals(listOf("TBBH", "XZQDM"), both.fields)
    }

    @Test
    fun activeFieldsDropsBlankEntries() {
        val s = spec().copy(fields = listOf("A", "", "  ", "B"), labelCount = 4)
        assertEquals(listOf("A", "B"), LabelSpecEditor.activeFields(s))
        assertFalse(LabelSpecEditor.isTemplateMode(s))
    }

    @Test
    fun allBlankFieldsMeansTemplateMode() {
        val s = spec().copy(fields = listOf("", "  "), labelCount = 2)
        assertTrue(LabelSpecEditor.isTemplateMode(s))
        assertTrue(LabelSpecEditor.activeFields(s).isEmpty())
    }

    // ---- 档位（r54b） ----

    @Test
    fun withScaleTierStoresIdAndSyncsZoomRange() {
        val out = LabelSpecEditor.withScaleTier(spec(), ScaleTiers.ID_VILLAGE, 29.6)
        assertEquals(ScaleTiers.ID_VILLAGE, out.scaleTierId)
        // 同步后的 zoom 区间必须与档位一致（渲染走档位，但导出/旧路径仍读 zoom）
        val loDen = ScaleRatio.denominator(out.maxZoom.toDouble(), 29.6)
        val hiDen = ScaleRatio.denominator(out.minZoom.toDouble(), 29.6)
        assertEquals(25_000.0, loDen, 50.0)
        assertEquals(250_000.0, hiDen, 500.0)
    }

    @Test
    fun allTierSyncsToTheWholeZoomRange() {
        val out = LabelSpecEditor.withScaleTier(spec(), ScaleTiers.ID_ALL, 29.6)
        assertEquals(0f, out.minZoom, 1e-6f)
        assertEquals(30f, out.maxZoom, 1e-6f)
    }

    @Test
    fun unknownTierIdLeavesSpecUntouched() {
        val base = spec()
        assertEquals(base, LabelSpecEditor.withScaleTier(base, "NOPE", 29.6))
    }

    @Test
    fun tierIdOfPrefersStoredTier() {
        val s = spec().copy(scaleTierId = ScaleTiers.ID_COUNTY, minZoom = 12f, maxZoom = 18f)
        assertEquals(ScaleTiers.ID_COUNTY, LabelSpecEditor.tierIdOf(s, 29.6))
    }

    @Test
    fun tierIdOfFallsBackToLegacyZoomRange() {
        // 没有档位的旧配置：按 zoom 区间就近映射，仅用于显示选中态
        // 12~18 级中点约 1:2.6万，落在"地块"档中心（约 1:1.58万）附近
        val s = spec().copy(scaleTierId = null, minZoom = 12f, maxZoom = 18f)
        assertEquals(ScaleTiers.ID_PLOT, LabelSpecEditor.tierIdOf(s, 29.6))
    }

    @Test
    fun tierIdOfDoesNotMutateSpec() {
        // 只读：用户只是打开设置页，配置不该被改精度
        val s = spec().copy(scaleTierId = null, minZoom = 12f, maxZoom = 18f)
        LabelSpecEditor.tierIdOf(s, 29.6)
        assertNull(s.scaleTierId)
        assertEquals(12f, s.minZoom, 1e-6f)
        assertEquals(18f, s.maxZoom, 1e-6f)
    }
}
