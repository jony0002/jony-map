package com.example.xiaofucamera.domain.model

/**
 * 照片 EXIF 信息。
 * 还原自 jadx 反编译产物 PhotoExif.java（componentN 顺序即字段顺序，全部可空且默认 null）。
 */
data class PhotoExif(
    val dateTime: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val imageOrientation: String? = null,
    val gpsDirection: String? = null,
    val directionDegrees: Float? = null,
    val make: String? = null,
    val model: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val focalLength: String? = null,
    val aperture: String? = null,
    val iso: String? = null,
    val exposureTime: String? = null
)
