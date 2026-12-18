package com.example.xiaofucamera.core.label

import java.util.Locale
import kotlin.math.ln

/**
 * 显示比例**档位**（r54b）。
 *
 * 为什么从自由滑块改成档位：r54 的 RangeSlider 允许用户拖出任意 zoom 区间，
 * 真机上既难对准（1080p 屏上 30 级只有 ~860px，一级不到 30px），也会造出
 * "1:857362100 ~ 1:0" 这种无法解读的区间。参考项目林地通的
 * `FeatureLayerLabelActivity` 用的是**固定六档**（见附录截图二），
 * 用户只选档、不输数，非法区间在数据层面就不可能存在。
 *
 * 档位用**比例尺分母**描述（1:N），因为现场人员看"1:2.5万"比看"zoom 14.6"直观。
 * 渲染时用 [contains] 判定当前比例尺落在哪档 —— 判定在**比例尺空间**做，
 * 与纬度严格一致（[ScaleRatio] 已按 cos(lat) 换算）。
 *
 * @param loDenominator 放大端上限（分母更小 = 更放大）；null = 不限
 * @param hiDenominator 缩小端下限（分母更大 = 更缩小）；null = 不限
 */
data class ScaleTier(
    val id: String,
    val name: String,
    val loDenominator: Double?,
    val hiDenominator: Double?,
) {

    /**
     * 该比例尺分母是否落在本档（**闭区间**：恰在端点算显示）。
     *
     * 闭区间是刻意选择：用户在 1:2.5万 这个档位上把地图缩到正好 1:2.5万 时，
     * 标注必须还在——开区间会让人以为"设了档位却消失"。
     *
     * 端点比较带 1e-9 的相对容差：档位 → zoom → 比例尺要经过 `log2`/`exp2`
     * 两条数学路径，末位必然有误差（实测反算回 24999.999999）。没有容差会把
     * 端点判成"小于下限"，正是最容易被现场当成 bug 报的那种。
     */
    fun contains(denominator: Double): Boolean {
        if (!denominator.isFinite() || denominator <= 0.0) return false
        loDenominator?.let {
            if (denominator < it * (1.0 - BOUNDARY_TOLERANCE)) return false
        }
        hiDenominator?.let {
            if (denominator > it * (1.0 + BOUNDARY_TOLERANCE)) return false
        }
        return true
    }

    /** 放大端文案：`1:2.5万` / `不限`。 */
    val loText: String get() = loDenominator?.let { ScaleTiers.formatDenominator(it) } ?: "不限"

    /** 缩小端文案：`1:25.0万` / `不限`。 */
    val hiText: String get() = hiDenominator?.let { ScaleTiers.formatDenominator(it) } ?: "不限"

    /** 状态行摘要：`村级 1:2.5万-1:25.0万`。 */
    fun summary(): String = if (id == ScaleTiers.ID_ALL) {
        "$name [不限-不限]"
    } else {
        "$name [$loText-$hiText]"
    }

    companion object {
        /** 端点比较的相对容差（见 [contains]）。 */
        const val BOUNDARY_TOLERANCE = 1e-9
    }
}

/**
 * 档位表（纯数据，改机构档只动这一张表）。
 *
 * **数值与林地通一致**（r54b 批复第 7 条）；名称保持"地块/村级/乡级/县级/市级"，
 * 若后续要换成我们自己的机构层级（林场/林班/小班…），只改 [TIERS] 里的
 * name + 两个分母即可 —— UI、渲染、单测都只认这张表，不需要另改代码。
 */
object ScaleTiers {

    /** 「不限」档：任何比例尺都显示。UI 里叫「保持显示」。 */
    const val ID_ALL = "ALL"

    /** 地块档：[不限, 1:5.0万] —— 只在放大状态下显示（小班/地块级细节）。 */
    const val ID_PLOT = "PLOT"

    const val ID_VILLAGE = "VILLAGE"
    const val ID_TOWNSHIP = "TOWNSHIP"
    const val ID_COUNTY = "COUNTY"
    const val ID_CITY = "CITY"

    /** 一万。 */
    private const val WAN = 10_000.0

    /**
     * 档位表，**顺序即 UI 显示顺序**（从最细到最粗）。
     *
     * 数值来源：林地通 `FeatureLayerLabelActivity` 的机构档（r54b 截图二）。
     */
    val TIERS: List<ScaleTier> = listOf(
        ScaleTier(ID_ALL, "保持显示", null, null),
        ScaleTier(ID_PLOT, "地块", null, 5.0 * WAN),
        ScaleTier(ID_VILLAGE, "村级", 2.5 * WAN, 25.0 * WAN),
        ScaleTier(ID_TOWNSHIP, "乡级", 10.0 * WAN, 50.0 * WAN),
        ScaleTier(ID_COUNTY, "县级", 25.0 * WAN, 100.0 * WAN),
        ScaleTier(ID_CITY, "市级", 50.0 * WAN, null),
    )

