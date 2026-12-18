package com.example.xiaofucamera.domain.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonArray

/**
 * 水印可展示的内容项类型。
 * 还原自 jadx 反编译产物 WatermarkItemType.java（原类带 $cachedSerializer，故标注 @Serializable）。
 */
@Serializable
enum class WatermarkItemType(val displayName: String) {
    CUSTOM_TEXT("自定义文字"),
    DATE_TIME("日期时间"),
    LOCATION("位置坐标"),
    ADDRESS("地址信息"),
    ALTITUDE("海拔高度"),
    DIRECTION("方向"),
    AZIMUTH("方位角"),
    PITCH("俯仰角"),
    ROLL("横滚角"),
    DEVICE_INFO("设备信息")
}

/**
 * `itemOrder` 的宽松反序列化：逐个元素解码，遇到已从枚举里删除的值就跳过，
 * 而不是让整份 [WatermarkSettings] 解析失败。
 *
 * 为什么需要它（实测结论，不要「优化」掉）：
 * [kotlinx.serialization.json.Json] 的 `coerceInputValues` **只对「有默认值的属性」生效**，
 * 集合元素没有默认值这个概念。构造 `{"itemOrder":["A","DELETED_VALUE","C"]}` 实测，
 * 无论 `List<WatermarkItemType>` 还是 `List<WatermarkItemType?>`，
 * `coerceInputValues = true` 都照样抛 `SerializationException`。
 *
 * 而 WatermarkSettings 还有 29 个字段：一个失效的枚举值不该让整块水印设置回退默认值
 * （那会让用户的字体、颜色、位置全部丢失，且无任何提示）。
 */
object LenientWatermarkItemTypes : KSerializer<List<WatermarkItemType>> {

    private val delegate = ListSerializer(WatermarkItemType.serializer())

    override val descriptor: SerialDescriptor = delegate.descriptor

    override fun deserialize(decoder: Decoder): List<WatermarkItemType> {
        // 本项目的设置只经 Json 读写，必为 JsonDecoder；强转失败说明用法变了，应当立刻暴露。
        val jsonDecoder = decoder as JsonDecoder
        val elements = jsonDecoder.decodeJsonElement().jsonArray
        val kept = elements.mapNotNull { element ->
            runCatching {
                jsonDecoder.json.decodeFromJsonElement(WatermarkItemType.serializer(), element)
            }.getOrNull()
        }
        // 全部取值都失效，说明枚举被彻底重构过。此时若返回空列表，水印会一行都不渲染，
        // 比回退默认值更像「坏了」，所以回落到枚举声明顺序（与默认 itemOrder 一致）。
        return if (kept.isEmpty() && elements.isNotEmpty()) {
            WatermarkItemType.entries.toList()
        } else {
            kept
        }
    }

    override fun serialize(encoder: Encoder, value: List<WatermarkItemType>) {
        delegate.serialize(encoder, value)
    }
}
