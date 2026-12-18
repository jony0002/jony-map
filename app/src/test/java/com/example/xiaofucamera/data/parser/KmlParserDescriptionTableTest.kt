package com.example.xiaofucamera.data.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

/**
 * ArcGIS Pro 导出的「属性在 description 的 HTML 表格里」这条通道（v0.2.4 r52）。
 *
 * 现场报障的两个 KMZ（point.kmz / polyline.kmz）实测结构：
 * - **完全没有** `ExtendedData` / `SchemaData` / `Data`，任何"标准写法"都读不到属性；
 * - 属性只在 `<description><![CDATA[<html>…<table>…]]></description>` 里，形如
 *   `<tr><td>FID</td><td>0</td></tr>`；
 * - 每个 Placemark 的 `<name>` 都是 `0`（名字不唯一、也没信息量）。
 *
 * 旧实现只认 ExtendedData，于是这类文件导入后：字段清单为空 → 只能按要素名归档 →
 * 4 个点共用 spotId "0" → 属性页空白、高亮不生效、AR 不认。
 *
 * 夹具**不写 `<?xml` 声明**：raw string 带缩进会让声明不在第 0 字节，
 * kxml2 直接抛 `PI must not start with xml`（与产品解析无关，纯粹是夹具问题）。
 */
class KmlParserDescriptionTableTest {

    private fun parse(kml: String) = KmlParser.parseDocument(StringReader(kml))

    /** Pro 的 description：外层行只有 1 个单元格（里面再嵌一张表），内层才是属性行。 */
    private fun proDescription(fid: String, id: String = "0") = """
        <description><![CDATA[<html xmlns:fo="http://www.w3.org/1999/XSL/Format">
        <head><meta http-equiv="content-type" content="text/html; charset=UTF-8"></head>
        <body style="margin:0px;">
        <table style="width:100%">
        <tr style="text-align:center;font-weight:bold">
        <td>$id</td>
        </tr>
        <tr>
        <td>
        <table style="width:100%">
        <tr><td>FID</td><td>$fid</td></tr>
        <tr bgcolor="#D4E4F3"><td>Id</td><td>$id</td></tr>
        </table>
        </td>
        </tr>
        </table>
        </body></html>]]></description>
    """.trimIndent()

    private fun placemarkPoint(fid: String) = """
        <Placemark id="ID_0000$fid">
          <name>0</name>
          ${proDescription(fid)}
          <Point><coordinates> 114.4849$fid,29.6054,0</coordinates></Point>
        </Placemark>
    """.trimIndent()

    @Test
    fun proStylePointsKeepAllAttributes() {
        val kml = """
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
            <Folder id="FeatureLayer0"><name>point</name>
            ${placemarkPoint("0")}
            ${placemarkPoint("1")}
            ${placemarkPoint("2")}
            ${placemarkPoint("3")}
            </Folder></Document></kml>
        """.trimIndent()

        val features = parse(kml).features
        assertEquals(4, features.size)
        // 关键断言：FID 是唯一值（0..3），这正是"编号从 0 递增"的来源
        assertEquals(listOf("0", "1", "2", "3"), features.map { it.extendedData["FID"] })
        // Id 整列都是 0（Pro 原样导出，用户没维护）——保留原值，不做臆造
        assertEquals(listOf("0", "0", "0", "0"), features.map { it.extendedData["Id"] })
    }

    @Test
    fun proStyleLineAndPolygonAlsoKeepAttributes() {
        val kml = """
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
            <Placemark>
              <name>线0</name>
              ${proDescription("7")}
              <MultiGeometry><LineString><coordinates>114.4860,29.6052,0 114.4848,29.6054,0</coordinates></LineString></MultiGeometry>
            </Placemark>
            <Placemark>
              <name>面0</name>
              ${proDescription("9")}
              <Polygon><outerBoundaryIs><LinearRing><coordinates>100,30,0 101,30,0 101,31,0 100,31,0 100,30,0</coordinates></LinearRing></outerBoundaryIs></Polygon>
            </Placemark>
            </Document></kml>
        """.trimIndent()

        val features = parse(kml).features
        assertEquals(2, features.size)
        assertEquals("7", features[0].extendedData["FID"])
        assertEquals("9", features[1].extendedData["FID"])
        // 外层嵌套行绝不能被切成脏键（例如 "<table...<td>FID"）
        assertEquals(listOf("FID", "Id"), features[0].extendedData.keys.toList())
    }

    @Test
    fun nestedTableRowDoesNotProduceGarbageKeys() {
        val attrs = KmlParser.htmlTableAttributes(proDescription("3"))
        assertEquals(mapOf("FID" to "3", "Id" to "0"), attrs)
    }

    @Test
    fun htmlEntitiesAndBreaksAreDecoded() {
        val attrs = KmlParser.htmlTableAttributes(
            """<table><tr><td>村名</td><td>石桥&amp;村<br/>三组</td></tr></table>"""
        )
        assertEquals("石桥&村 三组", attrs["村名"])
    }

    @Test
    fun dataChannelWinsOverDescriptionTable() {
        val kml = """
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
            <Placemark>
              <name>0</name>
              ${proDescription("99")}
              <ExtendedData><Data name="FID"><value>7</value></Data></ExtendedData>
              <Point><coordinates>114.48,29.60,0</coordinates></Point>
            </Placemark>
            </Document></kml>
        """.trimIndent()

        assertEquals("7", parse(kml).features.single().extendedData["FID"])
    }

    @Test
    fun schemaDataWinsOverDescriptionTableButLosesToData() {
        val kml = """
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
            <Placemark>
              <name>0</name>
              ${proDescription("99")}
              <ExtendedData><SchemaData schemaUrl="#s">
                <SimpleData name="FID">5</SimpleData>
              </SchemaData></ExtendedData>
              <Point><coordinates>114.48,29.60,0</coordinates></Point>
            </Placemark>
            </Document></kml>
        """.trimIndent()

        assertEquals("5", parse(kml).features.single().extendedData["FID"])
    }

    @Test
    fun plainTextDescriptionProducesNoAttributes() {
        val kml = """
            <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
            <Placemark>
              <name>0</name>
              <description>这是一段纯文本说明，不是表格</description>
              <Point><coordinates>114.48,29.60,0</coordinates></Point>
            </Placemark>
            </Document></kml>
        """.trimIndent()

        assertTrue(parse(kml).features.single().extendedData.isEmpty())
    }
}
