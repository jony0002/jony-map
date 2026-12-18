package com.example.xiaofucamera.data.map

import com.example.xiaofucamera.core.ar.GeoMath
import kotlin.math.cos
import kotlin.math.log2
import kotlin.math.max

/**
 * 相机页缩略图面板（[com.example.xiaofucamera.presentation.screen.ThumbnailPanel]）的缩放口径：
 * **自适应级别 + 以它为中心的捏合范围**。
 *
 * ## 为什么要"自适应"
 *
 * 面板只有 148×168dp，固定 17 级在两种情况下都不好用：
 * 只加载了一个几十米见方的图斑时，17 级得靠人捏两下才看得见边界；
 * 加载了整片林场（几公里）时，17 级里只有一小块。
 * 所以先算"把可见图层的并集外包框装进面板"所需的级别，作为**中心**——
 * 打开就能看全，再以它为中心给 ±（−2 / +4）级的手捏余量。
 *
 * ## 为什么 `−2 / +4` 不对称
 *
 * 缩小的用处是"看我在整片地的哪个角落"（−2 级视野已经 4 倍宽，够用）；
 * 放大的用处是"看清单个图斑的边界"（图斑边界在 17 级只是几条像素，+4 级才能看清拐点）。
 * 用户批复的取值，不在代码里改。
 *
 * ## 级别记忆
 *
 * **不做**（用户裁定）：每次回到相机页都重算并落回同一个级别，避免"上次捏到 20 级、
 * 这次打开一片空白不知道自己在哪"。
 *
 * ## 首屏落在哪一级（r49 批复二）
 *
 * 落在**钳制后的下限**（[initialZoomFor]），不是自适应计算值：进场即全貌，
 * 想看单个图斑边界就往捏合上限方向捏。这也让"打开就知道自己在片区的哪个角落"成为默认，
 * 而不是"打开只能看见脚下一块地、还得往外捏两下"。
 */
object ThumbZoom {

    /**
     * 无可见图层时的兜底级别。
     *
     * 与 [MapViewFactory.DEFAULT_ZOOM] 同值（17.0）——这里单独放一份是为了让本对象
     * **纯 JVM 可测**（`MapViewFactory` 依赖 android.Context，单测里加载它会引入平台桩）。
     * 两者一致性由 `ThumbZoomTest` 用常量断言钉住。
     */
    const val FALLBACK_ZOOM: Double = 17.0

    /** 捏合允许的最小级别（全世界也就 2~3 级，再小没有意义）。 */
    const val MIN_LEVEL: Double = 2.0

    /** 捏合允许的最大级别（osmdroid 上限 22，留 0.5 级余量避免贴瓦片上限抖动）。 */
    const val MAX_LEVEL: Double = 21.5

    /**
     * 自适应级别的**下限**（r47 真机反馈修正）。
     *
     * 装框级别只由外包框决定时，一个"跨度过大"的图层就能把首屏压成省图：
     * 真机实测有一份可见图层（745 要素，其中含北京附近的要素）把并集拉到 **2°×11°**，
     * 自适应算出 **5.5 级**，于是 `maxZoom = 5.5 + 4 = 9.5`——**捏合放不大**，
     * 面板里只剩半张地图（用户当场反馈"能缩小但不能放大"）。
     *
     * 14 级 ≈ 1:2 万，面板 148dp 里能看到一个村民小组、几十个图斑；这已经够"确认自己在哪"。
     * 再往下（更小级别）只会在野外让人失去方位感，没有使用价值。
     */
    const val MIN_ADAPTIVE_LEVEL: Double = 14.0

    /** 自适应级别往下 2 级（看整个片区）。 */
    const val LOWER_SPAN: Double = 2.0

    /** 自适应级别往上 4 级（看清单个图斑边界）。 */
    const val UPPER_SPAN: Double = 4.0

    /** 装框留白：外包框占满面板会贴边，看不清"框外还有没有东西"。 */
    const val FIT_PADDING: Double = 1.15

    /**
     * Web 墨卡托 zoom=0 时赤道处的地面分辨率（米/像素）。
     *
     * 与 osmdroid `TileSystem.GroundResolution` 同一常数：
     * `mpp(zoom) = 156543.03392 · cos(lat) / 2^zoom`。
     */
    private const val EQUATOR_METERS_PER_PIXEL_AT_ZOOM0: Double = 156543.03392804097

