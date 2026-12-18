package com.example.xiaofucamera.core.geomag

import android.hardware.GeomagneticField
import android.util.Log

/**
 * 当地磁偏角 `D` 的唯一提供者（Android 侧）。
 *
 * ## 数据来源
 *
 * [GeomagneticField]：Android 平台内置，基于世界地磁模型（WMM）的球谐展开，
 * **离线可用、不需要任何网络或 API Key**，传入经纬度+海拔+时间即可得到 declination。
 * 模型精度优于 1°（远小于我们要修的 7.5° 量级），随时间的漂移由 `timeMillis` 参数承担，
 * 因此不需要我们维护系数表。
 *
 * ## 两个入口，用途不同
 *
 * - [updateReference] / [referenceDeclinationDeg]：**当前设备位置**的磁偏角。
 *   由 [com.example.xiaofucamera.data.repository.LocationRepositoryImpl] 在每次定位回调时喂入
 *   （全工程唯一的定位源），姿态源再从 [referenceDeclinationDeg] 读，于是
 *   「显示口径统一真北」只需要在姿态源改一处。
 * - [declinationDeg]：**任意坐标**的磁偏角。历史照片的方位角要按**照片自己的坐标**换算，
 *   不能用当前位置的 `D`（外业一天跑几十公里，`D` 会变，虽然量小但口径要正确）。
 *
 * ## 缓存
 *
 * 按 0.01°（约 1.1km）网格缓存最近 [CACHE_LIMIT] 条。理由：磁偏角是**位置的低频函数**
 * （每公里变化量级 0.001°），而调用点包括「每帧、每个照片箭头」这类高频路径，
 * 每次都构造 [GeomagneticField] 是纯浪费。实测构造本身也不慢，但没必要付这份钱。
 *
 * 线程安全：`declinationDeg` 加 `@Synchronized`；两个 volatile 字段供 UI 线程无锁读。
 */
object MagneticDeclination {

    private const val TAG = "XC_Orientation"

    /** 缓存条数上限（照片标记可能跨多个地块，但同一屏不会超过几百条）。 */
    private const val CACHE_LIMIT = 64

    /** 缓存网格：0.01° ≈ 1.1km。 */
    private const val GRID = 100.0

    /** 磁偏角日志阈值：变化超过这个量才再打一行（避免定位高频回调刷屏）。 */
    private const val DECLINATION_LOG_STEP_DEG = 0.1f

    /** 按访问顺序淘汰的 LRU（`accessOrder = true`）。 */
    private val cache = object : LinkedHashMap<Long, Float>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Float>?): Boolean =
            size > CACHE_LIMIT
    }

    @Volatile
    private var reference: Float = 0f

    @Volatile
    private var referenceValid: Boolean = false

    /**
     * 当前设备位置的磁偏角（东正西负）。
     *
     * 尚未拿到定位时返回 0（= 不做修正），此时显示口径与改造前**逐位一致**，
     * 不会因为"没有 GPS"就突然显示一个凭空的值。
     */
    fun referenceDeclinationDeg(): Float = if (referenceValid) reference else 0f

    /** 是否已经有可用的参考磁偏角（UI 想标注"未修正"时用）。 */
    fun hasReference(): Boolean = referenceValid

    /**
     * 用最新的定位更新参考磁偏角。由定位源在每次回调时调用，开销 = 一次查表。
     *
     * 日志策略：只在**首次生效**和**值变化 ≥ [DECLINATION_LOG_STEP_DEG] 时**打一行。
     * 定位回调是秒级高频，无条件打会把 logcat 刷满，也会把真正要看的崩溃栈冲掉；
     * 而磁偏角是位置的低频函数，走几十公里才变零点几度，按变化阈值打足够定位问题。
     *
     * @param altM 海拔（米，海平面以上）。缺省 0 的影响可忽略：磁偏角随高度变化极小。
     */
    fun updateReference(latDeg: Double, lonDeg: Double, altM: Double = 0.0) {
        if (!isValidCoordinate(latDeg, lonDeg)) return
        val next = declinationDeg(latDeg, lonDeg, altM)
        val shouldLog = !referenceValid || kotlin.math.abs(next - reference) >= DECLINATION_LOG_STEP_DEG
        reference = next
        referenceValid = true
        if (shouldLog) {
            // 现场校准的第一手证据：D 是多少、有没有生效。不含任何用户数据。
            Log.i(
                TAG,
                "磁偏角生效 lat=%.4f lon=%.4f D=%.2f°（东正西负）→ 显示口径=真北，存储仍磁北"
                    .format(latDeg, lonDeg, next)
            )
        }
    }

    /**
     * 任意坐标的磁偏角（东正西负）。非法坐标、模型异常一律返回 0（不修正），绝不抛异常。
     */
    @Synchronized
    fun declinationDeg(latDeg: Double, lonDeg: Double, altM: Double = 0.0): Float {
        if (!isValidCoordinate(latDeg, lonDeg)) return 0f
        val lon = normalizeLongitude(lonDeg)
        val key = gridKey(latDeg, lon)
        cache[key]?.let { return it }

        val value = runCatching {
            GeomagneticField(
                latDeg.toFloat(),
                lon.toFloat(),
                if (altM.isFinite()) altM.toFloat() else 0f,
                System.currentTimeMillis()
            ).declination
        }.onFailure { Log.w(TAG, "磁偏角读取失败，按 0 处理（不修正）", it) }
            .getOrDefault(0f)

        val safe = if (value.isFinite()) value else 0f
        if (!TrueNorth.isPlausibleDeclination(safe)) {
            // 只告警不裁剪：极端纬度确实可能超过 ±45°，但中国大陆不该出现，出现即说明坐标脏了
            Log.w(TAG, "磁偏角异常 lat=$latDeg lon=$lon 值=${safe}°（超出 ±${TrueNorth.PLAUSIBLE_LIMIT_DEG}°）")
        }
        cache[key] = safe
        return safe
    }

    /** 便于现场排查：把一次修正的输入输出打成一行（不含任何用户可识别信息）。 */
    fun describe(latDeg: Double, lonDeg: Double): String =
        "磁偏角 lat=${"%.4f".format(latDeg)} lon=${"%.4f".format(lonDeg)} " +
            "D=${"%.2f".format(declinationDeg(latDeg, lonDeg))}°（东正西负）"

    private fun isValidCoordinate(latDeg: Double, lonDeg: Double): Boolean =
        latDeg.isFinite() && lonDeg.isFinite() &&
            latDeg >= -90.0 && latDeg <= 90.0 && lonDeg >= -180.0 && lonDeg <= 180.0

    private fun normalizeLongitude(lonDeg: Double): Double {
        var lon = lonDeg
        while (lon < -180.0) lon += 360.0
        while (lon > 180.0) lon -= 360.0
        return lon
    }

    private fun gridKey(latDeg: Double, lonDeg: Double): Long {
        val latKey = Math.round(latDeg * GRID)
        val lonKey = Math.round(lonDeg * GRID)
        return (latKey shl 32) xor (lonKey and 0xFFFFFFFFL)
    }
}
