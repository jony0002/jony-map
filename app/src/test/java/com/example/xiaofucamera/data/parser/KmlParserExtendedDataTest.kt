package com.example.xiaofucamera.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

/**
 * KML 属性解析回归测试（v0.2.4）。
 *
 * 这两个缺陷都是**真机实测发现的**，症状完全一样（字段列得出来、唯一值全是 0/—），
 * 但根因不同，所以分开断言：
 *
 * 1. `<SimpleData name="X">值</SimpleData>` 的文本从未进缓冲 —— 原实现只在 `SimpleData`
 *    分支取了 name，把缓冲留给 `<value>` 分支开，于是 ArcGIS「图层转 KML」这种默认写法
 *    解析出来的属性表全是空值。
 * 2. `extendedData` 是解析期反复 `clear()` 复用的同一只 LinkedHashMap，`feature()` 直接
 *    传引用 —— 后一个 Placemark 的 `clear()` 会把前面要素的属性一起抹掉，N 个要素最后
 *    只剩最后一个有属性。
 *
 * 缺陷 2 尤其危险：属性少了以后，导入时按字段值归档会把**不同图斑的照片落到同一目录**，
 * 而且界面上字段名还在（来自 Schema 声明），不点开看不出来。
 */
class KmlParserExtendedDataTest {

    private fun parse(kml: String): KmlParser.KmlDocument =
        KmlParser.parseDocument(StringReader(kml))

    @Test
    fun simpleDataTextBecomesAttribute() {
        // ArcGIS 导出的默认写法：值直接是 SimpleData 的文本节点。
        val kml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
              <Schema name="s" id="s">
                <SimpleField name="TBBH" type="string"/>
              </Schema>
              <Placemark>
                <name>0</name>
                <ExtendedData><SchemaData schemaUrl="#s">
                  <SimpleData name="TBBH">101</SimpleData>
                </SchemaData></ExtendedData>
                <Point><coordinates>114.4850,29.6050,0</coordinates></Point>
              </Placemark>
            </Document></kml>
        """.trimIndent()

        val doc = parse(kml)
        assertEquals(1, doc.features.size)
        assertEquals("101", doc.features[0].extendedData["TBBH"])
    }

    @Test
    fun oGCDataValueFormStillWorks() {
        // 对照分支：OGC 标准写法 <Data name><value>值</value>，不能被修复改坏。
        val kml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
              <Placemark>
                <name>0</name>
                <ExtendedData>
                  <Data name="TBBH"><value>102</value></Data>
                </ExtendedData>
                <Point><coordinates>114.4850,29.6050,0</coordinates></Point>
              </Placemark>
            </Document></kml>
        """.trimIndent()

        val doc = parse(kml)
        assertEquals("102", doc.features[0].extendedData["TBBH"])
    }

    @Test
    fun eachFeatureKeepsItsOwnAttributes() {
        // 缺陷 2：三个要素三种写法，属性必须各归各位。
        // 修复前这里只剩最后一个要素有值（前两个被 clear() 抹掉）。
        val kml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
              <Schema name="s" id="s">
                <SimpleField name="TBBH" type="string"/>
              </Schema>
              <Placemark>
                <name>a</name>
                <ExtendedData><SchemaData schemaUrl="#s">
                  <SimpleData name="TBBH">101</SimpleData>
                </SchemaData></ExtendedData>
                <Point><coordinates>114.4850,29.6050,0</coordinates></Point>
              </Placemark>
              <Placemark>
                <name>b</name>
                <ExtendedData>
                  <Data name="TBBH"><value>102</value></Data>
                </ExtendedData>
                <Point><coordinates>114.4856,29.6050,0</coordinates></Point>
              </Placemark>
              <Placemark>
                <name>c</name>
                <ExtendedData><SchemaData schemaUrl="#s">
                  <SimpleData name="TBBH">103</SimpleData>
                </SchemaData></ExtendedData>
                <Point><coordinates>114.4862,29.6050,0</coordinates></Point>
              </Placemark>
            </Document></kml>
        """.trimIndent()

        val doc = parse(kml)
        assertEquals(3, doc.features.size)
        assertEquals(listOf("101", "102", "103"), doc.features.map { it.extendedData["TBBH"] })
    }

    @Test
    fun featuresDoNotShareTheSameMapInstance() {
        // 直接对"共享引用"下断言：这是缺陷 2 的机制本身，
        // 即使将来改回共享缓冲但每次深拷贝，这条也该保持通过。
        val kml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
              <Placemark>
                <name>a</name>
                <ExtendedData><Data name="K"><value>1</value></Data></ExtendedData>
                <Point><coordinates>114.4850,29.6050,0</coordinates></Point>
              </Placemark>
              <Placemark>
                <name>b</name>
                <ExtendedData><Data name="K"><value>2</value></Data></ExtendedData>
                <Point><coordinates>114.4856,29.6050,0</coordinates></Point>
              </Placemark>
            </Document></kml>
        """.trimIndent()

        val doc = parse(kml)
        assertNotSame(doc.features[0].extendedData, doc.features[1].extendedData)
        assertEquals("1", doc.features[0].extendedData["K"])
        assertEquals("2", doc.features[1].extendedData["K"])
    }

