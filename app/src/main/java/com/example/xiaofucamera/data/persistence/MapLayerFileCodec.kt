package com.example.xiaofucamera.data.persistence

import com.example.xiaofucamera.core.MapLayerColumnizer
import com.example.xiaofucamera.domain.model.ColumnarRow
import com.example.xiaofucamera.domain.model.ColumnarTable
import com.example.xiaofucamera.domain.model.FeatureStyle
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LabelSpec
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.SymbolSet
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.io.BufferedInputStream
import java.io.InputStream
import java.io.OutputStream

/**
 * `map_layers.json` 的读写编解码（r56b）。
 *
 * ============================================================================
 * ## 磁盘格式 v2（当前写入格式）
 * ============================================================================
 *
 * ```jsonc
 * {
 *   "version": 2,
 *   "layers": [{
 *     "id": "…", "name": "…", "type": "KML",
 *     "filePath": null,          // 可省略（默认 null）
 *     "isVisible": true,         // 可省略（默认 true）
 *     "color": -43230,           // 可省略（默认 -43230）
 *     "idField": "YBH",          // 可省略（默认 null = 未设字段）
 *     "label": { … },            // LabelSpec，可省略
 *     "symbol": { … },           // SymbolSet，可省略
 *     "fields": ["YBH", "DLMC", "BZ1"],   // 列名，整层只出现一次
 *     "pool":   ["A0001", "乔木林地", "…"],// 全层共享字符串池
 *     "columns": [[0,1,2], [5,5,9]],       // 每字段一条下标数组
 *     "features": [{
 *       "id": "…", "name": "…", "description": null, "type": "POLYGON",
 *       "stride": 2,                          // 2 = 只有经纬度；3 = 带海拔
 *       "coords": [29.1,114.2, 29.2,114.3],   // **扁平**数组，长度 = 顶点数 × stride
 *       "style": { … }                        // FeatureStyle，可省略
 *     }]
 *   }]
 * }
 * ```
 *
 * 字段含义与不变式：
 * - `fields[i]` 对应 `columns[i]`，两表等长；`columns[i][row]` 是 `pool` 下标；
 * - **`-1` 表示该行缺这个字段**（KML 里要素之间字段不一致是常态，不能补空串——
 *   空串是"有值且为空"，`KmlSpotIdResolver` 的"非空计数"依赖这个区别）；
 * - `fields` 为空数组时 `pool` / `columns` 一起为空（纯几何图层）；
 * - `coords` 顺序是 **纬度在前**（与 `GeoCoordinate(latitude, longitude)` 一致），
 *   `stride=3` 时第三位是海拔；同一环里海拔"有的有、有的没有"时，缺的写 `0.0`
 *   （KML 矢量坐标实际全是 0.0，故不做位图区分）；
 * - 默认值字段（`filePath` / `isVisible` / `color` / `description` / `style` …）在等于
 *   默认值时**不写盘**，读取端用 `@Serializable` 的默认值还原，语义逐位相同。
 *
 * ============================================================================
 * ## v1 判别与兼容（读取永不删）
 * ============================================================================
 *
 * - **判别看首字符**：`[` = v1（裸数组 `[MapLayer, …]`，r55d 及以前写的）；`{` = v2
 *   （带 `version` 的对象）。不看文件名、不看长度，所以两种文件可以同名共存。
 * - **v1 只读**：v1 文件**不主动改写**。用户不动那个图层，它就一直是 v1；
 *   下一次保存时整份文件才按 [MapLayerWriteFormat] 写成 v2（一次性升版）。
 * - **v2 读取**：`version` 不是 2 时抛 [SerializationException]，由仓储兜底成空列表
 *   并打日志（宁可这次不显示图层，也不要拿错格式去解析半份数据）。
 * - **旧版 App 读到 v2** 会得到 `List<MapLayer>` 反序列化失败 → 空列表（不是崩溃）。
 *   这是单向升版的已知代价，故 [MapLayerWriteFormat] 保留回退开关。
 *
 * ============================================================================
 * ## 回退开关
 * ============================================================================
 *
 * `MapLayerWriteFormat.V1` 让写入回到 r55d 的裸数组 + 内联 `extendedData`，
 * 用于「v2 在现场出问题时一键退回」。读取侧**两种都认**，所以来回切换不会丢数据
 * （切到 V1 保存一次，文件就变回 v1；再切回 V2 保存一次，又升上来）。
 *
 * ============================================================================
 * ## 为什么用 DTO 而不是直接给 MapLayer 写自定义序列化器
 * ============================================================================
 *
 * 列存是**层级**结构（`pool` / `columns` 挂在图层上），而 `MapFeature.extendedData`
 * 是要素级字段——要素自己的序列化器看不到同层其它要素，没法共用池。所以 v2 用一个
 * 层级的 DTO 承接，转换是 O(要素数) 的一次遍历。
 *
 * 坐标用 `DoubleArray` 而不是 `[[lat,lon],…]`：`DoubleArray` 的序列化器是
 * **逐元素流式**写（`encodeDouble`），不产生任何中间 `JsonArray` / `JsonPrimitive`。
 * 这正是 r55d 遗留的那个坑——旧写法为 240 万个坐标各造 3~5 个对象，
 * 在 402MB 堆上是压垮骆驼的最后一根稻草。
 */
