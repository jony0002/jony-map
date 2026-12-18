package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.MapFeature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * KML 要素 → 任务包（r56b）。
 *
 * 这组用例的核心不是"能不能转"，而是**内存语义**：`Spot.ring` 必须与要素的坐标表
 * 是同一实例（`assertSame`）。r56a 的两次 OOM 就是这段代码把每个环复制成了
 * GeoJSON 树（1 万图斑 ≈ 千万级对象，JVM 实测常驻 +643MB）。
 */
class SpotPackBuilderTest {

    @Test
    fun `ring 与要素坐标是同一实例，零拷贝`() {
        val feature = polygon("f1", listOf(GeoCoordinate(29.0, 114.0), GeoCoordinate(29.1, 114.1)))
        val pack = SpotPackBuilder.fromFeatures("包", listOf(feature), "YBH")
        assertEquals(1, pack.spots.size)
        // 关键断言：不是 equals，是同一个 List
        assertSame(feature.coordinates, pack.spots[0].ring)
    }

    @Test
    fun `不建 GeoJSON 树：geometry 为 null`() {
        val pack = SpotPackBuilder.fromFeatures("包", listOf(polygon("f1", ring())), "YBH")
        assertNull(pack.spots[0].geometry)
    }

    @Test
    fun `只把面要素转成图斑`() {
        val features = listOf(
            polygon("面", ring()),
            MapFeature(id = "点", name = "点", type = FeatureType.POINT, coordinates = ring()),
            MapFeature(id = "线", name = "线", type = FeatureType.LINE, coordinates = ring()),
        )
        val pack = SpotPackBuilder.fromFeatures("包", features, null)
        assertEquals(1, pack.spots.size)
        assertEquals("面", pack.spots[0].spotId)
    }

    @Test
    fun `质心是顶点均值`() {
        val feature = polygon(
            "f1",
            listOf(
                GeoCoordinate(29.0, 114.0),
                GeoCoordinate(29.2, 114.4),
            ),
        )
        val centroid = SpotPackBuilder.fromFeatures("包", listOf(feature), null).spots[0].centroid!!
        assertEquals(29.1, centroid.lat, 1e-9)
        assertEquals(114.2, centroid.lon, 1e-9)
    }

    @Test
    fun `spotId 优先取 idField 的值，缺该字段时退回要素名`() {
        val withId = polygon("要素A", ring(), mapOf("YBH" to "A0001"))
        val withoutId = polygon("要素B", ring(), emptyMap())
        val pack = SpotPackBuilder.fromFeatures("包", listOf(withId, withoutId), "YBH")
        // 有字段值 → 用它；缺字段 → 既有降级路径（要素名清洗），不是跳过
        assertEquals(2, pack.spots.size)
        assertEquals("A0001", pack.spots[0].spotId)
        assertEquals("要素B", pack.spots[1].spotId)
    }

    @Test
    fun `要素名为空且无字段值时才跳过`() {
        val nameless = MapFeature(
            id = "x", name = "  ", type = FeatureType.POLYGON,
            coordinates = ring(), extendedData = emptyMap(),
        )
        assertTrue(SpotPackBuilder.fromFeatures("包", listOf(nameless), "YBH").spots.isEmpty())
    }

    @Test
    fun `包名与版本沿用契约 v1`() {
        val pack = SpotPackBuilder.fromFeatures("我的包", listOf(polygon("f1", ring())), null)
        assertEquals("我的包", pack.packName)
        assertEquals(1, pack.version)
    }

    @Test
    fun `空要素表产出空包而不是崩`() {
        val pack = SpotPackBuilder.fromFeatures("空包", emptyList(), "YBH")
        assertTrue(pack.spots.isEmpty())
    }

    private fun ring() = listOf(GeoCoordinate(29.0, 114.0), GeoCoordinate(29.1, 114.1))

    private fun polygon(
        id: String,
        coordinates: List<GeoCoordinate>,
        data: Map<String, String> = mapOf("YBH" to "A0001"),
    ) = MapFeature(
        id = id,
        name = id,
        type = FeatureType.POLYGON,
        coordinates = coordinates,
        extendedData = data,
    )
}
