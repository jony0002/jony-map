package com.example.xiaofucamera.data.writer.shp

import com.example.xiaofucamera.domain.model.GeoCoordinate
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * SHP 记录/文件头的纯字节编码器（块3，2026-12-21 拍板；不碰文件系统，单测按字节断言）。
 *
 * 口径（ESRI Shapefile 白皮书，2D 点/线/面）：
 * - 记录头 8B：`recordNo`（BE int32，1 起）、`contentLen`（BE int32，**16-bit word 数**）；
 * - 内容小端：shapeType(4B) + 几何：
 *   - Point(1)：X、Y（各 LE double）→ 20B；
 *   - PolyLine(3)/Polygon(5)：Box(4×double) + NumParts(=1) + NumPoints(n) + Parts[0]=0 + Points(n×(X,Y))
 *     → `48 + 16n` 字节（面 n 含闭合点，首尾相同、外环顺时针）；
 * - 文件头 100B：magic=9994（BE）、fileLength（BE，word 数 = 文件字节数/2）、version=1000（LE）、
 *   shapeType（LE）、bbox（LE，原 bbox ∪ 新要素 bbox；原空层全 0 时取新要素 bbox）、Z/M 原样保留。
 *
 * ⛔ 只编码**新增的 1 条记录**与头补丁；原记录区由调用方原样复制（字节级不变）。
 */
object ShpRecordEncoder {

    const val HEADER_BYTES = 100
    const val RECORD_HEADER_BYTES = 8
    const val MAGIC = 9994
    const val VERSION = 1000
    const val SHAPE_POINT = 1
    const val SHAPE_POLYLINE = 3
    const val SHAPE_POLYGON = 5

    data class Box(val minX: Double, val minY: Double, val maxX: Double, val maxY: Double) {
        fun union(other: Box): Box = Box(
            minOf(minX, other.minX),
            minOf(minY, other.minY),
            maxOf(maxX, other.maxX),
            maxOf(maxY, other.maxY),
        )

        fun isValid(): Boolean =
            minX.isFinite() && minY.isFinite() && maxX.isFinite() && maxY.isFinite() &&
                minX <= maxX && minY <= maxY

        val isAllZero: Boolean
            get() = minX == 0.0 && minY == 0.0 && maxX == 0.0 && maxY == 0.0
    }

    data class Encoded(val shapeType: Int, val content: ByteArray, val box: Box)

    /** 点要素（1 点）：content 20B，bbox 退化为点自身。 */
    fun encodePoint(point: GeoCoordinate): Encoded {
        val buf = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(SHAPE_POINT)
        buf.putDouble(point.longitude)
        buf.putDouble(point.latitude)
        return Encoded(SHAPE_POINT, buf.array(), Box(point.longitude, point.latitude, point.longitude, point.latitude))
    }

    /** 单 part 折线：≥2 点（开环，不补闭合）。 */
    fun encodePolyLine(points: List<GeoCoordinate>): Encoded {
        require(points.size >= 2) { "线要素至少 2 点" }
        val box = boxOf(points)
        return Encoded(SHAPE_POLYLINE, encodePolyContent(SHAPE_POLYLINE, box, points), box)
    }

    /** 单外环面：入参必须已闭合（首尾相同）、顺时针（由 EditGeometryValidator 规范化）。 */
    fun encodePolygon(closedRing: List<GeoCoordinate>): Encoded {
        require(closedRing.size >= 4) { "面要素闭合环至少 4 个点（含闭合点）" }
        require(closedRing.first() == closedRing.last()) { "面要素环必须闭合（首尾相同）" }
        val box = boxOf(closedRing)
        return Encoded(SHAPE_POLYGON, encodePolyContent(SHAPE_POLYGON, box, closedRing), box)
    }

    private fun encodePolyContent(shapeType: Int, box: Box, points: List<GeoCoordinate>): ByteArray {
        val n = points.size
        val buf = ByteBuffer.allocate(48 + 16 * n).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(shapeType)
        buf.putDouble(box.minX)
        buf.putDouble(box.minY)
        buf.putDouble(box.maxX)
        buf.putDouble(box.maxY)
        buf.putInt(1) // NumParts（块3 只写单 part / 单外环）
        buf.putInt(n)
        buf.putInt(0) // Parts[0]
        for (p in points) {
            buf.putDouble(p.longitude)
            buf.putDouble(p.latitude)
        }
        return buf.array()
    }

