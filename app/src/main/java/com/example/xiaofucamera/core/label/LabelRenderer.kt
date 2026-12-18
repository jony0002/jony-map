package com.example.xiaofucamera.core.label

import com.example.xiaofucamera.core.PointInPolygon
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LabelAlign
import com.example.xiaofucamera.domain.model.LabelSpec
import com.example.xiaofucamera.domain.model.MapFeature
import kotlin.math.abs

/**
 * 标注的**纯计算**部分（r53，无 Android 依赖，可 JVM 单测）：
 * 取值、锚点、显隐、屏幕钳制。
 *
 * 绘制（Paint/Canvas）在 `FeatureOverlay` 里，刻意不混进来 —— 混进来后
 * "锚点算得对不对""边界钳得对不对"就只能靠真机肉眼验，无法被单测与变异钉住。
 *
 * 锚点口径（三家参考实现一致）：
 * - 点：坐标本身；
 * - 线：**按长度取中点**（不是顶点中点，长段会把标注拽偏）；
 * - 面：内点（bbox 中心 → 顶点均值 → 水平扫描线），保证标注落在图斑内部，
 *   凹多边形也不至于跑到外面去。
 *
 * r54d 起锚点算完缓存在要素上（[MapFeature.labelAnchor]），绘制端只投影不重算：
 * 缩放时标注钉住同一地理位置，不会随重绘抖动。
 */
object LabelRenderer {

    /** 模板里表示"要素名"的保留变量（不是属性字段）。 */
    const val NAME_VARIABLE = "name"

    /** 模板变量表：`extendedData` 为主，`name` 作为保留变量兜底。 */
    fun valuesOf(feature: MapFeature): Map<String, String> {
        val values = LinkedHashMap<String, String>(feature.extendedData.size + 1)
        values[NAME_VARIABLE] = feature.name
        // 属性字段同名时以属性为准：`name` 只是"没有属性时的可读替代"。
        values.putAll(feature.extendedData)
        return values
    }

    /** 渲染后的文字；缺失字段留空，结果为空串时上层跳过该条标注。 */
    fun textOf(feature: MapFeature, template: LabelTemplate): String =
        template.render(valuesOf(feature)).trim()

    /**
     * 一个要素要画的所有段（r54b，r54c 修正段数口径）：段模型优先，模板串兜底。
     *
     * - [LabelSpec.fields] 有任一非空项 → 逐段取值，**长度一律补齐到
     *   [LabelSpec.labelCount]**（用户声明了几段就是几段，空段留空串占位）；
     * - 全空 → 走 [LabelSpec.template] 渲染成单段（与 r53 逐位相同）。
     *
     * r54c 为什么改成"补齐到 labelCount"：原实现按"填了字段的段"计数，用户选了
     * 3 段只填 2 个时 `texts.size` 变成 2，布局从"1 上 2 下"塌成"上下堆叠"，
     * 分数线也跟着不画了——真机上一眼看到的就是"设置了三段却没分数线"。
     * 段数由**用户的声明**决定，不由"填了几个"决定。
     *
     * 返回空列表 = 该要素不画。全段都为空时也返回空列表：画一堆空白行
     * 只会让用户以为"标注功能坏了"。
     *
     * @param parsedTemplate 调用方（绘制循环）预先解析好的模板，避免每帧重建；
     *   传 null 时内部按 [LabelSpec.template] 解析。
     */
    fun textsOf(
        feature: MapFeature,
        spec: LabelSpec,
        parsedTemplate: LabelTemplate? = null,
    ): List<String> {
        val names = spec.fields.map { it.trim() }
        if (names.any { it.isNotEmpty() }) {
            val values = valuesOf(feature)
            val count = spec.labelCount.coerceIn(
                LabelLayout.MIN_LABEL_COUNT, LabelLayout.MAX_LABEL_COUNT
            )
            val texts = List(count) { index ->
                val key = names.getOrElse(index) { "" }
                if (key.isEmpty()) "" else (values[key] ?: "").trim()
            }
            return if (texts.any { it.isNotEmpty() }) texts else emptyList()
        }
        val template = parsedTemplate ?: LabelTemplate.parse(spec.template)
        val text = textOf(feature, template)
        return if (text.isEmpty()) emptyList() else listOf(text)
    }

    /**
     * 当前视图该不该画这一层的标注（r54b）。
     *
     * 优先按**档位**判定（比例尺空间，闭区间）；没有档位（旧配置）才回退到
     * zoom 区间。两个口径都是闭区间 —— 端点必须显示，否则用户在地图上
     * 一点点缩放就以为设置失效了。
     *
     * @param latitude 当前地图中心纬度，仅档位判定用（比例尺随纬度变化）
     */
    fun isVisible(zoom: Double, latitude: Double, spec: LabelSpec): Boolean {
        if (!spec.enabled) return false
        val tier = ScaleTiers.byId(spec.scaleTierId)
        if (tier != null) {
            return tier.contains(ScaleRatio.denominator(zoom, latitude))
        }
        return zoom >= spec.minZoom && zoom <= spec.maxZoom
    }

