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
    GEOJSON
}
