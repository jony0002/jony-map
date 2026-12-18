package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 华为原图备份规则单测（v0.2.3 批复，hwbk 方案 B）。
 *
 * 变异验证要点：如果把 [HwbkBackupRules.isBackup] 的 `startsWith(".")` 去掉，
 * `isBackup_普通照片返回false` 必须 FAILED——普通 jpg 不能被当备份删掉。
 */
class HwbkBackupRulesTest {

    // ---- isBackup ----

    @Test
    fun `isBackup_华为备份形态返回true`() {
        assertTrue(HwbkBackupRules.isBackup(".JONY_2026-10-23-08-34-15-303.jpg.hwbk"))
        assertTrue(HwbkBackupRules.isBackup(".a.jpg.HWBK")) // 大小写不敏感
    }

    @Test
    fun `isBackup_普通照片返回false`() {
        assertFalse(HwbkBackupRules.isBackup("JONY_2026-10-23-08-34-15-303.jpg"))
        assertFalse(HwbkBackupRules.isBackup("174_原图.jpg"))
    }

    @Test
    fun `isBackup_无点前缀返回false`() {
        // 关键回归：备份必须点开头；不带点的 .hwbk 后缀文件不是华为备份形态
        assertFalse(HwbkBackupRules.isBackup("JONY_2026-10-23-08-34-15-303.jpg.hwbk"))
    }

    // ---- originalNameOf ----

    @Test
    fun `originalNameOf_去掉点前缀与hwbk后缀`() {
        assertEquals(
            "JONY_2026-10-23-08-34-15-303.jpg",
            HwbkBackupRules.originalNameOf(".JONY_2026-10-23-08-34-15-303.jpg.hwbk")
        )
    }

    @Test
    fun `originalNameOf_非备份原样返回`() {
        assertEquals("a.jpg", HwbkBackupRules.originalNameOf("a.jpg"))
    }

    // ---- capturedAtOf ----

    @Test
    fun `capturedAtOf_解析归档命名里的时间戳`() {
        val expected = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss-SSS", Locale.CHINA)
            .parse("2026-10-23-08-34-15-303")!!.time
        assertEquals(
            expected,
            HwbkBackupRules.capturedAtOf(".JONY_2026-10-23-08-34-15-303.jpg.hwbk")
        )
    }

    @Test
    fun `capturedAtOf_文件名无时间戳返回null`() {
        assertNull(HwbkBackupRules.capturedAtOf(".IMG_0001.jpg.hwbk"))
    }

    @Test
    fun `capturedAtOf_非法日期返回null`() {
        // 2026-13-45 不是合法日期：isLenient=false 必须拒绝，不能静默滚到下一年
        assertNull(HwbkBackupRules.capturedAtOf(".X_2026-13-45-99-99-99-999.jpg.hwbk"))
    }

    // ---- displayTimeOf ----

    @Test
    fun `displayTimeOf_文件名时间优先于mtime`() {
        val expected = SimpleDateFormat("yyyy-MM-dd-HH-mm-ss-SSS", Locale.CHINA)
            .parse("2026-10-26-08-02-34-166")!!.time
        assertEquals(
            expected,
            HwbkBackupRules.displayTimeOf(".JONY_2026-10-26-08-02-34-166.jpg.hwbk", 111L)
        )
    }

    @Test
    fun `displayTimeOf_无时间戳时回退mtime`() {
        assertEquals(999L, HwbkBackupRules.displayTimeOf(".weird.hwbk", 999L))
    }

    // ---- formatSize ----

    @Test
    fun `formatSize_分档展示`() {
        assertEquals("512 B", HwbkBackupRules.formatSize(512))
        assertEquals("1.0 KB", HwbkBackupRules.formatSize(1024))
        assertEquals("1.0 MB", HwbkBackupRules.formatSize(1024L * 1024))
        assertEquals("1.00 GB", HwbkBackupRules.formatSize(1024L * 1024 * 1024))
    }

    // ---- summary ----

    @Test
    fun `summary_空清单说明未发现`() {
        assertEquals("未发现备份", HwbkBackupRules.summary(0, 0))
    }

    @Test
    fun `summary_非空给出个数与总体积`() {
        assertEquals("2 个 · 2.0 MB", HwbkBackupRules.summary(2, 2L * 1024 * 1024))
    }

    // ---- selectedPaths ----

    @Test
    fun `selectedPaths_只返回清单内且被勾选的`() {
        val all = listOf("/a/.x.jpg.hwbk", "/b/.y.jpg.hwbk")
        assertEquals(
            listOf("/b/.y.jpg.hwbk"),
            HwbkBackupRules.selectedPaths(all, setOf("/b/.y.jpg.hwbk", "/etc/passwd"))
        )
    }

    @Test
    fun `selectedPaths_空勾选不删任何东西`() {
        assertTrue(HwbkBackupRules.selectedPaths(listOf("/a/.x.jpg.hwbk"), emptySet()).isEmpty())
    }
}
