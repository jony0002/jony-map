package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.ColumnarRow
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 属性列式化（r56b）：值不能变、顺序不能变、幂等、纯几何图层不动。
 */
class MapLayerColumnizerTest {

    @Test
    fun `列式化后每个属性逐字不变`() {
        val layer = layer(
            feature("f1", mapOf("YBH" to "A1", "DLMC" to "乔木林地")),
            feature("f2", mapOf("YBH" to "A2")),
        )
        val result = MapLayerColumnizer.columnize(layer)
        assertEquals("A1", result.features[0].extendedData["YBH"])
        assertEquals("乔木林地", result.features[0].extendedData["DLMC"])
        assertEquals("A2", result.features[1].extendedData["YBH"])
        assertEquals(null, result.features[1].extendedData["DLMC"])
        assertEquals(2, result.features[0].extendedData.size)
        assertEquals(1, result.features[1].extendedData.size)
    }

    @Test
    fun `列式化后行是 ColumnarRow，且整层共享同一张表`() {
        val result = MapLayerColumnizer.columnize(
            layer(feature("f1", mapOf("A" to "x")), feature("f2", mapOf("A" to "y")))
        )
        val first = result.features[0].extendedData as ColumnarRow
        val second = result.features[1].extendedData as ColumnarRow
        assertSame(first.table, second.table)
        assertEquals(0, first.rowIndex)
        assertEquals(1, second.rowIndex)
    }

    @Test
    fun `幂等：已经列式的图层原样返回同一实例`() {
        val once = MapLayerColumnizer.columnize(layer(feature("f1", mapOf("A" to "x"))))
        val twice = MapLayerColumnizer.columnize(once)
        assertSame(once, twice)
    }

    @Test
    fun `无属性的纯几何图层原样返回`() {
        val original = layer(feature("f1", emptyMap()), feature("f2", emptyMap()))
        assertSame(original, MapLayerColumnizer.columnize(original))
    }

    @Test
    fun `空图层原样返回`() {
        val original = MapLayer(name = "空", type = LayerType.KML, features = emptyList())
        assertSame(original, MapLayerColumnizer.columnize(original))
    }

    @Test
    fun `批量列式化：无属性图层不产生新实例`() {
        val withAttrs = layer(feature("f1", mapOf("A" to "x")))
        val noAttrs = MapLayer(name = "纯几何", type = LayerType.KML, features = listOf(feature("f9", emptyMap())))
        val result = MapLayerColumnizer.columnizeAll(listOf(withAttrs, noAttrs))
        assertTrue(result[0].features[0].extendedData is ColumnarRow)
        assertSame(noAttrs, result[1])
    }

    @Test
    fun `批量列式化：全部无需改动时返回原列表实例`() {
        val layers = listOf(MapLayer(name = "空", type = LayerType.KML))
        assertSame(layers, MapLayerColumnizer.columnizeAll(layers))
    }

    @Test
    fun `列式化不动几何与名称`() {
        val original = layer(feature("f1", mapOf("A" to "x")))
        val result = MapLayerColumnizer.columnize(original)
        assertEquals(original.features[0].coordinates, result.features[0].coordinates)
        assertEquals(original.features[0].name, result.features[0].name)
        assertEquals(original.name, result.name)
        assertEquals(original.id, result.id)
    }

    private fun layer(vararg features: MapFeature) =
        MapLayer(name = "层", type = LayerType.KML, features = features.toList())

    private fun feature(id: String, data: Map<String, String>) = MapFeature(
        id = id,
        name = id,
        type = FeatureType.POLYGON,
        coordinates = listOf(GeoCoordinate(29.0, 114.0), GeoCoordinate(29.1, 114.1)),
        extendedData = data,
    )
}
