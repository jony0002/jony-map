package com.example.xiaofucamera.core.log

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File

/**
 * 现场运行日志（按天落盘）。
 *
 * ## 为什么不用 logcat
 *
 * logcat 的环形缓冲只有几 MB，AR 一秒几十条日志，十几分钟就把启动时的关键行冲掉了；
 * 而现场最需要"事后回看"的恰恰是**启动段**（版本、机型、FOV 校验）。
 * 更要紧的是：现场没有电脑，`adb logcat` 拿不到——**必须落盘**才能带回来。
 *
 * ## 写在哪、怎么取
 *
 * `Android/data/<包名>/files/logs/field_yyyyMMdd.log`（`getExternalFilesDir`，不需要任何权限）。
 * 取回两条路：调试面板「导出日志」（zip 到**下载**目录，文件管理器直接可见），或回来 `adb pull`。
 *
 * ## 首段为什么必须是 FOV
 *
 * FOV 是不是被裁，决定"线歪"该往哪个方向查。这个结论只在**相机绑定那一刻**算得出来，
 * 而那一刻的 logcat 早被冲掉了。所以启动时先写头部块（FOV 行占位"待相机初始化"），
 * 相机绑定后立刻补记实测行——两行都在文件最前面，翻都不用翻。
 *
 * ## 异常不冒泡
 *
 * 日志失败绝不能影响 AR 渲染：磁盘满 / 目录不可写时只打一条 logcat，然后闭嘴。
 */
object FieldLog {

    private const val TAG = "XC_FieldLog"

    private var dir: File? = null
    private var file: File? = null
    private var currentDay: String = ""
    private var started = false
    private var writeFailed = false

    // 启动时记下的环境信息：跨天新建文件时要靠它补头部块
    private var versionNameHint = "-"
    private var versionCodeHint = 0
    private var deviceHint = "-"
    private var androidHint = "-"
    private var startedAtIso = "-"

    /** 当前日志文件（界面显示路径用）；从未写过时 null。 */
    fun currentFile(): File? = file

    /** 日志目录（可能尚不存在）。 */
    fun logDir(): File? = dir

    /**
     * App 启动调用一次：建目录、写当天文件的头部块。
     *
     * @param fovLine 已知的 FOV 校验行（通常 null，相机还没绑）
     */
    fun start(
        context: Context,
        versionName: String,
        versionCode: Int,
        fovLine: String? = null,
        nowMillis: Long = System.currentTimeMillis()
    ) {
        if (started) return
        started = true
        versionNameHint = versionName
        versionCodeHint = versionCode
        deviceHint = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        androidHint = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        startedAtIso = FieldLogFormat.isoTime(nowMillis)
        dir = File(
            context.getExternalFilesDir(null) ?: context.filesDir,
            FieldLogFormat.DIR_NAME
        )
        // ⚠️ ensureHeader = false：首段由本方法**自己**写，不能再让 appendBlock 补一次。
        // 原实现两处都写，导致每次装包后第一天打开，文件开头是**两份一模一样的头部块**，
        // 现场据此会误判成"今天启动过两次"（12-06 现场日志实测，v0.2.6 修）。
        appendBlock(
            FieldLogFormat.headerBlock(
                versionName = versionNameHint,
                versionCode = versionCodeHint,
                startedAtIso = startedAtIso,
                deviceLabel = deviceHint,
                androidLabel = androidHint,
                fovLine = fovLine
            ),
            nowMillis,
            ensureHeader = false
        )
    }

    /**
     * 补记 FOV 校验行（相机绑定、拿到实测预览分辨率后调用）。
     *
     * 由调用方保证只补一次：`CameraRepositoryImpl` 在"档案建立"与"分辨率回报"两处
     * 都会算 FOV，第二处才是实测值；重复写会让首段出现两行 FOV，现场分不清哪行算数。
     */
    fun fov(auditLogText: String, nowMillis: Long = System.currentTimeMillis()) {
        if (auditLogText.isBlank()) return
        appendBlock(FieldLogFormat.fovLine(auditLogText) + "\n", nowMillis)
        Log.i(TAG, "FOV 校验行已落盘：${currentPath() ?: "（未建文件）"}")
    }

    /** 追加一行普通运行日志。 */
    fun write(tag: String, message: String, nowMillis: Long = System.currentTimeMillis()) {
        appendBlock(
            FieldLogFormat.line(tag, message, FieldLogFormat.isoTime(nowMillis)) + "\n",
            nowMillis
        )
    }

    /** 当前文件的绝对路径（界面/日志显示用）。 */
    fun currentPath(): String? = file?.absolutePath

    /**
     * 追加一段文本；跨天自动换文件（换文件时先补一次头部块）。
     *
     * 为什么要补头部块：现场作业常常跨零点（晚班），第二天那个文件如果只有采样行、
     * 没有版本与 FOV，第二天那段数据就没法归因了。
     *
     * @param ensureHeader 新文件/空文件时是否自动补头部块。`start()` 必须传 false——
     *   它自己就写头部块，否则第一天会写两份。
     */
    private fun appendBlock(text: String, nowMillis: Long, ensureHeader: Boolean = true) {
        runCatching {
            val base = dir ?: return
            if (!base.exists()) base.mkdirs()
            val day = FieldLogFormat.dayStamp(nowMillis)
            if (day != currentDay || file == null) {
                currentDay = day
                val target = File(base, FieldLogFormat.fieldLogFileName(day))
                file = target
                if (ensureHeader && (!target.exists() || target.length() == 0L)) {
                    target.appendText(
                        FieldLogFormat.headerBlock(
                            versionName = versionNameHint,
                            versionCode = versionCodeHint,
                            startedAtIso = startedAtIso,
                            deviceLabel = deviceHint,
                            androidLabel = androidHint
                        ),
                        Charsets.UTF_8
                    )
                }
            }
            file?.appendText(text, Charsets.UTF_8)
            writeFailed = false
        }.onFailure {
            if (!writeFailed) {
                writeFailed = true
                Log.w(TAG, "运行日志写入失败（不影响渲染）：${it.message}")
            }
        }
    }
}
