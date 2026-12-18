package com.example.xiaofucamera.core.index

import com.example.xiaofucamera.core.geo.GeoConstants
import com.example.xiaofucamera.domain.model.MapFeature
import kotlin.math.abs
import kotlin.math.cos

/**
 * 点选预筛用的**空间索引**（r56b 夜：JVM 预赛 A/B 的两个候选共同契约）。
 *
 * ## 定位（与 r55d 的关系）
 *
 * `FeatureBbox` 是"精确判定前的一级过滤"：每个面 4 次比较。但当图层有 1 万要素时，
 * 一级过滤本身就是 1 万次循环（r56a 实测 3000 要素 `tap_hit` 115ms，1 万外推 ~400ms）。
 * 索引是它的**上游**：先用空间结构把候选压到个位数，再走 bbox + 射线法。
 *
 * 索引**不替换** `FeatureBbox`，也不改 `JtsPointInPolygon`：返回的候选仍要过这两道。
 * 因此索引返回"多几个"是安全的（只是慢一点），返回"少一个"才是 bug —— 所有实现
 * 的边界口径统一为 **MBR 与查询矩形相交（含边界）**。
 *
 * ## 为什么不用 R-Tree 库 / JTS
 *
 * r56 架构红线：不引入新依赖。两个实现都自己写（[GridSpatialIndex] 约 150 行、
 * [StrTreeSpatialIndex] 约 170 行），纯 JVM 可测。
 *
 * ## 线程
 *
 * `build()` 之后结构**只读**，查询无状态（可变的是 `stamp`/`queryId`，见各实现），
 * 因此可以在 IO 线程建、主线程查；但**同一个实例不要并发查询**（点选本来就在主线程）。
 */
interface SpatialIndex {

    /** 建索引的要素数（bbox 为空被过滤掉的不计）。 */
    val size: Int

    /** 结构占用估算（字节）：用于 A/B 的「索引内存 ≤ 8MB」判据。 */
    val memoryBytes: Long

    /**
     * 遍历"MBR 与查询矩形相交"的候选要素下标。
     *
     * @param toleranceMeters 屏幕容差（点/线吸附用）。面的点选传 0。
     *   实现按 `tolerance` 外扩查询矩形，因此调用方**不必**自己外扩。
     * @param action 收到**原始 `features` 列表下标**（空几何被过滤后槽位会压缩，
     *   实现内部负责还原，调用方拿到的下标可以直接回查 `features[i]`）；
     *   **同一下标只会回调一次**（实现内部去重）。
     */
    fun forEachCandidate(
        latitude: Double,
        longitude: Double,
        toleranceMeters: Double,
        action: (Int) -> Unit,
    )

    /** 建索引。可重复调用（重建覆盖），但**已 build 的实例插入**要抛异常（见实现）。 */
    fun build(features: List<MapFeature>)
}

/**
 * 查询矩形（度）：`[minLon, minLat, maxLon, maxLat]`，与 `FeatureBbox` 同序。
 *
 * 容差换算只在这里做一次，两个索引共用 —— 避免"网格用 111320、树用 111000"
 * 这种口径分裂（半径差 0.3% 在 24dp 容差上是 7cm，不影响命中，但会让 A/B 的
 * 候选数不可比）。
 */
internal object QueryRect {

    /** 每度经度的米数按**查询纬度**折算（`cos(lat)`），纬度用 [GeoConstants] 唯一出处。 */
    fun of(latitude: Double, longitude: Double, toleranceMeters: Double): DoubleArray {
        val tol = if (toleranceMeters.isFinite() && toleranceMeters > 0.0) toleranceMeters else 0.0
        val dLat = tol / GeoConstants.METERS_PER_DEGREE_LAT
        val cosLat = abs(cos(Math.toRadians(latitude))).coerceAtLeast(1e-6)
        val dLon = tol / (GeoConstants.METERS_PER_DEGREE_LAT * cosLat)
        return doubleArrayOf(longitude - dLon, latitude - dLat, longitude + dLon, latitude + dLat)
    }

    /** 矩形相交（**含边界**，与 `FeatureBbox.contains` 同口径）。 */
    fun intersects(bbox: DoubleArray, rect: DoubleArray): Boolean =
        bbox[0] <= rect[2] && bbox[2] >= rect[0] && bbox[1] <= rect[3] && bbox[3] >= rect[1]

    /** 点是否落在 bbox 内（含边界）；A/B 里统计"命中真值"用。 */
    fun contains(bbox: DoubleArray, latitude: Double, longitude: Double): Boolean =
        longitude >= bbox[0] && longitude <= bbox[2] &&
            latitude >= bbox[1] && latitude <= bbox[3]
}
