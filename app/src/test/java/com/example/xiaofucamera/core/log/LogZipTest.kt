package com.example.xiaofucamera.core.log

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/**
 * 日志打包（12-06 补充包任务 4）。
 *
 * 打包唯一容易错的是**条目名**：不带 `logs/` 前缀，解压出来几十个文件全摊在根目录，
 * 现场分不清哪个是哪天的。这里锁住条目名与内容往返。
 */
class LogZipTest {

    private fun unzip(bytes: ByteArray): Map<String, String> {
        val out = LinkedHashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                out[entry.name] = zip.readBytes().toString(Charsets.UTF_8)
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return out
    }

    @Test
    fun `条目名带 logs 前缀且内容往返一致`() {
        val entries = listOf(
            FieldLogFormat.zipEntryName("field_20261206.log") to
                "# FOV 校验 结论=FOV 已排除\n".toByteArray(Charsets.UTF_8),
            FieldLogFormat.zipEntryName("ar_sync_20261206.csv") to
                "time_iso,mode\n2026-12-06 10:00:00.000,GYRO\n".toByteArray(Charsets.UTF_8)
        )
        val out = ByteArrayOutputStream()
        LogZip.writeTo(out, entries)
        val restored = unzip(out.toByteArray())
        assertEquals(2, restored.size)
        assertTrue(restored.containsKey("logs/field_20261206.log"))
        assertTrue(restored.containsKey("logs/ar_sync_20261206.csv"))
        assertTrue(restored["logs/field_20261206.log"]!!.contains("FOV 校验"))
        assertTrue(restored["logs/ar_sync_20261206.csv"]!!.contains("time_iso,mode"))
    }

    @Test
    fun `中文内容不乱码`() {
        val text = "会话标记：SESSION_START 标签=A向\n"
        val out = ByteArrayOutputStream()
        LogZip.writeTo(
            out,
            listOf(FieldLogFormat.zipEntryName("field_20261206.log") to text.toByteArray(Charsets.UTF_8))
        )
        val restored = unzip(out.toByteArray())
        assertEquals(text, restored["logs/field_20261206.log"])
    }

    @Test
    fun `空包也能生成并带说明文件`() {
        val out = ByteArrayOutputStream()
        LogZip.writeTo(
            out,
            listOf(LogZip.EMPTY_NOTE_NAME to LogZip.EMPTY_NOTE_TEXT.toByteArray(Charsets.UTF_8))
        )
        val restored = unzip(out.toByteArray())
        assertEquals(1, restored.size)
        assertTrue(restored.containsKey("logs/README.txt"))
        assertTrue("空包要能解释为什么空", restored["logs/README.txt"]!!.contains("日志目录为空"))
    }

    @Test
    fun `重复打包逐字节相同`() {
        val entries = listOf(
            FieldLogFormat.zipEntryName("field_20261206.log") to "a\n".toByteArray(Charsets.UTF_8)
        )
        val a = ByteArrayOutputStream().also { LogZip.writeTo(it, entries) }.toByteArray()
        val b = ByteArrayOutputStream().also { LogZip.writeTo(it, entries) }.toByteArray()
        // 条目时间戳固定，同一批内容重复导出应完全一致（便于比对"有没有新内容"）
        assertTrue(a.contentEquals(b))
    }
}
