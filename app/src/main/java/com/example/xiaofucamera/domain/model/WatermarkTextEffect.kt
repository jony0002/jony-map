package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * 水印文字特效。
 * 还原自 jadx 反编译产物 WatermarkTextEffect.java（原类带 $cachedSerializer，故标注 @Serializable）。
 */
@Serializable
enum class WatermarkTextEffect(val displayName: String) {
    NONE("无"),
    SHADOW("阴影"),
    OUTLINE("描边"),
    EMBOSS("浮雕"),
    GLOW("发光")
}
