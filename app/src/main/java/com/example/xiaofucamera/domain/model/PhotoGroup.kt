package com.example.xiaofucamera.domain.model

/**
 * 相册分组（按日期或文件夹聚合）。
 * 还原自 jadx 反编译产物 PhotoGroup.java（componentN 顺序即字段顺序）。
 */
data class PhotoGroup(
    val title: String,
    val photos: List<Photo>
)
