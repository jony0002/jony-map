package com.example.xiaofucamera.core.label

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 显示比例档位表（r54b）。
 *
 * 档位是**唯一允许的比例设置方式**（不再有自由滑块），所以这张表的数值、
 * 顺序、端点行为都必须被用例锁死：改一个数字，现场所有图层的显示范围就变了。
 */
class ScaleTiersTest {

    private val lat = 29.6

    // ---- 表结构 ----

    @Test
    fun tableHasSixTiersInDisplayOrder() {
        assertEquals(6, ScaleTiers.TIERS.size)
        assertEquals(
            listOf(
                ScaleTiers.ID_ALL,
                ScaleTiers.ID_PLOT,
                ScaleTiers.ID_VILLAGE,
                ScaleTiers.ID_TOWNSHIP,
                ScaleTiers.ID_COUNTY,
                ScaleTiers.ID_CITY,
            ),
            ScaleTiers.TIERS.map { it.id },
        )
    }

    @Test
    fun tierNamesMatchReferenceProject() {
        assertEquals(
            listOf("保持显示", "地块", "村级", "乡级", "县级", "市级"),
            ScaleTiers.TIERS.map { it.name },
        )
    }

    @Test
    fun denominatorsMatchReferenceProject() {
        val byId = ScaleTiers.TIERS.associateBy { it.id }
        assertNull(byId.getValue(ScaleTiers.ID_PLOT).loDenominator)
        assertEquals(50_000.0, byId.getValue(ScaleTiers.ID_PLOT).hiDenominator!!, 1e-6)
        assertEquals(25_000.0, byId.getValue(ScaleTiers.ID_VILLAGE).loDenominator!!, 1e-6)
        assertEquals(250_000.0, byId.getValue(ScaleTiers.ID_VILLAGE).hiDenominator!!, 1e-6)
        assertEquals(100_000.0, byId.getValue(ScaleTiers.ID_TOWNSHIP).loDenominator!!, 1e-6)
        assertEquals(500_000.0, byId.getValue(ScaleTiers.ID_TOWNSHIP).hiDenominator!!, 1e-6)
        assertEquals(250_000.0, byId.getValue(ScaleTiers.ID_COUNTY).loDenominator!!, 1e-6)
        assertEquals(1_000_000.0, byId.getValue(ScaleTiers.ID_COUNTY).hiDenominator!!, 1e-6)
        assertEquals(500_000.0, byId.getValue(ScaleTiers.ID_CITY).loDenominator!!, 1e-6)
        assertNull(byId.getValue(ScaleTiers.ID_CITY).hiDenominator)
    }

    @Test
    fun byIdReturnsNullForUnknown() {
        assertNotNull(ScaleTiers.byId(ScaleTiers.ID_VILLAGE))
        assertNull(ScaleTiers.byId("NOPE"))
        assertNull(ScaleTiers.byId(null))
    }

    // ---- 端点行为（闭区间） ----

    @Test
    fun allTierContainsEveryPositiveDenominator() {
        val all = ScaleTiers.all()
        listOf(1.0, 5000.0, 25_000.0, 1e9).forEach {
            assertTrue("d=$it 应包含", all.contains(it))
        }
    }

    @Test
    fun plotTierIsOpenOnTheFineSideAndClosedAtFiftyThousand() {
        val plot = ScaleTiers.byId(ScaleTiers.ID_PLOT)!!
        assertTrue("放大端不限", plot.contains(1.0))
        assertTrue("恰在 1:5万 必须可见", plot.contains(50_000.0))
        assertFalse("超过 1:5万 即不可见", plot.contains(50_001.0))
        assertFalse("非法分母不包含", plot.contains(0.0))
        assertFalse("NaN 不包含", plot.contains(Double.NaN))
    }

    @Test
    fun villageTierIncludesBothBounds() {
        val village = ScaleTiers.byId(ScaleTiers.ID_VILLAGE)!!
        assertTrue("恰在 1:2.5万", village.contains(25_000.0))
        assertTrue("恰在 1:25万", village.contains(250_000.0))
        assertFalse("比 1:2.5万 更放大", village.contains(24_999.0))
        assertFalse("比 1:25万 更缩小", village.contains(250_001.0))
    }

    @Test
    fun cityTierIsOpenOnTheCoarseSideAndClosedAtFiveHundredThousand() {
        val city = ScaleTiers.byId(ScaleTiers.ID_CITY)!!
        assertTrue("恰在 1:50万", city.contains(500_000.0))
        assertTrue("缩小端不限", city.contains(1e9))
        assertFalse("比 1:50万 更放大", city.contains(499_999.0))
    }

    @Test
    fun boundarySurvivesZoomRoundTrip() {
        // 端到端：档位端点 → zoom → 比例尺，必须仍判为"在档内"（浮点末位容差）
        listOf(
            ScaleTiers.ID_PLOT to 50_000.0,
            ScaleTiers.ID_VILLAGE to 25_000.0,
            ScaleTiers.ID_VILLAGE to 250_000.0,
            ScaleTiers.ID_COUNTY to 1_000_000.0,
            ScaleTiers.ID_CITY to 500_000.0,
        ).forEach { (id, denominator) ->
            val tier = ScaleTiers.byId(id)!!
            val zoom = ScaleRatio.zoomForDenominator(denominator, lat)
            val back = ScaleRatio.denominator(zoom, lat)
            assertTrue("$id 端点 $denominator 反算成 $back 后必须仍在档内", tier.contains(back))
        }
    }

