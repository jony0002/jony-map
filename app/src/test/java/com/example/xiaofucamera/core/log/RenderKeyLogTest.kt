package com.example.xiaofucamera.core.log

import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.8.13（R51）：AR 渲染关键量化行落 FieldLog 的回归闸门。
 *
 * 背景：12-18 d102 实测手机端 logcat 拔线约 45s 后停写，`平均=` / `AR 环投影` 只走
 * logcat → T1/T2 好解快转段无量化行只能记「证据不足」。本补丁把这些关键行改走
 * [RenderKeyLog]：**同一文本**同时写 logcat 与 FieldLog，拔线（logcat 丢/抛错）
 * 不影响 FieldLog 取证。
 *
 * 钉住三件事：
 * 1. 同源：两路收到同一 tag、同一字符串，逐字节相同；
 * 2. 拔线：logcat 侧抛异常时 FieldLog 侧照写；
 * 3. 源码闸门：`平均=` / `AR 环投影` / `AR 环未绘制` / `AR 环解析失败` 等关键行
 *    必须走 `RenderKeyLog.i(`，不得残留只写 logcat 的裸 `Log.i`。
 */
class RenderKeyLogTest {

    @After
    fun restoreSinks() {
        RenderKeyLog.resetForTest()
    }

    // ---------- 1. 同源 ----------

    @Test
    fun `同一文本同时写logcat与FieldLog_tag固定XC_Render`() {
        val logcat = mutableListOf<Pair<String, String>>()
        val field = mutableListOf<Pair<String, String>>()
        RenderKeyLog.logcatSink = { tag, message -> logcat += tag to message }
        RenderKeyLog.fieldSink = { tag, message -> field += tag to message }

        val msg = "AR 环投影：视锥内顶点=12 画面内=8 | 平均=AVERAGED n=20 散布=0.0°/0cm"
        RenderKeyLog.i(msg)

        assertEquals(listOf("XC_Render" to msg), logcat)
        assertEquals("FieldLog 必须收到与 logcat 完全相同的文本", logcat, field)
    }

    @Test
    fun `连续关键行逐条原样落盘_不拼接不吞行`() {
        val field = mutableListOf<String>()
        RenderKeyLog.logcatSink = { _, _ -> }
        RenderKeyLog.fieldSink = { _, message -> field += message }

        val lines = listOf(
            "图斑渲染：段数=0 最近=9米 方位=45 相对=+10",
            "AR 环投影：视锥内顶点=8 画面内=8 | 平均=WARMING n=2 散布=2.3°/0cm",
            "AR 环未绘制：姿态首帧未到（传感器无有效数据）",
            "标记渲染：原点=视锥内 距离=9m 方位=右前30° 屏幕=(320,480)"
        )
        lines.forEach { RenderKeyLog.i(it) }
        assertEquals(lines, field)
    }

    // ---------- 2. 拔线不影响取证 ----------

    @Test
    fun `logcat侧抛异常时FieldLog仍落盘_拔线不丢取证`() {
        val field = mutableListOf<String>()
        RenderKeyLog.logcatSink = { _, _ -> throw IllegalStateException("logcat 已停写（拔线后系统回收）") }
        RenderKeyLog.fieldSink = { _, message -> field += message }

        val msg = "AR 环投影：视锥内顶点=8 画面内=6 | 平均=AVERAGED n=20 散布=0.0°/0cm"
        RenderKeyLog.i(msg)

        assertEquals("logcat 失败不得影响 FieldLog 落盘", listOf(msg), field)
    }

    @Test
    fun `logcat与FieldLog都失败时i不向调用方抛异常`() {
        RenderKeyLog.logcatSink = { _, _ -> throw RuntimeException("logcat") }
        RenderKeyLog.fieldSink = { _, _ -> throw RuntimeException("field") }
        RenderKeyLog.i("任何关键行")  // 不抛即通过（渲染循环不能被日志拖死）
    }

    // ---------- 3. 源码闸门：关键行走 RenderKeyLog.i ----------

    private fun sourceRoot(): File =
        listOf(
            File("src/main/java/com/example/xiaofucamera"),
            File("app/src/main/java/com/example/xiaofucamera")
        ).firstOrNull { it.isDirectory }
            ?: error("找不到主源码目录，测试工作目录异常：${File("").absolutePath}")

    private fun codeOf(path: String): String =
        sourceRoot().resolve(path).readText().replace("\r\n", "\n")

