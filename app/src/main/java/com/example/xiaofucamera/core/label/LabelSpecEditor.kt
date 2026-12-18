package com.example.xiaofucamera.core.label

import com.example.xiaofucamera.domain.model.LabelAlign
import com.example.xiaofucamera.domain.model.LabelSpec
import com.example.xiaofucamera.domain.model.MapFeature

/**
 * 标注设置的**纯逻辑**（r54）：所有改动都经这里产出新 [LabelSpec]。
 *
 * 为什么不让 UI 直接 `copy(...)`：字号区间、空模板、缩放区间倒挂、背景预设这几条
 * 规则都是"错了不崩但会静默画错"的类型（字号 0 画不出来、模板空串全图无标注、
 * min > max 永远不可见）。放在纯 JVM 里才能被单测与变异钉住。
 */
object LabelSpecEditor {

    /** 字号下限（sp）。低于这个值在 1080p 屏上已无法辨认。 */
    const val MIN_TEXT_SIZE_SP = 8f

    /** 字号上限（sp）。再大就盖住整个小图斑。 */
    const val MAX_TEXT_SIZE_SP = 24f

    /** 缩放区间合法范围（含），与 [LabelSpec.maxZoom] 默认值对齐。 */
    const val ZOOM_LIMIT_MIN = 0f
    const val ZOOM_LIMIT_MAX = 30f

    /** 描边开关打开时恢复的宽度（dp），与 [LabelSpec.haloWidth] 默认值一致。 */
    const val DEFAULT_HALO_WIDTH_DP = 2.5f

    /** 描边默认色（白）。 */
    const val DEFAULT_HALO_COLOR = 0xFFFFFFFF.toInt()

    /** 背景底三选一（对应 ttcj `TextSymbol` 的"有底/无底"，这里把底色也预设掉）。 */
    enum class BackgroundMode {
        /** 不画底（默认）。 */
        NONE,

        /** 白底，接近不透明 —— 深色影像上用。 */
        WHITE,

        /** 半透明黑底 —— 浅色底图/白墙背景上用。 */
        DARK,
    }

    /** 背景预设 → ARGB；[BackgroundMode.NONE] 返回 null（不画）。 */
    fun backgroundArgb(mode: BackgroundMode): Int? = when (mode) {
        BackgroundMode.NONE -> null
        BackgroundMode.WHITE -> 0xF2FFFFFF.toInt()
        BackgroundMode.DARK -> 0x99000000.toInt()
    }

    /** 当前配置落在哪个背景预设上（看不懂的颜色一律判 NONE，UI 不显示选中态）。 */
    fun modeOf(spec: LabelSpec): BackgroundMode = when (spec.background) {
        null -> BackgroundMode.NONE
        backgroundArgb(BackgroundMode.WHITE) -> BackgroundMode.WHITE
        backgroundArgb(BackgroundMode.DARK) -> BackgroundMode.DARK
        else -> BackgroundMode.NONE
    }

    /** 字号钳制：UI 滑块越界、旧配置超范围都收进 8~24。 */
    fun clampTextSize(sp: Float): Float =
        sp.coerceIn(MIN_TEXT_SIZE_SP, MAX_TEXT_SIZE_SP)

    /**
     * 字段名 → 模板串。
     *
     * 空字段退回 `{name}`（要素名）；非空包成 `{字段}`。
     * 注意不要在这里做转义——`LabelTemplate` 认的是 `{{`/`}}`。
     */
    fun templateForField(field: String?): String {
        val trimmed = field?.trim().orEmpty()
        return if (trimmed.isEmpty()) "{$NAME_VAR}" else "{$trimmed}"
    }

    /**
     * 该图层可选字段：`extendedData` 键的**并集** + 保留变量 `name`。
     *
     * 按首次出现顺序去重——同一图层内字段顺序稳定，下拉框不会因要素遍历顺序抖动。
     * `name` 永远排第一（默认模板就是它）。
     */
    fun fieldsOf(features: List<MapFeature>): List<String> {
        val keys = LinkedHashSet<String>()
        keys.add(NAME_VAR)
        features.forEach { feature ->
            feature.extendedData.keys.forEach { key ->
                if (key.isNotBlank()) keys.add(key)
            }
        }
        return keys.toList()
    }

    /** 改模板：空白输入不生效（否则整层标注一起消失，用户不知道怎么回退）。 */
    fun withTemplate(spec: LabelSpec, raw: String): LabelSpec {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return spec
        return spec.copy(template = trimmed)
    }

    fun withTextSize(spec: LabelSpec, sp: Float): LabelSpec =
        spec.copy(textSizeSp = clampTextSize(sp))

    fun withColor(spec: LabelSpec, argb: Int): LabelSpec = spec.copy(color = argb)

    /** 描边开关：开 → 恢复默认宽度与白色；关 → 宽度 0（绘制侧以 `> 0` 判定）。 */
    fun withHalo(spec: LabelSpec, enabled: Boolean): LabelSpec =
        if (enabled) {
            spec.copy(haloWidth = DEFAULT_HALO_WIDTH_DP, haloColor = DEFAULT_HALO_COLOR)
        } else {
            spec.copy(haloWidth = 0f)
        }

