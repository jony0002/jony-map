package com.example.xiaofucamera.core.label

import com.example.xiaofucamera.domain.model.LabelAlign
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 段模型的排版几何（r54b，r54d 修正 2 段口径）。
 *
 * 布局规则：1 段单行 / 2 段同行 A—B / 3 段 1 上 2 下 / 4 段两行两列。
 * 这些用例盯的是"少画一段""行距算错""块没居中""2 段又变回上下"这类在真机上只表现为
 * "标注歪了一点"、极难靠肉眼发现的问题。
 */
class LabelLayoutTest {

    // ---- 分行 ----

    @Test
    fun oneSegmentIsSingleRow() {
        assertEquals(listOf(listOf("A")), LabelLayout.rowsOf(listOf("A")))
    }

    @Test
    fun twoSegmentsShareOneRow() {
        // r54d：2 段是并列读数，同行用破折号连接（A—B），不再上下堆叠
        assertEquals(
            listOf(listOf("A", "B")),
            LabelLayout.rowsOf(listOf("A", "B")),
        )
    }

    @Test
    fun twoSegmentRowProducesDashJoinedSlots() {
        // 分行后必须真的落成"A—B"三个槽位，而不是两段各占一行
        val rows = LabelLayout.rowsOf(listOf("A", "B"))
        assertEquals(1, rows.size)
        assertEquals(
            listOf("A", LabelLayout.SEGMENT_SEPARATOR, "B"),
            LabelLayout.rowSlots(rows[0]),
        )
    }

    @Test
    fun threeSegmentsPutOneOnTopAndTwoBelow() {
        // 分子分母式：A 独占第一行，B、C 并排第二行
        assertEquals(
            listOf(listOf("A"), listOf("B", "C")),
            LabelLayout.rowsOf(listOf("A", "B", "C")),
        )
    }

    @Test
    fun fourSegmentsFormTwoByTwo() {
        assertEquals(
            listOf(listOf("A", "B"), listOf("C", "D")),
            LabelLayout.rowsOf(listOf("A", "B", "C", "D")),
        )
    }

    @Test
    fun moreThanFourSegmentsKeepsOnlyTheFirstFour() {
        // UI 只允许 1~4 段，这是对脏数据的兜底：宁可少画，不能把第 5 段挤进第一行
        assertEquals(
            listOf(listOf("A", "B"), listOf("C", "D")),
            LabelLayout.rowsOf(listOf("A", "B", "C", "D", "E")),
        )
    }

    @Test
    fun emptyInputProducesNoRows() {
        assertTrue(LabelLayout.rowsOf(emptyList()).isEmpty())
    }

    @Test
    fun rowsKeepOriginalOrder() {
        // 分行不能重排：3 段时如果按长度排序，短的会跑到上面去
        val rows = LabelLayout.rowsOf(listOf("一", "二", "三"))
        assertEquals(listOf("一"), rows[0])
        assertEquals(listOf("二", "三"), rows[1])
    }

    // ---- 宽度 ----

    @Test
    fun rowWidthAddsGapsBetweenSegmentsOnly() {
        // 3 段宽 10/20/30，间隔 2 → 10 + 2 + 20 + 2 + 30 = 64
        assertEquals(64f, LabelLayout.rowWidth(listOf(10f, 20f, 30f), 2f), 1e-4f)
    }

    @Test
    fun singleSegmentHasNoGap() {
        assertEquals(10f, LabelLayout.rowWidth(listOf(10f), 2f), 1e-4f)
    }

    @Test
    fun negativeGapIsTreatedAsZero() {
        // 防御：density 计算异常时 gap 可能为负，负间隔会把文字叠在一起
        assertEquals(30f, LabelLayout.rowWidth(listOf(10f, 20f), -5f), 1e-4f)
    }

    @Test
    fun blockWidthIsTheWidestRow() {
        // 4 段两行两列：不能取四段之和，否则块被撑成单行宽度，两行都往中间缩
        assertEquals(50f, LabelLayout.blockWidth(listOf(50f, 30f)), 1e-4f)
        assertEquals(30f, LabelLayout.blockWidth(listOf(20f, 30f)), 1e-4f)
        assertEquals(0f, LabelLayout.blockWidth(emptyList()), 1e-4f)
    }

    // ---- 高度与居中 ----

    @Test
    fun lineHeightIsFontHeightTimesSpacing() {
        // 字高 20、行距 1.15 → 23
        assertEquals(23f, LabelLayout.lineHeight(20f), 1e-4f)
    }

    @Test
    fun blockHeightIsRowCountTimesLineHeight() {
        // 3 段 = 2 行 → 2 × 23
        assertEquals(46f, LabelLayout.blockHeight(2, 20f), 1e-4f)
        assertEquals(0f, LabelLayout.blockHeight(0, 20f), 1e-4f)
    }

    // 垂直定位在 `LabelOffset`（r54b 改动四）：块顶边由"锚点/要素本体 + 写死间隙"决定，
    // 不在这里算 —— 原先的"整块居中于锚点"已被改动四覆盖。

    // ---- 行对齐 ----

