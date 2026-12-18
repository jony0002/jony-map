package com.example.xiaofucamera.data.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 缩略图面板的缩放口径（r47 批复三）。
 *
 * 这些断言值得写，是因为它们错了**都不会崩**，只会让面板"打开就是一片糊"或
 * "捏到头没反应"：log2 里少一个 cos(lat) 会让级别差 1~2 级；`−2/+4` 忘了夹上限会让
 * `minZoomLevel > maxZoomLevel`，osmdroid 直接让捏合失效且不报错。
 */
class ThumbZoomTest {

    /** 面板 148×168dp @ density 3 ≈ 444×504px（真机 1080p 竖屏的实际像素）。 */
    private val panelW = 444
    private val panelH = 504

    @Test
    fun fallbackEqualsMapViewFactoryDefault() {
        // 两处常量必须同值：一处改了另一处忘改，表现为"没图层时面板停在怪级别"
        assertEquals(MapViewFactory.DEFAULT_ZOOM, ThumbZoom.FALLBACK_ZOOM, 0.0)
        assertEquals(ThumbZoom.FALLBACK_ZOOM, ThumbZoom.adaptiveZoom(null, panelW, panelH), 0.0)
        assertEquals(
            ThumbZoom.FALLBACK_ZOOM,
            ThumbZoom.adaptiveZoom(doubleArrayOf(), panelW, panelH),
            0.0
        )
        // 退化成一个点（宽高都是 0）也没有"装框"可言，回退兜底级别
        assertEquals(
            ThumbZoom.FALLBACK_ZOOM,
            ThumbZoom.adaptiveZoom(doubleArrayOf(114.48, 29.60, 114.48, 29.60), panelW, panelH),
            0.0
        )
    }

    @Test
    fun adaptiveZoomFitsSingleFieldParcel() {
        // 现场测试图斑：0.0005° ≈ 48×55m，@N29.605
        val zoom = ThumbZoom.adaptiveZoom(
            doubleArrayOf(114.4850, 29.6050, 114.4855, 29.6055),
            panelW,
            panelH
        )
        // 解析值：48m/444px ≈ 0.109 m/px ×1.15 留白 → 0.126 m/px；
        // 该纬度 zoom=0 分辨率 136105 m/px → log2(136105/0.126) ≈ 20.04 级
        assertTrue(
            "单图斑自适应级别 $zoom 应在 19.8~20.2（面板里正好装下 48×55m，边界可辨）",
            zoom in 19.8..20.2
        )
    }

    @Test
    fun zoomDecreasesAsSceneGrows() {
        val parcel = ThumbZoom.adaptiveZoom(
            doubleArrayOf(114.4850, 29.6050, 114.4855, 29.6055), panelW, panelH
        )
        val village = ThumbZoom.adaptiveZoom(
            doubleArrayOf(114.4800, 29.6000, 114.4900, 29.6100), panelW, panelH
        )
        val forest = ThumbZoom.adaptiveZoom(
            doubleArrayOf(114.3000, 29.4000, 114.8000, 29.8000), panelW, panelH
        )
        assertTrue("场景越大级别必须越小：$parcel → $village", village < parcel)
        assertTrue("整片林场必须比一个村更小：$village → $forest", forest < village)
        // 每放大 10 倍范围约掉 3.3 级
        assertTrue("0.0005° → 0.01° 应掉 4~5 级（实测掉 ${parcel - village}）", parcel - village in 4.0..5.5)
    }

