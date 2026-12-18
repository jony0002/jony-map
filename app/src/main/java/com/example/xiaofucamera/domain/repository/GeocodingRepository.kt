package com.example.xiaofucamera.domain.repository

import com.example.xiaofucamera.domain.model.AppSettings

/**
 * 逆地理编码仓储：把经纬度解析成人类可读地址。
 *
 * 支持高德（restapi.amap.com/v3/geocode/regeo）与天地图（api.tianditu.gov.cn/geocoder），
 * 具体走哪个由 [AppSettings.geocodeProvider] 决定；未配置任何 Key 时返回 null。
 */
interface GeocodingRepository {

    /**
     * 逆地理编码。失败/未配置/无网络统一返回 null，不抛异常，避免阻塞拍照。
     * 内部按 4 位小数（约 11 米）缓存，短时间内反复取同一位置不会重复请求。
     */
    suspend fun reverseGeocode(
        latitude: Double,
        longitude: Double,
        settings: AppSettings
    ): String?
}
