package com.example.xiaofucamera.core.layer

/**
 * 缓存增量计划（块2a-2，纯函数，不碰 SQL/文件）。
 *
 * 输入：
 * - `previous`：缓存库里已有的 `(dir_name, fingerprint)`；
 * - `disk`：本轮 `data/` 顶层目录扫到的 `(dir_name, fingerprint)`；
 * - `schemaMatches`：`user_version` 是否与当前版本一致（false → 整库重建，不做增量）。
 *
 * 输出三类（各自按目录名升序，结果确定）：
 * - `reuse`：指纹未变 → 直接读缓存行，**不打开 shp/dbf**；
 * - `upsert`：新增目录 / 指纹变了 → 调用 `ShpLayerStore.inspect` 重扫后写库；
 *   其中 inspect 返回 null（半套/坏 sidecar）的由编排层删缓存行；
 * - `delete`：缓存里有、磁盘已消失 → 删缓存行。
 */
object LayerCachePlanner {

    data class Previous(val dirName: String, val fingerprint: String)

    data class Disk(val dirName: String, val fingerprint: String)

    data class Plan(
        val reuse: List<String>,
        val upsert: List<String>,
        val delete: List<String>,
        val rebuildAll: Boolean = false,
    ) {
        val isEmpty: Boolean get() = reuse.isEmpty() && upsert.isEmpty() && delete.isEmpty()
    }

    fun plan(
        previous: List<Previous>,
        disk: List<Disk>,
        schemaMatches: Boolean = true,
    ): Plan {
        val prevByDir = previous.associateBy { it.dirName }
        val diskByDir = disk.associateBy { it.dirName }
        val sortedDisk = diskByDir.values.sortedBy { it.dirName }
        val sortedPrev = prevByDir.values.sortedBy { it.dirName }
        val delete = sortedPrev.filter { it.dirName !in diskByDir }.map { it.dirName }
        if (!schemaMatches) {
            return Plan(
                reuse = emptyList(),
                upsert = sortedDisk.map { it.dirName },
                delete = delete,
                rebuildAll = true,
            )
        }
        val reuse = ArrayList<String>()
        val upsert = ArrayList<String>()
        for (d in sortedDisk) {
            val old = prevByDir[d.dirName]
            if (old != null && old.fingerprint == d.fingerprint) reuse.add(d.dirName) else upsert.add(d.dirName)
        }
        return Plan(reuse = reuse, upsert = upsert, delete = delete, rebuildAll = false)
    }
}
