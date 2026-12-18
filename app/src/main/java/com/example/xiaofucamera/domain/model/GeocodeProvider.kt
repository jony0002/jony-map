package com.example.xiaofucamera.domain.model

/**
 * 逆地理编码（经纬度 → 地址）服务来源。
 *
 * - AUTO：按已填 Key 自动选择（高德优先，失败或未配置则天地图）；
 * - AMAP：仅用高德 Web 服务 Key（必须是「Web服务」类型的 Key，JSAPI/瓦片 Key 会报 10009/10001）；
 * - TIANDITU：仅用天地图 Key（与底图共用同一个 tk）。
 */
enum class GeocodeProvider(val displayName: String) {
    AUTO("自动"),
    AMAP("高德"),
    TIANDITU("天地图");

    companion object {
        fun fromString(value: String?): GeocodeProvider =
            entries.firstOrNull { it.name == value } ?: AUTO

        /** 设置页单选列表用的顺序。 */
        val uiEntries: List<GeocodeProvider> get() = entries
    }
}
