package com.example.xiaofucamera.data.store

/**
 * JONYID 发号器（拍板 T-D03：**每层独立序列**；seq 持久化、删除不复用、发号只增）。
 *
 * 纪律（同 F0001 缺口修复）：next_id/max_used_id 落在 seq 表；调用方保证
 * [allocate] 与要素插入在同一事务（中断 = 事务回滚 = seq 不推进，无空洞无复用）。
 *
 * 纯逻辑（读/写经 [MainDbApi]），JVM 假实现可测（T-D03）。
 */
class SeqAllocator(private val db: MainDbApi, private val layerId: Long) {

    /** 取下一个 JONYID（不推进；[commit] 时才推进 seq）。 */
    fun peek(): Long {
        val seq = db.readSeq(layerId) ?: SeqRow(nextId = 1, maxUsedId = 0)
        return seq.nextId
    }

    /** 推进序列并返回本次用掉的 JONYID（调用方须在同一事务内插入要素）。 */
    fun allocate(now: String? = null): Long {
        val seq = db.readSeq(layerId) ?: SeqRow(nextId = 1, maxUsedId = 0)
        val id = seq.nextId
        db.writeSeq(layerId, nextId = id + 1, maxUsedId = maxOf(seq.maxUsedId, id))
        return id
    }

    /** 批量发号：返回 [count] 个连续 id，seq 一次推进（批内回滚=整体回滚）。 */
    fun allocateRange(count: Int): LongRange {
        require(count > 0) { "count must be > 0" }
        val seq = db.readSeq(layerId) ?: SeqRow(nextId = 1, maxUsedId = 0)
        val start = seq.nextId
        val end = start + count - 1
        db.writeSeq(layerId, nextId = end + 1, maxUsedId = maxOf(seq.maxUsedId, end))
        return start..end
    }

    companion object {
        /** seq 初始化：新层从 1 起；已有层不覆盖（幂等）。 */
        fun initIfAbsent(db: MainDbApi, layerId: Long) {
            if (db.readSeq(layerId) == null) {
                db.writeSeq(layerId, nextId = 1, maxUsedId = 0)
            }
        }
    }
}

/**
 * field_id 发号（拍板 T-D01：**field_id 不复用**——删除字段后号不回收）。
 * 复用 seq 表思想但独立键空间：meta 表 `field_id_seq`（全库一份，避免跨层冲突语义）。
 */
class FieldIdAllocator(private val db: MainDbApi) {

    fun allocate(): Long {
        val cur = db.getMeta(META_KEY)?.toLongOrNull() ?: 0L
        val next = cur + 1
        db.setMeta(META_KEY, next.toString())
        return next
    }

    /** 已用最大 field_id（幂等导入时对齐起点）。 */
    fun currentMax(): Long = db.getMeta(META_KEY)?.toLongOrNull() ?: 0L

    companion object {
        const val META_KEY = "field_id_seq"
    }
}
