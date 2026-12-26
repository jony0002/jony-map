package com.example.xiaofucamera.data.store

import java.io.Closeable

/**
 * 主库操作抽象（阶段 1）：编排逻辑（[ShpImporter]/[SeqAllocator]/迁移）只依赖本接口，
 * JVM 单测用假实现覆盖 T-D03/06/07/12/15；Android 真实现 = [ProjectDb]（android.database.sqlite，
 * 设备侧验证，与 2a-2 LayerCacheBackend 同一策略——JVM 无 sqlite-jdbc，真 SQLite 靠真机/模拟器）。
 */
interface MainDbApi : Closeable {

    // ---- meta KV（schema_version/工程信息/批量进度批号）----
    fun getMeta(key: String): String?
    fun setMeta(key: String, value: String)

    // ---- 图层注册（name_field = 业务唯一值字段名，与 JONYID 分离）----
    fun registerLayer(
        name: String,
        geomType: String,
        nameField: String?,
        source: String,
        fields: List<FieldDefRow>,
        createdAt: String,
    ): Long

    fun listLayers(): List<LayerRow>
    fun findLayerByName(name: String): LayerRow?
    fun deleteLayer(layerId: Long)

    /** field_def 视图（按 layerId；ord 升序）。 */
    fun listFieldDefs(layerId: Long): List<FieldDefRow>

    // ---- 要素（拍板 T-D02：合表 feat_<lid>；属性列 c_<field_id>）----
    fun insertFeatureBatch(
        layerId: Long,
        rows: List<FeatureInsert>,
        columns: List<MainDbSchema.FeatureColumn>,
        bboxFallback: Boolean,
    ): Int

    fun countFeatures(layerId: Long): Int

    /**
     * 按 JONYID 读单条要素（阶段 2 追加/删除写回与回读自检用）。
     * 属性列与 [queryViewport] 同口径：key=field_id，全列返回（无值 null）。
     * 未命中返回 null。
     */
    fun findFeatureByJonyId(layerId: Long, jonyid: Long): FeatureRow?

    /**
     * 按 JONYID 删单条要素（阶段 2；调用方保证在事务内）。
     * @return true = 删到了 1 行；false = 该 JONYID 不存在（零变化）。
     * 空间索引同步：真实现靠 `trg_<lid>_d` 触发器（rtree 形态）或 bbox 列（降级形态）。
     */
    fun deleteFeatureByJonyId(layerId: Long, jonyid: Long): Boolean

    /**
     * 单字段属性更新（阶段 3 G1；调用方保证在事务内）。
     * 只写 `c_<fieldId>` 与 `updated_at`；`fid/jonyid/geom/minx..maxy/created_at` 恒不动。
     * 真实现：普通 `UPDATE … WHERE jonyid=?` + `executeUpdateDelete()`（A10 SQLite 3.22 兼容，
     * 无 UPSERT/RETURNING；绑定按 `MainDbSchema.sqlTypeOf` 列类型）。
     * @return true = 更新到 1 行；false = 该 JONYID 不存在或字段列无效（零变化）。
     */
    fun updateFeatureAttr(
        layerId: Long,
        jonyid: Long,
        fieldId: Long,
        value: String?,
        updatedAt: String,
    ): Boolean

    /** 字典选项（阶段 3 G1 只读）：按 dict_id 取条目（ord 升序）。 */
    fun listDict(dictId: Long): List<DictEntryRow>

    /** 视口/按范围查询（rtree 或 bbox 降级；id 语义=fid；limit/offset 分页）。 */
    fun queryViewport(
        layerId: Long,
        minLon: Double,
        minLat: Double,
        maxLon: Double,
        maxLat: Double,
        limit: Int,
        offset: Int = 0,
    ): List<FeatureRow>

    /**
     * 视口/范围查询的 **keyset 分页**（Q-PERF-05 甲）：只返回 `fid > afterFid` 的行，
     * 按 `fid` 升序取 [limit] 条；首屏/全量首调传 `afterFid = 0`，下一页传上一页最后一行 `fid`。
     * 语义与 [queryViewport] 过滤一致（rtree/bbox 同断言），无 OFFSET 深翻页成本。
     */
    fun queryViewportAfterFid(
        layerId: Long,
        minLon: Double,
        minLat: Double,
        maxLon: Double,
        maxLat: Double,
        limit: Int,
        afterFid: Long,
    ): List<FeatureRow>

    // ---- seq（拍板 T-D03：每层独立序列，持久化、删除不复用）----
    fun readSeq(layerId: Long): SeqRow?
    fun writeSeq(layerId: Long, nextId: Long, maxUsedId: Long)

    // ---- audit（拍板 T-D05：操作级；批量导入只记一条汇总）----
    fun insertAudit(entry: AuditEntry): Long

