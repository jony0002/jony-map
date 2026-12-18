package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureStyle
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.Spot
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive

/**
 * Spot → MapFeature 转换（图斑叠加渲染用，契约 docs/spotpack_contract_v1.md）。
 *
 * - extendedData 装全量属性镜像（字符串化）+ spotId / rawSpotId，供属性查看与后续回传；
 * - 样式与普通导入图层可区分：琥珀色描边 + 半透明填充；
 * - 无可渲染几何（geometry 缺省或类型不支持）返回 null，调用方跳过该图斑的渲染
 *   （图斑仍进选择器列表，见 SpotRepository）。
 */
object SpotFeatureMapper {

    /** 图斑描边色（琥珀），与普通导入图层的默认蓝绿（-43230）区分。 */
    val SPOT_STROKE_COLOR: Int = 0xFFFFA000.toInt()

    /** 图斑填充色（同色 ~18% 透明度）。 */
    val SPOT_FILL_COLOR: Int = 0x2EFFFFA0.toInt()

    fun toMapFeature(spot: Spot): MapFeature? {
        // r56b：先取 Spot.ring（KML 派生包直接引用图层坐标，无 GeoJSON 树）
        val ring = SpotGeometryResolver.outerRing(spot) ?: return null
        if (ring.isEmpty()) return null
        val type = when (spot.geometry?.type) {
            "Point" -> FeatureType.POINT
            "LineString" -> FeatureType.LINE
            else -> FeatureType.POLYGON
        }
        val data = buildMap {
            put("spotId", spot.spotId)
            spot.rawSpotId?.let { put("rawSpotId", it) }
            spot.properties.forEach { (key, value) -> put(key, value.stringifyForOverlay()) }
        }
        return MapFeature(
            name = spot.spotId,
            description = spot.rawSpotId,
            type = type,
            coordinates = ring,
            style = FeatureStyle(
                strokeColor = SPOT_STROKE_COLOR,
                strokeWidth = 4f,
                fillColor = SPOT_FILL_COLOR
            ),
            extendedData = data
        )
    }

    /** 属性值字符串化：标量直出内容；null → 空串；嵌套结构 → JSON 文本。 */
    private fun JsonElement.stringifyForOverlay(): String = when (this) {
        is JsonNull -> ""
        is JsonPrimitive -> content
        else -> toString()
    }
}

/** 环是否可渲染（≥ [MIN_RING_VERTICES] 个顶点）。 */
fun List<GeoCoordinate>.isRenderableRing(): Boolean =
    size >= com.example.xiaofucamera.core.geo.GeoConstants.MIN_RING_VERTICES
