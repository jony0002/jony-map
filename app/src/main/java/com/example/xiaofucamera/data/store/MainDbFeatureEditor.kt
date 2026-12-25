package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.core.MapCollectRules
import com.example.xiaofucamera.core.geometry.EditGeometry
import com.example.xiaofucamera.core.geometry.EditGeometryCode
import com.example.xiaofucamera.core.geometry.EditGeometryValidator
import com.example.xiaofucamera.core.geometry.GeometryCheck
import com.example.xiaofucamera.core.layer.MainDbAttrRules
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.MainDbLayerMeta

/**
 * 主库要素写回编排（阶段 2，P2-06/钉死③）——**替代** SHP 层的
 * `ShpLayerAppender`/`ShpLayerDeleter` 字节写回（SHP 双轨保留现状不动）。
 *
 * ## 单事务纪律（定稿 §3）
 *
 * ```
 * beginTransaction
 *   ├─ SeqAllocator.allocate()        // JONYID 每层独立 seq、只增、删除不复用（T-D03）
 *   ├─ insertFeatureBatch / deleteFeatureByJonyId（rtree 由 trg_<lid>_i/d 同步）
 *   ├─ meta["rev:<layerId>"] += 1     // 并发修订号（等价 SHP 指纹的"状态变则拒绝"）
 *   └─ insertAudit(op=APPEND/DELETE)  // 操作级、detail ≤4KB（T-D05）
 * endTransaction(commit)
 * ```
 *
 * - 任一步异常 → `endTransaction(false)` 回滚（seq/要素/meta/audit 全量回滚），返回 [Outcome.Rejected]；
 * - 写前 CAS：`expectRev` 与库内 `rev:<layerId>` 不等 → 拒（[EditGeometryCode.CONCURRENT_MODIFIED]）；
 * - 写后**回读自检**：追加要求 `findFeatureByJonyId` 命中且 count>0；删除要求查不到且 count 可读；
 *   自检失败不静默成功；
 * - 删除**保留照片目录**（P2-07：不替用户删照片）、**不回收 seq**（P2-01/T-D03）；
 * - 几何校验复用 [EditGeometryValidator]（块3 同一校验器：点数/自交/闭合顺时针）。
 *
 * 不依赖 Android（只吃 [MainDbApi]），JVM 用 [FakeMainDb] 可测 T-P2-04~14。
 */
