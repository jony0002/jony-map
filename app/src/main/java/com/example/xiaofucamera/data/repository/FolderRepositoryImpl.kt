package com.example.xiaofucamera.data.repository

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.xiaofucamera.domain.model.FolderNode
import com.example.xiaofucamera.domain.repository.FolderRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import com.example.xiaofucamera.core.SpotPhotoDirectory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 文件夹偏好 DataStore。
 * 还原自 jadx 反编译产物 FolderRepositoryImplKt.folderDataStore（preferencesDataStore("folder_settings")）。
 */
private val Context.folderDataStore: DataStore<Preferences> by preferencesDataStore(name = "folder_settings")

/**
 * 文件夹仓储实现。
 *
 * 还原自 jadx 反编译产物 FolderRepositoryImpl.java：
 * - 文件夹树以 JSON 数组（List<FolderNodeData>）存放在 DataStore 的 "folders_json" 键中；
 * - 物理目录位于 DCIM/JONY外业相机 下，syncFoldersFromFileSystem() 负责把磁盘目录同步回 DataStore；
 * - getFoldersFlow() 原为 dataStore.data.map { ... }，因 domain 接口要求 StateFlow，
 *   此处按还原要求用 stateIn(scope, SharingStarted.Eagerly, 默认值) 转换。
 */
@Singleton
class FolderRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : FolderRepository {

