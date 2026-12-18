package com.example.xiaofucamera.core

import java.io.File

/**
 * 图斑照片目录推导与直读（v0.2.1 第 8 件）。
 *
 * 写入侧（CameraRepositoryImpl）的真实归档结构（2026-11-20 磁盘实测）：
 * ```
 * DCIM/JonyMap/{layerBase}/{spotId}/{spotId}_{yyyyMMdd_HHmmss_SSS}.jpg
 * ```
 * 无日期子层。本对象是消费端的单一来源：属性页照片栏按同一推导规则
 * **纯读目录**（File.listFiles），不再依赖 MediaStore/全局照片列表前缀过滤——
 * 旧实现拿绝对路径（/storage/emulated/0/DCIM/...）去前缀匹配相对路径
 * （t1500/916），永远匹配不上，即「浏览照片(0)」与磁盘不符的根因。
 */
object SpotPhotoDirectory {

    /** 应用照片根目录名（与 CameraRepositoryImpl.ROOT_FOLDER 同值；core 层保持无 android 依赖，字面量复制）。 */
    const val ROOT_FOLDER = "JonyMap"

    /** 参与浏览的图片扩展名（批复：过滤 jpg/png；jpeg 为兼容别名）。 */
    val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png")

    /** 目录里的一张照片文件（lastModified 即排序与展示时间戳）。 */
    data class SpotPhotoFile(
        val file: File,
        val name: String,
        val lastModified: Long,
        val size: Long,
    )

    /**
     * 推导图斑照片目录：`{dcimRoot}/JonyMap/{清洗后的归档相对路径}`。
     *
     * [archiveFolderPath] 是「{layerBase}/{spotId}」形态的归档相对路径
     * （与拍照写入同源：选图斑时 ensureFolderNode 选中的 FolderNode 链）。
     * 段清洗复用 [SpotIdSanitizer.sanitizeSegment]（与写入侧同一契约规则），
     * 空段与相对段（. / ..）过滤——与 CameraRepositoryImpl.sanitizeFolderPath 同规则。
     */
    fun spotPhotoDir(dcimRoot: File, archiveFolderPath: String): File {
        val segments = archiveFolderPath.replace('\\', '/')
            .split('/')
            .filter { it.isNotBlank() && it != "." && it != ".." }
            .map { SpotIdSanitizer.sanitizeSegment(it) }
            .filter { it.isNotBlank() }
        var dir = File(dcimRoot, ROOT_FOLDER)
        for (segment in segments) dir = File(dir, segment)
        return dir
    }

    /**
     * 直读目录下的照片文件，按 lastModified 倒序（最新在前）。
     * 目录不存在/不可读/为空 → 空列表（空态由 UI 层呈现，不崩不静默）。
     * 只列常规文件，不递归子目录。
     */
    fun listSpotPhotos(dir: File): List<SpotPhotoFile> {
        if (!dir.isDirectory) return emptyList()
        return (dir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.extension.lowercase() in IMAGE_EXTENSIONS }
            .map { SpotPhotoFile(it, it.name, it.lastModified(), it.length()) }
            .sortedByDescending { it.lastModified }
    }
}
