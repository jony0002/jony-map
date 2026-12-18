package com.example.xiaofucamera.data.parser

import com.example.xiaofucamera.domain.model.FeatureType
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * KMZ 流式解析（r55d）。
 *
 * 改动的实质是"把 KML 条目从 `zip.readBytes()` 换成直接接 `InputStreamReader(zip)`"，
 * 这类改法一旦把流接错（接到外层 input、或提前 close 掉 reader），
 * 表现是**静默解析出 0 个要素**——现场只会看到"导入失败，无法识别的文件"。
 * 所以这里用内存里现造的 KMZ 钉住两条路径：doc.kml 优先、其他名字兜底。
 */
class KmzParserStreamTest {

    private fun kmz(entries: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun kml(name: String = "A"): String = """
        <?xml version="1.0" encoding="UTF-8"?>
        <kml xmlns="http://www.opengis.net/kml/2.2"><Document>
          <Placemark>
            <name>$name</name>
            <Polygon><outerBoundaryIs><LinearRing><coordinates>
              110.1,29.1 110.2,29.2 110.3,29.1 110.1,29.1
            </coordinates></LinearRing></outerBoundaryIs></Polygon>
          </Placemark>
        </Document></kml>
    """.trimIndent()

    @Test
    fun parsesDocKmlEntryFromStream() {
        val bytes = kmz(mapOf("doc.kml" to kml("乔木林")))
        val doc = KmzParser.parseDocument(ByteArrayInputStream(bytes))
        assertEquals(1, doc.features.size)
        assertEquals("乔木林", doc.features[0].name)
        assertEquals(FeatureType.POLYGON, doc.features[0].type)
        assertEquals(4, doc.features[0].coordinates.size)
    }

    @Test
    fun fallsBackToOtherKmlEntryName() {
        // 名字不是 doc.kml 时要靠"第一个 .kml"兜底；这里同时还放了 xsl 干扰项
        val bytes = kmz(
            mapOf(
                "styles.xsl" to "<xsl/>",
                "layer.kml" to kml("灌木林"),
            )
        )
        val doc = KmzParser.parseDocument(ByteArrayInputStream(bytes))
        assertEquals(1, doc.features.size)
        assertEquals("灌木林", doc.features[0].name)
    }

    @Test
    fun emptyArchiveYieldsEmptyDocument() {
        val doc = KmzParser.parseDocument(ByteArrayInputStream(kmz(emptyMap())))
        assertTrue(doc.features.isEmpty())
        assertTrue(doc.schemaFields.isEmpty())
    }
}
