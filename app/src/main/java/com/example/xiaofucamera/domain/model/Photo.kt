package com.example.xiaofucamera.domain.model

import android.net.Uri

/**
 * 相册中的一张照片。
 * 还原自 jadx 反编译产物 Photo.java（componentN 顺序即字段顺序）。
 */
data class Photo(
    val uri: Uri,
    val name: String,
    val path: String,
    val timestamp: Long,
    val size: Long
)
