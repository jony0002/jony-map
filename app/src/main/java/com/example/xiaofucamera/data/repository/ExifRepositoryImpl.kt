package com.example.xiaofucamera.data.repository

import androidx.exifinterface.media.ExifInterface
import com.example.xiaofucamera.domain.model.PhotoExif
import com.example.xiaofucamera.domain.repository.ExifRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * EXIF 读取仓储实现。
 *
 * 还原自 jadx 反编译产物 ExifRepositoryImpl.java：
 * - readExif() 原为 withContext(Dispatchers.IO) { ... }，解析失败返回 null；
 * - 标签统一使用字符串字面量（与反编译产物中 setAttribute/getAttribute 的字面量一致）；
 * - 方位角解析支持 "num/den" 有理数格式。
 */
@Singleton
class ExifRepositoryImpl @Inject constructor() : ExifRepository {

    override suspend fun readExif(path: String): PhotoExif? = withContext(Dispatchers.IO) {
        try {
            val exif = ExifInterface(path)

            val latLong = FloatArray(2)
            val hasLatLong = exif.getLatLong(latLong)

            val gpsDirectionRaw = exif.getAttribute("GPSImgDirection")
            val directionDegrees = parseRational(gpsDirectionRaw)

            val width = exif.getAttributeInt("ImageWidth", 0)
            val height = exif.getAttributeInt("ImageLength", 0)

            PhotoExif(
                dateTime = exif.getAttribute("DateTime"),
                latitude = if (hasLatLong) latLong[0].toDouble() else null,
                longitude = if (hasLatLong) latLong[1].toDouble() else null,
                imageOrientation = getOrientationName(
                    exif.getAttribute("Orientation")?.toIntOrNull()
                ),
                gpsDirection = directionDegrees?.let { getDirectionName(it) } ?: gpsDirectionRaw,
                directionDegrees = directionDegrees,
                make = exif.getAttribute("Make"),
                model = exif.getAttribute("Model"),
                width = width.takeIf { it > 0 },
                height = height.takeIf { it > 0 },
                focalLength = exif.getAttribute("FocalLength"),
                aperture = exif.getAttribute("FNumber"),
                iso = exif.getAttribute("PhotographicSensitivity")
                    ?: exif.getAttribute("ISOSpeedRatings"),
                exposureTime = exif.getAttribute("ExposureTime")
            )
        } catch (e: Exception) {
            null
        }
    }

    /** 方位角 → 中文方位名。 */
    private fun getDirectionName(degrees: Float): String {
        val value = degrees.toDouble()
        return when {
            value >= 337.5 || value < 22.5 -> "北"
            value < 67.5 -> "东北"
            value < 112.5 -> "东"
            value < 157.5 -> "东南"
            value < 202.5 -> "南"
            value < 247.5 -> "西南"
            value < 292.5 -> "西"
            value < 337.5 -> "西北"
            else -> "北"
        }
    }

    /** EXIF Orientation → 中文说明。 */
    private fun getOrientationName(orientation: Int?): String? = when (orientation) {
        null -> null
        0 -> "未定义"
        1 -> "正常"
        2 -> "水平翻转"
        3 -> "旋转180°"
        4 -> "垂直翻转"
        5 -> "转置"
        6 -> "旋转90°"
        7 -> "横向转置"
        8 -> "旋转270°"
        else -> "未知"
    }

    /** 解析 EXIF 有理数（"12/3"）或纯数字字符串。 */
    private fun parseRational(value: String?): Float? {
        if (value == null) return null
        return try {
            if (value.contains('/')) {
                val parts = value.split('/')
                if (parts.size == 2) {
                    val numerator = parts[0].toFloatOrNull()
                    val denominator = parts[1].toFloatOrNull()
                    if (numerator != null && denominator != null && denominator != 0f) {
                        numerator / denominator
                    } else {
                        null
                    }
                } else {
                    value.toFloatOrNull()
                }
            } else {
                value.toFloatOrNull()
            }
        } catch (e: Exception) {
            null
        }
    }
}
