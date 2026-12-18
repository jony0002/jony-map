package com.example.xiaofucamera.data.repository

import android.util.LruCache
import com.example.xiaofucamera.domain.model.AppSettings
import com.example.xiaofucamera.domain.model.GeocodeProvider
import com.example.xiaofucamera.domain.repository.GeocodingRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 逆地理编码实现：高德 / 天地图 双通道。
 *
 * 策略：
 * - [GeocodeProvider.AUTO] 时先高德、再天地图，任一成功即返回；
 * - 只填了其中一个 Key 时自动退化到已配置的那个（AUTO 语义）；
 * - 结果按 4 位小数（约 11m）做 LRU 缓存，10 分钟内不重复请求，
 *   避免水印预览随定位刷新而反复打接口（高德免费额度有 QPS 限制）；
 * - 任何异常（无网、超时、Key 无效、配额超限）都吞掉返回 null，
 *   地址只是水印的可选项，绝不能影响拍照主流程。
 */
@Singleton
class GeocodingRepositoryImpl @Inject constructor() : GeocodingRepository {

    private companion object {
        const val CACHE_TTL_MS = 10 * 60 * 1000L
        const val CONNECT_TIMEOUT_MS = 3000
        const val READ_TIMEOUT_MS = 3000
        const val AMAP_URL = "https://restapi.amap.com/v3/geocode/regeo"
        const val TIANDITU_URL = "https://api.tianditu.gov.cn/geocoder"
    }

    private data class CacheEntry(val address: String, val at: Long)

    private val cache = LruCache<String, CacheEntry>(64)

    override suspend fun reverseGeocode(
        latitude: Double,
        longitude: Double,
        settings: AppSettings
    ): String? = withContext(Dispatchers.IO) {
        if (latitude == 0.0 && longitude == 0.0) return@withContext null

        val key = String.format(Locale.US, "%.4f,%.4f", latitude, longitude)
        cache.get(key)?.let { entry ->
            if (System.currentTimeMillis() - entry.at < CACHE_TTL_MS) return@withContext entry.address
        }

        val providers = providersFor(settings)
        for (provider in providers) {
            val address = runCatching {
                when (provider) {
                    GeocodeProvider.AMAP -> queryAmap(latitude, longitude, settings.amapApiKey)
                    GeocodeProvider.TIANDITU ->
                        queryTianditu(latitude, longitude, settings.tiandituApiKey)
                    GeocodeProvider.AUTO -> null
                }
            }.getOrNull()
            if (!address.isNullOrBlank()) {
                cache.put(key, CacheEntry(address, System.currentTimeMillis()))
                return@withContext address
            }
        }
        null
    }

    /** 按开关与 Key 配置排定实际可用通道顺序。 */
    private fun providersFor(settings: AppSettings): List<GeocodeProvider> {
        val amapReady = settings.amapApiKey.isNotBlank()
        val tiandituReady = settings.tiandituApiKey.isNotBlank()
        return when (settings.geocodeProvider) {
            GeocodeProvider.AMAP -> buildList {
                if (amapReady) add(GeocodeProvider.AMAP)
                // 高德 Key 填了但类型不对（JSAPI/瓦片 Key 会报 10009/10001）时退回天地图：
                // 否则「选了高德 + Key 无效」会让地址水印整行消失，用户根本联想不到 Key 类型。
                if (tiandituReady) add(GeocodeProvider.TIANDITU)
            }
            GeocodeProvider.TIANDITU ->
                if (tiandituReady) listOf(GeocodeProvider.TIANDITU) else emptyList()
            GeocodeProvider.AUTO -> buildList {
                if (amapReady) add(GeocodeProvider.AMAP)
                if (tiandituReady) add(GeocodeProvider.TIANDITU)
            }
        }
    }

    /** 高德：location=经度,纬度（注意顺序，与常见写法相反）。 */
    private fun queryAmap(latitude: Double, longitude: Double, apiKey: String): String? {
        if (apiKey.isBlank()) return null
        val location = String.format(Locale.US, "%.6f,%.6f", longitude, latitude)
        val url = "$AMAP_URL?key=${enc(apiKey)}&location=$location&extensions=base&radius=1000"
        val json = JSONObject(httpGet(url))
        if (json.optString("status") != "1") return null
        val regeocode = json.optJSONObject("regeocode") ?: return null
        val formatted = regeocode.opt("formatted_address")
        val direct = when (formatted) {
            is String -> formatted
            is JSONArray -> ""
            else -> ""
        }
        if (direct.isNotBlank()) return direct.trim()
        // 偏远地区会返回空数组，此时用 addressComponent 拼一个
        val component = regeocode.optJSONObject("addressComponent") ?: return null
        val parts = listOf(
            component.optString("province"),
            component.optString("city"),
            component.optString("district"),
            component.optString("township"),
            component.optString("street")
        ).filter { it.isNotBlank() && it != "[]" }
        return parts.joinToString("").ifBlank { null }
    }

    /** 天地图：postStr 为 JSON 字符串，需 URL 编码后作为查询参数。 */
    private fun queryTianditu(latitude: Double, longitude: Double, apiKey: String): String? {
        if (apiKey.isBlank()) return null
        val postStr = String.format(
            Locale.US,
            "{\"lon\":%.6f,\"lat\":%.6f,\"ver\":1}",
            longitude,
            latitude
        )
        val url = "$TIANDITU_URL?postStr=${enc(postStr)}&type=geocode&tk=${enc(apiKey)}"
        val json = JSONObject(httpGet(url))
        val result = json.optJSONObject("result") ?: return null
        return result.optString("formatted_address").takeIf { it.isNotBlank() }?.trim()
    }

    private fun httpGet(url: String): String {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            setRequestProperty("Accept", "application/json")
        }
        return try {
            if (connection.responseCode !in 200..299) return ""
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun enc(value: String): String = URLEncoder.encode(value, "UTF-8")
}
