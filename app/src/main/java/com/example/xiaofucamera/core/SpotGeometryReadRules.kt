package com.example.xiaofucamera.core

/**
 * 选中要素几何的**读取口径**规则（r30）。
 *
 * 起因：点图层的状态栏一直显示「量测中…」且坐标为空，排查出两条链叠加：
 * 1. 点要素的原始环读不出来（`SpotGeometryStore.parseFirstRing` 的入口长度守卫
 *    把 20 字节的点记录直接挡掉）→ 量测/坐标全空；
 * 2. 几何类型在「环读取成功」之后才赋值，读不到就停在初值 UNKNOWN → 套面模板。
 *
 * 本对象只负责「拿到几何后怎么读」的纯判定，无 Android 依赖：
 * - 点要素坐标 = **内存里的单点环**（`[lon, lat]`），同步取值——不经 GPS 定位流、
 *   不进量测分支（点几何没有面积/长度概念，不该出现「量测中」中间态）；
 * - 只有线/面才需要量测。
 */
object SpotGeometryReadRules {

    /** 单点环的 float 个数：`[lon, lat]`。 */
    private const val POINT_RING_SIZE = 2

    /**
     * 点要素自身坐标 → `(lat, lon)`。
     *
     * 输入是 [com.example.xiaofucamera.data.spot.SpotGeometryStore.ringArray] 的
     * 内存数组（`2i=lon, 2i+1=lat`），**同步、零 IO**。非单点环 / 空环返回 null
     * （由调用方决定是否回读文件兜底）。
     */
    fun pointOf(ring: FloatArray?): Pair<Double, Double>? {
        if (ring == null || ring.size != POINT_RING_SIZE) return null
        return ring[1].toDouble() to ring[0].toDouble() // lat to lon
    }
}
