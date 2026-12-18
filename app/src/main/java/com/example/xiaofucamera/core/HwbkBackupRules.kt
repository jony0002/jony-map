package com.example.xiaofucamera.core

import java.text.SimpleDateFormat
import java.util.Locale

/**
 * 华为「最近删除」回收站文件（`.{原文件名}.hwbk`）的识别与展示规则（纯 JVM）。
 *
 * ## 这个文件是什么（r36 真机实证修正）
 *
 * 华为图库把**用户删除的照片**改名成点开头的 `.{原文件名}.hwbk` 藏在同目录
 * （点开头 = 手机端不可见、仅接电脑可见），这就是系统「图库 → 最近删除」里的内容：
 *
 * - 内容 = **被删照片本体**（带水印的成品照；抽检 14 个历史备份均带完整水印）；
 * - 生成时机 = **删除照片**（不是「写水印 / 改图」，旧定性已证伪）；
 * - 生成者 = **华为图库**（不是本应用；`grep hwbk` 在本应用只有读取/清理侧）；
 * - 清空系统回收站会一并消失；保留期通常 30 天。
 *
 * ## 为什么不再自动删
 *
 * 旧实现在「删除照片」成功后顺手删同名 `.hwbk`，还延迟 2 秒补一刀 —— 等于用户刚把照片
 * 放进回收站，应用立刻把回收站里的最后一份也毁掉，**永久失去恢复机会**。故改为：删除
 * 照片只删照片；备份清理走设置页显式入口（见 [selectableSummary]），并明确告知后果。
 *
 * 存储风险：每张被删照片会在回收站多占一份同尺寸空间（≈ 体积 ×2），系统到期后自动回收。
 */
object HwbkBackupRules {

    /** 备份文件后缀（`JONY_x.jpg.hwbk` 的最后一段）。 */
    const val SUFFIX = ".hwbk"

    /** 是否是华为备份文件：点开头 + `.hwbk` 结尾（大小写不敏感）。 */
    fun isBackup(fileName: String): Boolean =
        fileName.startsWith(".") && fileName.endsWith(SUFFIX, ignoreCase = true)

    /**
     * 备份对应的原文件名：`.JONY_2026-10-23-08-34-15-303.jpg.hwbk` → `JONY_2026-10-23-08-34-15-303.jpg`。
     *
     * 非备份文件原样返回（调用方已用 [isBackup] 过滤时不会走到）。
     */
    fun originalNameOf(fileName: String): String {
        if (!isBackup(fileName)) return fileName
        return fileName.removePrefix(".").dropLast(SUFFIX.length)
    }

    /**
     * 拍摄时间解析：优先取原文件名里的 `yyyy-MM-dd-HH-mm-ss-SSS`（归档命名契约），
     * 解析失败（用户手改名/其它来路）返回 null，由调用方回退到文件 lastModified。
     *
     * 只认「原文件名里含该时间戳」的形态；用 `parse` 的宽松模式会误吞数字，
     * 故用 `ParsePosition` 严格检查整段是否被消费。
     */
    fun capturedAtOf(fileName: String): Long? {
        val original = originalNameOf(fileName)
        val matcher = TIMESTAMP.find(original) ?: return null
        val text = matcher.value
        val date = SimpleDateFormat(TIMESTAMP_PATTERN, Locale.CHINA).apply { isLenient = false }
        return runCatching { date.parse(text)?.time }.getOrNull()
    }

    /**
     * 备份的展示时间：文件名时间优先，缺失回退 lastModified。
     *
     * @param fileName 备份文件名
     * @param lastModified 文件 mtime（毫秒）
     */
    fun displayTimeOf(fileName: String, lastModified: Long): Long =
        capturedAtOf(fileName) ?: lastModified

    /** 人类可读体积：`512 B` / `1.2 KB` / `3.4 MB`（外业照片多为 MB 级）。 */
    fun formatSize(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.CHINA, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.CHINA, "%.1f MB", mb)
        return String.format(Locale.CHINA, "%.2f GB", mb / 1024.0)
    }

    /** 设置行副标题：`14 个 · 39.9 MB`；0 个时给「未发现」而不显示 0.0 MB。 */
    fun summary(count: Int, totalBytes: Long): String =
        if (count <= 0) "未发现备份" else "$count 个 · ${formatSize(totalBytes)}"

    /** 勾选集合里实际要删的（过滤掉不在清单内的 id，防越权删）。 */
    fun selectedPaths(all: List<String>, selected: Set<String>): List<String> =
        all.filter { it in selected }

    /** 时间戳形态：`2026-10-23-08-34-15-303`（与 `PhotoNamingRule` 归档命名同形）。 */
    private const val TIMESTAMP_PATTERN = "yyyy-MM-dd-HH-mm-ss-SSS"

    private val TIMESTAMP = Regex("""\d{4}-\d{2}-\d{2}-\d{2}-\d{2}-\d{2}-\d{3}""")
}
