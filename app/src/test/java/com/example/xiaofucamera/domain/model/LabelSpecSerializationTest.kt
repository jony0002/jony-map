package com.example.xiaofucamera.domain.model

import com.example.xiaofucamera.core.label.LabelRenderer
import com.example.xiaofucamera.core.label.ScaleTiers
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `LabelSpec` 的落盘兼容性（r54）。
 *
 * 保护的是**升级不丢配置**：r53 写出的 `map_layers.json` 里 `label` 只有
 * enabled/template/textSizeSp 等旧键，没有 r54 新增的
 * `backgroundPaddingDp` / `backgroundCornerRadiusDp` / `align`。
 * 反序列化必须得到与 r53 绘制口径**逐位相同**的默认值（3dp / 4dp / CENTER），
 * 否则老图层的标注会在升级后整体位移或底框变大。
 */
class LabelSpecSerializationTest {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    /** r53 真实写出的结构（三个新键都不存在）。 */
    private val r53LabelJson = """
        {
            "enabled": true,
            "template": "{fid}",
            "textSizeSp": 12.0,
            "color": -14540254,
            "haloColor": -1,
            "haloWidth": 2.5,
            "background": null,
            "offsetX": 0.0,
            "offsetY": -6.0,
            "minZoom": 0.0,
            "maxZoom": 30.0
        }
    """.trimIndent()

    @Test
    fun legacyLabelWithoutNewKeys_getsR53DrawingDefaults() {
        val spec = json.decodeFromString<LabelSpec>(r53LabelJson)
        // 这三个默认值必须与 r53 里写死的常量一致，否则老图层标注会位移
        assertEquals(3f, spec.backgroundPaddingDp, 1e-6f)
        assertEquals(4f, spec.backgroundCornerRadiusDp, 1e-6f)
        assertEquals(LabelAlign.CENTER, spec.align)
        // 旧键原样保留
        assertEquals("{fid}", spec.template)
        assertEquals(12f, spec.textSizeSp, 1e-6f)
        assertTrue(spec.enabled)
    }

    @Test
    fun newKeysSurviveRoundTrip() {
        val original = LabelSpec(
            enabled = true,
            template = "{TBBH}-{XZQDM}",
            textSizeSp = 16f,
            background = 0x99000000.toInt(),
            backgroundPaddingDp = 6f,
            backgroundCornerRadiusDp = 10f,
            align = LabelAlign.LEFT,
        )
        val decoded = json.decodeFromString<LabelSpec>(json.encodeToString(original))
        assertEquals(original, decoded)
    }

    @Test
    fun alignSerializesAsEnumName() {
        val text = json.encodeToString(LabelSpec(align = LabelAlign.LEFT))
        assertTrue(text, text.contains("\"LEFT\""))
    }

    @Test
    fun labelIsOptionalOnMapLayer() {
        // 旧 map_layers.json 没有 label 键 → null → 不画标注（与升级前一致）
        val legacy = """
            {
                "id": "fixed-id-1",
                "name": "测试林班",
                "type": "KMZ",
                "features": []
            }
        """.trimIndent()
        val layer = json.decodeFromString<MapLayer>(legacy)
        assertNull(layer.label)
    }

    @Test
    fun mapLayerKeepsLabelThroughRoundTrip() {
        val layer = MapLayer(
            name = "L",
            type = LayerType.KML,
            label = LabelSpec(enabled = true, template = "{FID}", align = LabelAlign.LEFT),
        )
        val decoded = json.decodeFromString<MapLayer>(json.encodeToString(layer))
        assertEquals(LabelAlign.LEFT, decoded.label?.align)
        assertEquals("{FID}", decoded.label?.template)
    }

    // ---- r54b：段模型与档位 ----

    @Test
    fun legacyLabelWithoutFieldsStaysInTemplateMode() {
        // r53/r54 写出的 label 没有 fields/labelCount/scaleTierId：
        // 反序列化必须得到"段字段全空 + 档位未设置"，也就是继续按 template 画
        val spec = json.decodeFromString<LabelSpec>(r53LabelJson)
        assertTrue(spec.fields.isEmpty())
        assertEquals(1, spec.labelCount)
        assertNull(spec.scaleTierId)
        assertEquals("{fid}", spec.template)

        // 渲染仍然走模板串（单段），与 r53 逐位相同
        val f = MapFeature(
            name = "要素",
            type = FeatureType.POINT,
            coordinates = listOf(GeoCoordinate(29.6, 114.4)),
            extendedData = mapOf("fid" to "7"),
        )
        assertEquals(listOf("7"), LabelRenderer.textsOf(f, spec))
    }

    @Test
    fun fieldsAndCountSurviveRoundTrip() {
        val original = LabelSpec(
            enabled = true,
            template = "{FID}",
            fields = listOf("TBBH", "XZQDM", "MJ"),
            labelCount = 3,
        )
        val decoded = json.decodeFromString<LabelSpec>(json.encodeToString(original))
        assertEquals(original, decoded)
        assertEquals(listOf("TBBH", "XZQDM", "MJ"), decoded.fields)
        assertEquals(3, decoded.labelCount)
    }

    @Test
    fun fieldOrderIsPreserved() {
        // 段顺序就是排版顺序，序列化不能按字母重排
        val original = LabelSpec(fields = listOf("Z", "A", "M"), labelCount = 3)
        val decoded = json.decodeFromString<LabelSpec>(json.encodeToString(original))
        assertEquals(listOf("Z", "A", "M"), decoded.fields)
    }

    @Test
    fun scaleTierIdSurvivesRoundTripAsPlainString() {
        val original = LabelSpec(enabled = true, scaleTierId = "VILLAGE")
        val text = json.encodeToString(original)
        assertTrue(text, text.contains("\"VILLAGE\""))

        val decoded = json.decodeFromString<LabelSpec>(text)
        assertEquals("VILLAGE", decoded.scaleTierId)
    }

    @Test
    fun unknownTierIdFromFutureVersionDoesNotCrash() {
        // 未来若加档位、用户又降级回这个版本：字符串照收，渲染时 byId 返回 null
        // 会自动回退 zoom 区间，不会抛异常、也不会整层消失
        val spec = json.decodeFromString<LabelSpec>(
            """{"enabled":true,"template":"{fid}","scaleTierId":"PROVINCE","minZoom":10.0,"maxZoom":15.0}"""
        )
        assertEquals("PROVINCE", spec.scaleTierId)
        assertNull(ScaleTiers.byId(spec.scaleTierId))
        assertTrue(LabelRenderer.isVisible(12.0, 29.6, spec))
        assertFalse(LabelRenderer.isVisible(16.0, 29.6, spec))
    }
}
