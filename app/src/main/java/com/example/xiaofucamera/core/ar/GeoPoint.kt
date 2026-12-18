package com.example.xiaofucamera.core.ar

/**
 * WGS84 地理点（AR 叠加专用轻量模型）。
 *
 * 为什么不直接用 [com.example.xiaofucamera.domain.model.GeoCoordinate]：
 * AR 投影走的是「密集顶点 + 每帧重算」路径，图斑环动辄上千点，而 GeoCoordinate 带
 * 可空高程与领域语义（用于归档/属性），两者关注点不同。这里保持最小字段，
 * 便于在纯 JVM 层单测，不牵动领域模型。
 *
 * @property lonDeg 经度（度，WGS84）
 * @property latDeg 纬度（度，WGS84）
 * @property altM 高程（米）。null = 该点无高程信息——[PinholeProjector] 会按构造时
 *   给定的地面高程兜底；图斑顶点请先经 [GroundPlane.lieOnGround] 落到地面平面。
 */
data class GeoPoint(
    val lonDeg: Double,
    val latDeg: Double,
    val altM: Double? = null
)