    @Test
    fun zoomIsQuantizedAndClamped() {
        // 极小的框：想放很大，但必须被 MAX_LEVEL 夹住（否则贴到瓦片上限会抖动）
        val tiny = ThumbZoom.adaptiveZoom(
            doubleArrayOf(114.485000, 29.605000, 114.485001, 29.605001), panelW, panelH
        )
        assertEquals(ThumbZoom.MAX_LEVEL, tiny, 0.0)
        // 极大的框（跨半球）：想缩到 2 级，但被 **MIN_ADAPTIVE_LEVEL** 夹住，不是 MIN_LEVEL
        // —— MIN_LEVEL 只约束"人捏合能到多小"，首屏下限另有一条（见下个用例）
        val huge = ThumbZoom.adaptiveZoom(
            doubleArrayOf(-170.0, -60.0, 170.0, 60.0), panelW, panelH
        )
        assertEquals(ThumbZoom.MIN_ADAPTIVE_LEVEL, huge, 0.0)
        // 量化到 0.1 级：同一份数据每次打开都落同一个值，不抖
        val a = ThumbZoom.adaptiveZoom(
            doubleArrayOf(114.4850, 29.6050, 114.4855, 29.6055), panelW, panelH
        )
        assertEquals(a, Math.round(a * 10.0) / 10.0, 1e-9)
    }

    @Test
    fun oversizedLayerNeverCollapsesFirstScreen() {
        // 真机 bug 复现（r47 用户当场反馈"能缩小不能放大"）：
        // 一份 745 要素的图层把并集拉到 2°×11°（含北京附近的要素），
        // 修之前算出 5.5 级 → maxZoom = 9.5 → 捏合放不大，面板里只剩半张地图。
        val runaway = ThumbZoom.adaptiveZoom(
            doubleArrayOf(114.38567, 29.36584, 116.53255, 40.39738), panelW, panelH
        )
        assertEquals(ThumbZoom.MIN_ADAPTIVE_LEVEL, runaway, 0.0)

        // 首屏级别被下限托住后，捏合上限必须仍然"能放大到看清单个图斑"
        val range = ThumbZoom.rangeFor(runaway)
        assertTrue(
            "首屏 ${runaway} 级的捏合上限只有 ${range.endInclusive}，放不到 18 级就看不清图斑边界",
            range.endInclusive >= 18.0
        )
        // 下限也仍要严格小于上限，否则 osmdroid 捏合整个失效且不报错
        assertTrue("范围退化：${range.start}..${range.endInclusive}", range.start < range.endInclusive)
        // 首屏必须落在捏合范围内（否则一进来就"顶着下限"，只能往上不能往下）
        assertTrue(range.start <= runaway && runaway <= range.endInclusive)
    }

    @Test
    fun sensibleLayerIsNotAffectedByTheFloor() {
        // 下限只在"跨度过大"时生效：正常一个村的图层（0.01°≈1.1km）算出来约 15.7 级，
        // 必须原样返回，不许被 14 级拽下去
        val village = ThumbZoom.adaptiveZoom(
            doubleArrayOf(114.4800, 29.6000, 114.4900, 29.6100), panelW, panelH
        )
        assertTrue("正常图层被下限影响了：$village", village > ThumbZoom.MIN_ADAPTIVE_LEVEL + 1.0)
        assertTrue(
            "正常图层算出来 $village 级，应落在 15~17（面板里看得清一个村）",
            village in 15.0..17.0
        )
    }

    @Test
    fun invalidInputNeverThrows() {
        assertEquals(ThumbZoom.FALLBACK_ZOOM, ThumbZoom.adaptiveZoom(null, 0, panelH), 0.0)
        assertEquals(
            ThumbZoom.FALLBACK_ZOOM,
            ThumbZoom.adaptiveZoom(doubleArrayOf(Double.NaN, 29.6, 114.5, 29.7), panelW, panelH),
            0.0
        )
        // 纬度超 ±85（墨卡托不可用区间）也不好硬算，回退
        assertEquals(
            ThumbZoom.FALLBACK_ZOOM,
            ThumbZoom.adaptiveZoom(doubleArrayOf(0.0, 88.0, 1.0, 89.0), panelW, panelH),
            0.0
        )
    }

    @Test
    fun pinchRangeIsMinusTwoToPlusFour() {
        val range = ThumbZoom.rangeFor(16.7)
        assertEquals(14.7, range.start, 1e-9)
        assertEquals(20.7, range.endInclusive, 1e-9)
        // 双向都能到（批复：捏合双向可达）
        assertTrue(range.start < 16.7 && range.endInclusive > 16.7)
    }

