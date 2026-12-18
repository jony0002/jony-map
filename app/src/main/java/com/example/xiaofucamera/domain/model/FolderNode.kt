package com.example.xiaofucamera.domain.model

/**
 * 文件夹树节点。
 * 还原自 jadx 反编译产物 FolderNode.java（componentN 顺序即字段顺序）。
 */
data class FolderNode(
    val id: String,
    val name: String,
    val parentId: String? = null,
    val level: Int = 0,
    val children: List<FolderNode> = emptyList()
)
