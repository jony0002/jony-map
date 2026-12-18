package com.example.xiaofucamera.core

import java.io.File

/**
 * 图斑照片目录推导与直读（v0.2.1 第 8 件；块2a-1 R3 拍板 5 / R4 补条 3 改项目路径）。
 *
 * 写入侧归档结构（单一来源）：
 * ```
 * {公共存储根}/Documents/JonyMap/photos/{layerBase}/{spotId}/{spotId}_{yyyyMMdd_HHmmss_SSS}.jpg
 * ```
 * 无日期子层。API 29+ 经 MediaStore `Images` 插入（`RELATIVE_PATH` = 同形相对路径），
 * API 28- 走 `File` 管线；读取侧属性页按同一推导规则**纯读目录**（File.listFiles）。
 *
 * ## 回退纪律（R3 拍板 5）
 * 真机（含 Android 10）验证相册可见；若不可见或 MediaStore 插入失败 → 仅切换
 * [ACTIVE_RELATIVE_ROOT] 为 [FALLBACK_RELATIVE_ROOT]（`DCIM/JonyMap`），回报用户拍板，
 * ⛔ 不静默改、不双写两处。所有派生路径/查询都从 [ACTIVE_RELATIVE_ROOT] 派生（单点）。
 */
object SpotPhotoDirectory {

    /** 项目路径归档根（相对公共存储根）。 */
    const val RELATIVE_ROOT = "Documents/JonyMap/photos"

    /** 回退归档根（仅当真机验证相册不可见时切换，见类注释）。 */
    const val FALLBACK_RELATIVE_ROOT = "DCIM/JonyMap"

    /**
     * 当前生效的归档根（相对公共存储根）。
     * **单点开关**：回退时只把这一行改成 [FALLBACK_RELATIVE_ROOT]（并回报用户）。
     */
    const val ACTIVE_RELATIVE_ROOT = RELATIVE_ROOT

    /** 展示用根名（UI 兜底标题；路径前缀用 [ACTIVE_RELATIVE_ROOT]）。 */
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

    /** 归档根相对路径段（例如 `["Documents","JonyMap","photos"]`）。 */
    fun activeSegments(): List<String> =
        ACTIVE_RELATIVE_ROOT.split('/').filter { it.isNotBlank() }

    /** 归档根绝对目录：`{publicRoot}/Documents/JonyMap/photos`（回退时随单点开关变化）。 */
    fun photoRoot(publicRoot: File): File = File(publicRoot, ACTIVE_RELATIVE_ROOT)

    /** MediaStore `relative_path` 前缀（含尾斜杠）：`Documents/JonyMap/photos/`。 */
    fun mediaRelativePathPrefix(): String = ACTIVE_RELATIVE_ROOT.trim('/') + "/"

    /**
     * MediaStore `relative_path`：前缀 + 清洗后的归档子目录（`{layerBase}/{spotId}/`）。
     * 与 [spotPhotoDir] 同源（同一套段清洗），保证写入路径与查询条件一致。
     */
    fun mediaRelativePath(archiveFolderPath: String): String {
        val prefix = mediaRelativePathPrefix()
        val clean = sanitizeSegments(archiveFolderPath)
        return if (clean.isEmpty()) prefix else prefix + clean.joinToString("/") + "/"
    }

    private fun sanitizeSegments(archiveFolderPath: String): List<String> =
        archiveFolderPath.replace('\\', '/')
            .split('/')
            .filter { it.isNotBlank() && it != "." && it != ".." }
            .map { SpotIdSanitizer.sanitizeSegment(it) }
            .filter { it.isNotBlank() }

    /**
     * 推导图斑照片目录：`{publicRoot}/{ACTIVE_RELATIVE_ROOT}/{清洗后的归档相对路径}`。
     *
     * [archiveFolderPath] 是「{layerBase}/{spotId}」形态的归档相对路径
     * （与拍照写入同源：选图斑时 ensureFolderNode 选中的 FolderNode 链）。
     * 段清洗复用 [SpotIdSanitizer.sanitizeSegment]（与写入侧同一契约规则），
     * 空段与相对段（. / ..）过滤——与 CameraRepositoryImpl.sanitizeFolderPath 同规则。
     */
    fun spotPhotoDir(publicRoot: File, archiveFolderPath: String): File {
        var dir = photoRoot(publicRoot)
        for (segment in sanitizeSegments(archiveFolderPath)) dir = File(dir, segment)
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
