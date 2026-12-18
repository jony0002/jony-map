package com.example.xiaofucamera.data.repository

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.example.xiaofucamera.core.SpotPhotoDirectory
import com.example.xiaofucamera.domain.model.Photo
import com.example.xiaofucamera.domain.model.PhotoGroup
import com.example.xiaofucamera.domain.model.PhotoSortOrder
import com.example.xiaofucamera.domain.repository.GalleryRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 相册仓储实现。
 *
 * 还原自 jadx 反编译产物 GalleryRepositoryImpl.java：
 * - API 29+ 走 MediaStore 查询（relative_path LIKE 'Documents/JonyMap/photos/%'，单源 SpotPhotoDirectory），
 *   API 28- 走 Documents/JonyMap/photos 目录递归扫描；
 * - 所有阻塞 IO 均包在 withContext(Dispatchers.IO) 中；
 * - 排序 / 分组 / 搜索为原产物中的公开辅助方法，一并保留。
 */
@Singleton
class GalleryRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : GalleryRepository {

    companion object {
        /** 归档根名唯一来源：[SpotPhotoDirectory.ROOT_FOLDER]（质检 P2 HARD-1：全库一处定义）。 */
        private const val ROOT_FOLDER = SpotPhotoDirectory.ROOT_FOLDER

        /** MediaStore 查询前缀：单源 [SpotPhotoDirectory.mediaRelativePathPrefix]。 */
        private val ROOT_RELATIVE_PATH: String
            get() = SpotPhotoDirectory.mediaRelativePathPrefix()
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
    }

