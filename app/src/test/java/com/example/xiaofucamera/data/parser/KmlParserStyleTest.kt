package com.example.xiaofucamera.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.StringReader

/**
 * KML 基础样式（r52，用户报障"点和线加载后与面同色"）。
 *
 * 结论先说：**不是缺库**，是解析器从来没读写过 `<Style>`。Pro 导出的符号是
 * `<Style id="LineStyle00">` + 要素里的 `<styleUrl>#LineStyle00</styleUrl>`，
 * 而样式节点在文档末尾 —— 解析要素时还看不到颜色，必须记引用、读完再回填。
 *
 * 颜色是 KML 的 `aabbggrr`，**不是** ARGB。`ff3359b3` = RGB(179,89,51) 橙红（公路），
 * 按 ARGB 解会变成蓝色，所以这里用字面量断言，不拿被测常量当期望值。
 */
class KmlParserStyleTest {

    private fun parse(kml: String) = KmlParser.parseDocument(StringReader(kml))

    @Test
    fun lineStyleColorAndWidthAreApplied() {
        val kml = """
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
            <Placemark>
              <name>0</name>
              <styleUrl>#LineStyle00</styleUrl>
              <LineString><coordinates>114.4860,29.6052,0 114.4848,29.6054,0</coordinates></LineString>
            </Placemark>
            <Style id="LineStyle00">
              <LineStyle><color>ff3359b3</color><width>4.200000</width></LineStyle>
              <PolyStyle><color>00000000</color></PolyStyle>
            </Style>
            </Document></kml>
        """.trimIndent()

        val style = parse(kml).features.single().style!!
        assertEquals(0xFFB35933.toInt(), style.strokeColor)
        assertEquals(4.2f, style.strokeWidth, 0.001f)
        // PolyStyle 全透明 → 填充 alpha 0（线要素本来也不填充）
        assertEquals(0x00000000, style.fillColor)
    }

    @Test
    fun pointIconColorBecomesStrokeColor() {
        val kml = """
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
            <Placemark>
              <name>0</name>
              <styleUrl>#IconStyle00</styleUrl>
              <Point><coordinates>114.4849,29.6054,0</coordinates></Point>
            </Placemark>
            <Style id="IconStyle00">
              <IconStyle>
                <color>ff0000ff</color>
                <scale>1.156250</scale>
                <Icon><href>Layer0_Symbol_ce0f3000_0.png</href></Icon>
              </IconStyle>
            </Style>
            </Document></kml>
        """.trimIndent()

        val style = parse(kml).features.single().style!!
        // ff0000ff = a=ff b=00 g=00 r=ff → 纯红
        assertEquals(0xFFFF0000.toInt(), style.strokeColor)
        // 图标 href 记下来备用（本轮不贴图）
        assertEquals("Layer0_Symbol_ce0f3000_0.png", style.iconUrl)
    }

    @Test
    fun inlineStyleWithoutIdAppliesToItsOwnPlacemark() {
        val kml = """
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
            <Placemark>
              <name>0</name>
              <Style><LineStyle><color>ff00ff00</color><width>2</width></LineStyle></Style>
              <LineString><coordinates>114.4860,29.6052,0 114.4848,29.6054,0</coordinates></LineString>
            </Placemark>
            <Placemark>
              <name>1</name>
              <LineString><coordinates>114.4860,29.6052,0 114.4848,29.6054,0</coordinates></LineString>
            </Placemark>
            </Document></kml>
        """.trimIndent()

        val features = parse(kml).features
        assertEquals(0xFF00FF00.toInt(), features[0].style!!.strokeColor)
        // 内联样式不能漏给别的要素
        assertNull(features[1].style)
    }

    @Test
    fun noStyleLeavesFeatureStyleNull() {
        val kml = """
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
            <Placemark>
              <name>0</name>
              <Point><coordinates>114.4849,29.6054,0</coordinates></Point>
            </Placemark>
            </Document></kml>
        """.trimIndent()

        assertNull(parse(kml).features.single().style)
    }

    @Test
    fun kmlColorIsAabbggrrNotArgb() {
        assertEquals(0xFFB35933.toInt(), KmlParser.kmlColorToArgb("ff3359b3"))
        // 6 位（省略 alpha）按不透明处理
        assertEquals(0xFF3359B3.toInt(), KmlParser.kmlColorToArgb("3359b3"))
        assertEquals(0xFF00FF00.toInt(), KmlParser.kmlColorToArgb("#ff00ff00"))
        assertNull(KmlParser.kmlColorToArgb(null))
        assertNull(KmlParser.kmlColorToArgb(""))
        assertNull(KmlParser.kmlColorToArgb("zzzzzzzz"))
        assertNull(KmlParser.kmlColorToArgb("123"))
    }

    @Test
    fun multipleGeometriesInOnePlacemarkShareTheStyle() {
        val kml = """
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
            <Placemark>
              <name>0</name>
              <styleUrl>#S</styleUrl>
              <MultiGeometry>
                <LineString><coordinates>114.480,29.600,0 114.481,29.601,0</coordinates></LineString>
                <LineString><coordinates>114.482,29.602,0 114.483,29.603,0</coordinates></LineString>
              </MultiGeometry>
            </Placemark>
            <Style id="S"><LineStyle><color>ff112233</color><width>3</width></LineStyle></Style>
            </Document></kml>
        """.trimIndent()

        val features = parse(kml).features
        assertEquals(2, features.size)
        assertEquals(0xFF332211.toInt(), features[0].style!!.strokeColor)
        assertEquals(0xFF332211.toInt(), features[1].style!!.strokeColor)
    }
}
