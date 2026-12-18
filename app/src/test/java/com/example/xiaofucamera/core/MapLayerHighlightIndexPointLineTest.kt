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
 * 点/线要素也要能高亮（v0.2.4 r52）。
 *
 * 旧实现 `indexOf` 里写死 `type == POLYGON`，于是 KML 里的点和线选中后
 * `highlightIndex` 永远是 -1 —— 真机表现就是"状态栏有编号、地图上一点反应没有"，
 * 用户据此判定为假选中。这条用例把"任何类型都能按坐标/下标取到"钉住。
 */
class MapLayerHighlightIndexPointLineTest {

    private fun layer(vararg features: MapFeature) = MapLayer(
        name = "point",
        type = LayerType.KMZ,
        isVisible = true,
        features = features.toList(),
    )

    private fun point(name: String, lon: Double, lat: Double, attrs: Map<String, String> = emptyMap()) =
        MapFeature(
            name = name,
            type = FeatureType.POINT,
            coordinates = listOf(GeoCoordinate(latitude = lat, longitude = lon)),
            extendedData = attrs,
        )

    private fun line(name: String, attrs: Map<String, String> = emptyMap()) = MapFeature(
        name = name,
        type = FeatureType.LINE,
        coordinates = listOf(
            GeoCoordinate(latitude = 29.6052, longitude = 114.4860),
            GeoCoordinate(latitude = 29.6054, longitude = 114.4848),
        ),
        extendedData = attrs,
    )

    @Test
    fun pointFeatureIsHighlightedByIndex() {
        val l = layer(
            point("0", 114.4849, 29.6054),
            point("0", 114.4858, 29.6052),
        )
        val sel = SelectedSpot(packName = "point", spotId = "0", featureIndex = 1)
        assertEquals(1, MapLayerHighlightIndex.indexOf(l, sel))
    }

    @Test
    fun lineFeatureIsHighlightedByIndex() {
        val l = layer(line("线"))
        val sel = SelectedSpot(packName = "point", spotId = "线", featureIndex = 0)
        assertEquals(0, MapLayerHighlightIndex.indexOf(l, sel))
    }

    @Test
    fun pointIsHighlightedBySpotIdWhenIndexMissing() {
        val l = layer(
            point("0", 114.4849, 29.6054, attrs = mapOf("fid" to "0")),
            point("0", 114.4858, 29.6052, attrs = mapOf("fid" to "1")),
        )
        // 设了 ID 字段时，spotId 就是字段值：fid=1 必须落到第 2 个点，不能因为名字都叫 "0" 取第一个
        val idLayer = l.copy(idField = "fid")
        assertEquals(
            1,
            MapLayerHighlightIndex.indexOf(
                idLayer,
                SelectedSpot(packName = "point", spotId = "1"),
            ),
        )
    }
}
