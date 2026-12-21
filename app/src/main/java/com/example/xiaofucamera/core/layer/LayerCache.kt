package com.example.xiaofucamera.core.layer

/**
 * 图层缓存对外接口（块2a-2，拍板 A：只做缓存 + API，本块不接点选/选层/渲染）。
 *
 * 实现见 `data/layer/LayerCacheStore`（Android SQLite）；语义：
 * - [layers]/[fields]：按 `dir_name` 排序返回缓存行；
 * - [queryBbox]：bbox **相交**（`minx <= maxX && maxx >= minX && miny <= maxY && maxy >= minY`），
 *   按 `fid` 升序；R-tree 不可用时走 `features` 表 bbox 扫描，结果一致；
 * - [stats]：行数/rtree 可用/耗时/降级原因；
 * - [invalidate]：`dirName != null` 只失效该层缓存行；`null` = 整库失效（下次加载重建）；
 *   只动缓存，**不碰 `data/`**。
 */
interface LayerCache {
    fun layers(): List<CachedLayer>
    fun fields(dirName: String): List<CachedField>
    fun queryBbox(
        dirName: String,
        minX: Double,
        minY: Double,
        maxX: Double,
        maxY: Double,
    ): List<CachedFeatureRef>
    fun stats(): LayerCacheStats
    fun invalidate(dirName: String? = null)
}
