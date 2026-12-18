package com.example.xiaofucamera.data.photomark

import android.content.Context
import android.os.Environment
import com.example.xiaofucamera.core.SpotPhotoDirectory
import com.example.xiaofucamera.domain.model.PhotoMarkGroup
import com.example.xiaofucamera.domain.model.PhotoMarkItem
import com.example.xiaofucamera.domain.repository.ExifRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 照片标记层仓储（v0.2.1 第 12 件）：磁盘扫描 → EXIF 增量读取 → 索引缓存 → 分组。
 *
 * 增量语义（批复 12-2）：重扫只在「新文件或 lastModified/size 变化」时读 EXIF，
 * 其余取 DataStore 缓存；照片删除随「磁盘消失」自动从索引剔除。
 * 单飞（Mutex）：并发触发合并为一次扫描，结果共享。
 */
@Singleton
class PhotoMarkRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val exifRepository: ExifRepository,
    private val indexStore: PhotoMarkIndexStore,
) {

    /** 扫描互斥：并发 refresh 合并为一次（首次全量，后续增量）。 */
    private val scanMutex = Mutex()

    /**
     * 归档根：`DCIM/{SpotPhotoDirectory.ROOT_FOLDER}`（P2 起全库单一来源）。
     * 每次[refresh]现取——测试与未来可配置目录不留死路径。
     */
    fun archiveRoot(): File = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
        SpotPhotoDirectory.ROOT_FOLDER
    )

    /**
     * 增量重扫并返回分组结果（EXIF 只读新文件/变更文件——「全量重扫」仅指
     * 磁盘目录整棵列举，与 r28 口径一致：任何一次打开面板/展开组/拍照落盘
     * 都重扫全部图层目录，**不做结果缓存**）。
     * 返回 null = 根目录不可读，调用方沿用上次结果。
     */
    suspend fun refresh(): List<PhotoMarkGroup>? = withContext(Dispatchers.IO) {
        scanMutex.withLock {
            val root = archiveRoot()
            if (!root.isDirectory) return@withLock null
            val diskFiles = PhotoMarkScanner.collectImageFiles(root)
            val cached = indexStore.load()
            val merged = PhotoMarkIndexStore.merge(diskFiles, cached)
            // 只对新文件/变更文件读 EXIF（GPS 经纬度 + 方位角），失败按无定位处理
            val fresh = ArrayList<PhotoMarkIndexStore.CachedEntry>(merged.needExifRead.size)
            for (file in merged.needExifRead) {
                val exif = runCatching { exifRepository.readExif(file.absolutePath) }.getOrNull()
                fresh.add(
                    PhotoMarkIndexStore.toEntry(
                        file,
                        latitude = exif?.latitude?.takeIf { it != 0.0 },
                        longitude = exif?.longitude?.takeIf { it != 0.0 },
                        azimuth = exif?.directionDegrees,
                    )
                )
            }
            val all = merged.carriedOver + fresh
            // ARCH-6（第二轮质检）：索引**只在真的变过时才写盘**。
            // 旧实现每次 refresh 都全量重写 DataStore 里的 JSON；r28 口径是「打开面板 /
            // 展开组 / 拍照落盘都重扫」，一天几十次 × 数千张照片 ≈ 反复重写数百 KB。
            // 需要写的两种情形：
            // 1. 有新文件/变更文件（needExifRead 非空）→ fresh 要落盘；
            // 2. 磁盘删了照片（缓存条目比存活多）→ 幽灵条目要落盘剔除。
            val indexDirty = merged.needExifRead.isNotEmpty() ||
                cached.size != merged.carriedOver.size
            if (indexDirty) indexStore.save(all)
            val items = all.map { PhotoMarkIndexStore.toItem(it) }
            val fileByPath = diskFiles.associateBy { it.absolutePath }
            val pairs = items.map { item ->
                (fileByPath[item.path] ?: File(item.path)) to item
            }
            PhotoMarkScanner.buildGroups(pairs, root)
        }
    }
}
