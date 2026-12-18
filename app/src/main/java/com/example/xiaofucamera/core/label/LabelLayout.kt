package com.example.xiaofucamera.core.label

import com.example.xiaofucamera.domain.model.LabelAlign

/**
 * 标注段模型 → 多行排版的**纯几何**（r54b，无 Android 依赖）。
 *
 * 段数布局（r54d 用户裁定修正 2 段口径）：
 * ```
 * 1 段：A
 * 2 段：A—B             （同行，破折号连接；空值段跳过）
 * 3 段：A / B—C          （1 上 2 下，两行之间画分隔线）
 * 4 段：A—B / C—D        （两行两列，同样画分隔线）
 * ```
 * 分隔线口径（r54e）：**凡上下两行就画一条**，同行内用破折号连；单行无线。
 *
 * 2 段原为上下堆叠，真机上看像两处独立读数，也白占一行高度；按现场裁定改成同行：
 * 2 段本来就是一组并列读数，不是分子分母。
 * 超过 4 段只取前 4（UI 只允许 1~4，这里是对脏数据的兜底）。
 *
 * 为什么宽度从外面传：文字宽度要 `Paint.measureText`，那是 Android API。
 * 这里只吃"数值"，才能在 JVM 单测里把"块居中""行居中""基线"逐条钉住。
 */
object LabelLayout {

    /** 段数下限（与 UI 的四个 chip 对齐，没有 0 段）。 */
    const val MIN_LABEL_COUNT = 1

    /** 段数上限（对应 4 段 = 两行两列）。 */
    const val MAX_LABEL_COUNT = 4

    /** 同一行内两段之间的空隙（dp）。太挤会让 `{A}-{B}` 变成 `{A}-{B}` 糊在一起。 */
    const val SEGMENT_GAP_DP = 4f

    /**
     * 同一行相邻两段之间的**分隔符**（r54c 用户裁定）。
     *
     * 原来是纯空隙（视觉上像两个不相干的数字），现场读 `0 0` 会以为是两处独立标注；
     * 用破折号连起来才是"一个读数"。分隔符与段共用画笔与字号，跟着对齐口径走。
     */
    const val SEGMENT_SEPARATOR = "—"

    /**
     * 行距倍数（相对字高）。
     *
     * 1.15 是"两行字之间刚好不粘、又不散"的经验值：1.0 会上下贴死，
     * 1.5 会让 3 段标注虚得像两处独立标注。
     */
    const val LINE_SPACING = 1.15f

    /**
     * 分行：把 texts 按段数规则折成"行 × 该行的段"。
     *
     * 空输入返回空列表（调用方跳过该要素）；返回结构保持 texts 的原始顺序，
     * 不会丢段也不会重排——这一点被单测锁定。
     */
    fun rowsOf(texts: List<String>): List<List<String>> {
        if (texts.isEmpty()) return emptyList()
        return when (texts.size) {
            1 -> listOf(texts)
            // 2 段（r54d）：同行并列，绘制时用 SEGMENT_SEPARATOR 连成 `A—B`
            2 -> listOf(texts)
            // 3 段：1 上 2 下（分子分母式）
            3 -> listOf(texts.subList(0, 1).toList(), texts.subList(1, 3).toList())
            // 4 段（及脏数据 >4，取前 4）：两行两列
            else -> listOf(
                texts.subList(0, 2).toList(),
                texts.subList(2, 4).toList(),
            )
        }
    }

    /** 一行的宽度：各段宽之和 + 段间空隙。 */
    fun rowWidth(segmentWidths: List<Float>, gapPx: Float): Float {
        if (segmentWidths.isEmpty()) return 0f
        val gap = gapPx.coerceAtLeast(0f)
        var sum = 0f
        segmentWidths.forEach { sum += it }
        return sum + gap * (segmentWidths.size - 1)
    }

    /**
     * 把一行的各段展开成**绘制槽位**：段与段之间插一个 [SEGMENT_SEPARATOR]
     * （r54c）。宽度计算、绘制循环都按槽位走，分隔符自然跟着对齐口径居中。
     *
     * 空串段（属性值为空）**整体跳过**：留着它只会多出一段空隙和一个孤立的分隔符
     * （`A——B` 这种），比少画一个字符更像 bug。
     */
    fun rowSlots(row: List<String>, separator: String = SEGMENT_SEPARATOR): List<String> {
        val visible = row.filter { it.isNotEmpty() }
        if (visible.size <= 1) return visible
        val slots = ArrayList<String>(visible.size * 2 - 1)
        visible.forEachIndexed { index, text ->
            if (index > 0) slots += separator
            slots += text
        }
        return slots
    }

    /**
     * 是否画行间分隔线（r54c 起，r54e 扩到 4 段）。
     *
     * 规则统一成一句话：**凡上下两行布局就画一条分隔线**（3 段、4 段），
     * 同行内字段用 [SEGMENT_SEPARATOR] 连接，所以单行（1 段/2 段）没有线。
     * 线色跟文字本色走（不写死颜色），换本色时线跟着换。
     *
     * 判定直接复用 [rowsOf]，不另写段数条件 —— 布局怎么折行，线就怎么画，
     * 两处口径不会漂。原实现写死 `texts.size == 3`，4 段两行之间没有线，
     * 用户看着像"分子分母之间缺一道"，实为规则缺口。
     */
    fun hasRowDivider(texts: List<String>): Boolean = rowsOf(texts).size >= 2

    /**
     * 整块宽度 = 最宽的一行。
     *
     * 注意不能取"所有段宽之和"：4 段两行两列时那会把块撑成单行的宽度，
     * 导致两行都往中间缩、看着像没对齐。
     */
    fun blockWidth(rowWidths: List<Float>): Float = rowWidths.maxOrNull() ?: 0f

    /** 行高 = 字高 × [LINE_SPACING]。 */
    fun lineHeight(fontHeightPx: Float): Float = fontHeightPx * LINE_SPACING

    /** 整块高度 = 行数 × 行高。 */
    fun blockHeight(rowCount: Int, fontHeightPx: Float): Float {
        if (rowCount <= 0) return 0f
        return rowCount * lineHeight(fontHeightPx)
    }

    /**
     * 行左边界：CENTER 把该行在块内居中；LEFT 一律贴块左边。
     *
     * 左对齐时**不做** `blockLeft + (blockWidth - rowWidth)/2` —— 那样短行会
     * 被推到右边，与"左对齐"的语义正好相反。
     */
    fun rowLeft(blockLeftPx: Float, blockWidthPx: Float, rowWidthPx: Float, align: LabelAlign): Float =
        if (align == LabelAlign.LEFT) {
            blockLeftPx
        } else {
            blockLeftPx + (blockWidthPx - rowWidthPx) / 2f
        }

    /**
     * 行基线：行顶 + 行号×行高，再减 ascent（ascent 是负数，等于加字高）。
     *
     * 用 `fontMetrics.ascent` 而不是硬编码 0.8 倍字高：不同字体、不同
     * `textSize` 下 ascent/descent 比例是变的，硬编码会让中文与数字基线不齐。
     */
    fun rowBaseline(blockTopPx: Float, rowIndex: Int, lineHeightPx: Float, ascentPx: Float): Float =
        blockTopPx + rowIndex * lineHeightPx - ascentPx
}
