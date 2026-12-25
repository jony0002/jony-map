package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.MapFeature

/**
 * SHP → 主库导入编排（阶段 1，范围 2）。
 *
 * 职责（只做编排，几何/属性解析由调用方经 [FeatureSource] 提供）：
 * - 图层注册幂等：同名层且字段完全一致 → 复用（续传）；字段不一致 → 拒绝（阶段 1
 *   不做 schema 演进/ALTER，避免半套字段层）；
 * - field_def 映射：源字段名 → field_id（**全库递增不复用**，拍板 T-D01）；
 * - 分批事务：每批 [batchSize] 要素一个事务（要素插入 + seq 推进同事务，
 *   中断 = 回滚 = 无空洞无复用）；offset 记 meta（`import_offset_<layerId>`）作续传依据；
 * - **audit 只记一条汇总**（IMPORT：批号+要素数+结果，拍板 T-D05，不逐要素写）。
 *
 * JVM 单测（假 [MainDbApi]）：T-D06 中途异常全回滚、T-D07 续传按 offset。
 */
class ShpImporter(
    private val db: MainDbApi,
    private val appVersion: String,
    private val device: String,
    private val now: () -> String,
    private val batchSize: Int = DEFAULT_BATCH_SIZE,
) {

    /** 几何+属性源：index(0 基) → 要素几何与属性值；index 越界返回 null（流式结束）。 */
    fun interface FeatureSource {
        fun at(index: Int): SourceFeature?
    }

    data class SourceFeature(
        val type: FeatureType,
        val coordinates: List<com.example.xiaofucamera.domain.model.GeoCoordinate>,
        val attrs: Map<String, String?>,
    )

    /** 导入结果（汇总，供 UI/audit）。 */
    data class Result(
        val layerId: Long,
        val layerName: String,
        val importedCount: Int,
        val skippedCount: Int,
        val resumedFromOffset: Int,
    )

    /**
     * 执行导入。
     *
     * @param layerName 图层业务名（注册键）
     * @param geomType POINT/LINE/POLYGON（来自 probe/侧车分类）
     * @param sourceFields 源字段名列表（按 DBF 列序；业务名原样入 field_def.name）
     * @param nameField 业务唯一值字段名（可 null=未设）
     * @param total 源要素总数（批切分与续传判定依据）
     */
    fun import(
        layerName: String,
        geomType: String,
        sourceFields: List<String>,
        nameField: String?,
        total: Int,
        source: FeatureSource,
    ): Result {
        val existing = db.findLayerByName(layerName)
        val columns: List<MainDbSchema.FeatureColumn>
        val layerId: Long
        val nameToFieldId: Map<String, Long>
        if (existing != null) {
            // 续传/幂等：几何类型与字段集必须一致（阶段 1 不做 ALTER 演进）
            check(existing.geomType == geomType) {
                "图层「$layerName」几何类型不一致（库=${existing.geomType} 本次=$geomType）"
            }
            val defs = db.listFieldDefs(existing.layerId)
            val byName = defs.associateBy { it.name }
            val missing = sourceFields.filter { it !in byName }
            check(missing.isEmpty()) { "图层「$layerName」字段不一致，缺：$missing（阶段 1 不做 schema 演进）" }
            layerId = existing.layerId
            columns = sourceFields.map {
                val def = byName.getValue(it)
                MainDbSchema.FeatureColumn(def.fieldId, MainDbSchema.sqlTypeOf(def.type))
            }
            nameToFieldId = byName.mapValues { it.value.fieldId }
        } else {
            val allocator = FieldIdAllocator(db)
            val fieldRows = sourceFields.mapIndexed { i, name ->
                FieldDefRow(
                    fieldId = allocator.allocate(),
                    name = name,
                    type = "TEXT", // 阶段 1：源 SHP 属性统一 TEXT 存（DBF 类型语义由展示层处理）
                    ord = i,
                )
            }
            layerId = db.registerLayer(
                name = layerName,
                geomType = geomType,
                nameField = nameField,
                source = "import",
                fields = fieldRows,
                createdAt = now(),
            )
            columns = fieldRows.map { MainDbSchema.FeatureColumn(it.fieldId, MainDbSchema.sqlTypeOf(it.type)) }
            nameToFieldId = fieldRows.associate { it.name to it.fieldId }
        }
        SeqAllocator.initIfAbsent(db, layerId)

        val bboxFallback = !db.rtreeAvailable()
        val startedAt = now()
        val resumedFrom = db.getMeta(offsetKey(layerId))?.toIntOrNull() ?: 0
        // 阶段 3 R1（Q-FD-08）：开始即落「在途」标记——层已注册但要素未全导入（含首批之前被中断）
        // 时半成品可被识别（半成品不可采不可编，重试按本 offset 续传）；完成时清空为 ""。
        if (db.getMeta(offsetKey(layerId)).isNullOrBlank()) {
            db.setMeta(offsetKey(layerId), resumedFrom.toString())
        }
        var imported = 0
        var skipped = 0
        var batchIndex = 0

        var index = resumedFrom
        while (index < total) {
            val batchEnd = minOf(index + batchSize, total)
            db.beginTransaction()
            try {
                val seq = SeqAllocator(db, layerId)
                val range = seq.allocateRange(batchEnd - index)
                val rows = ArrayList<FeatureInsert>(batchEnd - index)
                var batchSkipped = 0
                var idCursor = range.first
                for (i in index until batchEnd) {
                    val sf = source.at(i)
                    val wkb = sf?.let { WkbCodec.encode(it.type, it.coordinates) }
                    if (sf == null || wkb == null) {
                        batchSkipped++
                        idCursor++
                        continue
                    }
                    val attrs = HashMap<Long, String?>()
                    for ((name, value) in sf.attrs) {
                        val fid = nameToFieldId[name] ?: continue
                        attrs[fid] = value
                    }
                    rows += FeatureInsert(
                        jonyid = idCursor,
                        geom = wkb,
                        attrs = attrs,
                        bbox = if (bboxFallback) bboxOf(sf.coordinates) else null,
                        createdAt = startedAt,
                        updatedAt = startedAt,
                    )
                    idCursor++
                }
                db.insertFeatureBatch(layerId, rows, columns, bboxFallback)
                // offset 提交 = 本批完成标记（同一事务；回滚时一并回滚）
                db.setMeta(offsetKey(layerId), batchEnd.toString())
                db.endTransaction(commit = true)
                imported += rows.size
                skipped += batchSkipped
                batchIndex++
                index = batchEnd
            } catch (e: Exception) {
                db.endTransaction(commit = false)
                throw e
            }
        }

        // audit 只记一条汇总（拍板 T-D05）
        db.insertAudit(
            AuditEntry(
                ts = now(),
                op = "IMPORT",
                layerId = layerId,
                detail = AuditDetailPolicy.clamp(
                    "{\"batches\":$batchIndex,\"imported\":$imported,\"skipped\":$skipped," +
                        "\"resumedFrom\":$resumedFrom,\"total\":$total}"
                ),
                appVersion = appVersion,
                device = device,
            )
        )
        // 清理续传标记（导入完成）
        db.setMeta(offsetKey(layerId), "")
        return Result(layerId, layerName, imported, skipped, resumedFrom)
    }

    companion object {
        const val DEFAULT_BATCH_SIZE = 2000

        fun offsetKey(layerId: Long): String = "import_offset_$layerId"

        /** 阶段 3 R1：层是否为「迁移/导入半成品」（`import_offset_<lid>` 非空；完成后清为 ""）。 */
        fun isIncomplete(db: MainDbApi, layerId: Long): Boolean =
            !db.getMeta(offsetKey(layerId)).isNullOrBlank()

        /** 源要素 bbox（bbox 降级路径必填）：[minLon, maxLon, minLat, maxLat]。 */
        fun bboxOf(coordinates: List<com.example.xiaofucamera.domain.model.GeoCoordinate>): DoubleArray {
            var minLon = Double.MAX_VALUE; var maxLon = -Double.MAX_VALUE
            var minLat = Double.MAX_VALUE; var maxLat = -Double.MAX_VALUE
            for (c in coordinates) {
                if (c.longitude < minLon) minLon = c.longitude
                if (c.longitude > maxLon) maxLon = c.longitude
                if (c.latitude < minLat) minLat = c.latitude
                if (c.latitude > maxLat) maxLat = c.latitude
            }
            return doubleArrayOf(minLon, maxLon, minLat, maxLat)
        }

        /** MapFeature → SourceFeature（AppViewModel/测试共用装配）。 */
        fun fromFeature(f: MapFeature, attrs: Map<String, String?>): SourceFeature =
            SourceFeature(f.type, f.coordinates, attrs)
    }
}
