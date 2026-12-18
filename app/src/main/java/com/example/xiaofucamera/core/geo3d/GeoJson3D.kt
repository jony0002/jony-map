package com.example.xiaofucamera.core.geo3d

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.MapFeature
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

/**
 * 高程来源类型（`elevation_source_type`）。
 *
 * 三类分发是**高程管线的唯一约定**（D2.5 第二包前提 4）：
 * - [GROUND] 地面类 → 贴 DEM/DTM（本包不引入 DSM），App 侧按地面平面处理；
 * - [DESIGN] 设计类 → 图纸纵断 / BIM 自带 z（**桥梁走这条**），必须带顶点 z；
 * - [SURVEY] 实测类 → RTK 特征点插值，必须带顶点 z。
 */
enum class ElevationSourceType(val jsonValue: String, val label: String) {
    GROUND("ground", "地面"),
    DESIGN("design", "设计"),
    SURVEY("survey", "实测");

    /** 是否要求每个顶点都带 z。 */
    val requiresVertexZ: Boolean get() = this != GROUND

    companion object {
        fun from(raw: String?): ElevationSourceType? =
            raw?.trim()?.lowercase(Locale.ROOT)?.let { v ->
                values().firstOrNull { it.jsonValue == v }
            }
    }
}

/**
 * 3D GeoJSON 解析（D2.5 第二包任务 4）。
 *
 * ## 格式约定（对外契约）
 *
 * ```json
 * {
 *   "type": "FeatureCollection",
 *   "properties": {                       // 可省略，逐要素覆盖
 *     "elevation_source_type": "design",
 *     "vertical_datum": "bridge_deck_2026"
 *   },
 *   "features": [
 *     { "type": "Feature",
 *       "properties": { "name": "桥面中心线", "elevation_source_type": "design" },
 *       "geometry": { "type": "LineString",
 *                     "coordinates": [[116.397, 39.908, 0.0], [116.398, 39.908, 1.2]] } }
 *   ]
 * }
 * ```
 *
 * 规则：
 * 1. `elevation_source_type` 必填（顶层或逐要素），取值 `ground/design/survey`；
 * 2. `vertical_datum` 必填且非空——它记录"z 相对什么"，缺了 z 就没有意义；
 * 3. `design`/`survey` 的**每个顶点**必须带 z，缺一个就整份拒收（不做"部分补 0"：
 *    那会把桥面悄悄按地面画，比导入失败更难排查）；
 * 4. `ground` 的 z 可选；全无 z 时 `hasVertexZ = false`，AR 走原地面平面逻辑。
 *
 * ## 坐标顺序
 *
 * GeoJSON 是 `[经度, 纬度, 高程]`（与 KML 的 `lon,lat,alt` 同序），**不是** `lat,lon`。
 *
 * ## MultiPolygon
 *
 * 只取**第一个多边形的外环**（与既有 AR 只画一条环的口径一致），并在
 * [Layer.warnings] 里记一条——静默丢掉其余部分会让"导入成功但只画了一半"无法解释。
 */
object GeoJson3D {

    /** 高程来源字段名（契约常量，拼错即导入失败而不是静默降级）。 */
    const val PROP_SOURCE_TYPE: String = "elevation_source_type"

    /** 高程基准字段名。 */
    const val PROP_VERTICAL_DATUM: String = "vertical_datum"

