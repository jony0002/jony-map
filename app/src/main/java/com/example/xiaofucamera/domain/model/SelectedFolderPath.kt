package com.example.xiaofucamera.domain.model

/**
 * 当前选中的文件夹路径（由若干级 FolderNode 组成）。
 * 还原自 jadx 反编译产物 SelectedFolderPath.java；getFullPath() 原为 joinToString("/", transform = { it.name })。
 */
data class SelectedFolderPath(
    val folders: List<FolderNode> = emptyList()
) {
    /** 当前所处层级，即已选中的文件夹数量。 */
    val currentLevel: Int
        get() = folders.size

    /** 以 "/" 拼接各级文件夹名得到的完整路径；空列表时返回空串。 */
    val fullPath: String
        get() = if (folders.isEmpty()) "" else folders.joinToString("/") { it.name }
}
