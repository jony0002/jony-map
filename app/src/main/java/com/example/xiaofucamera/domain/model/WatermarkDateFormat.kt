package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * 水印日期格式。
 * 还原自 jadx 反编译产物 WatermarkDateFormat.java（原类带 $cachedSerializer，故标注 @Serializable）。
 */
@Serializable
enum class WatermarkDateFormat(val displayName: String, val pattern: String) {
    FULL("完整格式", "yyyy-MM-dd HH:mm:ss"),
    DATE_ONLY("仅日期", "yyyy-MM-dd"),
    TIME_ONLY("仅时间", "HH:mm:ss"),
    CHINESE("中文格式", "yyyy年MM月dd日 HH:mm"),
    COMPACT("紧凑格式", "yy/MM/dd HH:mm"),
    FRIENDLY("友好格式", "MM月dd日 HH:mm")
}
