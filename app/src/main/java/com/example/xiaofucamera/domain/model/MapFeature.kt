package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import java.util.UUID

/**
 * 地图要素。
 * 还原自 jadx 反编译产物 MapFeature.java（原类带 $$serializer，故标注 @Serializable）。
 * id 未显式传入时默认使用随机 UUID（与原产物一致）。
 */
@Serializable
data class MapFeature(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String? = null,
    val type: FeatureType,
    val coordinates: List<GeoCoordinate>,
    val style: FeatureStyle? = null,
    val extendedData: Map<String, String> = emptyMap(),
    /**
     * 主库系统唯一键（阶段 2，P2-01）。仅 `LayerType.MAIN_DB` 层从库加载时填充；
     * 其余层恒 null。身份判定统一走 `core/MapSpotKey`（`JONY<jonyid>`）。
     *
     * `@Transient`：**绝不落盘**（`KML/KMZ` 的 `map_layers.json` 逐位不变，列式 v2 编码
     * 不含该键）；`copy()` 保留（列式化 `feature.copy(extendedData=…)` 不丢身份）。
     */
    @Transient
    val jonyid: Long? = null,
) {
    /**
     * 标注锚点的**地理坐标缓存**（r54d）。
     *
     * 面/线的内点要靠"bbox 中心 → 顶点均值 → 扫描线"三级兜底算，含环遍历与
     * 点在多边形内判定；原实现放在每帧绘制里，缩放/拖动时每秒重算几十次，
     * 且一旦几何或兜底路径有任何抖动，标注就会相对图斑漂移。
     *
     * 这里把它降为"每要素一次"：首次取用时算好写回，之后绘制端只做一次投影。
     * 锚点是几何的纯函数，几何不变则结果恒定——缓存不引入陈旧风险；
     * `copy()` 出来的新要素缓存为空，会按新几何重算，同样安全。
     *
     * `@Transient`：**绝不落盘**（`map_layers.json` 逐位不变），否则配置文件会被
     * 派生数据污染，旧版本读到多出来的键也会多一份兼容负担。
     */
    @Transient
    var labelAnchor: GeoCoordinate? = null

    /**
     * 包围盒缓存（r55d，点选预筛用）：`[minLon, minLat, maxLon, maxLat]`。
     *
     * 现场 `cun.kmz` 一次点选要遍历 35.6 万个顶点（模拟器实测 3579ms）；
     * 有这份缓存后，每个面先用 4 次比较排除，只有可能命中的面才进射线法。
     *
     * 与 [labelAnchor] 同一纪律：**`@Transient` 绝不落盘**，`copy()` 后自动重算，
     * 几何不变则结果恒定，因此不存在陈旧风险。
     */
    @Transient
    private var bboxCache: DoubleArray? = null

    @Transient
    private var bboxReady: Boolean = false

    /** 取（并按需计算）包围盒；空几何返回 null。 */
    fun bbox(): DoubleArray? {
        if (!bboxReady) {
            bboxCache = com.example.xiaofucamera.core.geom.FeatureBbox.of(coordinates)
            bboxReady = true
        }
        return bboxCache
    }
}
