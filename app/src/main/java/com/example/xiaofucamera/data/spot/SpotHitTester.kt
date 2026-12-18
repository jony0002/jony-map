package com.example.xiaofucamera.data.spot

import com.example.xiaofucamera.core.KmlSpotIdResolver
import com.example.xiaofucamera.core.SpotIdSanitizer
import com.example.xiaofucamera.core.geo.TapDistance
import com.example.xiaofucamera.core.geom.FeatureBbox
import com.example.xiaofucamera.core.geom.JtsPointInPolygon
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.SpotHitCandidate
import com.example.xiaofucamera.domain.model.VectorSpotLayer

/**
 * 点选命中测试（相机页/地图页共用）——**几何决定命中，字段决定归档名**。
 *
 * 数据来源就是两条既有链路，不新建状态：
 * - [VectorSpotLayer]（SHP 直读）：简化环 + MBR 网格索引进 [JtsPointInPolygon]；
 * - [MapLayer]（KML/KMZ/任务包渲染层）：要素坐标直接进 [JtsPointInPolygon]。
 *
 * 调用约束：
 * - **必须在主线程调用**。SHP 分支复用了 `SpotGeometryStore.forEachMbrIntersecting`
 *   （内部带跨帧去重戳，设计上只给单线程用）。点大小的查询只命中一个网格，
 *   代价 = 该格内要素的 JTS 判定，与图层规模无关；放到 IO 线程反而会与渲染竞争。
 * - 结果超 [MAX_HITS] 即截断：候选列表是给人挑的，20 条足够且防止密集图层卡顿。
 *
 * 与旧 `SpotGeometryStore.hitTest` 的分工：后者是地图页既有点选（含屏幕容差、
 * 原始环终判、点要素半径），语义是"这一下点到的是哪个"；本对象是"这一点**落在
 * 哪些图斑里**"——集合语义，且不含容差（相机页点选点的是位置，不是手指误差）。
 */
object SpotHitTester {

    /** 候选上限（多命中列表最多展示这么多）。 */
    const val MAX_HITS = 20

