package com.example.xiaofucamera.data.store

import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import java.io.Closeable
import java.io.File

/**
 * 主库 Android 真实现（android.database.sqlite；JVM 无 sqlite-jdbc，逻辑测走假
 * [MainDbApi]，真 SQLite 行为按 2a-2 同策略靠模拟器/真机实跑——d006 L-04~L-11 先例）。
 *
 * 打开动作：FIXED_DDL（全部幂等）→ rtree 探测 → integrity_check（快速）→ user_version。
 * WAL 真机验证项：`PRAGMA journal_mode=WAL` 失败（FUSE 异常）按回退 journal 继续
 * （d010 探针：模拟器 A10/A11 FUSE 上 WAL 全过；真机列 V-1/V-2）。
 */
class ProjectDb private constructor(
    private val db: SQLiteDatabase,
    val dbFile: File,
) : MainDbApi, Closeable {

    private var bboxFallback = false

    companion object {
        const val TAG = "XC_MainDb"

        fun open(dbFile: File, schemaVersion: Int = MainDbSchema.SCHEMA_VERSION): ProjectDb {
            val parent = dbFile.parentFile
            if (parent != null && !parent.isDirectory) parent.mkdirs()
            val db = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
            // PRAGMA 基线（定稿 §2）。
            // ⚠️ 12-23 真机实证（PLR-AL30/A12 探针 T8，d011/V-Fallback）：**华为框架拒收
            // PRAGMA-via-execSQL**（报 "Queries can be performed using ... rawQuery methods
            // only, (OS error - 2)"，通图系源码同样走 rawQuery/Config 路线避开）——
            // PRAGMA 一律走 rawQuery，execSQL 只留 DDL/DML/VACUUM。
            db.rawQuery("PRAGMA busy_timeout=30000", null).use { it.moveToFirst() }
            db.rawQuery("PRAGMA foreign_keys=ON", null).use { it.moveToFirst() }
            runCatching {
                db.rawQuery("PRAGMA journal_mode=WAL", null).use { it.moveToFirst() }
            }.onFailure { e ->
                // FUSE 上 WAL 异常 → 回退默认 journal（真机验证项，不硬失败）
                Log.w(TAG, "journal_mode=WAL 失败，回退默认 journal：${e.message}")
            }
            // 固定 DDL（幂等）
            for (ddl in MainDbSchema.FIXED_DDL) db.execSQL(ddl)
            for (ddl in MainDbSchema.FIXED_INDEX_DDL) db.execSQL(ddl)
            val opened = ProjectDb(db, dbFile)
            // rtree 探测（d006 先例：设备 SQLite 3.28 无 rtree → bbox 降级）
            val rtree = runCatching {
                db.rawQuery("SELECT sqlite_compileoption_used('RTREE')", null).use { c ->
                    c.moveToFirst() && c.getInt(0) == 1
                }
            }.getOrDefault(false)
            opened.bboxFallback = !rtree
            if (!rtree) Log.i(TAG, "设备 SQLite 无 RTREE 编译项 → 空间索引降级 bbox")
            // integrity_check（快速；异常不阻断打开——坏库恢复走上层编排）
            val check = opened.integrityCheck()
            if (check != "ok") {
                Log.e(TAG, "integrity_check 非-ok：$check（上层编排走备份恢复）")
            }
            // user_version：新库钉版本；老库高于本版 → 拒绝打开（防降级写坏）
            val uv = db.version
            when {
                uv == 0 -> db.version = schemaVersion
                uv > schemaVersion -> {
                    db.close()
                    throw IllegalStateException("主库 schema 版本($uv) 高于本应用($schemaVersion)，拒绝打开")
                }
            }
            return opened
        }
    }

    override fun rtreeAvailable(): Boolean = !bboxFallback

    override fun getMeta(key: String): String? =
        db.rawQuery("SELECT value FROM meta WHERE key=?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }

    override fun setMeta(key: String, value: String) {
        // A10/API29（SQLite 3.22）兼容：UPSERT（ON CONFLICT DO UPDATE）需 SQLite ≥3.24，
        // 在 Android 10 上报 near "ON" syntax error（V-1 真机实证）。meta 仅 key/value 两列，
        // INSERT OR REPLACE 语义等价（key 为主键）。
        db.execSQL("INSERT OR REPLACE INTO meta(key,value) VALUES(?,?)", arrayOf(key, value))
    }

    override fun registerLayer(
        name: String,
        geomType: String,
        nameField: String?,
        source: String,
        fields: List<FieldDefRow>,
        createdAt: String,
    ): Long {
        db.beginTransaction()
        try {
            val existing = findLayerByName(name)
            if (existing != null) {
                db.endTransaction()
                return existing.layerId
            }
            db.execSQL(
                "INSERT INTO layer(name,geom_type,srid,name_field,created_at,source) VALUES(?,?,4490,?,?,?)",
                arrayOf(name, geomType, nameField, createdAt, source),
            )
            val layerId = db.rawQuery("SELECT last_insert_rowid()", null).use { c ->
                c.moveToFirst(); c.getLong(0)
            }
            // feat_<lid> 动态建表（固定模板；列名 c_<field_id>，拍板 T-D01/T-D02）
            val columns = fields.map { MainDbSchema.FeatureColumn(it.fieldId, MainDbSchema.sqlTypeOf(it.type)) }
            for (ddl in MainDbSchema.featureTableDdl(layerId, columns, bboxFallback)) db.execSQL(ddl)
            if (!bboxFallback) {
                // rtree 虚表 + 三触发器（插/删/改同步；d006 bbox 降级路径已验证设备形态）
                db.execSQL("CREATE VIRTUAL TABLE rtree_$layerId USING rtree(id, minx, maxx, miny, maxy)")
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS trg_${layerId}_i AFTER INSERT ON feat_$layerId BEGIN " +
                        "INSERT INTO rtree_$layerId(id,minx,maxx,miny,maxy) " +
                        "VALUES(new.fid,new.minx,new.maxx,new.miny,new.maxy); END"
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS trg_${layerId}_d AFTER DELETE ON feat_$layerId BEGIN " +
                        "DELETE FROM rtree_$layerId WHERE id=old.fid; END"
                )
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS trg_${layerId}_u AFTER UPDATE ON feat_$layerId BEGIN " +
                        "DELETE FROM rtree_$layerId WHERE id=old.fid; " +
                        "INSERT INTO rtree_$layerId(id,minx,maxx,miny,maxy) " +
                        "VALUES(new.fid,new.minx,new.maxx,new.miny,new.maxy); END"
                )
            }
            // field_def 写入
            for (f in fields) {
                db.execSQL(
                    "INSERT INTO field_def(field_id,layer_id,name,alias,type,length,required,default_value,ord) " +
                        "VALUES(?,?,?,?,?,?,?,?,?)",
                    arrayOf(f.fieldId, layerId, f.name, f.alias, f.type, f.length, if (f.required) 1 else 0, f.defaultValue, f.ord),
                )
            }
            db.setTransactionSuccessful()
            db.endTransaction()
            Log.i(TAG, "主库图层注册：$name → layer_id=$layerId（${fields.size} 字段，bboxFallback=$bboxFallback）")
            return layerId
        } catch (e: Exception) {
            runCatching { db.endTransaction() }
            throw e
        }
    }

    override fun listLayers(): List<LayerRow> =
        db.rawQuery("SELECT layer_id,name,geom_type,srid,name_field,created_at,source FROM layer ORDER BY layer_id", null)
            .use { c -> rowsOf(c) { r -> LayerRow(r[0] as Long, r[1] as String, r[2] as String, (r[3] as Long).toInt(), r[4] as String?, r[5] as String, r[6] as String) } }

    override fun findLayerByName(name: String): LayerRow? =
        db.rawQuery("SELECT layer_id,name,geom_type,srid,name_field,created_at,source FROM layer WHERE name=?", arrayOf(name))
            .use { c -> if (c.moveToFirst()) { val r = List(c.columnCount) { i -> typedValue(c, i) }; LayerRow(r[0] as Long, r[1] as String, r[2] as String, (r[3] as Long).toInt(), r[4] as String?, r[5] as String, r[6] as String) } else null }

    override fun deleteLayer(layerId: Long) {
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM field_def WHERE layer_id=?", arrayOf(layerId))
            db.execSQL("DELETE FROM seq WHERE layer_id=?", arrayOf(layerId))
            db.execSQL("DELETE FROM photo_ref WHERE layer_id=?", arrayOf(layerId))
            db.execSQL("DELETE FROM layer WHERE layer_id=?", arrayOf(layerId))
            db.execSQL("DROP TABLE IF EXISTS feat_$layerId")
            db.execSQL("DROP TABLE IF EXISTS rtree_$layerId")
            db.setTransactionSuccessful()
            db.endTransaction()
        } catch (e: Exception) {
            runCatching { db.endTransaction() }
            throw e
        }
    }

    override fun listFieldDefs(layerId: Long): List<FieldDefRow> =
        db.rawQuery(
            "SELECT field_id,name,alias,type,length,required,default_value,ord,dict_id FROM field_def WHERE layer_id=? ORDER BY ord",
            arrayOf(layerId.toString()),
        ).use { c ->
            rowsOf(c) { r ->
                FieldDefRow(
                    fieldId = r[0] as Long,
                    name = r[1] as String,
                    alias = r[2] as String?,
                    type = r[3] as String,
                    length = (r[4] as Long?)?.toInt(),
                    required = (r[5] as Long) == 1L,
                    defaultValue = r[6] as String?,
                    ord = (r[7] as Long).toInt(),
                    dictId = (r[8] as Long?),
                )
            }
        }

    override fun insertFeatureBatch(
        layerId: Long,
        rows: List<FeatureInsert>,
        columns: List<MainDbSchema.FeatureColumn>,
        bboxFallback: Boolean,
    ): Int {
        val table = "feat_$layerId"
        val colNames = buildList {
            add("jonyid"); add("geom"); add("created_at"); add("updated_at")
            columns.forEach { add("c_${it.fieldId}") }
            add("minx"); add("maxx"); add("miny"); add("maxy") // bbox 列恒加（rtree 触发器喂值/降级索引）
        }
        val placeholders = colNames.joinToString(",") { "?" }
        val sql = "INSERT INTO $table(${colNames.joinToString(",")}) VALUES($placeholders)"
        var inserted = 0
        val stmt = db.compileStatement(sql)
        for (row in rows) {
            stmt.clearBindings()
            var i = 1
            stmt.bindLong(i++, row.jonyid)
            stmt.bindBlob(i++, row.geom)
            stmt.bindString(i++, row.createdAt)
            stmt.bindString(i++, row.updatedAt)
            for (col in columns) {
                val v = row.attrs[col.fieldId]
                if (v == null) stmt.bindNull(i++) else stmt.bindString(i++, v)
            }
            // bbox 列恒绑（rtree 触发器喂值 / 降级索引）；缺失按 0 域（调用方保证 ShpImporter 已填）
            val b = row.bbox ?: doubleArrayOf(0.0, 0.0, 0.0, 0.0)
            stmt.bindDouble(i++, b[0]); stmt.bindDouble(i++, b[1])
            stmt.bindDouble(i++, b[2]); stmt.bindDouble(i++, b[3])
            stmt.executeInsert()
            inserted++
        }
        return inserted
    }

    override fun countFeatures(layerId: Long): Int {
        db.rawQuery("SELECT COUNT(*) FROM feat_$layerId", null).use { c ->
            c.moveToFirst(); return c.getInt(0)
        }
    }

    override fun queryViewport(
        layerId: Long,
        minLon: Double,
        minLat: Double,
        maxLon: Double,
        maxLat: Double,
        limit: Int,
        offset: Int,
    ): List<FeatureRow> = queryViewportRows(layerId, minLon, minLat, maxLon, maxLat, limit, offset, null)

    /**
     * keyset 分页（Q-PERF-05 甲）：`fid > afterFid ORDER BY fid LIMIT n`（rowid 范围扫描，
     * 无 OFFSET 深翻页成本；1M 实测 0.006s vs OFFSET 尾部 0.198s）。
     * 过滤条件与 rtree/bbox 降级形态同 [queryViewport]。
     */
    override fun queryViewportAfterFid(
        layerId: Long,
        minLon: Double,
        minLat: Double,
        maxLon: Double,
        maxLat: Double,
        limit: Int,
        afterFid: Long,
    ): List<FeatureRow> = queryViewportRows(layerId, minLon, minLat, maxLon, maxLat, limit, 0, afterFid)

    private fun queryViewportRows(
        layerId: Long,
        minLon: Double,
        minLat: Double,
        maxLon: Double,
        maxLat: Double,
        limit: Int,
        offset: Int,
        afterFid: Long?,
    ): List<FeatureRow> {
        val table = "feat_$layerId"
        val defs = listFieldDefs(layerId)
        val colList = (listOf("fid", "jonyid", "geom") + defs.map { "c_${it.fieldId}" }).joinToString(",")
        // rtree（虚表存在）优先；bbox 降级两形态 SQL 同语义（T-D05 设备侧断言同集）
        val useRtree = runCatching {
            db.rawQuery("SELECT 1 FROM sqlite_master WHERE name='rtree_$layerId'", null).use { c -> c.moveToFirst() }
        }.getOrDefault(false)
        val baseWhere = MainDbSchema.viewportWhere(useRtree, table, tableHasBbox(table))
        val baseArgs = if (MainDbSchema.viewportWhereHasArgs(baseWhere)) {
            // 同序：maxLon, minLon, maxLat, minLat（rtree/bbox 两形态一致，T-D05）
            arrayOf(maxLon.toString(), minLon.toString(), maxLat.toString(), minLat.toString())
        } else emptyArray()
        val where: String
        val args: Array<String>
        val tail: String
        if (afterFid != null) {
            where = "$baseWhere AND $table.fid > ?"
            args = baseArgs + afterFid.toString()
            tail = "ORDER BY $table.fid LIMIT $limit"
        } else {
            where = baseWhere
            args = baseArgs
            tail = "ORDER BY $table.fid LIMIT $limit OFFSET $offset"
        }
        val sql = "SELECT $colList FROM $table $where $tail"
        return db.rawQuery(sql, args).use { c ->
            val out = ArrayList<FeatureRow>()
            while (c.moveToNext()) {
                val attrs = HashMap<Long, String?>()
                for (i in defs.indices) {
                    // G1 收口：属性列一律按文本读（getString 对 INTEGER/REAL 也返回十进制文本），
                    // 避免 typedValue 返回 Long/Double 后在 `as String?` 处 ClassCastException。
                    val ci = 3 + i
                    attrs[defs[i].fieldId] = if (c.isNull(ci)) null else c.getString(ci)
                }
                out += FeatureRow(c.getLong(0), c.getLong(1), c.getBlob(2), attrs)
            }
            out
        }
    }

    override fun findFeatureByJonyId(layerId: Long, jonyid: Long): FeatureRow? {
        val table = "feat_$layerId"
        val defs = listFieldDefs(layerId)
        val colList = (listOf("fid", "jonyid", "geom") + defs.map { "c_${it.fieldId}" }).joinToString(",")
        return db.rawQuery("SELECT $colList FROM $table WHERE jonyid=? LIMIT 1", arrayOf(jonyid.toString())).use { c ->
            if (!c.moveToFirst()) return@use null
            val attrs = HashMap<Long, String?>()
            for (i in defs.indices) {
                val ci = 3 + i
                attrs[defs[i].fieldId] = if (c.isNull(ci)) null else c.getString(ci)
            }
            FeatureRow(c.getLong(0), c.getLong(1), c.getBlob(2), attrs)
        }
    }

    override fun deleteFeatureByJonyId(layerId: Long, jonyid: Long): Boolean {
        // 普通 DELETE（A10 SQLite 3.22 兼容：不引入 RETURNING / UPSERT 等新语法）。
        // rtree 由 trg_<lid>_d（AFTER DELETE）同步；bbox 降级形态直接删行即可（索引列在行上）。
        // 影响行数用 compileStatement.executeUpdateDelete()（同语句同连接，不依赖 changes() 连接一致性）。
        val stmt = db.compileStatement("DELETE FROM feat_$layerId WHERE jonyid=?")
        try {
            stmt.bindLong(1, jonyid)
            return stmt.executeUpdateDelete() > 0
        } finally {
            runCatching { stmt.close() }
        }
    }

    override fun updateFeatureAttr(
        layerId: Long,
        jonyid: Long,
        fieldId: Long,
        value: String?,
        updatedAt: String,
    ): Boolean {
        // 阶段 3 G1：只写 c_<fieldId> + updated_at（fid/jonyid/geom/bbox/created_at 恒不动）。
        // A10/API29 兼容：普通 UPDATE + compileStatement.executeUpdateDelete()（无 UPSERT/RETURNING/PRAGMA）。
        // 列类型按 field_def.type 映射（INTEGER→bindLong / REAL→bindDouble / 其余 bindString），
        // 与建表时 MainDbSchema.sqlTypeOf 同一来源；字段不在本层定义 → 零变化返回 false。
        val def = listFieldDefs(layerId).firstOrNull { it.fieldId == fieldId } ?: return false
        val sqlType = MainDbSchema.sqlTypeOf(def.type)
        val stmt = db.compileStatement(
            "UPDATE feat_$layerId SET c_$fieldId=?, updated_at=? WHERE jonyid=?"
        )
        try {
            if (value == null) {
                stmt.bindNull(1)
            } else {
                when (sqlType) {
                    "INTEGER" -> stmt.bindLong(1, value.toLongOrNull() ?: return false)
                    "REAL" -> stmt.bindDouble(1, value.toDoubleOrNull() ?: return false)
                    else -> stmt.bindString(1, value)
                }
            }
            stmt.bindString(2, updatedAt)
            stmt.bindLong(3, jonyid)
            return stmt.executeUpdateDelete() > 0
        } finally {
            runCatching { stmt.close() }
        }
    }

    override fun listDict(dictId: Long): List<DictEntryRow> =
        db.rawQuery(
            "SELECT dict_id,code,label,ord FROM dict WHERE dict_id=? ORDER BY ord",
            arrayOf(dictId.toString()),
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(DictEntryRow(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3)))
                }
            }
        }

    private fun tableHasBbox(table: String): Boolean =
        db.rawQuery("PRAGMA table_info($table)", null).use { c ->
            val names = buildList { while (c.moveToNext()) add(c.getString(1)) }
            names.containsAll(listOf("minx", "maxx", "miny", "maxy"))
        }

    override fun readSeq(layerId: Long): SeqRow? =
        db.rawQuery("SELECT next_id,max_used_id FROM seq WHERE layer_id=?", arrayOf(layerId.toString())).use { c ->
            if (c.moveToFirst()) SeqRow(c.getLong(0), c.getLong(1)) else null
        }

    override fun writeSeq(layerId: Long, nextId: Long, maxUsedId: Long) {
        // A10/API29（SQLite 3.22）兼容：同上，用 INSERT OR REPLACE 替代 UPSERT
        // （seq 仅 layer_id/next_id/max_used_id 三列，layer_id 为主键，语义等价）。
        db.execSQL(
            "INSERT OR REPLACE INTO seq(layer_id,next_id,max_used_id) VALUES(?,?,?)",
            arrayOf(layerId.toString(), nextId.toString(), maxUsedId.toString()),
        )
    }

    override fun insertAudit(entry: AuditEntry): Long {
        db.execSQL(
            "INSERT INTO audit(ts,op,layer_id,fid,jonyid,detail,app_version,device) VALUES(?,?,?,?,?,?,?,?)",
            arrayOf(
                entry.ts, entry.op, entry.layerId, entry.fid, entry.jonyid,
                entry.detail, entry.appVersion, entry.device,
            ),
        )
        return db.rawQuery("SELECT last_insert_rowid()", null).use { c -> c.moveToFirst(); c.getLong(0) }
    }

    override fun listAudit(layerId: Long, op: String?): List<AuditEntry> {
        val sql = if (op == null) {
            "SELECT ts,op,layer_id,fid,jonyid,detail,app_version,device FROM audit WHERE layer_id=? ORDER BY audit_id"
        } else {
            "SELECT ts,op,layer_id,fid,jonyid,detail,app_version,device FROM audit WHERE layer_id=? AND op=? ORDER BY audit_id"
        }
        val args = if (op == null) arrayOf(layerId.toString()) else arrayOf(layerId.toString(), op)
        return db.rawQuery(sql, args).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        AuditEntry(
                            ts = c.getString(0),
                            op = c.getString(1),
                            layerId = if (c.isNull(2)) null else c.getLong(2),
                            fid = if (c.isNull(3)) null else c.getLong(3),
                            jonyid = if (c.isNull(4)) null else c.getLong(4),
                            detail = if (c.isNull(5)) null else c.getString(5),
                            appVersion = if (c.isNull(6)) null else c.getString(6),
                            device = if (c.isNull(7)) null else c.getString(7),
                        )
                    )
                }
            }
        }
    }

    override fun readFeatureBbox(layerId: Long, jonyid: Long): DoubleArray? =
        db.rawQuery(
            "SELECT minx,maxx,miny,maxy FROM feat_$layerId WHERE jonyid=? LIMIT 1",
            arrayOf(jonyid.toString()),
        ).use { c ->
            if (!c.moveToFirst()) null
            else doubleArrayOf(c.getDouble(0), c.getDouble(1), c.getDouble(2), c.getDouble(3))
        }

    override fun integrityCheck(): String =
        db.rawQuery("PRAGMA integrity_check", null).use { c ->
            if (c.moveToFirst()) c.getString(0) ?: "error" else "error"
        }

    override fun vacuumInto(targetPath: String): Long {
        // A10/API29（SQLite 3.22）兼容：VACUUM INTO 需 SQLite ≥3.27（V-1 真机实证
        // near "INTO": syntax error）。≥3.27 走原路；<3.27 走文件级兜底。
        if (sqliteVersionAtLeast(3, 27)) {
            db.execSQL("VACUUM INTO ?", arrayOf(targetPath))
            return File(targetPath).length() / 1024 // 近似页数（页大小未知时以 KB 报告，backup_log 口径）
        }
        // 兜底（A10）：WAL TRUNCATE checkpoint 把已提交数据全部并入主文件 → 整文件拷贝 →
        // 副本切 journal_mode=DELETE（桌面端单文件直读，不依赖 -wal/-shm 侧车）→ 清侧车。
        // 调用方持 vectorWorkMutex / 无并发写（导出与迁移均在静默窗口内执行）。
        db.rawQuery("PRAGMA wal_checkpoint(TRUNCATE)", null).use { it.moveToFirst() }
        dbFile.inputStream().use { ins ->
            java.io.FileOutputStream(targetPath).use { outs -> ins.copyTo(outs, 64 * 1024) }
        }
        val copy = SQLiteDatabase.openDatabase(targetPath, null, SQLiteDatabase.OPEN_READWRITE)
        try {
            copy.rawQuery("PRAGMA journal_mode=DELETE", null).use { it.moveToFirst() }
        } finally {
            copy.close()
        }
        File("$targetPath-wal").delete()
        File("$targetPath-shm").delete()
        File("$targetPath-journal").delete()
        return File(targetPath).length() / 1024
    }

    /** SQLite 版本门（A10=3.22；VACUUM INTO 需 ≥3.27）。 */
    private fun sqliteVersionAtLeast(major: Int, minor: Int): Boolean {
        val v = db.rawQuery("SELECT sqlite_version()", null).use { c ->
            if (c.moveToFirst()) c.getString(0) ?: "" else ""
        }
        val parts = v.split(".")
        val mj = parts.getOrNull(0)?.toIntOrNull() ?: 0
        val mn = parts.getOrNull(1)?.toIntOrNull() ?: 0
        return mj > major || (mj == major && mn >= minor)
    }

    override fun tableNames(): List<String> =
        db.rawQuery("SELECT name FROM sqlite_master WHERE type='table' ORDER BY name", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getString(0)) }
        }

    override fun beginTransaction() = db.beginTransaction()

    override fun endTransaction(commit: Boolean) {
        if (commit) db.setTransactionSuccessful()
        db.endTransaction()
    }

    override fun close() = db.close()

    // ---- 游标行组包（顶层工具，避免 inline 扩展 receiver 推断混淆） ----
    private fun <T> rowsOf(c: Cursor, map: (List<Any?>) -> T): List<T> {
        val out = ArrayList<T>()
        while (c.moveToNext()) {
            out += map(List(c.columnCount) { i -> typedValue(c, i) })
        }
        return out
    }

    private fun typedValue(c: Cursor, i: Int): Any? = when (c.getType(i)) {
        Cursor.FIELD_TYPE_NULL -> null
        Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
        Cursor.FIELD_TYPE_FLOAT -> c.getDouble(i)
        Cursor.FIELD_TYPE_BLOB -> c.getBlob(i)
        else -> c.getString(i)
    }
}
