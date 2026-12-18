package com.example.xiaofucamera.domain.model

/**
 * 拍照时写入照片的元数据（位置/姿态/地址）。
 * 还原自 jadx 反编译产物 PhotoMetadata.java（componentN 顺序即字段顺序）。
 */
data class PhotoMetadata(
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val altitude: Double = 0.0,
    val orientation: Float = 0.0f,
    val pitch: Float = 0.0f,
    val roll: Float = 0.0f,
    val hasLocation: Boolean = false,
    val hasAltitude: Boolean = false,
    val deviceRotation: Float = 0.0f,
    val address: String? = null,
    /** true = 没有卫星海拔，[altitude] 是气压计估算值（水印会写「海拔约 xx 米」）。 */
    val altitudeEstimated: Boolean = false,
    /**
     * 快门时刻（epoch 毫秒）。由 [com.example.xiaofucamera.data.repository.CaptureMetadataProvider]
     * 在采集开头记录（快门按下→进入后处理的间隔远小于采集耗时，这是最接近拍摄瞬间的可用值）。
     * EXIF DateTimeOriginal / OffsetTimeOriginal / DateTime 与 XMP xmp:CreateDate 全部同源于此；
     * <= 0 视为未知，写入侧回退「当前时刻」。
     */
    val capturedAtMillis: Long = 0L,
    /**
     * 拍照坐标的来源 provider（0.8.7 / R44 G3）。仅 GPS/GNSS 新解可写入；
     * 拒写坐标时为本次被拒的候选 provider（如 `"network"`），无权限/未请求时 null。
     */
    val locationProvider: String? = null,
    /**
     * 拍照坐标的解龄（毫秒，0.8.7 / R44 G3）：`now - Location.time`；-1 = 未知。
     * 与 EXIF `UserComment` 的 `ageMs=` 同源落盘。
     */
    val locationAgeMs: Long = -1L,
    /**
     * 拒写坐标的原因（0.8.7 / R44 G3）：`"stale"`（超龄/解龄未知）、`"network"`
     * （非 GPS 解）、`"timeout"`（3s 无 GPS 回包）；`null` = 未拒写。
     */
    val locationRejectReason: String? = null
)
