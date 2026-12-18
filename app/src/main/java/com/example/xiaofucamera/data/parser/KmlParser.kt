package com.example.xiaofucamera.data.parser

import com.example.xiaofucamera.domain.model.FeatureStyle
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.MapFeature
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.Reader

/**
 * KML 解析（OGC KML 2.x）。
 *
 * 参考国土云“矢量导入”能力自行实现（其底层是 libgdal.so，无法在普通 App 复用）：
 * 提取 Placemark 的 Point / LineString / Polygon（外环）几何与名称、描述、ExtendedData。
 * 注意 KML 坐标顺序是「经度,纬度[,海拔]」，与常见“纬度在前”的习惯相反。
 *
 * ## 属性字段（v0.2.4 批复二·5a：与 SHP 同一套 ID 字段规则）
 *
 * 图斑 ID 字段必须能在导入时选出来，所以解析阶段要**摸清属性来源**：
 * - `<ExtendedData><Data name="X"><value>…</value>` → 进要素 `extendedData`
 * - `<ExtendedData><SchemaData><SimpleData name="X">…</SimpleData>` → 同上
 * - `<Schema><SimpleField name="X" type="string"/>` → 只声明、不一定有值，
 *   收进 [KmlDocument.schemaFields]（某些导出器声明与数据分离，只靠逐要素取值会漏字段）
 * - `<description>` 里的 **HTML 表格**（v0.2.4 r52）：
 *   ArcGIS Pro「图层转 KML/KMZ」实测**完全不写 ExtendedData**，属性只放在
 *   `<description><![CDATA[<html>…<tr><td>FID</td><td>0</td></tr>…]]></description>`。
 *   只认 ExtendedData 的旧实现会把这类文件的属性整份丢掉 —— 真机症状：
 *   要素全叫 `<name>0</name>`、无字段可设、编号全是 0、属性页空白、AR 不认。
 *
 * ## 属性通道优先级（同名时）
 *
 * `Data` > `SchemaData` > `description` 表格。理由：`Data` 是 OGC 规范里
 * 显式声明的"这个名字就是这个值"，表格是给人看的渲染结果（可能被导出器
 * 加了千分位/单位），可信度最低。三通道合并成一张表后再交给上层。
 */
object KmlParser {

    /**
     * 解析完整文档：要素 + 图层级字段声明。
     *
     * @param schemaFields `<Schema><SimpleField name=...>` 声明顺序（去重）
     */
    data class KmlDocument(
        val features: List<MapFeature>,
        val schemaFields: List<String>,
    )

    /** 只要要素时用（保持既有调用点不变）。 */
    fun parse(reader: Reader): List<MapFeature> = parseDocument(reader).features

