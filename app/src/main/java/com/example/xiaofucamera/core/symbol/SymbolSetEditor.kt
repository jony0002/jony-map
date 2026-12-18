package com.example.xiaofucamera.core.symbol

import com.example.xiaofucamera.domain.model.SymbolRenderType
import com.example.xiaofucamera.domain.model.SymbolSet
import com.example.xiaofucamera.domain.model.SymbolStyle
import com.example.xiaofucamera.domain.model.UniqueValueStyle

/**
 * 唯一值分类的**纯逻辑**（r55c）。
 *
 * 与 [SymbolEditor] 同一条纪律：UI 只调这里产出的新 [SymbolSet]，不自己 `copy`。
 *
 * 几条容易写错、错了又不会崩的规则都在这里被钉住：
 * - **换字段必须清表**：旧表的值是旧字段的取值，留着只会"看起来配了、实际一条都不命中"；
 * - **选"请选择"（不分类）不清表**：用户只是想临时回到单一符号，切回来还在；
 * - **添加所有唯一值幂等**：已配过的值保留用户改好的样式，重跑一次不会把配色刷掉；
 * - **只按行数设上限**（r55d）：超过 500 行不批量添加；"字段取值全不重复"不再拦人。
 */
object SymbolSetEditor {

    /** 只换默认符号（唯一值表原样保留）。 */
    fun withDefaultStyle(set: SymbolSet, style: SymbolStyle): SymbolSet =
        set.copy(defaultStyle = style)

    /**
     * 换分类字段。
     *
     * @param field null/空白 = 「请选择（不分类）」：renderType 回 SIMPLE，`valueStyles` 保留
     */
    fun withUniqueField(set: SymbolSet, field: String?): SymbolSet {
        val next = field?.takeIf { it.isNotBlank() }
        if (next == null) {
            return set.copy(renderType = SymbolRenderType.SIMPLE, uniqueField = null)
        }
        if (next == set.uniqueField) {
            // 同一字段重选：已配的表仍然有效，不能清
            return if (set.renderType == SymbolRenderType.UNIQUE) set else set.copy(renderType = SymbolRenderType.UNIQUE)
        }
        return set.copy(
            renderType = SymbolRenderType.UNIQUE,
            uniqueField = next,
            // 值来自旧字段，跨字段一律作废
            valueStyles = emptyList(),
        )
    }

    /** 某值是否已在表里。 */
    fun containsValue(set: SymbolSet, value: String): Boolean =
        set.valueStyles.any { it.value == value }

    /** 改某一行的样式；值不存在时**不新增**（新增走 [addValue]，避免拼错值建出幽灵行）。 */
    fun withValueStyle(set: SymbolSet, value: String, style: SymbolStyle): SymbolSet =
        set.copy(
            valueStyles = set.valueStyles.map {
                if (it.value == value) it.copy(style = style) else it
            }
        )

    /** 改某一行的显示名；空白名合法（图例里退回值本身）。 */
    fun withValueName(set: SymbolSet, value: String, name: String): SymbolSet =
        set.copy(
            valueStyles = set.valueStyles.map {
                if (it.value == value) it.copy(name = name) else it
            }
        )

    /**
     * 追加单个值。已存在则**原样返回**（保留用户已改的样式与名称）。
     *
     * @return 是否真的新增了（UI 用它决定要不要提示"已存在"）
     */
    fun addValue(set: SymbolSet, value: String, style: SymbolStyle): Pair<SymbolSet, Boolean> {
        if (containsValue(set, value)) return set to false
        return set.copy(valueStyles = set.valueStyles + UniqueValueStyle(value = value, style = style)) to true
    }

    /**
     * 把一批值追加进表：已存在跳过，新值按**行号**取调色板颜色（[SymbolPalette]）。
     *
     * 颜色按"新值在最终表里的序号"取而不是"本批序号"：分两次添加时，
     * 第二次的首色不会与第一次撞色。
     *
     * `values` 里每个值只出现一次（[UniqueValueCollector.values] 已去重）。
     * **唯一一道拦截是行数上限**（r55d）：超过 [UniqueValueGuard.MAX_VALUES] 直接返回原 set ——
     * 与 UI 的禁用是同一判据的两道保险，UI 被绕过（配置从别处拷来、以后加了别的入口）
     * 时，这里也不会把几万行灌进配置文件。
     *
     * r55d 起**不再因"全不重复"提前返回**：那只是统计特征，不是拒绝理由（见 [UniqueFieldVerdict]）。
     */
    fun addAllValues(set: SymbolSet, values: List<String>): SymbolSet {
        if (values.size > UniqueValueGuard.MAX_VALUES) return set
        var out = set
        values.forEach { value ->
            if (!containsValue(out, value)) {
                val style = SymbolPalette.tint(set.defaultStyle, out.valueStyles.size)
                out = out.copy(valueStyles = out.valueStyles + UniqueValueStyle(value = value, style = style))
            }
        }
        return out
    }

