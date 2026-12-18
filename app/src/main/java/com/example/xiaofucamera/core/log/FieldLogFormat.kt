package com.example.xiaofucamera.core.log

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 现场日志的**唯一格式定义**（12-06 补充包）。
 *
 * ## 为什么要有这一层
 *
 * 现场日志有三个消费者：现场的人（拿文件管理器看）、回来分析的人（拷出来读）、
 * 以及单测。三者对"格式"的要求不同，但**只能有一份定义**——否则改一处忘一处，
 * 现场拿到的文件和报告里写的格式对不上，比没有日志更浪费时间。
 *
 * ## 目录与文件（契约）
 *
 * ```
 * Android/data/com.example.xiaofucamera/files/logs/
 *   field_20261206.log        运行日志（首段 = 版本/机型/启动时间/FOV 校验行）
 *   ar_sync_20261206.csv      AR 同步采样（11 列，含 SESSION 标记行）
 * ```
 *
 * **按天切分**：一天一个文件。不按会话切分——现场一次验收可能中途杀掉重进好几次，
 * 按会话切会散成十几个小文件，事后要自己合并；而"这一天"正好是一次现场作业的粒度。
 *
 * 纯 JVM：所有格式化都能单测，不碰 Android 文件系统。
 */
object FieldLogFormat {

    /** 日志目录名（挂在 `files/` 下）。 */
    const val DIR_NAME: String = "logs"

    /** 运行日志文件前缀。 */
    const val FIELD_LOG_PREFIX: String = "field_"

    /** AR 同步 CSV 文件前缀。 */
    const val AR_SYNC_PREFIX: String = "ar_sync_"

    /** FOV 校验行的识别标记（**唯一**，单测与 grep 都认它）。 */
    const val FOV_MARK: String = "FOV 校验"

    /**
     * 相机还没绑定时占位。
     *
     * 不用"暂无"这类含糊说法：现场看到"待相机初始化"知道是**时序**问题（再等两秒），
     * 看到"暂无"会怀疑日志功能坏了。
     */
    const val FOV_PENDING: String = "FOV 校验 待相机初始化（相机绑定后补记）"

    /** 运行日志头部块的边界标记（重新解析时据此切段）。 */
    const val HEADER_BEGIN: String = "# ===== JONY外业相机 运行日志 ====="

    /** `yyyyMMdd`，用于文件名。 */
    fun dayStamp(nowMillis: Long): String =
        SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Date(nowMillis))

    /** `yyyy-MM-dd HH:mm:ss.SSS`，用于行首时间戳。 */
    fun isoTime(nowMillis: Long): String =
        SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT).format(Date(nowMillis))

    fun fieldLogFileName(dayStamp: String): String = "$FIELD_LOG_PREFIX$dayStamp.log"

    fun arSyncFileName(dayStamp: String): String = "$AR_SYNC_PREFIX$dayStamp.csv"

    /**
     * 同一天的第 N 个 CSV（N=0 即主文件）。
     *
     * 存在的理由：**同一天装了两个版本**。表头列数一变，旧文件就不能再追加
     * （追加会让一个文件里出现两种列数，Excel 打开 16 列那段全部错列）。
     * 见 [com.example.xiaofucamera.core.ar.ArSyncLogger] 的表头对账。
     */
    fun arSyncFileName(dayStamp: String, seq: Int): String =
        if (seq <= 0) arSyncFileName(dayStamp) else "$AR_SYNC_PREFIX${dayStamp}_v${seq + 1}.csv"

    /**
     * 运行日志首段。
     *
     * 这一段是**现场排障的第一屏**：版本对不对（是不是装错了包）、机型是什么、
     * 什么时候启动的、FOV 到底排除没有。四件事都在这几行里，不用往下翻。
     *
     * @param fovLine [com.example.xiaofucamera.core.ar.CameraFovAudit.logText] 的结果；
     *   `null` = 相机尚未绑定，写 [FOV_PENDING]
     */
    fun headerBlock(
        versionName: String,
        versionCode: Int,
        startedAtIso: String,
        deviceLabel: String,
        androidLabel: String,
        fovLine: String? = null
    ): String {
        val fov = fovLine?.takeIf { it.isNotBlank() } ?: FOV_PENDING
        return buildString {
            appendLine(HEADER_BEGIN)
            appendLine("# 版本 $versionName ($versionCode) · 机型 $deviceLabel · $androidLabel")
            appendLine("# 启动 $startedAtIso")
            appendLine("# $fov")
            appendLine("# 同一天的 AR 同步采样见同目录 ar_sync_<日期>.csv")
            appendLine("# ==================================")
        }
    }

    /** 一行运行日志：`[时间] [TAG] 内容`。 */
    fun line(tag: String, message: String, atIso: String): String =
        "[$atIso] [$tag] $message"

    /** 补记的 FOV 行（相机绑定后才拿得到实测预览分辨率）。 */
    fun fovLine(auditLogText: String): String = "# $auditLogText"

    /** 导出压缩包名：`jony_logs_20261206_1032.zip`。 */
    fun zipFileName(nowMillis: Long): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.ROOT).format(Date(nowMillis))
        return "jony_logs_$stamp.zip"
    }

    /** 压缩包内条目的相对名（`logs/field_20261206.log`）。 */
    fun zipEntryName(fileName: String): String = "$DIR_NAME/$fileName"
}