object MapLayerFileCodec {

    /** 写入格式。默认 [V2]；[V1] 是现场回退开关。 */
    enum class WriteFormat { V1, V2 }

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = false
    }

    // ---- 写 ----

    /**
     * 把图层列表写到 [out]。**不负责关流、不负责原子 rename**（那是仓储的事），
     * 只保证：写出来的字节要么是完整的 v1 数组，要么是完整的 v2 对象。
     */
    @OptIn(ExperimentalSerializationApi::class)
    fun encode(layers: List<MapLayer>, format: WriteFormat, out: OutputStream) {
        when (format) {
            WriteFormat.V1 -> json.encodeToStream(layers, out)
            WriteFormat.V2 -> {
                // 列式化是幂等的：导入路径已经列式化过就直接复用同一张表，
                // 没走过的那条（老代码 / 测试直接构造）在这里补一次。
                val prepared = MapLayerColumnizer.columnizeAll(layers)
                json.encodeToStream(FileV2(version = VERSION_2, layers = prepared.map(::toDto)), out)
            }
        }
    }

    private fun toDto(layer: MapLayer): LayerV2 {
        val table = (layer.features.firstOrNull()?.extendedData as? ColumnarRow)?.table
        return LayerV2(
            id = layer.id,
            name = layer.name,
            type = layer.type,
            filePath = layer.filePath,
            isVisible = layer.isVisible,
            color = layer.color,
            idField = layer.idField,
            label = layer.label,
            symbol = layer.symbol,
            shpMeta = layer.shpMeta,
            fields = table?.fields ?: emptyList(),
            pool = table?.pool ?: emptyList(),
            columns = table?.columns ?: emptyList(),
            features = layer.features.map(::featureDto),
        )
    }

    private fun featureDto(feature: MapFeature): FeatureV2 {
        val coordinates = feature.coordinates
        val hasAltitude = coordinates.any { it.altitude != null }
        val stride = if (hasAltitude) STRIDE_WITH_ALTITUDE else STRIDE_LAT_LON
        val flat = DoubleArray(coordinates.size * stride)
        for (i in coordinates.indices) {
            val coordinate = coordinates[i]
            flat[i * stride] = coordinate.latitude
            flat[i * stride + 1] = coordinate.longitude
            if (hasAltitude) flat[i * stride + 2] = coordinate.altitude ?: 0.0
        }
        return FeatureV2(
            id = feature.id,
            name = feature.name,
            description = feature.description,
            type = feature.type,
            stride = stride,
            coords = flat,
            style = feature.style,
        )
    }

    // ---- 读 ----

    /**
     * 读图层列表。按首字符判 v1/v2，两种格式都认；空文件返回空列表。
     *
     * @throws SerializationException v2 的 `version` 不认识，或 JSON 结构损坏
     */
    @OptIn(ExperimentalSerializationApi::class)
    fun decode(input: InputStream): List<MapLayer> {
        val stream = if (input is BufferedInputStream) input else BufferedInputStream(input, BUFFER_BYTES)
        return when (peekFirstToken(stream)) {
            FIRST_TOKEN_ARRAY -> json.decodeFromStream<List<MapLayer>>(stream)
            FIRST_TOKEN_OBJECT -> {
                val file = json.decodeFromStream<FileV2>(stream)
                if (file.version != VERSION_2) {
                    throw SerializationException(
                        "不支持的 map_layers.json 版本：${file.version}（本版本只认 $VERSION_2）"
                    )
                }
                file.layers.map(::toModel)
            }
            null -> emptyList()
            else -> throw SerializationException("map_layers.json 首字符既不是 [ 也不是 {")
        }
    }

    /**
     * 探第一个非空白字节后**复位**，让后续解析器从头读。
     * 只读不到 1KB，`mark` 给 1KB 足够。
     */
    private fun peekFirstToken(stream: BufferedInputStream): Char? {
        stream.mark(PEEK_LIMIT)
        try {
            while (true) {
                val byte = stream.read()
                if (byte < 0) return null
                val char = byte.toChar()
                if (!char.isWhitespace()) return char
            }
        } finally {
            stream.reset()
        }
    }

    private fun toModel(dto: LayerV2): MapLayer {
        val table = if (dto.fields.isEmpty()) {
            null
        } else {
            ColumnarTable(dto.fields, dto.pool, dto.columns)
        }
        return MapLayer(
            id = dto.id,
            name = dto.name,
            type = dto.type,
            filePath = dto.filePath,
            isVisible = dto.isVisible,
            color = dto.color,
            idField = dto.idField,
            label = dto.label,
            symbol = dto.symbol,
            shpMeta = dto.shpMeta,
            features = dto.features.mapIndexed { index, feature ->
                MapFeature(
                    id = feature.id,
                    name = feature.name,
                    description = feature.description,
                    type = feature.type,
                    coordinates = unflatten(feature.coords, feature.stride),
                    style = feature.style,
                    // 没有属性的图层保持 emptyMap()，不要造一张 0 列的表
                    extendedData = table?.row(index) ?: emptyMap(),
                )
            },
        )
    }

    private fun unflatten(flat: DoubleArray, stride: Int): List<GeoCoordinate> {
        if (stride != STRIDE_LAT_LON && stride != STRIDE_WITH_ALTITUDE) {
            throw SerializationException("未知的坐标 stride：$stride")
        }
        if (flat.size % stride != 0) {
            throw SerializationException("坐标数组长度 ${flat.size} 不是 stride $stride 的整数倍")
        }
        val count = flat.size / stride
        val result = ArrayList<GeoCoordinate>(count)
        for (i in 0 until count) {
            val base = i * stride
            result.add(
                GeoCoordinate(
                    latitude = flat[base],
                    longitude = flat[base + 1],
                    altitude = if (stride == STRIDE_WITH_ALTITUDE) flat[base + 2] else null,
                )
            )
        }
        return result
    }

    // ---- DTO ----

    @Serializable
    private data class FileV2(
        // 刻意**不给默认值**：`encodeDefaults=false` 下带默认值的字段会被省略，
        // 而 `version` 是 v1/v2 判别的唯一依据，必须在盘上显式存在。
        val version: Int,
        val layers: List<LayerV2> = emptyList(),
    )

    @Serializable
    private data class LayerV2(
        val id: String,
        val name: String,
        val type: LayerType,
        val filePath: String? = null,
        val isVisible: Boolean = true,
        val color: Int = DEFAULT_LAYER_COLOR,
        val idField: String? = null,
        val label: LabelSpec? = null,
        val symbol: SymbolSet? = null,
        val shpMeta: com.example.xiaofucamera.domain.model.ShpLayerMeta? = null,
        val fields: List<String> = emptyList(),
        val pool: List<String> = emptyList(),
        val columns: List<IntArray> = emptyList(),
        val features: List<FeatureV2> = emptyList(),
    )

    @Serializable
    private data class FeatureV2(
        val id: String,
        val name: String,
        val description: String? = null,
        val type: FeatureType,
        val stride: Int = STRIDE_LAT_LON,
        val coords: DoubleArray = DoubleArray(0),
        val style: FeatureStyle? = null,
    )

    /** 与 `MapLayer.color` 的默认值同源（改一处必须改两处，故引用常量而非字面量）。 */
    private const val DEFAULT_LAYER_COLOR = -43230

    const val VERSION_2 = 2
    private const val STRIDE_LAT_LON = 2
    private const val STRIDE_WITH_ALTITUDE = 3
    private const val FIRST_TOKEN_ARRAY = '['
    private const val FIRST_TOKEN_OBJECT = '{'
    private const val PEEK_LIMIT = 1024
    private const val BUFFER_BYTES = 64 * 1024
}
