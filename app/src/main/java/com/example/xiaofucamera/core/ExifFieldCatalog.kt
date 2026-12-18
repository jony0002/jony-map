package com.example.xiaofucamera.core

/**
 * 本应用会写进照片 EXIF 的**全部标签清单**（单一事实来源）。
 *
 * ## 为什么要有这份清单（2026-10-27）
 * 水印重写链路：bitmap.compress 重压像素 → 原 JPEG 的 EXIF **整段清空** →
 * [com.example.xiaofucamera.data.repository.CameraRepositoryImpl.setExifAttributes]
 * 在重存处从空白重建。清标签不是"漏回填"——重存调用的就是同一个写入方法，
 * 清单在这里列全的作用：
 * 1. **对表**：装机后 exiftool/PIL dump 逐字段核对时的验收基准（ArcGIS 链路排查用）；
 * 2. **防漂移**：日后新增标签改这里 + setExifAttributes 两处同步，单测
 *    [ExifCaptureWriteTest] 会用本清单驱动「重存后逐标签断言」；
 * 3. **排查入口**：GIS 侧反馈缺字段时，先对照本清单判断是"从未写"还是"被清"。
 *
 * ## 两份清单的分工（2026-10-28，恢复 V0.15 的 42 标签策略）
 * - [WRITTEN_TAGS]：**App 权威写入**（受控值），来源是 PhotoMetadata / Build /
 *   CameraOptics——时间/厂商/GPS/方位/焦距；
 * - [PRESERVED_TAGS]：**原生回抄**（[ExifTagPreserver] 在水印重压前快照、
 *   重存时逐标签回写），来源是相机 HAL 写进原始 JPEG 的真实值——曝光参数等。
 * 两份清单**零交集**：同一标签只允许一处写（时间标签已按 58f21bf 的
 * capturedAtMillis 单一来源纪律从回抄清单剔除；尺寸四件套重压后会变，
 * 由 setExifAttributes 按重压后实际尺寸写，也不回抄）。
 *
 * 注意区分：GPS 经纬度在 ExifInterface 的属性名是 GPSLatitude/GPSLongitude
 * （经 setLatLong 折算写入 GPS IFD）。Altitude 仅在卫星高度有效时写
 * （估算值纪律见 repository KDoc）。
 */
object ExifFieldCatalog {

    /** ExifInterface 属性名：文件修改时间（拍摄时刻，与 DateTimeOriginal 同值） */
    const val DATE_TIME = "DateTime"

    /** ExifInterface 属性名：**快门时刻**（ArcGIS Pro Acquisition Date 的来源，核心字段） */
    const val DATE_TIME_ORIGINAL = "DateTimeOriginal"

    /** ExifInterface 属性名：拍摄时刻的时区偏移（±HH:MM，如 +08:00） */
    const val OFFSET_TIME_ORIGINAL = "OffsetTimeOriginal"

    /** ExifInterface 属性名：物理焦距（毫米，有理数如 395/100 = 3.95mm） */
    const val FOCAL_LENGTH = "FocalLength"

    /**
     * ExifInterface 属性名：35mm 等效焦距。
     * **ArcGIS Pro 推算 HFOV/VFOV 的直接来源**（DJI 样张数学验证：
     * FL35=24 → HFOV=2·atan(36/48)=73.739795°）。兜底链：
     * 原生标签 → CameraCharacteristics 换算（43.27/传感器对角线×焦距）→ 不写。
     */
    const val FOCAL_LENGTH_35MM = "FocalLengthIn35mmFilm"

    /** App 权威写入的受控标签（写入点唯一：setExifAttributes）。 */
    val WRITTEN_TAGS: List<String> = listOf(
        DATE_TIME,
        DATE_TIME_ORIGINAL,
        OFFSET_TIME_ORIGINAL,
        "Make",
        "Model",
        "ImageDescription",
        "Orientation",
        "Latitude",
        "Longitude",
        "Altitude",
        "GPSImgDirection",
        "GPSImgDirectionRef",
        "GPSDestBearing",
        "GPSDestBearingRef",
        FOCAL_LENGTH,
        FOCAL_LENGTH_35MM,
        // 0.8.7（R44 G3）：坐标来源/解龄或拒写原因（ASCII 前缀，见 ExifLocationComment）。
        // 从 PRESERVED_TAGS 移入受控清单：一标签只允许一处写（零交集纪律）。
        "UserComment",
    )

    /**
     * 原生回抄清单（水印重存时逐标签写回，容错纪律见 [ExifTagPreserver]）。
     * 语义上属于"照片里应当活着的标签"，与 [WRITTEN_TAGS] 合起来构成
     * 成片 EXIF 的完整预期集合（对表时两份都要查）。
     */
    val PRESERVED_TAGS: List<String> = ExifTagPreserver.PRESERVED_TAGS
}
