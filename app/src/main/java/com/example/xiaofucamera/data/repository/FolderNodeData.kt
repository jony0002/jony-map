package com.example.xiaofucamera.data.repository

import kotlinx.serialization.Serializable

/**
 * 文件夹树的持久化 DTO（DataStore 中以 JSON 数组保存）。
 *
 * 还原自 jadx 反编译产物 FolderNodeData.java：
 * - componentN 顺序即字段顺序：id / name / parentId / level
 * - 合成构造器显示 parentId 默认 null、level 默认 0
 * - 原类带 Companion.serializer()，故标注 @Serializable
 *
 * 与 domain 层的 FolderNode 的区别：本类只负责持久化，children 由 buildFolderTree() 运行时组装。
 */
@Serializable
data class FolderNodeData(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val level: Int = 0
)