    /** 删一行（值不存在时原样返回）。 */
    fun removeValue(set: SymbolSet, value: String): SymbolSet =
        set.copy(valueStyles = set.valueStyles.filterNot { it.value == value })

    /** 清空整表（字段选择保留）。 */
    fun clearValues(set: SymbolSet): SymbolSet = set.copy(valueStyles = emptyList())
}

/**
 * 「添加所有唯一值」的守卫（r55c 立、r55d 放宽）。
 *
 * 判定**有优先级**，不是几个并列条件：
 * 1. 值数 > [UniqueValueGuard.MAX_VALUES]（500）→ [UniqueFieldVerdict.TOO_MANY]：**拦截**；
 * 2. 值数 <= 1 → [UniqueFieldVerdict.SINGLE_VALUE]：提示，仍可加；
 * 3. 值数 > [UniqueValueGuard.WARN_VALUES]（64）→ [UniqueFieldVerdict.MANY]：确认后加；
 * 4. 其余 → [UniqueFieldVerdict.OK]：直接加。
 *
 * **r55d 为什么把"全不重复"从拦截降级为提示**：r55c 把"每个要素取值都不同"的字段
 * 整条禁掉，可现场那份几百图斑的图层，唯一值字段恰恰是最想按行配色的（每块地一个
 * 编号，配色就是给人认的）。"每行都不同等于没分类"只是**统计意义**上的判断，
 * 不能替用户否掉真实诉求——放行后它照样是 ≤500 行，代价与普通字段一样。
 * 于是改成按**行数**决定拦不拦（500 行是内存与可读性的边界），
 * "全不重复"只作为一句说明（[UniqueFieldCheck.everyValueUnique]），不再拦人。
 *
 * 500 这条线怎么来的：分类表每行一个 [UniqueValueStyle]（值 + 名称 + 样式对象），
 * 500 行在真机上仍是几十 KB 量级，绘制与落盘都不吃力；按现场几百图斑的规模，
 * 恰好覆盖"全部分类"的正常诉求，又不至于被人手滑灌进几万行。
 */
enum class UniqueFieldVerdict {
    OK,
    SINGLE_VALUE,
    MANY,
    TOO_MANY,
}

/** 一次字段体检的结果（UI 直接读，不再自己算阈值）。 */
data class UniqueFieldCheck(
    val valueCount: Int,
    val featureCount: Int,
    val verdict: UniqueFieldVerdict,
    /**
     * 每个要素的取值都不同（值数 ≥ 要素数 **且** 没有任何取值重复）。
     *
     * 只影响文案，不再影响能否添加（r55d）：真正的拦截只看 [UniqueValueGuard.MAX_VALUES]。
     * 为什么还要看 maxFrequency 而不是只比两个数（r55c 真机踩到）：`A/B/C/C` 这种
     * 4 要素 4 取值但确实有重复的字段，只比数量会被误判成"全不重复"。
     */
    val everyValueUnique: Boolean = false,
) {
    /** 「添加所有唯一值」是否可用。只有量级越界才拦。 */
    val canAddAll: Boolean get() = verdict != UniqueFieldVerdict.TOO_MANY

    /** 是否该先弹确认（行数偏多，但还能加）。 */
    val needsConfirm: Boolean get() = verdict == UniqueFieldVerdict.MANY
}

object UniqueValueGuard {

    /** 超过这个行数就提醒：64 行已是屏幕翻十屏的量，再多分类表自己就没人看得懂。 */
    const val WARN_VALUES = 64

    /** 超过这个行数**直接拦截**：再往上加，配置体积与内存都不划算，改用逐个添加。 */
    const val MAX_VALUES = 500

    /**
     * @param maxFrequency 该字段出现次数最多的取值的次数；不传 = Int.MAX_VALUE
     *   （即"不判全不重复"）。它**只影响提示文案**，不影响是否放行（r55d）。
     */
    fun evaluate(
        valueCount: Int,
        featureCount: Int,
        maxFrequency: Int = Int.MAX_VALUE,
    ): UniqueFieldCheck {
        val everyUnique = featureCount > 0 && valueCount >= featureCount && maxFrequency <= 1
        val verdict = when {
            valueCount > MAX_VALUES -> UniqueFieldVerdict.TOO_MANY
            valueCount <= 1 -> UniqueFieldVerdict.SINGLE_VALUE
            valueCount > WARN_VALUES -> UniqueFieldVerdict.MANY
            else -> UniqueFieldVerdict.OK
        }
        return UniqueFieldCheck(
            valueCount = valueCount,
            featureCount = featureCount,
            verdict = verdict,
            everyValueUnique = everyUnique,
        )
    }
}

