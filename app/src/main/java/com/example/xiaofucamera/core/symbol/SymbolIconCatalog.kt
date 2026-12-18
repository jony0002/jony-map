package com.example.xiaofucamera.core.symbol

/**
 * 内置点图标目录（r55b）。
 *
 * 口径（r55 设计定稿）：
 * - **只内置、不导入**：图标 id 就是 APK 里的 drawable 名（`ic_poi_*`），落盘只存字符串。
 *   与 mapzone `bp/c.java` 的做法一致——导入位图要额外处理"换机/清数据后图标丢了怎么办"，
 *   现场收益不明显。
 * - **单色 path + 运行时染色**：drawable 里 `fillColor` 恒为黑，实际颜色由点填充色 tint
 *   （`Drawable.setTint`）。彩色位图染不了色，这也是参考实现图标全是黑白剪影的原因。
 * - **不抄闭源资源**：本目录的图形全部自行绘制（简单几何拼合），风格与 Material Symbols
 *   的 24dp / 单色 / 无描边一致，需要扩图时按同一规矩加。
 *
 * 纯数据，无 Android 依赖，可被纯 JVM 单测校验（id 唯一、分组不空、都有标签）。
 */
object SymbolIconCatalog {

    /**
     * 一个内置图标。
     *
     * @param id drawable 资源名（`res/drawable/<id>.xml`）
     * @param label 网格里显示的中文名（现场看得懂比"专业术语"重要）
     * @param group 分组名，网格按组排
     */
    data class Icon(val id: String, val label: String, val group: String)

    /** 分组顺序即网格顺序。 */
    val GROUPS: List<String> = listOf("林木", "经营", "管护", "设施")

    /**
     * 目录只收**点状地物**：这是"点符号"的图库，线状/面状地物（道路、小班边界、河流）
     * 有自己的符号通道（线型 + 线宽 / 面填充 + 边框），塞进来会让人以为能拿图标代替线。
     * r55b 用户指正过一次：原「经营」组里的「道路」已换成「防护点」（岗哨）。
     */
    val ICONS: List<Icon> = listOf(
        Icon("ic_poi_conifer", "针叶", "林木"),
        Icon("ic_poi_broadleaf", "阔叶", "林木"),
        Icon("ic_poi_shrub", "灌木", "林木"),
        Icon("ic_poi_bamboo", "竹林", "林木"),
        Icon("ic_poi_nursery", "苗圃", "经营"),
        Icon("ic_poi_plot", "样地", "经营"),
        Icon("ic_poi_fire", "防火", "管护"),
        Icon("ic_poi_pest", "病虫害", "管护"),
        Icon("ic_poi_tower", "瞭望塔", "管护"),
        Icon("ic_poi_guard", "防护点", "管护"),
        Icon("ic_poi_post", "界桩", "管护"),
        Icon("ic_poi_water", "取水点", "设施"),
    )

    /** 按 id 取；找不到返回 null（旧配置里残留的 id 不能崩）。 */
    fun byId(id: String?): Icon? = if (id.isNullOrBlank()) null else ICONS.firstOrNull { it.id == id }

    /** 某组的图标（组名不存在时返回空表，UI 直接不显示该组）。 */
    fun ofGroup(group: String): List<Icon> = ICONS.filter { it.group == group }

    /** 所有 id，供单测断言"每个 id 都有对应资源"。 */
    fun allIds(): List<String> = ICONS.map { it.id }
}
