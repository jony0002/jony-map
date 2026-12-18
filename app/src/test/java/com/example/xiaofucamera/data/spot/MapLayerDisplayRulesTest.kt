package com.example.xiaofucamera.data.spot

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.VectorSpotLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图层可见性/可选的单一判定处（地图页 + 相机页大地图 + 相机页缩略图共用）。
 *
 * 这组断言的目的不是"测排序"，而是**把三处渲染的筛选口径钉死在同一份函数上**：
 * 谁要是再在某个页面里手写一句 `filter { it.isVisible }`，行为就会在下次
 * 改默认值时悄悄分叉（"地图上有、相机页没有"正是这么来的）。
 */
class MapLayerDisplayRulesTest {

    private fun vectorLayer(name: String): VectorSpotLayer {
        val store = SpotGeometryStore(
            featureCount = 1,
            rings = listOf(floatArrayOf(100f, 30f, 101f, 30f, 101f, 31f)),
            mbrs = listOf(floatArrayOf(100f, 30f, 101f, 31f)),
            centroids = DoubleArray(2),
            recordOffsets = IntArray(1),
            recordContentLens = IntArray(1),
            shpPath = null,
            prjWkt = null,
            shapeType = 5,
        )
        return VectorSpotLayer(
            layerName = name,
            sourceName = "$name.shp",
            idField = "ID",
            spotIds = arrayOf("1"),
            rawSpotIds = arrayOf("1"),
            store = store,
        )
    }

    private fun mapLayer(name: String, visible: Boolean): MapLayer = MapLayer(
        name = name,
        type = LayerType.KML,
        isVisible = visible,
        features = listOf(
            MapFeature(
                name = name,
                type = FeatureType.POLYGON,
                coordinates = listOf(
                    GeoCoordinate(30.0, 100.0),
                    GeoCoordinate(30.0, 101.0),
                    GeoCoordinate(31.0, 101.0),
                ),
            )
        ),
    )

    @Test
    fun visibleVectorLayers_unregisteredDefaultsToVisible() {
        val layers = listOf(vectorLayer("A"), vectorLayer("B"))
        val flags = mapOf("B" to VectorLayerPrefs.Flags(visible = false))
        assertEquals(listOf("A"), MapLayerDisplayRules.visibleVectorLayers(layers, flags).map { it.layerName })
    }

    @Test
    fun selectableVectorLayers_requiresVisibleAndSelectable() {
        val layers = listOf(vectorLayer("A"), vectorLayer("B"), vectorLayer("C"))
        val flags = mapOf(
            "A" to VectorLayerPrefs.Flags(visible = true, selectable = false),
            "B" to VectorLayerPrefs.Flags(visible = false, selectable = true),
        )
        // 未登记的 C 默认可选；A 可选关、B 显示关 → 都不参与命中
        assertEquals(
            listOf("C"),
            MapLayerDisplayRules.selectableVectorLayers(layers, flags).map { it.layerName }
        )
    }

    @Test
    fun visibleMapLayers_filtersByIsVisible() {
        val layers = listOf(mapLayer("K1", true), mapLayer("K2", false), mapLayer("K3", true))
        assertEquals(
            listOf("K1", "K3"),
            MapLayerDisplayRules.visibleMapLayers(layers).map { it.name }
        )
    }

    @Test
    fun emptyInputs_areSafe() {
        assertTrue(MapLayerDisplayRules.visibleMapLayers(emptyList()).isEmpty())
        assertTrue(MapLayerDisplayRules.visibleVectorLayers(emptyList(), emptyMap()).isEmpty())
        assertTrue(MapLayerDisplayRules.selectableVectorLayers(emptyList(), emptyMap()).isEmpty())
    }
}
