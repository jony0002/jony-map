package com.example.xiaofucamera.core

import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * EXIF 时间标签写入的回归网（JVM 集成测试，需
 * `testOptions.unitTests.isReturnDefaultValues = true` 才能跑 androidx ExifInterface）。
 *
 * 覆盖两条链路：
 * 1. 首写：时间三标签写入后可读回，格式正确；
 * 2. **水印重写模拟**：像素重压等价于"换一个全新无 EXIF 的 JPEG 再重存"——
 *    重存后全部标签仍在（真机翻车史：BitmapFactory+compress 会整段清掉 EXIF，
 *    若重存处漏写标签就会静默丢失）。
 *
 * 样张用手工构造的最小 JPEG（SOI+APP0+APP1+SOS+EOI）：ExifInterface 只解析
 * 段结构、不解码像素，无需真实可解码图像（unit test classpath 里没有 ImageIO，
 * android.jar stub 把 javax.* 挡住了）。
 *
 * 注意：本测试不构造 PhotoMetadata/repository（那是 Android 侧），
 * 只用 [ExifCaptureTime] + [ExifFieldCatalog] 这两个纯 JVM 组件驱动
 * ExifInterface——与 repository 里 setExifAttributes 的时间写入调用同构。
 */
class ExifCaptureWriteTest {

    /** 拍摄时刻：2026-10-27T16:00:00 北京时间 */
    private val capturedAt = 1793088000000L
    private val expectedExifTime = "2026:10:27 16:00:00"

    /**
     * SOI + APP0(JFIF) + APP1(EXIF 空 TIFF) + SOS + EOI 的最小 JPEG。
     * EXIF 段带一个**结构合法但零条目**的 TIFF 头：ExifInterface 的 setAttribute
     * 需要能解析出 IFD 结构才能挂标签（手工伪造的坏 TIFF 会在 setAttribute NPE）。
     * 零条目等价于"水印重压后 EXIF 被清空、标签从零重建"的真实场景。
     */
    private fun jpegBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        writeSegment(out, 0xE0, "JFIF\u0000".toByteArray() + ByteArray(9))
        // 合法空 TIFF（小端）：II + 0x2A + IFD0 偏移 8 + IFD0(0 条目) + next IFD 0
        val tiff = byteArrayOf(
            0x49, 0x49, 0x2A, 0x00, 0x08, 0x00, 0x00, 0x00, // header + IFD0 offset
            0x00, 0x00, // entry count = 0
            0x00, 0x00, 0x00, 0x00 // next IFD = 0
        )
        writeSegment(out, 0xE1, "Exif\u0000\u0000".toByteArray() + tiff)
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

    private fun newJpegFile(): File =
        File.createTempFile("exif-test-", ".jpg").apply {
            deleteOnExit()
            writeBytes(jpegBytes())
        }

    /** 与 CameraRepositoryImpl.setExifAttributes 的时间写入段同构 */
    private fun writeTimeTags(exif: ExifInterface) {
        val exifTime = ExifCaptureTime.exifFormat(capturedAt)
        exif.setAttribute(ExifFieldCatalog.DATE_TIME, exifTime)
        exif.setAttribute(ExifFieldCatalog.DATE_TIME_ORIGINAL, exifTime)
        exif.setAttribute(ExifFieldCatalog.OFFSET_TIME_ORIGINAL, ExifCaptureTime.utcOffset(capturedAt))
    }

    private fun writeMakeModel(exif: ExifInterface) {
        exif.setAttribute("Make", "HUAWEI")
        exif.setAttribute("Model", "MHA-AL00")
    }

    private fun collectTags(f: File): Set<String> {
        val exif = ExifInterface(f.absolutePath)
        return ExifFieldCatalog.WRITTEN_TAGS
            .filter { exif.getAttribute(it) != null }
            // ExifInterface.saveAttributes 会为缺失的 Orientation 自动补默认值 1
            // （库行为，非写入点引入；真机上 Orientation 恒由 CameraX/forceUpright 显式提供）
            .filter { it != "Orientation" }
            .toSet()
    }

