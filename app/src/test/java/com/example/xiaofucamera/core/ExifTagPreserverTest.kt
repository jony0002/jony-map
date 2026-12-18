package com.example.xiaofucamera.core

import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * [ExifTagPreserver] 回抄链的回归网（JVM 集成测试，跑法同 ExifCaptureWriteTest：
 * `-Dorg.gradle.jvmargs="-Xmx2048m -Dfile.encoding=GBK"` + ReturnDefaultValues +
 * test 源集真 Pair.java）。
 *
 * 用户约束逐条对应：
 * - 约束 1（逐标签 try-catch、单标签失败不中断）→ 非法焦距用例；
 * - 约束 2（FL35 兜底链：原生 → 运行时换算 → 留空）→ 兜底链三例；
 * - 约束 3（时间标签单一来源）→ 清单零交集契约例；
 * - 约束 4（mock 原生 42 标签 JPEG → 重压回抄 → 逐标签断言）→ 主链路例。
 *
 * 35mm 等效换算的期望值一律由公式推导（43.2666/对角线×焦距），禁止硬编码机型值。
 */
class ExifTagPreserverTest {

    /** 与 ExifCaptureWriteTest 同款最小 JPEG：合法空 TIFF，等价"重压后 EXIF 清空"。 */
    private fun blankJpegFile(): File = File.createTempFile("exif-preserve-", ".jpg").apply {
        deleteOnExit()
        writeBytes(minimalJpegBytes())
    }

