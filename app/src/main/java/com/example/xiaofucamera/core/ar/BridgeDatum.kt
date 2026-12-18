package com.example.xiaofucamera.core.ar

import java.util.Locale

/**
 * 3D 桥面基准点（D2.5 第二包 / v0.2.6 P0-2）。
 *
 * ## 它是什么
 *
 * 3D 要素的顶点 `z` 是**相对某个零点的高差**（`vertical_datum` 只是个名字，不是数值）。
 * 要把 z 换成参与投影的绝对高程，必须知道那个零点的绝对高程——这就是本类。
 *
 * ```
 * 顶点绝对高程 = datum.altitudeM + z
 * ```
 *
 * ## 为什么必须由人标定，而不能自动算
 *
 * 未标定时 `ArGroundResolver` 退化为"零点 = 相机脚下地面"，于是
 * `相对高差 = z − 机高`，**与 GPS 高程完全无关**（两项同源相减）。
 * 这在"站在桥面上看桥面线"时恰好是对的（z=0 落在脚下 = 桥面），而且**最稳**。
 *
 * 一旦标定成常数，相对高差变成 `datum + z − 相机高程`：**相机 GPS 高程的噪声
 * （民用 3~10m，跳变式）会直接进画面**。换来的是"模型锚在世界坐标里"——
 * 与设计高程可比、跨启动一致。
 *
 * 两个口径各有用途，所以本批做成**可选**：默认不标定（稳），需要绝对对位时才标定。
 * 角标/日志必须能看出当前是哪一个，否则"线怎么忽高忽低"永远归不了因。
 *
 * ## 怎么标
 *
 * 站到桥面上、手机保持常规持握高度，点「用当前定位标定」：
 * `datum = 相机高程 − 机高`（= 脚下地面，站桥上即桥面）。
 *
 * ⚠️ **站在岸上标定等于把基准标到岸上**，整条 3D 线会整体抬高/降低一个岸与桥的高差。
 * 现场提示文案必须写明这一点。
 *
 * @property altitudeM 基准点绝对高程（米，与 `CameraPose.altM` 同基准）
 * @property latDeg 标定时的纬度（仅用于"距此多远"的提示与追溯）
 * @property lonDeg 标定时的经度
 * @property calibratedAtMillis 标定时刻（epoch millis），0 = 未知
 */
data class BridgeDatum(
    val altitudeM: Double,
    val latDeg: Double = Double.NaN,
    val lonDeg: Double = Double.NaN,
    val calibratedAtMillis: Long = 0L
) {

    /** 是否可用于投影（高程必须有限）。 */
    val isUsable: Boolean get() = altitudeM.isFinite()

    /** 到某点的水平距离（米）；坐标不可用时 null。 */
    fun distanceToM(latDeg: Double, lonDeg: Double): Double? {
        if (!this.latDeg.isFinite() || !this.lonDeg.isFinite()) return null
        if (!latDeg.isFinite() || !lonDeg.isFinite()) return null
        if (this.latDeg !in -90.0..90.0 || latDeg !in -90.0..90.0) return null
        return GeoMath.horizontalDistanceMeters(
            lon1Deg = this.lonDeg,
            lat1Deg = this.latDeg,
            lon2Deg = lonDeg,
            lat2Deg = latDeg
        )
    }

    /**
     * 一行可读描述（面板与日志共用）。
     *
     * @param timeLabel 已格式化的标定时间（`MM-dd HH:mm`）；空串 = 不显示时间
     * @param distanceM 当前距标定点的距离；null = 不显示
     */
    fun label(timeLabel: String, distanceM: Double?): String {
        val alt = String.format(Locale.ROOT, "%+.2fm", altitudeM)
        val parts = mutableListOf<String>()
        if (timeLabel.isNotEmpty()) parts += "$timeLabel 标定"
        distanceM?.takeIf { it.isFinite() }?.let {
            parts += if (it < 1000.0) {
                String.format(Locale.ROOT, "距此 %.0fm", it)
            } else {
                String.format(Locale.ROOT, "距此 %.1fkm", it / 1000.0)
            }
        }
        return if (parts.isEmpty()) alt else "$alt（${parts.joinToString("，")}）"
    }
}

/**
 * [BridgeDatum] 的持久化编解码（纯 JVM，无 Android 依赖）。
 *
 * 单独抽出来的理由：`SharedPreferences` 拿不到纯 JVM 单测，而"跨启动读回来还是那个数"
 * 恰恰是本功能的核心不变量（标一次、全天有效）。把编解码与校验放在这里，
 * 就能用"写进 Map → 从 Map 读回"模拟一次重启，把这条不变量钉住。
 */
object BridgeDatumCodec {

    const val KEY_ALTITUDE = "datum_altitude_m"
    const val KEY_LAT = "datum_lat_deg"
    const val KEY_LON = "datum_lon_deg"
    const val KEY_TIME = "datum_time_ms"

    /** 编码成字符串表（`SharedPreferences` 只放得下基本类型，统一用 String 便于人工排查）。 */
    fun encode(datum: BridgeDatum): Map<String, String> = mapOf(
        KEY_ALTITUDE to formatAlt(datum.altitudeM),
        // 经纬度必须给到 7 位小数（≈1cm）：3 位小数 ≈111m，"距此 3m" 就完全失真了
        KEY_LAT to formatDeg(datum.latDeg),
        KEY_LON to formatDeg(datum.lonDeg),
        KEY_TIME to datum.calibratedAtMillis.toString()
    )

    /**
     * 从字符串表解码。
     *
     * 任何一项缺失 / 非数字 / 越界 → 返回 null（**不做部分恢复**：半个基准比没有更危险，
     * 会画出一条看起来正常、实则错了几十米的 3D 线）。
     *
     * @param read 按键取值（`SharedPreferences.getString` 的薄包装）
     */
    fun decode(read: (String) -> String?): BridgeDatum? {
        val alt = read(KEY_ALTITUDE)?.toDoubleOrNull() ?: return null
        if (!alt.isFinite()) return null
        val lat = read(KEY_LAT)?.toDoubleOrNull() ?: Double.NaN
        val lon = read(KEY_LON)?.toDoubleOrNull() ?: Double.NaN
        val time = read(KEY_TIME)?.toLongOrNull() ?: 0L
        if (lat.isFinite() && lat !in -90.0..90.0) return null
        if (lon.isFinite() && lon !in -180.0..180.0) return null
        return BridgeDatum(
            altitudeM = alt,
            latDeg = lat,
            lonDeg = lon,
            calibratedAtMillis = if (time > 0L) time else 0L
        )
    }

    private fun formatAlt(v: Double): String =
        if (v.isFinite()) String.format(Locale.ROOT, "%.3f", v) else ""

    private fun formatDeg(v: Double): String =
        if (v.isFinite()) String.format(Locale.ROOT, "%.7f", v) else ""
}