    fun withBackground(spec: LabelSpec, mode: BackgroundMode): LabelSpec =
        spec.copy(background = backgroundArgb(mode))

    /**
     * 缩放区间：两端先收进 0~30，再保证 `min <= max`。
     *
     * 倒挂时**保留 max、把 min 拉到 max**——用户拖的是"最小级别"，若反过来会
     * 变成整层突然消失，比"最小级别被顶到最大"更难理解。
     */
    fun withZoomRange(spec: LabelSpec, minZoom: Float, maxZoom: Float): LabelSpec {
        val max = maxZoom.coerceIn(ZOOM_LIMIT_MIN, ZOOM_LIMIT_MAX)
        val min = minZoom.coerceIn(ZOOM_LIMIT_MIN, ZOOM_LIMIT_MAX)
        return spec.copy(minZoom = if (min > max) max else min, maxZoom = max)
    }

    fun withAlign(spec: LabelSpec, align: LabelAlign): LabelSpec = spec.copy(align = align)

    // ---------------------------------------------------------------- 段模型（r54b）

    /** 该配置当前生效的段字段（去空白、去空项）。非空 = 走段模型。 */
    fun activeFields(spec: LabelSpec): List<String> =
        spec.fields.map { it.trim() }.filter { it.isNotEmpty() }

    /** 是否处于"模板串"模式（没有任何段字段）。 */
    fun isTemplateMode(spec: LabelSpec): Boolean = activeFields(spec).isEmpty()

    /**
     * 改段数（1~4）。
     *
     * 字段列表跟着长度对齐：不足补空串、超出截断。首次从模板模式切到段模型时，
     * 把模板里**第一个变量**搬进第 1 段——用户原先设的 `{TBBH}` 不该因为
     * 点了一下"2 个字段"就消失（其余段留空，等他去选）。
     */
    fun withLabelCount(spec: LabelSpec, count: Int): LabelSpec {
        val n = count.coerceIn(LabelLayout.MIN_LABEL_COUNT, LabelLayout.MAX_LABEL_COUNT)
        val base = spec.fields.ifEmpty {
            // 模板模式 → 段模型：模板只有一个变量时正好搬到第一段；
            // 多变量/纯字面量（`{A}-{B}`、`地块`）搬不动，整体留空更诚实，
            // 不能把 `{A}-{B}` 硬塞成一段（那样会渲染成一整串而非两段）。
            val vars = LabelTemplate.parse(spec.template).variables
            if (vars.size == 1) listOf(vars.first()) else emptyList()
        }
        val resized = List(n) { index -> base.getOrElse(index) { "" } }
        return spec.copy(labelCount = n, fields = resized)
    }

    /** 设置第 [index] 段（0 基）的字段；越界不改（UI 不该出现，但防脏数据）。 */
    fun withField(spec: LabelSpec, index: Int, field: String): LabelSpec {
        if (index < 0 || index >= LabelLayout.MAX_LABEL_COUNT) return spec
        val n = spec.labelCount.coerceIn(LabelLayout.MIN_LABEL_COUNT, LabelLayout.MAX_LABEL_COUNT)
        val base = List(n) { i -> spec.fields.getOrElse(i) { "" } }.toMutableList()
        if (index >= base.size) return spec
        base[index] = field.trim()
        return spec.copy(fields = base, labelCount = n)
    }

    /**
     * 当前配置对应的档位 id：有档位用它，没有就用旧 zoom 区间映射。
     *
     * UI 只用来显示"哪一档被选中"，**不写回**配置 —— 用户没动比例就不该
     * 因为打开了一次设置页而被改精度（r54b 兼容第 9 条）。
     */
    fun tierIdOf(spec: LabelSpec, latitude: Double): String =
        spec.scaleTierId
            ?: ScaleTiers.mapLegacyZoom(spec.minZoom, spec.maxZoom, latitude)

    /**
     * 切档位：同时把 minZoom/maxZoom 同步成该档的等价区间。
     *
     * 为什么要同步：档位是新口径，但仍有代码（旧渲染路径、导出）读 zoom 区间；
     * 两套值不同步会出现"UI 显示村级、实际按另一区间画"的分裂。
     * 换算用当前纬度，与渲染期判定同一函数，误差只来自纬度变化。
     */
    fun withScaleTier(spec: LabelSpec, tierId: String, latitude: Double): LabelSpec {
        val tier = ScaleTiers.byId(tierId) ?: return spec
        val minZoom = tier.hiDenominator
            ?.let { ScaleRatio.zoomForDenominator(it, latitude).toFloat() }
            ?: ZOOM_LIMIT_MIN
        val maxZoom = tier.loDenominator
            ?.let { ScaleRatio.zoomForDenominator(it, latitude).toFloat() }
            ?: ZOOM_LIMIT_MAX
        return spec.copy(
            scaleTierId = tier.id,
            minZoom = minZoom.coerceIn(ZOOM_LIMIT_MIN, ZOOM_LIMIT_MAX),
            maxZoom = maxZoom.coerceIn(ZOOM_LIMIT_MIN, ZOOM_LIMIT_MAX),
        )
    }

    /** 保留变量名（要素名），与 [LabelRenderer.NAME_VARIABLE] 同源。 */
    private const val NAME_VAR = LabelRenderer.NAME_VARIABLE
}
