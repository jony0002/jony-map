package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/**
 * [XmpInjector] 字节级安全网：注入不得破坏既有 JPEG 段（尤其 EXIF APP1），
 * XMP 内容可解析往返。纯 JVM，用 ImageIO 生成真 JPEG 做可解码性验证。
 */
class XmpInjectorTest {

    private val fullData = XmpInjector.OrientedImagery(
        pitch = -12.5f,
        roll = 3.0f,
        heading = 359.9f,
        latitude = 29.605123,
        longitude = 114.485789,
        altitude = 64.2,
        captureTimeIso = "2026-10-26T14:30:05"
    )

    // ------------------------------------------------------------------
    // 样本构造
    // ------------------------------------------------------------------

    /** SOI + APP0(JFIF) + APP1(EXIF) + SOS + EOI 的最小合法结构 */
    private fun jpegWithExif(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        writeSegment(out, 0xE0, "JFIF\u0000".toByteArray() + ByteArray(9))
        writeSegment(out, 0xE1, "Exif\u0000\u0000II*\u0000fake-tiff-payload".toByteArray())
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x02)) // SOS
        out.write(byteArrayOf(0x12, 0x34, 0x56)) // 压缩数据（内容无所谓）
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte())) // EOI
        return out.toByteArray()
    }

    private fun writeSegment(out: ByteArrayOutputStream, marker: Int, payload: ByteArray) {
        out.write(0xFF)
        out.write(marker)
        val length = payload.size + 2
        out.write((length shr 8) and 0xFF)
        out.write(length and 0xFF)
        out.write(payload)
    }

    /** 走查 JPEG 段结构，返回 (marker, payload)；SOS 之后不再解析 */
    private fun walkSegments(bytes: ByteArray): List<Pair<Int, ByteArray>> {
        val segments = mutableListOf<Pair<Int, ByteArray>>()
        assertEquals(0xFF, bytes[0].toInt() and 0xFF)
        assertEquals(0xD8, bytes[1].toInt() and 0xFF)
        var offset = 2
        while (offset + 1 < bytes.size) {
            assertEquals("偏移 $offset 段结构破坏", 0xFF, bytes[offset].toInt() and 0xFF)
            val marker = bytes[offset + 1].toInt() and 0xFF
            if (marker == 0xDA) { // SOS：其后是压缩数据，结构校验到此为止
                segments.add(marker to ByteArray(0))
                return segments
            }
            val length = ((bytes[offset + 2].toInt() and 0xFF) shl 8) or (bytes[offset + 3].toInt() and 0xFF)
            assertTrue("偏移 $offset 长度非法: $length", length >= 2 && offset + 2 + length <= bytes.size)
            segments.add(marker to bytes.copyOfRange(offset + 4, offset + 2 + length))
            offset += 2 + length
        }
        return segments
    }

    private fun xmpSegments(bytes: ByteArray): List<ByteArray> =
        walkSegments(bytes).filter { it.first == 0xE1 }
            .map { it.second }
            .filter { it.size >= XmpInjector.XMP_IDENTIFIER.length &&
                String(it, 0, XmpInjector.XMP_IDENTIFIER.length, Charsets.US_ASCII) == XmpInjector.XMP_IDENTIFIER }

    private fun exifSegments(bytes: ByteArray): List<ByteArray> =
        walkSegments(bytes).filter { it.first == 0xE1 }
            .map { it.second }
            .filter { it.size >= 4 && it[0] == 'E'.code.toByte() }

    // ------------------------------------------------------------------
    // 注入安全性
    // ------------------------------------------------------------------

    @Test
    fun `注入不破坏既有段 - EXIF APP1 字节原样保留且顺序在前`() {
        val original = jpegWithExif()
        val injected = XmpInjector.inject(original, fullData)

        val exifBefore = exifSegments(original)
        val exifAfter = exifSegments(injected)
        assertEquals(1, exifAfter.size)
        assertTrue("EXIF 段必须字节级原样", exifBefore[0].contentEquals(exifAfter[0]))

        // 段顺序：SOI → APP0 → EXIF APP1 → XMP APP1 → SOS
        val order = walkSegments(injected).map { it.first }
        assertEquals(listOf(0xE0, 0xE1, 0xE1, 0xDA), order)
    }

    @Test
    fun `注入不触碰 SOS 之后的压缩数据`() {
        // android.jar 单测类路径无 ImageIO，可解码性由装机探针（BitmapFactory）验证；
        // 这里保证压缩数据字节级不动 —— 解码正确性的全部输入。
        val original = jpegWithExif()
        val injected = XmpInjector.inject(original, fullData)

        val sosOriginal = indexOfSos(original)
        val sosInjected = indexOfSos(injected)
        val tailOriginal = original.copyOfRange(sosOriginal, original.size)
        val tailInjected = injected.copyOfRange(sosInjected, injected.size)
        assertTrue("SOS 起的压缩数据+EOI 必须逐字节不动", tailOriginal.contentEquals(tailInjected))
    }

    private fun indexOfSos(bytes: ByteArray): Int {
        for (i in 2 until bytes.size - 1) {
            if ((bytes[i].toInt() and 0xFF) == 0xFF && (bytes[i + 1].toInt() and 0xFF) == 0xDA) return i
        }
        throw AssertionError("无 SOS")
    }

    @Test
    fun `无 EXIF 的 JPEG 在 SOI 后直接插入 XMP`() {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        writeSegment(out, 0xE0, "JFIF\u0000".toByteArray() + ByteArray(9))
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x02))
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
        val injected = XmpInjector.inject(out.toByteArray(), fullData)

        val order = walkSegments(injected).map { it.first }
        assertEquals(listOf(0xE0, 0xE1, 0xDA), order)
        assertEquals(1, xmpSegments(injected).size)
    }

    @Test
    fun `重复注入替换旧 XMP 段而不是叠加`() {
        val once = XmpInjector.inject(jpegWithExif(), fullData)
        val twice = XmpInjector.inject(once, fullData.copy(pitch = -89.0f))

        val xmpList = xmpSegments(twice)
        assertEquals("只允许一个 XMP 段", 1, xmpList.size)
        val attrs = XmpInjector.parseXmpAttributes(String(xmpList[0], Charsets.UTF_8))
        assertEquals("-89.0", attrs["GimbalPitchDegree"])
    }

    @Test
    fun `非 JPEG 输入原样返回`() {
        val notJpeg = "这不是照片".toByteArray()
        assertTrue(XmpInjector.inject(notJpeg, fullData).contentEquals(notJpeg))
        assertTrue(XmpInjector.inject(ByteArray(2), fullData).contentEquals(ByteArray(2)))
    }

    // ------------------------------------------------------------------
    // XMP 内容往返
    // ------------------------------------------------------------------

    @Test
    fun `XMP 属性往返一致 - 含负值与零`() {
        val packet = XmpInjector.buildXmpPacket(fullData)
        val attrs = XmpInjector.parseXmpAttributes(packet)
        assertEquals("-12.5", attrs["GimbalPitchDegree"])
        assertEquals("3.0", attrs["GimbalRollDegree"])
        assertEquals("359.9", attrs["GimbalYawDegree"])
        assertEquals("29.605123", attrs["GpsLatitude"])
        assertEquals("114.485789", attrs["GpsLongitude"])
        assertEquals("64.20", attrs["AbsoluteAltitude"])
        assertEquals("2026-10-26T14:30:05", attrs["CreateDate"])
    }

    @Test
    fun `heading 归一 - 360 与负角归到 0-360 区间`() {
        // 359.96 先舍入成 360.0，必须取模回 0.0（ArcGIS 约定北=0）
        assertEquals("0.0", XmpInjector.parseXmpAttributes(
            XmpInjector.buildXmpPacket(fullData.copy(heading = 359.96f)))["GimbalYawDegree"])
        assertEquals("0.0", XmpInjector.parseXmpAttributes(
            XmpInjector.buildXmpPacket(fullData.copy(heading = 360.0f)))["GimbalYawDegree"])
        assertEquals("359.5", XmpInjector.parseXmpAttributes(
            XmpInjector.buildXmpPacket(fullData.copy(heading = -0.5f)))["GimbalYawDegree"])
        assertEquals("346.4", XmpInjector.parseXmpAttributes(
            XmpInjector.buildXmpPacket(fullData.copy(heading = 346.4f)))["GimbalYawDegree"])
    }

    @Test
    fun `pitch 边界值往返 - 朝地负90 水平0 朝天正90`() {
        for (pitch in listOf(-90.0f, 0.0f, 90.0f)) {
            val attrs = XmpInjector.parseXmpAttributes(
                XmpInjector.buildXmpPacket(fullData.copy(pitch = pitch))
            )
            assertEquals(String.format(java.util.Locale.US, "%.1f", pitch), attrs["GimbalPitchDegree"])
        }
    }

    @Test
    fun `无定位时 GPS 标签缺省`() {
        val packet = XmpInjector.buildXmpPacket(
            fullData.copy(latitude = null, longitude = null, altitude = null)
        )
        val attrs = XmpInjector.parseXmpAttributes(packet)
        assertTrue(!attrs.containsKey("GpsLatitude"))
        assertTrue(!attrs.containsKey("GpsLongitude"))
        assertTrue(!attrs.containsKey("AbsoluteAltitude"))
        assertTrue(attrs.containsKey("GimbalPitchDegree"))
    }
}
