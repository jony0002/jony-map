package com.example.xiaofucamera.domain.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.descriptors.buildClassSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonEncoder
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.doubleOrNull

/**
 * [GeoCoordinate] 的 JSON 表示：**数组式** `[纬度, 经度]` / `[纬度, 经度, 海拔]`。
 *
 * ## 为什么要自己写（r55d，真机 OOM 的直接原因）
 *
 * 自动生成的序列化器会给每个坐标写一个**三行对象**：
 * ```
 * {
 *   "latitude": 29.123456789012345,
 *   "longitude": 110.123456789012345,
 *   "altitude": 0.0
 * },
 * ```
 * 连同缩进约 130 字符。现场那份 `cun.kmz` 是 190 个图斑、**356,370 个顶点**，
 * 于是 `map_layers.json` 要拼出约 5000 万字符的字符串；`JsonToStringWriter` 的
 * 字符缓冲按 2 倍扩容，`Arrays.copyOf` 一次要 232,496,016 字节 → 402MB 堆上直接 OOM
 * （堆栈见 r55d 报告，4 次全在 `MapLayerRepositoryImpl.saveLayers`）。
 *
 * 数组式一个坐标约 40 字符（数组换行时约 60），同一份数据降到原来的 1/2~1/3，
 * 且**不丢精度、不改语义**：数字仍由 `Double.toString` 输出最短可回读表示。
 *
 * ## 兼容
 *
 * 反序列化**同时接受**数组式（新）与对象式（旧 `map_layers.json` 里的写法），
 * 所以升级后老配置照常读得回来，不需要迁移脚本、也不需要版本号。
 */
object GeoCoordinateSerializer : KSerializer<GeoCoordinate> {

    override val descriptor: SerialDescriptor = buildClassSerialDescriptor("GeoCoordinate")

    override fun serialize(encoder: Encoder, value: GeoCoordinate) {
        val json = encoder as? JsonEncoder
            ?: throw SerializationException("GeoCoordinate 目前只支持 JSON 序列化")
        val arr = buildJsonArray {
            add(JsonPrimitive(value.latitude))
            add(JsonPrimitive(value.longitude))
            // 海拔为空时**只写两个元素**：绝大多数矢量坐标没有高程，写 null 白占位
            value.altitude?.let { add(JsonPrimitive(it)) }
        }
        json.encodeJsonElement(arr)
    }

    override fun deserialize(decoder: Decoder): GeoCoordinate {
        val json = decoder as? JsonDecoder
            ?: throw SerializationException("GeoCoordinate 目前只支持 JSON 反序列化")
        return when (val element = json.decodeJsonElement()) {
            is JsonArray -> fromArray(element)
            is JsonObject -> fromLegacyObject(element)
            else -> throw SerializationException("GeoCoordinate 期望数组或对象，实际是 $element")
        }
    }

    private fun fromArray(array: JsonArray): GeoCoordinate {
        if (array.size < 2) {
            throw SerializationException("GeoCoordinate 数组至少要有纬度与经度：$array")
        }
        // 用 as? 而不是 jsonPrimitive：数组里出现 null 时后者会抛 IllegalArgumentException
        val lat = (array.getOrNull(0) as? JsonPrimitive)?.doubleOrNull
        val lon = (array.getOrNull(1) as? JsonPrimitive)?.doubleOrNull
        if (lat == null || lon == null) {
            throw SerializationException("GeoCoordinate 数组前两位必须是数字：$array")
        }
        val alt = (array.getOrNull(2) as? JsonPrimitive)?.doubleOrNull
        return GeoCoordinate(latitude = lat, longitude = lon, altitude = alt)
    }

    /**
     * 旧写法。缺键按 0 处理而不是抛异常：老配置读到一半崩掉，整个图层列表都会
     * 退回空列表（`loadLayers` 的兜底），代价远大于"一个坐标落在 0,0"。
     */
    private fun fromLegacyObject(obj: JsonObject): GeoCoordinate = GeoCoordinate(
        latitude = (obj["latitude"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
        longitude = (obj["longitude"] as? JsonPrimitive)?.doubleOrNull ?: 0.0,
        altitude = (obj["altitude"] as? JsonPrimitive)?.doubleOrNull,
    )
}
