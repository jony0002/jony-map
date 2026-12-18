package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * 水印字体样式。
 * 还原自 jadx 反编译产物 WatermarkFontStyle.java（原类带 $cachedSerializer，故标注 @Serializable）。
 */
@Serializable
enum class WatermarkFontStyle(val displayName: String) {
    NORMAL("常规"),
    BOLD("粗体"),
    ITALIC("斜体"),
    BOLD_ITALIC("粗斜体"),
    MONOSPACE("等宽"),
    SERIF("衬线"),
    HANDWRITING("手写")
}
