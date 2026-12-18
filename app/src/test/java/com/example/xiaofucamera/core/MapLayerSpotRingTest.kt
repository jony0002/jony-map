package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「选中 → 外环」的传递断言（相机页 AR 环的地基）。
 *
 * 现场断线的直接原因就是这条链路断在最后一环：图斑任务包是纯内存的，重启后
 * 渲染层还在、任务包没了 → 能点中、环画不出来。本测试锁住"渲染层也能给环"
 * 这条兜底路径，以及它的匹配规则（要素名清洗后 == spotId）。
 */
class MapLayerSpotRingTest {

    private fun ring(vararg lonLat: Double): List<GeoCoordinate> =
        (0 until lonLat.size / 2).map {
            GeoCoordinate(latitude = lonLat[it * 2 + 1], longitude = lonLat[it * 2])
        }

    private fun layer(name: String, vararg features: MapFeature) = MapLayer(
        name = name,
        type = LayerType.KML,
        isVisible = true,
        features = features.toList(),
    )

    private fun polygon(name: String, vararg lonLat: Double) =
        MapFeature(name = name, type = FeatureType.POLYGON, coordinates = ring(*lonLat))

    @Test
    fun resolvesRingBySpotId() {
        val l = layer(
            "测试林班",
            polygon("大班-1", 114.4844, 29.6047, 114.4856, 29.6047, 114.4856, 29.6059),
        )
        val ring = MapLayerSpotRing.resolve(listOf(l), "测试林班", "大班-1")
        assertEquals(3, ring?.size)
    }

    @Test
    fun matchesBySanitizedSpotId() {
        // 导入期要素名被清洗成 spotId（非法字符 → 下划线），反查必须走同一规则
        val l = layer(
            "林班",
            polygon("2024/林改-01", 114.4844, 29.6047, 114.4856, 29.6047, 114.4856, 29.6059),
        )
        assertEquals(
            3,
            MapLayerSpotRing.resolve(listOf(l), "林班", "2024_林改-01")?.size
        )
        // 未清洗的原名不该匹配（spotId 是清洗后的值）
        assertNull(MapLayerSpotRing.resolve(listOf(l), "林班", "2024/林改-01"))
    }

    @Test
    fun unknownLayerOrSpotReturnsNull() {
        val l = layer(
            "林班",
            polygon("大班-1", 114.4844, 29.6047, 114.4856, 29.6047, 114.4856, 29.6059),
        )
        assertNull(MapLayerSpotRing.resolve(listOf(l), "别的层", "大班-1"))
        assertNull(MapLayerSpotRing.resolve(listOf(l), "林班", "不存在"))
        assertNull(MapLayerSpotRing.resolve(emptyList(), "林班", "大班-1"))
    }

    @Test
    fun pointFeatureOrTooFewVerticesReturnsNull() {
        val point = MapFeature(
            name = "点-1",
            type = FeatureType.POINT,
            coordinates = listOf(GeoCoordinate(29.6053, 114.4850)),
        )
        val tooFew = polygon("坏面", 114.4844, 29.6047, 114.4856, 29.6047)
        val l = layer("林班", point, tooFew)
        assertNull(MapLayerSpotRing.resolve(listOf(l), "林班", "点-1"))
        assertNull(MapLayerSpotRing.resolve(listOf(l), "林班", "坏面"))
    }

    // ---- v0.2.4 r38：同名要素必须按下标取环（真机 KMZ 6 个面全叫 "0"）----

    /** 三个同名面，顶点数 3/4/5 各不相同——靠顶点数就能分辨取的是哪一个。 */
    private fun sameNameLayer(): MapLayer = layer(
        "ar",
        polygon("0", 114.4840, 29.6040, 114.4842, 29.6040, 114.4842, 29.6042),
        polygon(
            "0",
            114.4850, 29.6050, 114.4852, 29.6050,
            114.4852, 29.6052, 114.4850, 29.6052,
        ),
        polygon(
            "0",
            114.4860, 29.6060, 114.4862, 29.6060, 114.4862, 29.6062,
            114.4860, 29.6062, 114.4858, 29.6062,
        ),
    )

    @Test
    fun featureIndexWinsOverDuplicateName() {
        val l = sameNameLayer()
        // 不带下标：只能取到第一个同名要素（3 顶点）——旧行为的兜底，保留但不再是首选
        assertEquals(3, MapLayerSpotRing.resolve(listOf(l), "ar", "0")?.size)
        // 带下标：取到用户真正点中的那个几何
        assertEquals(4, MapLayerSpotRing.resolve(listOf(l), "ar", "0", featureIndex = 1)?.size)
        assertEquals(5, MapLayerSpotRing.resolve(listOf(l), "ar", "0", featureIndex = 2)?.size)
    }

    @Test
    fun invalidOrNonPolygonFeatureIndexFallsBackToName() {
        val l = sameNameLayer()
        // 下标越界：不能抛，回退名字匹配（取第一个同名面）
        assertEquals(3, MapLayerSpotRing.resolve(listOf(l), "ar", "0", featureIndex = 9)?.size)
        assertEquals(3, MapLayerSpotRing.resolve(listOf(l), "ar", "0", featureIndex = -1)?.size)
        // 下标指向点要素 / 顶点不足的面：同样回退，不能让"选不中"变成"选中一个坏几何"
        val withPoint = layer(
            "ar",
            MapFeature(
                name = "0",
                type = FeatureType.POINT,
                coordinates = listOf(GeoCoordinate(29.6053, 114.4850)),
            ),
            polygon(
                "0",
                114.4850, 29.6050, 114.4852, 29.6050,
                114.4852, 29.6052, 114.4850, 29.6052,
            ),
        )
        assertEquals(4, MapLayerSpotRing.resolve(listOf(withPoint), "ar", "0", featureIndex = 0)?.size)
    }
}
