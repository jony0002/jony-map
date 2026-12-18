package com.example.xiaofucamera.data.parser

import com.example.xiaofucamera.domain.model.MapFeature
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream

/**
 * KMZ = KML 的 zip 压缩包。解包找到第一个 .kml（优先 doc.kml）后交给 [KmlParser]。
 *
 * v0.2.4 批复二：与 KML 一样要带出图层级字段声明（`<Schema><SimpleField>`），
 * 否则 KMZ 导入时选不出 ID 字段——而现场用的正是 ArcGIS 贴面导出的 KMZ。
 *
 * ## r55d：KML 条目改成**流式**解析
 *
 * 原实现 `zip.readBytes()` + `decodeToString()`：现场 `cun.kmz` 解包后的 doc.kml 是
 * 13,816,418 B，于是先占 13MB byte[]、再转成 13.8M 字符的 String（27.6MB），
 * 单次导入峰值 40MB 以上。真正的解析器（kxml2）本来就是流式的，
 * 这层 byte[] 纯属多余——直接把它接到 `InputStreamReader(zip)` 上，峰值降到 KB 级。
 *
 * 注意：**不要 close 这个 reader**，否则会把整个 zip 流关掉，后续 fallback 条目就读不到了。
 * [KmlParser.parseDocument] 读完即返回，不持有也不关闭入参。
 */
object KmzParser {

    fun parse(input: InputStream): List<MapFeature> = parseDocument(input).features

    fun parseDocument(input: InputStream): KmlParser.KmlDocument {
        ZipInputStream(input.buffered(BUFFER_BYTES)).use { zip ->
            var fallback: KmlParser.KmlDocument? = null
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.lowercase().endsWith(".kml")) {
                    val parsed = KmlParser.parseDocument(InputStreamReader(zip, Charsets.UTF_8))
                    if (entry.name.substringAfterLast('/').equals("doc.kml", ignoreCase = true)) {
                        return parsed
                    }
                    if (fallback == null) fallback = parsed
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
            return fallback ?: KmlParser.KmlDocument(emptyList(), emptyList())
        }
    }

    private const val BUFFER_BYTES = 64 * 1024
}