    private fun minimalJpegBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        writeSegment(out, 0xE0, "JFIF\u0000".toByteArray() + ByteArray(9))
        val tiff = byteArrayOf(
            0x49, 0x49, 0x2A, 0x00, 0x08, 0x00, 0x00, 0x00,
            0x00, 0x00,
            0x00, 0x00, 0x00, 0x00
        )
        writeSegment(out, 0xE1, "Exif\u0000\u0000".toByteArray() + tiff)
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte(), 0x00, 0x02))
        out.write(byteArrayOf(0x12, 0x34, 0x56))
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte()))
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

    /** 模拟相机 HAL 产出的原生 JPEG：带一组典型原生标签（含焦距 + 35mm 等效）。 */
    private fun nativeJpegFile(
        focalLength: String? = "395/100",
        focal35: String? = "27",
        extra: Map<String, String> = emptyMap()
    ): File {
        val f = blankJpegFile()
        val exif = ExifInterface(f.absolutePath)
        focalLength?.let { exif.setAttribute("FocalLength", it) }
        focal35?.let { exif.setAttribute("FocalLengthIn35mmFilm", it) }
        exif.setAttribute("ExposureTime", "1/100")
        exif.setAttribute("FNumber", "200/100")
        exif.setAttribute("ISOSpeedRatings", "187")
        exif.setAttribute("ApertureValue", "200/100")
        exif.setAttribute("MaxApertureValue", "200/100")
        exif.setAttribute("MeteringMode", "5")
        exif.setAttribute("Flash", "0")
        exif.setAttribute("WhiteBalance", "0")
        exif.setAttribute("ExposureProgram", "2")
        exif.setAttribute("ExposureMode", "0")
        exif.setAttribute("DateTimeDigitized", "2026:10:28 08:44:27")
        exif.setAttribute("Software", "PLR-AL30 4.3.0.189")
        exif.setAttribute("GPSDateStamp", "2026:10:28")
        exif.setAttribute("UserComment", "行内注释")
        extra.forEach { (k, v) -> exif.setAttribute(k, v) }
        exif.saveAttributes()
        return f
    }

    // ---- 约束 4：mock 原生标签 JPEG → 快照 → 重压回抄 → 逐标签断言 ----

    @Test
    fun `回抄后受控清单之外的原生标签逐个存活`() {
        val native = nativeJpegFile()
        val snapshot = ExifTagPreserver.capture(ExifInterface(native.absolutePath))

        // 模拟水印重压：全新无 EXIF 的 JPEG
        val recompressed = blankJpegFile()
        val exif = ExifInterface(recompressed.absolutePath)
        ExifTagPreserver.restore(exif, snapshot, optics = null)
        exif.saveAttributes()

        val reread = ExifInterface(recompressed.absolutePath)
        val missing = ExifFieldCatalog.PRESERVED_TAGS.filter { reread.getAttribute(it) == null }
        // 原生样张里没写的标签（如 Artist/Copyright/Artist 类空标签）不在断言范围，
        // 只要求「样张里写了的」全部存活
        val writtenByNative = ExifFieldCatalog.PRESERVED_TAGS.filter {
            ExifInterface(native.absolutePath).getAttribute(it) != null
        }
        assertTrue("样张应至少写了 10 个可回抄标签", writtenByNative.size >= 10)
        assertEquals("回抄后不应缺标签", emptyList<String>(), missing.filter { it in writtenByNative })
        assertEquals("395/100", reread.getAttribute("FocalLength"))
        assertEquals("187", reread.getAttribute("ISOSpeedRatings"))
        assertEquals("2026:10:28 08:44:27", reread.getAttribute("DateTimeDigitized"))
    }

    @Test
    fun `原生 35mm 等效焦距随快照回抄`() {
        val native = nativeJpegFile()
        val snapshot = ExifTagPreserver.capture(ExifInterface(native.absolutePath))
        assertEquals(27, snapshot.nativeFocal35)
    }

    // ---- 约束 2：FL35 兜底链 ----

    @Test
    fun `FL35兜底链_原生值优先于运行时换算`() {
        val native = nativeJpegFile(focal35 = "27")
        val snapshot = ExifTagPreserver.capture(ExifInterface(native.absolutePath))
        val exif = ExifInterface(blankJpegFile().absolutePath)
        val optics = CameraOptics(focalLengthMm = 6.98f, focalLength35mm = 24)
        ExifTagPreserver.restore(exif, snapshot, optics)
        assertEquals("27", exif.getAttribute("FocalLengthIn35mmFilm"))
    }

    @Test
    fun `FL35兜底链_原生缺时用运行时换算值`() {
        val native = nativeJpegFile(focal35 = null)
        val snapshot = ExifTagPreserver.capture(ExifInterface(native.absolutePath))
        assertNull(snapshot.nativeFocal35)
        val exif = ExifInterface(blankJpegFile().absolutePath)
        val optics = CameraOptics(focalLengthMm = 6.98f, focalLength35mm = 24)
        ExifTagPreserver.restore(exif, snapshot, optics)
        assertEquals("24", exif.getAttribute("FocalLengthIn35mmFilm"))
    }

    @Test
    fun `FL35兜底链_原生与运行时都缺则不写`() {
        val native = nativeJpegFile(focal35 = null)
        val snapshot = ExifTagPreserver.capture(ExifInterface(native.absolutePath))
        val exif = ExifInterface(blankJpegFile().absolutePath)
        ExifTagPreserver.restore(exif, snapshot, optics = null)
        assertNull(exif.getAttribute("FocalLengthIn35mmFilm"))
    }

    // ---- FocalLength 兜底 ----

    @Test
    fun `FocalLength原生缺时用光学参数换算成有理数`() {
        val native = nativeJpegFile(focalLength = null)
        val snapshot = ExifTagPreserver.capture(ExifInterface(native.absolutePath))
        val exif = ExifInterface(blankJpegFile().absolutePath)
        val optics = CameraOptics(focalLengthMm = 3.95f, focalLength35mm = null)
        ExifTagPreserver.restore(exif, snapshot, optics)
        assertEquals("395/100", exif.getAttribute("FocalLength"))
    }

    // ---- 约束 1 + 约束 4：非法格式标签跳过不崩溃、其余标签不受牵连 ----

    @Test
    fun `非法格式焦距被跳过_其余标签照常回抄`() {
        val native = nativeJpegFile(focalLength = "abc/def!!")
        val snapshot = ExifTagPreserver.capture(ExifInterface(native.absolutePath))
        assertFalse("非法焦距不应进快照", snapshot.preserved.containsKey("FocalLength"))

        // 无兜底光学参数：FocalLength 留空，其余标签全部存活；
        // 原生 FL35(=27) 仍由兜底链正常写回（原生值是链的第一级，不受焦距非法影响）
        val noOpticsFile = blankJpegFile()
        val noOptics = ExifInterface(noOpticsFile.absolutePath)
        ExifTagPreserver.restore(noOptics, snapshot, optics = null)
        noOptics.saveAttributes()
        val reread = ExifInterface(noOpticsFile.absolutePath)
        assertNull(reread.getAttribute("FocalLength"))
        assertEquals("27", reread.getAttribute("FocalLengthIn35mmFilm"))
        assertEquals("187", reread.getAttribute("ISOSpeedRatings"))
        assertEquals("0", reread.getAttribute("Flash"))

        // 有兜底光学参数：走兜底链，不崩溃
        val withOpticsFile = blankJpegFile()
        val withOptics = ExifInterface(withOpticsFile.absolutePath)
        val optics = CameraOptics(focalLengthMm = 3.95f, focalLength35mm = 27)
        ExifTagPreserver.restore(withOptics, snapshot, optics)
        withOptics.saveAttributes()
        val reread2 = ExifInterface(withOpticsFile.absolutePath)
        assertEquals("395/100", reread2.getAttribute("FocalLength"))
        assertEquals("27", reread2.getAttribute("FocalLengthIn35mmFilm"))
    }

    // ---- 约束 3：回抄清单与受控清单零交集（时间标签单一来源） ----

    @Test
    fun `回抄清单与受控清单零交集_时间标签只走capturedAt单一来源`() {
        val overlap = ExifFieldCatalog.PRESERVED_TAGS intersect ExifFieldCatalog.WRITTEN_TAGS.toSet()
        assertEquals(emptySet<String>(), overlap)
        assertFalse(ExifFieldCatalog.PRESERVED_TAGS.contains("DateTime"))
        assertFalse(ExifFieldCatalog.PRESERVED_TAGS.contains("DateTimeOriginal"))
        assertFalse(ExifFieldCatalog.PRESERVED_TAGS.contains("OffsetTimeOriginal"))
    }

    // ---- 35mm 等效换算（期望值全部由公式推导） ----

    @Test
    fun `FL35换算_全画幅恒等_传感器即36x24时FL35等于物理焦距`() {
        // cropFactor = 43.2666 / √(36²+24²) = 43.2666 / 43.2666 = 1
        assertEquals(24, computeFocal35(24f, 36f, 24f))
    }

    @Test
    fun `FL35换算_小底按对角线放大`() {
        // 对角线 = √(5.6²+4.2²) = 7.0；cropFactor = 43.2666/7.0
        // FL35 = round(43.2666 × 3.95 / 7.0) = round(24.4218…) = 24
        assertEquals(24, computeFocal35(3.95f, 5.6f, 4.2f))
        // 对角线 = √(9.6²+7.2²) = 12.0；FL35 = round(43.2666 × 8.8 / 12.0) = round(31.73) = 32
        assertEquals(32, computeFocal35(8.8f, 9.6f, 7.2f))
    }

    @Test
    fun `FL35换算_非法输入返回null`() {
        assertNull(computeFocal35(0f, 36f, 24f))
        assertNull(computeFocal35(-3.95f, 36f, 24f))
        assertNull(computeFocal35(3.95f, 0f, 24f))
        assertNull(computeFocal35(3.95f, 36f, -24f))
    }
}
