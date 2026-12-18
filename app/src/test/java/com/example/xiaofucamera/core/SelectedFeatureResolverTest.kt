package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.SelectedSpot
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * v0.2.2 追加批次第 1 件（Bug A 根治）单测：
 * 重复 ID 场景下，选中要素下标必须来自点选直传的 featureIndex，
 * 而不是 `spotIds.indexOfFirst` 的首个同值要素。
 *
 * 真实数据参照：186k 样例层 idField=TBBH，唯一值 1578/186239，
 * `#97815` 的 TBBH=196 全库 217 个同值，首个同值要素在 22km 外。
 */
class SelectedFeatureResolverTest {

    /** 模拟 186k 层的一个小区间：TBBH=196 重复 3 次，其余唯一。 */
    private val spotIds = arrayOf<String?>(
        "97815", // 0：首个同值（22km 外）——indexOfFirst 会错误命中这里
        "97816",
        "1000",
        "97815", // 3：真正点选命中的要素
        "97817",
        "97815", // 5：第三个同值
    )
    private val rawIds = arrayOf("196", "196", "abc", "196", "196", "196")
    private val layerName = "test"

    private fun selection(index: Int?) =
        SelectedSpot(packName = layerName, spotId = "97815", rawSpotId = "196", featureIndex = index)

    @Test
    fun duplicateId_directIndexWinsOverFirstMatch() {
        // 点选命中第 3 个要素：直传 3 → 高亮/属性/量测都取 3，而不是 0
        val idx = SelectedFeatureResolver.indexOf(selection(3), layerName, spotIds)
        assertEquals(3, idx)
        assertEquals("97815", spotIds[idx])
        assertEquals("196", rawIds[idx])
    }

    @Test
    fun duplicateId_nullIndexFallsBackToFirstMatch() {
        // 旧持久化数据（无 featureIndex）：只能按 ID 回查，接受首个同值
        assertEquals(0, SelectedFeatureResolver.indexOf(selection(null), layerName, spotIds))
    }

    @Test
    fun staleIndex_fallsBackWhenSpotIdMismatch() {
        // 图层被替换后旧下标失效：spotIds[1] != 97815 → 回查兜底（不能画错要素）
        assertEquals(0, SelectedFeatureResolver.indexOf(selection(1), layerName, spotIds))
    }

    @Test
    fun outOfRangeIndex_fallsBack() {
        assertEquals(0, SelectedFeatureResolver.indexOf(selection(99), layerName, spotIds))
        assertEquals(0, SelectedFeatureResolver.indexOf(selection(-1), layerName, spotIds))
    }

    @Test
    fun layerMismatch_returnsMinusOne() {
        val other = selection(3).copy(packName = "t1500")
        assertEquals(-1, SelectedFeatureResolver.indexOf(other, layerName, spotIds))
    }

    @Test
    fun missingSelectionOrUnknownId_returnsMinusOne() {
        assertEquals(-1, SelectedFeatureResolver.indexOf(null, layerName, spotIds))
        val unknown = SelectedSpot(packName = layerName, spotId = "不存在", featureIndex = 2)
        assertEquals(-1, SelectedFeatureResolver.indexOf(unknown, layerName, spotIds))
    }

    @Test
    fun eachDuplicateResolvesToItsOwnIndex() {
        // 三个同值要素分别点选：各自下标必须独立（归档/PIP 用错几何的回归）
        listOf(0, 3, 5).forEach { target ->
            assertEquals(target, SelectedFeatureResolver.indexOf(selection(target), layerName, spotIds))
        }
    }
}
