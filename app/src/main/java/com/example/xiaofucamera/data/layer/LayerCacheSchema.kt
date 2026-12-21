package com.example.xiaofucamera.data.layer

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteException
import com.example.xiaofucamera.core.layer.LayerCacheSchemaVersion
import com.example.xiaofucamera.core.layer.LayerCacheState

/**
 * 图层缓存库 schema（块2a-2 §3.2；`user_version=1`）。
 *
 * 相对纸面的落码补充（必须，否则「删缓存重建后只读/可采状态与删前一致」不成立）：
 * - `layers` 额外落 `crs_label` / `name_field` / `collectable` / `block_reason` → 能把
 *   `ShpLayerMeta` 原样还原（2a-3 的选层置灰原因/名称字段直接来自 meta）；
 * - `features.rec_offset`（不是 `offset`，避开 SQL 关键字）与 `content_len`。
 *
 * 说明：SQL 常量纯字符串，JVM 单测可直接断言表名列名；[create] / [validate] 才碰 Android SQLite。
 */
object LayerCacheSchema {

    const val DB_NAME = "layers.db"
    const val VERSION: Int = LayerCacheSchemaVersion

    const val TABLE_LAYERS = "layers"
    const val TABLE_FIELDS = "fields"
    const val TABLE_FEATURES = "features"
    const val TABLE_RTREE = "feature_rtree"
    const val TABLE_META = "meta"

    const val META_RTREE = "rtree"
    const val META_CREATED_AT = "created_at"

    /** 缺任何一张即判库损坏（rtree 为可选虚拟表，不在必需集合）。 */
    val REQUIRED_TABLES: Set<String> = setOf(TABLE_LAYERS, TABLE_FIELDS, TABLE_FEATURES, TABLE_META)

    val CREATE_LAYERS = """
        CREATE TABLE layers (
          dir_name       TEXT PRIMARY KEY,
          display_name   TEXT NOT NULL,
          geometry_type  TEXT NOT NULL,
          shape_type     INTEGER NOT NULL,
          feature_count  INTEGER NOT NULL,
          crs            TEXT NOT NULL,
          crs_label      TEXT NOT NULL DEFAULT '',
          origin         TEXT NOT NULL DEFAULT 'NEW',
          name_field     TEXT,
          collectable    INTEGER NOT NULL DEFAULT 0,
          block_reason   TEXT,
          files_json     TEXT NOT NULL,
          fingerprint    TEXT NOT NULL,
          indexed_at     INTEGER NOT NULL
        )
    """.trimIndent()

    val CREATE_FIELDS = """
        CREATE TABLE fields (
          dir_name     TEXT NOT NULL,
          ordinal      INTEGER NOT NULL,
          dbf_name     TEXT NOT NULL,
          display_name TEXT NOT NULL,
          type         TEXT NOT NULL,
          length       INTEGER NOT NULL,
          decimals     INTEGER NOT NULL,
          options_json TEXT NOT NULL,
          is_system    INTEGER NOT NULL DEFAULT 0,
          PRIMARY KEY (dir_name, ordinal),
          FOREIGN KEY (dir_name) REFERENCES layers(dir_name) ON DELETE CASCADE
        )
    """.trimIndent()

    val CREATE_FEATURES = """
        CREATE TABLE features (
          id          INTEGER PRIMARY KEY AUTOINCREMENT,
          dir_name    TEXT NOT NULL,
          fid         INTEGER NOT NULL,
          minx        REAL NOT NULL,
          miny        REAL NOT NULL,
          maxx        REAL NOT NULL,
          maxy        REAL NOT NULL,
          rec_offset  INTEGER NOT NULL,
          content_len INTEGER NOT NULL,
          UNIQUE (dir_name, fid),
          FOREIGN KEY (dir_name) REFERENCES layers(dir_name) ON DELETE CASCADE
        )
    """.trimIndent()

    val CREATE_RTREE =
        "CREATE VIRTUAL TABLE $TABLE_RTREE USING rtree(id, minx, maxx, miny, maxy)"

    val CREATE_META = "CREATE TABLE $TABLE_META (k TEXT PRIMARY KEY, v TEXT NOT NULL)"

    val CREATE_INDEX_FEATURES_DIR = "CREATE INDEX idx_features_dir ON $TABLE_FEATURES (dir_name, fid)"