    // ---- 邻近档（档位区间天然重叠，按对数中心就近） ----

    @Test
    fun tiersOverlapSoNearestIsDecidedByLogCenter() {
        // 地块上限 5万 与村级下限 2.5万 有一段重叠；两档中心分别约 1.58万 与 7.9万。
        // 2.6万 离地块中心更近 → 地块；7.9万 正好在村级中心 → 村级。
        assertEquals(ScaleTiers.ID_PLOT, ScaleTiers.nearestId(26_000.0))
        assertEquals(ScaleTiers.ID_VILLAGE, ScaleTiers.nearestId(79_000.0))
    }

    @Test
    fun nearestIdResolvesInsideEachTier() {
        assertEquals(ScaleTiers.ID_PLOT, ScaleTiers.nearestId(3_000.0))
        assertEquals(ScaleTiers.ID_VILLAGE, ScaleTiers.nearestId(75_000.0))
        assertEquals(ScaleTiers.ID_TOWNSHIP, ScaleTiers.nearestId(150_000.0))
        assertEquals(ScaleTiers.ID_COUNTY, ScaleTiers.nearestId(700_000.0))
        assertEquals(ScaleTiers.ID_CITY, ScaleTiers.nearestId(50_000_000.0))
    }

    @Test
    fun nearestIdFallsBackToAllForInvalidInput() {
        assertEquals(ScaleTiers.ID_ALL, ScaleTiers.nearestId(0.0))
        assertEquals(ScaleTiers.ID_ALL, ScaleTiers.nearestId(-1.0))
        assertEquals(ScaleTiers.ID_ALL, ScaleTiers.nearestId(Double.NaN))
    }

    // ---- 旧 zoom 映射 ----

    @Test
    fun legacyFullRangeMapsToAll() {
        // 默认配置 0~30 就是"完全不限"，打开一次设置页不能把它变成某一档
        assertEquals(ScaleTiers.ID_ALL, ScaleTiers.mapLegacyZoom(0f, 30f, lat))
        assertEquals(ScaleTiers.ID_ALL, ScaleTiers.mapLegacyZoom(-1f, 99f, lat))
    }

    @Test
    fun legacyWideRangeMapsToPlotBecauseMidpointIsFine() {
        // 12~18 级约 1:3270 ~ 1:20.9万，几何中点约 1:2.6万，落在"地块"（≤1:5万）中心附近。
        // 说明映射是"就近"而不是"覆盖最多"——只在设置页用于显示选中态，不影响渲染。
        assertEquals(ScaleTiers.ID_PLOT, ScaleTiers.mapLegacyZoom(12f, 18f, lat))
    }

    @Test
    fun legacyNarrowRangeNearVillageCenterMapsToVillage() {
        // 13~14 级约 1:5.2万 ~ 1:10.5万，中点约 1:7.4万 → 村级（中心 1:7.9万）
        assertEquals(ScaleTiers.ID_VILLAGE, ScaleTiers.mapLegacyZoom(13f, 14f, lat))
    }

    @Test
    fun legacyTightRangeMapsToFinerTier() {
        // 18~20 级（约 1:817 ~ 1:3270）落在"地块"（≤1:5万）里
        assertEquals(ScaleTiers.ID_PLOT, ScaleTiers.mapLegacyZoom(18f, 20f, lat))
    }

    @Test
    fun legacyDegenerateRangeDoesNotCrash() {
        // 两端相等（只有一个级别可见）也要给出一个稳定结果
        val id = ScaleTiers.mapLegacyZoom(16f, 16f, lat)
        assertTrue("实际 $id", ScaleTiers.byId(id) != null)
    }

    // ---- 文案 ----

    @Test
    fun summaryUsesWanWithOneDecimal() {
        assertEquals("村级 [1:2.5万-1:25.0万]", ScaleTiers.byId(ScaleTiers.ID_VILLAGE)!!.summary())
        assertEquals("地块 [不限-1:5.0万]", ScaleTiers.byId(ScaleTiers.ID_PLOT)!!.summary())
        assertEquals("市级 [1:50.0万-不限]", ScaleTiers.byId(ScaleTiers.ID_CITY)!!.summary())
        assertEquals("保持显示 [不限-不限]", ScaleTiers.all().summary())
    }

    @Test
    fun formatDenominatorBranchesAtTenThousand() {
        assertEquals("1:2.5万", ScaleTiers.formatDenominator(25_000.0))
        assertEquals("1:100.0万", ScaleTiers.formatDenominator(1_000_000.0))
        assertEquals("1:5000", ScaleTiers.formatDenominator(5_000.0))
        assertEquals("1:1", ScaleTiers.formatDenominator(0.0))
        assertEquals("1:1", ScaleTiers.formatDenominator(-3.0))
    }

    @Test
    fun formatDenominatorUsesDotAsDecimalSeparator() {
        // 某些系统 Locale 会把小数点写成逗号（1:2,5万），地图上读起来像区间
        val text = ScaleTiers.formatDenominator(25_000.0)
        assertFalse("实际 $text", text.contains(","))
        assertTrue(text, text.contains("."))
    }
}
