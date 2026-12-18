package com.example.xiaofucamera.data.repository

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.system.ErrnoException
import android.system.Os
import android.util.Log
import com.example.xiaofucamera.core.HwbkBackupRules
import com.example.xiaofucamera.core.SpotPhotoDirectory
import com.example.xiaofucamera.domain.model.HwbkBackup
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 华为原图备份（`.{原文件名}.hwbk`）的扫描与显式删除（v0.2.3 批复，hwbk 方案 B）。
 *
 * 与照片删除的关系：**彻底解耦**。`GalleryRepositoryImpl.deletePhoto` 只删照片，
 * 不再连带删备份（旧实现会，且延迟 2 秒补一刀）；清理只从这里走，且必须由用户在
 * 设置页勾选后触发。
 *
 * 为什么不做 MediaStore：`.hwbk` 是点开头的隐藏文件，不进媒体库（华为也不索引它，
 * 这是它「手机端不可见」的原因），只能按 `File` 路径枚举与删除。
 *
 * 删除结果如实返回：[delete] 返回 (成功数, 失败数)。API 29+ 的 scoped storage 可能
 * 拒绝删除公共目录里的非媒体文件——失败要如实告知用户（UI 侧给「请用文件管理器清理」），
 * 绝不静默当成功。
 */
@Singleton
class HwbkBackupStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val prefs = context.getSharedPreferences("hwbk_cleanup_prefs", Context.MODE_PRIVATE)

    /** 删除结果：失败数 > 0 时 UI 必须给出可见提示。 */
    data class DeleteResult(val deleted: Int, val failed: Int) {
        val ok: Boolean get() = failed == 0
    }

    /** 归档根：`DCIM/JONY外业相机`（与照片归档同源，P2 起统一引用 core 常量）。 */
    fun archiveRoot(): File = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
        SpotPhotoDirectory.ROOT_FOLDER
    )

    /**
     * 递归枚举全部备份文件（**不设深度上限**，与照片扫描同口径）。
     *
     * 排序：拍摄时间倒序（最新在前，用户最可能想先看清最近那批）。
     * 不可读目录跳过不抛异常（外业机上目录常被系统锁）。
     */
    suspend fun list(): List<HwbkBackup> = withContext(Dispatchers.IO) {
        val root = archiveRoot()
        if (!root.isDirectory) return@withContext emptyList()
        val out = ArrayList<HwbkBackup>()
        val stack = ArrayDeque<File>()
        stack.add(root)
        while (stack.isNotEmpty()) {
            val dir = stack.removeLast()
            val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                if (child.isDirectory) {
                    stack.add(child)
                } else if (child.isFile && HwbkBackupRules.isBackup(child.name)) {
                    out.add(
                        HwbkBackup(
                            path = child.absolutePath,
                            fileName = child.name,
                            originalName = HwbkBackupRules.originalNameOf(child.name),
                            sizeBytes = child.length(),
                            capturedAtMillis = HwbkBackupRules
                                .displayTimeOf(child.name, child.lastModified()),
                        )
                    )
                }
            }
        }
        out.sortedByDescending { it.capturedAtMillis }
    }

    /**
     * 删除指定路径的备份（用户在清单里勾选的那些）。
     *
     * 不做「按时间/按体积」的批量猜测：只删传进来的路径，路径不存在计入失败
     * （说明清单已过期，UI 刷新后重试即可）。
     *
     * r36：**不再吞异常**。r35 真机实测 `deleteHwbkBackups(0/1) 失败` 却查不出原因，
     * 根因就是旧实现 `runCatching{...}.getOrDefault(false)` 把失败原因（异常/权限/
     * SELinux）全部抹平成 false。现在逐条打印「存在/是文件/可写/可读 → delete 结果」，
     * 异常一律 `Log.e` 带完整堆栈，方便真机复现时一眼定位。
     */
    suspend fun delete(paths: List<String>): DeleteResult = withContext(Dispatchers.IO) {
        var deleted = 0
        var failed = 0
        // r36：先走 SAF（系统授权的 DocumentsProvider），失败才退回直删。
        // 真机 errno=13(EACCES) 实证——EMUI 的 sdcardfs 按「包归属」拦第三方 unlink：
        // 这些文件是图库改名产生的，归属算图库，本应用即便 canWrite=true 也删不掉。
        // 唯一合法通道是用户一次性授权的目录（DocumentsContract 走 externalstorage
        // provider，以媒体权限执行删除）。
        val tree = treeUri()
        for (path in paths) {
            val file = File(path)
            try {
                val exists = file.exists()
                val isFile = file.isFile
                val canRead = file.canRead()
                val canWrite = file.canWrite()
                var finalOk = false
                if (tree != null && isFile) {
                    finalOk = deleteViaSaf(tree, path)
                    Log.i(TAG, "hwbk.delete viaSaf path=$path -> $finalOk")
                }
                if (!finalOk && isFile) {
                    val ok = file.delete()
                    Log.i(
                        TAG,
                        "hwbk.delete path=$path exists=$exists isFile=$isFile " +
                            "canRead=$canRead canWrite=$canWrite parentWritable=${file.parentFile?.canWrite()} -> $ok"
                    )
                    finalOk = ok
                }
                // r36 诊断：File.delete() 失败时 Java 只回 false，把 unlink 的 errno 吞掉。
                // 用 Os.remove 再试一次，失败就带 errno 明文（EPERM/EACCES/EROFS…）落日志，
                // 否则「删不掉」永远只能靠猜。
                if (!finalOk && isFile) {
                    finalOk = try {
                        Os.remove(path)
                        Log.i(TAG, "hwbk.delete Os.remove 成功 path=$path")
                        true
                    } catch (e: ErrnoException) {
                        val hint = runCatching { Os.strerror(e.errno) }.getOrDefault("?")
                        Log.e(
                            TAG,
                            "hwbk.delete 失败 path=$path errno=${e.errno}($hint) safAuthorized=${tree != null}",
                            e
                        )
                        false
                    } catch (t: Throwable) {
                        Log.e(TAG, "hwbk.delete Os.remove 异常 path=$path", t)
                        false
                    }
                }
                if (finalOk) deleted++ else failed++
            } catch (t: Throwable) {
                Log.e(TAG, "hwbk.delete 异常 path=$path", t)
                failed++
            }
        }
        DeleteResult(deleted, failed)
    }

    // ---- r36：SAF 授权通道（EMUI sdcardfs 包归属拦截的唯一合法出路） ----

    /** 用户一次性授权的目录树（null = 未授权）。 */
    fun treeUri(): Uri? = prefs.getString(KEY_TREE, null)?.takeIf { it.isNotBlank() }?.let(Uri::parse)

    /** 记录授权结果；传 null 清除。 */
    fun saveTreeUri(uri: Uri?) {
        prefs.edit().apply {
            if (uri == null) remove(KEY_TREE) else putString(KEY_TREE, uri.toString())
        }.apply()
    }

    /**
     * 经 DocumentsProvider 删除一个文件。
     *
     * 文档 id 形如 `primary:DCIM/JONY外业相机/直接拍照/.JONY_x.jpg.hwbk`
     * （= 相对 `/storage/emulated/0/` 的路径，卷名 primary）。
     * 授权树可以是 DCIM 或更上层——`buildDocumentUriUsingTree` 允许直接用绝对文档 id。
     */
    private fun deleteViaSaf(tree: Uri, absolutePath: String): Boolean = try {
        val rel = absolutePath.substringAfter("/storage/emulated/0/", "")
        if (rel.isEmpty() || rel == absolutePath) {
            Log.e(TAG, "hwbk.delete viaSaf 路径不在主存储下 path=$absolutePath")
            false
        } else {
            val docUri = DocumentsContract.buildDocumentUriUsingTree(tree, "primary:$rel")
            DocumentsContract.deleteDocument(context.contentResolver, docUri)
        }
    } catch (t: Throwable) {
        Log.e(TAG, "hwbk.delete viaSaf 异常 path=$absolutePath tree=$tree", t)
        false
    }

    private companion object {
        /** 日志 tag 统一 `XC_*`（项目约定）。 */
        const val TAG = "XC_App"

        /** SAF 目录树授权（SharedPreferences 键，非版本表述）。 */
        const val KEY_TREE = "saf_tree_uri"
    }
}