    fun parseDocument(reader: Reader): KmlDocument {
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        // 标签名一律先过 [localName]：kxml2 默认**不做**命名空间处理，`parser.name` 会把
        // 前缀原样带出来（`kml:Placemark`），于是下面所有 `when` 分支一个都匹配不上 ——
        // 实测带前缀的 KML 解析出 **0 个要素**（不是属性丢失，是整个文件读不出东西）。
        //
        // 这里选择"自己剥前缀"而不是 `setFeature(FEATURE_PROCESS_NAMESPACES, true)`：
        // 两者效果等价（实测都通过），但只留一套机制才能被变异验证钉住 ——
        // 两套并存时，任删一套测试都照样绿，等于两段都无法证明必要。
        // 属性不受影响：KML 的 `name` / `schemaUrl` 都不带前缀，`getAttributeValue(null, …)` 照取。
        parser.setInput(reader)

        val features = mutableListOf<MapFeature>()
        val schemaFields = LinkedHashSet<String>()
        var index = 0

        var inPlacemark = false
        var name: String? = null
        var description: String? = null
        // 两个显式属性通道分开存：同名时 Data 优先（见类注释「属性通道优先级」）。
        // 解析结束前**不能**合并——通道优先级要在合并那一刻才生效，否则后写的覆盖先写的。
        val dataAttrs = linkedMapOf<String, String>()
        val schemaAttrs = linkedMapOf<String, String>()

        // 几何缓冲
        var point: GeoCoordinate? = null
        val lines = mutableListOf<List<GeoCoordinate>>()
        val polygons = mutableListOf<List<GeoCoordinate>>()
        // 当前环是不是洞（innerBoundaryIs）。KML 的 Polygon 可以有多个环：
        // 第一个 outerBoundaryIs + 若干 innerBoundaryIs（洞）。
        var inInnerBoundary = false
        // 本 Placemark 丢弃了几个内环（洞）——用于日志诚实告知"洞没参与判定"。
        var innerRingsDropped = 0
        var coordinateText: StringBuilder? = null
        var coordinateTarget: FeatureType? = null
        var extKey: String? = null
        var extValue: StringBuilder? = null
        // 当前正在读的是哪条属性通道（0=不在扩展属性里，1=<Data>，2=<SimpleData>）。
        // 旧实现只用一个 extKey/extValue 对，无法区分通道，也就无法实现"Data 优先"。
        var extChannel = CHANNEL_NONE

        // ---- 样式（v0.2.4 r52：基础着色）----
        // ArcGIS Pro 把符号写在文末的 `<Style id="LineStyle00">` 里，要素用
        // `<styleUrl>#LineStyle00</styleUrl>` 引用 —— 也就是说**样式后到**，
        // 解析到要素时还拿不到颜色。所以先记引用，等文档读完再统一回填。
        val styles = HashMap<String, StyleParts>()
        var currentStyle: StyleParts? = null
        var currentStyleRef: String? = null
        var placemarkStyleRef: String? = null
        var inlineStyleSeq = 0
        var inStyle = false
        var inLineStyle = false
        var inPolyStyle = false
        var inIconStyle = false
        var styleText: StringBuilder? = null

        // ---- StyleMap（r53）：`<StyleMap><Pair><key>normal</key><styleUrl>#s</styleUrl>` ----
        // Pro/ArcGIS Earth 常用"样式映射"做普通/高亮两套符号，要素引用的是 StyleMap
        // 而不是 Style。只认 Style 的话这类文件的颜色整份丢失（退回默认色）。
        // 这里只跟 `normal` 分支（地图静态渲染就该用 normal；highlight 是鼠标悬停态）。
        val styleMaps = HashMap<String, String>()
        var inStyleMap = false
        var currentStyleMapRef: String? = null
        var inPair = false
        var pairKey: String? = null
        var pairStyleUrl: String? = null

        // ---- gx:Track（r53）----
        // `<gx:Track><when>…</when><gx:coord>lon lat alt</gx:coord>…</gx:Track>`
        // 是 GPS 轨迹的标准写法（KML 2.2 扩展），坐标顺序仍是「经度 纬度 海拔」，
        // 但**用空格分隔且没有逗号**，不能复用 parseCoordinates。
        var inTrack = false
        val trackPoints = mutableListOf<GeoCoordinate>()

        /** 与 [features] 一一对应的样式引用（一个 Placemark 可能拆出多个要素，引用相同）。 */
        val featureStyleRefs = mutableListOf<String?>()

        fun resetGeometryBuffers() {
            point = null
            lines.clear()
            polygons.clear()
            inInnerBoundary = false
            innerRingsDropped = 0
        }

        fun emit() {
            val featuresOut = mutableListOf<MapFeature>()
            // 三通道合并（低 → 高优先级）：description 表格 < SchemaData < Data。
            // 每次都新建一张表（不能复用同一个 map，见 feature() 的拷贝说明）。
            val attributes = mergeAttributes(description, schemaAttrs, dataAttrs)
            // 洞（innerBoundaryIs）当前**不参与**判定：本项目的图斑身份与面积语义都按
            // 外环走，且 MapFeature 没有洞字段。绝不能让内环被当成独立图斑（旧行为：
            // emit 对所有环逐个 feature，带洞的多边形会被拆成"外环图斑 + 洞图斑"两个
            // 要素，数量虚高、featureIndex 错位、洞里的点还会命中"洞图斑"）。
            // 这里如实留痕，而不是静默丢弃。
            if (innerRingsDropped > 0) {
                android.util.Log.i(
                    "XC_Import",
                    "要素「${name ?: "?"}」含 $innerRingsDropped 个内环（洞）：按外环判定，" +
                        "洞内点位仍会判为命中该图斑"
                )
            }
            point?.let {
                featuresOut += feature(name, description, attributes, index++, FeatureType.POINT, listOf(it))
            }
            lines.forEach {
                featuresOut += feature(name, description, attributes, index++, FeatureType.LINE, it)
            }
            polygons.forEach {
                featuresOut += feature(name, description, attributes, index++, FeatureType.POLYGON, it)
            }
            if (featuresOut.isEmpty()) {
                // 无几何的 Placemark 也保留一个空要素（只带名称），便于面板显示数量
                featuresOut += feature(name, description, attributes, index++, FeatureType.POINT, emptyList())
            }
            features += featuresOut
            // 一个 Placemark 可能拆成多个要素（多段线），它们共用同一个 styleUrl
            featuresOut.forEach { featureStyleRefs += placemarkStyleRef }
        }

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (localName(parser.name)) {
                    "Placemark" -> {
                        inPlacemark = true
                        name = null
                        description = null
                        placemarkStyleRef = null
                        dataAttrs.clear()
                        schemaAttrs.clear()
                        extChannel = CHANNEL_NONE
                        extKey = null
                        extValue = null
                        inTrack = false
                        trackPoints.clear()
                        resetGeometryBuffers()
                    }
                    // ---- 样式定义（Style 可能出现在 Placemark 之前或之后）----
                    "Style" -> {
                        inStyle = true
                        currentStyle = StyleParts()
                        // 具名样式：id 加上 "#" 前缀，与 styleUrl 里的写法对齐
                        currentStyleRef = parser.getAttributeValue(null, "id")
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { "#$it" }
                    }
                    "LineStyle" -> if (inStyle) inLineStyle = true
                    "PolyStyle" -> if (inStyle) inPolyStyle = true
                    "IconStyle" -> if (inStyle) inIconStyle = true
                    // ---- StyleMap：只记 `normal` 分支指向的样式（r53）----
                    "StyleMap" -> {
                        inStyleMap = true
                        currentStyleMapRef = parser.getAttributeValue(null, "id")
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { "#$it" }
                        inPair = false
                        pairKey = null
                        pairStyleUrl = null
                    }
                    "Pair" -> if (inStyleMap) {
                        inPair = true
                        pairKey = null
                        pairStyleUrl = null
                    }
                    // `<key>normal</key>` / `<key>highlight</key>`：纯文本，直接 nextText
                    "key" -> if (inPair) pairKey = runCatching { parser.nextText().trim() }.getOrNull()
                    // ---- gx:Track：按 LineString 处理（r53）----
                    "Track" -> if (inPlacemark) {
                        inTrack = true
                        coordinateTarget = FeatureType.LINE
                        trackPoints.clear()
                    }
                    "coord" -> if (inTrack) coordinateText = StringBuilder()
                    "color" -> if (inStyle && (inLineStyle || inPolyStyle || inIconStyle)) {
                        styleText = StringBuilder()
                    }
                    "width" -> if (inStyle && inLineStyle) styleText = StringBuilder()
                    "scale" -> if (inStyle && inIconStyle) styleText = StringBuilder()
                    "href" -> if (inStyle && inIconStyle) styleText = StringBuilder()
                    // 要素引用的样式名（text 单独收，不能用 nextText：会跳过 END_TAG）
                    "styleUrl" -> if (inStyleMap || (inPlacemark && !inStyle)) styleText = StringBuilder()
                    "name" -> if (inPlacemark && name == null) name = parser.nextText().trim()
                    "description" -> if (inPlacemark && description == null) {
                        description = parser.nextText().trim().ifEmpty { null }
                    }
                    // Schema 里的字段声明：不在 Placemark 内，单独收（属性来源③）
                    "SimpleField" -> if (!inPlacemark) {
                        parser.getAttributeValue(null, "name")
                            ?.trim()
                            ?.takeIf { it.isNotEmpty() }
                            ?.let { schemaFields.add(it) }
                    }
                    "Point" -> if (inPlacemark) coordinateTarget = FeatureType.POINT
                    "LineString" -> if (inPlacemark) coordinateTarget = FeatureType.LINE
                    "Polygon" -> if (inPlacemark) {
                        coordinateTarget = FeatureType.POLYGON
                        // 每个 Polygon 默认从外环开始；遇到 innerBoundaryIs 才切到洞
                        inInnerBoundary = false
                    }
                    "outerBoundaryIs" -> if (inPlacemark) inInnerBoundary = false
                    "innerBoundaryIs" -> if (inPlacemark) inInnerBoundary = true
                    // 注意：不要用 nextText()——它会把解析器推过 END_TAG，导致下面的
                    // END_TAG 分支收不到文本。这里用 TEXT 事件累积。
                    "coordinates" -> if (inPlacemark && coordinateTarget != null) {
                        coordinateText = StringBuilder()
                    }
                    "Data" -> if (inPlacemark) {
                        extChannel = CHANNEL_DATA
                        extKey = parser.getAttributeValue(null, "name")
                        extValue = null
                    }
                    // v0.2.4 修复：SimpleData 的**文本本身就是值**，没有子元素。
                    // 原实现只在这里取了 name、把缓冲留给 <value> 分支，于是
                    // `<SimpleData name="TBBH">101</SimpleData>` 的值永远进不了
                    // extendedData（真机实测：字段列出来了、唯一值全是 0/—）。
                    // ArcGIS「图层转 KML」默认就是这种写法，所以必须在这里开缓冲。
                    "SimpleData" -> if (inPlacemark) {
                        extChannel = CHANNEL_SCHEMA_DATA
                        extKey = parser.getAttributeValue(null, "name")
                        if (extKey != null) extValue = StringBuilder()
                    }
                    // <value> 只属于 <Data> 通道；SimpleData 有同名子元素的话不该被误接
                    "value" -> if (inPlacemark && extChannel == CHANNEL_DATA && extKey != null) {
                        extValue = StringBuilder()
                    }
                }
                XmlPullParser.TEXT -> {
                    coordinateText?.append(parser.text)
                    if (extValue != null) extValue!!.append(parser.text)
                    styleText?.append(parser.text)
                }
                XmlPullParser.END_TAG -> when (localName(parser.name)) {
                    "Placemark" -> {
                        emit()
                        inPlacemark = false
                    }
                    "Point", "LineString", "Polygon" -> coordinateTarget = null
                    // gx:Track 收尾：每个 `<gx:coord>` 是一个点，按折线入库
                    "coord" -> {
                        val text = coordinateText?.toString()?.trim()
                        if (inTrack && !text.isNullOrEmpty()) {
                            parseTrackCoordinate(text)?.let { trackPoints += it }
                        }
                        coordinateText = null
                    }
                    "Track" -> {
                        if (trackPoints.size >= 2) lines += trackPoints.toList()
                        trackPoints.clear()
                        inTrack = false
                        coordinateTarget = null
                    }
                    "coordinates" -> {
                        val target = coordinateTarget
                        val text = coordinateText?.toString()
                        if (inPlacemark && target != null && !text.isNullOrBlank()) {
                            val coords = parseCoordinates(text)
                            when (target) {
                                FeatureType.POINT -> if (coords.isNotEmpty()) point = coords.first()
                                FeatureType.LINE -> if (coords.size >= 2) lines += coords
                                FeatureType.POLYGON -> if (coords.size >= com.example.xiaofucamera.core.geo.GeoConstants.MIN_RING_VERTICES) {
                                    // 洞丢弃但要记数（见 emit() 的日志）；只有外环成为图斑几何
                                    if (inInnerBoundary) innerRingsDropped++ else polygons += coords
                                }
                            }
                        }
                        coordinateText = null
                    }
                    "Data" -> {
                        if (extChannel == CHANNEL_DATA && extValue != null && extKey != null) {
                            dataAttrs[extKey!!] = extValue.toString().trim()
                        }
                        extChannel = CHANNEL_NONE
                        extKey = null
                        extValue = null
                    }
                    "SimpleData" -> {
                        if (extChannel == CHANNEL_SCHEMA_DATA && extValue != null && extKey != null) {
                            schemaAttrs[extKey!!] = extValue.toString().trim()
                        }
                        extChannel = CHANNEL_NONE
                        extKey = null
                        extValue = null
                    }
                    // ---- 样式收尾 ----
                    "LineStyle" -> inLineStyle = false
                    "PolyStyle" -> inPolyStyle = false
                    "IconStyle" -> inIconStyle = false
                    "color" -> {
                        val parts = currentStyle
                        val text = styleText?.toString()?.trim()
                        if (parts != null && !text.isNullOrEmpty()) {
                            when {
                                inLineStyle -> parts.lineColor = text
                                inPolyStyle -> parts.polyColor = text
                                inIconStyle -> parts.iconColor = text
                            }
                        }
                        styleText = null
                    }
                    "width" -> {
                        currentStyle?.lineWidth = styleText?.toString()?.trim()?.toFloatOrNull()
                        styleText = null
                    }
                    "scale" -> {
                        currentStyle?.iconScale = styleText?.toString()?.trim()?.toFloatOrNull()
                        styleText = null
                    }
                    "href" -> {
                        currentStyle?.iconHref = styleText?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                        styleText = null
                    }
                    "styleUrl" -> {
                        val text = styleText?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                        // StyleMap 里的 styleUrl 是"映射目标"，绝不能覆盖要素自己的引用
                        if (inStyleMap) pairStyleUrl = text else placemarkStyleRef = text
                        styleText = null
                    }
                    // ---- StyleMap 收尾：记录 normal 分支（没有 normal 时用第一条）----
                    "Pair" -> {
                        if (inStyleMap) {
                            val mapRef = currentStyleMapRef
                            val target = pairStyleUrl
                            if (mapRef != null && target != null) {
                                val isNormal = pairKey.equals("normal", ignoreCase = true)
                                if (isNormal || !styleMaps.containsKey(mapRef)) {
                                    styleMaps[mapRef] = target
                                }
                            }
                        }
                        inPair = false
                        pairKey = null
                        pairStyleUrl = null
                    }
                    "StyleMap" -> {
                        inStyleMap = false
                        currentStyleMapRef = null
                        inPair = false
                        pairKey = null
                        pairStyleUrl = null
                    }
                    "Style" -> {
                        val parts = currentStyle
                        if (parts != null) {
                            val ref = currentStyleRef
                            if (ref != null) {
                                styles[ref] = parts
                            } else {
                                // 内联 `<Style>`（没有 id）：只属于当前 Placemark
                                val key = "#inline-${inlineStyleSeq++}"
                                styles[key] = parts
                                placemarkStyleRef = key
                            }
                        }
                        inStyle = false
                        currentStyle = null
                        currentStyleRef = null
                        inLineStyle = false
                        inPolyStyle = false
                        inIconStyle = false
                        styleText = null
                    }
                }
            }
            event = parser.next()
        }
        // 样式回填：KML 里 `<Style>` 常在文档末尾，解析要素时还拿不到颜色，
        // 只能等整份文档读完再按记录下来的引用统一贴上去。
        // r53：引用可能指向 StyleMap（`<Pair><key>normal</key><styleUrl>#s</styleUrl>`），
        // 由 [resolveStyleParts] 递归跟到真正的 Style。
        if (styles.isNotEmpty() || styleMaps.isNotEmpty()) {
            featureStyleRefs.forEachIndexed { i, ref ->
                if (i >= features.size) return@forEachIndexed
                val style = resolveStyleParts(ref, styles, styleMaps)?.toFeatureStyle()
                    ?: return@forEachIndexed
                features[i] = features[i].copy(style = style)
            }
        }
        return KmlDocument(features = features, schemaFields = schemaFields.toList())
    }

    /**
     * 标签的本地名（去掉命名空间前缀）。
     *
     * 命名空间处理开启后 `parser.name` 本来就是本地名；这里再剥一次是给"某些 provider
     * 不肯开这个 feature"（[XmlPullParser.setFeature] 抛异常时被 runCatching 吞掉）兜底 ——
     * 那种情况下前缀会原样出现，剥掉才能继续匹配。
     */
    private fun localName(raw: String?): String {
        if (raw.isNullOrEmpty()) return ""
        val colon = raw.indexOf(':')
        return if (colon >= 0) raw.substring(colon + 1) else raw
    }

    // ---- 样式引用解析（r53：StyleMap 递归）----

    /** 一次样式引用最多跟多少跳（防 StyleMap 互相引用死循环）。 */
    private const val MAX_STYLE_HOPS = 4

    /**
     * `styleUrl` → 实际 [StyleParts]。顺序：先当 Style 查，查不到再当 StyleMap 跟一跳。
     *
     * 引用可能写成 `doc.kml#LineStyle00` 或绝对 URL —— 统一按最后一个 `#` 之后取键，
     * 与 `styles`/`styleMaps` 的 `#id` 口径对齐，免得"同一种写法在一台机器上能读、
     * 换个导出器就全丢"。
     */
    private fun resolveStyleParts(
        ref: String?,
        styles: Map<String, StyleParts>,
        styleMaps: Map<String, String>,
    ): StyleParts? {
        var key = normalizeStyleRef(ref) ?: return null
        repeat(MAX_STYLE_HOPS) {
            styles[key]?.let { return it }
            key = normalizeStyleRef(styleMaps[key]) ?: return null
        }
        return null
    }

    /** `file:///…/doc.kml#s1` → `#s1`；`#s1` 原样；无 `#` 的返回原串（可能是不存在）。 */
    private fun normalizeStyleRef(raw: String?): String? {
        val s = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val hash = s.lastIndexOf('#')
        return if (hash >= 0) "#" + s.substring(hash + 1) else s
    }

    /** `<gx:coord>lon lat alt</gx:coord>`：空格分隔、无逗号（与 [parseCoordinates] 不同）。 */
    internal fun parseTrackCoordinate(text: String): GeoCoordinate? {
        val parts = text.trim().split(Regex("\\s+"))
        if (parts.size < 2) return null
        val lon = parts[0].toDoubleOrNull() ?: return null
        val lat = parts[1].toDoubleOrNull() ?: return null
        val alt = parts.getOrNull(2)?.toDoubleOrNull()
        return GeoCoordinate(latitude = lat, longitude = lon, altitude = alt)
    }

    private fun feature(
        name: String?,
        description: String?,
        attributes: Map<String, String>,
        index: Int,
        type: FeatureType,
        coordinates: List<GeoCoordinate>
    ) = MapFeature(
        name = name ?: "要素 ${index + 1}",
        description = description,
        type = type,
        coordinates = coordinates,
        // v0.2.4 修复：**必须拷贝**。extendedData 是解析过程中反复 clear()+复用的同一只
        // LinkedHashMap，直接传引用会让所有要素共享最后一只表——下一个 Placemark 的
        // clear() 把前面要素的属性一起抹掉。真机实测症状：字段名都在、唯一值全是 0/—
        // （3 个要素只剩最后一个的属性），导入后按字段值归档必然全部落到同一目录。
        //
        // r52：现在传进来的 attributes 已经是 mergeAttributes 新建的表，这里再 toMap()
        // 是一次廉价保险（保持"要素持有的表与解析缓冲无引用关系"这条不变量）。
        extendedData = attributes.toMap()
    )

    // ---- 属性通道合并 / description HTML 表格解析 ----
    private const val CHANNEL_NONE = 0
    private const val CHANNEL_DATA = 1
    private const val CHANNEL_SCHEMA_DATA = 2

    /**
     * 三条属性通道合成一张表，优先级 `Data` > `SchemaData` > `description` 表格。
     *
     * 合并顺序即优先级：先放最低的，再被高的覆盖。字段**出现顺序**也由这里决定
     * （低优先级通道的字段排在前面）——ArcGIS Pro 的表格里 FID 在首位，正好符合
     * "真正的 ID 字段常在最前"的既有口径。
     */
    internal fun mergeAttributes(
        description: String?,
        schemaData: Map<String, String>,
        data: Map<String, String>,
    ): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        htmlTableAttributes(description).forEach { (k, v) -> out[k] = v }
        schemaData.forEach { (k, v) -> out[k] = v }
        data.forEach { (k, v) -> out[k] = v }
        return out
    }

    /**
     * 从 `<description>` 的 HTML 表格里取键值对（ArcGIS Pro 导出格式）。
     *
     * 实际结构（point.kmz 逐字）：
     * ```
     * <table><tr><td>0</td></tr>              <- 标题行，只有 1 个单元格，跳过
     *   <tr><td>
     *     <table>
     *       <tr><td>FID</td><td>0</td></tr>   <- 真正的属性行
     *       <tr bgcolor="#D4E4F3"><td>Id</td><td>0</td></tr>
     *     </table>
     *   </td></tr>
     * </table>
     * ```
     * 外层行里嵌着内层表格。这里**不做**"排除嵌套行"的特判——实测不必要：
     * 外层行 `<tr><td><table><tr><td>FID</td>…` 被非贪婪切成
     * `<td><table><tr><td>FID</td><td>0</td>` 之后，逐格取 `<td>` 再**去标签**，
     * 第一格恰好塌成 `FID`、第二格是 `0`，与内层行结果一致；而标题行只有 1 格，
     * 会被下面的"必须正好 2 格"判据直接丢掉。
     *
     * 之所以写清这点：早前加过一条 `(?:(?!<tr\b).)*?` 的负向断言，变异验证时发现
     * 删掉它所有用例照样绿 —— 说明那段是多余复杂度，按项目纪律不留。
     *
     * 非 HTML 的 description（纯文本说明）解析出 0 行，等于没属性——不会误伤。
     */
    internal fun htmlTableAttributes(description: String?): Map<String, String> {
        if (description.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        ROW.findAll(description).forEach { row ->
            val cells = CELL.findAll(row.groupValues[1])
                .map { cleanHtmlText(it.groupValues[1]) }
                .toList()
            if (cells.size == 2) {
                val key = cells[0]
                val value = cells[1]
                if (key.isNotEmpty()) out.putIfAbsent(key, value)
            }
        }
        return out
    }

    /** 去掉残余标签、解实体、压空白。值里的 `<br>` 视作空格（Pro 不写，别的导出器会写）。 */
    private fun cleanHtmlText(raw: String): String {
        val withBreaks = BR_TAG.replace(raw, " ")
        val noTags = TAG.replace(withBreaks, "")
        return unescapeHtml(noTags).trim().replace(WHITESPACE, " ")
    }

    private fun unescapeHtml(text: String): String {
        if ('&' !in text) return text
        var s = text
        s = s.replace("&nbsp;", " ")
        s = s.replace("&lt;", "<").replace("&gt;", ">")
        s = s.replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")
        // 数字实体（&#20013; / &#x4E2D;）——ArcGIS 中文属性偶见
        s = NUMERIC_ENTITY.replace(s) { m ->
            val body = m.groupValues[1]
            val code = if (body.startsWith("x", true) || body.startsWith("X", true)) {
                body.drop(1).toIntOrNull(16)
            } else {
                body.toIntOrNull()
            }
            code?.let { String(Character.toChars(it)) } ?: m.value
        }
        // &amp; 最后解，避免 "&amp;lt;" 被二次解码成 "<"
        return s.replace("&amp;", "&")
    }

    private val ROW = Regex("<tr\\b[^>]*>(.*?)</tr>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val CELL =
        Regex("<t[dh]\\b[^>]*>(.*?)</t[dh]>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
    private val BR_TAG = Regex("<br\\s*/?>", RegexOption.IGNORE_CASE)
    private val TAG = Regex("<[^>]+>")
    private val WHITESPACE = Regex("\\s+")
    private val NUMERIC_ENTITY = Regex("&#([0-9]+|[xX][0-9a-fA-F]+);")

    /** 解析 "lon,lat[,alt] lon,lat[,alt] ..."（换行/空格分隔）。 */
    internal fun parseCoordinates(text: String): List<GeoCoordinate> {
        val result = mutableListOf<GeoCoordinate>()
        text.trim().split(Regex("\\s+")).forEach { tuple ->
            val parts = tuple.split(",")
            if (parts.size >= 2) {
                val lon = parts[0].trim().toDoubleOrNull() ?: return@forEach
                val lat = parts[1].trim().toDoubleOrNull() ?: return@forEach
                val alt = parts.getOrNull(2)?.trim()?.toDoubleOrNull()
                result += GeoCoordinate(latitude = lat, longitude = lon, altitude = alt)
            }
        }
        return result
    }

    // ---- 样式（r52 基础着色）----

    /**
     * 解析过程中的样式草稿：只留我们画得出来的四项。
     *
     * 颜色一律保留 KML 原始字符串（`aabbggrr`），到转换时才解码——这样单测可以直接
     * 断言字符串，不必先反推成 ARGB 再比对（转换函数另有专门用例）。
     */
    private class StyleParts {
        var lineColor: String? = null
        var lineWidth: Float? = null
        var polyColor: String? = null
        var iconColor: String? = null
        var iconScale: Float? = null
        var iconHref: String? = null

        /**
         * @return null = 这个样式没提供任何"画得出来"的信息（全空），保持默认配色
         *
         * 取舍：`IconStyle` 目前只能吃 `color`（KML 允许用 color 给图标染色），
         * `Icon@href` 指向的 PNG 需要从 KMZ 里解包并按屏幕比例贴图，本轮不做
         * （用户批复：完整符号体系排 AR 之后）——先记在 `iconUrl` 里备用。
         */
        fun toFeatureStyle(): FeatureStyle? {
            val line = lineColor?.let(::kmlColorToArgb)
            val poly = polyColor?.let(::kmlColorToArgb)
            val icon = iconColor?.let(::kmlColorToArgb)
            if (line == null && poly == null && icon == null && lineWidth == null) return null
            val base = FeatureStyle()
            return FeatureStyle(
                strokeColor = line ?: poly ?: icon ?: base.strokeColor,
                strokeWidth = lineWidth ?: base.strokeWidth,
                fillColor = poly ?: base.fillColor,
                iconUrl = iconHref,
            )
        }
    }

    /**
     * KML 颜色 `aabbggrr`（注意**不是** ARGB：蓝绿在前、红在后）→ Android ARGB。
     *
     * 实测样本 `ff3359b3` = alpha ff, blue 33, green 59, red b3 → RGB(179,89,51)，
     * 正是 Pro 里"公路"符号的橙红。若按 ARGB 解会得到蓝色，整层颜色直接错掉。
     *
     * 6 位（部分导出器省略 alpha）按不透明处理；解析失败返回 null（保持默认色）。
     */
    internal fun kmlColorToArgb(raw: String?): Int? {
        val s = raw?.trim()?.removePrefix("#")?.takeIf { it.isNotEmpty() } ?: return null
        if (s.any { it.digitToIntOrNull(16) == null }) return null
        return when (s.length) {
            8 -> {
                val a = s.substring(0, 2).toInt(16)
                val b = s.substring(2, 4).toInt(16)
                val g = s.substring(4, 6).toInt(16)
                val r = s.substring(6, 8).toInt(16)
                (a shl 24) or (r shl 16) or (g shl 8) or b
            }
            6 -> {
                val r = s.substring(0, 2).toInt(16)
                val g = s.substring(2, 4).toInt(16)
                val b = s.substring(4, 6).toInt(16)
                (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
            else -> null
        }
    }
}
