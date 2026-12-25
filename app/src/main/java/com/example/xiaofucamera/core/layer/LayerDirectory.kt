package com.example.xiaofucamera.core.layer

import java.io.File

/**
 * 项目目录路径契约（块2a-1，R3 拍板 / R4 补条 2）。
 *
 * 公共存储（外部可见）：
 * - `{publicRoot}/JonyMap/data/<图层>/` —— SHP 文件组 + sidecar（真相）
 * - `{publicRoot}/JonyMap/export/` —— 外部导出默认落点
 * 应用私有：
 * - `{cacheDir}/layers/` —— 2a-2 索引/R-tree/缩略图（2a-1 只给常量，不建库）
 * - `{filesDir}/logs/` —— 运行日志
 *
 * 纯 File 函数（无 Android 依赖，JVM 可测）；Android 侧 publicRoot 传
 * `Environment.getExternalStorageDirectory()`。
 */
object LayerDirectory {

    const val PROJECT_FOLDER = "JonyMap"
    const val DATA_FOLDER = "data"
    const val EXPORT_FOLDER = "export"
    /** 阶段 3 R1（Q-FD-09/Q-FD-14）：迁移归档根 `JonyMap/archive/shp/<层>_<时间戳>/`。 */
    const val ARCHIVE_FOLDER = "archive"
    const val ARCHIVE_SHP_FOLDER = "shp"
    const val CACHE_LAYERS_FOLDER = "layers"
    const val LOGS_FOLDER = "logs"

    /** 公共根数据段（`JonyMap/data`；[ShpDataRoot] 偏好态引用——契约单一来源）。 */
    const val PUBLIC_DATA_SEGMENT = "$PROJECT_FOLDER/$DATA_FOLDER"

    fun projectRoot(publicRoot: File): File = File(publicRoot, PROJECT_FOLDER)

    fun dataRoot(publicRoot: File): File = File(projectRoot(publicRoot), DATA_FOLDER)

    fun exportRoot(publicRoot: File): File = File(projectRoot(publicRoot), EXPORT_FOLDER)

    /** 归档根（公共根形态）：`{publicRoot}/JonyMap/archive/shp`。 */
    fun archiveShpRoot(publicRoot: File): File =
        File(File(projectRoot(publicRoot), ARCHIVE_FOLDER), ARCHIVE_SHP_FOLDER)

    fun cacheLayersRoot(cacheDir: File): File = File(cacheDir, CACHE_LAYERS_FOLDER)

    fun logsRoot(filesDir: File): File = File(filesDir, LOGS_FOLDER)

    /** 幂等建目录；失败（父路径是文件/无权限）返回 false，不抛。 */
    fun ensureDir(dir: File): Boolean = dir.isDirectory || dir.mkdirs()

    /** 幂等建基础目录：data / export / cacheDir/layers / filesDir/logs。 */
    fun ensureBaseDirs(publicRoot: File, cacheDir: File, filesDir: File): Boolean =
        ensureDir(dataRoot(publicRoot)) &&
            ensureDir(exportRoot(publicRoot)) &&
            ensureDir(cacheLayersRoot(cacheDir)) &&
            ensureDir(logsRoot(filesDir))
}
