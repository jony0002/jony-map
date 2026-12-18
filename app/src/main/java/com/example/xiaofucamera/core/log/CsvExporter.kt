package com.example.xiaofucamera.core.log

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 把当天的 AR 同步采样 CSV **原样复制**到公共「下载」目录（v0.3.6）。
 *
 * ## 为什么不能"直接找到那个 CSV"
 *
 * CSV 与运行日志一起写在应用私有外部目录：
 *
 * ```
 * /sdcard/Android/data/com.example.xiaofucamera/files/logs/ar_sync_yyyyMMdd.csv
 * ```
 *
 * Android 11 起系统「文件管理」与 PC 的 MTP 都**默认看不到 `Android/data`**
 * （分区存储把它从用户可见区域摘出去了）。12-07 现场原话："文件管理器里找不到 CSV"——
 * 不是没写，是写在了看不见的地方（文件确实在，导出 zip 里也是它）。
 *
 * ## 为什么是"复制一份到下载"而不是改写入位置
 *
 * 写入位置不能动：`Android/data/<pkg>/files/` **不需要任何权限**（API 29+ 也不用），
 * 而公共 Download 在 API 29 必须走 MediaStore。若改成直接写 Download，
 * 采集时每一行都要走 ContentResolver，一次作业几千行就是几千次 IPC，
 * 而且 App 被卸载后公共目录会留下孤儿 CSV。所以：**平时写私有目录（无需权限、快），
 * 需要拿走时点一下复制**。
 *
 * ## 为什么是字节复制而不是重新生成
 *
 * 现场分析的输入必须是**分析脚本读的那一份**。重新序列化会引入两个静默差异：
 * 换行符、UTF-8 BOM。BOM 看起来"更兼容 Excel"，但它会让按字节解析的脚本在第一列
 * 名字上多出 `\ufeff`——正是"同一份数据两种读法"的来源。所以这里逐字节复制。
 */
object CsvExporter {

    private const val TAG = "XC_CsvExport"

    /** 导出结果。 */
    data class Result(
        val ok: Boolean,
        /** 成功时为落点（`下载/ar_sync_….csv`），失败时为原因。 */
        val message: String,
        val bytes: Long = 0L,
        /** 源文件名（`null` = 当天还没有 CSV）。 */
        val sourceName: String? = null
    )

    /**
     * 复制当天的 `ar_sync_yyyyMMdd.csv` 到下载目录。
     *
     * @param logDir `files/logs/`
     * @param nowMillis 用于命名与"今天"的判定
     */
    fun exportToday(context: Context, logDir: File?, nowMillis: Long = System.currentTimeMillis()): Result {
        if (logDir == null || !logDir.exists()) {
            return Result(false, "日志目录不存在（${logDir?.absolutePath ?: "null"}）")
        }
        val day = SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Date(nowMillis))
        // 表头变过会有 _v2/_v3：取**序号最大**的那个（最新一份），只导一份，
        // 避免现场把 _v2 当成"另一天的数据"发回来。
        val candidates = logDir.listFiles { f ->
            f.isFile && f.name.startsWith("${FieldLogFormat.AR_SYNC_PREFIX}$day") &&
                f.name.endsWith(".csv")
        }?.sortedBy { it.name }.orEmpty()
        val src = candidates.lastOrNull()
            ?: return Result(false, "今天还没有 CSV（$day）：进过 AR 页才会写")
        val bytes = runCatching { src.readBytes() }.getOrElse {
            Log.w(TAG, "读源文件失败：${it.message}")
            return Result(false, "读取失败：${it.message}", sourceName = src.name)
        }
        // 目标名带时刻：同一天导两次时，"哪个是最新"必须从文件名就能看出来
        val stamp = SimpleDateFormat("HHmmss", Locale.ROOT).format(Date(nowMillis))
        val target = src.name.removeSuffix(".csv") + "_$stamp.csv"
        return runCatching { publish(context, bytes, target) }
            .fold(
                onSuccess = { where ->
                    Log.i(TAG, "CSV 导出成功：${src.name} ${bytes.size}B → $where")
                    FieldLog.write(TAG, "导出 CSV：${src.name} ${bytes.size}B → $where", nowMillis)
                    Result(true, where, bytes.size.toLong(), src.name)
                },
                onFailure = { e ->
                    Log.w(TAG, "写入下载目录失败：${e.message}")
                    Result(false, "写入下载目录失败（${e.message}）", sourceName = src.name)
                }
            )
    }

    /** 返回给人看的落点描述；失败抛异常。 */
    private fun publish(context: Context, bytes: ByteArray, name: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("MediaStore 插入返回 null")
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: throw IllegalStateException("MediaStore 打不开输出流")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return "下载/$name"
        }
        @Suppress("DEPRECATION")
        val downloads = Environment.getExternalStoragePublicDirectory(
            Environment.DIRECTORY_DOWNLOADS
        )
        if (!downloads.exists()) downloads.mkdirs()
        File(downloads, name).writeBytes(bytes)
        return "下载/$name"
    }
}
