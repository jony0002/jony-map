package com.example.xiaofucamera.core.render

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.tan

/**
 * 墨卡托屏幕投影（r56c）：把「经纬度 → 屏幕像素」变成**不可变的纯函数对象**。
 *
 * ## 为什么不用 osmdroid 的 `Projection`
 *
 * 快照构建在**后台线程**跑。osmdroid 的 `Projection.toPixels` 每次都回头读
 * `MapView` 的当前中心/缩放/尺寸——后台线程读 View 状态，轻则取到半新半旧的
 * 视口（图斑整体偏移），重则在主线程改状态时读到撕裂值。所以必须把投影
 * **拍成一份快照**再带走。
 *
 * ## 怎么保证与 osmdroid 逐像素一致
 *
 * 不做「凭公式重写一遍」的冒险：构造函数由**主线程用真实 Projection 标定**
 * （[calibrate]）——取视口中心与「中心 + dLon」两点的真实像素，得到
 * `pxPerDegLon`，再按 Web 墨卡托的固有比例 `180/π` 推出纬度方向的系数。
 *
 * 于是：
 * - 经度方向线性（墨卡托 x 与经度成正比），逐位等于 osmdroid；
 * - 纬度方向走 `ln(tan(π/4 + φ/2))`（墨卡托 y），**不是**线性近似，
 *   跨几十公里也不会有"越靠边越偏"的问题；
 * - 任何常数偏移都被标定吸收，不需要猜 osmdroid 的 `+0.5` 像素约定。
 *
 * 前提：地图 rotation = 0（本 app 从未开启旋转，见 `MapViewFactory`）。
 */
class MercatorProjector private constructor(
    /** 锚点：视口中心在屏幕上的像素。 */
    private val anchorX: Double,
    private val anchorY: Double,
    private val lat0: Double,
    private val lon0: Double,
    /** 每度经度对应的像素数（含缩放）。 */
    private val pxPerDegLon: Double,
) : ScreenProjector {

    private val my0: Double = mercatorY(lat0)

    /**
     * 每单位墨卡托 y 对应的像素（负号：纬度越大 y 越小）。
     *
     * 推导：世界宽度 `W = 360 · pxPerDegLon`，墨卡托 y 的世界坐标是
     * `(1 − mercatorY/π) / 2 · W`，对 mercatorY 求导得 `−W / (2π)`
     * = `−pxPerDegLon · 180/π`。所以系数是 **RAD_TO_DEG**（≈57.3），
     * 不是 `π/180`。
     *
     * ⛔ r56c 首版把这里写成 `× DEG_TO_RAD`（≈0.01745），纬度方向被压缩
     * 3283 倍 —— 真机上表现为「所有图斑压成一条 1 像素高的横线」，
     * 而 features/verts 计数、帧率、桶数全部正常。单测当时只断言了
     * 「纬度递增 y 递减」「高纬每度更多」这类**相对**性质，绝对量级没人管，
     * 于是绿着上线。现在的用例直接钉住「锚点纬度处 dy/dφ = pxPerDegLon/cosφ」。
     */
    private val pxPerMercator: Double = -pxPerDegLon / DEG_TO_RAD

    override fun project(latitude: Double, longitude: Double, out: FloatArray) {
        out[0] = (anchorX + pxPerDegLon * (longitude - lon0)).toFloat()
        out[1] = (anchorY + pxPerMercator * (mercatorY(latitude) - my0)).toFloat()
    }

    /** 供测试与日志：把屏幕像素反算回经度（只反算经度，纬度方向非线性）。 */
    fun longitudeAt(x: Float): Double = lon0 + (x - anchorX) / pxPerDegLon

    /** 供测试与日志。 */
    val scale: Double get() = pxPerDegLon

    companion object {
        private const val DEG_TO_RAD = PI / 180.0

        /** 墨卡托 y（无量纲）：`ln(tan(π/4 + φ/2))`。 */
        fun mercatorY(latitudeDeg: Double): Double {
            // 极点附近 tan 发散；钳到 ±85.0511°（Web 墨卡托的理论边界）
            val lat = latitudeDeg.coerceIn(-85.0511, 85.0511)
            return ln(tan(PI / 4.0 + lat * DEG_TO_RAD / 2.0))
        }

        /**
         * 用真实投影标定。
         *
         * @param anchorX/anchorY 视口中心 `(lat0, lon0)` 的真实屏幕像素
         * @param probeX 视口中心 + [probeLonDelta] 经度的真实屏幕 x
         * @return null = 标定失败（两点重合/非有限值），调用方应放弃本次构建
         */
        fun calibrate(
            lat0: Double,
            lon0: Double,
            anchorX: Double,
            anchorY: Double,
            probeX: Double,
            probeLonDelta: Double,
        ): MercatorProjector? {
            if (!lat0.isFinite() || !lon0.isFinite()) return null
            if (!anchorX.isFinite() || !anchorY.isFinite() || !probeX.isFinite()) return null
            if (abs(probeLonDelta) < 1e-12) return null
            val scale = (probeX - anchorX) / probeLonDelta
            if (!scale.isFinite() || scale <= 0.0) return null
            return MercatorProjector(anchorX, anchorY, lat0, lon0, scale)
        }
    }
}
