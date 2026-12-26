package com.example.xiaofucamera.testsupport

import com.example.xiaofucamera.data.store.AuditEntry
import com.example.xiaofucamera.data.store.DictEntryRow
import com.example.xiaofucamera.data.store.FeatureInsert
import com.example.xiaofucamera.data.store.FeatureRow
import com.example.xiaofucamera.data.store.FieldDefRow
import com.example.xiaofucamera.data.store.LayerRow
import com.example.xiaofucamera.data.store.MainDbApi
import com.example.xiaofucamera.data.store.MainDbSchema
import com.example.xiaofucamera.data.store.SeqRow

/**
 * 内存假 [MainDbApi]（JVM 单测；编排逻辑测 T-D03/06/07/12/15）。
 * 事务语义：commit=false 时回滚到 begin 快照（要素/seq/meta/audit 全量回滚）。
 */
class FakeMainDb(
    @Volatile var rtree: Boolean = true,
) : MainDbApi {

    val meta = LinkedHashMap<String, String>()
    val layers = LinkedHashMap<Long, LayerRow>()
    val fieldDefs = LinkedHashMap<Long, MutableList<FieldDefRow>>()
    val features = LinkedHashMap<Long, MutableList<FeatureRow>>()
    /** 阶段 3：bbox 列（layerId → jonyid → [minLon,maxLon,minLat,maxLat]），V-FD-04 降级校验用。 */
    val bboxes = LinkedHashMap<Long, MutableMap<Long, DoubleArray>>()
    val seqs = LinkedHashMap<Long, SeqRow>()
    val audits = mutableListOf<AuditEntry>()
    /** G1：dict 只读存储（dictId → 条目）。 */
    val dicts = LinkedHashMap<Long, MutableList<DictEntryRow>>()
    var transactions = 0
    var committed = 0
    var rolledBack = 0
    var failNextInsert = false
    var failNextDelete = false
    var deleteCalls = 0
    /** G1 updateFeatureAttr 计数（成功/失败都会计入调用次数）。 */
    var updateCalls = 0
    var failNextUpdate = false
    /** G1 注入：updateFeatureAttr 返回 false（模拟影响 0 行，T-G1-25）。 */
    var updateReturnsFalse = false
    /** G1 注入：updateFeatureAttr 返回 true 但不落 attrs（模拟回读自检失败，T-G1-26）。 */
    var updateSkipsPersist = false
    var lastUpdateUpdatedAt: String? = null
    /** Q-PERF-05：分页调用计数（单测钉 readAll 走 keyset 不再走 OFFSET）。 */
    var queryViewportCalls = 0
    var queryViewportAfterFidCalls = 0

    /** G1：注册字典条目（测试夹具用）。 */
    fun registerDict(dictId: Long, entries: List<DictEntryRow>) {
        dicts[dictId] = entries.toMutableList()
    }

    private var nextLayerId = 1L
    private var nextAuditId = 1L

    // 事务快照
    private var snapshot: Snapshot? = null
    private class Snapshot(
        val meta: Map<String, String>,
        val layers: Map<Long, LayerRow>,
        val fieldDefs: Map<Long, List<FieldDefRow>>,
        val features: Map<Long, List<FeatureRow>>,
        val bboxes: Map<Long, Map<Long, DoubleArray>>,
        val seqs: Map<Long, SeqRow>,
        val audits: List<AuditEntry>,
    )

    override fun getMeta(key: String): String? = meta[key]
    override fun setMeta(key: String, value: String) { meta[key] = value }

    override fun registerLayer(
        name: String,
        geomType: String,
        nameField: String?,
        source: String,
        fields: List<FieldDefRow>,
        createdAt: String,
    ): Long {
        findLayerByName(name)?.let { return it.layerId }
        val id = nextLayerId++
        layers[id] = LayerRow(id, name, geomType, 4490, nameField, createdAt, source)
        fieldDefs[id] = fields.toMutableList()
        return id
    }

    override fun listLayers(): List<LayerRow> = layers.values.toList()
    override fun findLayerByName(name: String): LayerRow? = layers.values.firstOrNull { it.name == name }
    override fun deleteLayer(layerId: Long) {
        layers.remove(layerId); fieldDefs.remove(layerId); features.remove(layerId); seqs.remove(layerId)
        bboxes.remove(layerId)
    }

    override fun listFieldDefs(layerId: Long): List<FieldDefRow> =
        fieldDefs[layerId]?.sortedBy { it.ord } ?: emptyList()

    override fun insertFeatureBatch(
        layerId: Long,
        rows: List<FeatureInsert>,
        columns: List<MainDbSchema.FeatureColumn>,
        bboxFallback: Boolean,
    ): Int {
        if (failNextInsert) {
            failNextInsert = false
            throw IllegalStateException("模拟插入失败（T-D06）")
        }
        val list = features.getOrPut(layerId) { mutableListOf() }
        for (row in rows) {
            list += FeatureRow(fid = list.size + 1L, jonyid = row.jonyid, geom = row.geom, attrs = row.attrs)
            if (row.bbox != null) {
                bboxes.getOrPut(layerId) { LinkedHashMap() }[row.jonyid] = row.bbox
            }
        }
        return rows.size
    }

    override fun countFeatures(layerId: Long): Int = features[layerId]?.size ?: 0

    override fun findFeatureByJonyId(layerId: Long, jonyid: Long): FeatureRow? =
        features[layerId]?.firstOrNull { it.jonyid == jonyid }

    override fun deleteFeatureByJonyId(layerId: Long, jonyid: Long): Boolean {
        if (failNextDelete) {
            failNextDelete = false
            throw IllegalStateException("模拟删除失败（T-P2-11）")
        }
        val list = features[layerId] ?: return false
        val idx = list.indexOfFirst { it.jonyid == jonyid }
        if (idx < 0) return false
        list.removeAt(idx)
        bboxes[layerId]?.remove(jonyid)
        deleteCalls++
        return true
    }

    override fun updateFeatureAttr(
        layerId: Long,
        jonyid: Long,
        fieldId: Long,
        value: String?,
        updatedAt: String,
    ): Boolean {
        updateCalls++
        if (failNextUpdate) {
            failNextUpdate = false
            throw IllegalStateException("模拟属性更新失败（T-G1-24）")
        }
        if (updateReturnsFalse) {
            updateReturnsFalse = false
            return false
        }
        val list = features[layerId] ?: return false
        val idx = list.indexOfFirst { it.jonyid == jonyid }
        if (idx < 0) return false
        lastUpdateUpdatedAt = updatedAt
        if (updateSkipsPersist) return true
        // 替换整条 FeatureRow（copy attrs）而不是原地改 map——否则事务快照回滚失效。
        val old = list[idx]
        val newAttrs = HashMap<Long, String?>(old.attrs)
        newAttrs[fieldId] = value
        list[idx] = old.copy(attrs = newAttrs)
        return true
    }

    override fun listDict(dictId: Long): List<DictEntryRow> =
        dicts[dictId]?.sortedBy { it.ord } ?: emptyList()

    override fun queryViewport(
        layerId: Long,
        minLon: Double,
        minLat: Double,
        maxLon: Double,
        maxLat: Double,
        limit: Int,
        offset: Int,
    ): List<FeatureRow> {
        val all = features[layerId] ?: return emptyList()
        queryViewportCalls++
        // 假实现按 jonyid 顺序分页（bbox 过滤不模拟——编排测只关心分页/数量）
        return all.drop(offset).take(limit)
    }

    override fun queryViewportAfterFid(
        layerId: Long,
        minLon: Double,
        minLat: Double,
        maxLon: Double,
        maxLat: Double,
        limit: Int,
        afterFid: Long,
    ): List<FeatureRow> {
        val all = features[layerId] ?: return emptyList()
        queryViewportAfterFidCalls++
        // 与真实现同语义：fid 升序 keyset（bbox 过滤不模拟）
        return all.filter { it.fid > afterFid }.sortedBy { it.fid }.take(limit)
    }

    override fun readSeq(layerId: Long): SeqRow? = seqs[layerId]
    override fun writeSeq(layerId: Long, nextId: Long, maxUsedId: Long) {
        seqs[layerId] = SeqRow(nextId, maxUsedId)
    }

    override fun insertAudit(entry: AuditEntry): Long {
        audits += entry
        return nextAuditId++
    }

    override fun listAudit(layerId: Long, op: String?): List<AuditEntry> =
        audits.filter { it.layerId == layerId && (op == null || it.op == op) }

    override fun readFeatureBbox(layerId: Long, jonyid: Long): DoubleArray? =
        bboxes[layerId]?.get(jonyid)

    override fun rtreeAvailable(): Boolean = rtree
    override fun integrityCheck(): String = "ok"
    override fun vacuumInto(targetPath: String): Long = 0
    override fun tableNames(): List<String> = layers.keys.map { "feat_$it" }.sorted()

    override fun beginTransaction() {
        check(snapshot == null) { "嵌套事务" }
        transactions++
        snapshot = Snapshot(
            meta.toMap(), layers.toMap(),
            fieldDefs.mapValues { it.value.toList() },
            features.mapValues { it.value.toList() },
            bboxes.mapValues { e -> e.value.mapValues { it.value.copyOf() } },
            seqs.toMap(), audits.toList(),
        )
    }

    override fun endTransaction(commit: Boolean) {
        val snap = snapshot ?: throw IllegalStateException("无活动事务")
        snapshot = null
        if (commit) {
            committed++
        } else {
            rolledBack++
            meta.clear(); meta.putAll(snap.meta)
            layers.clear(); layers.putAll(snap.layers)
            fieldDefs.clear(); fieldDefs.putAll(snap.fieldDefs.mapValues { it.value.toMutableList() })
            features.clear(); features.putAll(snap.features.mapValues { it.value.toMutableList() })
            bboxes.clear(); bboxes.putAll(snap.bboxes.mapValues { e -> e.value.toMutableMap() })
            seqs.clear(); seqs.putAll(snap.seqs)
            audits.clear(); audits.addAll(snap.audits)
        }
    }

    override fun close() {}
}