    @Test
    fun pinchRangeClampsButStaysUsable() {
        // 已经贴到上限的自适应级别：+4 被夹住，但下限必须仍严格小于上限，
        // 否则 minZoomLevel > maxZoomLevel 会让捏合整个失效（osmdroid 不报错）
        val top = ThumbZoom.rangeFor(ThumbZoom.MAX_LEVEL)
        assertEquals(ThumbZoom.MAX_LEVEL, top.endInclusive, 1e-9)
        assertTrue("范围退化：${top.start}..${top.endInclusive}", top.start < top.endInclusive)

        val bottom = ThumbZoom.rangeFor(ThumbZoom.MIN_LEVEL)
        assertEquals(ThumbZoom.MIN_LEVEL, bottom.start, 1e-9)
        assertTrue("范围退化：${bottom.start}..${bottom.endInclusive}", bottom.start < bottom.endInclusive)
    }

    @Test
    fun initialZoomLandsOnClampedLowerBound() {
        // r49 批复二：首屏落在钳制后的下限，不是自适应计算值
        assertEquals(16.3, ThumbZoom.initialZoomFor(18.3), 1e-9)   // 18.3−2
        assertEquals(12.0, ThumbZoom.initialZoomFor(14.0), 1e-9)   // 14−2（自适应已在地板上）
        assertEquals(19.5, ThumbZoom.initialZoomFor(21.5), 1e-9)   // 21.5−2（贴上限也只减 2）
        // 排除"减了 -2 却忘了夹 MIN_LEVEL"的写法：极小值应该被夹到 MIN_LEVEL
        assertEquals(ThumbZoom.MIN_LEVEL, ThumbZoom.initialZoomFor(ThumbZoom.MIN_LEVEL), 1e-9)
    }

    @Test
    fun initialZoomIsAlwaysTheLowerBoundOfItsOwnRange() {
        // 首屏落点必须与捏合下限**恒等**：两处各算一遍迟早会漂
        for (adaptive in listOf(14.0, 15.7, 18.3, 20.0, 21.5)) {
            val range = ThumbZoom.rangeFor(adaptive)
            val initial = ThumbZoom.initialZoomFor(adaptive)
            assertEquals("自适应 $adaptive 的首屏落点不在下限", range.start, initial, 1e-9)
            // 进场即全貌，但必须还能往上捏（否则"看单图斑边界"就没路了）
            assertTrue("自适应 $adaptive 的首屏已在捏合上限", initial < range.endInclusive)
        }
    }

    @Test
    fun unionBboxMergesAndSkipsGarbage() {
        val merged = ThumbZoom.unionBbox(
            listOf(
                doubleArrayOf(114.48, 29.60, 114.49, 29.61),
                null,
                doubleArrayOf(),                                   // 空
                doubleArrayOf(Double.NaN, 1.0, 2.0, 3.0),          // 非有限
                doubleArrayOf(114.50, 29.59, 114.50, 29.62),       // 经度退化为线，仍合法
                doubleArrayOf(9.0, 9.0, 1.0, 1.0)                  // max < min，丢弃
            )
        )
        assertNotNull(merged)
        assertEquals(114.48, merged!![0], 1e-9)
        assertEquals(29.59, merged[1], 1e-9)
        assertEquals(114.50, merged[2], 1e-9)
        assertEquals(29.62, merged[3], 1e-9)

        assertNull("全部无效时必须回 null（调用方据此回退兜底级别）", ThumbZoom.unionBbox(listOf(null)))
        assertNull(ThumbZoom.unionBbox(emptyList()))
    }

    // ---- 装框对象选择（sceneBbox 的规则，r47 真机二次修正）----

    /** 大林场层：跨 0.5°，中心在 (114.55, 29.75)，离现场 ~16km。 */
    private val forest = doubleArrayOf(114.30, 29.50, 114.80, 30.00)

