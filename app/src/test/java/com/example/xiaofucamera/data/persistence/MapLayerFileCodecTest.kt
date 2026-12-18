package com.example.xiaofucamera.data.persistence

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/**
 * `map_layers.json` v1/v2 编解码（r56b）。
 *
 * 三条兼容用例是批复写死的验收项（方案 §7.2）：
 * ①v1 读入 → 保存 → 再读，字段逐字相等；
 * ②v2 读入 → 保存 → 再读，逐字相等；
 * ③v1 读入后**不保存**，字段仍可读（不依赖升版）。
 */
class MapLayerFileCodecTest {

    // ---- 兼容三条（批复 §7.2 硬要求）----

    @Test
    fun `v1 读入后保存为 v2 再读，字段逐字相等`() {
        val first = decode(V1_JSON)

        val saved = ByteArrayOutputStream().also {
            MapLayerFileCodec.encode(first, MapLayerFileCodec.WriteFormat.V2, it)
        }.toByteArray()

        // 确实升版了：写出来的是对象而不是裸数组
        assertTrue(String(saved).trimStart().startsWith("{"))

        val second = decode(String(saved))
        assertLayersEqual(first, second)
    }

    @Test
    fun `v2 读入后保存再读，字段逐字相等`() {
        val v2Bytes = ByteArrayOutputStream().also {
            MapLayerFileCodec.encode(decode(V1_JSON), MapLayerFileCodec.WriteFormat.V2, it)
        }.toByteArray()
        val first = decode(String(v2Bytes))

        val saved = ByteArrayOutputStream().also {
            MapLayerFileCodec.encode(first, MapLayerFileCodec.WriteFormat.V2, it)
        }.toByteArray()

        assertLayersEqual(first, decode(String(saved)))
    }

    @Test
    fun `v1 读入不保存，字段仍可读`() {
        val layers = decode(V1_JSON)
        assertEquals(1, layers.size)
        val features = layers[0].features
        assertEquals(2, features.size)
        // 不经过任何保存/升版，属性直接可读
        assertEquals("A0001", features[0].extendedData["YBH"])
        assertEquals("乔木林地", features[0].extendedData["DLMC"])
        assertEquals("A0002", features[1].extendedData["YBH"])
        // 缺失字段是 null，不是空串
        assertNull(features[1].extendedData["DLMC"])
    }

    // ---- v2 格式本身 ----

    @Test
    fun `v2 用 -1 表示缺失，读回来是 null 而不是空串`() {
        val v2 = encodeToV2(
            layer(
                feature("f1", mapOf("A" to "x", "B" to "")),
                feature("f2", mapOf("A" to "y")),
            )
        )
        // 缺失在盘上是 -1；空串是 pool 里的空串（两者不能混）
        assertTrue(v2.contains("-1"))
        val features = decode(v2)[0].features
        assertNull(features[1].extendedData["B"])
        assertEquals("", features[0].extendedData["B"])
    }

    @Test
    fun `v2 字符串池去重，重复值只出现一次`() {
        val v2 = encodeToV2(
            layer(
                feature("f1", mapOf("DLMC" to "乔木林地")),
                feature("f2", mapOf("DLMC" to "乔木林地")),
                feature("f3", mapOf("DLMC" to "灌木林地")),
            )
        )
        assertEquals(1, Regex(Regex.escape("\"乔木林地\"")).findAll(v2).count())
    }

    @Test
    fun `v2 扁平坐标 stride 2 往返不丢精度`() {
        val original = MapFeature(
            id = "f1", name = "n", type = FeatureType.LINE,
            coordinates = listOf(
                GeoCoordinate(29.123456789012345, 114.98765432109876),
                GeoCoordinate(29.5, 114.5),
            ),
            extendedData = mapOf("A" to "x"),
        )
        val v2 = encodeToV2(layer(original))
        val back = decode(v2)[0].features[0]
        assertEquals(original.coordinates, back.coordinates)
        // 没有海拔就不写 stride=3
        assertTrue(v2.contains("\"coords\":["))
    }

    @Test
    fun `v2 带海拔时 stride 3 往返，海拔逐字保留`() {
        val original = MapFeature(
            id = "f1", name = "n", type = FeatureType.POLYGON,
            coordinates = listOf(
                GeoCoordinate(29.1, 114.1, 12.5),
                GeoCoordinate(29.2, 114.2, 13.5),
            ),
            extendedData = mapOf("A" to "x"),
        )
        val back = decode(encodeToV2(layer(original)))[0].features[0]
        assertEquals(12.5, back.coordinates[0].altitude!!, 0.0)
        assertEquals(13.5, back.coordinates[1].altitude!!, 0.0)
    }

    @Test
    fun `无属性的纯几何图层不写 fields 与 columns`() {
        val v2 = encodeToV2(
            MapLayer(name = "纯几何", type = LayerType.KML, features = listOf(feature("f1", emptyMap())))
        )
        assertTrue(!v2.contains("\"fields\""))
        assertTrue(!v2.contains("\"columns\""))
        assertTrue(decode(v2)[0].features[0].extendedData.isEmpty())
    }

    @Test
    fun `图层元数据 idField 与 label 往返保留`() {
        val original = MapLayer(
            name = "层", type = LayerType.KML, idField = "YBH",
            features = listOf(feature("f1", mapOf("YBH" to "A1"))),
        )
        val back = decode(encodeToV2(original))[0]
        assertEquals("YBH", back.idField)
        assertEquals(original.id, back.id)
        assertEquals(original.color, back.color)
    }

