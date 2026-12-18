package com.example.xiaofucamera.core.ar

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * WGS84 ↔ ECEF ↔ ENU 坐标换算（纯 JVM，零 Android 依赖）。
 *
 * 与桌面端 `tongshan_forest/utils/photo_ar_projector.py` 同构：
 * 桌面端用 pyproj（EPSG:4979 ↔ 4978），这里用标准椭球公式手写——两者数学等价，
 * 差异仅在浮点末位。
 *
 * ## 为什么不用 `Location.distanceTo` 之类现成 API
 *
 * 投影需要的是**三维直角坐标**（ECEF→ENU），不是球面距离。球面近似在几十米尺度
 * 误差可忽略，但转成 ENU 三轴分量时高度分量必须精确，否则俯仰角直接算错。
 *
 * ## 常数口径
 *
 * - 长半轴 a = 6378137.0 m、扁率 f = 1/298.257223563（WGS84 定义值）
 * - 第一偏心率平方 e² = f(2−f) = 6.69437999014e-3
 *
 * 这些是**定义值不是测量值**，不需要按机型/区域修正，也不允许被外部参数覆盖。
 */
object GeoMath {

    /** WGS84 长半轴（米）。 */
    const val SEMI_MAJOR_AXIS_M: Double = 6378137.0

    /** WGS84 扁率。 */
    const val FLATTENING: Double = 1.0 / 298.257223563

    /** 第一偏心率平方 e² = f(2−f)。 */
    val ECCENTRICITY_SQ: Double = FLATTENING * (2.0 - FLATTENING)

    /**
     * WGS84 经纬高 → ECEF 地心直角坐标（米）。
     *
     * ```
     * N = a / √(1 − e²·sin²φ)
     * X = (N + h)·cosφ·cosλ
     * Y = (N + h)·cosφ·sinλ
     * Z = (N(1−e²) + h)·sinφ
     * ```
     *
     * @param lonDeg 经度（度，东正）
     * @param latDeg 纬度（度，北正）
     * @param altM 椭球高（米）。注意：GPS 海拔的椭球高/正高口径差异在
     *   [GroundPlane] 里用「相对高差」规避，本函数不猜测口径。
     * @return [X, Y, Z]（米）
     */
    fun wgs84ToEcef(lonDeg: Double, latDeg: Double, altM: Double): DoubleArray {
        val lam = Math.toRadians(lonDeg)
        val phi = Math.toRadians(latDeg)
        val sinPhi = sin(phi)
        val cosPhi = cos(phi)
        val n = SEMI_MAJOR_AXIS_M / sqrt(1.0 - ECCENTRICITY_SQ * sinPhi * sinPhi)
        return doubleArrayOf(
            (n + altM) * cosPhi * cos(lam),
            (n + altM) * cosPhi * sin(lam),
            (n * (1.0 - ECCENTRICITY_SQ) + altM) * sinPhi
        )
    }

    /**
     * ECEF → ENU 的 3×3 旋转矩阵（行主序），站心由经纬度决定。
     *
     * ```
     *      [ −sinλ            cosλ             0    ]
     * R =  [ −sinφ·cosλ      −sinφ·sinλ       cosφ ]
     *      [  cosφ·cosλ       cosφ·sinλ        sinφ ]
     * ```
     *
     * 只与站心经纬度有关（与高程无关），可在构造投影器时算一次反复使用。
     */
    fun enuRotation(lonDeg: Double, latDeg: Double): Array<DoubleArray> {
        val lam = Math.toRadians(lonDeg)
        val phi = Math.toRadians(latDeg)
        val sinLam = sin(lam)
        val cosLam = cos(lam)
        val sinPhi = sin(phi)
        val cosPhi = cos(phi)
        return arrayOf(
            doubleArrayOf(-sinLam, cosLam, 0.0),
            doubleArrayOf(-sinPhi * cosLam, -sinPhi * sinLam, cosPhi),
            doubleArrayOf(cosPhi * cosLam, cosPhi * sinLam, sinPhi)
        )
    }