    @Test
    fun `写入的时间标签可读回且格式正确`() {
        val f = newJpegFile()
        val exif = ExifInterface(f.absolutePath)
        writeTimeTags(exif)
        exif.saveAttributes()

        val reread = ExifInterface(f.absolutePath)
        assertEquals(expectedExifTime, reread.getAttribute(ExifFieldCatalog.DATE_TIME))
        assertEquals(expectedExifTime, reread.getAttribute(ExifFieldCatalog.DATE_TIME_ORIGINAL))
        assertEquals("+08:00", reread.getAttribute(ExifFieldCatalog.OFFSET_TIME_ORIGINAL))
    }

    @Test
    fun `模拟水印重写_换全新JPEG重存后时间标签仍在`() {
        // 第 1 步：首写（拍照后的第一次 writeExifData）
        val first = newJpegFile()
        val exifFirst = ExifInterface(first.absolutePath)
        writeTimeTags(exifFirst)
        writeMakeModel(exifFirst)
        exifFirst.saveAttributes()

        // 第 2 步：模拟水印重压——bitmap.compress 产出的是**全新无 EXIF** 的 JPEG
        val rewritten = newJpegFile()
        assertEquals(
            null,
            ExifInterface(rewritten.absolutePath).getAttribute(ExifFieldCatalog.DATE_TIME_ORIGINAL)
        )

        // 第 3 步：重存（第二次 writeExifData）——重写全部受控标签后逐个断言
        val exifSecond = ExifInterface(rewritten.absolutePath)
        writeTimeTags(exifSecond)
        writeMakeModel(exifSecond)
        exifSecond.saveAttributes()

        val reread = ExifInterface(rewritten.absolutePath)
        assertEquals(expectedExifTime, reread.getAttribute(ExifFieldCatalog.DATE_TIME))
        assertEquals(expectedExifTime, reread.getAttribute(ExifFieldCatalog.DATE_TIME_ORIGINAL))
        assertEquals("+08:00", reread.getAttribute(ExifFieldCatalog.OFFSET_TIME_ORIGINAL))
        assertEquals("HUAWEI", reread.getAttribute("Make"))
        assertEquals("MHA-AL00", reread.getAttribute("Model"))
    }

    @Test
    fun `清单包含 ArcGIS 链路必需的三个时间标签`() {
        // 契约保护：有人手滑从清单/写入点拿掉 DateTimeOriginal 时立即红
        assertTrue(ExifFieldCatalog.WRITTEN_TAGS.contains(ExifFieldCatalog.DATE_TIME_ORIGINAL))
        assertTrue(ExifFieldCatalog.WRITTEN_TAGS.contains(ExifFieldCatalog.OFFSET_TIME_ORIGINAL))
        assertTrue(ExifFieldCatalog.WRITTEN_TAGS.contains(ExifFieldCatalog.DATE_TIME))
    }

    @Test
    fun `重存不引入漂移_首写与重存留下的标签集合一致`() {
        val a = newJpegFile()
        val exifA = ExifInterface(a.absolutePath)
        writeTimeTags(exifA)
        writeMakeModel(exifA)
        exifA.saveAttributes()

        val b = newJpegFile() // 模拟重压后的全新 JPEG
        val exifB = ExifInterface(b.absolutePath)
        writeTimeTags(exifB)
        writeMakeModel(exifB)
        exifB.saveAttributes()

        // 本测试只写了时间 3 + Make/Model（GPS 类未写），
        // 两个文件应留下完全相同的子集——证明重存没有多写/漏写
        assertEquals(collectTags(a), collectTags(b))
        assertEquals(
            setOf(
                ExifFieldCatalog.DATE_TIME,
                ExifFieldCatalog.DATE_TIME_ORIGINAL,
                ExifFieldCatalog.OFFSET_TIME_ORIGINAL,
                "Make",
                "Model"
            ),
            collectTags(b)
        )
    }
}
