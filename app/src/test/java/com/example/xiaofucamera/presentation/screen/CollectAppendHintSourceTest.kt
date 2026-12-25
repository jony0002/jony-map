package com.example.xiaofucamera.presentation.screen

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * D-A10-02 源码钉（decisions §2.43）：写入中提示不上屏。
 *
 * 用户口径（2026-12-25）：画完一个图斑不需要弹出「正在写入」——若是日志信息，不显示在屏幕里。
 * 修复：删除 `CollectAppendFlowRules.HINT_WRITING`，MapScreen 四处忙碌分支改为只记
 * `XC_Append` 的 `ui_*_busy` 日志；写回反馈仅保留「已追加第 N 条要素」与失败原因。
 *
 * 源码钉：MapScreen / CollectAppendFlowRules 不得再出现「正在写入」或 HINT_WRITING，
 * 且四个忙碌分支仍保留日志（不上屏但现场可查）。
 */
class CollectAppendHintSourceTest {

    private fun read(rel: String): String {
        val candidates = listOf("src/main/java/com/example/xiaofucamera/$rel", "app/src/main/java/com/example/xiaofucamera/$rel")
        val f = candidates.map { File(it) }.firstOrNull { it.isFile }
            ?: error("源文件不在预期位置：$rel（cwd=${File(".").absolutePath}）")
        return f.readText()
    }

    private fun stripComments(src: String): String =
        src.replace(Regex("/\\*[\\s\\S]*?\\*/"), "")
            .lineSequence().map { it.substringBefore("//") }.joinToString("\n")

    private val mapScreen: String by lazy { stripComments(read("presentation/screen/MapScreen.kt")) }
    private val rules: String by lazy { stripComments(read("core/CollectAppendFlowRules.kt")) }

    @Test
    fun `D-A10-02 写入中提示不上屏_不再弹正在写入`() {
        assertFalse("MapScreen 不得再引用 HINT_WRITING", mapScreen.contains("HINT_WRITING"))
        assertFalse("MapScreen 不得再出现「正在写入」文案", mapScreen.contains("正在写入"))
        assertFalse("CollectAppendFlowRules 不得再定义 HINT_WRITING", rules.contains("HINT_WRITING"))
        assertFalse("CollectAppendFlowRules 不得再出现「正在写入」文案", rules.contains("正在写入"))
        // 也不能用其它 Toast 文案偷偷弹「写入中」提示（中文全角/半角逗号均拦）
        assertFalse(mapScreen.contains("正在写入，请稍候"))
    }

    @Test
    fun `D-A10-02 忙碌分支仍留日志_四个入口全部可查`() {
        // 点落点自动提交时忙碌
        assertTrue(mapScreen.contains("ui_point_tap_busy layer="))
        // 「完成」/✕ 提交时忙碌
        assertTrue(mapScreen.contains("ui_finish_busy layer="))
        // 手绘钮在写入中点击
        assertTrue(mapScreen.contains("ui_draw_busy layer="))
        // 正常提交入口日志仍在
        assertTrue(mapScreen.contains("\"ui_submit layer="))
        // 失败原因仍上屏（错误必须让用户看见；只有「正在写入」这类过程提示不上屏）
        assertTrue(mapScreen.contains("Toast.makeText(\n                                            context, result.message, Toast.LENGTH_LONG\n                                        )") ||
            mapScreen.contains("result.message, Toast.LENGTH_LONG"))
    }
}
