package com.example.xiaofucamera.core

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

/**
 * 向 JPEG 注入 XMP 元数据（Oriented Imagery / ArcGIS Pro 定向影像用）。
 *
 * ## 标签口径（2026-10-26 调研定案，改标签名前必读）
 *
 * ArcGIS Pro「Add Images To Oriented Imagery Dataset」直接读 JPEG 的 EXIF/XMP，
 * 官方 Learn 教程用 DJI 无人机照片文件夹免配置跑通 ⇒ Esri 消费 **DJI `drone-dji`
 * 命名空间**。故本类按 DJI 惯例写（exiftool XMP-drone-dji 组）：
 *
 * | XMP 标签                       | 约定                                              | 本 App 来源 |
 * |--------------------------------|---------------------------------------------------|-------------|
 * | drone-dji:GimbalPitchDegree    | **-90 朝地(像底点) / 0 水平 / +90 朝天**           | PhotoMetadata.pitch 直通（DeviceOrientationSource 同约定，见其 parse() 注释） |
 * | drone-dji:GimbalRollDegree     | 0 = 影像行平行地平线                              | PhotoMetadata.roll 直通 |
 * | drone-dji:GimbalYawDegree      | 北 0° 顺时针（罗盘航向）                           | PhotoMetadata.orientation 直通（remap 后即镜头朝向） |
 * | drone-dji:GpsLatitude / Longitude | 十进制度                                     | 仅 hasLocation 时写 |
 * | drone-dji:AbsoluteAltitude     | 大地高（米）                                      | 仅卫星高度写（估算值不写，与 EXIF GPSAltitude 同纪律） |
 * | xmp:CreateDate                 | ISO 8601                                          | 拍摄时刻 |
 *
 * ⚠️ 注意区分两套口径：ArcGIS 表字段 CameraPitch 是 **0=朝地/90=水平/180=朝天**，
 * 与 DJI 云台角差 +90；换算由 Esri 工具完成，本类不预转。若日后改为直接生成
 * 定向影像表（CSV），pitch 需 +90 后再落 CameraPitch 列。
 *
 * ## 插入方式
 * JPEG APP1 段（payload 前缀 `http://ns.adobe.com/xap/1.0/\0`），插在 EXIF APP1
 * 之后（无 EXIF 则紧跟 SOI）；已存在标准 XMP APP1 时先移除再插，保证幂等。
 * 解析到 SOS(FFDA) 即止，不碰压缩数据。
 */
object XmpInjector {

    /** 标准 XMP APP1 段的 ASCII 标识（以 NUL 结尾） */
    const val XMP_IDENTIFIER = "http://ns.adobe.com/xap/1.0/"

    const val DJI_NS = "http://www.dji.com/drone-dji/1.0/"
    const val XMP_NS = "http://ns.adobe.com/xap/1.0/"
    private const val RDF_NS = "http://www.w3.org/1999/02/22-rdf-syntax-ns#"

    private val XMP_IDENTIFIER_BYTES = (XMP_IDENTIFIER + '\u0000').toByteArray(StandardCharsets.US_ASCII)
    private const val MARKER_SOI = 0xFFD8
    private const val MARKER_SOS = 0xFFDA
    private const val MARKER_EOI = 0xFFD9

    /** 写入 XMP 的姿态/位置数据（App 内部约定，符号见类 KDoc） */
    data class OrientedImagery(
        /** 镜头仰角：-90 朝地 / 0 水平 / +90 朝天（= DJI GimbalPitchDegree 约定，直通不转） */
        val pitch: Float,
        /** 横滚角（0 = 影像行平行地平线） */
        val roll: Float,
        /** 方位角：北 0° 顺时针 */
        val heading: Float,
        val latitude: Double? = null,
        val longitude: Double? = null,
        /** 卫星大地高（米）；气压估算值不应传入 */
        val altitude: Double? = null,
        /** ISO 8601 拍摄时刻，如 2026-10-26T14:30:05 */
        val captureTimeIso: String
    )

    /**
     * 向 JPEG 注入 XMP APP1 段；已有 XMP 段时替换。
     * 输入不是合法 JPEG（SOI 缺失/太短/段结构坏）时原样返回——XMP 失败绝不能弄坏照片。
     */
    fun inject(jpeg: ByteArray, data: OrientedImagery): ByteArray {
        if (!looksLikeJpeg(jpeg)) return jpeg
        val xmpPayload = XMP_IDENTIFIER_BYTES + buildXmpPacket(data).toByteArray(StandardCharsets.UTF_8)
        if (xmpPayload.size > 0xFFFF - 2) return jpeg // 单 APP1 容量上限，照片场景到不了
        return insertApp1(jpeg, xmpPayload)
    }

