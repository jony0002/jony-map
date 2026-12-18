package com.example.xiaofucamera.data.parser

import com.example.xiaofucamera.data.parser.shp.ShpBytes
import com.example.xiaofucamera.data.parser.shp.ShpPolygonRings
import com.example.xiaofucamera.data.parser.shp.ShpRecordReader
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.MapFeature
import java.io.BufferedInputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipInputStream

/**
 * ESRI Shapefile（.shp）解析。
 *
 * 国土云用 libgdal.so 做矢量解析，native 库无法复用，这里按 ESRI Shapefile
 * 技术白皮书自行实现二进制解析：
 * - 文件头 100 字节（字节 0 的 magic = 9994，大端）；
 * - 记录头 8 字节：记录号 + 内容长度（均为大端，长度单位 16-bit word）；
 * - 内容小端：shapeType(1=Point, 3=PolyLine, 5=Polygon, 8=MultiPoint)，
 *   Z/M 变体（11/13/15/21/23/25）按基础几何解析，多余维度跳过；
 * - 坐标 X=经度、Y=纬度（仅支持地理坐标系，投影坐标系需先转换，暂不处理）；
 * - Polygon 取外环（r57a 起按环序 + 有向面积判外环，洞丢弃并计数，见 [ShpPolygonRings]）。
 *
 * .zip 压缩包（含 .shp/.dbf/.prj）会先解包取 .shp。
 *
 * ## r55d：逐条流式读取（不再整文件 readBytes）
 *
 * 原实现先把整个 .shp 读成一个 byte[]，再按记录 `copyOfRange` 切块 ——
 * 峰值 = 文件大小 + 单条记录大小。现场 SHP 是 2.3MB 无感，但这条路是**导入入口**，
 * 一个 100MB 的图层就会当场要 100MB 连续内存（真机堆上限 402MB，再叠加解析出的
 * 对象图，很容易走 r55d 那次 OOM 的老路）。
 *
 * 现在用 BufferedInputStream + 定长读，只保留"单条记录"这一块；
 * 单条记录 > [ShpRecordReader.MAX_RECORD_BYTES]（32MB）时**跳过并记日志**而不是硬要内存——
 * 一条记录 32MB 意味着单个图斑 200 万顶点以上，已超出本 App 的成图与交互能力，
 * 明确跳过比让整次导入崩掉更好，日志里能查到跳过的是第几条。
 */
object ShpParser {

    private const val BUFFER_BYTES = 64 * 1024

    fun parse(input: InputStream, fileNameHint: String = "SHP图层"): List<MapFeature> {
        val stream = if (input is BufferedInputStream) {
            input
        } else {
            BufferedInputStream(input, BUFFER_BYTES)
        }
        // r57a G1：记录遍历收敛到 ShpRecordReader（magic 校验、8B 记录头、16-bit word 长度、
        // 单条 >32MB 跳过、截断安静停下都在那里，与 ShapefileImporter 共用同一份）。
        // 本类的职责只剩「content → MapFeature」。
        val features = ArrayList<MapFeature>()
        var droppedRings = 0
        var featuresWithHoles = 0
        for (record in ShpRecordReader.records(stream, fileNameHint)) {
            val parsed = parseShapeContent(record.content, fileNameHint, record.index) ?: continue
            features += parsed.feature
            if (parsed.droppedRings > 0) {
                droppedRings += parsed.droppedRings
                featuresWithHoles++
            }
        }
        // r57a 决策点 2（已批）：洞丢弃 + 计数，与 KML 侧同一口径（KML 逐要素打，这里按图层汇总——
        // SHP 一条记录一条日志会刷爆 logcat）。措辞与 KmlParser 保持一致，含后果说明。
        if (droppedRings > 0) {
            android.util.Log.i(
                "XC_Import",
                "SHP「$fileNameHint」丢弃 $droppedRings 个内环/附加环（$featuresWithHoles 个要素带洞）：" +
                    "按外环判定，洞内点位仍会判为命中该图斑"
            )
        }
        return features
    }

    /** 解析结果 + 被丢弃的环数（洞 / 附加外环），供调用方汇总日志。 */
    private class ParsedShape(val feature: MapFeature, val droppedRings: Int = 0)

