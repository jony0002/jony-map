package com.example.xiaofucamera.core

import android.util.Log
import androidx.exifinterface.media.ExifInterface
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 原生 EXIF 标签「快照 → 回抄」器（2026-10-28，恢复 V0.15 旧版的 42 标签策略）。
 *
 * ## 背景（源码考古结论，见 V0.15 反编译 ID.d()）
 * 旧版水印链路 = bitmap.compress(JPEG, 95) 重压 + 重压**前**按 42 标签清单
 * 全量抄走原生 EXIF、重压**后**逐一写回——所以 XIAOFU 成片的 FocalLength、
 * ISO、曝光参数等原生标签全部存活。现链路的回写只剩受控 14 标签，
 * 原生焦距被清 → ArcGIS Pro 推算不出 HFOV/VFOV → footprint 建不出来。
 *
 * 本类恢复该策略，并把清单收敛为「受控清单之外的」部分：
 * 受控标签（[ExifFieldCatalog.WRITTEN_TAGS]，时间/厂商/GPS/方位）与
 * 尺寸四件套（ImageWidth/ImageLength/PixelXDimension/PixelYDimension，
 * 重压后尺寸可能变化）由 setExifAttributes 权威写入，**一标签一处写**，
 * 回抄清单与受控清单零交集（约束：同一标签不许两处写互相覆盖）。
 *
 * ## 容错纪律（用户约束 1）
 * 逐标签 try-catch：单个标签读取/回写失败只记日志跳过，**不中断整体回写**，
 * 不许因厂商私有格式异常导致整张照片 EXIF 丢失。
 */
object ExifTagPreserver {

    private const val TAG = "XC_Exif"

    /**
     * 回抄清单（V0.15 ID.e 42 标签 − 受控标签 − 尺寸四件套）：
     * - GPS：GPSTimeStamp / GPSDateStamp / GPSProcessingMethod（经纬度/海拔/方位
     *   在受控清单里，App 自产的值比 CameraX 快照更权威）；
     * - 厂商：Software；
     * - 时间：DateTimeDigitized（HAL 写的快门时刻，与 capturedAtMillis 同一时刻，
     *   保留原生值；DateTime/DateTimeOriginal/OffsetTimeOriginal 在受控清单里）；
     * - 曝光参数 14 项：ExposureTime / FNumber / ISOSpeedRatings / ApertureValue /
     *   BrightnessValue / ExposureBiasValue / MaxApertureValue / MeteringMode /
     *   Flash / WhiteBalance / ExposureProgram / ExposureMode / SceneType /
     *   ShutterSpeedValue；
     * - 其他：Artist / Copyright。（UserComment 自 0.8.7/R44 起为 App 受控写入，见 ExifFieldCatalog）
     * 焦距两标签（FocalLength / FocalLengthIn35mmFilm）**不在本清单**：
     * 走 [restore] 的专用兜底链（原生值 → 运行时 CameraOptics → 留空），
     * 但仍在 [Snapshot] 里快照，保证"与受控清单零交集、一标签一处写"。
     */
    val PRESERVED_TAGS: List<String> = listOf(
        "GPSTimeStamp",
        "GPSDateStamp",
        "GPSProcessingMethod",
        "Software",
        "DateTimeDigitized",
        "ExposureTime",
        "FNumber",
        "ISOSpeedRatings",
        "ApertureValue",
        "BrightnessValue",
        "ExposureBiasValue",
        "MaxApertureValue",
        "MeteringMode",
        "Flash",
        "WhiteBalance",
        "ExposureProgram",
        "ExposureMode",
        "SceneType",
        "ShutterSpeedValue",
        "Artist",
        "Copyright",
    )

    /**
     * 重压前的原生 EXIF 快照。
     * @property preserved 受控清单之外的原生标签（键为 ExifInterface 属性名）
     * @property nativeFocal 原生 FocalLength（已过数值校验；焦距兜底链第一级）
     * @property nativeFocal35 原生 FocalLengthIn35mmFilm（焦距兜底链第一级）
     */
    data class Snapshot(
        val preserved: Map<String, String>,
        val nativeFocal: String?,
        val nativeFocal35: Int?
    )

    /**
     * 从原始 JPEG（水印重压前）快照原生标签。
     * 逐标签 try-catch；焦距两标签额外做数值校验，非法格式直接丢弃
     * （交给 restore 的兜底链，绝不让厂商私有异常带进回写）。
     */
    fun capture(source: ExifInterface): Snapshot {
        val map = mutableMapOf<String, String>()
        for (tag in PRESERVED_TAGS) {
            val value = try {
                source.getAttribute(tag)
            } catch (t: Throwable) {
                Log.w(TAG, "读取原生标签 $tag 失败，跳过", t)
                null
            } ?: continue
            map[tag] = value
        }
        val nativeFocal = try {
            source.getAttribute(ExifFieldCatalog.FOCAL_LENGTH)
        } catch (t: Throwable) {
            Log.w(TAG, "读取原生 FocalLength 失败", t)
            null
        }?.takeIf { isValidFocalValue(it) }
            ?: run {
                Log.w(TAG, "原生 FocalLength 缺失或格式非法，走运行时兜底链")
                null
            }
        return Snapshot(
            preserved = map,
            nativeFocal = nativeFocal,
            nativeFocal35 = captureFocal35(source)
        )
    }

