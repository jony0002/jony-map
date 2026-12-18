package com.example.xiaofucamera.domain.model

/**
 * SHP 直读矢量图层（v0.2）：shp（几何，导入期抽稀）+ dbf（属性，选 ID 字段）
 * + prj（投影 → 4326）三件套的运行时形态。
 *
 * 与 [SpotPack] 的分工：spotpack 是轻量测试格式（properties 全量镜像），
 * 本模型面向 18 万要素级真实 SHP——不持属性表全量，只持
 * [store]（紧凑几何）+ 选定 ID 字段逐要素取值。
 * [layerName] 即归档 packName（DCIM/JONY外业相机/{layerName}/{spotId}/），
 * 与 spotpack 同一结构，桌面端 v1.0 回收链零改动。
 */
class VectorSpotLayer(
    /** 图层名 = .shp 文件基名（清洗后），归档目录名。 */
    val layerName: String,
    /** 原始文件名（显示用，如 test.shp）。 */
    val sourceName: String,
    /** 用户选定的图斑 ID 字段名。 */
    val idField: String,
    /** 逐要素清洗后 spotId（null = 该要素字段值为空，不进选择器）。 */
    val spotIds: Array<String?>,
    /** 逐要素原始字段值（rawSpotId 对照展示）。 */
    val rawSpotIds: Array<String?>,
    val store: com.example.xiaofucamera.data.spot.SpotGeometryStore,
    /**
     * DBF 属性表编码（v0.2.1 乱码修复）：导入期按 cpg/LDID/降级链一次性解析
     * 后持久化，属性页等运行时读取直接采用，不再每次现场探测。
     * null = 旧图层未记录（运行时走降级链，语义不变）。
     */
    val dbfEncoding: String? = null,
) {
    /** 可选图斑要素下标（spotId 非空），保持要素顺序。 */
    val selectableIndices: IntArray by lazy {
        IntArray(spotIds.size) { i -> i }
            .filter { spotIds[it] != null }
            .toIntArray()
    }

    /**
     * 相等性 = 图层名 + ID 字段 + 要素数。
     *
     * 修 R17-2：原来只比 [layerName]，导致换 ID 字段重建出的新层与旧层「相等」，
     * `MutableStateFlow.update` 按 equals 去重后**不发新值** → 图层面板的
     * 「SHP · N 要素 · 字段名」一直显示旧字段名（重启才恢复，因为恢复链重新造对象）。
     * 比较项保持廉价（不碰 spotIds 数组内容），既能识别重建，也不影响列表去重语义
     * （去重代码一律显式比 layerName）。
     */
    override fun equals(other: Any?): Boolean = other is VectorSpotLayer &&
        other.layerName == layerName &&
        other.idField == idField &&
        other.store.featureCount == store.featureCount

    override fun hashCode(): Int = layerName.hashCode()
}
