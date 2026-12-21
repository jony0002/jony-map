package com.example.xiaofucamera.core

import com.example.xiaofucamera.core.layer.LayerCrsRules
import com.example.xiaofucamera.core.layer.ShpImportRules
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.ShpLayerMeta
import com.example.xiaofucamera.domain.model.VectorSpotLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 块2a-3：采集选层按 shpMeta 判定（C-09 ~ C-14）。 */
class MapCollectRulesMetaTest {

    private fun meta(
        count: Int = 5,
        collectable: Boolean = true,
        reason: String? = null,
        shapeType: Int = 5,
    ) = ShpLayerMeta(
        featureCount = count,
        geometryType = FeatureType.POLYGON,
        shapeType = shapeType,
        crsClass = "EPSG:4490",
        crsLabel = "CGCS2000 经纬度（EPSG:4490）",
        origin = "IMPORTED",
        collectable = collectable,
        blockReason = reason,
        nameField = "NAME",
    )

    private fun shp(name: String, m: ShpLayerMeta?) =
        MapLayer(name = name, type = LayerType.SHP, shpMeta = m)

    @Test
    fun `C-09 非空SHP_meta可采集_可选且要素数取meta`() {
        val layer = shp("非空", meta(count = 1500))
        assertTrue(MapCollectRules.isCollectable(layer))
        assertNull(MapCollectRules.unavailableHint(layer))
        assertEquals(1500, MapCollectRules.featureCountOf(layer))
    }

    @Test
    fun `C-10 空SHP层置灰_空层提示`() {
        val layer = shp("空层", meta(count = 0, collectable = false, reason = ShpImportRules.HINT_SHP_EMPTY))
        assertFalse(MapCollectRules.isCollectable(layer))
        assertEquals("空层 · 块3手绘开放", MapCollectRules.unavailableHint(layer))
        assertEquals(0, MapCollectRules.featureCountOf(layer))
    }

    // C-10b（块3 拍板 ②）：空层 meta collectable=true（其余门全过）→ 可选可手绘
    @Test
    fun `C-10b 空层meta放开后可选`() {
        val layer = shp("空层", meta(count = 0, collectable = true))
        assertTrue(MapCollectRules.isCollectable(layer))
        assertNull(MapCollectRules.unavailableHint(layer))
        assertEquals(0, MapCollectRules.featureCountOf(layer))
    }

    @Test
    fun `C-11 非4490只读_不可进入采集`() {
        val layer = shp("wgs84", meta(collectable = false, reason = ShpImportRules.HINT_CRS_NOT_4490))
        assertFalse(MapCollectRules.isCollectable(layer))
        assertEquals("非 EPSG:4490（只读，不转换）", MapCollectRules.unavailableHint(layer))
    }

    @Test
    fun `C-12 混合与ZM只读`() {
        val mixed = shp("混合", meta(collectable = false, reason = ShpImportRules.HINT_GEOM_MIXED))
        val zm = shp("zm", meta(collectable = false, reason = ShpImportRules.HINT_GEOM_ZM, shapeType = 15))
        assertFalse(MapCollectRules.isCollectable(mixed))
        assertEquals("混合/不支持的几何类型（只读）", MapCollectRules.unavailableHint(mixed))
        assertFalse(MapCollectRules.isCollectable(zm))
        assertEquals("Z/M 几何（只读，暂不支持采集）", MapCollectRules.unavailableHint(zm))
    }

    @Test
    fun `C-13 旧数据无meta退回features判定_不假可用`() {
        val emptyOld = MapLayer(name = "旧空", type = LayerType.SHP, features = emptyList())
        assertFalse(MapCollectRules.isCollectable(emptyOld))
        assertEquals("空层 · 块3手绘开放", MapCollectRules.unavailableHint(emptyOld))
        val nonEmptyOld = MapLayer(
            name = "旧非空",
            type = LayerType.SHP,
            features = listOf(
                MapFeature(name = "点1", type = FeatureType.POINT, coordinates = listOf(GeoCoordinate(30.0, 120.0)))
            ),
        )
        assertTrue(MapCollectRules.isCollectable(nonEmptyOld))
        assertNull(MapCollectRules.unavailableHint(nonEmptyOld))
    }

    @Test
    fun `C-14 选层栏列GeoJSON与全部SHP_不列KML等`() {
        val all = listOf(
            MapLayer(name = "kml", type = LayerType.KML),
            shp("导入SHP", meta()),
            shp("空SHP", meta(count = 0, collectable = false, reason = ShpImportRules.HINT_SHP_EMPTY)),
            MapLayer(name = "geo", type = LayerType.GEOJSON),
            MapLayer(name = "pack", type = LayerType.SPOT_PACK),
        )
        assertEquals(
            listOf("导入SHP", "空SHP", "geo"),
            MapCollectRules.editableLayers(all).map { it.name }
        )
    }

    @Test
    fun `S-05 面板单行规则_已注册SHP不重复出运行时行`() {
        val rtManaged = VectorSpotLayer("导入SHP", "导入SHP.shp", "NAME", emptyArray(), emptyArray(),
            com.example.xiaofucamera.data.spot.SpotGeometryStore(0, emptyList(), emptyList(), DoubleArray(0), IntArray(0), IntArray(0), "/d/导入SHP/导入SHP.shp", null, 1))
        val rtLegacy = VectorSpotLayer("旧层", "旧层.shp", "", emptyArray(), emptyArray(),
            com.example.xiaofucamera.data.spot.SpotGeometryStore(0, emptyList(), emptyList(), DoubleArray(0), IntArray(0), IntArray(0), "/files/vector_import/旧层/旧层.shp", null, 1))
        val layers = listOf(
            MapLayer(name = "导入SHP", type = LayerType.SHP, filePath = "/d/导入SHP/导入SHP.shp", shpMeta = meta())
        )
        val visible = LayerPanelRules.runtimeLayersWithoutShpCounterpart(listOf(rtManaged, rtLegacy), layers)
        assertEquals(listOf("旧层"), visible.map { it.layerName })
        // 计数：运行时余 1 + 图层 1 + 影像 3
        assertEquals(5, LayerPanelRules.vectorGroupCount(visible.size, layers.size))
    }
}