    /** 原生 FocalLengthIn35mmFilm（FL35 兜底链第一级）。非法/缺失返回 null。 */
    fun captureFocal35(source: ExifInterface): Int? = try {
        source.getAttribute(ExifFieldCatalog.FOCAL_LENGTH_35MM)?.trim()?.toIntOrNull()
    } catch (t: Throwable) {
        Log.w(TAG, "读取原生 FocalLengthIn35mmFilm 失败", t)
        null
    }

    /**
     * 回抄到重压后的空白 EXIF 上。调用时机：水印重存（第二次 writeExifData）。
     *
     * FL35 兜底链（用户约束 2）：
     * 1. 原生 FocalLengthIn35mmFilm（[Snapshot.nativeFocal35]）；
     * 2. 运行时 [CameraOptics]（LENS_INFO_AVAILABLE_FOCAL_LENGTHS +
     *    SENSOR_INFO_PHYSICAL_SIZE 按 43.27/传感器对角线×焦距 公式换算）；
     * 3. 都拿不到 → 不写。
     * FocalLength 同理：原生（已过数值校验）优先，缺失用 [CameraOptics.focalLengthMm]。
     */
    fun restore(target: ExifInterface, snapshot: Snapshot, optics: CameraOptics?) {
        for ((tag, value) in snapshot.preserved) {
            try {
                target.setAttribute(tag, value)
            } catch (t: Throwable) {
                Log.w(TAG, "回抄标签 $tag 失败，跳过（不影响其余标签）", t)
            }
        }
        restoreFocal(target, snapshot, optics)
    }

    /** 焦距两标签：原生优先、[CameraOptics] 兜底、都无则不写。 */
    private fun restoreFocal(target: ExifInterface, snapshot: Snapshot, optics: CameraOptics?) {
        val focalValue = snapshot.nativeFocal
            ?: optics?.focalLengthMm?.takeIf { it > 0f }?.let { formatRational100(it) }
        if (focalValue != null) {
            try {
                target.setAttribute(ExifFieldCatalog.FOCAL_LENGTH, focalValue)
            } catch (t: Throwable) {
                Log.w(TAG, "写入 FocalLength 失败，跳过", t)
            }
        }
        val fl35 = snapshot.nativeFocal35 ?: optics?.focalLength35mm
        if (fl35 != null && fl35 > 0) {
            try {
                target.setAttribute(ExifFieldCatalog.FOCAL_LENGTH_35MM, fl35.toString())
            } catch (t: Throwable) {
                Log.w(TAG, "写入 FocalLengthIn35mmFilm 失败，跳过", t)
            }
        }
    }

    /** 毫米焦距 → EXIF 有理数（395/100 形式，与 HAL 写法同构）。 */
    private fun formatRational100(mm: Float): String = "${(mm * 100).roundToInt()}/100"

    /**
     * EXIF 有理数/数值格式校验（"395/100" / "3.95" / "6"），拒绝任何非数值文本。
     * 厂商私有格式异常在这里拦下，保证焦距兜底链拿到的一定是可用数值。
     */
    private fun isValidFocalValue(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.contains('/')) {
            val parts = trimmed.split('/')
            if (parts.size != 2) return false
            val numerator = parts[0].toFloatOrNull() ?: return false
            val denominator = parts[1].toFloatOrNull() ?: return false
            return denominator != 0f && numerator >= 0f
        }
        return (trimmed.toFloatOrNull() ?: return false) >= 0f
    }
}

/**
 * 运行时相机光学参数（拍摄链路实时读取，**禁止硬编码机型数值**）。
 * 由 CameraRepositoryImpl 在 updateCamera() 时从 CameraCharacteristics 解析。
 */
data class CameraOptics(
    /** 主镜头物理焦距（毫米，LENS_INFO_AVAILABLE_FOCAL_LENGTHS[0]） */
    val focalLengthMm: Float?,
    /** 35mm 等效焦距（由传感器物理尺寸换算；算不出为 null） */
    val focalLength35mm: Int?
) {
    companion object {
        /** 全画幅对角线 √(36²+24²)，35mm 等效换算基准。 */
        const val FULL_FRAME_DIAGONAL_MM = 43.2666f
    }
}

/**
 * 35mm 等效焦距换算（纯函数，单测直接驱动）：
 * cropFactor = 全画幅对角线 / 传感器对角线；FL35 = round(focal × cropFactor)。
 * 输入非法（非正数）返回 null。
 */
fun computeFocal35(focalMm: Float, sensorWidthMm: Float, sensorHeightMm: Float): Int? {
    if (focalMm <= 0f || sensorWidthMm <= 0f || sensorHeightMm <= 0f) return null
    val diagonal = sqrt(sensorWidthMm * sensorWidthMm + sensorHeightMm * sensorHeightMm)
    if (diagonal <= 0f) return null
    return (CameraOptics.FULL_FRAME_DIAGONAL_MM * focalMm / diagonal).roundToInt()
}
