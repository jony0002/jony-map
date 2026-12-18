package com.example.xiaofucamera.presentation.screen

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 0.6.3（⑨）：贴边提示编号格式化单测（设计文档 §4，纯 JVM）。
 *
 * 回归锚是第 1 条：`label == null` 必须与 0.3.9 以来现行格式**逐位一致**——
 * 这是 fallback 不撒谎不添噪的机器证明。
 */
class SpotEdgeHintFormatterTest {

    // 1. fallback：label == null → 旧格式逐位一致（回归锚）
    @Test
    fun nullLabel_fallsBackToLegacyFormat() {
        assertEquals(
            "图斑 152° · 9m · 往右转 134°",
            SpotEdgeHintFormatter.format(null, 152, "9m", "往右转 134°")
        )
        // 距离未知 / 身后偏右等旁支文案同样走旧格式
        assertEquals(
            "图斑 23° · 距离未知 · 身后偏右",
            SpotEdgeHintFormatter.format(null, 23, "距离未知", "身后偏右")
        )
    }

    // 2. 甲版（编号在前，默认）
    @Test
    fun labelFirst_layout() {
        assertEquals(
            "图斑 油茶17 · 152° · 9m · 往右转 134°",
            SpotEdgeHintFormatter.format("油茶17", 152, "9m", "往右转 134°", labelFirst = true)
        )
    }

    // 3. 乙版（度数在前）
    @Test
    fun bearingFirst_layout() {
        assertEquals(
            "图斑 152° · 油茶17 · 9m · 往右转 134°",
            SpotEdgeHintFormatter.format("油茶17", 152, "9m", "往右转 134°", labelFirst = false)
        )
    }

    // 4. 截断：17 字符 → 前 15 + …（总长 16，规则钉死）
    @Test
    fun longLabel_truncatedTo15PlusEllipsis() {
        val seventeen = "ABCDEFGHIJKLMNO" + "PQ" // 17 字符
        assertEquals(17, seventeen.length)
        val cut = SpotEdgeHintFormatter.truncateLabel(seventeen)
        assertEquals("ABCDEFGHIJKLMNO…", cut)
        assertEquals(16, cut.length)
        // 两版排版对截断后的编号一致生效
        assertEquals(
            "图斑 $cut · 1° · 9m · 正前方",
            SpotEdgeHintFormatter.format(seventeen, 1, "9m", "正前方", labelFirst = true)
        )
    }

    // 5. bearing 边界：0 与 359 原样进文案（调用方 toInt() 截断口径不变，Formatter 不再加工）
    @Test
    fun bearingBoundaries_passThrough() {
        assertEquals(
            "图斑 X · 0° · 9m · 正前方",
            SpotEdgeHintFormatter.format("X", 0, "9m", "正前方", labelFirst = true)
        )
        assertEquals(
            "图斑 X · 359° · 9m · 往左转 3°",
            SpotEdgeHintFormatter.format("X", 359, "9m", "往左转 3°", labelFirst = true)
        )
    }

    // 6. Locale.ROOT：数字无千分位逗号（编号含数字混排不受 locale 影响）
    @Test
    fun localeRoot_noGroupingSeparators() {
        val out = SpotEdgeHintFormatter.format("G0123-2026", 152, "9m", "往右转 134°", labelFirst = true)
        assertEquals("图斑 G0123-2026 · 152° · 9m · 往右转 134°", out)
        // 编号本身含长数字段：不允许被格式化成 1,234 之类
        val numeric = SpotEdgeHintFormatter.format("1234567", 8, "9m", "正前方", labelFirst = false)
        assertEquals("图斑 8° · 1234567 · 9m · 正前方", numeric)
    }
}
