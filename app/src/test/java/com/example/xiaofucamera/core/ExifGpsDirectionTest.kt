package com.example.xiaofucamera.core

import androidx.exifinterface.media.ExifInterface
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * [ExifGpsDirection] 的**往返**回归网（真实 `ExifInterface`，JVM 集成测试）。
 *
 * ## 为什么必须往返而不是断言常量
 *
 * 本轮修的是一个"声明与值不自洽"的既有缺陷：`GPSImgDirectionRef` 写 `"T"`（真北）而值是磁北。
 * 如果单测写成 `assertEquals("M", ExifGpsDirection.REF_MAGNETIC)`，那只是把常量抄一遍 ——
 * 常量改成 `"T"` 时断言跟着一起改，测试永远绿，等于没测（典型「伪绿」）。
 *
 * 这里改成：**写进真实 JPEG → saveAttributes → 重新打开解析 → 读回来断言**。
 * 于是 `REF_MAGNETIC` 一被改成别的值，读回来的 Ref 就不是 `"M"`，测试立刻红。
 * 同时钉住另一条容易飘的契约：值必须是**磁北**（不能被"顺手改成真北"），
 * 以及 `GPSDestBearing` 必须与 `GPSImgDirection` 同值同 Ref。
 *
 * 样张与 [ExifCaptureWriteTest] 同构：手工最小 JPEG（SOI+APP0+APP1 空 TIFF+SOS+EOI），
 * ExifInterface 只解析段结构、不解码像素，unit test classpath 里不需要 ImageIO。
 */
class ExifGpsDirectionTest {

    /** 北京某点一个典型读数：磁北 82.37°（对应真北约 74.9°，差 7.5°）。 */
    private val magneticAzimuth = 82.37f

    private fun jpegBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte()))
        writeSegment(out, 0xE0, "JFIF\u0000".toByteArray() + ByteArray(9))
        val tiff = byteArrayOf(
            0x49, 0x49, 0x2A, 0x00, 0x08, 0x00, 0x00, 0x00, // 小端头 + IFD0 偏移
            0x00, 0x00, // IFD0 条目数 = 0
            0x00, 0x00, 0x00, 0x00 // next IFD = 0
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

    private fun newJpeg(): File = File.createTempFile("exif-dir-", ".jpg").apply {
        deleteOnExit()
        writeBytes(jpegBytes())
    }

    /** 走被测对象写入后存盘，返回重新解析的实例。 */
    private fun roundTrip(azimuth: Float = magneticAzimuth): ExifInterface {
        val f = newJpeg()
        val writer = ExifInterface(f.absolutePath)
        ExifGpsDirection.write(writer, azimuth)
        writer.saveAttributes()
        return ExifInterface(f.absolutePath)
    }

    @Test
    fun `方向声明是磁北_M_而不是真北_T`() {
        val exif = roundTrip()
        assertEquals("M", exif.getAttribute(ExifGpsDirection.TAG_GPS_IMG_DIRECTION_REF))
        // 语义陷阱：GPSDestBearingRef 同样必须自洽，不能一个 M 一个 T
        assertEquals("M", exif.getAttribute(ExifGpsDirection.TAG_GPS_DEST_BEARING_REF))
    }

    @Test
    fun `值是磁北读数本身_不做磁偏角换算`() {
        val exif = roundTrip()
        // 82.37 → 有理数 "8237/100"；ExifInterface 读回会折算成 double
        assertEquals(82.37, exif.getAttributeDouble(ExifGpsDirection.TAG_GPS_IMG_DIRECTION, -1.0), 0.005)
        assertEquals(82.37, exif.getAttributeDouble(ExifGpsDirection.TAG_GPS_DEST_BEARING, -1.0), 0.005)
        // 若有人在这里"顺手改成真北"，82.37 会变成 74.87（北京 D=-7.5°），下面这行会红
        assertTrue(
            "存储值必须是磁北原值：",
            exif.getAttributeDouble(ExifGpsDirection.TAG_GPS_IMG_DIRECTION, -1.0) > 80.0
        )
    }

    @Test
    fun `ImageDescription 数值可读回但中文被 ASCII 编码降级`() {
        val exif = roundTrip()
        val desc = exif.getAttribute(ExifGpsDirection.TAG_IMAGE_DESCRIPTION)

        // ① 数值必须完整保留（排查时靠它对照方向）
        assertTrue("描述里应含完整方位数值，实际=$desc", desc!!.contains("82.37"))

        // ② 中文与 ° 会被 EXIF 的 ASCII 编码规则替换成 '?' —— 这是**既有缺陷**，
        //    不是本次改动引入的：从真机拉的真实样张 `LYA-AL00` 上读到的就是
        //    `ImageDescription = "??: 72.90973 72?"`（原值本应是「方位: 72.90973 72°」）。
        //    修它要改 EXIF 输出（改成纯 ASCII 文案或干脆不写），属于独立批复项，
        //    故此处如实钉住现状，避免"以为修好了其实还是问号"。
        assertEquals("??: 82.37 82?", desc)
    }

    @Test
    fun `有理数用截断不用四舍五入_与历史实现的精度一致`() {
        // 82.379 * 100 = 8237.9 → 截断 8237（若改四舍五入会变 8238，与存量照片不一致）
        assertEquals("8237/100", ExifGpsDirection.rationalOf(82.379f))
        // 0 附近的边界：不允许出现 "-0/100"
        assertEquals("0/100", ExifGpsDirection.rationalOf(0f))
        assertEquals("35900/100", ExifGpsDirection.rationalOf(359f))
    }

    @Test
    fun `未写入的文件读不到方向声明_证明上面的断言不是空转`() {
        // 反向对照：如果 ExifInterface 在干净文件上也能"读到 M"，那前面几条断言就是假的
        val f = newJpeg()
        val exif = ExifInterface(f.absolutePath)
        assertNull(exif.getAttribute(ExifGpsDirection.TAG_GPS_IMG_DIRECTION_REF))
    }
}
