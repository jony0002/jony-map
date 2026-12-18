package com.example.xiaofucamera.core

import com.example.xiaofucamera.data.photomark.PhotoMarkLayerKeys
import com.example.xiaofucamera.domain.model.PhotoMarkGroup

/**
 * 照片标记层「加载图层」下拉框的纯逻辑（v0.2.3 第 3 件）。
 *
 * 交互对齐 SurveyOnUCMap 地理相册的「搜索图层：请选择…」下拉：
 * 列出**有照片**的图层，选中即把该层照片标记加载到地图。
 *
 * 语义（批复原文「选中即加载该层照片标记到地图」）：
 * - **未选任何层时，面板下面不列任何图层行**（[visibleGroups] 返回空）——
 *   以前默认把所有标记层摊开，日志/误点都多；
 * - 选中哪层，才出现哪层（单选）；行上勾选仍可手工叠开多层，此时如实显示多层；
 * - 选项含 直接拍照 / 未定位：它们是常驻分组而非矢量图层，但同样有照片，
 *   不进选项就再也没有入口（v0.2.3 第 4 轮批复「列出所有有照片的图层」）；
 * - 下拉文案三态：未加载 = 占位、单层 = 层名、多层手开后 = 「已加载 N 层」。
 *
 * ⚠️ r28 铁律：喂进来的 [groups] 必须是**磁盘扫描原样**，不能用「加载照片」开关
 * 收敛过内容（旧规则会把未加载层清空 → 照片数 0 → 该层从下拉消失，用户切走后
 * 无法切回）。开关只决定面板树显示哪些层，不决定下拉有哪些选项。
 */
object PhotoLoadSelectorRules {

    /** 下拉标题（对齐参照「搜索图层:」的位置）。 */
    const val LABEL = "加载图层"

    /** 未选任何层时的占位文案（对齐参照「请选择要搜索的图层」）。 */
    const val PLACEHOLDER = "请选择要加载的图层"

    /** 未选任何层时，面板下面的空态提示。 */
    const val EMPTY_HINT = "请先在上方选择要加载的图层"

    /** 下拉一项：层名 + 照片数 + 当前是否已加载。 */
    data class Option(val name: String, val photoCount: Int, val loaded: Boolean)

    // D1（v0.2.3）：照片数不再在本对象里重算——直接用 [PhotoMarkGroup.totalCount]。
    // 旧实现的 photoCount(group) 与 totalCount 是两套同样逻辑（图斑下照片 + 直属照片），
    // 改口径要同时改两处，是「同一事实抄两遍」的典型。

    /** 该层是否已加载（未登记 = 默认 false，与 [PhotoMarkLayerKeys.Flags] 同口径）。 */
    fun isLoaded(name: String, flags: Map<String, PhotoMarkLayerKeys.Flags>): Boolean =
        flags[name]?.loadPhotos == true

    /**
     * 下拉选项：所有**有照片**的组（矢量图层 + 直接拍照 + 未定位）。
     *
     * 排序：已加载的排最前（用户视线先落在当前层），其余保持扫描器给的组序
     * （矢量层按名 → 直接拍照 → 未定位）；无照片的层不出现——选中也画不出箭头，属于噪声。
     */
    fun options(
        groups: List<PhotoMarkGroup>,
        flags: Map<String, PhotoMarkLayerKeys.Flags>,
    ): List<Option> =
        groups.asSequence()
            .map { Option(it.name, it.totalCount, isLoaded(it.name, flags)) }
            .filter { it.photoCount > 0 }
            .sortedWith(compareByDescending<Option> { it.loaded })
            .toList()

    /**
     * 面板要渲染的层：**只有已加载的层才出现**。
     *
     * 这是第 4 轮批复的核心——「还没在选择加载图层里选图层的时候，下面不要列出任何图层」。
     * 单选 = 至多一条；手工叠开多层 = 逐层列出（不隐藏用户自己开的层）。
     */
    fun visibleGroups(
        groups: List<PhotoMarkGroup>,
        flags: Map<String, PhotoMarkLayerKeys.Flags>,
    ): List<PhotoMarkGroup> =
        groups.filter { isLoaded(it.name, flags) }


    /**
     * 下拉显示文案。
     *
     * 直接拍照 / 未定位现在也进选项（否则它们的照片没有入口），所以一并计入；
     * 已加载层若照片被外部删除（选项里消失）仍计入——否则文案会在
     * 「有开关无数据」时撒谎说没加载。
     */
    fun label(
        groups: List<PhotoMarkGroup>,
        flags: Map<String, PhotoMarkLayerKeys.Flags>,
    ): String {
        val loaded = groups.filter { isLoaded(it.name, flags) }
        return when (loaded.size) {
            0 -> PLACEHOLDER
            1 -> loaded.first().name
            else -> "已加载 ${loaded.size} 层"
        }
    }

    /** 选项文本：「层名（N 张）」——照片数让「为什么这层值得加载」一眼可见。 */
    fun optionText(option: Option): String = "${option.name}（${option.photoCount} 张）"
}
