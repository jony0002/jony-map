package com.example.xiaofucamera.core

/**
 * 归档路径 → 图层基名（v0.2.2 追加批次第 5 件：照片归档页「选择图层」）。
 *
 * 归档结构（写入侧唯一来源 CameraRepositoryImpl / ArchivePathResolver）：
 * `Documents/JonyMap/photos/{图层基名}/{图斑ID}/{文件名}`；
 * 无图斑 → `Documents/JonyMap/photos/直接拍照/{文件名}`。
 *
 * 从**路径**而不是照片索引推断图层，是为了覆盖未定位照片——
 * 照片标记层把无 GPS 的照片归入「未定位」组，不落图层组，
 * 但它们仍属于某个归档图层（列表里必须能看到）。
 */
object ArchiveLayerPath {

    /** 归档根相对路径：唯一来源 [SpotPhotoDirectory.ACTIVE_RELATIVE_ROOT]（单点开关）。 */
    val ROOT_MARKER: String get() = SpotPhotoDirectory.ACTIVE_RELATIVE_ROOT

    /** 直接拍照子目录名（与 ArchivePathResolver.DIRECT_CAPTURE_DIR 同值）。 */
    const val DIRECT_LAYER = "直接拍照"

    /** 取归档图层基名；不在归档根内 / 无子目录时返回 null。 */
    fun layerOf(path: String, rootMarker: String = SpotPhotoDirectory.ACTIVE_RELATIVE_ROOT): String? {
        val normalized = path.replace('\\', '/')
        val marker = "/$rootMarker/"
        val idx = normalized.indexOf(marker)
        if (idx < 0) return null
        val rest = normalized.substring(idx + marker.length)
        // 根目录直属文件（无子目录）不属于任何图层
        if (!rest.contains('/')) return null
        return rest.substringBefore('/').takeIf { it.isNotBlank() }
    }
}
