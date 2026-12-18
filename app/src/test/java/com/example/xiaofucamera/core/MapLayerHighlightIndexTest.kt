package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.SelectedSpot
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 「选中 → 高亮下标」的判定测试。
 *
 * 这条链路和 AR 环共用同一套匹配规则，必须与 [MapLayerSpotRingTest] 同步演进：
 * 环取错要素、高亮取错要素是同一个 bug 的两个症状（v0.2.4 r38 真机发现：
 * KMZ 6 个面全叫 "0"，点第三个面却高亮第一个面）。
 */
class MapLayerHighlightIndexTest {

    private fun ring(vararg lonLat: Double): List<GeoCoordinate> =
        (0 until lonLat.size / 2).map {
            GeoCoordinate(latitude = lonLat[it * 2 + 1], longitude = lonLat[it * 2])
        }

    private fun polygon(name: String, vararg lonLat: Double) =
        MapFeature(name = name, type = FeatureType.POLYGON, coordinates = ring(*lonLat))

    private fun layer(name: String, vararg features: MapFeature) = MapLayer(
        name = name,
        type = LayerType.KMZ,
        isVisible = true,
        features = features.toList(),
    )

    @Test
    fun noSelectionOrOtherLayer_givesNoHighlight() {
        val l = layer("ar", polygon("0", 100.0, 30.0, 101.0, 30.0, 101.0, 31.0))
        assertEquals(-1, MapLayerHighlightIndex.indexOf(l, null))
        assertEquals(
            -1,
            MapLayerHighlightIndex.indexOf(
                l, SelectedSpot(packName = "别的层", spotId = "0")
            )
        )
    }

    @Test
    fun duplicateNames_followFeatureIndexNotFirstName() {
        val l = layer(
            "ar",
            polygon("0", 100.0, 30.0, 101.0, 30.0, 101.0, 31.0),
            polygon("0", 101.0, 31.0, 102.0, 31.0, 102.0, 32.0),
            polygon("0", 102.0, 32.0, 103.0, 32.0, 103.0, 33.0),
        )
        // 无下标（旧数据）→ 名字回查取第一个同名面
        assertEquals(
            0,
            MapLayerHighlightIndex.indexOf(l, SelectedSpot(packName = "ar", spotId = "0"))
        )
        // 有下标 → 精确落在用户点的那个面
        assertEquals(
            2,
            MapLayerHighlightIndex.indexOf(
                l, SelectedSpot(packName = "ar", spotId = "0", featureIndex = 2)
            )
        )
    }

    @Test
    fun nameMatchStillWorksWhenNamesAreUnique() {
        val l = layer(
            "测试林班",
            polygon("大班-1", 100.0, 30.0, 101.0, 30.0, 101.0, 31.0),
            polygon("小班-7", 101.0, 31.0, 102.0, 31.0, 102.0, 32.0),
        )
        assertEquals(
            1,
            MapLayerHighlightIndex.indexOf(
                l, SelectedSpot(packName = "测试林班", spotId = "小班-7")
            )
        )
    }

    /**
     * r52 语义变更留痕：旧实现在 `featureIndex` 直取分支里写死 `type == POLYGON`，
     * 于是"下标指向点要素"会**故意**回退到名字匹配（见下方 comment 的历史版本）。
     * 现在点/线也画高亮（`FeatureOverlay` 补了对应分支），所以下标指向点要素时
     * **应当**直接采信它 —— 否则点要素永远高亮不到自己。
     *
     * 这条用例被改写而不是删除：越界下标仍必须回退到名字匹配，这部分行为没变。
     */
    @Test
    fun outOfRangeIndexFallsBackToName() {
        val l = layer(
            "ar",
            // 下标 0 是点要素：r52 起点要素同样是合法高亮目标
            MapFeature(
                name = "0",
                type = FeatureType.POINT,
                coordinates = listOf(GeoCoordinate(30.5, 100.5)),
            ),
            polygon("0", 101.0, 31.0, 102.0, 31.0, 102.0, 32.0),
        )
        // 下标指向点要素 → 直接采信（不再回退到第一个同名面）
        assertEquals(
            0,
            MapLayerHighlightIndex.indexOf(
                l, SelectedSpot(packName = "ar", spotId = "0", featureIndex = 0)
            )
        )
        // 越界下标仍回退到名字匹配（名字 "0" 的第一个命中是下标 0 的点）
        assertEquals(
            0,
            MapLayerHighlightIndex.indexOf(
                l, SelectedSpot(packName = "ar", spotId = "0", featureIndex = 99)
            )
        )
        // 名字回查不再限定面：第一个同名要素就是答案
        assertEquals(
            0,
            MapLayerHighlightIndex.indexOf(l, SelectedSpot(packName = "ar", spotId = "0"))
        )
    }
}
