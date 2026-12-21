package com.example.xiaofucamera.data.layer

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import com.example.xiaofucamera.core.layer.CachedFeatureRef
import com.example.xiaofucamera.core.layer.CachedField
import com.example.xiaofucamera.core.layer.CachedLayer
import com.example.xiaofucamera.core.layer.LayerCacheFallback
import com.example.xiaofucamera.core.layer.LayerCachePlanner
import com.example.xiaofucamera.core.layer.LayerCacheQuery
import com.example.xiaofucamera.core.layer.LayerCacheState
import com.example.xiaofucamera.core.layer.LayerCacheStats
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.ShpLayerMeta
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.io.IOException

/**
 * 图层缓存 SQLite 实现（块2a-2 §3.2 / §3.4 / §3.6）。
 *
 * - 位置：`{cacheDir}/layers/layers.db`（默认 journal，不开 WAL）；
 * - 损坏语义：[open] 不抛损坏类异常——返回 [LayerCacheState.CORRUPT] / [LayerCacheState.SCHEMA_MISMATCH]，
 *   由 [LayerCacheManager] 按拍板 F「删库重建（只删缓存根下白名单文件）→ 重建仍失败则关闭缓存回退纯扫描」；
 * - R-tree：建虚拟表失败 / 测试开关 `.no_rtree` → `meta.rtree=0` 降级为 `features` 表 bbox 扫描（拍板 E）；
 *   运行中 rtree 写入失败也不坏整库——置降级标记，已写行保留、后续查询走 bbox 扫描；
 * - ⛔ 本类任何删除只触及 [LayerCacheFallback.isCacheOwnedFile] 允许的缓存库文件，不碰 `data/`。
 */
