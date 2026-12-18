package com.example.xiaofucamera.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 拍摄时刻的格式化单一来源：EXIF 时间标签、XMP xmp:CreateDate 全部经这里产出，
 * 保证 ArcGIS Pro「Acquisition Date」链路上的时间四字段
 * （EXIF DateTime / DateTimeOriginal / OffsetTimeOriginal + XMP CreateDate）同源同值。
 *
 * ## 背景（2026-10-27）
 * Esri「Add Images To Oriented Imagery Dataset」读 **DateTimeOriginal** 填 Acquisition Date；
 * 我们此前只写 DateTime（文件修改语义）且用「落盘时刻」而非拍摄时刻，XMP CreateDate
 * 也是注入时刻——三处各自 new SimpleDateFormat + Date()，时刻和语义都对不上。
 *
 * 约定：epochMillis <= 0 视为未知（旧调用方未传），回退「当前时刻」——这与旧行为一致，
 * 不会比修复前更差；正常链路由 [com.example.xiaofucamera.domain.model.PhotoMetadata]
 * 携带快门时刻，不存在 0 值。
 */
object ExifCaptureTime {

    /** EXIF DateTime / DateTimeOriginal 的标准格式（注意分隔符是冒号，不是短横线） */
    const val EXIF_PATTERN = "yyyy:MM:dd HH:mm:ss"

    /** XMP xmp:CreateDate 使用的 ISO 8601 本地时间格式（与 DJI 出片一致，不带时区后缀） */
    const val XMP_ISO_PATTERN = "yyyy-MM-dd'T'HH:mm:ss"

    /** EXIF DateTime / DateTimeOriginal：拍摄时刻，格式 yyyy:MM:dd HH:mm:ss */
    fun exifFormat(epochMillis: Long, zone: TimeZone = TimeZone.getDefault()): String =
        SimpleDateFormat(EXIF_PATTERN, Locale.US).apply { timeZone = zone }
            .format(Date(epochMillis))

    /** XMP xmp:CreateDate：拍摄时刻，格式 yyyy-MM-ddTHH:mm:ss（本地时区，无后缀） */
    fun isoFormat(epochMillis: Long, zone: TimeZone = TimeZone.getDefault()): String =
        SimpleDateFormat(XMP_ISO_PATTERN, Locale.US).apply { timeZone = zone }
            .format(Date(epochMillis))

    /**
     * EXIF OffsetTimeOriginal：拍摄时刻的时区偏移，格式 ±HH:MM（如 +08:00）。
     * 用 SimpleDateFormat("XXX") 在**该时刻**解析——历史上存在的夏令时切换
     * 由 TimeZone 自动处理（用当前时刻算再套历史时间会差一小时）。
     * GMT 本身输出 "Z"（ISO 8601 零偏移记法，EXIF 标准允许）。
     */
    fun utcOffset(epochMillis: Long, zone: TimeZone = TimeZone.getDefault()): String =
        SimpleDateFormat("XXX", Locale.US).apply { timeZone = zone }.format(Date(epochMillis))
}