    @Test
    fun centeredRowIsNudgedToMiddleOfBlock() {
        // 块宽 50、行宽 30 → 左边多 10
        assertEquals(15f, LabelLayout.rowLeft(5f, 50f, 30f, LabelAlign.CENTER), 1e-4f)
    }

    @Test
    fun leftAlignedRowStartsAtBlockLeft() {
        // 左对齐时短行**不能**居中，否则短行被推到右边，与"左对齐"语义相反
        assertEquals(5f, LabelLayout.rowLeft(5f, 50f, 30f, LabelAlign.LEFT), 1e-4f)
    }

    @Test
    fun rowBaselineSitsBelowRowTopByAscent() {
        // 行顶 80、第 1 行（索引 0）、ascent = -18 → 基线 98
        assertEquals(98f, LabelLayout.rowBaseline(80f, 0, 23f, -18f), 1e-4f)
        // 第 2 行再下移一个行高 → 121
        assertEquals(121f, LabelLayout.rowBaseline(80f, 1, 23f, -18f), 1e-4f)
    }

    // ---- 分隔符槽位（r54c） ----

    @Test
    fun singleSegmentRowHasNoSeparator() {
        assertEquals(listOf("A"), LabelLayout.rowSlots(listOf("A")))
    }

    @Test
    fun twoSegmentRowIsJoinedBySeparator() {
        // 同一行的两个字段必须被破折号连成"一个读数"
        assertEquals(
            listOf("A", LabelLayout.SEGMENT_SEPARATOR, "B"),
            LabelLayout.rowSlots(listOf("A", "B")),
        )
    }

    @Test
    fun separatorIsOnlyInsertedBetweenSegments() {
        // 三段的行走一遍：不能出现"A——B——C"这种两端多出来的分隔符
        val slots = LabelLayout.rowSlots(listOf("A", "B", "C"))
        assertEquals(listOf("A", "—", "B", "—", "C"), slots)
        assertEquals(2, slots.count { it == LabelLayout.SEGMENT_SEPARATOR })
    }

    @Test
    fun emptySegmentsAreSkippedWithoutLeavingSeparators() {
        // 属性值为空的段不画字，也不能留下孤立分隔符（"A——B" 比少画一个字更像 bug）
        assertEquals(
            listOf("A", LabelLayout.SEGMENT_SEPARATOR, "B"),
            LabelLayout.rowSlots(listOf("A", "", "B")),
        )
        assertEquals(listOf("A"), LabelLayout.rowSlots(listOf("", "A", "")))
        assertEquals(emptyList<String>(), LabelLayout.rowSlots(listOf("", "")))
    }

    @Test
    fun separatorWidthCountsIntoRowWidth() {
        // 槽位宽度 = 两段 + 一个分隔符 + 两处空隙：10 + 6 + 12 + 4×2 = 36
        // （分隔符不占宽度时这里是 26，块会窄一截，破折号压在下一段上）
        assertEquals(36f, LabelLayout.rowWidth(listOf(10f, 6f, 12f), 4f), 1e-4f)
    }

    // ---- 行间分隔线（r54c 3 段 → r54e 扩到 4 段） ----

    @Test
    fun dividerOnlyForTwoRowLayouts() {
        // 凡上下两行就画线：3 段（1 上 2 下）与 4 段（两行两列）都有线；
        // 单行布局（1 段、2 段同行）没有线。
        assertTrue(LabelLayout.hasRowDivider(listOf("A", "B", "C")))
        assertTrue(LabelLayout.hasRowDivider(listOf("A", "B", "C", "D")))
        assertTrue(!LabelLayout.hasRowDivider(listOf("A", "B")))
        assertTrue(!LabelLayout.hasRowDivider(listOf("A")))
        assertTrue(!LabelLayout.hasRowDivider(emptyList()))
    }

    @Test
    fun dividerFollowsRowsOfSoLayoutAndLineNeverDiverge() {
        // 分隔线判定与折行同源（都走 rowsOf）：段数变了不会一处改、一处忘。
        // 5 段是脏数据兜底（只取前 4），同样是两行，因此也有线。
        listOf(
            listOf("A"),
            listOf("A", "B"),
            listOf("A", "B", "C"),
            listOf("A", "B", "C", "D"),
            listOf("A", "B", "C", "D", "E"),
        ).forEach { texts ->
            assertEquals(
                "段数=${texts.size} 时线判定应与折行一致",
                LabelLayout.rowsOf(texts).size >= 2,
                LabelLayout.hasRowDivider(texts),
            )
        }
    }

    @Test
    fun fourSegmentRowsAreBothDashJoinedUnderOneDivider() {
        // 4 段的实际观感：上行 `A—B`、下行 `C—D`，一条线横在中间
        val rows = LabelLayout.rowsOf(listOf("A", "B", "C", "D"))
        assertEquals(listOf("A", "—", "B"), LabelLayout.rowSlots(rows[0]))
        assertEquals(listOf("C", "—", "D"), LabelLayout.rowSlots(rows[1]))
        assertTrue(LabelLayout.hasRowDivider(listOf("A", "B", "C", "D")))
    }
}
