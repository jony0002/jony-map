package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 文件扫描结果与持久化列表合并规则单测（块2a-1，R4 补条 2/5）。 */
class LayerRegistryTest {

    private val shpPath = "/storage/emulated/0/JonyMap/data/小班/小班.shp"

    private fun geoLayer() = MapLayer(
        id = "g1",
        name = "geo",
        type = LayerType.GEOJSON,
        features = listOf(
            MapFeature(
                name = "点1",
                type = FeatureType.POINT,
                coordinates = listOf(GeoCoordinate(30.0, 120.0)),
            )
        ),
    )

    @Test
    fun `M-01 扫描到的新SHP层追加进列表_重启扫描出现`() {
        val merged = LayerRegistry.merge(
            persisted = emptyList(),
            scanned = listOf(LayerRegistry.ScannedRef(shpPath, "小班")),
        )
        assertEquals(1, merged.size)
        val layer = merged.first()
        assertEquals(LayerType.SHP, layer.type)
        assertEquals("小班", layer.name)
        assertEquals(shpPath, layer.filePath)
        assertTrue(layer.features.isEmpty())
    }

    @Test
    fun `M-02 已存在SHP层保留id与显隐_显示名以sidecar为准`() {
        val existing = MapLayer(
            id = "fixed-id",
            name = "旧名",
            type = LayerType.SHP,
            filePath = shpPath,
            isVisible = false,
            color = 123,
            features = emptyList(),
        )
        val merged = LayerRegistry.merge(
            persisted = listOf(existing),
            scanned = listOf(LayerRegistry.ScannedRef(shpPath.replace('/', '\\'), "新名")),
        )
        assertEquals(1, merged.size)
        val layer = merged.first()
        assertEquals("fixed-id", layer.id)
        assertEquals("新名", layer.name)
        assertTrue(!layer.isVisible)
        assertEquals(123, layer.color)
    }

    @Test
    fun `M-03 磁盘缺失或半套的SHP层从列表移除`() {
        val ghost = MapLayer(id = "gone", name = "没了", type = LayerType.SHP, filePath = "/x/没了.shp")
        val merged = LayerRegistry.merge(persisted = listOf(ghost), scanned = emptyList())
        assertTrue(merged.isEmpty())
    }

    @Test
    fun `M-04 非SHP层原样保留_不受扫描影响`() {
        val geo = geoLayer()
        val kml = MapLayer(id = "k1", name = "kml", type = LayerType.KML)
        val merged = LayerRegistry.merge(persisted = listOf(geo, kml), scanned = emptyList())
        assertEquals(listOf(geo, kml), merged)
    }

    @Test
    fun `M-05 顺序稳定_已有在前新增在后`() {
        val geo = geoLayer()
        val shpA = MapLayer(id = "a", name = "A", type = LayerType.SHP, filePath = "/d/A/A.shp")
        val merged = LayerRegistry.merge(
            persisted = listOf(geo, shpA),
            scanned = listOf(
                LayerRegistry.ScannedRef("/d/A/A.shp", "A"),
                LayerRegistry.ScannedRef("/d/B/B.shp", "B"),
            ),
        )
        assertEquals(listOf("geo", "A", "B"), merged.map { it.name })
        assertEquals(listOf("g1", "a"), merged.take(2).map { it.id })
    }

    @Test
    fun `P-01 persistable 过滤主库层_其余类型原样保留`() {
        val geo = geoLayer()
        val kml = MapLayer(id = "k1", name = "kml", type = LayerType.KML)
        val shp = MapLayer(id = "s1", name = "shp", type = LayerType.SHP, filePath = "/d/s/s.shp")
        val main = MapLayer(id = "m1", name = "main", type = LayerType.MAIN_DB)
        val out = LayerRegistry.persistable(listOf(main, geo, shp, kml))
        assertEquals(listOf("geo", "shp", "kml"), out.map { it.name })
        assertTrue(out.none { it.type == LayerType.MAIN_DB })
    }

    @Test
    fun `P-02 旧版本污染JSON含主库层副本_load过滤后可自愈`() {
        // V-2 真机现场：显隐/重命名触发全量保存，把 MAIN_DB 写入 map_layers.json；
        // 读取时经 persistable 过滤 → 主库层不再出现在持久化列表，merge 也不复活。
        val mainCopy = MapLayer(id = "m1", name = "v2xiaoban", type = LayerType.MAIN_DB)
        val kml = MapLayer(id = "k1", name = "kml", type = LayerType.KML)
        val persisted = LayerRegistry.persistable(listOf(mainCopy, kml))
        assertEquals(listOf("kml"), persisted.map { it.name })
        val merged = LayerRegistry.merge(persisted = persisted, scanned = emptyList())
        assertTrue(merged.none { it.type == LayerType.MAIN_DB })
    }
}
