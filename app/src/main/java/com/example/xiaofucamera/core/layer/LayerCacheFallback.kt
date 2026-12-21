package com.example.xiaofucamera.core.layer

import java.io.File

/**
 * 缓存错误码（块2a-2，拍板 F）。
 *
 * ⚠️ 命名注意：错误码 `SCHEMA_MISMATCH` 与 [LayerCacheState.SCHEMA_MISMATCH] 同名不同类；
 * 在同时 import 两者的文件里用全限定名或别名区分。
 */
enum class LayerCacheErrorCode {
    /** 库文件不存在（首次 / 删缓存后 / 被系统清缓存）。 */
    MISSING,

    /** 库损坏：打不开 / `quick_check` 非 ok / 必需表缺失。 */
    CORRUPT,

    /** `user_version` 与当前 schema 版本不符。 */
    SCHEMA_MISMATCH,

    /** SQLite rtree 模块不可用 / 建 R-tree 失败。 */
    RTREE_UNAVAILABLE,

    /** 运行中查询/写入异常。 */
    RUNTIME_ERROR,

    /** 建库 IO 失败（空间不足/权限）。 */
    IO_ERROR,

    /** `data/` 不存在 / 不可读。 */
    NO_DATA,
}

/** 回退动作（全部只涉及缓存或回退到纯文件扫描，⛔ 不含任何对 `data/` 的删除/写入）。 */
enum class LayerCacheAction {
    /** 建库 + 全量扫 `data/` 建缓存。 */
    CREATE,

    /** 关闭 → 只删 `cacheDir/layers/layers.db`(+journal/wal/shm) → 重建。 */
    DELETE_REBUILD,

    /** 不建 rtree，`queryBbox` 降级为 `features` 表 bbox 扫描。 */
    FALLBACK_BBOX,

    /** 本轮关闭缓存，回退 `ShpLayerStore.scan()` 纯文件扫描。 */
    DISABLE_CACHE,

    /** 空结果（不建无效层）。 */
    EMPTY,
}

/** 坏库回退决策矩阵（块2a-2 §3.4，纯函数）。 */
object LayerCacheFallback {

    /** 允许删除/重建的缓存文件白名单（只允许缓存根目录下的这几个名字）。 */
    val CACHE_DB_FILE_NAMES: List<String> = listOf(
        "layers.db",
        "layers.db-journal",
        "layers.db-wal",
        "layers.db-shm",
    )

    fun decide(code: LayerCacheErrorCode): LayerCacheAction = when (code) {
        LayerCacheErrorCode.MISSING -> LayerCacheAction.CREATE
        LayerCacheErrorCode.CORRUPT -> LayerCacheAction.DELETE_REBUILD
        LayerCacheErrorCode.SCHEMA_MISMATCH -> LayerCacheAction.DELETE_REBUILD
        LayerCacheErrorCode.RTREE_UNAVAILABLE -> LayerCacheAction.FALLBACK_BBOX
        LayerCacheErrorCode.RUNTIME_ERROR -> LayerCacheAction.DISABLE_CACHE
        LayerCacheErrorCode.IO_ERROR -> LayerCacheAction.DISABLE_CACHE
        LayerCacheErrorCode.NO_DATA -> LayerCacheAction.EMPTY
    }

    /** 异常 → 错误码（IO 类 → IO_ERROR，其余 → RUNTIME_ERROR，均由上层关闭缓存回退）。 */
    fun classifyFailure(failure: Throwable): LayerCacheErrorCode =
        if (failure is java.io.IOException) LayerCacheErrorCode.IO_ERROR else LayerCacheErrorCode.RUNTIME_ERROR

    /** `DELETE_REBUILD` 的唯一删除目标：缓存根下的库文件及 journal/wal/shm。 */
    fun deletionTargets(cacheRoot: File): List<File> = CACHE_DB_FILE_NAMES.map { File(cacheRoot, it) }

    /**
     * 路径守卫：只允许缓存根目录**直接子文件**且名字在白名单内（防路径穿越/误删 `data/`）。
     */
    fun isCacheOwnedFile(cacheRoot: File, target: File): Boolean {
        val root = runCatching { cacheRoot.canonicalFile }.getOrNull() ?: return false
        val resolved = runCatching { target.canonicalFile }.getOrNull() ?: return false
        if (resolved.parentFile?.canonicalPath != root.canonicalPath) return false
        return resolved.name in CACHE_DB_FILE_NAMES
    }

    /** 实际删除缓存库文件（逐个走路径守卫；返回删除的文件名列表）。 */
    fun deleteCacheDbFiles(cacheRoot: File): List<String> {
        val deleted = ArrayList<String>()
        for (target in deletionTargets(cacheRoot)) {
            if (!isCacheOwnedFile(cacheRoot, target)) continue
            if (target.isFile && runCatching { target.delete() }.getOrDefault(false)) {
                deleted.add(target.name)
            }
        }
        return deleted
    }
}