    /** 小图斑层：0.0017°×0.0005°，定位正好落在里面。 */
    private val parcel = doubleArrayOf(114.48500, 29.60500, 114.48670, 29.60550)

    /** 大片区层：0.01°≈1.1km，框心几乎就在脚下（26m），但跨度比 [tinyParcel] 大 10 倍。 */
    private val village = doubleArrayOf(114.4800, 29.6000, 114.4900, 29.6100)

    /** 小图斑层：0.001°×0.0005°，包住定位，跨度最小。 */
    private val tinyParcel = doubleArrayOf(114.48500, 29.60500, 114.48600, 29.60550)

    /** 没包住定位、但框心只有 42m 的小层——用来毒打"只按框心最近"的实现。 */
    private val closerButNotContaining = doubleArrayOf(114.4855, 29.6053, 114.4857, 29.6054)

    private val here = 29.6052 to 114.4852   // 现场定位

    @Test
    fun pickPrefersTheLayerYouAreStandingIn() {
        // 一个"更近但不包含定位"的小层 vs "包住定位"的小图斑层 → 必须选后者。
        // 距离已按 ECEF 算过：前者框心约 42m、后者框心约 63m，
        // 所以**只按框心最近**的实现会挑错（这条断言就是为它设的陷阱）
        val picked = ThumbZoom.pickSceneRect(
            listOf(forest, closerButNotContaining, parcel),
            latDeg = here.first,
            lonDeg = here.second
        )
        assertEquals(parcel, picked)
    }

    @Test
    fun pickTakesTheMostSpecificContainingLayer() {
        // 同时站在大林场、大片区、小图斑里 → 取**跨度最小**的（最具体），
        // 而不是框心最近的：[village] 框心约 26m 比 [tinyParcel] 的约 30m 更近，
        // 但跨度大 10 倍。这条断言专门毒打"包含多个时按中心距选"的实现
        val picked = ThumbZoom.pickSceneRect(
            listOf(forest, village, tinyParcel),
            latDeg = here.first,
            lonDeg = here.second
        )
        assertEquals(tinyParcel, picked)

        // 顺序无关（别靠"恰好第一个最小"）
        val reordered = ThumbZoom.pickSceneRect(
            listOf(tinyParcel, village, forest),
            latDeg = here.first,
            lonDeg = here.second
        )
        assertEquals(tinyParcel, reordered)
    }

    @Test
    fun pickFallsBackToNearestCenterWhenNothingContains() {
        // 站在所有框外面（刚下车、GPS 还没收到图斑层附近）→ 按框心最近。
        // 取点 (29.40, 114.485)：在林场下边界 29.50 以南，确实不在任何框里；
        // 到小图斑框心约 22.6km、到林场框心约 39.2km → 必须选小图斑层
        val far = 29.4000 to 114.4850
        assertTrue("测试点必须落在所有框外面，否则测的是包含规则", far.first < forest[1])
        val picked = ThumbZoom.pickSceneRect(
            listOf(forest, parcel),
            latDeg = far.first,
            lonDeg = far.second
        )
        assertEquals(parcel, picked)
    }

    @Test
    fun pickReturnsNullWithoutLocationSoCallerCanFallBackToUnion() {
        // 没有定位（权限被拒/刚启动没定位）→ 必须回 null，由调用方走并集 → 兜底级别。
        // 返回 null 而不是"随便挑一个"，是为了让"没定位"和"有定位但不在任何层里"走不同路径
        assertNull(ThumbZoom.pickSceneRect(listOf(forest, parcel), null, 114.4852))
        assertNull(ThumbZoom.pickSceneRect(listOf(forest, parcel), 29.6052, null))
        assertNull(ThumbZoom.pickSceneRect(emptyList(), 29.6052, 114.4852))
        // 非有限值（定位异常）也不能崩、不能瞎挑
        assertNull(ThumbZoom.pickSceneRect(listOf(forest), Double.NaN, 114.4852))
    }
}
