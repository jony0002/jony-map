package com.example.xiaofucamera.data.spot

/**
 * 地图点选容差换算（v0.2.1 批复：面容差 + zoom 守卫）。
 *
 * - 点要素容差 [POINT_DP]：沿 v0.2.1 第 4 件口径（24dp）；
 * - 面要素容差 [POLYGON_DP]：PIP 失败后的二级「边界距离」判定半径（12dp），
 *   标定依据：林场 573 有效要素全部为线状窄条（中位平均宽 3.5m、命中的 1261
 *   平均宽 6.8m），zoom14-16 下 12dp≈1.5-4m，恰好覆盖窄条边缘又小于相邻
 *   窄条间距的半宽，配唯一性检查（nearest×0.5 < second）防密集误选；
 * - **zoom 守卫**：zoom < [MIN_POLYGON_ZOOM] 时容差一律返回 0（禁用拾取）。
 *   实测 zoom3 时 metersPerPixel≈39km，24dp 换算出 209km 容差——可跨 200km
 *   误命中；低 zoom 下 dp 容差换算失真，宁可要求用户放大（不崩、不错选）。
 *
 * 纯函数：unit test 直接覆盖。
 */
object TapTolerance {

    /** 点要素屏幕容差（dp）。 */
    const val POINT_DP = 24f

    /** 面要素边界距离容差（dp）。 */
    const val POLYGON_DP = 12f

    /** 面容差最低可用 zoom（低于此值禁用容差拾取，只允许精确 PIP）。 */
    const val MIN_POLYGON_ZOOM = 10.0

    /**
     * Web Mercator 米/像素（osmdroid 同公式）。
     * [zoom] 可为小数（osmdroid 双缩放）。
     */
    fun metersPerPixel(latitude: Double, zoom: Double): Double =
        156543.03392 * kotlin.math.cos(Math.toRadians(latitude)) / Math.pow(2.0, zoom)

    /** 点要素容差（米）。zoom 守卫同面容差（低 zoom 点容差同样失真）。 */
    fun pointToleranceMeters(latitude: Double, zoom: Double, density: Float): Double {
        val mpp = metersPerPixel(latitude, zoom)
        return if (zoom < MIN_POLYGON_ZOOM) 0.0 else POINT_DP * density * mpp
    }

    /** 面要素边界距离容差（米）；zoom < [MIN_POLYGON_ZOOM] → 0（守卫）。 */
    fun polygonToleranceMeters(latitude: Double, zoom: Double, density: Float): Double {
        val mpp = metersPerPixel(latitude, zoom)
        return if (zoom < MIN_POLYGON_ZOOM) 0.0 else POLYGON_DP * density * mpp
    }
}
