package com.example.xiaofucamera.data.store

/**
 * 主库 DDL 模板（schema_version=1，定稿纸面 §2）。
 *
 * 纯文本生成（无 Android 依赖），JVM 单测钉死：
 * - T-D01 建库幂等：全部语句 `IF NOT EXISTS`，重复执行不破坏；
 * - 动态件只有 `feat_<lid>`（按固定模板生成，T-D15 列名=c_<field_id>）。
 */
object MainDbSchema {

    const val SCHEMA_VERSION = 1

    /** 打开库后按序执行的固定 DDL（全部幂等）。 */
    val FIXED_DDL: List<String> = listOf(
        // 工程级 KV：schema_version/app_version/project_name/crs_epsg/created_at/last_opened_at/批量进度批号
        """CREATE TABLE IF NOT EXISTS meta (
             key TEXT PRIMARY KEY,
             value TEXT NOT NULL
           )""",
        """CREATE TABLE IF NOT EXISTS layer (
             layer_id INTEGER PRIMARY KEY,
             name TEXT NOT NULL UNIQUE,
             geom_type TEXT NOT NULL,
             srid INTEGER NOT NULL DEFAULT 4490,
             name_field TEXT,
             sort INTEGER NOT NULL DEFAULT 0,
             visible INTEGER NOT NULL DEFAULT 1,
             created_at TEXT NOT NULL,
             source TEXT NOT NULL DEFAULT 'import'
           )""",
        """CREATE TABLE IF NOT EXISTS field_def (
             field_id INTEGER PRIMARY KEY,
             layer_id INTEGER NOT NULL REFERENCES layer(layer_id),
             name TEXT NOT NULL,
             alias TEXT,
             type TEXT NOT NULL,
             length INTEGER,
             required INTEGER NOT NULL DEFAULT 0,
             default_value TEXT,
             dict_id INTEGER,
             ord INTEGER NOT NULL DEFAULT 0,
             UNIQUE(layer_id, name)
           )""",
        """CREATE TABLE IF NOT EXISTS dict (
             dict_id INTEGER PRIMARY KEY,
             layer_id INTEGER REFERENCES layer(layer_id),
             code TEXT NOT NULL,
             label TEXT NOT NULL,
             ord INTEGER NOT NULL DEFAULT 0,
             UNIQUE(dict_id, code)
           )""",
        """CREATE TABLE IF NOT EXISTS seq (
             layer_id INTEGER PRIMARY KEY REFERENCES layer(layer_id),
             next_id INTEGER NOT NULL,
             max_used_id INTEGER NOT NULL
           )""",
        """CREATE TABLE IF NOT EXISTS photo_ref (
             photo_id INTEGER PRIMARY KEY,
             layer_id INTEGER NOT NULL,
             fid INTEGER NOT NULL,
             rel_path TEXT NOT NULL,
             taken_at TEXT,
             created_at TEXT NOT NULL
           )""",
        """CREATE TABLE IF NOT EXISTS rule (
             rule_id INTEGER PRIMARY KEY,
             layer_id INTEGER NOT NULL REFERENCES layer(layer_id),
             type TEXT NOT NULL,
             target TEXT,
             expression TEXT,
             message TEXT,
             enabled INTEGER NOT NULL DEFAULT 1
           )""",
        """CREATE TABLE IF NOT EXISTS audit (
             audit_id INTEGER PRIMARY KEY,
             ts TEXT NOT NULL,
             op TEXT NOT NULL,
             layer_id INTEGER,
             fid INTEGER,
             jonyid INTEGER,
             detail TEXT,
             app_version TEXT,
             device TEXT
           )""",
        """CREATE TABLE IF NOT EXISTS backup_log (
             backup_id INTEGER PRIMARY KEY,
             ts TEXT NOT NULL,
             kind TEXT NOT NULL,
             target_path TEXT,
             result TEXT,
             db_pages INTEGER
           )""",
    )

    /** 固定索引（幂等）。 */
    val FIXED_INDEX_DDL: List<String> = listOf(
        "CREATE INDEX IF NOT EXISTS ix_photo ON photo_ref(layer_id, fid)",
        "CREATE INDEX IF NOT EXISTS ix_audit_ts ON audit(ts)",
    )

    /**
     * 每图层要素表 DDL（固定模板，拍板 T-D02 合表）。
     * 属性列 = c_<field_id>（拍板 T-D01），列名只由 field_id 生成——业务名查 field_def 还原。
     *
     * @param bboxFallback true = 设备无 rtree 时的降级形态：加 bbox 复合索引；
     *   bbox 四列**恒加**（rtree 触发器需要 new.minx 等喂值，且两形态查询断言同集）。
     */
    fun featureTableDdl(layerId: Long, columns: List<FeatureColumn>, bboxFallback: Boolean): List<String> {
        val table = "feat_$layerId"
        val colDefs = columns.joinToString(",\n  ") { "c_${it.fieldId} ${it.sqlType}" }
        val base = """CREATE TABLE IF NOT EXISTS $table (
  fid INTEGER PRIMARY KEY,
  jonyid INTEGER NOT NULL,
  geom BLOB NOT NULL,
  ${if (columns.isEmpty()) "" else colDefs + ","}
  minx REAL NOT NULL DEFAULT 0,
  maxx REAL NOT NULL DEFAULT 0,
  miny REAL NOT NULL DEFAULT 0,
  maxy REAL NOT NULL DEFAULT 0,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
)"""
        val list = mutableListOf(base)
        list += "CREATE UNIQUE INDEX IF NOT EXISTS ux_${layerId}_jonyid ON $table(jonyid)"
        if (bboxFallback) {
            list += "CREATE INDEX IF NOT EXISTS ix_${layerId}_bbox ON $table(minx, maxx, miny, maxy)"
        }
        return list
    }

    /** feat_<lid> 属性列（列名=c_<field_id>，类型由 field_def.type 映射）。 */
    data class FeatureColumn(val fieldId: Long, val sqlType: String)

    /** field_def.type → SQLite 列类型（TEXT/INTEGER/REAL/DATE 按 TEXT 存 ISO）。 */
    fun sqlTypeOf(fieldType: String): String = when (fieldType.uppercase()) {
        "INTEGER" -> "INTEGER"
        "REAL", "DOUBLE", "FLOAT" -> "REAL"
        else -> "TEXT"
    }

    /**
     * 视口 WHERE 片段（T-D05：rtree 与 bbox 降级**同一断言集**，纯函数 JVM 单测）。
     * 语义：要素 bbox 与查询 bbox 相交（要素含于视口即命中）。
     * rtree 形态 = JOIN 虚表（minx<=qMaxX AND maxx>=qMinX AND miny<=qMaxY AND maxy>=qMinY）；
     * bbox 形态 = 直接列比较；无 bbox 列（老库）= 全表。
     */
    fun viewportWhere(useRtree: Boolean, table: String, hasBboxColumns: Boolean): String = when {
        useRtree -> "JOIN rtree_$table ON rtree_$table.id=$table.fid " +
            "WHERE rtree_$table.minx<=? AND rtree_$table.maxx>=? AND rtree_$table.miny<=? AND rtree_$table.maxy>=?"
        hasBboxColumns -> "WHERE $table.minx<=? AND $table.maxx>=? AND $table.miny<=? AND $table.maxy>=?"
        else -> "WHERE 1=1"
    }

    /** WHERE 里是否带 ?（决定参数绑定顺序；rtree/bbox 同序：maxLon,minLon,maxLat,minLat）。 */
    fun viewportWhereHasArgs(where: String): Boolean = where.contains("?")
}
