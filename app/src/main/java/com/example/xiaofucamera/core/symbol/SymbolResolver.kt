package com.example.xiaofucamera.core.symbol

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.LineType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.PointShape
import com.example.xiaofucamera.domain.model.SymbolRenderType
import com.example.xiaofucamera.domain.model.SymbolSet
import com.example.xiaofucamera.domain.model.SymbolStyle

/**
 * 解析后的符号：**全部换成 px**，绘制端只读这里，不再自己乘密度。
 *
 * 为什么中间要有这一层（而不是让绘制端直接读 [SymbolStyle]）：
 * 1. **兼容性可证**：老图层（`symbol == null`）走 [SymbolResolver.legacy]，
 *    里面用的是与 r52 完全相同的算式（`density * dp`），算术顺序都没动，
 *    所以"不设符号的图层逐像素不变"是**结构上成立**，不是靠肉眼比出来的；
 * 2. **符号层去密度化**：新符号存 mm，换算只发生一次（[SymbolUnits]），
 *    绘制端全是 px，不需要知道自己跑在几倍屏上；
 * 3. **纯 JVM 可测**：这个类与 [SymbolResolver] 不碰 Canvas，单测直接断言数值。
 */
data class ResolvedSymbol(
    /** 面边框 / 线颜色。 */
    val strokeColor: Int,
    /** 面边框 / 线宽（px）。 */
    val strokeWidthPx: Float,
    /** 面填充色。 */
    val fillColor: Int,
    /** 面是否填充。 */
    val filled: Boolean,
    /** 线型。 */
    val lineType: LineType,
    /** 点样式（已处理"图标缺失回落圆形"）。 */
    val pointShape: PointShape,
    /** 点半径（px）。 */
    val pointRadiusPx: Float,
    /** 点填充色（ICON 时作染色）。 */
    val pointFillColor: Int,
    /** 点描边色。 */
    val pointBorderColor: Int,
    /** 点描边宽（px）。 */
    val pointBorderWidthPx: Float,
    /**
     * 图标 id（`ic_poi_*`）；仅当 [pointShape] 为 `ICON` 时非空（r55b）。
     *
     * 放 id 不放 Drawable：解析层要能跑纯 JVM 单测，资源加载留给绘制端。
     */
    val pointIconId: String? = null,
) {
    /** 点描边是否该画：宽度 > 0 才画，0 表示"只有色块、不要边"。 */
    val drawPointBorder: Boolean get() = pointBorderWidthPx > 0f
}

/**
 * AR 环的两个颜色（r55c）。
 *
 * 单独一个类型而不是 `Pair<Int, Int>`：这两色会被画在完全不同的位置（描边 / 填充），
 * 顺序写反了不会崩、只会"环变成一块实心色"，必须让调用点读得到名字。
 */
data class ArRingColors(val strokeArgb: Int, val fillArgb: Int)

/**
 * 符号解析（r55a）：图层符号 + 要素 → 像素级绘制参数。
 *
 * r55c 起接唯一值：`renderType = UNIQUE` 且分类字段有效时，按要素属性取值查表，
 * **未命中显式回落到 [SymbolSet.defaultStyle]**（不是回落到老渲染路径）——
 * 老路径会读要素自带的 KML Style，那是"文件带来的默认值"，与用户在图层面板里
 * 设定的意图是两件事；一旦跳出符号中心，同一图层会出现两种画法。
 */
object SymbolResolver {

    // ---- 老路径（r52）的常量，一个都不能改，改名只为让"兼容"这件事可读 ----

    /** 要素没写线宽时的默认描边（dp）。 */
    const val LEGACY_STROKE_DP = 2.5f

    /** 点要素半径（dp）。绘制与标注偏移共用，改一处会同时影响两处。 */
    const val LEGACY_POINT_RADIUS_DP = 6f

    /** 点外圈白描边（dp）。 */
    const val LEGACY_POINT_RING_DP = 1.5f

    /** 点外圈颜色（白）：深色底图上靠它把点从图斑里拎出来。 */
    const val LEGACY_POINT_RING_COLOR = -1 // 0xFFFFFFFF

    /** 老路径的默认填充透明度（25%）。 */
    const val LEGACY_FILL_ALPHA = 0x40000000

    /**
     * 解析一个要素最终怎么画。
     *
     * @param set 图层符号集；null = 老图层，走 r52 路径
     * @param layerColor 图层主色（`MapLayer.color`），老路径下没有要素样式时兜底
     * @param density 屏幕密度
     */
    fun resolve(
        set: SymbolSet?,
        feature: MapFeature,
        layerColor: Int,
        density: Float,
    ): ResolvedSymbol {
        if (set == null) return legacy(feature, layerColor, density)
        return fromStyle(styleFor(set, feature), feature.type, density)
    }