    override suspend fun loadAllPhotos(): List<Photo> = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= 29) loadMediaStorePhotos() else loadLegacyPhotos()
    }

    override suspend fun getLatestPhoto(): Photo? =
        loadAllPhotos().maxByOrNull { it.timestamp }

    /**
     * 删除照片（**只删照片本身**）。
     *
     * v0.2.3 批复（hwbk 方案 B）：不再连带删除同名的 `.{原文件名}.hwbk`。
     *
     * 那个 `.hwbk` 是**华为图库「最近删除」里的这份照片本体**：用户删照片时，系统把文件
     * 改名成点开头的 `.原名.hwbk` 藏起来（r36 真机实证：删完立刻生成、内容带完整水印）。
     * 它是这张已删照片的**最后恢复机会**。旧实现删照片时顺手清掉它（还延迟 2 秒补一刀），
     * 等于「刚放进回收站就立刻清空回收站」。
     *
     * 现在的口径：
     * - 删除照片 → 只删照片；
     * - 清理备份 → 设置页「最近删除备份清理」显式入口，列清单 + 时间戳，用户勾选才删
     *   （见 [com.example.xiaofucamera.data.repository.HwbkBackupStore]）。
     */
    override suspend fun deletePhoto(photo: Photo): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            if (photo.uri.scheme == "content") {
                context.contentResolver.delete(photo.uri, null, null) > 0
            } else {
                File(photo.path).delete()
            }
        }.getOrDefault(false)
    }

    override suspend fun deletePhotos(photos: List<Photo>): Boolean {
        if (photos.isEmpty()) return true
        for (photo in photos) {
            if (!deletePhoto(photo)) return false
        }
        return true
    }

    override suspend fun renamePhoto(photo: Photo, newName: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val extension = photo.name.substringAfterLast('.', "jpg")
                var targetName = newName
                if (!targetName.endsWith(".$extension", ignoreCase = true)) {
                    targetName = "$targetName.$extension"
                }
                if (photo.uri.scheme == "content") {
                    val values = ContentValues().apply {
                        put("_display_name", targetName)
                    }
                    context.contentResolver.update(photo.uri, values, null, null) > 0
                } else {
                    val file = File(photo.path)
                    file.renameTo(File(file.parentFile, targetName))
                }
            }.getOrDefault(false)
        }

    /**
     * 在已加载的照片中按名称 / 文件夹名搜索。
     * 还原自 jadx 反编译产物 GalleryRepositoryImpl.searchPhotos。
     */
    suspend fun searchPhotos(query: String, allPhotos: List<Photo>): List<Photo> =
        withContext(Dispatchers.IO) {
            if (query.isBlank()) return@withContext allPhotos
            val keyword = query.lowercase(Locale.ROOT)
            allPhotos.filter { photo ->
                val nameMatch = photo.name.lowercase(Locale.ROOT).contains(keyword)
                val folderMatch = folderName(photo).lowercase(Locale.ROOT).contains(keyword)
                nameMatch || folderMatch
            }
        }

    /** 按排序方式排序。还原自 jadx 反编译产物 GalleryRepositoryImpl.sortPhotos。 */
    fun sortPhotos(photos: List<Photo>, sortOrder: PhotoSortOrder): List<Photo> = when (sortOrder) {
        PhotoSortOrder.DATE_DESC -> photos.sortedByDescending { it.timestamp }
        PhotoSortOrder.DATE_ASC -> photos.sortedBy { it.timestamp }
        PhotoSortOrder.NAME_ASC -> photos.sortedBy { it.name }
        PhotoSortOrder.NAME_DESC -> photos.sortedByDescending { it.name }
        PhotoSortOrder.SIZE_DESC -> photos.sortedByDescending { it.size }
        PhotoSortOrder.SIZE_ASC -> photos.sortedBy { it.size }
    }

    /** 按日期分组（yyyy年MM月dd日）。还原自 jadx 反编译产物 GalleryRepositoryImpl.groupPhotosByDate。 */
    fun groupPhotosByDate(photos: List<Photo>): List<PhotoGroup> {
        val formatter = SimpleDateFormat("yyyy年MM月dd日", Locale.CHINA)
        val groups = LinkedHashMap<String, MutableList<Photo>>()
        photos.sortedByDescending { it.timestamp }.forEach { photo ->
            val title = formatter.format(Date(photo.timestamp))
            val bucket = groups[title]
            if (bucket == null) {
                groups[title] = mutableListOf(photo)
            } else {
                bucket.add(photo)
            }
        }
        return groups.map { (title, list) -> PhotoGroup(title, list) }
    }

    /** 按文件夹分组。还原自 jadx 反编译产物 GalleryRepositoryImpl.groupPhotosByFolder。 */
    fun groupPhotosByFolder(photos: List<Photo>): List<PhotoGroup> {
        val groups = LinkedHashMap<String, MutableList<Photo>>()
        photos.forEach { photo ->
            val title = folderName(photo)
            val bucket = groups[title]
            if (bucket == null) {
                groups[title] = mutableListOf(photo)
            } else {
                bucket.add(photo)
            }
        }
        return groups.map { (title, list) ->
            PhotoGroup(title, list.sortedByDescending { it.timestamp })
        }.sortedBy { it.title }
    }

    /** 照片所属文件夹名；根目录统一显示为 "JONY外业相机"。 */
    private fun folderName(photo: Photo): String {
        val parent = File(photo.path).parentFile ?: return ROOT_FOLDER
        val name = parent.name ?: return ROOT_FOLDER
        if (name == ROOT_FOLDER) return ROOT_FOLDER
        return name
    }

    /** API 29+：通过 MediaStore 查询 Documents/JonyMap/photos 下的全部图片（前缀单源）。 */
    private fun loadMediaStorePhotos(): List<Photo> {
        val photos = mutableListOf<Photo>()
        val cursor: Cursor? = context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            arrayOf("_id", "_display_name", "_data", "datetaken", "date_modified", "_size", "relative_path"),
            "relative_path LIKE ?",
            arrayOf("$ROOT_RELATIVE_PATH%"),
            "datetaken DESC, date_modified DESC"
        )
        if (cursor == null) return photos
        try {
            val idIndex = cursor.getColumnIndexOrThrow("_id")
            val nameIndex = cursor.getColumnIndexOrThrow("_display_name")
            val dataIndex = cursor.getColumnIndex("_data")
            val dateTakenIndex = cursor.getColumnIndexOrThrow("datetaken")
            val dateModifiedIndex = cursor.getColumnIndexOrThrow("date_modified")
            val sizeIndex = cursor.getColumnIndexOrThrow("_size")
            val relativePathIndex = cursor.getColumnIndexOrThrow("relative_path")
            while (cursor.moveToNext()) {
                val uri = Uri.withAppendedPath(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    cursor.getLong(idIndex).toString()
                )
                val name = cursor.getString(nameIndex) ?: continue
                var path = cursor.getString(dataIndex)
                if (path == null) {
                    path = (cursor.getString(relativePathIndex) ?: ROOT_RELATIVE_PATH) + name
                }
                val taken = cursor.getLong(dateTakenIndex)
                val timestamp = if (taken > 0) taken else cursor.getLong(dateModifiedIndex) * 1000L
                photos.add(Photo(uri, name, path, timestamp, cursor.getLong(sizeIndex)))
            }
        } finally {
            cursor.close()
        }
        return photos
    }

    /** API 28-：递归扫描 Documents/JonyMap/photos 目录（单源 SpotPhotoDirectory）。 */
    private fun loadLegacyPhotos(): List<Photo> {
        val root = SpotPhotoDirectory.photoRoot(Environment.getExternalStorageDirectory())
        if (!root.isDirectory) return emptyList()
        val photos = mutableListOf<Photo>()
        scanLegacyPhotos(root, photos)
        return photos.sortedByDescending { it.timestamp }
    }

    private fun scanLegacyPhotos(dir: File, out: MutableList<Photo>) {
        val children = dir.listFiles() ?: return
        for (file in children) {
            if (file.isDirectory) {
                if (!file.name.startsWith(".")) scanLegacyPhotos(file, out)
            }
            if (file.isFile && file.extension.lowercase(Locale.ROOT) in IMAGE_EXTENSIONS) {
                out.add(
                    Photo(
                        uri = Uri.fromFile(file),
                        name = file.name,
                        path = file.absolutePath,
                        timestamp = file.lastModified(),
                        size = file.length()
                    )
                )
            }
        }
    }
}