    /**
     * @param isLayerActive 该 SHP 图层是否参与命中（visible && selectable）；
     *   未登记的图层由调用方按默认 true 处理。
     * @param mapLayers KML/KMZ/任务包渲染层。调用方应先按
     *   [MapLayerDisplayRules.selectableMapLayers] 过滤（勾选关闭 = 不参与点选；
     *   眼睛关闭同样不参与，本函数内还会再按 `isVisible` 拦一次）。
     * @param snapToleranceMeters 点要素/线要素的**屏幕容差**（米）。调用方用
     *   [TapTolerance.pointToleranceMeters]（24dp）换算后传入。
     *   ≤ 0 = 不做点/线吸附（只做面 PIP）。**地图页与相机页都必须传**：相机页的点击同样
     *   落在 MapView 上（大地图），两页是同一只手、同一块屏幕。此前相机页漏传（默认 0.0）
     *   导致 `withinTolerance(d, 0)` 恒 false，点/线要素在相机页永远点不中
     *   ——v0.2.4 r56c 连带缺陷，已修。
     * @return 候选列表；KML 分支按**与点击点的距离升序**（最近者在前，见 r51 判定）。
     */
    fun hit(
        vectorLayers: List<VectorSpotLayer>,
        isLayerActive: (layerName: String) -> Boolean,
        mapLayers: List<MapLayer>,
        latitude: Double,
        longitude: Double,
        snapToleranceMeters: Double = 0.0,
    ): List<SpotHitCandidate> {
        val out = ArrayList<SpotHitCandidate>(4)

        // ---- SHP 直读图层（几何在紧凑仓库里，MBR 网格预筛 + JTS 终判）----
        for (layer in vectorLayers) {
            if (out.size >= MAX_HITS) return out
            if (!isLayerActive(layer.layerName)) continue
            val lonF = longitude.toFloat()
            val latF = latitude.toFloat()
            // 点大小 bbox：网格查询只访问该点所在格（越大越慢，不需要任何外扩）
            layer.store.forEachMbrIntersecting(lonF, latF, lonF, latF) { i ->
                if (out.size >= MAX_HITS) return@forEachMbrIntersecting
                val ring = layer.store.ringArray(i) ?: return@forEachMbrIntersecting
                // 点要素（单点环）不参与面命中：相机页选图斑是为拍面，点到点要素无归档意义
                if (ring.size < 6) return@forEachMbrIntersecting
                if (!JtsPointInPolygon.isInside(ring, latitude, longitude)) {
                    return@forEachMbrIntersecting
                }
                val raw = layer.rawSpotIds.getOrNull(i)
                val spotId = layer.spotIds.getOrNull(i) ?: raw?.let {
                    SpotIdSanitizer.sanitizeSpotId(it)
                } ?: "#${i + 1}"
                out.add(
                    SpotHitCandidate(
                        layerName = layer.layerName,
                        spotId = spotId,
                        rawSpotId = raw,
                        featureIndex = i,
                        label = raw?.takeIf { it.isNotBlank() } ?: spotId,
                    )
                )
            }
        }

        // ---- KML/KMZ/任务包渲染层（要素直接持坐标）----
        // r51：三种几何各有判据 —— 面走 PIP，点走"到点的距离"，线走"到折线段的最小距离"。
        // 命中后**带上距离**再统一排序：同一次点击可能命中多个点要素（点阵）或多条线
        //（路网交叉），取最近的那个才是人想要的（裁定 4c）。
        val seen = HashSet<String>()
        val scored = ArrayList<Pair<SpotHitCandidate, Double>>(4)
        for (layer in mapLayers) {
            // 勾选（参与点选/拍照）与眼睛（渲染显示）是两个语义：眼睛关了本就不该命中。
            // 勾选关闭的层由调用方先过滤掉（MapLayerDisplayRules.selectableMapLayers）。
            if (!layer.isVisible) continue
            // 用下标遍历：**要素下标必须一起带出去**。KMZ 从 ArcGIS 导出时要素名可能
            // 全是 "0"（实测 r38 真机样例：6 个面全叫 "0"），若只按名字回查要素，
            // 高亮与 AR 环会永远落在第 0 个要素上——「点中 B、画的是 A」。
            layer.features.forEachIndexed { featureIndex, feature ->
                if (out.size + scored.size >= MAX_HITS) return@forEachIndexed
                val distanceM = distanceToFeature(
                    feature, latitude, longitude, snapToleranceMeters
                ) ?: return@forEachIndexed
                val raw = feature.name
                // 图斑 ID 字段（v0.2.4 批复二）：设了字段 → 用字段值，字段空 → 回退要素名，
                // 名字也空才不可选。判定与 SHP 同源 [KmlSpotIdResolver.spotIdOf]。
                val spotId = KmlSpotIdResolver.spotIdOf(feature, layer.idField)
                if (spotId == null) {
                    // **不许静默**（用户批复三·3）：几何确实命中了，却因为定不出 ID 被丢弃，
                    // 现场只会看到"这个图斑点不中"。留痕才能反查到是哪个要素、哪个字段。
                    android.util.Log.w(
                        "XC_SpotTap",
                        "图斑层「${layer.name}」要素#$featureIndex 几何命中点击点，" +
                            "但 ID 字段「${layer.idField}」为空且要素名也为空 → 不可选（无法定归档目录名）"
                    )
                    return@forEachIndexed
                }
                // 同名/同值要素会落到同一归档目录 —— 只保留一条候选，避免列表里出现
                // 若干条"看起来一样"的条目。但保留的是**真正包含点击点**的那个要素的
                // 下标（下标先到先得），因此高亮/AR 环仍指向用户点的那个几何。
                if (!seen.add(layer.name + "\u0000" + spotId)) return@forEachIndexed
                scored.add(
                    SpotHitCandidate(
                        layerName = layer.name,
                        spotId = spotId,
                        rawSpotId = KmlSpotIdResolver.rawSpotIdOf(feature, layer.idField) ?: raw,
                        featureIndex = featureIndex,
                        label = raw.ifBlank { spotId },
                        type = feature.type,
                    ) to distanceM
                )
            }
        }
        // 稳定排序：距离相同（面的距离恒为 0）时保持原有图层/要素顺序，
        // 于是"多面叠置"的既有展示口径一位不变。
        scored.sortedBy { it.second }.forEach { out.add(it.first) }
        return out
    }

    /**
     * 点击点到该要素的距离（米）；未命中返回 null。
     *
     * 面的距离恒为 0（PIP 命中即"就在里面"），点/线返回真实距离，
     * 供"多命中取最近"用。
     */
    private fun distanceToFeature(
        feature: MapFeature,
        latitude: Double,
        longitude: Double,
        snapToleranceMeters: Double
    ): Double? {
        return when (feature.type) {
            FeatureType.POLYGON -> {
                when {
                    feature.coordinates.size < 3 -> null
                    // r55d：先过 bbox。cun.kmz 那种 190 面 / 35.6 万顶点的图层，
                    // 不做预筛就是每次点击全量射线法（模拟器 3579ms，真机也迟滞）。
                    // contains 含边界，所以不会漏掉"点在 MBR 边上"的命中。
                    !FeatureBbox.contains(feature.bbox() ?: return null, latitude, longitude) -> null
                    JtsPointInPolygon.isInside(feature.coordinates, latitude, longitude) -> 0.0
                    else -> null
                }
            }

            FeatureType.POINT -> {
                val p = feature.coordinates.firstOrNull()
                when {
                    p == null -> null
                    !TapDistance.isFinite(p.latitude, p.longitude) -> null
                    else -> {
                        val d = TapDistance.pointToPointMeters(
                            latitude, longitude, p.latitude, p.longitude
                        )
                        // 边界口径唯一来源 [TapDistance.withinTolerance]（≤ 才算命中）
                        if (TapDistance.withinTolerance(d, snapToleranceMeters)) d else null
                    }
                }
            }

            FeatureType.LINE -> {
                when {
                    feature.coordinates.size < 2 -> null
                    else -> {
                        val d = TapDistance.pointToLineMeters(
                            latitude, longitude, feature.coordinates
                        )
                        if (TapDistance.withinTolerance(d, snapToleranceMeters)) d else null
                    }
                }
            }

            else -> null
        }
    }
}
