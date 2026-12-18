package com.example.xiaofucamera.domain.usecase

import com.example.xiaofucamera.domain.model.FolderNode
import com.example.xiaofucamera.domain.repository.FolderRepository
import kotlinx.coroutines.flow.StateFlow
import javax.inject.Inject

/**
 * 文件夹管理（查询 / 新建 / 删除 / 重命名）。
 */
class ManageFolderUseCase @Inject constructor(
    private val folderRepository: FolderRepository
) {
    fun getFoldersFlow(): StateFlow<List<FolderNode>> = folderRepository.getFoldersFlow()

    suspend fun createFolder(name: String, parentPath: String): Boolean =
        folderRepository.createFolder(name, parentPath)

    suspend fun createFolderWithSubfolders(
        name: String,
        parentPath: String,
        subfolders: List<String>
    ): Boolean = folderRepository.createFolderWithSubfolders(name, parentPath, subfolders)

    suspend fun deleteFolder(path: String): Boolean = folderRepository.deleteFolder(path)

    suspend fun renameFolder(path: String, newName: String): Boolean =
        folderRepository.renameFolder(path, newName)

    /**
     * 把磁盘目录全量同步回文件夹树（同路径复用 id）。
     * 用于打开抽屉时清理「外部删除」留下的幽灵节点（磁盘上已不存在、DataStore 里还在）。
     */
    suspend fun syncFoldersFromFileSystem() = folderRepository.syncFoldersFromFileSystem()

    fun getPhotoCount(path: String): Int = folderRepository.getPhotoCount(path)
}
