package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.Spot
import com.example.xiaofucamera.domain.model.SpotCentroid
import com.example.xiaofucamera.domain.model.SpotPack

/**
 * KML/KMZ 要素 → 任务包（r56b 从 `MapScreen` 里抽出来，为了能单测内存语义）。
 *
 * ## 为什么必须抽出来
 *
 * 原来这段逻辑在 Composable 的局部函数里，单测够不着——而它恰恰是 r56a 两次 OOM
 * 的根因：每个多边形环被**复制**成一份 `JsonArray[JsonArray[JsonArray[prim…]]]`
 * 塞进 `Spot.geometry`，随 `SpotRepository._packs` 常驻。1 万图斑 / 240 万顶点下
 * 是千万级对象（JVM 实测常驻 +643MB），402MB 堆必炸。
 *
 * 抽出来之后有一条硬断言可以钉住它：**`Spot.ring` 与 `MapFeature.coordinates` 是
 * 同一个 List 实例**（`assertSame`）。任何"再复制一份"的改动都会立刻变红。
 *
 * ## 契约不变
 *
 * - 只把面要素转成图斑（点/线没有"图斑"语义，与旧行为一致）；
 * - `spotId` 仍走 [KmlSpotIdResolver]，取不到就跳过该要素；
 * - `geometry` 置 null：KML 派生包**不落盘**，GeoJSON 树没有任何消费者，
 *   所有读取方都经 [SpotGeometryResolver.outerRing] 走 `ring`。
 */
object SpotPackBuilder {

    fun fromFeatures(
        packName: String,
        features: List<MapFeature>,
        idField: String? = null,
    ): SpotPack {
        val spots = ArrayList<Spot>()
        for (feature in features) {
            if (feature.type != FeatureType.POLYGON) continue
            val spotId = KmlSpotIdResolver.spotIdOf(feature, idField) ?: continue
            val ring = feature.coordinates
            val spot = Spot(
                spotId = spotId,
                rawSpotId = KmlSpotIdResolver.rawSpotIdOf(feature, idField),
                centroid = centroidOf(ring),
            )
            // 关键：**引用**，不是复制。见类注释。
            spot.ring = ring
            spots.add(spot)
        }
        return SpotPack(version = 1, packName = packName, spots = spots)
    }

    /** 顶点均值质心；空环返回 null（与旧实现逐字一致）。 */
    private fun centroidOf(ring: List<com.example.xiaofucamera.domain.model.GeoCoordinate>): SpotCentroid? {
        if (ring.isEmpty()) return null
        var lonSum = 0.0
        var latSum = 0.0
        for (point in ring) {
            lonSum += point.longitude
            latSum += point.latitude
        }
        return SpotCentroid(lon = lonSum / ring.size, lat = latSum / ring.size)
    }
}