    /**
     * 选择一个要素该用哪份 [SymbolStyle]（r55c 唯一值的唯一入口）。
     *
     * 三条口径：
     * 1. `SIMPLE` / 字段为空 → 默认符号；
     * 2. `UNIQUE` + 字段有效 → 取该要素在该字段上的值，查 [SymbolSet.valueStyles]；
     * 3. **未命中（含换过字段、配置被别的机器改过）→ 默认符号**，绝不留空白。
     *
     * 值比较**不做 trim**：[`extendedData`] 里的值就是分类的值，trim 会把
     * `" 01"` 与 `"01"` 合成一类，等于替用户改数据。缺键与空串同归 `""`
     * （现场"这个格子没填"两种写法都有，用户视角是同一种空）。
     */
    fun styleFor(set: SymbolSet, feature: MapFeature): SymbolStyle {
        if (set.renderType != SymbolRenderType.UNIQUE) return set.defaultStyle
        val field = set.uniqueField?.takeIf { it.isNotBlank() } ?: return set.defaultStyle
        val value = feature.extendedData[field] ?: ""
        return set.valueStyles.firstOrNull { it.value == value }?.style ?: set.defaultStyle
    }

    /**
     * AR 环颜色（v0.2.7 修正口径）。
     *
     * ## 为什么不再直接用符号色
     *
     * r55c 的原意是"地图上蓝色、实景里还是蓝色"，但那只对**未选中**要素成立。
     * AR 视图里显示的**必然**是当前选中的那一个要素，对应的是 2D 的选中态——
     * 而 2D 选中态是在符号色之上再叠一层品红 6dp 描边（`FeatureOverlay.drawHighlight`）。
     *
     * 直接用符号色会造成两端口径分裂，第 3 次上桥实测：
     * - 桥线（图层没设符号 → `ringColors` 返回 null → AR 回落品红）看起来正确，实为巧合；
     * - KML 线（图层设了咖啡色符号）→ 2D 选中是紫、AR 仍是咖啡，现场判为 bug。
     *
     * 所以描边恒取 [SelectionColors.SELECTED_STROKE_ARGB]，与 2D 选中态同源。
     * 填充色仍跟符号走（AR 当前只描边不填充，留着是为了"以后要填充时不丢图层信息"）。
     *
     * @return 永不为 null——AR 侧不需要再自带一个"品红兜底常量"。
     */
    fun arRingColors(set: SymbolSet?, feature: MapFeature): ArRingColors {
        val symbol = ringColors(set, feature)
        return ArRingColors(
            strokeArgb = SelectionColors.SELECTED_STROKE_ARGB,
            fillArgb = symbol?.fillArgb ?: SelectionColors.SELECTED_STROKE_ARGB,
        )
    }

    /**
     * 符号色（r55c）："这个要素在**地图上未被选中时**是什么颜色"。
     *
     * 几何取色按面取边框色、线取线色、点取填充色（点在图上的主体就是填充）。
     *
     * ⚠️ AR 环**不要**直接用它，用 [arRingColors]——理由见那个方法的注释。
     *
     * @return null = 该图层从未设过符号
     */
    fun ringColors(set: SymbolSet?, feature: MapFeature): ArRingColors? {
        if (set == null) return null
        val style = styleFor(set, feature)
        val stroke = when (feature.type) {
            FeatureType.POLYGON -> style.polygonBorderColor
            FeatureType.LINE -> style.lineColor
            FeatureType.POINT -> style.pointFillColor
        }
        // 面的填充色比描边浅，环内部用它更接近地图观感；线/点没有"填充面"，
        // 用同一个色（AR 端会把 alpha 统一压到 12%，不会画成实心块）。
        val fill = if (feature.type == FeatureType.POLYGON) style.polygonFillColor else stroke
        return ArRingColors(strokeArgb = stroke, fillArgb = fill)
    }