    /**
     * 解析结果。
     *
     * @property hasVertexZ 是否存在带 z 的顶点（决定 AR 是否走顶点高程路径）
     * @property warnings 非致命提示（MultiPolygon 只取首环等）
     */
    data class Layer(
        val name: String,
        val sourceType: ElevationSourceType,
        val verticalDatum: String,
        val hasVertexZ: Boolean,
        val features: List<MapFeature>,
        val warnings: List<String> = emptyList()
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /**
     * 解析 3D GeoJSON。
     *
     * @throws IllegalArgumentException 结构/字段不合法（消息可直接给现场看）
     */
    fun parse(text: String, layerName: String): Layer {
        val root = runCatching { json.parseToJsonElement(text) }
            .getOrElse { throw IllegalArgumentException("不是合法 JSON：${it.message}") }
        val obj = root as? JsonObject
            ?: throw IllegalArgumentException("根节点不是对象")
        val type = obj["type"]?.stringOrNull()
        require(type == "FeatureCollection") {
            "只支持 FeatureCollection（当前 type=$type）"
        }
        val topProps = obj["properties"] as? JsonObject
        val topSource = ElevationSourceType.from(
            topProps?.get(PROP_SOURCE_TYPE)?.stringOrNull()
        )
        val topDatum = topProps?.get(PROP_VERTICAL_DATUM)?.stringOrNull()?.trim()

        val featureArray = obj["features"] as? JsonArray
            ?: throw IllegalArgumentException("缺少 features 数组")
        require(featureArray.isNotEmpty()) { "features 为空" }

        val warnings = ArrayList<String>()
        val features = ArrayList<MapFeature>(featureArray.size)
        var anyVertexZ = false
        // 图层级类型取"第一个要素"的（同一图层混类型没有意义，也不拦——逐要素仍各自校验）
        var layerSource: ElevationSourceType? = topSource
        var layerDatum: String? = topDatum

        featureArray.forEachIndexed { index, element ->
            val featureObj = element as? JsonObject
                ?: throw IllegalArgumentException("第 ${index + 1} 个要素不是对象")
            val props = featureObj["properties"] as? JsonObject
            val source = ElevationSourceType.from(
                props?.get(PROP_SOURCE_TYPE)?.stringOrNull()
            ) ?: topSource
            ?: throw IllegalArgumentException(
                "第 ${index + 1} 个要素缺少 $PROP_SOURCE_TYPE（可选值 ground/design/survey）"
            )
            val datum = props?.get(PROP_VERTICAL_DATUM)?.stringOrNull()?.trim()
                ?.takeIf { it.isNotEmpty() } ?: topDatum
            if (datum.isNullOrEmpty()) {
                throw IllegalArgumentException(
                    "第 ${index + 1} 个要素缺少 $PROP_VERTICAL_DATUM（z 相对什么必须写明）"
                )
            }
            if (layerSource == null) layerSource = source
            if (layerDatum == null) layerDatum = datum

            val geometry = featureObj["geometry"] as? JsonObject
                ?: throw IllegalArgumentException("第 ${index + 1} 个要素缺少 geometry")
            val geomType = geometry["type"]?.stringOrNull()
                ?: throw IllegalArgumentException("第 ${index + 1} 个要素 geometry 缺少 type")
            val coords = geometry["coordinates"] as? JsonArray
                ?: throw IllegalArgumentException("第 ${index + 1} 个要素 geometry 缺少 coordinates")

            val parsed = when (geomType) {
                "Point" -> ParsedGeometry(
                    FeatureType.POINT,
                    listOf(readPosition(coords, index, source))
                )

                "LineString" -> ParsedGeometry(
                    FeatureType.LINE,
                    coords.map { readPosition(it as? JsonArray
                        ?: throw IllegalArgumentException("第 ${index + 1} 个要素坐标不是数组"), index, source) }
                )

                "Polygon" -> ParsedGeometry(
                    FeatureType.POLYGON,
                    readRing(coords, index, source)
                )

                "MultiPolygon" -> {
                    val first = coords.firstOrNull() as? JsonArray
                        ?: throw IllegalArgumentException("第 ${index + 1} 个要素 MultiPolygon 为空")
                    warnings += "第 ${index + 1} 个要素是 MultiPolygon，只取第一个多边形的外环"
                    ParsedGeometry(FeatureType.POLYGON, readRing(first, index, source))
                }

                else -> throw IllegalArgumentException(
                    "第 ${index + 1} 个要素几何类型 $geomType 不支持" +
                        "（支持 Point/LineString/Polygon/MultiPolygon）"
                )
            }
            if (parsed.coordinates.isEmpty()) {
                throw IllegalArgumentException("第 ${index + 1} 个要素没有有效坐标")
            }
            if (parsed.coordinates.any { it.altitude != null }) anyVertexZ = true
            if (source.requiresVertexZ && parsed.coordinates.any { it.altitude == null }) {
                throw IllegalArgumentException(
                    "第 ${index + 1} 个要素是 ${source.label}类（${source.jsonValue}），" +
                        "每个顶点都必须带高程 z"
                )
            }

            val name = props?.get("name")?.stringOrNull()?.takeIf { it.isNotBlank() }
                ?: "要素 ${index + 1}"
            features += MapFeature(
                id = props?.get("id")?.stringOrNull()?.takeIf { it.isNotBlank() }
                    ?: "gj-${index + 1}",
                name = name,
                type = parsed.type,
                coordinates = parsed.coordinates,
                extendedData = props?.toExtendedData().orEmpty() + mapOf(
                    PROP_SOURCE_TYPE to source.jsonValue,
                    PROP_VERTICAL_DATUM to datum
                )
            )
        }

        return Layer(
            name = layerName,
            sourceType = layerSource ?: ElevationSourceType.GROUND,
            verticalDatum = layerDatum.orEmpty(),
            hasVertexZ = anyVertexZ,
            features = features,
            warnings = warnings
        )
    }

    private class ParsedGeometry(val type: FeatureType, val coordinates: List<GeoCoordinate>)

    /** `[lon, lat]` 或 `[lon, lat, z]`。 */
    private fun readPosition(
        arr: JsonArray,
        featureIndex: Int,
        source: ElevationSourceType
    ): GeoCoordinate {
        if (arr.size < 2) {
            throw IllegalArgumentException("第 ${featureIndex + 1} 个要素坐标不足 2 个数")
        }
        val lon = arr[0].numberOrNull()
        val lat = arr[1].numberOrNull()
        if (lon == null || lat == null) {
            throw IllegalArgumentException("第 ${featureIndex + 1} 个要素坐标不是数值")
        }
        val z = if (arr.size >= 3) arr[2].numberOrNull() else null
        if (arr.size >= 3 && z == null) {
            throw IllegalArgumentException(
                "第 ${featureIndex + 1} 个要素第 3 个数不是高程（${source.jsonValue} 类必须给数值 z）"
            )
        }
        return GeoCoordinate(latitude = lat, longitude = lon, altitude = z)
    }

    /** Polygon 的第一维是"环的数组"，外环 = 第一个。 */
    private fun readRing(
        rings: JsonArray,
        featureIndex: Int,
        source: ElevationSourceType
    ): List<GeoCoordinate> {
        val outer = rings.firstOrNull() as? JsonArray
            ?: throw IllegalArgumentException("第 ${featureIndex + 1} 个要素 Polygon 没有外环")
        return outer.map {
            readPosition(
                it as? JsonArray
                    ?: throw IllegalArgumentException("第 ${featureIndex + 1} 个要素环坐标不是数组"),
                featureIndex,
                source
            )
        }
    }

    private fun JsonObject.toExtendedData(): Map<String, String> = entries
        .filter { (_, v) -> v is JsonPrimitive }
        .associate { (k, v) -> k to (v as JsonPrimitive).content }

    private fun JsonElement.stringOrNull(): String? =
        (this as? JsonPrimitive)?.takeIf { it.isString }?.content

    private fun JsonElement.numberOrNull(): Double? =
        (this as? JsonPrimitive)?.takeIf { !it.isString }?.doubleOrNull

    /** 供界面/日志用的图层摘要。 */
    fun summaryOf(layer: Layer): String =
        "${layer.name}：${layer.features.size} 要素 · ${layer.sourceType.label}类" +
            " · 基准=${layer.verticalDatum} · 顶点z=${if (layer.hasVertexZ) "有" else "无"}"
}