    /**
     * 锚点是否落在屏幕矩形内（含 [tolerancePx] 容差带）—— r54f。
     *
     * 判的是**锚点**（要素地理位置投影点），不是文字块：文字块可能因为多行、
     * 长属性值比图斑还宽，用它判断会让"图斑刚出屏、半块字还在屏内"的要素漏掉。
     *
     * 为什么必须判：绘制端对"文字块出屏"有左右/上下钳制（[clampLeft]/[LabelOffset.clampTop]）。
     * 图斑整体移出视野后，它的锚点落在屏幕外，块却被钳制拉回边缘 —— 现场看到的
     * 是"图斑早就不在屏幕里，屏幕左右两侧还挂着几串标注"。所以钳制只服务于
     * "锚点在屏内、但标注块太大探出边缘"的情形；锚点出屏直接整条不画。
     *
     * 容差：锚点刚好压在边上时人眼看着图斑还在，给 16dp 余量，避免"贴边抖动
     * 就闪一下"。容差是屏幕外的方向，不是屏幕内缩。
     */
    fun isAnchorOnScreen(
        anchorXPx: Float,
        anchorYPx: Float,
        canvasWidthPx: Float,
        canvasHeightPx: Float,
        tolerancePx: Float,
    ): Boolean {
        val tol = tolerancePx.coerceAtLeast(0f)
        return anchorXPx >= -tol && anchorXPx <= canvasWidthPx + tol &&
            anchorYPx >= -tol && anchorYPx <= canvasHeightPx + tol
    }

    /**
     * 文字左边界钳制：左右都不出画布，各留 [marginPx]。
     *
     * 文字比画布还宽时（极长属性值）只保证左边距，右边只能溢出——这是
     * "不出画布"在物理上唯一可行的处理，不要用 `coerceIn(min, max)`，
     * `min > max` 会直接抛异常（r50 小地图面板出过同样的坑）。
     */
    fun clampLeft(centerXPx: Float, textWidthPx: Float, canvasWidthPx: Float, marginPx: Float): Float {
        val minLeft = marginPx.coerceAtLeast(0f)
        val maxLeft = (canvasWidthPx - textWidthPx - minLeft).coerceAtLeast(minLeft)
        return (centerXPx - textWidthPx / 2f).coerceIn(minLeft, maxLeft)
    }

    /**
     * 按对齐口径算左边界（r54）。
     *
     * - [LabelAlign.CENTER]：先按中心算出左边界，再走 [clampLeft]（与 r53 逐位相同）；
     * - [LabelAlign.LEFT]：左边界直接就是锚点，只做左右钳制。
     *
     * 左对齐**不**再走 [clampLeft]：那个函数入参语义是"中心"，传锚点会把文字
     * 整体左移半个字宽，正好是左对齐要避免的偏移。
     */
    fun leftOf(
        anchorXPx: Float,
        textWidthPx: Float,
        align: LabelAlign,
        canvasWidthPx: Float,
        marginPx: Float,
    ): Float {
        if (align == LabelAlign.CENTER) {
            return clampLeft(anchorXPx, textWidthPx, canvasWidthPx, marginPx)
        }
        val minLeft = marginPx.coerceAtLeast(0f)
        val maxLeft = (canvasWidthPx - textWidthPx - minLeft).coerceAtLeast(minLeft)
        return anchorXPx.coerceIn(minLeft, maxLeft)
    }

    /**
     * 标注锚点（地理坐标），**带要素级缓存**（r54d）。
     *
     * 首次调用按 [computeAnchor] 的三级兜底算好，写回 [MapFeature.labelAnchor]；
     * 之后（缩放、拖动、重绘）只读缓存。绘制端每帧都会问一次锚点，缓存把
     * "环遍历 + 点在多边形内"从每帧降为每要素一次，也保证同一次会话内标注
     * 死死压着同一个地理位置——不会因为重算路径抖动而在图斑上漂。
     *
     * 缓存为 null 表示"还没算过"；算完仍为 null（空几何）时下次会再试一次，
     * 代价极小且避免把"暂无几何"永久钉成不可画。
     */
    fun anchorOf(feature: MapFeature): GeoCoordinate? =
        feature.labelAnchor ?: computeAnchor(feature)?.also { feature.labelAnchor = it }