    /** 每度纬度约多少米（WGS84 均值，够选级别用）。 */
    private const val METERS_PER_DEG_LAT: Double = 110_540.0

    /** 每度经度在赤道处多少米。 */
    private const val METERS_PER_DEG_LON_EQUATOR: Double = 111_320.0

    /**
     * 「把外包框装进面板」所需的缩放级别。
     *
     * @param bbox `[minLon, minLat, maxLon, maxLat]`（与 `SpotGeometryStore.bbox` 同口径）；
     *   null / 长度不足 / 非法值 / 退化成一个点 → [FALLBACK_ZOOM]
     * @param panelWidthPx 面板宽（像素）
     * @param panelHeightPx 面板高（像素）
     */
    fun adaptiveZoom(
        bbox: DoubleArray?,
        panelWidthPx: Int,
        panelHeightPx: Int
    ): Double {
        if (panelWidthPx <= 0 || panelHeightPx <= 0) return FALLBACK_ZOOM
        if (bbox == null || bbox.size < 4) return FALLBACK_ZOOM
        val minLon = bbox[0]
        val minLat = bbox[1]
        val maxLon = bbox[2]
        val maxLat = bbox[3]
        if (!minLon.isFinite() || !minLat.isFinite() || !maxLon.isFinite() || !maxLat.isFinite()) {
            return FALLBACK_ZOOM
        }
        val centerLat = (minLat + maxLat) / 2.0
        if (centerLat !in -85.0..85.0) return FALLBACK_ZOOM
        val widthM = (maxLon - minLon) * METERS_PER_DEG_LON_EQUATOR * cos(Math.toRadians(centerLat))
        val heightM = (maxLat - minLat) * METERS_PER_DEG_LAT
        if (widthM <= 0.0 && heightM <= 0.0) return FALLBACK_ZOOM
        // 需要的地面分辨率（米/像素）：哪个方向更吃紧就用哪个
        val requiredMpp = max(widthM / panelWidthPx, heightM / panelHeightPx) * FIT_PADDING
        if (!requiredMpp.isFinite() || requiredMpp <= 0.0) return FALLBACK_ZOOM
        val mppAtZoom0 = EQUATOR_METERS_PER_PIXEL_AT_ZOOM0 * cos(Math.toRadians(centerLat))
        val zoom = log2(mppAtZoom0 / requiredMpp)
        if (!zoom.isFinite()) return FALLBACK_ZOOM
        // 以 0.1 级量化：同一批图层每次打开都落同一个级别，避免"差之毫厘"的抖动
        val quantized = Math.round(zoom * 10.0) / 10.0
        // 下限用 MIN_ADAPTIVE_LEVEL（不是 MIN_LEVEL）：跨度过大的图层不许把首屏压成省图，
        // 否则 maxZoom = 自适应 + 4 也会跟着掉，表现为"捏合放不大"（真机踩过，见该常量注释）
        return quantized.coerceIn(MIN_ADAPTIVE_LEVEL, MAX_LEVEL)
    }

    /**
     * 以自适应级别为中心的捏合范围 `[自适应−2, 自适应+4]`，再夹到 osmdroid 的绝对上下限。
     *
     * 保证 `start < endInclusive`：自适应级别贴到 [MAX_LEVEL] 时 `+4` 会被夹住，
     * 但下限仍严格小于上限，否则 `MapView.minZoomLevel > maxZoomLevel` 会让捏合整个失效。
     */
    fun rangeFor(adaptiveZoom: Double): ClosedFloatingPointRange<Double> {
        val center = adaptiveZoom.coerceIn(MIN_LEVEL, MAX_LEVEL)
        val lower = (center - LOWER_SPAN).coerceIn(MIN_LEVEL, MAX_LEVEL)
        val upper = (center + UPPER_SPAN).coerceIn(MIN_LEVEL, MAX_LEVEL)
        return lower..upper
    }

