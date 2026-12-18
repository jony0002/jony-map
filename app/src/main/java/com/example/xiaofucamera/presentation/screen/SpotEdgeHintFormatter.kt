package com.example.xiaofucamera.presentation.screen

import java.util.Locale

/**
 * 0.6.3（⑨）：图斑贴边提示文案格式化（纯函数，单测锚点）。
 *
 * 背景（⑧，1.4X 现场抱怨"度数代编号"）：v0.3.9（`4dd7bda`）引入的模板
 * `"图斑 %d° · %s · %s"` 第一个槽位一直是**绝对方位角**——编号从未接过线
 * （`SpotEdgeHint` 连 label 字段都没有）。本对象把格式化抽成纯 JVM 函数，
 * 让"编号接进提示"这件事可以被单测钉住。
 *
 * 排版两版（设计文档 §2，用户比选）：
 * - **甲（推荐）**：`图斑 油茶17 · 152° · 9m · 往右转 134°` —— 直接回应"是哪个图斑"；
 *   度数与转向语相邻，"往哪转"读数链连续。
 * - **乙**：`图斑 152° · 油茶17 · 9m · 往右转 134°` —— 与 0.3.9 以来格式前缀一致，
 *   老用户视觉零迁移。
 *
 * fallback（两版同）：`label == null` → 维持现行旧格式 `"图斑 %d° · %s · %s"`。
 * 不显示"编号缺失"占位符：既不撒谎（不冒充别的值）也不添噪（不加文案位）。
 */
object SpotEdgeHintFormatter {

    /**
     * 甲/乙比选开关：`true` = 甲（编号在前，0.6.3⑨ 推荐默认）；`false` = 乙（度数在前）。
     * ⚠️ 这是**唯一**排版决策点——现场文案出问题先查这里，不要去翻 Canvas 渲染层。
     */
    const val LABEL_FIRST: Boolean = true

    /** 编号显示上限：超过 16 字符截断（186k 样例 BEIZHU 有长值，不截会破版）。 */
    private const val MAX_LABEL_CHARS: Int = 16

    /**
     * 超长编号截断：>16 字符 → 前 15 字符 + `…`（总长仍 16）。
     * 截断规则由单测钉死（设计文档 §4.4）。
     */
    fun truncateLabel(label: String): String =
        if (label.length > MAX_LABEL_CHARS) {
            label.take(MAX_LABEL_CHARS - 1) + "…"
        } else {
            label
        }

    /**
     * @param label 图斑编号（显示口径，= `SelectedSpot.spotId`）；`null` = 未取到 → 旧格式
     * @param bearingDeg 最近顶点绝对方位角（度，0..359）；调用方沿用现行 `toInt()` 截断口径
     * @param distText 距离文案（调用方已格式化，如 `"9m"` / `"距离未知"`）
     * @param dirText 转向文案（调用方已格式化，如 `"往右转 134°"`）
     * @param labelFirst 排版开关；默认取 [LABEL_FIRST]（甲/乙比选点）
     */
    fun format(
        label: String?,
        bearingDeg: Int,
        distText: String,
        dirText: String,
        labelFirst: Boolean = LABEL_FIRST
    ): String {
        if (label == null) {
            // fallback：与 0.3.9 以来现行格式**逐位一致**（回归锚，单测 §4.1）
            return String.format(Locale.ROOT, "图斑 %d° · %s · %s", bearingDeg, distText, dirText)
        }
        val l = truncateLabel(label)
        return if (labelFirst) {
            String.format(Locale.ROOT, "图斑 %s · %d° · %s · %s", l, bearingDeg, distText, dirText)
        } else {
            String.format(Locale.ROOT, "图斑 %d° · %s · %s · %s", bearingDeg, l, distText, dirText)
        }
    }
}