    private fun parseShapeContent(
        content: ByteArray,
        fileNameHint: String,
        index: Int
    ): ParsedShape? {
        if (content.size < 4) return null
        val shapeType = ShpBytes.leInt(content, 0)
        return when (shapeType) {
            1, 11, 21 -> { // Point / PointZ / PointM
                if (content.size < 20) return null
                val lon = ShpBytes.leDouble(content, 4)
                val lat = ShpBytes.leDouble(content, 12)
                ParsedShape(
                    MapFeature(
                        name = "$fileNameHint-${index + 1}",
                        type = FeatureType.POINT,
                        coordinates = listOf(GeoCoordinate(lat, lon))
                    )
                )
            }
            3, 13, 23 -> { // PolyLine
                val (parts, points) = readPartsAndPoints(content)
                if (points.isEmpty()) return null
                val coordinates = parts.map { range ->
                    points.subList(range.first, range.last + 1)
                }.firstOrNull { it.size >= 2 } ?: points
                ParsedShape(
                    MapFeature(
                        name = "$fileNameHint-${index + 1}",
                        type = FeatureType.LINE,
                        coordinates = coordinates
                    )
                )
            }
            5, 15, 25 -> { // Polygon：外环 + 洞丢弃计数（r57a 决策点 2）
                val rings = ShpPolygonRings.split(content) ?: return null
                val coordinates = ArrayList<GeoCoordinate>(rings.outer.size / 2)
                for (p in rings.outer.indices step 2) {
                    // SHP 存的是 (X, Y) = (经度, 纬度)
                    coordinates.add(GeoCoordinate(rings.outer[p + 1], rings.outer[p]))
                }
                if (coordinates.size < com.example.xiaofucamera.core.geo.GeoConstants.MIN_RING_VERTICES) {
                    return null
                }
                ParsedShape(
                    MapFeature(
                        name = "$fileNameHint-${index + 1}",
                        type = FeatureType.POLYGON,
                        coordinates = coordinates
                    ),
                    droppedRings = rings.dropped,
                )
            }
            8, 18, 28 -> { // MultiPoint
                if (content.size < 44) return null
                val numPoints = ShpBytes.leInt(content, 36)
                val coordinates = buildList {
                    for (i in 0 until numPoints) {
                        val base = 40 + i * 16
                        if (base + 16 > content.size) break
                        add(GeoCoordinate(ShpBytes.leDouble(content, base + 8), ShpBytes.leDouble(content, base)))
                    }
                }
                if (coordinates.isEmpty()) return null
                ParsedShape(
                    MapFeature(
                        name = "$fileNameHint-${index + 1}",
                        type = FeatureType.POINT,
                        coordinates = coordinates
                    )
                )
            }
            else -> null // NullShape 及暂不支持的类型
        }
    }

    /** 解析 PolyLine/Polygon 公共结构：box(32B) + numParts + numPoints + parts[] + points[]。 */
    private fun readPartsAndPoints(content: ByteArray): Pair<List<IntRange>, List<GeoCoordinate>> {
        if (content.size < 44) return emptyList<IntRange>() to emptyList()
        val numParts = ShpBytes.leInt(content, 36)
        val numPoints = ShpBytes.leInt(content, 40)
        if (numParts <= 0 || numPoints <= 0) return emptyList<IntRange>() to emptyList()
        val partsStart = 44
        val pointsStart = partsStart + numParts * 4

        val parts = (0 until numParts).map { i ->
            val start = ShpBytes.leInt(content, partsStart + i * 4)
            val end = if (i + 1 < numParts) {
                ShpBytes.leInt(content, partsStart + (i + 1) * 4) - 1
            } else {
                numPoints - 1
            }
            start..end
        }
        val points = (0 until numPoints).mapNotNull { i ->
            val base = pointsStart + i * 16
            if (base + 16 > content.size) return@mapNotNull null
            GeoCoordinate(
                latitude = ShpBytes.leDouble(content, base + 8),
                longitude = ShpBytes.leDouble(content, base)
            )
        }
        return parts to points
    }

    /** 从 zip 压缩包里取出 .shp 再解析（支持“SHP压缩包(.zip)”导入方式）。 */
    fun parseZip(input: InputStream, fallbackName: String = "SHP图层"): List<MapFeature> {
        ZipInputStream(input.buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.lowercase().endsWith(".shp")) {
                    val name = entry.name.substringAfterLast('/').substringBeforeLast('.')
                    return parse(zip, name.ifBlank { fallbackName })
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return emptyList()
    }
}
