package com.example.xiaofucamera.presentation.screen

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * D-A10-01 源码钉（decisions §2.43）：采集选层下拉可滚动。
 *
 * 缺陷：`CollectLayerDropdown` 的 Column 只设 `heightIn(max = 45.dp * 5)` 而没有 `verticalScroll`，
 * 可采层 >5（A10 实机 6 项）时第 6 项被裁且滑动无效。
 * 修复：保留 max 高度 + 追加 `verticalScroll(rememberScrollState())`。
 *
 * 本机无 Compose UI 测试依赖（无 Robolectric / compose-ui-test），沿用仓内
 * `Phase2SourcePinTest` 的源码钉手法：钉「两个 modifier 在同一 Column 链上并存」。
 */
class CollectLayerDropdownSourceTest {

    private fun read(rel: String): String {
        val candidates = listOf("src/main/java/com/example/xiaofucamera/$rel", "app/src/main/java/com/example/xiaofucamera/$rel")
        val f = candidates.map { File(it) }.firstOrNull { it.isFile }
            ?: error("源文件不在预期位置：$rel（cwd=${File(".").absolutePath}）")
        return f.readText()
    }

    private fun stripComments(src: String): String =
        src.replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
            .lineSequence().map { it.substringBefore("//") }.joinToString("\n")

    private val raw: String by lazy { read("presentation/screen/CollectToolbar.kt") }
    private val src: String by lazy { stripComments(raw) }

    /** 取 `fun CollectLayerDropdown(` 到下一个顶层声明（或文件尾）之间的源码。 */
    private fun dropdownRegion(): String {
        val start = src.indexOf("fun CollectLayerDropdown(")
        assertTrue("找不到 CollectLayerDropdown", start >= 0)
        val rest = src.substring(start)
        val next = Regex("\n(?:@Composable|fun |private fun |internal fun |data class )")
            .find(rest, startIndex = 1)
        return if (next == null) rest else rest.substring(0, next.range.first)
    }

    /** 取下拉里包住 options.forEach 的那个 Column 的 modifier 链（到 `) {` 为止）。 */
    private fun dropdownColumnChain(): String {
        val region = dropdownRegion()
        val col = region.indexOf("Column(")
        assertTrue("下拉内找不到 Column", col >= 0)
        val chainEnd = region.indexOf(") {", col)
        assertTrue("Column modifier 链没有闭合", chainEnd > col)
        return region.substring(col, chainEnd)
    }

    @Test
    fun `D-A10-01 下拉 Column 保留 max 5 行高度并加 verticalScroll`() {
        val chain = dropdownColumnChain()
        assertTrue("必须保留 heightIn(max = 45.dp * 5)（仍最多露 5 行）", chain.contains(".heightIn(max = 45.dp * 5)"))
        assertTrue("必须追加 verticalScroll(rememberScrollState())", chain.contains(".verticalScroll(rememberScrollState())"))
        // 顺序：heightIn 在前、verticalScroll 在后（先定 max 视口高度再滚）
        val heightIdx = chain.indexOf(".heightIn(max = 45.dp * 5)")
        val scrollIdx = chain.indexOf(".verticalScroll(rememberScrollState())")
        assertTrue("verticalScroll 应在 heightIn 之后", scrollIdx > heightIdx)
        // 两个 import 必须齐（缺一个编译不过，源码钉顺便钉死）
        assertTrue(raw.contains("import androidx.compose.foundation.verticalScroll"))
        assertTrue(raw.contains("import androidx.compose.foundation.rememberScrollState"))
        // 下拉本体仍逐项渲染 options（不是截断列表）
        val region = dropdownRegion()
        assertTrue(region.contains("options.forEach { option ->"))
        assertTrue(region.contains(".height(45.dp)"))
    }

    @Test
    fun `D-A10-01 防回退 文件内每处 45dp 5 行上限都必须带滚动`() {
        // 通用护栏：以后若再写同款 heightIn(max = 45.dp * N) 下拉，漏 verticalScroll 直接红
        val regex = Regex(".heightIn\\(max = 45\\.dp \\* \\d+\\)")
        val matches = regex.findAll(src).toList()
        assertTrue("应至少有一处下拉高度上限", matches.isNotEmpty())
        for (m in matches) {
            val tail = src.substring(m.range.last + 1).take(400)
            val chainEnd = tail.indexOf(") {").let { if (it < 0) tail.length else it }
            val chain = tail.substring(0, chainEnd)
            assertTrue(
                "heightIn(max = 45.dp * N) 所在 Column 链必须有 verticalScroll：…${tail.take(120)}",
                chain.contains(".verticalScroll("),
            )
        }
    }
}