/**
 * 分类色的来源：默认符号的**一份拷贝**，只换颜色，不换尺寸/线型/图标。
 *
 * 为什么自动配色而不是全用默认符号：添加完 8 类还是同一个颜色，用户第一眼
 * 看不出"分类生效了没有"，只能逐行去改——分类符号最核心的价值（一眼区分）
 * 就丢了。调色板取的是在卫星影像上区分度高、又不与常见标注色（红/黑/白）撞的色相。
 */
object SymbolPalette {

    /** 12 色循环；顺序本身有意义（相邻色差别最大），不要随手重排。 */
    val COLORS: IntArray = intArrayOf(
        0xFF1E88E5.toInt(), // 蓝
        0xFFE53935.toInt(), // 红
        0xFF43A047.toInt(), // 绿
        0xFFFB8C00.toInt(), // 橙
        0xFF8E24AA.toInt(), // 紫
        0xFF00ACC1.toInt(), // 青
        0xFFD81B60.toInt(), // 玫红
        0xFF6D4C41.toInt(), // 棕
        0xFF7CB342.toInt(), // 黄绿
        0xFF3949AB.toInt(), // 靛
        0xFFFDD835.toInt(), // 黄
        0xFF546E7A.toInt(), // 蓝灰
    )

    fun colorAt(index: Int): Int = COLORS[((index % COLORS.size) + COLORS.size) % COLORS.size]

    /**
     * 给默认符号换一身分类色。
     *
     * 面填充保留半透明（0x33）：不透明填充会把底图影像整块盖住，分类色反而
     * 看不出底下是什么地块。点描边（白）不动——它是把点从图斑里拎出来的那圈。
     */
    fun tint(style: SymbolStyle, index: Int): SymbolStyle {
        val color = colorAt(index)
        return style.copy(
            polygonBorderColor = color,
            polygonFillColor = (color and 0x00FFFFFF) or 0x33000000,
            lineColor = color,
            pointFillColor = color,
        )
    }
}

/**
 * 按字段收集唯一值（r55c）：**首次出现顺序**去重，缺键与空串同归 `""`。
 *
 * 顺序按要素顺序而不是字典序：外业图层的要素顺序通常就是地类表的自然顺序，
 * 排过序反而让人找不到自己刚加的那一类。
 */
object UniqueValueCollector {

    /**
     * 一次遍历拿到"值表 + 最热取值出现次数"。
     *
     * 两件事必须同一遍算：[values] 给批量添加用，[maxFrequency] 给"是否真的全不重复"
     * 判定用（见 [UniqueValueGuard]）；分两遍扫几万要素纯属浪费，且两遍之间若数据
     * 变化还会得出互相矛盾的结论。
     */
    data class FieldStats(val values: List<String>, val maxFrequency: Int)

    fun stats(
        features: List<com.example.xiaofucamera.domain.model.MapFeature>,
        field: String,
    ): FieldStats {
        if (field.isBlank()) return FieldStats(emptyList(), 0)
        val order = LinkedHashSet<String>()
        val counts = HashMap<String, Int>()
        features.forEach { f ->
            val v = f.extendedData[field] ?: ""
            order.add(v)
            counts[v] = (counts[v] ?: 0) + 1
        }
        return FieldStats(order.toList(), counts.values.maxOrNull() ?: 0)
    }

    fun values(features: List<com.example.xiaofucamera.domain.model.MapFeature>, field: String): List<String> =
        stats(features, field).values
}

/** 图例里的一行：值 → 显示名 → 符号（**同一份 SymbolStyle**，不另存一套颜色）。 */
data class LegendItem(
    val value: String,
    val label: String,
    val style: SymbolStyle,
)

object SymbolLegend {

    /** 空值的显示文案：直接空着会让人以为图例漏了一行。 */
    const val EMPTY_LABEL = "（空）"

    /**
     * 图例内容 = 唯一值表**按用户配置的顺序**。
     *
     * 不从要素现算：图例要能回答"我配的这一类长什么样"，配置里删掉的值
     * 不该还挂在图例上；反过来配置里还没出现在当前视口的值也要能看到。
     */
    fun items(set: SymbolSet): List<LegendItem> =
        set.valueStyles.map { row ->
            LegendItem(
                value = row.value,
                label = row.name.ifBlank { row.value.ifBlank { EMPTY_LABEL } },
                style = row.style,
            )
        }
}
