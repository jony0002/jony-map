package com.example.xiaofucamera.data.photomark

import com.example.xiaofucamera.domain.model.PhotoMarkGroup
import com.example.xiaofucamera.domain.model.PhotoMarkGroupType
import com.example.xiaofucamera.domain.model.PhotoMarkItem

/**
 * 照片标记层的「每层两开关」应用规则（v0.2.2 子项②，纯函数可单测）。
 *
 * 两开关语义：
 * - **加载照片**（[PhotoMarkLayerKeys.Flags.loadPhotos]）：关 → 该层照片不参与
 *   展示（面板空壳、地图无箭头），即「不加载」；开 → 完整分组。
 * - **地图显示**（[PhotoMarkLayerKeys.Flags.mapVisible]）：关 → 已加载也不画箭头
 *   （只在面板看列表）。
 *
 * r28 起**不再提供「把未加载层收敛成空壳」的规则**：内容收敛会让该层照片数变 0，
 * 「加载图层」下拉按「只列有照片的层」过滤时该层直接消失，用户切走后无法切回。
 * 开关只作用于展示筛选（[isLoaded] / [isMapVisible] / [mapItems]），
 * 分组内容恒为磁盘扫描原样。
 *
 * 常驻组例外（批复 2 原文「直接拍照组常驻不落键」）：
 * [PhotoMarkGroupType.DIRECT] / [PhotoMarkGroupType.UNLOCATED] 不受任何开关影响，
 * 加载恒开、地图显示恒开（UNLOCATED 本就没有地理坐标，画不出箭头）。
 */
object PhotoMarkLayerRules {

    /** 该组照片是否加载（用于面板展示：false → 空壳行）。 */
    fun isLoaded(group: PhotoMarkGroup, flags: PhotoMarkLayerKeys.Flags?): Boolean =
        when (group.type) {
            PhotoMarkGroupType.DIRECT, PhotoMarkGroupType.UNLOCATED -> true
            PhotoMarkGroupType.SPOT -> flags?.loadPhotos == true
        }

    /** 该组箭头是否进地图。 */
    fun isMapVisible(group: PhotoMarkGroup, flags: PhotoMarkLayerKeys.Flags?): Boolean =
        when (group.type) {
            PhotoMarkGroupType.DIRECT, PhotoMarkGroupType.UNLOCATED -> true
            PhotoMarkGroupType.SPOT -> flags?.loadPhotos == true && flags.mapVisible
        }

    /** 地图箭头数据源：按「地图显示」逐组过滤后摊平（顺序保持面板分组顺序）。 */
    fun mapItems(
        groups: List<PhotoMarkGroup>,
        flags: Map<String, PhotoMarkLayerKeys.Flags>,
    ): List<PhotoMarkItem> = buildList {
        groups.forEach { group ->
            if (!isMapVisible(group, flags[group.name])) return@forEach
            group.spotGroups.forEach { addAll(it.items) }
            addAll(group.directItems)
        }
    }
}
