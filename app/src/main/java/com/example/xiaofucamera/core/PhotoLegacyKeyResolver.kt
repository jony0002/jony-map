package com.example.xiaofucamera.core

import java.io.File

/**
 * 照片旧键只读映射（阶段 2，P2-04）。
 *
 * 主库层照片键已切 JONYID：`DCIM/JonyMap/<层>/<JONYID>/`（P2-01 → `ArchivePathResolver`
 * 取 `spotId` 推导，零改动）。历史目录仍是旧业务值（F 号）：`DCIM/JonyMap/<层>/<F号>/`。
 * 用户拍板：**不迁移、不双写**——新照片只落 JONYID 目录，旧目录**只读**合并展示
 * （仅属性页照片栏；照片标记/相册不归并，仍按各自子目录出现）。
 *
 * 纯逻辑（File + 既有清洗），JVM 单测可测（T-P2-33~38）。
 * 只读纪律：本对象不创建/不移动/不删除任何目录或文件。
 */
object PhotoLegacyKeyResolver {

    /** 旧键目录名（业务值清洗后）；空值/清洗后为空 → null（无旧目录可映射）。 */
    fun legacyDirName(rawSpotId: String?): String? =
        rawSpotId?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { SpotIdSanitizer.sanitizeSpotId(it) }
            ?.takeIf { it.isNotBlank() }

    /**
     * 属性页照片栏要读的目录（只读）：[0]=新键目录（恒返回，可能不存在）；
     * [1]=旧键目录（仅当开启映射、rawSpotId 非空、清洗后 ≠ spotId、且目录确实存在）。
     *
     * @param allowLegacy 仅主库层（有 JONYID 键与新老两代目录）传 true；非主库层传 false
     *   （防把 KML/SHP 同名业务值目录误当旧键合并）。
     */
    fun readDirs(
        publicRoot: File,
        layerName: String,
        spotId: String,
        rawSpotId: String?,
        allowLegacy: Boolean = true,
    ): List<File> {
        val newDir = SpotPhotoDirectory.spotPhotoDir(publicRoot, "$layerName/$spotId")
        val out = ArrayList<File>(2)
        out += newDir
        if (!allowLegacy) return out
        val legacyKey = legacyDirName(rawSpotId) ?: return out
        if (legacyKey == spotId) return out
        val legacyDir = SpotPhotoDirectory.spotPhotoDir(publicRoot, "$layerName/$legacyKey")
        if (legacyDir.isDirectory) out += legacyDir
        return out
    }

    /**
     * 合并列举：新目录 + 旧目录（只读映射），按 lastModified 倒序；同名文件以新目录优先
     * （避免新旧两处存在同名照片时重复展示）。
     */
    fun listPhotos(
        publicRoot: File,
        layerName: String,
        spotId: String,
        rawSpotId: String?,
        allowLegacy: Boolean = true,
    ): List<SpotPhotoDirectory.SpotPhotoFile> {
        val dirs = readDirs(publicRoot, layerName, spotId, rawSpotId, allowLegacy)
        val seen = HashSet<String>()
        val out = ArrayList<SpotPhotoDirectory.SpotPhotoFile>()
        for (dir in dirs) {
            for (photo in SpotPhotoDirectory.listSpotPhotos(dir)) {
                if (seen.add(photo.name)) out += photo
            }
        }
        return out.sortedByDescending { it.lastModified }
    }
}
