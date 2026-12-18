package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * 线型（r55）。
 *
 * 只做三种，够现场用，也能一一落到 `DashPathEffect`：
 * 实线 / 虚线 / 点划线。虚线间隔不单开字段（用户裁定"线不要第 4 项"），
 * 间隔按线宽比例取常量，见 `FeatureOverlay` 的 dash 常量。
 */
@Serializable
enum class LineType {
    SOLID,
    DASHED,
    DASH_DOT,
}

/**
 * 点样式（r55）。
 *
 * 五个取值与 mapzone `SimplePointSymbol` 的常量一一对应
 * （`circle / square / rectangle / triangle / SVG`），没有自创：
 * 多留一个 [RECTANGLE] 是因为"方"和"长方"在设施符号上确实要分开。
 *
 * [ICON] 等价于 mapzone 的 `SVG`：用**内置图标**渲染，不是另一种图形语法。
 */
@Serializable
enum class PointShape {
    CIRCLE,
    SQUARE,
    RECTANGLE,
    TRIANGLE,
    ICON,
}

/**
 * 要素符号（r55 符号中心）：**面 4 + 线 3 + 点 6 = 13 字段**。
 *
 * 纯数据，不含任何 Paint/绘制方法（照 SurveyOnUCMap 的 `aw` 思路）：
 * 绘制端拿 [com.example.xiaofucamera.core.symbol.SymbolResolver] 解析出的
 * 像素值落笔，符号本身只管"要什么"，不管"怎么画"。
 *
 * 长度单位一律是 **mm**（用户口径，与 mapzone 的"边界线宽(mm)/点大小(mm)"一致）。
 * 不存 dp：dp 会随屏幕密度变，同一份符号在不同机型上粗细不一样，而出图规范和
 * 桌面端都是 mm。换算唯一入口 `SymbolUnits.mmToPx`。
 *
 * 字段名带几何前缀，避免"同一个 fillColor 到底属于面还是点"这种歧义。
 */
@Serializable
data class SymbolStyle(
    // ---- 面（4）----
    /** 面边界颜色（ARGB）。 */
    val polygonBorderColor: Int = 0xFF2E7D32.toInt(),
    /** 面边界线宽（mm）。 */
    val polygonBorderWidthMm: Float = 0.3f,
    /** 面填充颜色（ARGB，通常自带透明度）。 */
    val polygonFillColor: Int = 0x33E53935,
    /** 是否填充。false = 空心面，只画边界。 */
    val polygonFilled: Boolean = true,

    // ---- 线（3）----
    /** 线颜色（ARGB）。 */
    val lineColor: Int = 0xFF6D4C41.toInt(),
    /** 线宽（mm）。 */
    val lineWidthMm: Float = 0.3f,
    /** 线型。 */
    val lineType: LineType = LineType.SOLID,

    // ---- 点（6）----
    /** 点样式。[PointShape.ICON] 时用 [pointIcon] 渲染。 */
    val pointShape: PointShape = PointShape.CIRCLE,
    /** 点边界颜色（ARGB）。圆形/方形/三角的描边，也是点要素的"主题色"。 */
    val pointBorderColor: Int = 0xFFFFFFFF.toInt(),
    /** 点边界线宽（mm）。0 = 不画描边。 */
    val pointBorderWidthMm: Float = 0.3f,
    /** 点填充颜色（ARGB）；[PointShape.ICON] 时作图标染色。 */
    val pointFillColor: Int = 0xFF1E88E5.toInt(),
    /** 点大小（mm，指**直径**；渲染时取一半当半径）。 */
    val pointSizeMm: Float = 1.8f,
    /** 点图标资源名（如 `ic_poi_forest_pine`）。仅 [PointShape.ICON] 生效；null = 回落圆形。 */
    val pointIcon: String? = null,
)

/**
 * 渲染方式（r55c 用；r55a 只落模型，不接逻辑）。
 *
 * 与 ttcj 的 `RenderType` 对齐：`"1"`=简单符号，`"2"`=唯一值。
 * 这里用枚举而不是裸字符串，避免出现"某个页面写了 2、另一个写了 unique"的漂移。
 */
@Serializable
enum class SymbolRenderType {
    SIMPLE,
    UNIQUE,
}

/**
 * 唯一值表里的一行（r55c）：**值 / 名称 / 样式** 绑在同一个对象里。
 *
 * 刻意不用 ttcj 的"值数组 + 符号数组按下标对齐"结构——那种写法删中间一行、
 * 插入新值就整片串色。对象数组增删行不需要迁移，也不会错位。
 */
@Serializable
data class UniqueValueStyle(
    /** 属性原始值（空串是**合法分类**，代表"该字段为空"的那一组）。 */
    val value: String = "",
    /** 显示名（图例/列表用）；空白时退回 [value]。 */
    val name: String = "",
    /** 该值对应的符号。 */
    val style: SymbolStyle = SymbolStyle(),
)

/**
 * 一个图层的符号集（r55）：唯一值四件套 + 默认符号。
 *
 * 四件套照 ttcj：渲染方式 / 分类字段 / 值→样式表 / 默认符号。
 * 挂在 [MapLayer.symbol] 上（null = 从没设置过符号，走 r52 的老渲染路径）。
 *
 * r55a 阶段只有 [defaultStyle] 参与渲染；[renderType]/[uniqueField]/[valueStyles]
 * 先落模型（保证存档结构一次定型，r55c 只加逻辑不加字段）。
 */
@Serializable
data class SymbolSet(
    /** 渲染方式。 */
    val renderType: SymbolRenderType = SymbolRenderType.SIMPLE,
    /** 唯一值分类字段（`MapFeature.extendedData` 的键）。SIMPLE 时忽略。 */
    val uniqueField: String? = null,
    /** 唯一值表。SIMPLE 时忽略。 */
    val valueStyles: List<UniqueValueStyle> = emptyList(),
    /** 默认符号：SIMPLE 时的唯一符号，UNIQUE 时的未命中兜底。 */
    val defaultStyle: SymbolStyle = SymbolStyle(),
)
