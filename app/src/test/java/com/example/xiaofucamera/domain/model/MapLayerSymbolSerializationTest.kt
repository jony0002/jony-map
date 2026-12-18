package com.example.xiaofucamera.domain.model

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `MapLayer.symbol` 的落盘兼容性（r55a）。
 *
 * 保护的还是那条红线：**老用户的配置文件一个字节都不许变**。
 * 仓库方的 Json 只开了 `ignoreUnknownKeys` + `prettyPrint`，没开 `encodeDefaults`，
 * 所以 `symbol: SymbolSet? = null` 对旧数据既不写盘也不改变任何既有键的值。
 *
 * 谁要是给 symbol 改成非空默认、或给 SymbolSet 里某个字段改成 `@Required`，
 * 第一条用例立刻变红。
 */
class MapLayerSymbolSerializationTest {

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
    }

    /** r54f 及更早版本写出的真实结构（有 label，无 symbol）。 */
    private val legacyJson = """
        {
            "id": "fixed-id-1",
            "name": "测试林班",
            "type": "KMZ",
            "filePath": null,
            "isVisible": true,
            "color": -43230,
            "features": [],
            "idField": "小班号",
            "label": null
        }
    """.trimIndent()

    @Test
    fun legacyLayerWithoutSymbol_deserializesToNull() {
        val layer = json.decodeFromString<MapLayer>(legacyJson)
        assertNull("旧配置没有 symbol 键，必须解成 null（= 走 r52 老渲染路径）", layer.symbol)
        // 反序列化不能"顺手"把别的字段弄丢
        assertEquals("小班号", layer.idField)
        assertEquals(-43230, layer.color)
    }

    @Test
    fun legacyLayerReencode_hasNoSymbolKey() {
        val layer = json.decodeFromString<MapLayer>(legacyJson)
        val encoded = json.encodeToString(layer)
        // 老图层重写盘时不许冒出 symbol 键：否则就是"看了一次配置"也改文件
        assertFalse("symbol 为 null 时不得写盘：$encoded", encoded.contains("\"symbol\""))
    }

    @Test
    fun symbolRoundTripKeepsAllThirteenFields() {
        val style = SymbolStyle(
            polygonBorderColor = 0xFF102030.toInt(),
            polygonBorderWidthMm = 0.45f,
            polygonFillColor = 0x66112233,
            polygonFilled = false,
            lineColor = 0xFF445566.toInt(),
            lineWidthMm = 0.9f,
            lineType = LineType.DASHED,
            pointShape = PointShape.ICON,
            pointBorderColor = 0xFF778899.toInt(),
            pointBorderWidthMm = 0.15f,
            pointFillColor = 0xFFAABBCC.toInt(),
            pointSizeMm = 2.4f,
            pointIcon = "ic_poi_forest_pine",
        )
        val layer = MapLayer(
            id = "layer-1",
            name = "符号图层",
            type = LayerType.KML,
            symbol = SymbolSet(defaultStyle = style),
        )

        val decoded = json.decodeFromString<MapLayer>(json.encodeToString(layer))
        assertEquals(style, decoded.symbol?.defaultStyle)
    }

    @Test
    fun uniqueValueTableRoundTripKeepsOrderAndNames() {
        // r55c 才会用到，但结构现在就得定型：值/名称/样式绑在同一个对象里，
        // 顺序即表顺序（界面行序 = 落盘顺序，不做二次排序）
        val set = SymbolSet(
            renderType = SymbolRenderType.UNIQUE,
            uniqueField = "地类",
            valueStyles = listOf(
                UniqueValueStyle("杉木", "杉木林", SymbolStyle(lineColor = 0xFF112233.toInt())),
                UniqueValueStyle("", "(空)", SymbolStyle(lineColor = 0xFF445566.toInt())),
            ),
            defaultStyle = SymbolStyle(lineColor = 0xFF778899.toInt()),
        )
        val layer = MapLayer(id = "l2", name = "唯一值图层", type = LayerType.KML, symbol = set)

        val decoded = json.decodeFromString<MapLayer>(json.encodeToString(layer))!!.symbol!!
        assertEquals(SymbolRenderType.UNIQUE, decoded.renderType)
        assertEquals("地类", decoded.uniqueField)
        assertEquals(2, decoded.valueStyles.size)
        // 空串是合法分类值，必须原样往返（不许被 trim 成"缺失"）
        assertEquals("", decoded.valueStyles[1].value)
        assertEquals("(空)", decoded.valueStyles[1].name)
        assertEquals(0xFF445566.toInt(), decoded.valueStyles[1].style.lineColor)
        assertTrue(decoded.valueStyles[0].style != decoded.valueStyles[1].style)
    }

    @Test
    fun nullPointIconIsOmittedFromDisk() {
        // 默认值不写盘：点图标没配就不该在 json 里留 "pointIcon": null 这种噪音
        val layer = MapLayer(
            id = "l3", name = "无图标", type = LayerType.KML,
            symbol = SymbolSet(defaultStyle = SymbolStyle(pointShape = PointShape.CIRCLE)),
        )
        val encoded = json.encodeToString(layer)
        assertFalse(encoded.contains("pointIcon"))
    }
}