class LayerCacheStore(
    private val cacheRoot: File,
    private val nowMillis: () -> Long = { System.currentTimeMillis() },
) : LayerCacheBackend {

    private var db: SQLiteDatabase? = null
    private var state: LayerCacheState = LayerCacheState.MISSING
    private var rtreeOk: Boolean = false
    private val json = Json { ignoreUnknownKeys = true }

    override fun state(): LayerCacheState = state

    override fun rtreeAvailable(): Boolean = rtreeOk

    override fun open(): LayerCacheState {
        close()
        val dbFile = File(cacheRoot, LayerCacheSchema.DB_NAME)
        if (!dbFile.isFile) {
            if (!cacheRoot.isDirectory && !cacheRoot.mkdirs()) {
                throw IOException("无法创建缓存目录：${cacheRoot.absolutePath}")
            }
            val opened = try {
                SQLiteDatabase.openOrCreateDatabase(dbFile, null)
            } catch (e: SQLiteException) {
                state = LayerCacheState.CORRUPT
                return state
            }
            val rtreeAllowed = !File(cacheRoot, NO_RTREE_MARKER).isFile
            val rtree = try {
                LayerCacheSchema.create(opened, nowMillis(), rtreeAllowed)
            } catch (e: Exception) {
                runCatching { opened.close() }
                LayerCacheFallback.deleteCacheDbFiles(cacheRoot)
                throw IOException("建缓存库失败：${e.message}", e)
            }
            runCatching { opened.setForeignKeyConstraintsEnabled(true) }
            db = opened
            rtreeOk = rtree
            state = LayerCacheState.MISSING
            android.util.Log.i(
                "XC_LayerCache",
                "新建缓存库：${dbFile.absolutePath} rtree=${if (rtree) 1 else 0}" +
                    (if (!rtreeAllowed) "（测试开关 $NO_RTREE_MARKER 命中）" else "")
            )
            return state
        }

        val opened = try {
            SQLiteDatabase.openDatabase(dbFile.absolutePath, null, SQLiteDatabase.OPEN_READWRITE)
        } catch (e: Exception) {
            state = LayerCacheState.CORRUPT
            return state
        }
        val check = try {
            LayerCacheSchema.validate(opened)
        } catch (e: Exception) {
            runCatching { opened.close() }
            state = LayerCacheState.CORRUPT
            return state
        }
        if (check.state != LayerCacheState.OK) {
            runCatching { opened.close() }
            state = check.state
            return state
        }
        runCatching { opened.setForeignKeyConstraintsEnabled(true) }
        db = opened
        rtreeOk = check.rtreeAvailable
        state = LayerCacheState.OK
        if (check.reason != null) {
            android.util.Log.w("XC_LayerCache", "校验提示：${check.reason}")
        }
        return state
    }

    override fun close() {
        runCatching { db?.close() }
        db = null
        rtreeOk = false
    }

    private fun requireDb(): SQLiteDatabase =
        db ?: throw IllegalStateException("缓存库未打开")

    // ---- 写入 ----

    override fun readFingerprints(): List<LayerCachePlanner.Previous> {
        val d = requireDb()
        val out = ArrayList<LayerCachePlanner.Previous>()
        d.rawQuery("SELECT dir_name, fingerprint FROM ${LayerCacheSchema.TABLE_LAYERS} ORDER BY dir_name", null)
            .use { c ->
                while (c.moveToNext()) out.add(LayerCachePlanner.Previous(c.getString(0), c.getString(1)))
            }
        return out
    }

    override fun deleteLayer(dirName: String) {
        val d = requireDb()
        d.beginTransaction()
        try {
            deleteLayerRowsLocked(d, dirName)
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    override fun upsertLayer(layer: CachedLayer, fields: List<CachedField>, features: List<CachedFeatureRef>) {
        val d = requireDb()
        d.beginTransaction()
        try {
            deleteLayerRowsLocked(d, layer.dirName)
            d.insertOrThrow(LayerCacheSchema.TABLE_LAYERS, null, layerValues(layer))
            for (f in fields) {
                d.insertOrThrow(LayerCacheSchema.TABLE_FIELDS, null, fieldValues(f))
            }
            var rtreeUsable = rtreeOk
            for (feat in features) {
                val cv = ContentValues().apply {
                    put("dir_name", layer.dirName)
                    put("fid", feat.fid)
                    put("minx", feat.minX)
                    put("miny", feat.minY)
                    put("maxx", feat.maxX)
                    put("maxy", feat.maxY)
                    put("rec_offset", feat.offset)
                    put("content_len", feat.contentLen)
                }
                val rowId = d.insertOrThrow(LayerCacheSchema.TABLE_FEATURES, null, cv)
                if (rtreeUsable) {
                    try {
                        d.execSQL(
                            "INSERT INTO ${LayerCacheSchema.TABLE_RTREE}(id, minx, maxx, miny, maxy) VALUES(?, ?, ?, ?, ?)",
                            arrayOf<Any>(rowId, feat.minX, feat.maxX, feat.minY, feat.maxY)
                        )
                    } catch (e: SQLiteException) {
                        // 拍板 E：R-tree 写入失败不改整库——降级 bbox 扫描
                        rtreeUsable = false
                        rtreeOk = false
                        LayerCacheSchema.writeMeta(d, LayerCacheSchema.META_RTREE, "0")
                        android.util.Log.w("XC_LayerCache", "rtree 写入失败 → 降级 bbox 扫描：${e.message}")
                    }
                }
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    private fun deleteLayerRowsLocked(d: SQLiteDatabase, dirName: String) {
        if (rtreeOk) {
            try {
                d.execSQL(
                    "DELETE FROM ${LayerCacheSchema.TABLE_RTREE} WHERE id IN " +
                        "(SELECT id FROM ${LayerCacheSchema.TABLE_FEATURES} WHERE dir_name = ?)",
                    arrayOf<Any>(dirName)
                )
            } catch (e: SQLiteException) {
                rtreeOk = false
                LayerCacheSchema.writeMeta(d, LayerCacheSchema.META_RTREE, "0")
                android.util.Log.w("XC_LayerCache", "rtree 删除失败 → 降级 bbox 扫描：${e.message}")
            }
        }
        d.delete(LayerCacheSchema.TABLE_FEATURES, "dir_name = ?", arrayOf(dirName))
        d.delete(LayerCacheSchema.TABLE_FIELDS, "dir_name = ?", arrayOf(dirName))
        d.delete(LayerCacheSchema.TABLE_LAYERS, "dir_name = ?", arrayOf(dirName))
    }

    override fun invalidate(dirName: String?) {
        if (dirName != null) {
            deleteLayer(dirName)
            return
        }
        val d = requireDb()
        d.beginTransaction()
        try {
            if (rtreeOk) {
                runCatching { d.execSQL("DELETE FROM ${LayerCacheSchema.TABLE_RTREE}") }
                    .onFailure {
                        rtreeOk = false
                        LayerCacheSchema.writeMeta(d, LayerCacheSchema.META_RTREE, "0")
                    }
            }
            d.delete(LayerCacheSchema.TABLE_FEATURES, null, null)
            d.delete(LayerCacheSchema.TABLE_FIELDS, null, null)
            d.delete(LayerCacheSchema.TABLE_LAYERS, null, null)
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    // ---- 读取 ----

    override fun layers(): List<CachedLayer> {
        val d = requireDb()
        val out = ArrayList<CachedLayer>()
        d.rawQuery(
            "SELECT dir_name, display_name, geometry_type, shape_type, feature_count, crs, crs_label, " +
                "origin, name_field, collectable, block_reason, files_json, fingerprint, indexed_at " +
                "FROM ${LayerCacheSchema.TABLE_LAYERS} ORDER BY dir_name",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val dirName = c.getString(0)
                out.add(
                    CachedLayer(
                        dirName = dirName,
                        displayName = c.getString(1),
                        meta = ShpLayerMeta(
                            featureCount = c.getInt(4),
                            geometryType = runCatching { FeatureType.valueOf(c.getString(2)) }
                                .getOrDefault(FeatureType.POINT),
                            shapeType = c.getInt(3),
                            crsClass = c.getString(5),
                            crsLabel = c.getString(6) ?: "",
                            origin = c.getString(7) ?: "NEW",
                            collectable = c.getInt(9) != 0,
                            blockReason = c.getString(10),
                            nameField = c.getString(8),
                        ),
                        crs = c.getString(5),
                        origin = c.getString(7) ?: "NEW",
                        files = decodeList(c.getString(11)),
                        fingerprint = c.getString(12),
                        indexedAt = c.getLong(13),
                    )
                )
            }
        }
        return out
    }

    override fun fields(dirName: String): List<CachedField> {
        val d = requireDb()
        val out = ArrayList<CachedField>()
        d.rawQuery(
            "SELECT ordinal, dbf_name, display_name, type, length, decimals, options_json, is_system " +
                "FROM ${LayerCacheSchema.TABLE_FIELDS} WHERE dir_name = ? ORDER BY ordinal",
            arrayOf(dirName)
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    CachedField(
                        dirName = dirName,
                        ordinal = c.getInt(0),
                        dbfName = c.getString(1),
                        displayName = c.getString(2),
                        type = c.getString(3),
                        length = c.getInt(4),
                        decimals = c.getInt(5),
                        options = decodeList(c.getString(6)),
                        isSystem = c.getInt(7) != 0,
                    )
                )
            }
        }
        return out
    }

    override fun queryBbox(
        dirName: String,
        minX: Double,
        minY: Double,
        maxX: Double,
        maxY: Double,
    ): List<CachedFeatureRef> {
        val d = requireDb()
        val bbox = LayerCacheQuery.normalize(minX, minY, maxX, maxY) ?: return emptyList()
        if (rtreeOk) {
            // R-tree 坐标为 32 位浮点：先外扩预筛，再用 double 值精确过滤（保证与暴力扫描结果一致）
            val exp = LayerCacheQuery.expandForRtree(bbox)
            val candidates = ArrayList<CachedFeatureRef>()
            d.rawQuery(
                "SELECT f.fid, f.minx, f.miny, f.maxx, f.maxy, f.rec_offset, f.content_len " +
                    "FROM ${LayerCacheSchema.TABLE_RTREE} r JOIN ${LayerCacheSchema.TABLE_FEATURES} f ON f.id = r.id " +
                    "WHERE r.minx <= ${exp.maxX} AND r.maxx >= ${exp.minX} " +
                    "AND r.miny <= ${exp.maxY} AND r.maxy >= ${exp.minY} AND f.dir_name = ?",
                arrayOf(dirName)
            ).use { c ->
                while (c.moveToNext()) candidates.add(readFeature(c))
            }
            return LayerCacheQuery.filterSorted(candidates, bbox)
        }
        val out = ArrayList<CachedFeatureRef>()
        d.rawQuery(
            "SELECT fid, minx, miny, maxx, maxy, rec_offset, content_len " +
                "FROM ${LayerCacheSchema.TABLE_FEATURES} " +
                "WHERE dir_name = ? AND minx <= ${bbox.maxX} AND maxx >= ${bbox.minX} " +
                "AND miny <= ${bbox.maxY} AND maxy >= ${bbox.minY} ORDER BY fid ASC",
            arrayOf(dirName)
        ).use { c ->
            while (c.moveToNext()) out.add(readFeature(c))
        }
        return out
    }

    override fun stats(): LayerCacheStats {
        val d = requireDb()
        fun count(sql: String): Int = d.rawQuery(sql, null).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        val layerCount = count("SELECT COUNT(*) FROM ${LayerCacheSchema.TABLE_LAYERS}")
        val fieldCount = count("SELECT COUNT(*) FROM ${LayerCacheSchema.TABLE_FIELDS}")
        val featureCount = count("SELECT COUNT(*) FROM ${LayerCacheSchema.TABLE_FEATURES}")
        val rtreeRows = if (rtreeOk) {
            runCatching { count("SELECT COUNT(*) FROM ${LayerCacheSchema.TABLE_RTREE}") }.getOrDefault(0)
        } else 0
        return LayerCacheStats(
            layerCount = layerCount,
            fieldCount = fieldCount,
            featureCount = featureCount,
            rtreeAvailable = rtreeOk,
            rtreeRows = rtreeRows,
            schemaVersion = runCatching { d.version }.getOrDefault(-1),
            enabled = true,
            degradedReason = if (rtreeOk) null else "RTREE_UNAVAILABLE",
        )
    }

    private fun readFeature(c: Cursor): CachedFeatureRef = CachedFeatureRef(
        fid = c.getInt(0),
        minX = c.getDouble(1),
        minY = c.getDouble(2),
        maxX = c.getDouble(3),
        maxY = c.getDouble(4),
        offset = c.getInt(5),
        contentLen = c.getInt(6),
    )

    private fun layerValues(layer: CachedLayer): ContentValues = ContentValues().apply {
        put("dir_name", layer.dirName)
        put("display_name", layer.displayName)
        put("geometry_type", layer.meta.geometryType.name)
        put("shape_type", layer.meta.shapeType)
        put("feature_count", layer.meta.featureCount)
        put("crs", layer.crs)
        put("crs_label", layer.meta.crsLabel)
        put("origin", layer.origin)
        if (layer.meta.nameField != null) put("name_field", layer.meta.nameField) else putNull("name_field")
        put("collectable", if (layer.meta.collectable) 1 else 0)
        if (layer.meta.blockReason != null) put("block_reason", layer.meta.blockReason) else putNull("block_reason")
        put("files_json", json.encodeToString(ListSerializer(String.serializer()), layer.files))
        put("fingerprint", layer.fingerprint)
        put("indexed_at", layer.indexedAt)
    }

    private fun fieldValues(f: CachedField): ContentValues = ContentValues().apply {
        put("dir_name", f.dirName)
        put("ordinal", f.ordinal)
        put("dbf_name", f.dbfName)
        put("display_name", f.displayName)
        put("type", f.type)
        put("length", f.length)
        put("decimals", f.decimals)
        put("options_json", json.encodeToString(ListSerializer(String.serializer()), f.options))
        put("is_system", if (f.isSystem) 1 else 0)
    }

    private fun decodeList(text: String?): List<String> {
        if (text.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString(ListSerializer(String.serializer()), text) }
            .getOrDefault(emptyList())
    }

    companion object {
        /** 测试开关：缓存根下存在该文件时强制不建 rtree（模拟器/真机 L-10 降级验收用）。 */
        const val NO_RTREE_MARKER = ".no_rtree"
    }
}
