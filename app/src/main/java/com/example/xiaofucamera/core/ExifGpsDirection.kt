package com.example.xiaofucamera.core

import androidx.exifinterface.media.ExifInterface

/**
 * 拍摄方位在 EXIF 里的**唯一写入点**（存储口径 = 磁北）。
 *
 * ## 为什么单独抽出来
 *
 * 这段逻辑原先内联在 `CameraRepositoryImpl.setExifAttributes` 里，属于 Android 侧私有方法，
 * 单测够不着 —— 于是"`GPSImgDirectionRef` 写 `T` 而值是磁北"这种**声明与值不自洽**的缺陷
 * 可以长期存在而无人报警（实际就存在了很久）。抽成只依赖 [ExifInterface] 的对象后，
 * 可以用真实 `ExifInterface` 在 JVM 单测里做**往返断言**（写进去 → 存盘 → 重新解析），
 * 而不是断言一个"我自己写的常量等于我自己写的常量"。
 *
 * ## 口径契约（必须与 [com.example.xiaofucamera.core.geomag.TrueNorth] 一致）
 *
 * | 位置 | 口径 | 说明 |
 * |---|---|---|
 * | `GPSImgDirection` / `GPSDestBearing` 的**值** | **磁北** | 存储口径，历史照片与行业惯例同基准，零迁移 |
 * | 两个 `*Ref` 的**声明** | **`"M"`** | 与值自洽。写 `"T"` 是错的：读端会按真北理解，整批偏一个磁偏角 |
 *
 * App 内**显示**统一真北（读取时补磁偏角），见 [com.example.xiaofucamera.domain.model.PhotoMarkItem.trueAzimuth]。
 * 两件事分开：存储不动、显示修正。混在一起改就会让存量数据口径分裂。
 */
object ExifGpsDirection {

    /**
     * `GPSImgDirectionRef` / `GPSDestBearingRef` 的声明值：**磁北**。
     *
     * EXIF 规范里这两个 Ref 字段只有两个合法取值：`"T"`（真北）、`"M"`（磁北）。
     * 既然值写的是磁北，声明就必须是 `"M"`。改这一处等于改所有新照片的 EXIF 输出，
     * 属于**数据契约变更**，不要在没有批复的情况下动它（评审项 B6）。
     */
    const val REF_MAGNETIC: String = "M"

    /**
     * 写入方位相关的全部 EXIF 字段。
     *
     * @param magneticAzimuthDeg 磁北基准的镜头朝向角（度，0=磁北，顺时针）。
     *   **不要传真北值**：真北值是显示口径，传进来会让存储口径悄悄分裂。
     */
    fun write(exif: ExifInterface, magneticAzimuthDeg: Float) {
        val rational = rationalOf(magneticAzimuthDeg)
        exif.setAttribute(TAG_GPS_IMG_DIRECTION, rational)
        exif.setAttribute(TAG_GPS_IMG_DIRECTION_REF, REF_MAGNETIC)
        // GPSDestBearing 语义上是"到目标点的方位"，这里沿用历史实现写成镜头朝向。
        // 保持与 GPSImgDirection 同值同 Ref，至少不会自相矛盾；语义瑕疵不在本函数范围内修。
        exif.setAttribute(TAG_GPS_DEST_BEARING, rational)
        exif.setAttribute(TAG_GPS_DEST_BEARING_REF, REF_MAGNETIC)
        exif.setAttribute(TAG_IMAGE_DESCRIPTION, descriptionOf(magneticAzimuthDeg))
    }

    /**
     * 度 → EXIF 有理数字符串（`度*100/100`，两位小数）。
     *
     * 用整数截断而非四舍五入：与原实现逐位一致（历史照片里已经是这个精度，
     * 换成四舍五入会让新旧照片在 1/100 度上出现无意义的差异，干扰对表排查）。
     */
    fun rationalOf(azimuthDeg: Float): String = "${(azimuthDeg * 100).toInt()}/100"

    /**
     * `ImageDescription` 里的人类可读方位串（存储文本，同样磁北口径）。
     *
     * ⚠️ **已知缺陷（2026-11-30 实测确认，未修，等批复）**：EXIF 的 `ImageDescription`
     * 是 ASCII 字段，写入时中文与 `°` 会被库替换成 `?`。真机样张（LYA-AL00）读回来是
     * `"??: 72.90973 72?"`，本应是「方位: 72.90973 72°」。
     * 也就是说这个字段从上线起就一直没能正确保存中文。修它要改 EXIF 输出
     * （改成纯 ASCII 如 `Azimuth: 72.9` 或干脆停写），属于数据契约变更，需单独批复。
     * 在那之前保持原样：至少数值部分完好，不影响任何读取链路（App 不读这个字段）。
     */
    fun descriptionOf(azimuthDeg: Float): String = "方位: $azimuthDeg ${azimuthDeg.toInt()}°"

    const val TAG_GPS_IMG_DIRECTION: String = "GPSImgDirection"
    const val TAG_GPS_IMG_DIRECTION_REF: String = "GPSImgDirectionRef"
    const val TAG_GPS_DEST_BEARING: String = "GPSDestBearing"
    const val TAG_GPS_DEST_BEARING_REF: String = "GPSDestBearingRef"
    const val TAG_IMAGE_DESCRIPTION: String = "ImageDescription"
}
