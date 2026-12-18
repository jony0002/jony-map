package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * 地理坐标（纬度/经度/海拔）。
 * 还原自 jadx 反编译产物 GeoCoordinate.java（原类带 $$serializer，故标注 @Serializable）。
 *
 * 落盘形状**不是**自动生成的"三行对象"：见 [GeoCoordinateSerializer]（r55d）。
 * 数组式 `[lat, lon]` / `[lat, lon, alt]` 是同一份数据的紧凑写法，
 * 反序列化仍兼容旧的对象式配置。
 */
@Serializable(with = GeoCoordinateSerializer::class)
data class GeoCoordinate(
    val latitude: Double,
    val longitude: Double,
    val altitude: Double? = null
)
