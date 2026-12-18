package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * 自动子文件夹设置。
 * 还原自 jadx 反编译产物 AutoSubfolderSettings.java（原类带 Companion.serializer()，故标注 @Serializable）。
 */
@Serializable
data class AutoSubfolderSettings(
    val enabled: Boolean = false,
    val triggerLevel: Int = 1,
    val subfolderNames: List<String> = emptyList()
)
