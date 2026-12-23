package com.example.xiaofucamera.data.store

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * SQLite 3.22 兼容源码钉（V-1 真机 LYA-AL00 / Android 10 / API 29 实证，12-23）：
 *
 * Android 10 系统自带 SQLite 3.22，**不支持 UPSERT**（`ON CONFLICT ... DO UPDATE` 需 ≥3.24）
 * 与 `RETURNING`（≥3.35）等新语法——真机上主库导入直接抛
 * `near "ON": syntax error (Sqlite code 1 SQLITE_ERROR)`。
 *
 * 纪律：data/store 层 SQL 只用 SQLite 3.22 可执行的写法（如 `INSERT OR REPLACE`）。
 * 本测试扫描 ProjectDb.kt 的非注释代码，钉住 ON CONFLICT / RETURNING / DROP COLUMN 不得出现。
 */
class ProjectDbSqlCompatSourceTest {

    private val rawSource: String by lazy {
        val candidates = listOf(
            "src/main/java/com/example/xiaofucamera/data/store/ProjectDb.kt",
            "app/src/main/java/com/example/xiaofucamera/data/store/ProjectDb.kt",
        )
        val file = candidates.map { File(it) }.firstOrNull { it.isFile }
            ?: error("ProjectDb.kt 不在预期位置（candidates=$candidates；cwd=${File(".").absolutePath}）")
        file.readText()
    }

    /** 去掉 // 行注释后的代码行（注释里可以提 ON CONFLICT 解释原因，不算违规）。 */
    private fun codeLines(): List<Pair<Int, String>> =
        rawSource.lineSequence().withIndex()
            .map { (idx, line) -> (idx + 1) to line.substringBefore("//") }
            .filter { it.second.isNotBlank() }
            .toList()

    @Test
    fun `不得使用 UPSERT（ON CONFLICT DO UPDATE）——A10 SQLite 3_22 不支持`() {
        val offenders = codeLines().filter { (_, line) ->
            Regex("""ON\s+CONFLICT""", RegexOption.IGNORE_CASE).containsMatchIn(line)
        }
        assertTrue(
            "ProjectDb.kt 出现 UPSERT（A10/API29 真机 near \"ON\" syntax error）：\n" +
                offenders.joinToString("\n") { (n, line) -> "  L$n: ${line.trim()}" } +
                "\n修复：改 INSERT OR REPLACE（主键表语义等价）",
            offenders.isEmpty(),
        )
    }

    @Test
    fun `vacuumInto 必须有 A10 兼容兜底（SQLite 3_22 无 VACUUM INTO）`() {
        assertTrue(
            "vacuumInto 缺 sqlite_version 版本门（A10 3.22 会 near \"INTO\" syntax error）",
            rawSource.contains("sqlite_version()"),
        )
        assertTrue(
            "vacuumInto 缺 checkpoint 兜底（A10 文件级拷贝路径）",
            rawSource.contains("wal_checkpoint(TRUNCATE)"),
        )
    }

    @Test
    fun `不得使用 RETURNING 或 DROP COLUMN——高于 SQLite 3_22`() {
        val offenders = codeLines().filter { (_, line) ->
            Regex("""\bRETURNING\b|\bDROP\s+COLUMN\b""", RegexOption.IGNORE_CASE).containsMatchIn(line)
        }
        assertTrue(
            "ProjectDb.kt 出现 SQLite>3.22 语法：\n" +
                offenders.joinToString("\n") { (n, line) -> "  L$n: ${line.trim()}" },
            offenders.isEmpty(),
        )
    }
}
