package com.example.xiaofucamera.core.geomag

/**
 * 水印「方位 / 方位角」行的**取数口径**（真北）。
 *
 * ## 为什么需要它
 *
 * 水印有两个调用点（取景预览、成片渲染），两处必须给出**同一个数**，否则
 * 「看到什么就拍出什么」这条纪律当场破功。此前两处各写各的：预览传 `magneticAzimuth`、
 * 成片传 `metadata.orientation`（也是磁北），于是水印与同屏的十字标/方位读数
 * 差一个磁偏角（北京 7.5°，肉眼可见）。把换算收敛到这一个函数，两个调用点都只调它，
 * 就不会再出现"改了一处漏了另一处"。
 *
 * ## 为什么把磁偏角做成参数
 *
 * [com.example.xiaofucamera.core.geomag.MagneticDeclination] 依赖 Android 的
 * `GeomagneticField`，单测里拿到的永远是 0，断言不出任何东西。拆成
 * [resolveWithDeclination]（纯 JVM，磁偏角由外部注入）+ [resolve]（按坐标取 D 后转调）两层，
 * 前者可以被单测钉死符号与回绕，后者只剩"取 D"这一句无逻辑的胶水。
 */
object WatermarkAzimuth {

    /**
     * 纯 JVM 口径换算：磁北 → 真北。
     *
     * @param magneticAzimuthDeg 姿态源读数（磁北）
     * @param declinationDeg 该位置的磁偏角（东正西负）；**null = 无从修正**（无坐标），原值归一后返回
     * @return 真北方位角，`[0, 360)`
     *
     * 只做**一次**修正。调用方若已经传了真北值进来，这里会再加一遍 D ——
     * 误差翻倍且不会报错。判定责任在调用方：入口只有 [resolve] 一个，
     * 它接收的永远是 `orientation.azimuth`（磁北）。
     */
    fun resolveWithDeclination(magneticAzimuthDeg: Float, declinationDeg: Float?): Float =
        if (declinationDeg == null) {
            TrueNorth.normalize360(magneticAzimuthDeg)
        } else {
            TrueNorth.applyDeclination(magneticAzimuthDeg, declinationDeg)
        }

    /**
     * 按**给定坐标**取磁偏角后换算（Android 侧入口）。
     *
     * @param latitude/longitude 坐标；任一为 null 时退回磁北原值
     *   （没有坐标就无从算 D，此时"显示磁北"比"显示一个凭空的值"诚实）
     * @param altitudeM 海拔（米），缺省 0：磁偏角随高度变化极小
     *
     * ⚠️ 历史照片要传**照片自己的坐标**，不是当前位置（外业一天跑几十公里，
     * 用当前位置的 D 去换算历史照片属于口径错误，虽然量小）。
     */
    fun resolve(
        magneticAzimuthDeg: Float,
        latitude: Double?,
        longitude: Double?,
        altitudeM: Double? = null
    ): Float {
        if (latitude == null || longitude == null) {
            return resolveWithDeclination(magneticAzimuthDeg, null)
        }
        val declination = MagneticDeclination.declinationDeg(
            latitude,
            longitude,
            if (altitudeM != null && altitudeM.isFinite()) altitudeM else 0.0
        )
        return resolveWithDeclination(magneticAzimuthDeg, declination)
    }
}
