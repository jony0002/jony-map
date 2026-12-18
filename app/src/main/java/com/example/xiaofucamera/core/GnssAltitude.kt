package com.example.xiaofucamera.core

import android.location.LocationManager

/**
 * 「一次定位里报的海拔能不能信」的唯一判据。
 *
 * ## 背景（2026-10-25 真机反馈：海拔总是 0 和 -1）
 *
 * 华为等机型在只有基站/Wi-Fi 定位时，NETWORK fix 也会 `hasAltitude()=true`，
 * 但值在 0 附近（±2 米内）抖动——基站三角定位**没有海拔观测量**，这个值是编的。
 * 原先只靠 [com.example.xiaofucamera.domain.altitude.AltitudeResolver] 的 0.5 米
 * 绝对值门槛，挡不住 0.8 / -1.2 这种伪海拔，于是水印出现「海拔 0.8 米」「海拔 -1.2 米」，
 * 成片 EXIF 也跟着写入假高程；而手机自带指南针（气压计 + 自家校准）显示真实海拔，
 * 两者对不上。
 *
 * ## 规则
 *
 * **只有 GPS_PROVIDER 的 fix 才取海拔**——卫星解算才有高度观测量。
 * NETWORK（基站/Wi-Fi）与 PASSIVE（转发来源不明）一律 null，交给 Resolver 走
 * 气压计兜底。经纬度不受影响：基站定位的经纬度仍可用，只是不冒充高程。
 *
 * 0.5 米噪声门槛**不在这里**（那是「值的质量」问题，本类解决的是「来源是否可信」），
 * 仍统一在 AltitudeResolver 内部，避免阈值散成两份。预览（`LocationRepositoryImpl.toGeoFix`）
 * 与成片（`CaptureMetadataProvider.collect`）走的是同一个函数。
 */
object GnssAltitude {

    /**
     * 从一次定位中提取可信海拔。
     *
     * @param provider `Location.getProvider()`（"gps" / "network" / "passive" / "fused"）
     * @param hasAltitudeMeters `Location.hasAltitude()`
     * @param altitudeMeters `Location.altitude`
     * @return 可信海拔；null = 本次定位不提供可信高度（调用方交给 Resolver 兜底）。
     */
    fun extract(
        provider: String?,
        hasAltitudeMeters: Boolean,
        altitudeMeters: Double
    ): Double? {
        if (provider != LocationManager.GPS_PROVIDER) return null
        if (!hasAltitudeMeters) return null
        return altitudeMeters
    }
}
