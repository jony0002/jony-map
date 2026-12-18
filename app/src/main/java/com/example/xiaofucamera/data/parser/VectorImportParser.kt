package com.example.xiaofucamera.data.parser

import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.SpotPack
import java.io.InputStream
import java.io.InputStreamReader
import java.util.zip.ZipInputStream

/**
 * 矢量/任务包导入统一入口：按扩展名选择解析器。
 *
 * 支持：.kml / .kmz / .shp / .zip（压缩包内含 .shp 或 .kml，
 * 对应原图层管理的“SHP压缩包(.zip)”说明）/ .spotpack（图斑任务包，
 * 契约见 docs/spotpack_contract_v1.md）。
 * 解析失败或无要素时返回 null，由调用方提示“无法识别的文件”。
 *
 * ## r55d：不再先 `input.readBytes()`
 *
 * 原实现对**所有**扩展名都先把整个文件读成一个 byte[]，再包成 ByteArrayInputStream
 * 交给各解析器。现场 `cun.kmz` 是 5.19MB，即导入一开始就固定占 5MB；解包后
 * doc.kml 13.8MB 又被 KmzParser 复制两遍（byte[] + String），峰值 40MB+。
 * 现在 .kml/.kmz/.shp 全部**直接把流喂给解析器**（各解析器本身已是流式的），
 * 只有 .zip 这种"要按内容试探"的格式才需要边扫边解析（见 [parseZip]）。
 */
sealed class VectorImportResult {
    /** 普通矢量图层（KML/KMZ/SHP）。 */
    data class Features(
        val type: LayerType,
        val features: List<MapFeature>,
        /** 图层级属性字段声明（v0.2.4 批复二）：只有 KML/KMZ 会填；SHP 字段在 .dbf 里。 */
        val attributeFields: List<String> = emptyList(),
    ) : VectorImportResult()

    /** 图斑任务包（.spotpack）：走图斑仓储与图斑渲染，不进普通图层列表。 */
    data class SpotPackData(val pack: SpotPack) : VectorImportResult()
}

object VectorImportParser {

    /** @return 解析结果；无法识别时返回 null。 */
    fun parse(fileName: String, input: InputStream): VectorImportResult? {
        val lower = fileName.lowercase()
        val baseName = fileName.substringAfterLast('/').substringBeforeLast('.').ifBlank { "导入图层" }

        return when {
            lower.endsWith(".spotpack") -> {
                // 任务包是 JSON 文本，解析器要整体解析（结构决定版本检查顺序），保持原样
                VectorImportResult.SpotPackData(SpotPackParser.parse(input))
            }
            lower.endsWith(".kml") -> {
                val doc = KmlParser.parseDocument(InputStreamReader(input, Charsets.UTF_8))
                VectorImportResult.Features(LayerType.KML, doc.features, doc.schemaFields)
            }
            lower.endsWith(".kmz") -> {
                val doc = KmzParser.parseDocument(input)
                if (doc.features.isEmpty()) {
                    null
                } else {
                    VectorImportResult.Features(LayerType.KMZ, doc.features, doc.schemaFields)
                }
            }
            lower.endsWith(".shp") -> {
                val features = ShpParser.parse(input, baseName)
                if (features.isEmpty()) null else VectorImportResult.Features(LayerType.SHP, features)
            }
            // ---- D2.5 第二包：3D GeoJSON（顶点 z + elevation_source_type + vertical_datum）----
            // 与 KML 走同一条"要素列表 → 建层"的下游链路；3D 元数据随要素
            // extendedData 一起带下去，AR 侧据 altitude 是否非空决定走顶点高程还是地面平面。
            lower.endsWith(".geojson") || lower.endsWith(".json") -> {
                val text = input.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val layer = com.example.xiaofucamera.core.geo3d.GeoJson3D.parse(text, baseName)
                if (layer.features.isEmpty()) {
                    null
                } else {
                    VectorImportResult.Features(LayerType.GEOJSON, layer.features)
                }
            }
            lower.endsWith(".zip") -> parseZip(input, baseName)
            else -> null
        }
    }

    /**
     * .zip：一遍扫过去，命中 .shp 就按 SHP 解析、命中 .kml 就按 KML 解析。
     *
     * 为什么不像以前那样"先整包读进来，先试 .shp 再试 .kml"：ZipInputStream 是顺序流，
     * 要试两次就得把整包留在内存里（现场 KMZ 走的是 .kmz 分支，但 .zip 也可能是几十 MB）。
     * 顺序扫一遍同样满足"优先 .shp"的语义——包内 .shp 先出现就用它；
     * 若先遇到的是 .kml，就按"第一个能解析的条目"处理，与原先的兜底口径一致。
     */
    private fun parseZip(input: InputStream, baseName: String): VectorImportResult? {
        ZipInputStream(input.buffered(64 * 1024)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val name = entry.name.lowercase()
                    when {
                        name.endsWith(".shp") -> {
                            val hint = entry.name.substringAfterLast('/').substringBeforeLast('.')
                            val features = ShpParser.parse(zip, hint.ifBlank { baseName })
                            if (features.isNotEmpty()) {
                                return VectorImportResult.Features(LayerType.SHP, features)
                            }
                        }
                        name.endsWith(".kml") -> {
                            val doc = KmlParser.parseDocument(InputStreamReader(zip, Charsets.UTF_8))
                            if (doc.features.isNotEmpty()) {
                                return VectorImportResult.Features(LayerType.KML, doc.features, doc.schemaFields)
                            }
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return null
    }
}