    /** 不带缓存地算一次锚点（纯函数；单测/诊断用）。 */
    fun computeAnchor(feature: MapFeature): GeoCoordinate? = when (feature.type) {
        FeatureType.POINT -> feature.coordinates.firstOrNull()
        FeatureType.LINE -> lineMidpoint(feature.coordinates)
        FeatureType.POLYGON -> interiorPoint(feature.coordinates)
    }

    /**
     * 折线按长度取中点：累计各段 Haversine 距离，落在哪段就在该段内线性插值。
     *
     * 退化情形（0/1 个点、所有点重合）返回首点；空列表返回 null。
     */
    fun lineMidpoint(points: List<GeoCoordinate>): GeoCoordinate? {
        if (points.isEmpty()) return null
        if (points.size == 1) return points.first()
        val lengths = DoubleArray(points.size - 1)
        var total = 0.0
        for (i in 0 until points.size - 1) {
            val a = points[i]
            val b = points[i + 1]
            lengths[i] = PointInPolygon.distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)
            total += lengths[i]
        }
        if (total <= 0.0) return points.first()
        val half = total / 2.0
        var acc = 0.0
        for (i in lengths.indices) {
            val seg = lengths[i]
            if (acc + seg >= half) {
                val t = if (seg <= 0.0) 0.0 else (half - acc) / seg
                val a = points[i]
                val b = points[i + 1]
                return GeoCoordinate(
                    latitude = a.latitude + (b.latitude - a.latitude) * t,
                    longitude = a.longitude + (b.longitude - a.longitude) * t,
                    altitude = null,
                )
            }
            acc += seg
        }
        return points.last()
    }

    /**
     * 面内点（不依赖 JTS，保持纯 JVM）：
     * 1. bbox 中心在环内 → 直接用（绝大多数凸/近凸图斑走这条）；
     * 2. 否则试顶点均值（L 形图斑常见能命中）；
     * 3. 再不行用 bbox 中心纬度做水平扫描线，取**最宽内部区间**的中点
     *    （凹多边形兜底，保证结果在外环内）；
     * 4. 全部失败（退化环）→ bbox 中心，宁可偏一点也不丢标注。
     */
    fun interiorPoint(ring: List<GeoCoordinate>): GeoCoordinate? {
        if (ring.isEmpty()) return null
        if (ring.size < 3) return ring.first()

        var minLat = ring[0].latitude
        var maxLat = ring[0].latitude
        var minLon = ring[0].longitude
        var maxLon = ring[0].longitude
        ring.forEach {
            if (it.latitude < minLat) minLat = it.latitude
            if (it.latitude > maxLat) maxLat = it.latitude
            if (it.longitude < minLon) minLon = it.longitude
            if (it.longitude > maxLon) maxLon = it.longitude
        }
        val centerLat = (minLat + maxLat) / 2.0
        val centerLon = (minLon + maxLon) / 2.0
        if (PointInPolygon.isInside(ring, centerLat, centerLon)) {
            return GeoCoordinate(centerLat, centerLon)
        }

        val meanLat = ring.sumOf { it.latitude } / ring.size
        val meanLon = ring.sumOf { it.longitude } / ring.size
        if (PointInPolygon.isInside(ring, meanLat, meanLon)) {
            return GeoCoordinate(meanLat, meanLon)
        }

        scanlineInterior(ring, centerLat, minLon, maxLon)?.let { return it }
        return GeoCoordinate(centerLat, centerLon)
    }

    /**
     * 水平扫描线穿过环，收集所有交点经度并排序；相邻成对取区间，
     * 选**最宽**区间的中点（凹多边形的最宽通道，视觉上最不挤）。
     */
    private fun scanlineInterior(
        ring: List<GeoCoordinate>,
        latitude: Double,
        minLon: Double,
        maxLon: Double,
    ): GeoCoordinate? {
        val xs = ArrayList<Double>()
        var j = ring.size - 1
        for (i in ring.indices) {
            val yi = ring[i].latitude
            val yj = ring[j].latitude
            val crosses = (yi > latitude) != (yj > latitude)
            if (crosses) {
                val x = (ring[j].longitude - ring[i].longitude) * (latitude - yi) / (yj - yi) +
                    ring[i].longitude
                xs += x
            }
            j = i
        }
        if (xs.size < 2) return null
        xs.sort()
        var bestMid = Double.NaN
        var bestWidth = -1.0
        var k = 0
        while (k + 1 < xs.size) {
            val width = abs(xs[k + 1] - xs[k])
            if (width > bestWidth) {
                bestWidth = width
                bestMid = (xs[k] + xs[k + 1]) / 2.0
            }
            k += 2
        }
        if (bestMid.isNaN()) return null
        if (bestMid < minLon || bestMid > maxLon) return null
        return GeoCoordinate(latitude, bestMid)
    }
}
