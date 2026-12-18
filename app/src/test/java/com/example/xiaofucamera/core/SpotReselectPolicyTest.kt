package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.SelectedSpot
import com.example.xiaofucamera.domain.model.SpotHitCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「再次点击已选要素 = 取消选择」的身份判定（12-05 批复）。
 *
 * 这组用例锁的是**身份口径**，不是命中几何：命中由 `SpotHitTester` 负责，
 * 这里只回答"命中的这个是不是当前选中的那个"。相机页与地图页共用同一份实现，
 * 所以这里红了，两页的取消语义就一起错。
 *
 * 动机记档：图斑满屏（现场 KMZ 常整片铺满）时没有空白可点，旧口径下取消不掉，
 * 只能退出重进——同类问题在 r56d 的 LOD 选择命中里还要再面对一次。
 */
class SpotReselectPolicyTest {

    private fun candidate(
        name: String,
        idx: Int?,
        layer: String = "林班",
    ) = SpotHitCandidate(
        layerName = layer,
        spotId = "sp-$name",
        rawSpotId = name,
        featureIndex = idx,
        label = name,
    )

    private fun selection(
        name: String = "A1",
        idx: Int? = 1,
        layer: String = "林班",
    ) = SelectedSpot(packName = layer, spotId = "sp-$name", rawSpotId = name, featureIndex = idx)

    @Test
    fun `同名同下标 → 是已选要素`() {
        assertTrue(SpotReselectPolicy.isSelected(selection(), "林班", 1, "sp-A1"))
    }

    @Test
    fun `同图层不同下标 → 不是已选要素（同名要素不能被当成同一个）`() {
        // ArcGIS 导出的 KMZ 常见要素名全同，只比 ID 会把第 7 个当成第 1 个
        assertFalse(SpotReselectPolicy.isSelected(selection(idx = 1), "林班", 7, "sp-A1"))
    }

    @Test
    fun `不同图层同下标同 ID → 不是已选要素`() {
        assertFalse(SpotReselectPolicy.isSelected(selection(), "小班", 1, "sp-A1"))
    }

    @Test
    fun `下标缺失时回退比 ID`() {
        assertTrue(SpotReselectPolicy.isSelected(selection(idx = null), "林班", null, "sp-A1"))
        assertFalse(SpotReselectPolicy.isSelected(selection(idx = null), "林班", null, "sp-A2"))
        // 两边都没 ID 时无法证明是同一个 → 不取消（宁可再选一次，也不误清）
        assertFalse(SpotReselectPolicy.isSelected(selection(idx = null), "林班", null, null))
    }

    @Test
    fun `未选中时任何命中都不算已选`() {
        assertFalse(SpotReselectPolicy.isSelected(null, "林班", 1, "sp-A1"))
        assertEquals(-1, SpotReselectPolicy.indexOfSelected(null, listOf(candidate("A1", 1))))
    }

    @Test
    fun `候选列表里能定位已选要素的下标`() {
        val hits = listOf(candidate("A1", 1), candidate("A2", 2), candidate("A3", 3))
        assertEquals(1, SpotReselectPolicy.indexOfSelected(selection(name = "A2", idx = 2), hits))
        assertEquals(-1, SpotReselectPolicy.indexOfSelected(selection(name = "A9", idx = 9), hits))
    }
}
