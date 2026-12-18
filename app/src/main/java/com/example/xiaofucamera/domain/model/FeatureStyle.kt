package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * 地图要素样式（描边色/填充色/线宽/图标）。
 * 还原自 jadx 反编译产物 FeatureStyle.java（原类带 Companion.serializer()，故标注 @Serializable）。
 */
@Serializable
data class FeatureStyle(
    val strokeColor: Int = -43230,
    val strokeWidth: Float = 3.0f,
    val fillColor: Int = 1090475810,
    val iconUrl: String? = null
)
