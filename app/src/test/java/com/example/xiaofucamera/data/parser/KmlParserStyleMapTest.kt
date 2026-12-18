package com.example.xiaofucamera.data.parser

import com.example.xiaofucamera.domain.model.FeatureType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

/**
 * KML 高级写法（r53）：StyleMap 递归 / gx:Track / MultiGeometry 拆分。
 *
 * 这三个都是 ArcGIS Pro、ArcGIS Earth、Google Earth 会真实写出来的结构：
 * - `StyleMap` 把「普通/高亮」两套符号映射起来，要素引用的是 map 而不是 style；
 * - `gx:Track` 是 GPS 轨迹标准写法，坐标用空格分隔且没有逗号；
 * - `MultiGeometry` 让一个 Placemark 带多种几何（点+线+面同挂）。
 */
class KmlParserStyleMapTest {

    // 不带 <?xml?> 声明：kxml2 要求声明落在第 0 字节，raw string 的缩进会让它报
    // "PI must not start with xml"，与产品解析无关
    private fun doc(body: String) = """
        <kml xmlns="http://www.opengis.net/kml/2.2"
             xmlns:gx="http://www.google.com/kml/ext/2.2">
          <Document>
            $body
          </Document>
        </kml>
    """.trimIndent()

    private val linePlacemark = """
        <Placemark>
          <name>0</name>
          <styleUrl>#m0</styleUrl>
          <LineString><coordinates>114.4860,29.6052 114.4848,29.6054</coordinates></LineString>
        </Placemark>
    """.trimIndent()

    @Test
    fun styleMapFollowsNormalPairInsteadOfHighlight() {
        val kml = doc(
            linePlacemark + """
            <StyleMap id="m0">
              <Pair><key>normal</key><styleUrl>#s_normal</styleUrl></Pair>
              <Pair><key>highlight</key><styleUrl>#s_highlight</styleUrl></Pair>
            </StyleMap>
            <Style id="s_normal">
              <LineStyle><color>ff3359b3</color><width>4.2</width></LineStyle>
            </Style>
            <Style id="s_highlight">
              <LineStyle><color>ff0000ff</color><width>9.0</width></LineStyle>
            </Style>
            """
        )
        val style = KmlParser.parseDocument(StringReader(kml)).features.single().style!!
        // ff3359b3 = 橙红（normal）；被 highlight（纯红、9.0）覆盖就说明跟错了分支
        assertEquals(0xFFB35933.toInt(), style.strokeColor)
        assertEquals(4.2f, style.strokeWidth, 0.001f)
    }

    @Test
    fun styleMapWithoutNormalPairFallsBackToTheFirstPair() {
        val kml = doc(
            linePlacemark.replace("#m0", "#m1") + """
            <StyleMap id="m1">
              <Pair><key>highlight</key><styleUrl>#only</styleUrl></Pair>
            </StyleMap>
            <Style id="only">
              <LineStyle><color>ff0000ff</color></LineStyle>
            </Style>
            """
        )
        val style = KmlParser.parseDocument(StringReader(kml)).features.single().style!!
        // ff0000ff → a=ff b=00 g=00 r=ff = 纯红
        assertEquals(0xFFFF0000.toInt(), style.strokeColor)
    }

    @Test
    fun absoluteStyleUrlIsResolvedByHash() {
        val kml = doc(
            linePlacemark.replace("#m0", "file:///sdcard/doc.kml#m0") + """
            <StyleMap id="m0">
              <Pair><key>normal</key><styleUrl>file:///sdcard/doc.kml#s1</styleUrl></Pair>
            </StyleMap>
            <Style id="s1">
              <LineStyle><color>ff3359b3</color></LineStyle>
            </Style>
            """
        )
        val style = KmlParser.parseDocument(StringReader(kml)).features.single().style!!
        assertEquals(0xFFB35933.toInt(), style.strokeColor)
    }

    @Test
    fun gxTrackBecomesLineStringWithSpaceSeparatedCoordinates() {
        val kml = doc(
            """
            <Placemark>
              <name>轨迹</name>
              <gx:Track>
                <when>2026-01-01T00:00:00Z</when>
                <gx:coord>114.4860 29.6052 12.5</gx:coord>
                <when>2026-01-01T00:00:10Z</when>
                <gx:coord>114.4850 29.6060 13.0</gx:coord>
                <when>2026-01-01T00:00:20Z</when>
                <gx:coord>114.4840 29.6070</gx:coord>
              </gx:Track>
            </Placemark>
            """
        )
        val f = KmlParser.parseDocument(StringReader(kml)).features.single()
        assertEquals(FeatureType.LINE, f.type)
        assertEquals(3, f.coordinates.size)
        assertEquals(29.6052, f.coordinates[0].latitude, 1e-9)
        assertEquals(114.4860, f.coordinates[0].longitude, 1e-9)
        assertEquals(12.5, f.coordinates[0].altitude!!, 1e-9)
        assertNull(f.coordinates[2].altitude)
    }

    @Test
    fun multiGeometrySplitsIntoFeaturesThatInheritAttributes() {
        val kml = doc(
            """
            <Placemark>
              <name>组合</name>
              <ExtendedData>
                <Data name="FID"><value>7</value></Data>
              </ExtendedData>
              <MultiGeometry>
                <Point><coordinates>114.4850,29.6050</coordinates></Point>
                <LineString><coordinates>114.4850,29.6050 114.4860,29.6060</coordinates></LineString>
                <Polygon><outerBoundaryIs><LinearRing><coordinates>
                  114.4850,29.6050 114.4860,29.6050 114.4860,29.6060 114.4850,29.6050
                </coordinates></LinearRing></outerBoundaryIs></Polygon>
              </MultiGeometry>
            </Placemark>
            """
        )
        val features = KmlParser.parseDocument(StringReader(kml)).features
        assertEquals("点/线/面应各出一个要素", 3, features.size)
        assertEquals(
            setOf(FeatureType.POINT, FeatureType.LINE, FeatureType.POLYGON),
            features.map { it.type }.toSet(),
        )
        features.forEach {
            assertEquals("拆分出的每个要素都要继承同一份属性", "7", it.extendedData["FID"])
        }
        assertTrue(features.all { it.name == "组合" })
    }
}
