package com.example.xiaofucamera.core.geo3d

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 合成示例数据的**可导入性**闸门。
 *
 * 示例数据（`app/src/test/resources/bridge3span_design.geojson`）会随包发给现场，
 * 一旦格式与解析器脱节，现场看到的是"导入失败"而不是"示例画错了"——
 * 两者排查成本差一个数量级。所以示例本身必须有测试。
 *
 * 数据约定见 [GeoJson3D] 类注释；生成脚本的纵断口径：
 * `z = 1.2% × 里程 + 跨中抛物线预拱 0.12m`，基准为 0 号桥台桥面。
 */
class BridgeSampleGeoJsonTest {

    private fun sampleText(): String =
        javaClass.classLoader!!.getResourceAsStream("bridge3span_design.geojson")!!
            .bufferedReader(Charsets.UTF_8).use { it.readText() }

    @Test
    fun `示例数据可导入且八要素齐全`() {
        val layer = GeoJson3D.parse(sampleText(), "示例3跨桥")
        assertEquals(8, layer.features.size)
        assertEquals(ElevationSourceType.DESIGN, layer.sourceType)
        assertEquals("bridge_deck_0", layer.verticalDatum)
        assertTrue("示例必须带顶点 z（否则测不到 3D 路径）", layer.hasVertexZ)
        assertTrue(layer.warnings.isEmpty())
    }

    @Test
    fun `每个要素都带设计类元数据与顶点 z`() {
        val layer = GeoJson3D.parse(sampleText(), "示例3跨桥")
        for (f in layer.features) {
            assertEquals("design", f.extendedData[GeoJson3D.PROP_SOURCE_TYPE])
            assertEquals("bridge_deck_0", f.extendedData[GeoJson3D.PROP_VERTICAL_DATUM])
            assertTrue("${f.name} 缺顶点 z", f.coordinates.all { it.altitude != null })
        }
    }

    @Test
    fun `纵断高差符合设计口径`() {
        val layer = GeoJson3D.parse(sampleText(), "示例3跨桥")
        val center = layer.features.first { it.name == "桥面中心线" }
        assertEquals(13, center.coordinates.size)
        val z = center.coordinates.map { it.altitude!! }
        // 起点 = 基准点
        assertEquals(0.0, z.first(), 1e-6)
        // 终点 = 1.2% × 120m（桥台处无预拱）
        assertEquals(1.44, z.last(), 1e-3)
        // 跨中（第 2/6/10 个点，里程 20/60/100）比同里程纯纵坡高 0.12
        assertEquals(0.36, z[2], 1e-3)
        assertEquals(0.84, z[6], 1e-3)
        assertEquals(1.32, z[10], 1e-3)
        // 单调递增（有纵坡，无回落）
        for (i in 1 until z.size) {
            assertTrue("z 在 $i 处回落：${z[i - 1]} → ${z[i]}", z[i] > z[i - 1])
        }
    }

    @Test
    fun `桥面轮廓是闭合环`() {
        val layer = GeoJson3D.parse(sampleText(), "示例3跨桥")
        val deck = layer.features.first { it.name == "桥面轮廓" }
        val first = deck.coordinates.first()
        val last = deck.coordinates.last()
        assertEquals(first.latitude, last.latitude, 1e-9)
        assertEquals(first.longitude, last.longitude, 1e-9)
        assertEquals(first.altitude!!, last.altitude!!, 1e-9)
        // 13 + 13 + 闭合点
        assertEquals(27, deck.coordinates.size)
    }

    @Test
    fun `四个桥位点里程与高程对得上`() {
        val layer = GeoJson3D.parse(sampleText(), "示例3跨桥")
        val piers = layer.features.filter { it.name.contains("桥") && it.coordinates.size == 1 }
        assertEquals(4, piers.size)
        val zs = piers.map { it.coordinates.single().altitude!! }
        // 0 / 40 / 80 / 120 里程 → 0 / 0.48 / 0.96 / 1.44
        assertEquals(0.0, zs[0], 1e-3)
        assertEquals(0.48, zs[1], 1e-3)
        assertEquals(0.96, zs[2], 1e-3)
        assertEquals(1.44, zs[3], 1e-3)
    }

    @Test
    fun `示例的图层摘要能正常生成`() {
        val layer = GeoJson3D.parse(sampleText(), "示例3跨桥")
        val text = GeoJson3D.summaryOf(layer)
        assertNotNull(text)
        assertTrue(text.contains("8 要素"))
        assertTrue(text.contains("顶点z=有"))
    }
}
