package com.example.xiaofucamera.core.log

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import java.io.File

/**
 * 日志导出：把 `files/logs/` 整个打成 zip 放到**下载**目录。
 *
 * ## 为什么是"下载"而不是 SAF
 *
 * SAF 要用户自己在文件选择器里找目录、输文件名——现场戴手套、单手、太阳底下，
 * 这一步很容易点错，而且**点完不知道存哪了**。直接落到公共「下载」目录：
 * 文件管理器一打开就能看见，回来插 USB 也能直接拷。
 *
 * ## 两条写入路径
 *
 * | 版本 | 方式 | 权限 |
 * |---|---|---|
 * | API 29+ | `MediaStore.Downloads` 插入 | **不需要**任何权限 |
 * | API 24~28 | `Environment.DIRECTORY_DOWNLOADS` 直接写文件 | `WRITE_EXTERNAL_STORAGE`（manifest 已声明 ≤29） |
 *
 * 两条都失败时把原因如实返回，由界面提示改用 SAF（相机页的 CSV 导出仍然保留）。
 *
 * ## 为什么先写 cache 再发布
 *
 * 先写 `cacheDir` 再整体拷进下载目录：如果直接往下载目录边写边压，中途失败会留下
 * 一个**半截 zip**——用户双击打不开，会以为日志坏了。半截文件比没有文件更误导。
 */
object LogExporter {

    private const val TAG = "XC_LogExport"

    /** 导出结果。 */
    data class Result(
        val ok: Boolean,
        /** 成功时给人看的落点（`下载/jony_logs_….zip`），失败时为原因。 */
        val message: String,
        val fileCount: Int = 0,
        val bytes: Long = 0L
    )

    /**
     * 打包并发布到下载目录。
     *
     * @param logDir `files/logs/`
     */
    fun export(context: Context, logDir: File?, nowMillis: Long = System.currentTimeMillis()): Result {
        val files = logDir?.listFiles { f -> f.isFile }
            ?.sortedBy { it.name }
            .orEmpty()
        if (logDir == null || !logDir.exists()) {
            return Result(false, "日志目录不存在（${logDir?.absolutePath ?: "null"}）")
        }

        val entries = if (files.isEmpty()) {
            listOf(LogZip.EMPTY_NOTE_NAME to LogZip.EMPTY_NOTE_TEXT.toByteArray(Charsets.UTF_8))
        } else {
            files.map { f ->
                FieldLogFormat.zipEntryName(f.name) to runCatching {
                    f.readBytes()
                }.getOrDefault(ByteArray(0))
            }
        }

        val zipName = FieldLogFormat.zipFileName(nowMillis)
        val cacheZip = File(context.cacheDir, zipName)
        val bytes = runCatching {
            cacheZip.outputStream().use { out -> LogZip.writeTo(out, entries) }
            cacheZip.length()
        }.getOrElse {
            Log.w(TAG, "打包失败：${it.message}")
            return Result(false, "打包失败：${it.message}")
        }

        val published = runCatching { publish(context, cacheZip, zipName) }
            .getOrElse { e ->
                Log.w(TAG, "发布到下载目录失败：${e.message}")
                null
            }
        runCatching { cacheZip.delete() }

        return if (published != null) {
            Log.i(TAG, "日志导出成功：$published（${files.size} 个文件，${bytes}B）")
            // 导出动作本身也记一笔：回来看到"导出过两次"就知道现场试过、可能改过设置
            FieldLog.write(
                TAG,
                "导出 zip：${files.size} 个文件 ${bytes}B → $published",
                nowMillis
            )
            Result(true, published, files.size, bytes)
        } else {
            Result(false, "写入下载目录失败（可改用相机页的「导出」走系统文件选择器）")
        }
    }

    /** 返回给人看的落点描述；失败抛异常。 */
    private fun publish(context: Context, zip: File, zipName: String): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, zipName)
                put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("MediaStore 插入返回 null")
            resolver.openOutputStream(uri)?.use { out ->
                zip.inputStream().use { it.copyTo(out) }
            } ?: throw IllegalStateException("MediaStore 打不开输出流")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            return "下载/$zipName"
        }
        @Suppress("DEPRECATION")
        val downloads = Environment.getExternalStoragePublicDirectory(
            Environment.DIRECTORY_DOWNLOADS
        )
        if (!downloads.exists()) downloads.mkdirs()
        val target = File(downloads, zipName)
        zip.inputStream().use { input ->
            target.outputStream().use { output -> input.copyTo(output) }
        }
        return target.absolutePath
    }
}
