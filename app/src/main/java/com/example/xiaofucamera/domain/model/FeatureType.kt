package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * 地图要素几何类型。
 * 还原自 jadx 反编译产物 FeatureType.java（原类带 $cachedSerializer，故标注 @Serializable）。
 */
@Serializable
enum class FeatureType {
    POINT,
    LINE,
    POLYGON
}