class MainDbFeatureEditor(
    private val db: MainDbApi,
    private val appVersion: String = "?",
    private val device: String = "?",
    private val now: () -> String = { java.time.OffsetDateTime.now().toString() },
) {

    sealed class Outcome {
        /** 追加成功：新 JONYID、层要素总数、业务名值（手绘不填业务字段 → null）。 */
        data class Appended(val jonyid: Long, val featureCount: Int, val nameValue: String?) : Outcome()

        /** 删除成功：层要素总数、被删行 fid 与业务名值（取证日志用）。 */
        data class Deleted(val featureCount: Int, val deletedFid: Long?, val deletedName: String?) : Outcome()

        /** 属性更新成功（阶段 3 G1）：jonyid、字段 id/名、写入的规范值（null = 清空）。 */
        data class Updated(
            val jonyid: Long,
            val fieldId: Long,
            val fieldName: String,
            val newValue: String?,
        ) : Outcome()

        data class Rejected(val error: EditGeometry) : Outcome()
    }

    /**
     * 追加 1 条手绘要素（点/线/面）。
     *
     * @param layerId 目标层 `layer.layer_id`（来自 `MapLayer.mainDbMeta.layerId`，不靠层名反查）
     * @param expectRev 内存层加载时的修订号（`MapLayer.mainDbMeta.rev`）；库内已变 → 拒
     * @param nameField 业务名称字段（仅用于回读 nameValue；缺失不要求，P2-03）
     */
    fun append(
        layerId: Long,
        expectRev: Long,
        nameField: String?,
        type: FeatureType,
        points: List<GeoCoordinate>,
    ): Outcome {
        val layer = db.listLayers().firstOrNull { it.layerId == layerId }
            ?: return reject(EditGeometryCode.NOT_COLLECTABLE, "主库图层不存在（只读）")
        // 可采复核（P2-03）：几何类型/坐标系只读置灰规则同采集选层
        MapCollectRules.mainDbBlockReason(layer.geomType, layer.srid)?.let { reason ->
            return reject(EditGeometryCode.NOT_COLLECTABLE, reason)
        }
        // 阶段 3 R1（Q-FD-08）：迁移半成品层不可编（offset 非空，迁移/校验完成前）
        if (ShpImporter.isIncomplete(db, layerId)) {
            return reject(EditGeometryCode.NOT_COLLECTABLE, MapCollectRules.HINT_MAINDB_INCOMPLETE)
        }
        val expectedType = when (layer.geomType.trim().uppercase()) {
            "POINT" -> FeatureType.POINT
            "LINE" -> FeatureType.LINE
            "POLYGON" -> FeatureType.POLYGON
            else -> return reject(EditGeometryCode.NOT_COLLECTABLE, "不支持的几何类型（只读）")
        }
        // 几何校验（与 SHP 同一校验器：类型匹配/点数/零长度/自交/面闭合顺时针）
        val checked = when (val check = EditGeometryValidator.validate(type, points, expectedType)) {
            is GeometryCheck.Rejected -> return Outcome.Rejected(check.error)
            is GeometryCheck.Ok -> check.points
        }
        if (checked.isEmpty()) return reject(EditGeometryCode.EMPTY, "空几何：请在地图上落点")
        val geom = WkbCodec.encode(type, checked)
            ?: return reject(EditGeometryCode.FIELD_INVALID, "几何编码失败")

        val defs = db.listFieldDefs(layerId)
        val columns = defs.map { MainDbSchema.FeatureColumn(it.fieldId, MainDbSchema.sqlTypeOf(it.type)) }
        val bbox = bboxOf(checked) // [minLon,maxLon,minLat,maxLat]（FeatureInsert 约定）
        val revKey = MainDbLayerMeta.revMetaKey(layerId)
        val curRev = db.getMeta(revKey)?.toLongOrNull() ?: 0L
        if (curRev != expectRev) {
            return reject(
                EditGeometryCode.CONCURRENT_MODIFIED,
                "图层已被其他操作修改（rev=$curRev，内存=$expectRev），请刷新后重试",
            )
        }
        val ts = now()
        // 手绘追加不填业务字段（attrs 全 null；nameField 留空 → 显示 JONYID，P2-03/P2-09）
        val attrs = HashMap<Long, String?>()
        var jonyid = 0L
        db.beginTransaction()
        try {
            // JONYID：每层独立 seq，只增；allocate 与插入同事务（回滚 = seq 不推进）
            jonyid = SeqAllocator(db, layerId).allocate()
            val row = FeatureInsert(
                jonyid = jonyid,
                geom = geom,
                attrs = attrs,
                bbox = bbox,
                createdAt = ts,
                updatedAt = ts,
            )
            val inserted = db.insertFeatureBatch(layerId, listOf(row), columns, !db.rtreeAvailable())
            if (inserted != 1) throw IllegalStateException("insertFeatureBatch 返回 $inserted")
            db.setMeta(revKey, (curRev + 1).toString())
            val detail = "{\"jonyid\":$jonyid,\"type\":\"${type.name}\",\"rev\":${curRev + 1}," +
                "\"source\":\"hand-draw\",\"points\":${checked.size}}"
            db.insertAudit(
                AuditEntry(
                    ts = ts,
                    op = OP_APPEND,
                    layerId = layerId,
                    fid = null,
                    jonyid = jonyid,
                    detail = AuditDetailPolicy.clamp(detail),
                    appVersion = appVersion,
                    device = device,
                )
            )
            db.endTransaction(true)
        } catch (e: Exception) {
            runCatching { db.endTransaction(false) }
            return reject(EditGeometryCode.IO_ERROR, "写入失败：${e.message ?: e.javaClass.simpleName}")
        }
        // 写后回读自检（不静默成功）
        val stored = runCatching { db.findFeatureByJonyId(layerId, jonyid) }.getOrNull()
        val count = runCatching { db.countFeatures(layerId) }.getOrDefault(-1)
        if (stored == null || count <= 0) {
            return reject(EditGeometryCode.IO_ERROR, "写入后回读自检失败（JONY$jonyid 未落库）")
        }
        val nameValue = nameField?.takeIf { it.isNotBlank() }?.let { field ->
            val fieldId = defs.firstOrNull { it.name == field }?.fieldId ?: return@let null
            stored.attrs[fieldId]
        }
        return Outcome.Appended(jonyid = jonyid, featureCount = count, nameValue = nameValue)
    }

    /**
     * 按 JONYID 删除 1 条要素（P2-10：不按 featureIndex，防内存列表错位误删）。
     * seq 不动（删除不复用）；照片目录保留（P2-07）；audit 记取证摘要。
     */
    fun delete(
        layerId: Long,
        expectRev: Long,
        jonyid: Long,
    ): Outcome {
        val layer = db.listLayers().firstOrNull { it.layerId == layerId }
            ?: return reject(EditGeometryCode.NOT_COLLECTABLE, "主库图层不存在（只读）")
        // 阶段 3 R1（Q-FD-08）：迁移半成品层不可编/不可删（offset 非空）
        if (ShpImporter.isIncomplete(db, layerId)) {
            return reject(EditGeometryCode.NOT_COLLECTABLE, MapCollectRules.HINT_MAINDB_INCOMPLETE)
        }
        val revKey = MainDbLayerMeta.revMetaKey(layerId)
        val curRev = db.getMeta(revKey)?.toLongOrNull() ?: 0L
        if (curRev != expectRev) {
            return reject(
                EditGeometryCode.CONCURRENT_MODIFIED,
                "图层已被其他操作修改（rev=$curRev，内存=$expectRev），请刷新后重试",
            )
        }
        val ts = now()
        var deletedFid: Long? = null
        var deletedName: String? = null
        db.beginTransaction()
        try {
            val row = db.findFeatureByJonyId(layerId, jonyid)
            if (row == null) {
                db.endTransaction(false)
                return reject(EditGeometryCode.NOT_FOUND, "要素不存在（JONY$jonyid 可能已被删除）")
            }
            val nameFieldId = layer.nameField?.takeIf { it.isNotBlank() }
                ?.let { name -> db.listFieldDefs(layerId).firstOrNull { it.name == name }?.fieldId }
            deletedName = nameFieldId?.let { row.attrs[it] }?.takeIf { it.isNotBlank() }
            deletedFid = row.fid
            val removed = db.deleteFeatureByJonyId(layerId, jonyid)
            if (!removed) {
                db.endTransaction(false)
                return reject(EditGeometryCode.NOT_FOUND, "要素不存在（JONY$jonyid 可能已被删除）")
            }
            db.setMeta(revKey, (curRev + 1).toString())
            val detail = buildString {
                append("{\"jonyid\":$jonyid")
                append(",\"fid\":${row.fid}")
                deletedName?.let { append(",\"name\":${AuditDetailPolicy.jsonString(it)}") }
                append(",\"geomType\":${AuditDetailPolicy.jsonString(layer.geomType)}")
                append(",\"rev\":${curRev + 1}}")
            }
            db.insertAudit(
                AuditEntry(
                    ts = ts,
                    op = OP_DELETE,
                    layerId = layerId,
                    fid = row.fid,
                    jonyid = jonyid,
                    detail = AuditDetailPolicy.clamp(detail),
                    appVersion = appVersion,
                    device = device,
                )
            )
            db.endTransaction(true)
        } catch (e: Exception) {
            runCatching { db.endTransaction(false) }
            return reject(EditGeometryCode.IO_ERROR, "删除失败：${e.message ?: e.javaClass.simpleName}")
        }
        // 写后回读自检
        val still = runCatching { db.findFeatureByJonyId(layerId, jonyid) }.getOrNull()
        val count = runCatching { db.countFeatures(layerId) }.getOrDefault(-1)
        if (still != null || count < 0) {
            return reject(EditGeometryCode.IO_ERROR, "删除后回读自检失败（JONY$jonyid 仍在库中）")
        }
        return Outcome.Deleted(featureCount = count, deletedFid = deletedFid, deletedName = deletedName)
    }

    private fun reject(code: EditGeometryCode, message: String): Outcome.Rejected =
        Outcome.Rejected(EditGeometry(code, message))

    /**
     * 单字段属性更新（阶段 3 G1，纸面 §2.4）：只写 `feat_<lid>.c_<fieldId>` + `updated_at`。
     *
     * 链路：层可编复核 → 字段存在/可编复核 → [MainDbAttrRules.validateEdit] 校验 →
     * `rev:<layerId>` CAS → 单事务（查要素 → [MainDbApi.updateFeatureAttr] → meta rev+1 →
     * audit `op=UPDATE`）→ 写后回读自检；任一步失败整体回滚（零写入返回同左）。
     *
     * 不改 JONYID/seq/geom/bbox/照片键；`photo_ref` 不启用；audit detail 不存大 diff（G1-04 甲）。
     */
    fun updateField(
        layerId: Long,
        expectRev: Long,
        jonyid: Long,
        fieldId: Long,
        rawValue: String?,
    ): Outcome {
        val layer = db.listLayers().firstOrNull { it.layerId == layerId }
            ?: return reject(EditGeometryCode.NOT_COLLECTABLE, "主库图层不存在（只读）")
        // 可编复核：只读/混合/Z·M/非 4490 不可编（复用采集同一规则）
        MapCollectRules.mainDbBlockReason(layer.geomType, layer.srid)?.let { reason ->
            return reject(EditGeometryCode.NOT_COLLECTABLE, reason)
        }
        // 阶段 3 R1（Q-FD-08）：迁移半成品层不可编
        if (ShpImporter.isIncomplete(db, layerId)) {
            return reject(EditGeometryCode.NOT_COLLECTABLE, MapCollectRules.HINT_MAINDB_INCOMPLETE)
        }
        val defs = db.listFieldDefs(layerId)
        val row = defs.firstOrNull { it.fieldId == fieldId }
            ?: return reject(EditGeometryCode.FIELD_INVALID, "字段不存在")
        val dictLabels: List<String>? = if (row.type.equals("DICT", ignoreCase = true)) {
            row.dictId?.let { dictId ->
                runCatching { db.listDict(dictId).map { it.label } }.getOrNull()
            }
        } else null
        val field = MainDbAttrRules.toLayerFieldDef(row, dictLabels)
            ?: return reject(EditGeometryCode.FIELD_INVALID, MainDbAttrRules.HINT_FIELD_TYPE_UNSUPPORTED)
        MainDbAttrRules.fieldReadOnlyReason(
            row = row,
            layerEditable = true,
            layerReason = null,
            dictLabels = dictLabels,
        )?.let { return reject(EditGeometryCode.FIELD_INVALID, it) }
        MainDbAttrRules.validateEdit(field, rawValue, row.required)?.let { message ->
            return reject(EditGeometryCode.FIELD_INVALID, message)
        }
        val revKey = MainDbLayerMeta.revMetaKey(layerId)
        val curRev = db.getMeta(revKey)?.toLongOrNull() ?: 0L
        if (curRev != expectRev) {
            return reject(
                EditGeometryCode.CONCURRENT_MODIFIED,
                "图层已被其他操作修改（rev=$curRev，内存=$expectRev），请刷新后重试",
            )
        }
        // 空值归一（G1-01 甲）：trim 后为空 → 清空写 NULL；非空原样写（不静默 trim）。
        val normalized = MainDbAttrRules.normalizeInput(rawValue)
        val expected = MainDbAttrRules.canonical(field, normalized)
        val ts = now()
        db.beginTransaction()
        try {
            val existing = db.findFeatureByJonyId(layerId, jonyid)
            if (existing == null) {
                db.endTransaction(false)
                return reject(EditGeometryCode.NOT_FOUND, "要素不存在（JONY$jonyid 可能已被删除）")
            }
            val updated = db.updateFeatureAttr(layerId, jonyid, fieldId, expected, ts)
            if (!updated) {
                db.endTransaction(false)
                return reject(EditGeometryCode.NOT_FOUND, "要素不存在（JONY$jonyid 可能已被删除）")
            }
            db.setMeta(revKey, (curRev + 1).toString())
            val detail = buildString {
                append("{\"jonyid\":$jonyid")
                append(",\"fid\":${existing.fid}")
                append(",\"field\":${AuditDetailPolicy.jsonString(row.name)}")
                append(",\"fieldId\":$fieldId")
                append(",\"rev\":${curRev + 1}")
                append(",\"source\":\"attr-edit\"}")
            }
            db.insertAudit(
                AuditEntry(
                    ts = ts,
                    op = OP_UPDATE,
                    layerId = layerId,
                    fid = existing.fid,
                    jonyid = jonyid,
                    detail = AuditDetailPolicy.clamp(detail),
                    appVersion = appVersion,
                    device = device,
                )
            )
            db.endTransaction(true)
        } catch (e: Exception) {
            runCatching { db.endTransaction(false) }
            return reject(EditGeometryCode.IO_ERROR, "更新失败：${e.message ?: e.javaClass.simpleName}")
        }
        // 写后回读自检（不静默成功）
        val stored = runCatching { db.findFeatureByJonyId(layerId, jonyid) }.getOrNull()
            ?: return reject(EditGeometryCode.IO_ERROR, "更新后回读自检失败（JONY$jonyid 未找到）")
        if (MainDbAttrRules.canonical(field, stored.attrs[fieldId]) != expected) {
            return reject(EditGeometryCode.IO_ERROR, "更新后回读自检失败（字段值不一致）")
        }
        return Outcome.Updated(
            jonyid = jonyid,
            fieldId = fieldId,
            fieldName = row.name,
            newValue = expected,
        )
    }

    /** bbox：`[minLon, maxLon, minLat, maxLat]`（与 `ShpImporter.bboxOf` / `FeatureInsert.bbox` 同序）。 */
    private fun bboxOf(points: List<GeoCoordinate>): DoubleArray {
        var minLon = Double.MAX_VALUE
        var maxLon = -Double.MAX_VALUE
        var minLat = Double.MAX_VALUE
        var maxLat = -Double.MAX_VALUE
        for (p in points) {
            if (p.longitude < minLon) minLon = p.longitude
            if (p.longitude > maxLon) maxLon = p.longitude
            if (p.latitude < minLat) minLat = p.latitude
            if (p.latitude > maxLat) maxLat = p.latitude
        }
        return doubleArrayOf(minLon, maxLon, minLat, maxLat)
    }

    companion object {
        const val OP_APPEND = "APPEND"
        const val OP_DELETE = "DELETE"
        const val OP_UPDATE = "UPDATE"
    }
}
