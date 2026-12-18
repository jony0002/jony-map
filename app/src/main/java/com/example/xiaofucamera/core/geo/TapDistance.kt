package com.example.xiaofucamera.core.geo

import com.example.xiaofucamera.domain.model.GeoCoordinate
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * 「点击位置 → 点/线要素」的地面距离（米）。r51：点要素与线要素的点选判据。
 *
 * ## 为什么用局部平面而不是逐段大圆
 *
 * 判据只关心 `≤ 24dp` 这种量级的距离（zoom 16 下约 2~30m），把点击点当原点的
 * 等距圆柱投影在几公里内误差远小于一个像素；反过来逐段 `atan2` 的大圆公式
 * 既慢（密集线要素上千段）又难在单测里写清楚边界值。
 *
 * 与 [com.example.xiaofucamera.core.ar.GeoMath.horizontalDistanceMeters]（ECEF→ENU）
 * 的分工：那个用于"几百米到几公里"的真实测距（AR 投影），误差要求更严；
 * 这里只做"手指够不够近"的门槛判定，同一份口径下 `x=R·Δlon·cosφ, y=R·Δlat`
 * 已足够，而且当 threshold 本身由屏幕 dp 换算来时，两者的一致比精度更重要。
 */
object TapDistance {

    /** WGS84 长半轴（与 Web Mercator 换算同源，见 TapTolerance.metersPerPixel）。 */
    private const val EARTH_RADIUS_M = 6378137.0

    /**
     * 点击点到某点的距离（米）。
     */
    fun pointToPointMeters(
        tapLat: Double,
        tapLon: Double,
        lat: Double,
        lon: Double
    ): Double {
        val y = Math.toRadians(lat - tapLat) * EARTH_RADIUS_M
        val x = Math.toRadians(lon - tapLon) * EARTH_RADIUS_M * cos(Math.toRadians(tapLat))
        return hypot(x, y)
    }

    /**
     * 点击点到折线（[points] 顺序连接）的最小距离（米）。
     *
     * - 少于 2 个顶点 → 退化成"到该点的距离"；
     * - 超过 2 个顶点 → 逐段取最小。线段距离在局部平面里算：把两端点投到以点击点为
     *   原点的平面上，再求"原点到线段"的距离（点积投影 + 钳制到端点）。
     */
    fun pointToLineMeters(
        tapLat: Double,
        tapLon: Double,
        points: List<GeoCoordinate>
    ): Double {
        if (points.isEmpty()) return Double.MAX_VALUE
        if (points.size == 1) {
            return pointToPointMeters(tapLat, tapLon, points[0].latitude, points[0].longitude)
        }
        val cosLat = cos(Math.toRadians(tapLat))
        var best = Double.MAX_VALUE
        for (i in 0 until points.size - 1) {
            val ax = Math.toRadians(points[i].longitude - tapLon) * EARTH_RADIUS_M * cosLat
            val ay = Math.toRadians(points[i].latitude - tapLat) * EARTH_RADIUS_M
            val bx = Math.toRadians(points[i + 1].longitude - tapLon) * EARTH_RADIUS_M * cosLat
            val by = Math.toRadians(points[i + 1].latitude - tapLat) * EARTH_RADIUS_M
            val d = originToSegment(ax, ay, bx, by)
            if (d < best) best = d
        }
        return best
    }

    /** 原点到线段 (ax,ay)-(bx,by) 的距离（平面）。 */
    private fun originToSegment(ax: Double, ay: Double, bx: Double, by: Double): Double {
        val dx = bx - ax
        val dy = by - ay
        val lenSq = dx * dx + dy * dy
        if (lenSq <= 0.0) return hypot(ax, ay) // 退化线段（两端重合）
        // 原点在线段参数上的投影位置，钳到 [0,1]
        val t = (-(ax * dx + ay * dy) / lenSq).coerceIn(0.0, 1.0)
        val px = ax + t * dx
        val py = ay + t * dy
        return sqrt(px * px + py * py)
    }

    /** 两点是否在同一个"是否有限"意义上可用（防 KML 里的 NaN 坐标把最小距离算成 NaN）。 */
    fun isFinite(lat: Double, lon: Double): Boolean =
        lat.isFinite() && lon.isFinite() && abs(lat) <= 90.0 && abs(lon) <= 180.0

    /**
     * 「这个距离算不算命中」的**唯一判据**：`≤` 容差。
     *
     * 单独抽出来是为了让边界可测：真实几何里"恰好 20.000000m"几乎不可能出现，
     * 三角函数一算就差 1e-12，`<` 与 `≤` 在集成用例里**判不出来**（r51 变异验证实测：
     * 把 `<=` 改成 `<`，集成用例照样全绿）。所以把比较收在这里，用精确的 20.0 直接断言。
     *
     * @param toleranceMeters ≤ 0 表示"不做吸附"（显式守卫，连 d==0 也不吸附）。
     *   相机页与地图页都按 24dp 换算后传入；漏传即恒不吸附，点/线永远点不中。
     */
    fun withinTolerance(distanceMeters: Double, toleranceMeters: Double): Boolean =
        toleranceMeters > 0.0 && distanceMeters.isFinite() && distanceMeters <= toleranceMeters
}
