package com.example.xiaofucamera.data.parser

import com.example.xiaofucamera.domain.model.FeatureType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.StringReader

/**
 * KML 属性抽取必须**与几何类型无关**（r51 用户报障）。
 *
 * 现场报的是"新增点要素与线要素：属性表显示无属性字段，只能按要素名归档；
 * 同文件的面要素正常"。所以这里三类型各放一个 Placemark，**都带 ExtendedData**，
 * 逐一断言 `extendedData["fid"]` —— 只要有一条拿不到，就说明抽取按几何分叉了。
 */
class KmlParserGeometryAttributeTest {

    // 不带 <?xml?> 声明：kxml2 要求声明必须落在第 0 字节，raw string 的缩进会让它报
    // "PI must not start with xml"，与产品解析无关（真实文件里声明在文件头）
    private fun kml(vararg body: String) = """
        <kml xmlns="http://www.opengis.net/kml/2.2">
          <Document>
            ${body.joinToString("\n")}
          </Document>
        </kml>
    """.trimIndent()

    private fun placemark(name: String, fid: String, geometry: String) = """
        <Placemark>
          <name>$name</name>
          <ExtendedData>
            <Data name="fid"><value>$fid</value></Data>
            <Data name="TBBH"><value>${fid}01</value></Data>
          </ExtendedData>
          $geometry
        </Placemark>
    """.trimIndent()

    @Test
    fun pointLineAndPolygonAllKeepExtendedData() {
        val text = kml(
            placemark(
                name = "点1", fid = "P1",
                geometry = "<Point><coordinates>114.4850,29.6050,0</coordinates></Point>"
            ),
            placemark(
                name = "线1", fid = "L1",
                geometry = "<LineString><coordinates>114.4850,29.6050 114.4860,29.6060</coordinates></LineString>"
            ),
            placemark(
                name = "面1", fid = "A1",
                geometry = "<Polygon><outerBoundaryIs><LinearRing><coordinates>" +
                    "114.4850,29.6050 114.4860,29.6050 114.4860,29.6060 114.4850,29.6050" +
                    "</coordinates></LinearRing></outerBoundaryIs></Polygon>"
            ),
        )
        val features = KmlParser.parse(StringReader(text))
        assertEquals("三个 Placemark 应各出一个要素", 3, features.size)

        val byType = features.groupBy { it.type }
        val point = byType[FeatureType.POINT]?.single()
        val line = byType[FeatureType.LINE]?.single()
        val polygon = byType[FeatureType.POLYGON]?.single()

        assertEquals("点要素：fid", "P1", point?.extendedData?.get("fid"))
        assertEquals("点要素：TBBH", "P101", point?.extendedData?.get("TBBH"))
        assertEquals("线要素：fid", "L1", line?.extendedData?.get("fid"))
        assertEquals("线要素：TBBH", "L101", line?.extendedData?.get("TBBH"))
        assertEquals("面要素：fid", "A1", polygon?.extendedData?.get("fid"))
        assertEquals("面要素：TBBH", "A101", polygon?.extendedData?.get("TBBH"))
    }

    @Test
    fun extendedDataBeforeAndAfterGeometryAreBothCollected() {
        // 有的导出器把 ExtendedData 放在几何之后：顺序不该影响结果
        val text = kml(
            """
            <Placemark>
              <name>点2</name>
              <Point><coordinates>114.4850,29.6050</coordinates></Point>
              <ExtendedData>
                <Data name="fid"><value>P2</value></Data>
              </ExtendedData>
            </Placemark>
            """.trimIndent(),
            """
            <Placemark>
              <name>线2</name>
              <ExtendedData><Data name="fid"><value>L2</value></Data></ExtendedData>
              <LineString><coordinates>114.4850,29.6050 114.4860,29.6060</coordinates></LineString>
            </Placemark>
            """.trimIndent(),
        )
        val features = KmlParser.parse(StringReader(text))
        assertEquals(2, features.size)
        assertEquals("P2", features.first { it.type == FeatureType.POINT }.extendedData["fid"])
        assertEquals("L2", features.first { it.type == FeatureType.LINE }.extendedData["fid"])
    }

