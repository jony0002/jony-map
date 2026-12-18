package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.TimeZone

/**
 * [ExifCaptureTime] 格式契约：EXIF 时间 / XMP ISO / 时区偏移三产出的格式与
 * 时区正确性。**格式是跨系统契约**（exiftool、ArcGIS Pro、PIL 都按这两个
 * pattern 解析），改格式前必须先确认下游兼容。
 */
class ExifCaptureTimeTest {

    // 2026-10-27 08:00:00 UTC = 北京时间 16:00:00
    private val epochMillis = 1793088000000L

    @Test
    fun `exifFormat 使用冒号分隔的 EXIF 标准格式`() {
        val s = ExifCaptureTime.exifFormat(epochMillis, TimeZone.getTimeZone("Asia/Shanghai"))
        assertEquals("2026:10:27 16:00:00", s)
    }

    @Test
    fun `isoFormat 使用 ISO 8601 本地时间格式`() {
        val s = ExifCaptureTime.isoFormat(epochMillis, TimeZone.getTimeZone("Asia/Shanghai"))
        assertEquals("2026-10-27T16:00:00", s)
    }

    @Test
    fun `utcOffset 东八区输出正偏移`() {
        val s = ExifCaptureTime.utcOffset(epochMillis, TimeZone.getTimeZone("Asia/Shanghai"))
        assertEquals("+08:00", s)
    }

    @Test
    fun `utcOffset 西五区输出负偏移`() {
        // America/Panama 全年 GMT-5，无夏令时干扰
        val s = ExifCaptureTime.utcOffset(epochMillis, TimeZone.getTimeZone("America/Panama"))
        assertEquals("-05:00", s)
    }

    @Test
    fun `utcOffset 在历史时刻按历史偏移计算`() {
        // 关键语义：偏移必须按「拍摄时刻」算，不是按现在算。
        // 上海 1988-1989 年实行的夏令时：1988-10-16 之前 GMT+9。
        // 1988-09-01 00:00 UTC = 北京时间 (GMT+9) 09:00。
        val summer1988 = 589075200000L // 1988-09-01T00:00:00Z
        val s = ExifCaptureTime.utcOffset(summer1988, TimeZone.getTimeZone("Asia/Shanghai"))
        assertEquals("+09:00", s)
    }

    @Test
    fun `UTC 时区输出 Z 记法`() {
        val s = ExifCaptureTime.utcOffset(epochMillis, TimeZone.getTimeZone("UTC"))
        assertEquals("Z", s)
    }

    @Test
    fun `同一时刻 EXIF 与 ISO 产出的本地时间一致`() {
        val zone = TimeZone.getTimeZone("Asia/Shanghai")
        val exif = ExifCaptureTime.exifFormat(epochMillis, zone)
        val iso = ExifCaptureTime.isoFormat(epochMillis, zone)
        // 两种格式各自回解析到 Date，应同值（时区用 UTC 避免本地时区干扰断言）
        val utc = TimeZone.getTimeZone("UTC")
        val a = java.text.SimpleDateFormat(ExifCaptureTime.EXIF_PATTERN, java.util.Locale.US).apply { timeZone = utc }
        val b = java.text.SimpleDateFormat(ExifCaptureTime.XMP_ISO_PATTERN, java.util.Locale.US).apply { timeZone = utc }
        assertEquals(a.parse(exif), b.parse(iso))
    }
}