    /** 阶段 3 R1：按层查 audit（V-FD-06 校验 IMPORT/MIGRATE 汇总存在；实现不支持时返回空表）。 */
    fun listAudit(layerId: Long, op: String? = null): List<AuditEntry> = emptyList()

    /** 阶段 3 R1：bbox 列（`[minLon,maxLon,minLat,maxLat]`；V-FD-04 降级形态校验；无行/不支持返回 null）。 */
    fun readFeatureBbox(layerId: Long, jonyid: Long): DoubleArray? = null

    // ---- 空间索引能力探测（rtree 编译项；不可用降级 bbox）----
    fun rtreeAvailable(): Boolean

    // ---- 完整性 ----
    /** `PRAGMA integrity_check` 结果；"ok" = 通过。 */
    fun integrityCheck(): String

    /** 备份：`VACUUM INTO` 目标路径；返回备份页数（失败抛异常）。 */
    fun vacuumInto(targetPath: String): Long

    // ---- 事务（假实现计数即可；真实现绑定 SQLiteDatabase）----
    fun beginTransaction()
    fun endTransaction(commit: Boolean)

    // ---- 迁移三段式（T-D14）：复制/校验/晋升由编排调用，本接口只暴露底层文件与行数 ----
    fun tableNames(): List<String>
}

// ---- 行模型 ----

/** field_def 行（field_id 不复用——发号由 [FieldIdAllocator] 走同一 seq 思路）。 */
data class FieldDefRow(
    val fieldId: Long,
    val name: String,
    val alias: String? = null,
    val type: String,
    val length: Int? = null,
    val required: Boolean = false,
    val defaultValue: String? = null,
    val ord: Int = 0,
    /** 字典引用（`field_def.dict_id`；仅 DICT 字段非空，G1 只读）。 */
    val dictId: Long? = null,
)

/** dict 表行（G1 只读；`code`/`label` 是字典码与显示值，唯一键 `(dict_id, code)`）。 */
data class DictEntryRow(
    val dictId: Long,
    val code: String,
    val label: String,
    val ord: Int = 0,
)

data class LayerRow(
    val layerId: Long,
    val name: String,
    val geomType: String,
    val srid: Int = 4490,
    val nameField: String?,
    val createdAt: String,
    val source: String,
)

/** feat_<lid> 插入行（geom=ISO WKB；attrs key=field_id，值均为 TEXT 存）。 */
data class FeatureInsert(
    val jonyid: Long,
    val geom: ByteArray,
    val attrs: Map<Long, String?>,
    val bbox: DoubleArray? = null, // [minLon,maxLon,minLat,maxLat]；bbox 降级时必填
    val createdAt: String,
    val updatedAt: String,
)

data class FeatureRow(
    val fid: Long,
    val jonyid: Long,
    val geom: ByteArray,
    val attrs: Map<Long, String?>,
)

data class SeqRow(val nextId: Long, val maxUsedId: Long)

data class AuditEntry(
    val ts: String,
    val op: String,
    val layerId: Long? = null,
    val fid: Long? = null,
    val jonyid: Long? = null,
    val detail: String? = null,
    val appVersion: String? = null,
    val device: String? = null,
)

/**
 * audit detail JSON 尺寸上限（拍板 T-D05：4KB，超限截断并记 truncated 标记）。
 * 纯逻辑，T-D12 单测覆盖。
 */
object AuditDetailPolicy {
    const val MAX_BYTES = 4 * 1024

    /** 超限截断：保留头部 + `{"truncated":true,...}` 标记，保证仍是合法 JSON 对象。 */
    fun clamp(detail: String?): String? {
        if (detail == null) return null
        val bytes = detail.toByteArray(Charsets.UTF_8)
        if (bytes.size <= MAX_BYTES) return detail
        // 按字节截到上限内（多字节字符不切半），再包一层 truncated 标记
        var keep = MAX_BYTES - 48 // 给标记留余量
        while (keep > 0) {
            val candidate = bytes.copyOfRange(0, keep).toString(Charsets.UTF_8)
            if (candidate.toByteArray(Charsets.UTF_8).size <= keep) break
            keep--
        }
        val head = bytes.copyOfRange(0, keep).toString(Charsets.UTF_8)
        // 若截断点落在 JSON 字符串内，收口引号防止结构破坏
        val safe = if (head.count { it == '"' } % 2 == 1) head + "\"" else head
        return "{\"truncated\":true,\"head\":${jsonString(safe)}}"
    }

    /** 最小 JSON 字符串转义（假实现/真实现共用）。 */
    fun jsonString(s: String): String = buildString {
        append('"')
        for (ch in s) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
            }
        }
        append('"')
    }
}
