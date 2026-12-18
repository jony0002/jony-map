package com.example.xiaofucamera.core.log

import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 日志打包（纯 JVM，可单测）。
 *
 * ## 为什么要单独一层
 *
 * 打包逻辑里唯一容易出错的是**条目名**：zip 里必须是 `logs/field_20261206.log`
 * 这种带目录的形式，否则解压出来几十个文件全摊在桌面根目录，现场分不清哪个是哪天的。
 * 这一层把"条目名怎么生成"和"Android 往哪写"分开——前者能单测，后者只能真机验。
 *
 * 压缩级别用默认值（DEFLATED）：日志是纯文本，压缩比很高（10~20 倍），
 * 一天几 MB 的 CSV 压完几百 KB，微信直接发得动。
 */
object LogZip {

    /**
     * 把若干条目写进 zip。
     *
     * @param entries 条目名（已含 `logs/` 前缀）→ 内容
     */
    fun writeTo(out: OutputStream, entries: List<Pair<String, ByteArray>>) {
        ZipOutputStream(out).use { zip ->
            for ((name, bytes) in entries) {
                val entry = ZipEntry(name)
                // 固定时间戳：同一批文件重复导出得到逐字节相同的 zip，便于比对"有没有新内容"
                entry.time = FIXED_ENTRY_TIME_MILLIS
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
            }
            zip.finish()
        }
    }

    /** 空包也要能生成（现场可能一次都没写日志）——给一个说明文件比给 0 字节更可解释。 */
    const val EMPTY_NOTE_NAME: String = "logs/README.txt"

    const val EMPTY_NOTE_TEXT: String =
        "本次导出时日志目录为空。\n" +
            "可能原因：App 刚装还没进过 AR 页（CSV 只在 AR 叠加层组合后才写），\n" +
            "或相机权限被拒（运行日志仍应存在）。\n"

    /** 条目固定时间（2020-01-01 00:00:00 UTC）：保证重复导出可比对。 */
    private const val FIXED_ENTRY_TIME_MILLIS: Long = 1_577_836_800_000L
}
