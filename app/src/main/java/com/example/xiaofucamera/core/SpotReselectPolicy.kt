package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.SelectedSpot
import com.example.xiaofucamera.domain.model.SpotHitCandidate

/**
 * 「再次点击已选要素 = 取消选择」的身份判定（12-05 用户批复）。
 *
 * 为什么需要单独一份：命中判定（几何/容差）已经有两个出口——地图页的
 * [com.example.xiaofucamera.presentation.screen.decideMapTap] 与相机页的
 * `hitSpotCandidates`——如果各写一份「这次点到的是不是当前选中的那个」，
 * 两边迟早会分叉（历史上「地图页能点中、相机页点不中」就是这么来的）。
 * 这里只回答一个问题：**命中的这个要素，是不是当前选中的那个**。
 *
 * 身份口径（与 [SelectedFeatureResolver] 一致，不新增第二真源）：
 * 1. 图层名必须相同（不同层的同 ID 要素是两个要素）；
 * 2. 两边都有 `featureIndex` 时**只认下标**——ID 字段可能不唯一
 *    （186k 样例 TBBH 唯一值仅 1578 个），按 ID 比会把别的要素当成"同一个"；
 * 3. 下标缺失（任务包 / 旧持久化数据）才回退比 `spotId`。
 *
 * 纯函数、不碰 IO、不依赖 Android：命中路径是点按热路径，不能在这里读文件。
 */
object SpotReselectPolicy {

    /**
     * 命中的要素（[layerName] + [featureIndex] / [spotId]）是否就是 [selection]。
     *
     * @param featureIndex 命中要素在该图层内的下标；null = 该链路没有下标可用
     * @param spotId 命中要素的 ID（归档目录名口径）；null = 无 ID
     */
    fun isSelected(
        selection: SelectedSpot?,
        layerName: String,
        featureIndex: Int?,
        spotId: String?,
    ): Boolean {
        val current = selection ?: return false
        if (current.packName != layerName) return false
        // 下标是最可靠的身份：两边都有就只比它（同名要素在 KMZ 里极常见）
        if (current.featureIndex != null && featureIndex != null) {
            return current.featureIndex == featureIndex
        }
        // 下标缺失才回退 ID 比较；两边都没 ID 时无法证明是同一个 → 不取消
        return spotId != null && current.spotId == spotId
    }

    /**
     * 候选列表里是否包含当前选中的要素，返回其下标；-1 = 不包含。
     *
     * 相机页用：`hits` 是这一点的全部命中（面走列表、点/线已按距离排序），
     * 只要其中任意一条是当前选中，就按「再次点击」处理——**先判已选、再判其他**，
     * 这是批复给的优先级（多层叠置时也不替用户猜）。
     */
    fun indexOfSelected(
        selection: SelectedSpot?,
        candidates: List<SpotHitCandidate>,
    ): Int {
        if (selection == null) return -1
        return candidates.indexOfFirst { c ->
            isSelected(selection, c.layerName, c.featureIndex, c.spotId)
        }
    }
}
