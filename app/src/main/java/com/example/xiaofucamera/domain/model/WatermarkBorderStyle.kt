package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * 水印边框样式。
 * 还原自 jadx 反编译产物 WatermarkBorderStyle.java（原类带 $cachedSerializer，故标注 @Serializable）。
 */
@Serializable
enum class WatermarkBorderStyle(val displayName: String) {
    NONE("无边框"),
    SOLID("实线"),
    DASHED("虚线"),
    ROUNDED("圆角"),
    DOUBLE("双线")
}