    /** 按 id 取档；未知 id / null → null（调用方回退 zoom 区间）。 */
    fun byId(id: String?): ScaleTier? = TIERS.firstOrNull { it.id == id }

    /** 默认档（「保持显示」）。 */
    fun all(): ScaleTier = TIERS.first { it.id == ID_ALL }

    /**
     * 旧滑块区间 → 最近档位 id（r54b 兼容第 9 条）。
     *
     * 口径：先把 zoom 两端换算成分母区间，再取区间的**几何中点**（比例尺是量级
     * 关系，线性中点会被大分母一端拽走），最后按 [nearestId] 找最近档。
     *
     * 滑块两端都顶到边（0~30）等价"完全不限"，直接给 [ID_ALL]：这是默认配置，
     * 不能因为打开一次设置页就把它变成某一档。
     */
    fun mapLegacyZoom(minZoom: Float, maxZoom: Float, latitude: Double): String {
        if (minZoom <= 0f && maxZoom >= 30f) return ID_ALL

        val loDen = ScaleRatio.denominator(maxZoom.toDouble(), latitude) // 放大端（分母小）
        val hiDen = ScaleRatio.denominator(minZoom.toDouble(), latitude) // 缩小端（分母大）
        if (!loDen.isFinite() || !hiDen.isFinite() || loDen <= 0.0 || hiDen <= 0.0) return ID_ALL

        return nearestId(kotlin.math.sqrt(loDen * hiDen))
    }

    /**
     * 分母（单点）→ 最近档位 id：比较到各档**对数中心**的距离。
     *
     * 为什么不用"落在区间内就算命中"：档位区间天然重叠（地块上限 5万 = 村级
     * 下限之上的区域，乡级/县级也有 2.5万 宽的公共段）。用命中判定会让最细的
     * 档在任何重叠段全胜，村级/乡级几乎永远选不到。改比较"离档位中心多远"，
     * 结果可解释（每个档有唯一代表点），也不会因为一个数字改动就跳档。
     *
     * 中心定义为分母的几何中点（对数轴中点）：
     * - 两端有限：`sqrt(lo*hi)`
     * - 只有一端（"不限"）：按半个数量级外推 —— 地块 `5万/√10`、市级 `50万×√10`
     *
     * 六档覆盖全部正分母，因此**不存在"没找到"的分支**；非法输入才回退 [ID_ALL]。
     */
    fun nearestId(denominator: Double): String {
        if (!denominator.isFinite() || denominator <= 0.0) return ID_ALL
        val logD = ln(denominator)

        var bestId = ID_ALL
        var bestDistance = Double.MAX_VALUE
        TIERS.forEach { tier ->
            val center = tier.centerDenominator() ?: return@forEach
            val distance = kotlin.math.abs(logD - ln(center))
            if (distance < bestDistance) {
                bestDistance = distance
                bestId = tier.id
            }
        }
        return bestId
    }

    /**
     * 比例尺分母的短文案：`1:2.5万` / `1:5000` / `1:1`。
     *
     * 万位保留一位小数——档位表本身就写成 `2.5万`/`25.0万`，保持一致；
     * 不四舍五入到整数位，否则 2.5万 会显示成 `1:3万`，与档位名对不上。
     */
    fun formatDenominator(denominator: Double): String {
        if (!denominator.isFinite() || denominator <= 0.0) return "1:1"
        return when {
            denominator >= WAN -> String.format(Locale.US, "1:%.1f万", denominator / WAN)
            denominator >= 1.0 -> "1:${denominator.toLong()}"
            else -> "1:1"
        }
    }

    /**
     * 该档的"代表分母"（对数轴中点），用于就近映射。
     *
     * 只在一端不限时按半个数量级外推：地块的上限 5万 之外还有无限远，
     * 若取 hi 本身当中心，会把 1:1 这种极放大也算成"就在中心附近"，
     * 与村级/乡级的中心拉不开距离。
     */
    private fun ScaleTier.centerDenominator(): Double? {
        val lo = loDenominator
        val hi = hiDenominator
        return when {
            lo != null && hi != null -> kotlin.math.sqrt(lo * hi)
            hi != null -> hi / HALF_DECADE
            lo != null -> lo * HALF_DECADE
            else -> null
        }
    }

    /**
     * "半个数量级"= √10 ≈ 3.162。
     *
     * 一端不限时用它外推档位中心：地块 `5万/3.162≈1.58万`、
     * 市级 `50万×3.162≈158万`，正好落在各自区间内靠中间的位置。
     */
    private val HALF_DECADE = kotlin.math.sqrt(10.0)
}
