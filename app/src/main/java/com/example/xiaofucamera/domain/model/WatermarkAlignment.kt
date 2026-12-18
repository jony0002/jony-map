package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * 水印对齐方式。
 * 还原自 jadx 反编译产物 WatermarkAlignment.java（原类带 $cachedSerializer，故标注 @Serializable）。
 */
@Serializable
enum class WatermarkAlignment(val displayName: String) {
    LEFT("左对齐"),
    CENTER("居中"),
    RIGHT("右对齐")
}
