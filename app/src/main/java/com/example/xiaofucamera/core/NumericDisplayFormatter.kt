package com.example.xiaofucamera.core

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

/**
 * 属性字段数值展示格式化（v0.2.1 收尾批次第 1 件，展示层纯函数）。
 *
 * 批复契约：**double/float 展示层智能截断（一般 2 位小数，边界值保底），
 * 原始数据不动，文本字段不动**。
 *
 * 规则：
 * - 非数值串（DBF 文本字段）→ 原样返回，一个字符都不动；
 * - 科学计数法/普通小数 → 一般保留 2 位小数（HALF_UP），去无效尾零：
 *   `2.52000000000e+001` → `25.2`、`1.6820592286e+004` → `16820.59`；
 * - 整数值 → 不带小数尾零（`5` → `5`、`2.0` → `2`）；
 * - 零 → `0`（DBF 数值列常输出 `0.00000000000e+000`）；
 * - **边界值保底**：|v| ≥ 1e15 或（v ≠ 0 且 |v| < 1e-6）→ 原样返回，
 *   此时 2 位小数截断会产生严重的精度/有效数字损失，展示原始串最保真；
 * - null 由 UI 层处理（既有 `?: "—"` 语义），本函数只接 String。
 */
object NumericDisplayFormatter {

    fun format(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty()) return s
        val d = s.toDoubleOrNull() ?: return raw // 文本字段：原样（含原始空白形态）
        if (d.isNaN() || d.isInfinite()) return raw
        if (d == 0.0) return "0"
        if (abs(d) >= 1e15 || abs(d) < 1e-6) return raw // 边界值保底
        val rounded = BigDecimal.valueOf(d).setScale(2, RoundingMode.HALF_UP)
        return rounded.stripTrailingZeros().toPlainString()
    }
}
