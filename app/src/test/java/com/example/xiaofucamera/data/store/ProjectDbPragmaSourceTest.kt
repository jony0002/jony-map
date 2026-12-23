package com.example.xiaofucamera.data.store

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * PRAGMA 纪律源码钉（12-23 真机 V-Fallback 趟产出，d011 探针 T8 铁证背书）：
 *
 * **华为框架拒收 PRAGMA-via-execSQL**——`execSQL("PRAGMA busy_timeout=30000")` 直接抛
 * `unknown error (Sqlite code 0 SQLITE_OK): Queries can be performed using SQLiteDatabase
 * query or rawQuery methods only`（模拟器上全过，真机一炸就炸在打开主库第一步）。
 * 修复后 ProjectDb 的 PRAGMA 全部走 rawQuery。
 *
 * 本测试扫描 ProjectDb.kt 源码，钉住两条纪律：
 * 1. 任何 `execSQL` 调用不得携带 PRAGMA（正则钉 `execSQL("PRAGMA` 及变体）；
 * 2. 每处 `rawQuery("PRAGMA` 必须同行 `.use {` 关闭 cursor（泄漏即报）。
 *
 * 为什么钉源码而不是行为：JVM 单测没有真 SQLiteDatabase（android.jar 是 stub），
 * 「华为拒收」这个行为在本机不可复现——只有源码形态是可机检的不变量。
 */
class ProjectDbPragmaSourceTest {

    private val source: String by lazy {
        // 单测工作目录 = 模块目录（app/），仓库内定位不受 CI 布局影响
        val candidates = listOf(
            "src/main/java/com/example/xiaofucamera/data/store/ProjectDb.kt",
            "app/src/main/java/com/example/xiaofucamera/data/store/ProjectDb.kt",
        )
        val file = candidates.map { File(it) }.firstOrNull { it.isFile }
            ?: error("ProjectDb.kt 不在预期位置（candidates=$candidates；cwd=${File(".").absolutePath}）")
        file.readText()
    }

    @Test
    fun `PRAGMA 不得走 execSQL（华为拒收，d011 T8 铁证）`() {
        val offenders = source.lineSequence()
            .withIndex()
            .filter { (_, line) ->
                Regex("""execSQL\s*\(\s*"(PRAGMA|pragma)""").containsMatchIn(line)
            }
            .toList()
        assertTrue(
            "ProjectDb.kt 发现 execSQL-PRAGMA（华为真机会炸）：\n" +
                offenders.joinToString("\n") { (idx, line) -> "  L${idx + 1}: ${line.trim()}" } +
                "\n修复：改走 rawQuery(...).use { it.moveToFirst() }",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `rawQuery-PRAGMA 必须关闭 cursor（同行 use）`() {
        val offenders = source.lineSequence()
            .withIndex()
            .filter { (_, line) ->
                Regex("""rawQuery\s*\(\s*"PRAGMA""").containsMatchIn(line) && !line.contains(".use")
            }
            .toList()
        assertTrue(
            "rawQuery(\"PRAGMA …\") 未在同一行 .use 关闭 cursor：\n" +
                offenders.joinToString("\n") { (idx, line) -> "  L${idx + 1}: ${line.trim()}" } +
                "\n修复：rawQuery(\"PRAGMA …\", null).use { it.moveToFirst() }",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `PRAGMA 基线仍在（防修复漂移——ProjectDb 打开序列必须保留 PRAGMA 段）`() {
        // 本测试与上一条共同构成「PRAGMA 只能 rawQuery 且不缺失」的双向钉：
        // 只禁 execSQL 不够——有人可能把 PRAGMA 整段删掉（busy_timeout 不设 = 并发写等待消失）。
        val pragmaCount = Regex("""rawQuery\s*\(\s*"PRAGMA""").findAll(source).count()
        assertTrue(
            "ProjectDb 打开序列的 PRAGMA 段消失（busy_timeout/foreign_keys/journal_mode 基线，定稿 §2）",
            pragmaCount >= 4,
        )
    }
}
