package com.example.xiaofucamera.core.ar

import android.content.Context
import android.util.Log
import com.example.xiaofucamera.core.log.FieldLogFormat
import java.io.File

/**
 * AR 同步日志落盘（CSV）。
 *
 * ## 写在哪（12-06 补充包改口径）
 *
 * `Android/data/<包名>/files/logs/ar_sync_yyyyMMdd.csv`
 * （`getExternalFilesDir`，无需任何存储权限，卸载即清）。
 *
 * 改口径的两点原因：
 * 1. **与运行日志同目录**：现场拿文件管理器只看一个文件夹就够，不用在两处翻；
 * 2. **按天切分**（原来按会话时刻切）：现场一次验收中途杀掉重进好几次，按会话切
 *    会散成十几个小文件，事后要自己合并；"这一天"正好是一次现场作业的粒度。
 *
 * 取回两条路：调试面板「导出日志」（zip 到**下载**目录），或 `adb pull`。
 *
 * ## 节流
 *
 * 默认 1 秒一行（[minIntervalMillis]）。UI 速率是 ~60Hz，不节流一天就是几百万行；
 * 而现场要的是"秒级对照"，1Hz 足够且文件小到能直接发微信。
 * **标记行永远 `force = true`**：少一行标记，那一段数据就没法归段。
 *
 * ## 异常不冒泡
 *
 * 磁盘满 / 目录不可写时**静默降级**（只打一条日志）：日志失败绝不能影响 AR 渲染。
 */