    /** 建表 + 写 meta + 设 `user_version`；返回 rtree 是否可用（建虚拟表失败不抛）。 */
    fun create(db: SQLiteDatabase, createdAt: Long, rtreeAllowed: Boolean = true): Boolean {
        // ⚠️ R-tree 必须在**独立事务**里建：Android SQLite 上 CREATE VIRTUAL TABLE ... rtree
        // 报「no such module: rtree」时仍会在 sqlite_master 留下 feature_rtree 条目
        // （设备实测：事务内失败后 count=1，ROLLBACK 后 count=0、quick_check=ok）。
        // 若与建表同事务并吞掉异常，会把残条目提交进去 → 下次 quick_check 失败 → 每次启动都判库损坏。
        val rtree = createRtreeIsolated(db, rtreeAllowed)
        db.beginTransaction()
        try {
            db.execSQL(CREATE_LAYERS)
            db.execSQL(CREATE_FIELDS)
            db.execSQL(CREATE_FEATURES)
            db.execSQL(CREATE_META)
            db.execSQL(CREATE_INDEX_FEATURES_DIR)
            db.execSQL("INSERT OR REPLACE INTO $TABLE_META(k, v) VALUES('$META_RTREE', '${if (rtree) 1 else 0}')")
            db.execSQL("INSERT OR REPLACE INTO $TABLE_META(k, v) VALUES('$META_CREATED_AT', '$createdAt')")
            db.version = VERSION
            db.setTransactionSuccessful()
            return rtree
        } finally {
            db.endTransaction()
        }
    }

    /** 独立事务尝试建 rtree：失败则回滚（清掉残留 sqlite_master 条目），不影响主 schema。 */
    private fun createRtreeIsolated(db: SQLiteDatabase, allowed: Boolean): Boolean {
        if (!allowed) {
            android.util.Log.w("XC_LayerCache", "测试开关命中：不建 rtree，降级 features 表 bbox 扫描")
            return false
        }
        db.beginTransaction()
        try {
            db.execSQL(CREATE_RTREE)
            db.setTransactionSuccessful()
            return true
        } catch (e: SQLiteException) {
            // 拍板 E：R-tree 不可用（如 Android SQLite 未编入 rtree 模块）→ 降级 bbox 扫描，不坏整库
            android.util.Log.w(
                "XC_LayerCache",
                "rtree 不可用（${e.message}）→ 降级 features 表 bbox 扫描（图元功能不受影响）"
            )
            return false
        } finally {
            // 失败时未标记 successful → 回滚，清掉 CREATE VIRTUAL TABLE 留下的残条目
            db.endTransaction()
        }
    }

    data class Check(
        val state: LayerCacheState,
        val rtreeAvailable: Boolean,
        val reason: String? = null,
    )

    /** 校验已打开的库：`user_version` → `quick_check` → 必需表 → meta.rtree。 */
    fun validate(db: SQLiteDatabase): Check {
        val version = runCatching { db.version }.getOrDefault(-1)
        if (version != VERSION) {
            return Check(LayerCacheState.SCHEMA_MISMATCH, rtreeAvailable = false, reason = "user_version=$version")
        }
        val quick = runCatching {
            db.rawQuery("PRAGMA quick_check", null).use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
        if (quick != "ok") {
            return Check(LayerCacheState.CORRUPT, rtreeAvailable = false, reason = "quick_check=$quick")
        }
        val tables = runCatching {
            db.rawQuery("SELECT name FROM sqlite_master WHERE type='table'", null).use { c ->
                val names = HashSet<String>()
                while (c.moveToNext()) c.getString(0)?.let { names.add(it) }
                names
            }
        }.getOrDefault(emptySet())
        val missing = REQUIRED_TABLES.filter { it !in tables }
        if (missing.isNotEmpty()) {
            return Check(LayerCacheState.CORRUPT, rtreeAvailable = false, reason = "缺少表 $missing")
        }
        // 残留虚拟表条目守卫：CREATE VIRTUAL TABLE ... rtree 失败可能在 sqlite_master 留下
        // feature_rtree 但没有 shadow 表（feature_rtree_node 等）。老版本 SQLite 的
        // quick_check 查不出（设备 3.28 实测返回 ok），新版本会直接报错 → 一律按损坏重建。
        if (TABLE_RTREE in tables && "${TABLE_RTREE}_node" !in tables) {
            return Check(
                LayerCacheState.CORRUPT,
                rtreeAvailable = false,
                reason = "残留虚拟表条目 $TABLE_RTREE（缺 shadow 表）"
            )
        }
        val metaRtree = readMeta(db, META_RTREE) == "1"
        val rtreeTableExists = TABLE_RTREE in tables
        val rtree = metaRtree && rtreeTableExists
        val reason = if (metaRtree && !rtreeTableExists) "meta.rtree=1 但 $TABLE_RTREE 不存在，按降级处理" else null
        return Check(LayerCacheState.OK, rtreeAvailable = rtree, reason = reason)
    }

    fun readMeta(db: SQLiteDatabase, key: String): String? =
        runCatching {
            db.rawQuery("SELECT v FROM $TABLE_META WHERE k = ?", arrayOf(key)).use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()

    fun writeMeta(db: SQLiteDatabase, key: String, value: String) {
        try {
            db.execSQL("INSERT OR REPLACE INTO $TABLE_META(k, v) VALUES(?, ?)", arrayOf<Any>(key, value))
        } catch (_: SQLiteException) {
            // meta 写失败不影响业务（只影响降级标记），不向上抛
        }
    }
}
