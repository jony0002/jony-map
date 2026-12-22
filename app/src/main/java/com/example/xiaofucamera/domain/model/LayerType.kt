package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * 地图图层类型。
 * 还原自 jadx 反编译产物 LayerType.java（原类带 $cachedSerializer，故标注 @Serializable）。
 * SPOT_PACK 为图斑任务包（.spotpack，契约 docs/spotpack_contract_v1.md）新增值：
 * 只追加不重排，已有持久化数据的序号不受影响。
 */
@Serializable
enum class LayerType {
    KML,
    KMZ,
    SHP,
    PHOTO,
    SPOT_PACK,

    /** 3D GeoJSON（D2.5 第二包）：顶点可带 z，AR 走顶点高程而非地面平面。 */
    GEOJSON,

    /**
     * 主库图层（1.1.0 主库阶段 1，拍板 §2.26）：数据在 `<工程>/<工程名>.db`，
     * 渲染走 features（视口查询拉取，同 KML 链）；不建 cacheDir 派生缓存（库内索引即索引）。
     * 尾部追加（同 SPOT_PACK 纪律：已有持久化数据的序号不受影响）。
     */
    MAIN_DB
}
