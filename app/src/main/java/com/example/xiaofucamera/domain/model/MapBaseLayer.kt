package com.example.xiaofucamera.domain.model

/**
 * 地图底图来源（v0.2.3 第 2 件：移除谷歌源——大陆网络不可达，保留只会误导）。
 *
 * 枚举顺序即影像组显示顺序。持久化数据若残留 GOOGLE_IMAGERY（旧版本选过），
 * [fromString] 回退天地图影像，不会崩。
 */
enum class MapBaseLayer(val displayName: String) {
    TIANDITU_IMAGERY("天地图影像"),
    ARCGIS_WAYBACK("ArcGIS Wayback影像");

    companion object {
        /**
         * 按枚举名反序列化；匹配不到（含已下线的 GOOGLE_IMAGERY）时回退天地图影像。
         * 原产物（tk 为空的年代）回退 ArcGIS，但 ArcGIS 走境外服务器很慢，
         * 现在 tk 已内置，脏值回退天地图才是可用状态。
         */
        fun fromString(value: String): MapBaseLayer =
            entries.firstOrNull { it.name == value } ?: TIANDITU_IMAGERY
    }
}