    companion object {
        /** P2 HARD-1：唯一来源 [SpotPhotoDirectory.ROOT_FOLDER]。 */
        private const val ROOT_FOLDER = SpotPhotoDirectory.ROOT_FOLDER
        private val FOLDERS_KEY = stringPreferencesKey("folders_json")
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Json 配置：反编译产物中 Json { ... } 设置了两个布尔开关，
     * 还原推断为 ignoreUnknownKeys（兼容旧数据）与 encodeDefaults（保证 parentId/level 恒定写入）。
     */
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val foldersFlow: StateFlow<List<FolderNode>> = context.folderDataStore.data
        .map { preferences -> buildFolderTree(readFolderNodes(preferences)) }
        .stateIn(scope, SharingStarted.Eagerly, emptyList())

    override fun getFoldersFlow(): StateFlow<List<FolderNode>> = foldersFlow

    override suspend fun createFolder(name: String, parentPath: String): Boolean =
        withContext(Dispatchers.IO) {
            val parentId = parentPath.ifBlank { null }
            val newFolderId = UUID.randomUUID().toString()
            val parentDir = if (parentId == null) getXiaofuRootDir() else getFolderPath(parentId)
            val target = parentDir?.let { File(it, name) } ?: return@withContext false
            if (!target.exists() && !target.mkdirs()) return@withContext false

            context.folderDataStore.edit { preferences ->
                val nodes = readFolderNodes(preferences).toMutableList()
                val level = if (parentId == null) {
                    0
                } else {
                    (nodes.firstOrNull { it.id == parentId }?.level ?: -1) + 1
                }
                nodes.add(FolderNodeData(newFolderId, name, parentId, level))
                preferences[FOLDERS_KEY] = json.encodeToString(nodes.toList())
            }
            true
        }

    override suspend fun createFolderWithSubfolders(
        name: String,
        parentPath: String,
        subfolders: List<String>
    ): Boolean = withContext(Dispatchers.IO) {
        val parentId = parentPath.ifBlank { null }
        val newFolderId = UUID.randomUUID().toString()
        val parentDir = if (parentId == null) getXiaofuRootDir() else getFolderPath(parentId)
        val target = parentDir?.let { File(it, name) } ?: return@withContext false
        if (!target.exists() && !target.mkdirs()) return@withContext false
        subfolders.forEach { subfolder -> File(target, subfolder).mkdirs() }

        context.folderDataStore.edit { preferences ->
            val nodes = readFolderNodes(preferences).toMutableList()
            val level = if (parentId == null) {
                0
            } else {
                (nodes.firstOrNull { it.id == parentId }?.level ?: -1) + 1
            }
            nodes.add(FolderNodeData(newFolderId, name, parentId, level))
            subfolders.forEach { subfolder ->
                val childId = UUID.randomUUID().toString()
                nodes.add(FolderNodeData(childId, subfolder, newFolderId, level + 1))
            }
            preferences[FOLDERS_KEY] = json.encodeToString(nodes.toList())
        }
        true
    }

    override suspend fun deleteFolder(path: String): Boolean = withContext(Dispatchers.IO) {
        val folder = getFolderPath(path)
        if (folder != null && folder.exists()) {
            folder.deleteRecursively()
        }

        context.folderDataStore.edit { preferences ->
            val nodes = readFolderNodes(preferences)
            // 级联删除：以 path 为根，反复收集所有后代 id
            val removed = LinkedHashSet<String>()
            removed.add(path)
            var changed = true
            while (changed) {
                changed = false
                for (node in nodes) {
                    val parentId = node.parentId
                    if (parentId != null && removed.contains(parentId) && !removed.contains(node.id)) {
                        removed.add(node.id)
                        changed = true
                    }
                }
            }
            preferences[FOLDERS_KEY] = json.encodeToString(nodes.filter { !removed.contains(it.id) })
        }
        true
    }

    override suspend fun renameFolder(path: String, newName: String): Boolean =
        withContext(Dispatchers.IO) {
            val folder = getFolderPath(path)
            if (folder != null && folder.exists()) {
                folder.renameTo(File(folder.parentFile, newName))
            }

            context.folderDataStore.edit { preferences ->
                val nodes = readFolderNodes(preferences).map { node ->
                    if (node.id == path) node.copy(name = newName) else node
                }
                preferences[FOLDERS_KEY] = json.encodeToString(nodes.toList())
            }
            true
        }

    override suspend fun syncFoldersFromFileSystem() = withContext(Dispatchers.IO) {
        val root = getXiaofuRootDir() ?: return@withContext
        if (!root.exists()) {
            root.mkdirs()
        }

        val existing = readFolderNodes(context.folderDataStore.data.first())
        // 已存在的目录复用原来的 id，保证选中状态与照片不丢
        val idByPath = LinkedHashMap<String, String>()
        existing.forEach { node -> idByPath[buildFolderPath(node.id, existing)] = node.id }

        val scanned = mutableListOf<FolderNodeData>()
        scanDirectory(root, null, 0, scanned, "", idByPath)

        context.folderDataStore.edit { preferences ->
            preferences[FOLDERS_KEY] = json.encodeToString(scanned.toList())
        }
    }

    override fun getPhotoCount(path: String): Int {
        val folder = runCatching {
            runBlocking(Dispatchers.IO) { getFolderPath(path) }
        }.getOrNull()
        if (folder == null || !folder.exists() || !folder.isDirectory) return 0
        val files = folder.listFiles() ?: return 0
        var count = 0
        for (file in files) {
            if (file.isFile && file.extension.lowercase(Locale.ROOT) in IMAGE_EXTENSIONS) {
                count++
            }
        }
        return count
    }

    /**
     * 查询某文件夹 id 的直接子文件夹。
     * 还原自 jadx 反编译产物 FolderRepositoryImpl.getChildFolders（原产物为 public suspend fun）。
     */
    suspend fun getChildFolders(parentId: String): List<FolderNode> = withContext(Dispatchers.IO) {
        val nodes = readFolderNodes(context.folderDataStore.data.first())
        nodes.filter { it.parentId == parentId }
            .map { FolderNode(it.id, it.name, it.parentId, it.level) }
    }

    /**
     * 由文件夹 id 还原磁盘路径；根 id（或找不到时）返回 JONY外业相机 根目录。
     * 还原自 jadx 反编译产物 FolderRepositoryImpl.getFolderPath。
     */
    private suspend fun getFolderPath(folderId: String): File? = withContext(Dispatchers.IO) {
        val nodes = readFolderNodes(context.folderDataStore.data.first())
        val relativePath = buildFolderPath(folderId, nodes)
        val root = getXiaofuRootDir() ?: return@withContext null
        if (relativePath.isEmpty()) root else File(root, relativePath)
    }

    private fun readFolderNodes(preferences: Preferences): List<FolderNodeData> {
        val raw = preferences[FOLDERS_KEY] ?: "[]"
        return try {
            json.decodeFromString<List<FolderNodeData>>(raw)
        } catch (e: Exception) {
            emptyList()
        }
    }

    /** 递归拼接 id 对应的相对路径（a/b/c）。 */
    private fun buildFolderPath(id: String, nodes: List<FolderNodeData>): String {
        val node = nodes.firstOrNull { it.id == id } ?: return ""
        val parentId = node.parentId
        val parentPath = if (parentId != null) buildFolderPath(parentId, nodes) else ""
        return if (parentPath.isEmpty()) node.name else "$parentPath/${node.name}"
    }

    /**
     * 由扁平列表组装成树；parentId 为 null 的节点是根。
     * 还原自 jadx 反编译产物 FolderRepositoryImpl.buildFolderTree / buildFolderTree$buildNode。
     */
    fun buildFolderTree(nodes: List<FolderNodeData>): List<FolderNode> {
        if (nodes.isEmpty()) return emptyList()
        val childrenByParent = LinkedHashMap<String?, MutableList<FolderNodeData>>()
        for (node in nodes) {
            val bucket = childrenByParent[node.parentId]
            if (bucket == null) {
                childrenByParent[node.parentId] = mutableListOf(node)
            } else {
                bucket.add(node)
            }
        }
        val roots = childrenByParent[null] ?: emptyList()
        return roots.map { buildNode(childrenByParent, it) }
    }

    private fun buildNode(
        childrenByParent: Map<String?, List<FolderNodeData>>,
        node: FolderNodeData
    ): FolderNode {
        val children = childrenByParent[node.id] ?: emptyList()
        return FolderNode(
            id = node.id,
            name = node.name,
            parentId = node.parentId,
            level = node.level,
            children = children.map { buildNode(childrenByParent, it) }
        )
    }

    /** 深度优先扫描目录，跳过以 "." 开头的隐藏目录；同名目录复用已有 id。 */
    private fun scanDirectory(
        dir: File,
        parentId: String?,
        level: Int,
        out: MutableList<FolderNodeData>,
        currentPath: String,
        idByPath: Map<String, String>
    ) {
        val children = dir.listFiles()?.sortedBy { it.name } ?: return
        for (child in children) {
            if (!child.isDirectory) continue
            val name = child.name
            if (name.startsWith(".")) continue
            val path = if (currentPath.isEmpty()) name else "$currentPath/$name"
            val id = idByPath[path] ?: UUID.randomUUID().toString()
            out.add(FolderNodeData(id, name, parentId, level))
            scanDirectory(child, id, level + 1, out, path, idByPath)
        }
    }

    private fun getXiaofuRootDir(): File? {
        if (!canAccessStorage()) return null
        return File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
            ROOT_FOLDER
        )
    }

    private fun canAccessStorage(): Boolean {
        // v0.2.1 第 7 件：API 29 经 requestLegacyExternalStorage 走 File 管线，须 WRITE 运行时授权；
        // 30+ 平台忽略 legacy 标志，走 MANAGE_EXTERNAL_STORAGE 授权路径（引导页）
        if (Build.VERSION.SDK_INT >= 30) return true
        if (Build.VERSION.SDK_INT in 28..29 &&
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        ) {
            return true
        }
        return false
    }
}