    fun boxOf(points: List<GeoCoordinate>): Box {
        require(points.isNotEmpty()) { "空点列无 bbox" }
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (p in points) {
            if (p.longitude < minX) minX = p.longitude
            if (p.latitude < minY) minY = p.latitude
            if (p.longitude > maxX) maxX = p.longitude
            if (p.latitude > maxY) maxY = p.latitude
        }
        return Box(minX, minY, maxX, maxY)
    }

    /** 记录头 8B：recordNo（BE，1 起）+ contentLen（BE，word 数 = 内容字节/2）。 */
    fun encodeRecordHeader(recordNo: Int, contentBytes: Int): ByteArray {
        require(recordNo >= 1) { "记录号从 1 起" }
        require(contentBytes > 0 && contentBytes % 2 == 0) { "记录内容长度必须为偶数正数：$contentBytes" }
        val out = ByteArray(RECORD_HEADER_BYTES)
        writeBeInt(out, 0, recordNo)
        writeBeInt(out, 4, contentBytes / 2)
        return out
    }

    /** 读 100B 头里的 bbox（36..67，LE 4×double）。 */
    fun readBox(header: ByteArray): Box {
        require(header.size >= HEADER_BYTES) { "SHP 头不足 100 字节" }
        return Box(
            leDouble(header, 36),
            leDouble(header, 44),
            leDouble(header, 52),
            leDouble(header, 60),
        )
    }

    /**
     * 新文件头：复制原头 100B（保留 version/shapeType/Z/M 等），只改文件长度（24..27）与 bbox（36..67）。
     *
     * bbox 口径：原要素数 0（空层）或原 bbox 非法 → 取 [newBox]；否则原 bbox ∪ [newBox]。
     */
    fun patchHeader(
        originalHeader: ByteArray,
        oldFeatureCount: Int,
        newFileBytes: Long,
        newBox: Box,
    ): ByteArray {
        require(originalHeader.size == HEADER_BYTES) { "原 SHP 头必须为 100 字节" }
        require(newFileBytes >= HEADER_BYTES && newFileBytes % 2 == 0L) { "SHP 文件长度非法：$newFileBytes" }
        require(newFileBytes / 2 <= Int.MAX_VALUE) { "SHP 文件超过 4GB 上限" }
        val out = originalHeader.copyOf()
        writeBeInt(out, 24, (newFileBytes / 2).toInt())
        val oldBox = readBox(originalHeader)
        val box = if (oldFeatureCount == 0 || !oldBox.isValid()) newBox else oldBox.union(newBox)
        writeLeDouble(out, 36, box.minX)
        writeLeDouble(out, 44, box.minY)
        writeLeDouble(out, 52, box.maxX)
        writeLeDouble(out, 60, box.maxY)
        return out
    }

    /** 空层 100B 头（与 [ShpEmptyLayerWriter.buildHeader] 逐字节一致；单测 B-01 钉）。 */
    fun buildEmptyHeader(shapeType: Int): ByteArray {
        val header = ByteArray(HEADER_BYTES)
        writeBeInt(header, 0, MAGIC)
        writeBeInt(header, 24, HEADER_BYTES / 2)
        writeLeInt(header, 28, VERSION)
        writeLeInt(header, 32, shapeType)
        return header
    }

    // ---- 字节工具（LE/BE 各司其职） ----

    private fun writeBeInt(b: ByteArray, off: Int, v: Int) {
        b[off] = ((v shr 24) and 0xFF).toByte()
        b[off + 1] = ((v shr 16) and 0xFF).toByte()
        b[off + 2] = ((v shr 8) and 0xFF).toByte()
        b[off + 3] = (v and 0xFF).toByte()
    }

    private fun writeLeInt(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v shr 8) and 0xFF).toByte()
        b[off + 2] = ((v shr 16) and 0xFF).toByte()
        b[off + 3] = ((v shr 24) and 0xFF).toByte()
    }

    private fun writeLeDouble(b: ByteArray, off: Int, v: Double) {
        val bits = java.lang.Double.doubleToLongBits(v)
        for (i in 0 until 8) {
            b[off + i] = ((bits shr (8 * i)) and 0xFF).toByte()
        }
    }

    private fun leDouble(b: ByteArray, off: Int): Double {
        var v = 0L
        for (i in 7 downTo 0) v = (v shl 8) or (b[off + i].toLong() and 0xFF)
        return Double.fromBits(v)
    }
}
