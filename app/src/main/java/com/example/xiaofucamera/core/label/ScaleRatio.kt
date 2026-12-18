package com.example.xiaofucamera.core.label

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow

/**
 * 缩放级别 ↔ 显示比例（1:N）换算（r54）。
 *
 * 为什么需要它：参考项目（林地通 `FeatureLayerLabelActivity`、ttcj `T_Layer.LabelScaleMin/Max`）
 * 的"显示比例"都是给用户输 **1:分母**，而 osmdroid 内部只有 zoom 级别。
 * 现场人员看「缩小小于 1:5000 不显示」比「zoom > 16」直观得多，所以 UI 显示分母、
 * 底层仍存 zoom —— 换算只发生在这一处，且是纯函数（可单测、可变异）。
 *
 * 换算口径（Web Mercator，瓦片 256px）：
 * ```
 * 地面分辨率 m/px = cos(lat) * 2πR / (256 * 2^zoom)
 * 分母            = m/px * DPI / 0.0254
 * ```
 * DPI 取 **160**（地图行业惯例的基准像素密度），不取设备真实 densityDpi：
 * 后者在 640dpi 屏上会把分母放大 4 倍，与用户在其他地图软件里看到的比例尺对不上。
 * 这个值只影响**显示的数字**，不影响渲染（渲染走 zoom）。
 */
object ScaleRatio {

    /** osmdroid 瓦片边长（px）。 */
    const val TILE_SIZE_PX = 256.0

    /** WGS84 长半轴（m），与 osmdroid `TileSystem` 同值。 */
    const val EARTH_RADIUS_M = 6378137.0

    /** 比例尺换算的基准像素密度（dpi）。 */
    const val REFERENCE_DPI = 160.0

    /** 1 英寸 = 0.0254 m。 */
    const val METERS_PER_INCH = 0.0254

    /** 纬度钳制上限：墨卡托在极点发散，超出即无意义。 */
    const val MAX_ABS_LATITUDE = 85.0

    /**
     * 地面分辨率：该纬度、该 zoom 下 1 像素代表多少米。
     *
     * 纬度先钳到 ±85°，避免 cos→0 时除零/无穷。
     */
    fun metersPerPixel(zoom: Double, latitude: Double): Double {
        val lat = latitude.coerceIn(-MAX_ABS_LATITUDE, MAX_ABS_LATITUDE)
        val worldMeters = 2 * PI * EARTH_RADIUS_M * cos(lat * PI / 180.0)
        return worldMeters / (TILE_SIZE_PX * 2.0.pow(zoom))
    }

    /** 显示比例分母：zoom → 1:N 的 N。 */
    fun denominator(zoom: Double, latitude: Double): Double =
        metersPerPixel(zoom, latitude) * REFERENCE_DPI / METERS_PER_INCH

    /**
     * 反算：想把标注卡在 1:N，需要哪个 zoom。
     *
     * 分母 <= 0 或非有限值时返回 0（UI 输入框空/脏数据时不要炸）。
     */
    fun zoomForDenominator(denominator: Double, latitude: Double): Double {
        if (!denominator.isFinite() || denominator <= 0.0) return 0.0
        val lat = latitude.coerceIn(-MAX_ABS_LATITUDE, MAX_ABS_LATITUDE)
        val worldMeters = 2 * PI * EARTH_RADIUS_M * cos(lat * PI / 180.0)
        val targetMpp = denominator * METERS_PER_INCH / REFERENCE_DPI
        if (targetMpp <= 0.0) return 0.0
        return log2(worldMeters / (TILE_SIZE_PX * targetMpp))
    }

    /**
     * 给 UI 的短标签：`1:13100`。
     *
     * 分母分档，避免极端 zoom 把一行撑满（真机踩过：zoom=0 显示 `1:857362100`，
     * zoom=30 因取整显示成 `1:0`）：
     * - `>= 1000 万` → `1:8.6亿`（全球视图只可能是这种情况，给个量级就够）
     * - `>= 1 万` → 取整到百位 `1:13100`
     * - `>= 1` → 整数 `1:817`
     * - `< 1` → `1:1`（放大到超过 1:1 在屏幕上无法表达，不许显示 0）
     */
    fun label(zoom: Double, latitude: Double): String {
        val d = denominator(zoom, latitude)
        if (!d.isFinite() || d <= 0.0) return "—"
        return when {
            d >= 10_000_000.0 -> "1:${((d / 100_000_000.0) * 10).toLong() / 10.0}亿"
            d >= 10_000.0 -> "1:${(d / 100).toLong() * 100}"
            d >= 1.0 -> "1:${d.toLong()}"
            else -> "1:1"
        }
    }

    private fun log2(value: Double): Double {
        if (!value.isFinite() || value <= 0.0) return 0.0
        return kotlin.math.ln(value) / kotlin.math.ln(2.0)
    }
}
