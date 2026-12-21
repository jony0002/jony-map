package com.example.xiaofucamera.data.layer

import com.example.xiaofucamera.core.layer.CachedFeatureRef
import com.example.xiaofucamera.core.layer.CachedField
import com.example.xiaofucamera.core.layer.CachedLayer
import com.example.xiaofucamera.core.layer.LayerCacheErrorCode
import com.example.xiaofucamera.core.layer.LayerCacheFallback
import com.example.xiaofucamera.core.layer.LayerCachePlanner
import com.example.xiaofucamera.core.layer.LayerCacheState
import com.example.xiaofucamera.core.layer.LayerCacheStats
import com.example.xiaofucamera.core.layer.LayerFieldDef
import com.example.xiaofucamera.core.layer.LayerFingerprint
import com.example.xiaofucamera.core.layer.LayerFileNaming
import com.example.xiaofucamera.domain.model.ShpLayerMeta
import java.io.File

/**
 * 图层缓存编排（块2a-2 §3.1 / §3.4；拍板 F：坏库自动删除重建但不静默——日志 `XC_LayerCache` 记原因，
 * 不弹阻塞，不碰 `data/`）。
 *
 * [load] 流程：
 * 1. 枚举 `data/` 顶层目录指纹（只 stat + sidecar hash，不打开 shp/dbf）；
 * 2. 打开/校验缓存库：`CORRUPT`/`SCHEMA_MISMATCH` → 只删 `cacheRoot` 下库文件（路径守卫）→ 重建；
 * 3. 纯规则 [LayerCachePlanner.plan] → 复用/重扫/删除；
 *    - 复用：直接读缓存行（不打开 SHP），还原 [ShpLayerMeta]；
 *    - 重扫：`ShpLayerStore.inspect` 校验 + [LayerFeatureIndexer] 算要素 bbox → 写库；
 *      inspect 返回 null（半套/坏文件）→ 删缓存行并记日志；
 * 4. 任一步异常 → 关闭缓存（本轮不再用），**回退 `ShpLayerStore.scan()` 纯文件扫描**（2a-1 既有路径）；
 * 5. 返回与扫描同形的 [ResolvedLayer] 列表 + [LayerCacheStats]（日志含耗时/行数/rtree 状态）。
 *
 * ⛔ 本类只读 `data/`；唯一删除目标是 `cacheRoot` 下白名单内的缓存库文件。
 */
