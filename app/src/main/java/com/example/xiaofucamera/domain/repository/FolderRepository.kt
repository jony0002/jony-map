package com.example.xiaofucamera.domain.repository

import com.example.xiaofucamera.domain.model.FolderNode
import kotlinx.coroutines.flow.StateFlow

/**
 * 文件夹仓储。
 */
interface FolderRepository {

    fun getFoldersFlow(): StateFlow<List<FolderNode>>

    suspend fun createFolder(name: String, parentPath: String): Boolean

    suspend fun createFolderWithSubfolders(name: String, parentPath: String, subfolders: List<String>): Boolean

    suspend fun deleteFolder(path: String): Boolean

    suspend fun renameFolder(path: String, newName: String): Boolean

    suspend fun syncFoldersFromFileSystem()

    fun getPhotoCount(path: String): Int
}
