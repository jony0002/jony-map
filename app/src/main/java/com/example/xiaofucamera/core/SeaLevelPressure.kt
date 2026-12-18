package com.example.xiaofucamera.core

import android.content.Context
import android.util.Log
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

/**
 * 当地海平面气压（QNH）的轻量来源，给未校准的气压海拔做基准修正。
 *
 * ## 为什么需要（2026-10-26 真机「海拔约 -20 米」）
 *
 * 未校准的气压高度按国际标准大气换算（海平面 1013.25 hPa）。但真实 QNH 随天气
 * 变化很大：当天通山实测 **1023.4 hPa**，比标准高 10.1 hPa，每 1 hPa ≈ 8.4 米，
 * 合计 **85 米**的系统偏差（App 显示 -20 米，真值约 65 米；手机自带指南针做了
 * 气象修正所以「看起来准」）。拿到一次卫星海拔后 [BarometerAltitude] 会自动校准、
 * 就不再依赖本类；本类解决的是「还没校准过（或校准过期）」时的精度。
 *
 * ## 数据源与约束
 *
 * Open-Meteo 免费接口（无 Key、国内可达，2026-10-26 实测），返回
 * `{"current":{"pressure_msl":1023.4}}`。约束：
 * - **成功后 6 小时内不重复请求**（QNH 半天量级才变 1~2 hPa，取数点由定位回调喂，
 *   节流判断必须在调用线程上同步完成，不起新线程）；
 * - 网络失败**静默**（外业山区常态），退回标准大气；
 * - 结果持久化：进程重启后仍可先用上次的 QNH（带时间戳，超 24h 作废）。
 *
 * 单线程串行拉取：同一时刻至多一个请求在飞，重复 refresh 直接并入节流判断。
 */
object SeaLevelPressure {

    private const val TAG = "XC_Altitude"
    private const val PREFS = "barometer_altitude"

    /** 成功取数后的静默期：QNH 半天量级才变 1~2 hPa，无需更频繁。 */
    private const val REFRESH_INTERVAL_MS = 6 * 60 * 60 * 1000L

    /** 持久化值的有效期：超过后宁可退回标准大气，也不用昨天的气压。 */
    private const val PERSISTED_TTL_MS = 24 * 60 * 60 * 1000L

    /** 合理区间之外的返回值丢弃（接口异常时不至于把海拔拽到几千米的荒谬值）。 */
    private const val MIN_PLAUSIBLE_HPA = 950.0
    private const val MAX_PLAUSIBLE_HPA = 1050.0

    private val lock = Any()
    private var hpa: Double? = null
    private var fetchedAtMs: Long = 0L
    private var prefs: android.content.SharedPreferences? = null
    private var inFlight = false

    /**
     * 应用启动时调用：打开持久化存储并读回上次的 QNH。
     * 重复调用安全。
     */
    fun start(context: Context) {
        synchronized(lock) {
            if (prefs != null) return
            prefs = context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val saved = prefs?.getFloat("sea_level_hpa", Float.NaN) ?: Float.NaN
            val at = prefs?.getLong("sea_level_fetched_at", 0L) ?: 0L
            if (!saved.isNaN() && at > 0 &&
                System.currentTimeMillis() - at < PERSISTED_TTL_MS &&
                saved.toDouble() in MIN_PLAUSIBLE_HPA..MAX_PLAUSIBLE_HPA
            ) {
                hpa = saved.toDouble()
                fetchedAtMs = at
            }
        }
    }

    /** 当前可用 QNH；null = 没取到过（或已过期），调用方退回标准大气。 */
    val currentHpa: Double?
        get() = synchronized(lock) { hpa }

    /**
     * 用一次定位坐标异步刷新 QNH。调用频率不限（定位回调 2s 一次也无妨）：
     * 静默期内直接返回，不建线程、不建连接。
     */
    fun refreshAsync(latitude: Double, longitude: Double) {
        val shouldFetch = synchronized(lock) {
            if (inFlight) return
            System.currentTimeMillis() - fetchedAtMs >= REFRESH_INTERVAL_MS
        }
        if (!shouldFetch) return
        synchronized(lock) { inFlight = true }
        Thread({
            try {
                val fetched = fetch(latitude, longitude)
                synchronized(lock) {
                    if (fetched != null) {
                        hpa = fetched
                        fetchedAtMs = System.currentTimeMillis()
                        prefs?.edit()
                            ?.putFloat("sea_level_hpa", fetched.toFloat())
                            ?.putLong("sea_level_fetched_at", fetchedAtMs)
                            ?.apply()
                    }
                }
                Log.d(TAG, "QNH fetch ${fetched ?: "failed"}")
            } finally {
                synchronized(lock) { inFlight = false }
            }
        }, "sea-level-pressure").apply { isDaemon = true }.start()
    }

    private fun fetch(latitude: Double, longitude: Double): Double? {
        val url = URL(
            "https://api.open-meteo.com/v1/forecast" +
                "?latitude=$latitude&longitude=$longitude&current=pressure_msl"
        )
        var connection: HttpURLConnection? = null
        return try {
            connection = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                requestMethod = "GET"
            }
            if (connection.responseCode != 200) return null
            val body = connection.inputStream.use(::readAll)
            val value = JSONObject(body)
                .optJSONObject("current")
                ?.optDouble("pressure_msl")
                ?.takeIf { !it.isNaN() && it in MIN_PLAUSIBLE_HPA..MAX_PLAUSIBLE_HPA }
            value
        } catch (e: Exception) {
            Log.d(TAG, "QNH fetch error: ${e.message}")
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun readAll(input: InputStream): String =
        input.bufferedReader().use { it.readText() }
}