class LayerCacheManager(
    private val dataRoot: File,
    private val cacheRoot: File,
    private val store: ShpLayerStore,
    private val backendFactory: (File) -> LayerCacheBackend = { LayerCacheStore(it) },
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
    private val log: (String) -> Unit = { android.util.Log.i("XC_LayerCache", it) },
) {

    /** 供 `LayerRegistry.merge` 消费的同形图层引用（SHP 路径 + 显示名 + 元数据）。 */
    data class ResolvedLayer(
        val dirName: String,
        val shpPath: String,
        val displayName: String,
        val meta: ShpLayerMeta,
    )

    data class LoadResult(
        val layers: List<ResolvedLayer>,
        val stats: LayerCacheStats,
        val cacheEnabled: Boolean,
        /** 非空 = 本轮回退原因（`NO_DATA`/`RUNTIME_ERROR`/`IO_ERROR` 等），日志同记。 */
        val fallbackReason: String? = null,
        val elapsedMs: Long = 0L,
    )

    fun load(): LoadResult {
        val startNs = System.nanoTime()
        fun elapsed(): Long = (System.nanoTime() - startNs) / 1_000_000L

        if (!dataRoot.isDirectory) {
            log("data 目录不存在 → 空结果（NO_DATA，不建库）")
            val ms = elapsed()
            return LoadResult(
                layers = emptyList(),
                stats = LayerCacheStats(
                    enabled = false,
                    degradedReason = LayerCacheErrorCode.NO_DATA.name,
                    buildElapsedMs = ms,
                ),
                cacheEnabled = false,
                fallbackReason = LayerCacheErrorCode.NO_DATA.name,
                elapsedMs = ms,
            )
        }

        // 块3：加载前先做目录交换残留恢复（幂等；半套 .tmp 清理 / 崩溃中的 .bak 回滚）
        ShpLayerAppender.recoverPendingSwaps(dataRoot)
        val disk = enumerateDisk()
        val diskByDir = disk.associateBy { it.dirName }
        var backend: LayerCacheBackend? = null
        try {
            var b = backendFactory(cacheRoot)
            backend = b
            var state = b.open()
            var rebuilt = false
            if (state == LayerCacheState.CORRUPT || state == LayerCacheState.SCHEMA_MISMATCH) {
                val code = if (state == LayerCacheState.SCHEMA_MISMATCH) {
                    LayerCacheErrorCode.SCHEMA_MISMATCH
                } else {
                    LayerCacheErrorCode.CORRUPT
                }
                val action = LayerCacheFallback.decide(code)
                log("缓存库不可用（$code）→ $action：只删缓存库文件后重建（data/ 不动）")
                runCatching { b.close() }
                val deleted = LayerCacheFallback.deleteCacheDbFiles(cacheRoot)
                // 空列表不一定是异常：Android 默认 DatabaseErrorHandler 可能在 open 判损坏时已删掉库文件
                val emptyNote = if (deleted.isEmpty()) "（文件已不存在：可能已被系统 SQLite 损坏处理器清理）" else ""
                log("已删缓存库文件：$deleted$emptyNote")
                b = backendFactory(cacheRoot)
                backend = b
                state = b.open()
                rebuilt = true
                if (state != LayerCacheState.MISSING && state != LayerCacheState.OK) {
                    throw IllegalStateException("删库重建后仍不可用：$state")
                }
            } else if (state != LayerCacheState.MISSING && state != LayerCacheState.OK) {
                throw IllegalStateException("缓存库状态异常：$state")
            }

            val previous = if (rebuilt) emptyList() else b.readFingerprints()
            val plan = LayerCachePlanner.plan(previous, disk, schemaMatches = true)
            val cachedRows = b.layers().associateBy { it.dirName }

            // 防御：计划里标 reuse 但缓存行缺失（不一致）→ 按重扫处理
            val reuseDirs = ArrayList<String>()
            val upsertDirs = ArrayList<String>()
            for (dir in plan.reuse) {
                if (cachedRows[dir] != null) reuseDirs.add(dir) else upsertDirs.add(dir)
            }
            upsertDirs.addAll(plan.upsert)
            upsertDirs.sort()

            // 1) 删除：磁盘目录已消失（或半套/坏 sidecar 被 inspect 判 null）
            var deletedCount = 0
            for (dir in plan.delete) {
                b.deleteLayer(dir)
                deletedCount++
                log("删缓存行（磁盘目录已消失）：$dir")
            }

            // 2) 复用：不打开 shp/dbf，直接还原元数据
            val resolved = ArrayList<ResolvedLayer>(reuseDirs.size + upsertDirs.size)
            for (dir in reuseDirs) {
                resolved.add(resolvedFromCache(cachedRows.getValue(dir)))
            }

            // 3) 重扫：inspect 校验 + 要素 bbox 索引 → 事务写库
            var upsertedCount = 0
            for (dir in upsertDirs) {
                val layerDir = File(dataRoot, dir)
                val scanned = store.inspect(layerDir)
                if (scanned == null) {
                    // 半套/坏 sidecar/坏文件：不进列表、不留缓存行（与 LayerRegistry.merge 一致）
                    b.deleteLayer(dir)
                    deletedCount++
                    log("inspect 失败（半套/坏文件）→ 删缓存行：$dir")
                    continue
                }
                val fingerprint = diskByDir[dir]?.fingerprint ?: LayerFingerprint.computeForDir(layerDir) ?: ""
                val features = indexFeatures(scanned)
                val cached = CachedLayer(
                    dirName = scanned.dirName,
                    displayName = scanned.sidecar.name,
                    meta = scanned.meta,
                    crs = scanned.meta.crsClass,
                    origin = scanned.sidecar.origin,
                    files = scanned.sidecar.files,
                    fingerprint = fingerprint,
                    indexedAt = nowMillis(),
                )
                b.upsertLayer(cached, cachedFields(scanned.dirName, scanned.sidecar.fields), features)
                resolved.add(resolvedFromScan(scanned))
                upsertedCount++
            }
            resolved.sortBy { it.dirName }

            val baseStats = b.stats()
            val ms = elapsed()
            val stats = baseStats.copy(
                enabled = true,
                buildElapsedMs = ms,
                degradedReason = if (b.rtreeAvailable()) null else LayerCacheErrorCode.RTREE_UNAVAILABLE.name,
            )
            val mode = when {
                state == LayerCacheState.MISSING && rebuilt -> "坏库重建"
                state == LayerCacheState.MISSING -> "首次建库"
                rebuilt -> "重建"
                else -> "缓存命中"
            }
            log(
                "缓存加载完成（$mode）：图层 ${resolved.size}（复用 ${reuseDirs.size}/重扫 $upsertedCount/删除 $deletedCount）" +
                    " 字段 ${stats.fieldCount} 要素 ${stats.featureCount} rtree=${if (stats.rtreeAvailable) "开(${stats.rtreeRows})" else "降级"}" +
                    " 耗时 ${ms}ms"
            )
            if (state == LayerCacheState.MISSING) {
                log("首次建库耗时 ${ms}ms（仅记录观察，不设门槛）")
            }
            return LoadResult(
                layers = resolved,
                stats = stats,
                cacheEnabled = true,
                fallbackReason = if (stats.rtreeAvailable) null else LayerCacheErrorCode.RTREE_UNAVAILABLE.name,
                elapsedMs = ms,
            )
        } catch (failure: Throwable) {
            val code = LayerCacheFallback.classifyFailure(failure)
            val action = LayerCacheFallback.decide(code)
            log("缓存路径异常（$code）→ $action，回退纯文件扫描：${failure.message}")
            runCatching { backend?.close() }
            val scanned = runCatching { store.scan() }.getOrElse { scanFailure ->
                log("回退扫描失败：${scanFailure.message}")
                emptyList()
            }
            val layers = scanned.map { resolvedFromScan(it) }.sortedBy { it.dirName }
            val ms = elapsed()
            return LoadResult(
                layers = layers,
                stats = LayerCacheStats(
                    layerCount = layers.size,
                    enabled = false,
                    buildElapsedMs = ms,
                    degradedReason = code.name,
                ),
                cacheEnabled = false,
                fallbackReason = code.name,
                elapsedMs = ms,
            )
        } finally {
            runCatching { backend?.close() }
        }
    }

    /**
     * 失效某层缓存（新建/导入/改名/移除/覆盖后调用；只删缓存行，不碰 `data/`）。
     * `dirName == null` → 整库清空（下次加载重建）；任何失败只记日志，最迟下次启动按指纹修复。
     */
    fun invalidateLayer(dirName: String?) {
        runCatching {
            if (!File(cacheRoot, LayerCacheSchema.DB_NAME).isFile) return
            val b = backendFactory(cacheRoot)
            try {
                val state = b.open()
                when (state) {
                    LayerCacheState.OK -> {
                        b.invalidate(dirName)
                        log("失效缓存：${dirName ?: "整库"}")
                    }
                    LayerCacheState.CORRUPT, LayerCacheState.SCHEMA_MISMATCH -> {
                        b.close()
                        LayerCacheFallback.deleteCacheDbFiles(cacheRoot)
                        log("失效缓存：库不可用（$state）→ 已删缓存库文件，下次启动重建")
                    }
                    else -> Unit
                }
            } finally {
                runCatching { b.close() }
            }
        }.onFailure { log("失效缓存失败（忽略，下次启动按指纹修复）：${it.message}") }
    }

    /** 与 [invalidateLayer] 同义（纸面里的 `refreshDir` 命名）。 */
    fun refreshDir(dirName: String) = invalidateLayer(dirName)

    private fun enumerateDisk(): List<LayerCachePlanner.Disk> {
        val children = dataRoot.listFiles() ?: return emptyList()
        val out = ArrayList<LayerCachePlanner.Disk>(children.size)
        for (dir in children) {
            if (!dir.isDirectory) continue
            val name = dir.name
            if (name.startsWith(".") || name.startsWith(LayerFileNaming.TEMP_DIR_PREFIX)) continue
            val fp = LayerFingerprint.computeForDir(dir) ?: continue
            out.add(LayerCachePlanner.Disk(name, fp))
        }
        return out.sortedBy { it.dirName }
    }

    private fun indexFeatures(scanned: ShpLayerStore.ScannedLayer): List<CachedFeatureRef> {
        val result = try {
            LayerFeatureIndexer.index(scanned.shpFile)
        } catch (e: Exception) {
            log("要素索引失败（${scanned.dirName}）：${e.message} → 该层要素表暂空")
            return emptyList()
        }
        if (result.truncated) {
            log("SHP 记录截断/损坏（${scanned.dirName}）：已索引 ${result.features.size} 条后停止")
        }
        if (result.skippedNoBbox > 0) {
            log("要素索引跳过无 bbox 记录 ${result.skippedNoBbox} 条（NullShape/未知类型）：${scanned.dirName}")
        }
        if (result.features.size != scanned.meta.featureCount) {
            log("要素数不一致（${scanned.dirName}）：声明 ${scanned.meta.featureCount} / 实际索引 ${result.features.size}")
        }
        return result.features
    }

    private fun cachedFields(dirName: String, fields: List<LayerFieldDef>): List<CachedField> =
        fields.mapIndexed { index, f ->
            CachedField(
                dirName = dirName,
                ordinal = index,
                dbfName = f.dbfName,
                displayName = f.displayName,
                type = f.type.name,
                length = f.length,
                decimals = f.decimals,
                options = f.options,
                isSystem = f.system,
            )
        }

    private fun resolvedFromScan(scanned: ShpLayerStore.ScannedLayer): ResolvedLayer = ResolvedLayer(
        dirName = scanned.dirName,
        shpPath = scanned.shpFile.absolutePath,
        displayName = scanned.sidecar.name,
        meta = scanned.meta,
    )

    private fun resolvedFromCache(row: CachedLayer): ResolvedLayer = ResolvedLayer(
        dirName = row.dirName,
        shpPath = shpPathOf(row.dirName),
        displayName = row.displayName,
        meta = row.meta,
    )

    private fun shpPathOf(dirName: String): String =
        File(File(dataRoot, dirName), LayerFileNaming.groupFileNames(dirName).first()).absolutePath
}