    @Test
    fun schemaDataSimpleDataWorksForPointAndLine() {
        // ArcGIS「图层转 KML」默认写法：SchemaData + SimpleData
        val text = kml(
            """
            <Schema name="s" id="s"><SimpleField name="fid" type="string"/></Schema>
            <Placemark>
              <name>点3</name>
              <ExtendedData><SchemaData schemaUrl="#s">
                <SimpleData name="fid">P3</SimpleData>
              </SchemaData></ExtendedData>
              <Point><coordinates>114.4850,29.6050</coordinates></Point>
            </Placemark>
            """.trimIndent(),
            """
            <Placemark>
              <name>线3</name>
              <ExtendedData><SchemaData schemaUrl="#s">
                <SimpleData name="fid">L3</SimpleData>
              </SchemaData></ExtendedData>
              <LineString><coordinates>114.4850,29.6050 114.4860,29.6060</coordinates></LineString>
            </Placemark>
            """.trimIndent(),
        )
        val doc = KmlParser.parseDocument(StringReader(text))
        assertEquals(listOf("fid"), doc.schemaFields)
        assertEquals("P3", doc.features.first { it.type == FeatureType.POINT }.extendedData["fid"])
        assertEquals("L3", doc.features.first { it.type == FeatureType.LINE }.extendedData["fid"])
        assertTrue(
            "字段清单必须包含 fid（属性表据此显示）",
            com.example.xiaofucamera.core.KmlSpotIdResolver.fieldNames(doc.features).contains("fid")
        )
    }
}

/**
 * 带命名空间前缀的 KML（r51 排查要求 3b）。
 *
 * kxml2 的 `FEATURE_PROCESS_NAMESPACES` 默认是**关**的，`parser.name` 会原样返回
 * `kml:Placemark`，于是 KmlParser 里所有标签分支都匹配不上 —— 实测这种文件解析出
 * **0 个要素**（现场表现就是"整层什么都没有"，连属性都没机会丢）。
 * 修复：解析器显式开启命名空间处理，并对标签名再做一次"去前缀"兜底。
 */
class KmlNamespacePrefixTest {

    @Test
    fun prefixedKmlKeepsFeaturesAndAttributes() {
        val text = """
            <kml:kml xmlns:kml="http://www.opengis.net/kml/2.2">
              <kml:Document>
                <kml:Placemark>
                  <kml:name>点A</kml:name>
                  <kml:ExtendedData>
                    <kml:Data name="fid"><kml:value>PA</kml:value></kml:Data>
                  </kml:ExtendedData>
                  <kml:Point><kml:coordinates>114.4850,29.6050</kml:coordinates></kml:Point>
                </kml:Placemark>
              </kml:Document>
            </kml:kml>
        """.trimIndent()
        val features = KmlParser.parse(StringReader(text))
        assertEquals("带前缀的 KML 必须能解析出要素（修复前是 0）", 1, features.size)
        assertEquals("点A", features[0].name)
        assertEquals(FeatureType.POINT, features[0].type)
        assertEquals("PA", features[0].extendedData["fid"])
    }

    @Test
    fun unprefixedKmlIsUnaffectedByNamespaceProcessing() {
        // 开命名空间处理不能把原本正常的文件弄坏（回归护栏）
        val text = """
            <kml xmlns="http://www.opengis.net/kml/2.2">
              <Document>
                <Placemark>
                  <name>线A</name>
                  <ExtendedData><Data name="fid"><value>LA</value></Data></ExtendedData>
                  <LineString><coordinates>114.4850,29.6050 114.4860,29.6060</coordinates></LineString>
                </Placemark>
              </Document>
            </kml>
        """.trimIndent()
        val features = KmlParser.parse(StringReader(text))
        assertEquals(1, features.size)
        assertEquals(FeatureType.LINE, features[0].type)
        assertEquals("LA", features[0].extendedData["fid"])
    }
}