    /**
     * 首屏落点：**捏合范围的钳制下限**（r49 批复二.5）。
     *
     * 语义就是 `rangeFor(自适应).start`，单独开一个函数是为了让"首屏落哪一级"这件事
     * 在单测里能被直接断言，而不是埋进 Compose 的 `LaunchedEffect` 里。
     *
     * 落点与边界的关系不变：[rangeFor] 仍保证二等号成立（`start < endInclusive`），
     * 首屏落在 `start` 上意味着"往下已经到头、往上还有 +6 级"，这正是"进场即全貌，
     * 捏合向上看单图斑边界"的姿态。
     *
     * ⚠️ 与"自适应下限 14 级"是两件事，别混：
     * - 自适应下限管的是**边界怎么算**（`adaptiveZoom` 的返回值不许低于 14 级）；
     * - 本函数管的是**首屏落在边界内的哪一处**（永远取下限）。
     */
    fun initialZoomFor(adaptiveZoom: Double): Double = rangeFor(adaptiveZoom).start

    /**
     * 从多个图层外包框里挑一个当"装框对象"。
     *
     * 规则（真机反馈修正）：
     * 1. **先看定位落在哪个框里**——站在哪个图层里就按那个图层装框，符合外业直觉；
     * 2. 同时落在多个框里（小图斑层压在大林场层里很常见）→ 取**跨度最小**的，即最具体的；
     * 3. 一个都不包含定位 → 退回"框心最近"。
     *
     * 为什么不只按框心距离：实测同一位置两次启动挑中了不同图层（0.0017° 与 0.001° 两层，
     * 级别在 18.3 / 19.1 间跳），中心距对几十米的定位漂移太敏感。
     * 为什么不直接取并集：并集会被一个含异地要素的图层拉成 2°×11°（真机 5.5 级 bug）。
     *
     * @return 命中的框；无候选或没有定位时 null（调用方回退并集 → 兜底级别）
     */
    fun pickSceneRect(rects: List<DoubleArray>, latDeg: Double?, lonDeg: Double?): DoubleArray? {
        if (rects.isEmpty()) return null
        if (latDeg == null || lonDeg == null) return null
        if (!latDeg.isFinite() || !lonDeg.isFinite()) return null

        val containing = rects.filter { rect ->
            lonDeg >= rect[0] && lonDeg <= rect[2] && latDeg >= rect[1] && latDeg <= rect[3]
        }
        if (containing.isNotEmpty()) {
            // 跨度 = 两边里较大的那个。退化成一个点的框几乎不可能"包含"定位，
            // 真包含时也说明它就是最具体的对象，取它没错
            return containing.minByOrNull { rect -> maxOf(rect[2] - rect[0], rect[3] - rect[1]) }
        }
        return rects.minByOrNull { rectCenterDistanceM(it, latDeg, lonDeg) }
    }

    /** 外包框中心到给定经纬度的地面距离（米）；用于"一个都不包含定位"时的远近排序。 */
    private fun rectCenterDistanceM(rect: DoubleArray, latDeg: Double, lonDeg: Double): Double {
        val centerLon = (rect[0] + rect[2]) / 2.0
        val centerLat = (rect[1] + rect[3]) / 2.0
        if (!centerLon.isFinite() || !centerLat.isFinite()) return Double.MAX_VALUE
        return GeoMath.horizontalDistanceMeters(
            lon1Deg = lonDeg,
            lat1Deg = latDeg,
            lon2Deg = centerLon,
            lat2Deg = centerLat,
            altM = 0.0
        )
    }

    /**
     * 多个图层外包框的并集（任何一个非法项直接跳过，不污染结果）。
     *
     * @return `[minLon, minLat, maxLon, maxLat]`；全部无效时 null（调用方回退兜底级别）
     */
    fun unionBbox(rects: List<DoubleArray?>): DoubleArray? {
        var minLon = Double.MAX_VALUE
        var minLat = Double.MAX_VALUE
        var maxLon = -Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        var any = false
        for (rect in rects) {
            if (rect == null || rect.size < 4) continue
            val w = rect[0]
            val s = rect[1]
            val e = rect[2]
            val n = rect[3]
            if (!w.isFinite() || !s.isFinite() || !e.isFinite() || !n.isFinite()) continue
            if (e < w || n < s) continue
            if (w < minLon) minLon = w
            if (s < minLat) minLat = s
            if (e > maxLon) maxLon = e
            if (n > maxLat) maxLat = n
            any = true
        }
        if (!any) return null
        return doubleArrayOf(minLon, minLat, maxLon, maxLat)
    }
}