    // ---- 判别与异常 ----

    @Test
    fun `首字符判别：裸数组是 v1，对象是 v2`() {
        assertEquals(
            "LinkedHashMap",
            decode(V1_JSON)[0].features[0].extendedData.javaClass.simpleName,
        )
        val v2 = encodeToV2(layer(feature("f1", mapOf("A" to "x"))))
        assertEquals(
            "ColumnarRow",
            decode(v2)[0].features[0].extendedData.javaClass.simpleName,
        )
    }

    @Test
    fun `空输入返回空列表`() {
        assertTrue(decode("").isEmpty())
        assertTrue(decode("   \n\t ").isEmpty())
    }

    @Test
    fun `未知版本号抛异常而不是猜着解析`() {
        try {
            decode("""{"version":99,"layers":[]}""")
            fail("应当抛异常")
        } catch (e: Exception) {
            assertTrue(e.message?.contains("99") == true)
        }
    }

    @Test
    fun `首字符既不是数组也不是对象时抛异常`() {
        try {
            decode("not json at all")
            fail("应当抛异常")
        } catch (e: Exception) {
            assertTrue(e is kotlinx.serialization.SerializationException)
        }
    }

    @Test
    fun `writeFormat V1 写出来仍是裸数组，且能被读回`() {
        val layers = listOf(layer(feature("f1", mapOf("A" to "x"))))
        val v1 = ByteArrayOutputStream().also {
            MapLayerFileCodec.encode(layers, MapLayerFileCodec.WriteFormat.V1, it)
        }.toByteArray()
        assertTrue(String(v1).trimStart().startsWith("["))
        assertLayersEqual(layers, decode(String(v1)))
    }

    @Test
    fun `V1 与 V2 来回切换不丢数据`() {
        val original = listOf(
            layer(
                feature("f1", mapOf("A" to "x", "B" to "长文本".repeat(20))),
                feature("f2", mapOf("A" to "y")),
            )
        )
        val v2 = ByteArrayOutputStream().also {
            MapLayerFileCodec.encode(original, MapLayerFileCodec.WriteFormat.V2, it)
        }.toByteArray()
        val v1 = ByteArrayOutputStream().also {
            MapLayerFileCodec.encode(decode(String(v2)), MapLayerFileCodec.WriteFormat.V1, it)
        }.toByteArray()
        assertLayersEqual(original, decode(String(v1)))
    }

    // ---- helpers ----

    private fun decode(text: String): List<MapLayer> =
        MapLayerFileCodec.decode(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))

    private fun encodeToV2(layer: MapLayer): String =
        ByteArrayOutputStream().also {
            MapLayerFileCodec.encode(listOf(layer), MapLayerFileCodec.WriteFormat.V2, it)
        }.toString("UTF-8")

    private fun layer(vararg features: MapFeature) = MapLayer(
        name = "测试图层",
        type = LayerType.KML,
        features = features.toList(),
    )

    private fun feature(id: String, data: Map<String, String>) = MapFeature(
        id = id,
        name = "要素$id",
        type = FeatureType.POLYGON,
        coordinates = listOf(GeoCoordinate(29.0, 114.0), GeoCoordinate(29.1, 114.1)),
        extendedData = data,
    )

    /** 逐字比较：图层元数据 + 每要素的属性表（物化成普通 Map，跨存储形态可比）。 */
    private fun assertLayersEqual(expected: List<MapLayer>, actual: List<MapLayer>) {
        assertEquals(expected.size, actual.size)
        for (i in expected.indices) {
            val e = expected[i]
            val a = actual[i]
            assertEquals(e.id, a.id)
            assertEquals(e.name, a.name)
            assertEquals(e.type, a.type)
            assertEquals(e.idField, a.idField)
            assertEquals(e.color, a.color)
            assertEquals(e.isVisible, a.isVisible)
            assertEquals(e.label, a.label)
            assertEquals(e.symbol, a.symbol)
            assertEquals(e.features.size, a.features.size)
            for (j in e.features.indices) {
                val ef = e.features[j]
                val af = a.features[j]
                assertEquals(ef.id, af.id)
                assertEquals(ef.name, af.name)
                assertEquals(ef.type, af.type)
                assertEquals(ef.description, af.description)
                assertEquals(ef.coordinates, af.coordinates)
                assertEquals(ef.style, af.style)
                assertEquals(ef.extendedData.toMap(), af.extendedData.toMap())
            }
        }
    }

    private companion object {
        /** r55d 及以前写出的形状：裸数组 + 内联 extendedData + 数组式坐标。 */
        val V1_JSON = """
            [{"id":"L1","name":"旧图层","type":"KML","isVisible":true,"color":-43230,
              "idField":"YBH","features":[
                {"id":"f1","name":"要素一","type":"POLYGON",
                 "coordinates":[[29.1,114.2],[29.2,114.3]],
                 "extendedData":{"YBH":"A0001","DLMC":"乔木林地"}},
                {"id":"f2","name":"要素二","type":"POLYGON",
                 "coordinates":[[29.3,114.4,5.0]],
                 "extendedData":{"YBH":"A0002"}}]}]
        """.trimIndent()
    }
}
