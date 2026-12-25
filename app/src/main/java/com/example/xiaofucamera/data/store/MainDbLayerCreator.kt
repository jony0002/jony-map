package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.core.layer.LayerDraft
import com.example.xiaofucamera.core.layer.LayerFieldRules
import com.example.xiaofucamera.core.layer.ShpMigrationRules
import com.example.xiaofucamera.domain.model.FeatureType

/**
 * 阶段 3 R1（Q-FD-01 / FD-D01）：新建 = 注册主库空层（不建 SHP 文件、不产生 `data/<层>/`）。
 *
 * 口径：
 * - 名称/几何/字段校验沿用 [LayerFieldRules.prepareDraft]（非法直接 `IllegalArgumentException`，message 可展示）；
 * - 同名拒绝「图层「name」已存在」（不覆盖/不自动后缀）；
 * - `FieldIdAllocator` 分配 `field_id`（全库递增不复用）→ `registerLayer(..., source="create", ...)`
 *   （库内自建 `feat_<lid>` 表，零要素）→ `SeqAllocator.initIfAbsent`（seq 0 起点）→ `audit(op="CREATE")`；
 * - 全流程单事务，失败整体回滚不落半成品；**不改 DDL**（`audit.op` 是 TEXT 列）。
 *
 * 不依赖 Android（只吃 [MainDbApi]），JVM 用 [FakeMainDb] 可测 T-FD-05/06。
 */
object MainDbLayerCreator {

    const val SOURCE_CREATE = "create"

    data class Created(
        val layerId: Long,
        val name: String,
        val geomType: String,
        val nameField: String?,
        val fieldCount: Int,
    )

    fun createEmptyLayer(
        db: MainDbApi,
        draft: LayerDraft,
        appVersion: String = "?",
        device: String = "?",
        now: () -> String = { java.time.OffsetDateTime.now().toString() },
    ): Created {
        val prepared = LayerFieldRules.prepareDraft(draft)
        val geomType = when (prepared.geometryType) {
            FeatureType.POINT -> "POINT"
            FeatureType.LINE -> "LINE"
            FeatureType.POLYGON -> "POLYGON"
        }
        if (db.findLayerByName(prepared.name) != null) {
            throw IllegalArgumentException("图层「${prepared.name}」已存在")
        }
        val fields = prepared.fields
        val nameField = fields.firstOrNull { it.system }?.dbfName?.takeIf { it.isNotBlank() }
            ?: fields.firstOrNull()?.dbfName?.takeIf { it.isNotBlank() }
        val ts = now()
        db.beginTransaction()
        try {
            val allocator = FieldIdAllocator(db)
            val rows = fields.mapIndexed { i, f ->
                FieldDefRow(
                    fieldId = allocator.allocate(),
                    name = f.dbfName.ifBlank { f.displayName },
                    alias = f.displayName,
                    type = f.type.name,
                    length = f.length,
                    required = false,
                    defaultValue = null,
                    ord = i,
                )
            }
            val layerId = db.registerLayer(
                name = prepared.name,
                geomType = geomType,
                nameField = nameField,
                source = SOURCE_CREATE,
                fields = rows,
                createdAt = ts,
            )
            SeqAllocator.initIfAbsent(db, layerId)
            val detail = "{\"layer\":${AuditDetailPolicy.jsonString(prepared.name)}," +
                "\"geom\":${AuditDetailPolicy.jsonString(geomType)},\"srid\":4490," +
                "\"nameField\":${nameField?.let { AuditDetailPolicy.jsonString(it) } ?: "null"}}"
            db.insertAudit(
                AuditEntry(
                    ts = ts,
                    op = ShpMigrationRules.OP_CREATE,
                    layerId = layerId,
                    detail = AuditDetailPolicy.clamp(detail),
                    appVersion = appVersion,
                    device = device,
                )
            )
            db.endTransaction(true)
            return Created(
                layerId = layerId,
                name = prepared.name,
                geomType = geomType,
                nameField = nameField,
                fieldCount = rows.size,
            )
        } catch (failure: Exception) {
            runCatching { db.endTransaction(false) }
            throw failure
        }
    }
}
