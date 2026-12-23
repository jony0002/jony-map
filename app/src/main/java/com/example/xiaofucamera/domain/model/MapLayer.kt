package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * 地图图层。
 * 还原自 jadx 反编译产物 MapLayer.java（原类带 $$serializer，故标注 @Serializable）。
 * id 未显式传入时默认使用随机 UUID（与原产物一致）。
 */
@Serializable
data class MapLayer(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val type: LayerType,
    val filePath: String? = null,
    val isVisible: Boolean = true,
    val color: Int = -43230,
    val features: List<MapFeature> = emptyList(),
    /**
     * 图斑 ID 字段名（v0.2.4 批复二：KML/KMZ 与 SHP 同一套规则）。
     *
     * null/空白 = 未设字段 → spotId 退回**要素名**（导入时的既有降级路径，
     * 老图层与"只想看图、不拍图"的场景都走这里）。
     *
     * 值 = `MapFeature.extendedData` 里的键名（`<Data@name>` / `<SimpleData@name>`），
     * 选中图斑后归档目录 = `{图层名}/{该字段值}/`，与 SHP 完全一致。
     *
     * 兼容性：旧 `map_layers.json` 没有这个键，反序列化得 null，语义即"未设字段"，
     * 行为与升级前逐位相同（`ignoreUnknownKeys` 只影响未知键，缺键用默认值）。
     */
    val idField: String? = null,
    /**
     * 图层标注（r53）。null = 不画标注（旧 `map_layers.json` 与从未打开过的图层）。
     *
     * 只做**渲染**：模板变量取 `MapFeature.extendedData`（r52 的三通道合并结果），
     * 与点选/归档用的 `idField` 同源但互不替代 —— 标注可以显示别的字段，
     * 改标注也不会影响归档目录。
     */
    val label: LabelSpec? = null,
    /**
     * 图层符号（r55 符号中心）。null = **从没设置过符号**，渲染走 r52 的老路径
     * （要素自带的 `FeatureStyle` → 图层主色），行为与升级前逐像素相同。
     *
     * 语义：设了符号就以符号为准，**要素自带的 KML `Style` 不再覆盖它**——
     * 图层符号是用户在现场的意图，文件样式是导入时带的默认值，用户改过就听用户的。
     * 这与 `label` 的定位一致：都是"挂在图层上的用户配置"，不写回要素本身。
     */
    val symbol: SymbolSet? = null,
    /**
     * SHP 层扫描元数据（块2a-3）。仅 SHP 层有值；旧 `map_layers.json` 缺省 null，
     * 启动扫描（[com.example.xiaofucamera.core.layer.LayerRegistry]）时按磁盘 sidecar 回填。
     */
    val shpMeta: ShpLayerMeta? = null,
    /**
     * 主库层等价元数据（阶段 2，P2-02：**不复用 shpMeta**）。仅 `LayerType.MAIN_DB` 层有值；
     * 主库层不落 `map_layers.json`（库即真相），每次从库加载重建，默认 null 兼容旧 JSON。
     */
    val mainDbMeta: MainDbLayerMeta? = null,
)