    /**
     * r52 老路径：**逐项等于** r52 的绘制算式。
     *
     * ```
     * color      = style?.strokeColor ?: layerColor
     * strokePx   = density * (style?.strokeWidth ?: 2.5)
     * fill       = style?.fillColor ?: ((color & 0x00FFFFFF) or 0x40000000)
     * pointR     = density * 6      ；点填充 = color；点描边 = 白 1.5dp
     * ```
     * 这里不许"顺手优化"成 `SymbolUnits` 换算——那会引入 25.4 的浮点往返，
     * 差值虽小，但"逐像素不变"就变成需要截图证明而不是算式证明的事了。
     */
    fun legacy(feature: MapFeature, layerColor: Int, density: Float): ResolvedSymbol {
        val color = feature.style?.strokeColor ?: layerColor
        return ResolvedSymbol(
            strokeColor = color,
            strokeWidthPx = density * (feature.style?.strokeWidth ?: LEGACY_STROKE_DP),
            fillColor = legacyFill(feature, color),
            filled = true,
            lineType = LineType.SOLID,
            pointShape = PointShape.CIRCLE,
            pointRadiusPx = density * LEGACY_POINT_RADIUS_DP,
            pointFillColor = color,
            pointBorderColor = LEGACY_POINT_RING_COLOR,
            pointBorderWidthPx = density * LEGACY_POINT_RING_DP,
        )
    }

    /**
     * 老路径的面填充色。
     *
     * 原实现写作 `(style?.fillColor ?: 0x40).let { if (style == null) 叠 25% alpha else it }`
     * —— 那个 `?: 0x40` 其实是死值（style 为 null 时被 `let` 覆盖），这里去掉，
     * 语义保持：**没有要素样式就用主色叠 25% 透明；有样式就听样式的**。
     */
    fun legacyFill(feature: MapFeature, color: Int): Int =
        feature.style?.fillColor ?: ((color and 0x00FFFFFF) or LEGACY_FILL_ALPHA)

    /**
     * 新路径：把 mm 符号换成 px。
     *
     * 按几何取对应字段：面读 `polygon*`、线读 `line*`、点读 `point*`。
     * 这样一次 `SymbolStyle` 能同时装三类几何的设置，而绘制端不需要知道
     * "当前这条是面还是线才该用哪个字段"。
     */
    fun fromStyle(style: SymbolStyle, type: FeatureType, density: Float): ResolvedSymbol {
        // 只算一次：下方点字段与图标 id 都要用，避免"形状已折回圆、却仍带图标 id"的不一致
        val shape = effectivePointShape(style)
        val base = ResolvedSymbol(
            strokeColor = style.polygonBorderColor,
            strokeWidthPx = SymbolUnits.mmToPx(style.polygonBorderWidthMm, density),
            fillColor = style.polygonFillColor,
            filled = style.polygonFilled,
            lineType = style.lineType,
            pointShape = shape,
            // 点大小在配置里是**直径**，绘制要半径
            pointRadiusPx = SymbolUnits.mmToPointPx(style.pointSizeMm, density) / 2f,
            pointFillColor = style.pointFillColor,
            pointBorderColor = style.pointBorderColor,
            pointBorderWidthPx = SymbolUnits.mmToPx(style.pointBorderWidthMm, density),
            // 只有确定走 ICON 才带 id：形状已折回圆时留着 id 会让绘制端又去查资源
            pointIconId = if (shape == PointShape.ICON) style.pointIcon else null,
        )
        return when (type) {
            // 面没有"线型"这个概念（面 4 项里只有边框色 / 边框宽 / 填充色 / 是否填充），
            // 这里必须**显式**折回实线：绘制端的 strokePaint 是一个跨要素复用的 Paint，
            // 上一个线要素设过的 DashPathEffect 会残留在它身上，面边框就会画成点划碎段
            // （r55b 真机实测：同一图层里线设点划线 → 面的蓝框变成一段段虚线）。
            FeatureType.POLYGON -> base.copy(lineType = LineType.SOLID)
            FeatureType.LINE -> base.copy(
                strokeColor = style.lineColor,
                strokeWidthPx = SymbolUnits.mmToPx(style.lineWidthMm, density),
            )
            FeatureType.POINT -> base.copy(
                strokeColor = style.pointBorderColor,
                strokeWidthPx = SymbolUnits.mmToPx(style.pointBorderWidthMm, density),
            )
        }
    }

    /**
     * 生效的点样式：`ICON` 但没配图标 → 回落 [PointShape.CIRCLE]。
     *
     * 兜底放在解析层而不是绘制层：绘制层拿到 ICON 却查不到资源只能"画不出"，
     * 而这里就能保证"任何配置状态都有一个能画出来的形状"，且可被单测钉住。
     * （图标被版本删除、配置从别的机器拷来但资源不存在，都走这条。）
     */
    fun effectivePointShape(style: SymbolStyle): PointShape =
        if (style.pointShape == PointShape.ICON && style.pointIcon.isNullOrBlank()) {
            PointShape.CIRCLE
        } else {
            style.pointShape
        }
}