    /** 生成 XMP 数据包（rdf:Description 属性式，与 DJI 出片一致） */
    fun buildXmpPacket(data: OrientedImagery): String {
        val attrs = buildString {
            append("  <rdf:Description rdf:about=\"\"\n")
            append("    xmlns:drone-dji=\"$DJI_NS\"\n")
            append("    xmlns:xmp=\"$XMP_NS\"\n")
            append("    drone-dji:GimbalPitchDegree=\"${fmt(data.pitch)}\"\n")
            append("    drone-dji:GimbalRollDegree=\"${fmt(data.roll)}\"\n")
            append("    drone-dji:GimbalYawDegree=\"${fmt(normalizeHeading(data.heading))}\"\n")
            data.latitude?.let { append("    drone-dji:GpsLatitude=\"${"%.6f".format(Locale.US, it)}\"\n") }
            data.longitude?.let { append("    drone-dji:GpsLongitude=\"${"%.6f".format(Locale.US, it)}\"\n") }
            data.altitude?.let { append("    drone-dji:AbsoluteAltitude=\"${"%.2f".format(Locale.US, it)}\"\n") }
            append("    xmp:CreateDate=\"${xmlEscape(data.captureTimeIso)}\">\n")
            append("  </rdf:Description>\n")
        }
        return buildString {
            append("<?xpacket begin=\"\uFEFF\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>\n")
            append("<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">\n")
            append(" <rdf:RDF xmlns:rdf=\"$RDF_NS\">\n")
            append(attrs)
            append(" </rdf:RDF>\n")
            append("</x:xmpmeta>\n")
            append("<?xpacket end=\"w\"?>")
        }
    }

    /** 从 XMP 文本提取 drone-dji:* / xmp:* 标签值（单测往返校验 + 宿主机 dump 用） */
    fun parseXmpAttributes(xmp: String): Map<String, String> {
        val result = mutableMapOf<String, String>()
        val pattern = Regex("(?:drone-dji|xmp):([A-Za-z]+)=\"([^\"]*)\"")
        for (m in pattern.findAll(xmp)) result[m.groupValues[1]] = m.groupValues[2]
        return result
    }

    // ------------------------------------------------------------------
    // JPEG 段结构操作
    // ------------------------------------------------------------------

    private fun looksLikeJpeg(bytes: ByteArray): Boolean =
        bytes.size >= 4 && (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xFF) == 0xD8

    /**
     * 扫描段结构，返回 <插入偏移, 待删除的既有 XMP 段区间（可空)>。
     * 插入点：EXIF APP1 之后；无 EXIF APP1 则紧跟 SOI。扫描越过 SOS 停止。
     */
    private fun findInjectionPoint(bytes: ByteArray): Pair<Int, IntRange?> {
        var offset = 2 // 跳过 SOI
        var insertAt = 2
        var xmpRange: IntRange? = null
        while (offset + 4 <= bytes.size) {
            if ((bytes[offset].toInt() and 0xFF) != 0xFF) break // 段结构坏，保守放弃
            val marker2 = bytes[offset + 1].toInt() and 0xFF
            if (marker2 == 0xD9 || marker2 == 0xDA || marker2 == 0x01 || marker2 in 0xD0..0xD7) break
            // 无长度段到此为止；其余段读 2 字节长度
            if (offset + 4 > bytes.size) break
            val length = ((bytes[offset + 2].toInt() and 0xFF) shl 8) or (bytes[offset + 3].toInt() and 0xFF)
            if (length < 2 || offset + 2 + length > bytes.size) break
            val payloadStart = offset + 4
            if (marker2 == 0xE0) { // APP0(JFIF) 必须是第一个段，XMP 不得插到它前面
                insertAt = offset + 2 + length
            } else if (marker2 == 0xE1) { // APP1：区分 EXIF 与 XMP
                if (startsWith(bytes, payloadStart, "Exif\u0000\u0000".toByteArray(StandardCharsets.US_ASCII))) {
                    insertAt = offset + 2 + length // EXIF APP1 整段之后
                } else if (startsWith(bytes, payloadStart, XMP_IDENTIFIER_BYTES)) {
                    xmpRange = offset..(offset + 2 + length - 1)
                }
            }
            offset += 2 + length
        }
        return insertAt to xmpRange
    }

    private fun startsWith(bytes: ByteArray, offset: Int, prefix: ByteArray): Boolean {
        if (offset + prefix.size > bytes.size) return false
        for (i in prefix.indices) {
            if (bytes[offset + i] != prefix[i]) return false
        }
        return true
    }

    private fun insertApp1(jpeg: ByteArray, xmpPayload: ByteArray): ByteArray {
        val (insertAt, xmpRange) = findInjectionPoint(jpeg)
        val out = ByteArrayOutputStream(jpeg.size + xmpPayload.size + 8)
        val rangeStart = xmpRange?.first ?: -1
        val rangeEnd = xmpRange?.last ?: -2
        out.write(jpeg, 0, insertAt)
        writeApp1(out, xmpPayload)
        for (i in insertAt until jpeg.size) {
            if (i in rangeStart..rangeEnd) continue // 跳过被替换的旧 XMP 段
            out.write(jpeg[i].toInt())
        }
        return out.toByteArray()
    }

    private fun writeApp1(out: ByteArrayOutputStream, payload: ByteArray) {
        val length = payload.size + 2
        out.write(0xFF)
        out.write(0xE1)
        out.write((length shr 8) and 0xFF)
        out.write(length and 0xFF)
        out.write(payload)
    }

    /** +0.0 吞掉负零（-0.0 会格式化成 "-0.0"，ArcGIS 数值无碍但难看，与 -0.0° 显示债务同源） */
    private fun fmt(v: Float): String = String.format(Locale.US, "%.1f", v + 0f)

    /**
     * 方位角归一：先按 0.1° 舍入再取模 [0,360)。顺序不能反——359.96 先取模照样舍成
     * 360.0（ArcGIS 表字段约定北=0°，360.0 会被当无效值），与 WatermarkLineBuilder
     * formatAzimuth 同一规则、同一根因在 XMP 侧的镜像。
     */
    internal fun normalizeHeading(heading: Float): Float {
        val rounded = Math.round(heading * 10f) / 10f
        return ((rounded % 360f) + 360f) % 360f
    }

    private fun xmlEscape(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