class ArSyncLogger(
    context: Context,
    private val minIntervalMillis: Long = DEFAULT_INTERVAL_MILLIS
) {

    private val dir: File = File(
        context.getExternalFilesDir(null) ?: context.filesDir,
        FieldLogFormat.DIR_NAME
    )

    private var file: File? = null
    private var currentDay: String = ""
    private var lastWriteAt = 0L
    private var writeFailed = false

    /** 当前正在写的文件；从未写过时 null。 */
    fun currentFile(): File? = file

    /**
     * 追加一行。
     *
     * @param force true = 忽略节流（事件行：会话标记、对齐、归零、切模式必须立刻落盘）
     */
    fun log(
        sample: ArSyncCsv.Sample,
        nowMillis: Long = System.currentTimeMillis(),
        force: Boolean = false
    ) {
        if (!force && nowMillis - lastWriteAt < minIntervalMillis) return
        lastWriteAt = nowMillis
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val target = rotateIfNeeded(nowMillis)
            val needHeader = !target.exists() || target.length() == 0L
            target.appendText(
                buildString {
                    if (needHeader) appendLine(ArSyncCsv.headerLine())
                    appendLine(ArSyncCsv.row(sample))
                },
                Charsets.UTF_8
            )
            if (needHeader) logHeaderStamp(target)
            writeFailed = false
        }.onFailure {
            if (!writeFailed) {
                writeFailed = true
                Log.w(TAG, "AR 同步日志写入失败（不影响渲染）：${it.message}")
            }
        }
    }

    /**
     * 写一行会话标记（`SESSION_START` / `SESSION_END`）。
     *
     * 单独给一个方法而不是让调用方自己拼 `Sample`：标记行**必须** force（不受节流），
     * 也**必须**清空角度列。这两条要是靠调用方记着，早晚会漏。
     */
    fun markSession(
        start: Boolean,
        label: String,
        mode: String = "",
        nowMillis: Long = System.currentTimeMillis()
    ) {
        log(
            ArSyncCsv.sessionRow(
                start = start,
                label = label,
                atIso = isoTime(nowMillis),
                mode = mode
            ),
            nowMillis = nowMillis,
            force = true
        )
        Log.i(
            TAG,
            "会话标记：${if (start) ArSyncCsv.SESSION_START else ArSyncCsv.SESSION_END}" +
                " 标签=${label.ifBlank { "（未填）" }}"
        )
    }

    /** 当前 CSV 全文（单文件导出用）；没有文件时 null。 */
    fun latestText(): String? = runCatching {
        file?.takeIf { it.exists() }?.readText(Charsets.UTF_8)
    }.getOrNull()

    /** 当前文件路径（日志/界面显示用）。 */
    fun currentPath(): String? = file?.absolutePath

    /** 本目录下全部 CSV（导出 zip 用），按名排序。 */
    fun allFiles(): List<File> = runCatching {
        dir.listFiles { f -> f.isFile && f.name.endsWith(".csv") }
            ?.sortedBy { it.name }
            .orEmpty()
    }.getOrDefault(emptyList())

    /**
     * 首建文件时在**运行日志**里留一行"这一份 CSV 是几列、哪个版本写的"（v0.4.1）。
     *
     * 12-06 那次 11 列/16 列混在同一个文件的教训：表头对账能保证不再混写，但**事后
     * 没人知道某个文件该有几列**——现场只说"CSV 打不开/脚本报错"。这一行把
     * 列数与版本钉在 FieldLog 里，拿到 zip 的第一秒就能判断该用哪套解析口径。
     */
    private fun logHeaderStamp(target: File) {
        val text = "AR 同步日志：新建 列数=${ArSyncCsv.HEADER.size}" +
            " 版本=${com.example.xiaofucamera.BuildConfig.VERSION_NAME}" +
            " 文件=${target.name}"
        Log.i(TAG, text)
        com.example.xiaofucamera.core.log.FieldLog.write(TAG, text)
    }

    /** 跨天换文件；同一天内复用同一个文件（**表头不一致则换新文件**）。 */
    private fun rotateIfNeeded(nowMillis: Long): File {
        val day = FieldLogFormat.dayStamp(nowMillis)
        val existing = file
        if (existing != null && day == currentDay) return existing
        currentDay = day
        val target = resolveFileForHeader(day)
        file = target
        return target
    }

    /**
     * 选一个**表头与本版本一致**的文件（v0.2.7 / P0-1）。
     *
     * ## 为什么必须做这件事
     *
     * 12-06 第 2 次上桥的 CSV 里，行 1–2108 是 11 列（0.2.5 写的）、行 2109 起是 16 列
     * （0.2.6 写的）——**同一天跨版本追加进了同一个文件**，表头只有第一份。
     * 后果：Excel 打开 16 列那段全部错列，任何分析脚本都得手工跳过前 2108 行；
     * 而现场看不出异常（文件照样在长）。
     *
     * 原来按"天"切分是对的（一次现场作业的粒度），但"天"不足以隔离**版本**。
     * 所以再加一条：**首行与本版本表头不一致 → 换下一个序号的文件**
     * （`ar_sync_20261206.csv` → `ar_sync_20261206_v2.csv` → `_v3`…）。
     *
     * 选"换新文件"而不是"改写旧文件表头"：旧数据是别的版本写的，改它的头等于
     * 篡改证据——现场已经采到的行必须保持原样才能做跨版本对照。
     */
    private fun resolveFileForHeader(day: String): File {
        val expected = ArSyncCsv.headerLine()
        var seq = 0
        while (seq < MAX_ROTATE_SEQ) {
            val candidate = File(dir, FieldLogFormat.arSyncFileName(day, seq))
            if (!candidate.exists() || candidate.length() == 0L) return candidate
            val first = runCatching {
                candidate.bufferedReader(Charsets.UTF_8).use { it.readLine() }
            }.getOrNull()?.trimEnd('\r')
            if (first == null || first == expected) return candidate
            seq++
        }
        // 兜底：序号用尽（不可能，除非同一天装了 99 个版本）。返回最后一个候选，
        // 宁可多一个"表头不一致"的文件，也不能让日志整条链路挂掉。
        return File(dir, FieldLogFormat.arSyncFileName(day, seq))
    }

    companion object {
        private const val TAG = "XC_Sync"
        private const val DEFAULT_INTERVAL_MILLIS = 1_000L

        /** 同一天最多换几个文件（`_v2` … `_v99`）。表头对账的兜底上限。 */
        private const val MAX_ROTATE_SEQ = 99

        /**
         * 最近一个实例。
         *
         * 导出入口在相机页（需要 Activity 的 SAF launcher），而日志实例由叠加层持有
         * （生命周期与 AR 页一致）。用一个静态引用把两者接起来，比把 logger 提到
         * ViewModel 里更简单——日志的生命周期本来就该跟着页面。
         */
        @Volatile
        private var lastInstance: ArSyncLogger? = null

        /** 当前活着的日志实例；叠加层还没组合时 null。 */
        fun latest(): ArSyncLogger? = lastInstance

        /** `yyyy-MM-dd HH:mm:ss.SSS`（CSV 第一列口径，与运行日志同一格式）。 */
        fun isoTime(nowMillis: Long): String = FieldLogFormat.isoTime(nowMillis)
    }

    init {
        lastInstance = this
    }
}