    @Test
    fun schemaFieldsKeepDeclarationOrder() {
        // 字段清单以 <SimpleField> 声明序为准（导入对话框按这个顺序列）。
        val kml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
              <Schema name="s" id="s">
                <SimpleField name="TBBH" type="string"/>
                <SimpleField name="MC" type="string"/>
                <SimpleField name="MJ" type="string"/>
              </Schema>
              <Placemark>
                <name>0</name>
                <Point><coordinates>114.4850,29.6050,0</coordinates></Point>
              </Placemark>
            </Document></kml>
        """.trimIndent()

        val doc = parse(kml)
        assertEquals(listOf("TBBH", "MC", "MJ"), doc.schemaFields)
    }

    @Test
    fun geometryAndNameStillParsed() {
        // 属性修复不能碰到几何/名称：这是 KML 导入的既有契约。
        val kml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
              <Placemark>
                <name>小班甲</name>
                <Polygon><outerBoundaryIs><LinearRing><coordinates>
                  114.4850,29.6050,0 114.4855,29.6050,0 114.4855,29.6055,0 114.4850,29.6050,0
                </coordinates></LinearRing></outerBoundaryIs></Polygon>
              </Placemark>
            </Document></kml>
        """.trimIndent()

        val doc = parse(kml)
        assertEquals(1, doc.features.size)
        assertEquals("小班甲", doc.features[0].name)
        assertTrue(doc.features[0].coordinates.size >= 3)
    }

    /**
     * 带洞的多边形（`outerBoundaryIs` + `innerBoundaryIs`）必须只产出 **1 个**面要素。
     *
     * 旧实现 `emit()` 对 `polygons` 里每个环都产出要素，而解析时外环和内环被一视同仁
     * 塞进同一个列表 → 一个带洞图斑被拆成"外环图斑 + 洞图斑"两个要素：
     * 面板数量虚高、`featureIndex` 相对源文件错位、洞里的点还会命中那个"洞图斑"。
     */
    @Test
    fun innerBoundaryIsNotTreatedAsSeparateFeature() {
        val kml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
              <Placemark>
                <name>带洞</name>
                <Polygon>
                  <outerBoundaryIs><LinearRing><coordinates>
                    114.4850,29.6050,0 114.4860,29.6050,0 114.4860,29.6060,0
                    114.4850,29.6060,0 114.4850,29.6050,0
                  </coordinates></LinearRing></outerBoundaryIs>
                  <innerBoundaryIs><LinearRing><coordinates>
                    114.4852,29.6052,0 114.4854,29.6052,0 114.4854,29.6054,0
                    114.4852,29.6054,0 114.4852,29.6052,0
                  </coordinates></LinearRing></innerBoundaryIs>
                </Polygon>
              </Placemark>
            </Document></kml>
        """.trimIndent()

        val doc = parse(kml)
        assertEquals("洞不能变成独立图斑", 1, doc.features.size)
        // 保留的是外环（5 个顶点，含闭合点）
        assertEquals(5, doc.features[0].coordinates.size)
    }
}
