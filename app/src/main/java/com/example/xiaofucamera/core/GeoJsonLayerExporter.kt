package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/**
 * 图层导出 GeoJSON（块1，R1 拍板 CF-3 / CF-4 / 待拍-4；块3 L1 复用同一类，不写两份）。
 *
 * 契约：
 * - 根 `FeatureCollection`；顶层 `properties` 必带
 *   `elevation_source_type = "ground"`、`vertical_datum = "relative-annotation"`、
 *   `source = "relative-annotation"`；
 * - `features` 非空（空层拒绝导出——`GeoJson3D.parse` 要求非空，导出必须能被同 App 回读）；
 * - geometry：`Point` / `LineString` / `Polygon`（**单环、闭合**；L1 单环无洞）；
 *   坐标顺序 `[lon, lat]`（可带 z），与 `GeoJson3D` 样例一致；
 * - 要素 `properties` = `extendedData` + `name` + `id`；
 * - 范围 = 目标层全部要素（原 + 新增）。
 */
object GeoJsonLayerExporter {

    const val ELEVATION_SOURCE_TYPE = "ground"
    const val VERTICAL_DATUM = "relative-annotation"
    const val SOURCE = "relative-annotation"

    /** 导出被拒绝（空层 / 非 GEOJSON 层 / 几何不合法），消息可直接给现场看。 */
    class ExportException(message: String) : IllegalArgumentException(message)

    private val json = Json { prettyPrint = true }

    /** 导出目标层为 GeoJSON 文本；拒绝时抛 [ExportException]。 */
    fun export(layer: MapLayer): String {
        if (layer.type != LayerType.GEOJSON) {
            throw ExportException("只支持导出 GeoJSON 图层（当前类型：${layer.type}）")
        }
        if (layer.features.isEmpty()) {
            throw ExportException("图层「${layer.name}」没有要素，空层不能导出")
        }
        val root = buildJsonObject {
            put("type", "FeatureCollection")
            put("properties", buildJsonObject {
                put("elevation_source_type", ELEVATION_SOURCE_TYPE)
                put("vertical_datum", VERTICAL_DATUM)
                put("source", SOURCE)
            })
            put("features", buildJsonArray {
                layer.features.forEach { add(featureJson(it)) }
            })
        }
        return json.encodeToString(JsonObject.serializer(), root)
    }

    private fun featureJson(f: MapFeature): JsonObject = buildJsonObject {
        put("type", "Feature")
        put("properties", buildJsonObject {
            f.extendedData.forEach { (k, v) ->
                if (k != "name" && k != "id") put(k, v)
            }
            put("name", f.name)
            put("id", f.id)
        })
        put("geometry", geometryJson(f))
    }

    private fun geometryJson(f: MapFeature): JsonObject {
        val coords = f.coordinates
        return when (f.type) {
            FeatureType.POINT -> {
                if (coords.isEmpty()) throw ExportException("要素「${f.name}」是点但没有坐标")
                buildJsonObject {
                    put("type", "Point")
                    put("coordinates", position(coords.first()))
                }
            }

            FeatureType.LINE -> {
                if (coords.size < 2) {
                    throw ExportException("要素「${f.name}」是线但顶点不足 2 个")
                }
                buildJsonObject {
                    put("type", "LineString")
                    put("coordinates", buildJsonArray { coords.forEach { add(position(it)) } })
                }
            }

            FeatureType.POLYGON -> {
                val ring = closeRing(coords)
                if (ring.size < 4) {
                    throw ExportException("要素「${f.name}」是面但顶点不足 3 个")
                }
                buildJsonObject {
                    put("type", "Polygon")
                    put("coordinates", buildJsonArray {
                        add(buildJsonArray { ring.forEach { add(position(it)) } })
                    })
                }
            }
        }
    }

    /** `[lon, lat]` 或 `[lon, lat, z]`（与 `GeoJson3D.readPosition` 同一顺序）。 */
    private fun position(c: GeoCoordinate): JsonArray = buildJsonArray {
        add(JsonPrimitive(c.longitude))
        add(JsonPrimitive(c.latitude))
        c.altitude?.let { add(JsonPrimitive(it)) }
    }

    /** 面环闭合：首尾不同则补首点（`GeoJson3D` 回读要求单环闭合）。 */
    private fun closeRing(coords: List<GeoCoordinate>): List<GeoCoordinate> {
        if (coords.size >= 2) {
            val first = coords.first()
            val last = coords.last()
            if (first.latitude != last.latitude || first.longitude != last.longitude) {
                return coords + first
            }
        }
        return coords
    }
}
