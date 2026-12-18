package com.example.xiaofucamera.core.ar

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import kotlin.math.abs
import kotlin.math.cos

/**
 * 选中要素 → AR 绘制形态（v0.2.4 r52 引入，2026-12-04 修正为"线不展开"）。
 *
 * ## 为什么需要这一层
 *
 * AR 叠加本来只服务面图斑：`MapLayerSpotRing.resolve` 只认 `FeatureType.POLYGON`，
 * 于是点/线选中后 `ring == null` → 相机页 `ArOverlaySwitch.shouldRender` 判 false →
 * **AR 面板整块不出现**。真机上看起来就像"选中没生效"。
 *
 * ## 各类型的形态（唯一口径）
 *
 * - **面** → 原样输出为闭合环（顶点不足 3 个返回 null，与 `isRenderableRing` 一致）；
 * - **线** → **原样输出为开放折线**，不展开成细带。r52 曾把线展开成 0.7m 宽的
 *   闭合环，配合"只描边不填充"就变成两条平行边的空心走廊（15m 处约 50px 宽），
 *   现场看着既不像线也不像地块。现在线就是线：投影走 `projectPolyline`，
 *   描边一条，线宽由 `AR_RING_STROKE_DP` 决定（与屏幕无关，远近一样粗）。
 * - **点** → 以该点为中心、边长 [POINT_SIDE_M] 的正方形闭合环（现场看到的是一个小
 *   方框，正好框住脚边的点，比一个像素点更容易认）。
 *
 * ## 单位与精度
 *
 * 只有点的方框需要米→度换算，用局部等距圆柱近似（与 `TapDistance` 同一套）：
 * `x=R·Δlon·cosφ, y=R·Δlat`。尺度是 1 米量级，几公里内误差远小于一个像素。
 *
 * 纯 JVM、无 Android 依赖 —— 放 core 才能单测（形态、顶点数、闭合性、尺度、退化输入）。
 */
object SpotArGeometry {

    /** 点标记的边长（米）。1.2m 在 5~30m 观察距离下大小合适，且不会盖住地面参照物。 */
    const val POINT_SIDE_M: Double = 1.2

    /** 1 度纬度对应的米数（WGS84 平均值；局部近似足够）。 */
    private const val M_PER_DEG_LAT = 111_320.0

    /**
     * @return 可直接喂给 AR 投影的形态；空输入或几何退化（面不足 3 点）返回 null
     */
    fun shapeFor(type: FeatureType, coordinates: List<GeoCoordinate>): ArSpotShape? {
        val valid = coordinates.filter { it.latitude.isFinite() && it.longitude.isFinite() }
        if (valid.isEmpty()) return null
        return when (type) {
            FeatureType.POLYGON -> valid.takeIf { it.size >= 3 }
                ?.let { ArSpotShape(points = it, closed = true) }

            FeatureType.LINE -> lineShape(valid)
            FeatureType.POINT -> ArSpotShape(points = squareAround(valid.first()), closed = true)
        }
    }

    /**
     * 线要素：连续重复点去掉后原样返回（开放折线）。
     *
     * 单点线（数据里 `<LineString>` 只给了一个坐标，或去重后只剩一个）是退化数据，
     * 按点处理——"能看见"比"什么都没有"更符合现场预期。
     */
    private fun lineShape(points: List<GeoCoordinate>): ArSpotShape {
        val unique = ArrayList<GeoCoordinate>(points.size)
        for (p in points) {
            val last = unique.lastOrNull()
            if (last == null || !samePoint(last, p)) unique += p
        }
        return if (unique.size >= ArSpotShape.OPEN_MIN_VERTICES) {
            ArSpotShape(points = unique, closed = false)
        } else {
            ArSpotShape(points = squareAround(unique.first()), closed = true)
        }
    }

    /** 同一点判定（1e-9° ≈ 0.1mm，远小于任何真实点位差）。 */
    private fun samePoint(a: GeoCoordinate, b: GeoCoordinate): Boolean =
        abs(a.latitude - b.latitude) < 1e-9 && abs(a.longitude - b.longitude) < 1e-9

    /** 以 [center] 为中心的正方形（闭合：首尾同点，共 5 个顶点）。 */
    fun squareAround(center: GeoCoordinate): List<GeoCoordinate> {
        val half = POINT_SIDE_M / 2.0
        val dLat = half / M_PER_DEG_LAT
        val dLon = half / metersPerDegreeLon(center.latitude)
        val south = center.latitude - dLat
        val north = center.latitude + dLat
        val west = center.longitude - dLon
        val east = center.longitude + dLon
        // 逆时针：西南 → 东南 → 东北 → 西北 → 回到西南
        return listOf(
            GeoCoordinate(latitude = south, longitude = west),
            GeoCoordinate(latitude = south, longitude = east),
            GeoCoordinate(latitude = north, longitude = east),
            GeoCoordinate(latitude = north, longitude = west),
            GeoCoordinate(latitude = south, longitude = west),
        )
    }

    /** 该纬度上 1 度经度的米数（极区附近夹一个下限，避免除零）。 */
    private fun metersPerDegreeLon(latitude: Double): Double =
        (M_PER_DEG_LAT * cos(Math.toRadians(latitude))).let {
            if (abs(it) < 1e-6) 1e-6 else it
        }
}
