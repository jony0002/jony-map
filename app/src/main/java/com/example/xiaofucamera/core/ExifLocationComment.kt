package com.example.xiaofucamera.core

import androidx.exifinterface.media.ExifInterface
import com.example.xiaofucamera.domain.location.FixSourcePolicy
import com.example.xiaofucamera.domain.model.PhotoMetadata

/**
 * EXIF 坐标来源注释（`UserComment`，0.8.7 数据卫生 G3 / R44）。
 *
 * ## 为什么写在这里
 *
 * 12-17 外业（`tem/d93/`）：EXIF 只写经纬度，不写"这个坐标哪来的、几秒前的"；
 * 080 用 15s 前、081 用 63s 前的旧解静默写点（偏 10~26m），事后只能从 CSV 反推。
 * R44 起：坐标写入口径与 `UserComment` 同源——
 * - 写入：`gnss=gps;ageMs=<毫秒>`（只接受 GPS/GNSS 且解龄 ≤ [FixSourcePolicy.MAX_FIX_AGE_MILLIS]）；
 * - 拒写：`gnss=none;reason=stale|network|timeout`（不写经纬度，但留拒绝原因）。
 *
 * ## ASCII 前缀（用户确认 3）
 *
 * EXIF 规范 `UserComment` 前 8 字节是字符集标识，ASCII 为 `"ASCII\0\0\0"`。
 * 用 [ExifInterface] 标准 `setAttribute` 写入，前缀由本类统一拼；读取端按前缀剥离。
 * 纯 ASCII 载荷（避免历史上 `ImageDescription` 中文字段被库写成 `?` 的缺陷）。
 */
object ExifLocationComment {

    /** EXIF `UserComment` 属性名（与 [ExifFieldCatalog] 同字面量）。 */
    const val TAG: String = "UserComment"

    /** EXIF 规范 ASCII 字符集前缀（8 字节：`ASCII` + 3 个 NUL）。 */
    const val ASCII_PREFIX: String = "ASCII\u0000\u0000\u0000"

    /** 拒写原因固定取值（与 PhotoMetadata.locationRejectReason 同源）。 */
    const val REASON_STALE: String = "stale"
    const val REASON_NETWORK: String = "network"
    const val REASON_TIMEOUT: String = "timeout"

    /**
     * 生成 `UserComment` 载荷（不含 ASCII 前缀）。
     *
     * @return null = 无需写注释（无定位权限/未尝试，或没有拒绝原因）
     */
    fun payload(metadata: PhotoMetadata): String? {
        if (metadata.hasLocation) {
            val provider = metadata.locationProvider
                ?.takeIf { it == "gps" || it == "gnss" }
                ?: "gps"
            val age = metadata.locationAgeMs
            return "gnss=$provider;ageMs=${if (age < 0L) -1L else age}"
        }
        val reason = metadata.locationRejectReason ?: return null
        return "gnss=none;reason=$reason"
    }

    /** 写入 EXIF：标准 API `setAttribute(TAG, ASCII_PREFIX + payload)`。 */
    fun write(exif: ExifInterface, metadata: PhotoMetadata) {
        val body = payload(metadata) ?: return
        exif.setAttribute(TAG, ASCII_PREFIX + body)
    }

    /** 读回并剥掉 ASCII 前缀（单测往返/事后核验用）；无标签返回 null。 */
    fun read(exif: ExifInterface): String? {
        val raw = exif.getAttribute(TAG) ?: return null
        return raw.removePrefix(ASCII_PREFIX)
    }
}
