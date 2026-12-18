package com.example.xiaofucamera.domain.model

import kotlinx.serialization.Serializable

/**
 * 图层标注配置（r53 最小实现）。
 *
 * 设计口径来自 r53 调研（`D:/work/tem/r53_research/调研报告_r53_参考项目.md` A-4②）：
 * 三家参考项目的标注字段集高度一致 —— 模板 + 字号 + 本色 + 描边（halo）+ 可选背景底
 * + 偏移 + 缩放区间。这里只保留**画得出来且能被单测钉住**的那些，其余（对齐方式、
 * 分段、单位换算）留给后续批次。
 *
 * 归属：挂在 [MapLayer.label] 上，随 `map_layers.json` 一起持久化。旧文件没有这个键
 * → 反序列化得 null → 不画标注，行为与升级前逐位相同。
 *
 * 为什么模板用字段名而不是固定属性：r52 已经把 KML 的 `Data`/`SchemaData`/description
 * 表格三通道合并进 `MapFeature.extendedData`，模板变量天然就是那张表的键，
 * 不需要另建"标注字段映射"。
 */
/**
 * 标注水平对齐口径（r54）。
 *
 * 参考项目的对应物：ttcj `TextSymbol` 的 `al.enCenter` 开关（居中与否）；
 * 三家都有"居中"这一路，左对齐是给"沿线/沿边标注"留的口子。
 */
@Serializable
enum class LabelAlign {
    /** 文字中心对齐锚点（默认，与 r53 行为逐位相同）。 */
    CENTER,

    /** 文字左边界起于锚点（适合沿线要素压在线头上）。 */
    LEFT,
}

@Serializable
data class LabelSpec(
    val enabled: Boolean = false,
    /** 模板：`{FID}`、`{TBBH}-{XZQDM}`；`{name}` 是要素名（不是属性字段）。 */
    val template: String = "{name}",
    /** 字号（sp）。三家参考实现都不随 zoom 缩放，只按屏幕密度换算。 */
    val textSizeSp: Float = 12f,
    /** 文字本色（ARGB）。 */
    val color: Int = 0xFF222222.toInt(),
    /** 描边色：先画描边再画本色，避免深色底图上看不清。 */
    val haloColor: Int = 0xFFFFFFFF.toInt(),
    /** 描边宽度（dp）；<= 0 表示不画描边。 */
    val haloWidth: Float = 2.5f,
    /** 背景底色（ARGB，通常自带透明度）；null = 不画底。 */
    val background: Int? = null,
    /** 相对锚点的水平偏移（dp）。 */
    val offsetX: Float = 0f,
    /** 相对锚点的垂直偏移（dp，负数=向上，标注压在锚点上方）。 */
    val offsetY: Float = -6f,
    /** 最小可见缩放级（含）。 */
    val minZoom: Float = 0f,
    /** 最大可见缩放级（含）。 */
    val maxZoom: Float = 30f,
    /** 背景底内边距（dp）。仅 [background] 非 null 时生效（r54，原为写死常量）。 */
    val backgroundPaddingDp: Float = 3f,
    /** 背景底圆角（dp）。同上（r54，原为写死常量）。 */
    val backgroundCornerRadiusDp: Float = 4f,
    /** 水平对齐（r54）：CENTER = 文字中心压锚点；LEFT = 文字左边界起于锚点。 */
    val align: LabelAlign = LabelAlign.CENTER,
    /**
     * 段模型字段（r54b）：1~4 项，每项是一个字段名（或保留变量 `name`）。
     *
     * 与 [template] 的优先级：只要 [fields] 里有**任一非空项**就走段模型（每段独立
     * 取值，按 `LabelLayout.rowsOf` 分行）；全空或空列表才回退到 [template]。
     * 这样只写了 template 的旧文件行为逐位不变，而 UI 又不必在两种模式间做开关。
     */
    val fields: List<String> = emptyList(),
    /**
     * 段数意图（1~4）：只用于 UI 恢复选中态与显示对应个数的字段行。
     *
     * **渲染不依赖它**——排版以 [fields] 的非空项个数为准（用户选了 3 段但只填了
     * 2 个字段时，画 2 段而不是留一行空白）。
     */
    val labelCount: Int = 1,
    /**
     * 显示比例档位 id（见 `ScaleTiers.TIERS`）；null = 未设置。
     *
     * 为 null 时回退 [minZoom]/[maxZoom]（旧滑块语义）。档位与 zoom 区间是两套
     * 口径：档位按**比例尺分母**判定（随纬度变化），zoom 区间按级别判定。
     */
    val scaleTierId: String? = null,
) {
    companion object {

        /**
         * 打开标注时的默认配置：**有 ID 字段就用它**，没有就退回要素名。
         *
         * 这条默认值让"打开标注"一步到位显示用户最关心的编号（r52 现场就是
         * `FID` 0..3），而不是先给一片无意义的要素名。
         */
        fun defaultFor(idField: String?): LabelSpec {
            val field = idField?.trim()?.takeIf { it.isNotEmpty() }
            return LabelSpec(
                enabled = true,
                template = if (field != null) "{$field}" else "{name}",
            )
        }
    }
}