    /**
     * ECEF 目标点 → 以站心为原点的 ENU 分量。
     *
     * @param rotation [enuRotation] 的产物
     * @param originEcef 站心 ECEF
     * @param pointEcef 目标点 ECEF
     * @return [E（东）, N（北）, U（天）]，单位米
     */
    fun ecefToEnu(
        rotation: Array<DoubleArray>,
        originEcef: DoubleArray,
        pointEcef: DoubleArray
    ): DoubleArray {
        val dx = pointEcef[0] - originEcef[0]
        val dy = pointEcef[1] - originEcef[1]
        val dz = pointEcef[2] - originEcef[2]
        return doubleArrayOf(
            rotation[0][0] * dx + rotation[0][1] * dy + rotation[0][2] * dz,
            rotation[1][0] * dx + rotation[1][1] * dy + rotation[1][2] * dz,
            rotation[2][0] * dx + rotation[2][1] * dy + rotation[2][2] * dz
        )
    }

    /**
     * 两点水平距离（米）。
     *
     * 实现用 **ECEF→ENU 的水平分量**，而不是 Haversine 球面公式：
     * 球面公式把地球当正球（半径取长半轴），在 30°N 处与椭球局部曲率半径相差约 0.7%
     * ——100m 上就是 0.7m 的系统差。ENU 分量与投影用的是同一套椭球数学，
     * 在米级尺度精度优于 1cm，也避免了"显示距离"与"投影位置"不自洽。
     *
     * **仅用于 HUD 显示与精度提示**，不参与投影。
     *
     * @param altM 两点共同的高程（米，默认 0）。同高程下平面距离等于地表弧长
     */
    fun horizontalDistanceMeters(
        lon1Deg: Double,
        lat1Deg: Double,
        lon2Deg: Double,
        lat2Deg: Double,
        altM: Double = 0.0
    ): Double {
        val rotation = enuRotation(lon1Deg, lat1Deg)
        val origin = wgs84ToEcef(lon1Deg, lat1Deg, altM)
        val target = wgs84ToEcef(lon2Deg, lat2Deg, altM)
        val enu = ecefToEnu(rotation, origin, target)
        return sqrt(enu[0] * enu[0] + enu[1] * enu[1])
    }

    /**
     * 从 (lon, lat) 出发，按「东 e 米、北 n 米」平移后的经纬度（度）。
     *
     * 只在**建单测锚点 / 造演示数据**时用；生产路径不应靠它做坐标推算——
     * 平面近似在公里级以上会明显失真，而图斑顶点本来就带真实经纬度。
     *
     * @return [lon, lat]
     */
    fun offsetMeters(lonDeg: Double, latDeg: Double, eastM: Double, northM: Double): DoubleArray {
        // WGS84 子午圈/卯酉圈曲率半径，比固定 111320 更准（30°N 处纬度弧长 110852 m/度）
        val phi = Math.toRadians(latDeg)
        val sinPhi = sin(phi)
        val w = sqrt(1.0 - ECCENTRICITY_SQ * sinPhi * sinPhi)
        val meridional = SEMI_MAJOR_AXIS_M * (1.0 - ECCENTRICITY_SQ) / (w * w * w)
        val primeVertical = SEMI_MAJOR_AXIS_M / w
        val metersPerDegLat = Math.toRadians(1.0) * meridional
        val metersPerDegLon = Math.toRadians(1.0) * primeVertical * cos(phi)
        return doubleArrayOf(
            lonDeg + eastM / metersPerDegLon,
            latDeg + northM / metersPerDegLat
        )
    }

    /**
     * 由 (lon, lat) 与方位角求目标点方位角（度，北 0 顺时针）。
     *
     * 用于「最近图斑方位」HUD（AR ①档）。同样只做显示，不参与投影。
     */
    fun bearingDegrees(
        fromLonDeg: Double,
        fromLatDeg: Double,
        toLonDeg: Double,
        toLatDeg: Double
    ): Double {
        val phi1 = Math.toRadians(fromLatDeg)
        val phi2 = Math.toRadians(toLatDeg)
        val dLam = Math.toRadians(toLonDeg - fromLonDeg)
        val y = sin(dLam) * cos(phi2)
        val x = cos(phi1) * sin(phi2) - sin(phi1) * cos(phi2) * cos(dLam)
        val deg = Math.toDegrees(atan2(y, x))
        return (deg + 360.0) % 360.0
    }
}