    /** 关键行必须在 `RenderKeyLog.i(` 的第一参数位置，且调用窗口内保留原同源拼装变量。 */
    private fun assertWired(
        src: String,
        marker: String,
        mustContain: List<String> = emptyList(),
        direct: Boolean = true
    ) {
        val idx = src.indexOf(marker)
        assertTrue("关键行不存在：$marker", idx >= 0)
        val before = src.substring(maxOf(0, idx - 200), idx).trimEnd()
        val ok = if (direct) {
            // 单行调用：marker 紧跟 `RenderKeyLog.i("`；多行调用：marker 前是 `RenderKeyLog.i(` + 换行缩进 + 引号
            val flat = before.replace(Regex("\\s+"), " ")
            flat.endsWith("RenderKeyLog.i( \"") || flat.endsWith("RenderKeyLog.i(\"")
        } else {
            before.contains("RenderKeyLog.i(")
        }
        assertTrue(
            "关键行「$marker」必须走 RenderKeyLog.i（同一文本双写），实际前文尾部=…${before.takeLast(60)}",
            ok
        )
        val window = src.substring(idx, minOf(src.length, idx + 1200))
        mustContain.forEach { token ->
            assertTrue("关键行「$marker」的调用窗口必须保留 $token（同源拼装）", window.contains(token))
        }
    }

    @Test
    fun `平均与AR环投影关键行全部走RenderKeyLog`() {
        val overlay = codeOf("presentation/screen/ArSpotOverlay.kt")
        // 两条 AR 环投影都必须带 avgText（平均=）与 calText（校准偏移），不能丢
        assertWired(overlay, "AR 环投影：视锥内顶点=\${viewPoints.size}（环被裁空或全在相机背后）", listOf("avgText", "calText"))
        assertWired(overlay, "AR 环投影：视锥内顶点=\${viewPoints.size} 画面内=\$inView", listOf("avgText", "calText"))
        assertWired(overlay, "图斑渲染：段数=0 最近=")
        assertWired(overlay, "AR 环未绘制：\$reason")
        assertWired(overlay, "标记渲染：\$line")
        // 残留检查：这些关键行不得再出现「裸 logcat 调用」形式（Log.i("XC_Render", "AR 环投影…") 等）
        assertFalse(
            "AR 环投影不得残留裸 logcat 调用",
            Regex("""Log\.[iwed]\(\s*"XC_Render",\s*"AR 环投影""").containsMatchIn(overlay)
        )
        assertFalse(
            "图斑渲染不得残留裸 logcat 调用",
            Regex("""Log\.[iwed]\(\s*"XC_Render",\s*"图斑渲染""").containsMatchIn(overlay)
        )
    }

    @Test
    fun `AR环解析与未选中与开关关闭关键行走RenderKeyLog`() {
        val nav = codeOf("presentation/navigation/AppNavHost.kt")
        assertWired(nav, "AR 环：无选中图斑（不绘制）")
        // 解析失败/正常两种文案在同一个 if 表达式里作为 RenderKeyLog.i 的唯一参数
        assertTrue(
            "AR 环解析/形态日志必须整段走 RenderKeyLog.i",
            nav.contains("RenderKeyLog.i(\n                        if (shape == null) {")
        )
        assertWired(nav, "AR 环解析失败：layer=\${selection.packName}", direct = false)
        assertTrue(nav.contains("RenderKeyLog.i("))
        assertFalse("AppNavHost 不得残留只写 logcat 的 AR 环日志", nav.contains("Log.i(\"XC_Render\""))

        val camera = codeOf("presentation/screen/CameraScreen.kt")
        assertWired(camera, "AR 开关关闭：不绘制、不跑投影循环")
    }

    @Test
    fun `RenderKeyLog自身先logcat后FieldLog且同一message变量`() {
        val src = codeOf("core/log/RenderKeyLog.kt")
        val fn = src.substringAfter("fun i(message: String)").substringBefore("internal fun resetForTest")
        val idxLogcat = fn.indexOf("logcatSink(TAG, message)")
        val idxField = fn.indexOf("fieldSink(TAG, message)")
        assertTrue("必须调用 logcatSink(TAG, message) 与 fieldSink(TAG, message)（实际 $idxLogcat/$idxField）", idxLogcat >= 0 && idxField > idxLogcat)
        assertFalse("不得对两路各自重新拼文本（必须同一 message）", fn.contains("format("))
        val body = src.substringAfter("object RenderKeyLog")
        assertTrue("默认 logcat sink 走 Log.i", body.contains("Log.i(tag, message)"))
        assertTrue("默认 FieldLog sink 走 FieldLog.write", body.contains("FieldLog.write(tag, message)"))
    }
}
