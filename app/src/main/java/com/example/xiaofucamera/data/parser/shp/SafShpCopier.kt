package com.example.xiaofucamera.data.parser.shp

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/**
 * v0.2.1：scoped-storage 机型（API 29+）SHP 直读的 SAF 流拷贝通道。
 *
 * 背景（Mate 20 Pro / 鸿蒙4.0 / API 29 实证，2026-11-10）：
 * targetSdk≥29 且未声明 requestLegacyExternalStorage 时，Android 10+ 的
 * scoped storage FUSE 对共享存储**非媒体文件**（.shp/.dbf/.prj）一律 EACCES
 * ——File 直路径链路（resolveDataPath → FileInputStream）死路；
 * MANAGE_EXTERNAL_STORAGE 是 API 30 权限，API 29 机型上「所有文件访问」
 * 授权无论怎么授都无法解除此限制（重启亦无效）。
 * zip 导入（SAF 流）在同一设备成功，证明 SAF 流是唯一可靠通道。
 *
 * 规则：拷贝源一律 ContentResolver.openInputStream（**禁用 _data 物理路径**）。
 * 拷入 app 私有目录后走既有 File 解析管线；store.shpPath 落私有路径，
 * VectorLayerManifest 恢复链零改动（重启重解析直接命中私有文件）。
 */
object SafShpCopier {

    /** 目录树中找不到目标 SHP（缓存目录与新导入位置不符）→ 调用方应重弹目录选框。 */
    class ShpFileNotFoundException(detail: String) : Exception(detail)

    class CopyException(detail: String, cause: Throwable? = null) : Exception(detail, cause)

    /** 拷贝/解压产物：shp 必有；dbf 缺失 = 纯渲染层（idField 置空）；cpg 缺失 = 编码走 LDID/降级链。 */
    data class ShpSet(
        val shpFile: File,
        val dbfFile: File?,
        val prjFile: File?,
        val cpgFile: File? = null,
        /** 块2a-3：同名 .shx（缺失 = null，由 ShxBuilder 按 .shp 重建）。 */
        val shxFile: File? = null,
    )

    private const val PREFS = "saf_shp_import"
    private const val KEY_LAST_TREE = "last_tree_uri"
    private const val BUFFER = 256 * 1024
    private const val PROGRESS_STEP = 512 * 1024

    // ---- 目录授权缓存（同目录再次导入不重复弹选框） ----

    /**
     * 缓存决策（纯函数，单测覆盖）：缓存 raw 非空且仍在「已持久化读授权」名单内
     * 才可用；canRead 的框架层复核（DocumentFile）由 [cachedTree] 负责。
     */
    internal fun resolveCachedTreeRaw(raw: String?, persistedReadRaws: Collection<String>): String? {
        if (raw.isNullOrBlank()) return null
        return if (persistedReadRaws.any { it == raw }) raw else null
    }

    /** 上次授权且授权仍有效的目录树；null = 需要弹目录选框。 */
    fun cachedTree(context: Context): Uri? {
        val prefsRaw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_LAST_TREE, null)
        val grantedRaws = context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri.toString() }
        val raw = resolveCachedTreeRaw(prefsRaw, grantedRaws) ?: return null
        val uri = runCatching { Uri.parse(raw) }.getOrNull() ?: return null
        // 目录树仍可枚举（被删除/换卡时 providers 会失败）——canRead 走一次轻查询
        val readable = runCatching {
            DocumentFile.fromTreeUri(context, uri)?.canRead() == true
        }.getOrDefault(false)
        return if (readable) uri else null
    }

    /** 持久化目录树授权（读权限），记为上次使用。 */
    fun saveTree(context: Context, treeUri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(KEY_LAST_TREE, treeUri.toString()).apply()
    }

    /** 拷贝目标私有目录（同名图层重导入时清空旧内容，与「同名替换」语义一致）。 */
    fun importDir(context: Context, baseName: String): File {
        val dir = File(context.filesDir, "vector_import/${sanitizeDirName(baseName)}")
        dir.deleteRecursively()
        dir.mkdirs()
        return dir
    }

    private fun sanitizeDirName(base: String): String {
        val cleaned = base.replace(Regex("[^0-9A-Za-z_.\\-\\u4e00-\\u9fa5]"), "_")
        return cleaned.ifBlank { "import" }
    }

    // ---- 直读：目录树内找 shp+dbf+prj 拷贝 ----

    /**
     * 从 [treeUri] 目录树拷贝 [shpDisplayName] 及同名 .dbf/.prj 到 [destDir]。
     * shp 必须存在（否则抛 [ShpFileNotFoundException]）；dbf/prj 可缺。
     */
    fun copyShpSet(
        context: Context,
        treeUri: Uri,
        shpDisplayName: String,
        destDir: File,
        onProgress: (copiedBytes: Long, totalBytes: Long) -> Unit,
    ): ShpSet {
        val tree = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw CopyException("无法访问所选目录")
        val children = runCatching { tree.listFiles() }
            .getOrElse { throw CopyException("无法枚举目录内容：${it.message}", it) }
        val shpDoc = children.firstOrNull {
            it.isFile && it.name?.equals(shpDisplayName, ignoreCase = true) == true
        } ?: throw ShpFileNotFoundException("目录中找不到 $shpDisplayName")
        val base = shpDoc.name.orEmpty().substringBeforeLast('.')
        val dbfDoc = children.firstOrNull {
            it.isFile && it.name?.equals("$base.dbf", ignoreCase = true) == true
        }
        val prjDoc = children.firstOrNull {
            it.isFile && it.name?.equals("$base.prj", ignoreCase = true) == true
        }
        // v0.2.1 乱码修复：.cpg 编码声明一并拷入（探测/属性读的权威编码源）
        val cpgDoc = children.firstOrNull {
            it.isFile && it.name?.equals("$base.cpg", ignoreCase = true) == true
        }
        val shxDoc = children.firstOrNull {
            it.isFile && it.name?.equals("$base.shx", ignoreCase = true) == true
        }
        val total = shpDoc.length() + (dbfDoc?.length() ?: 0) +
            (prjDoc?.length() ?: 0) + (cpgDoc?.length() ?: 0) + (shxDoc?.length() ?: 0)
        var copied = 0L
        var lastReported = -1L
        fun report(delta: Int) {
            copied += delta
            if (copied - lastReported >= PROGRESS_STEP) {
                lastReported = copied
                onProgress(copied, total)
            }
        }
        val shpFile = copyDocument(context, shpDoc, destDir, ::report)
        val dbfFile = dbfDoc?.let { copyDocument(context, it, destDir, ::report) }
        val prjFile = prjDoc?.let { copyDocument(context, it, destDir, ::report) }
        val cpgFile = cpgDoc?.let { copyDocument(context, it, destDir, ::report) }
        val shxFile = shxDoc?.let { copyDocument(context, it, destDir, ::report) }
        onProgress(copied, total)
        return ShpSet(shpFile, dbfFile, prjFile, cpgFile, shxFile)
    }

    // ---- zip 压缩包：解出 shp(+同名 dbf/prj) ----

    /** 同名配套文件（大小写不敏感）：shp 名 → (dbf 名, prj 名, cpg 名)。 */
    internal fun siblingNames(shpName: String): Triple<String, String, String> {
        val base = shpName.substringBeforeLast('.')
        return Triple("$base.dbf", "$base.prj", "$base.cpg")
    }

    /**
     * 第 1 遍扫描（纯 JVM，单测覆盖）：枚举 zip 条目选第一个 .shp 的**完整条目名**。
     * 条目序不定——.dbf 字母序排在 .shp 之前（d<p<s），单遍流式边解边配对必漏。
     */
    internal fun scanFirstShpEntry(input: InputStream): String? {
        ZipInputStream(input.buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name.substringAfterLast('/')
                if (!entry.isDirectory && name.lowercase().endsWith(".shp")) return entry.name
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return null
    }

    /**
     * 诊断用（纯 JVM，单测覆盖）：列出 zip 内条目的 basename 清单（上限 [limit]，
     * 到顶即停，不再读后续内容）。**只在「包内无 .shp」的失败路径调用**——
     * 成功路径的件名由 [extractShpEntries] 顺路收集，不做额外的整包重读。
     *
     * 条目名可能带子目录前缀，展示与配对都用 basename。
     */
    internal fun scanZipEntryNames(input: InputStream, limit: Int = 40): List<String> {
        val names = ArrayList<String>(minOf(limit, 16))
        ZipInputStream(input.buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    names.add(entry.name.substringAfterLast('/'))
                    if (names.size >= limit) return names
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return names
    }

    /**
     * 第 2 遍扫描（纯 JVM，单测覆盖）：按第 1 遍选定的 shp 条目拷贝 shp，
     * 并按**条目 basename**（大小写不敏感）配对同名 dbf/prj 拷入 [destDir]
     * （basename 配对兼容 zip 内带子目录前缀的条目）。无 shp 条目返回 null。
     */
    internal fun extractShpEntries(
        input: InputStream,
        shpEntryName: String,
        destDir: File,
        onEntry: ((basename: String) -> Unit)? = null,
        onProgress: (copiedBytes: Long, totalBytes: Long) -> Unit,
    ): ShpSet? {
        val shpBase = shpEntryName.substringAfterLast('/').substringBeforeLast('.')
        val (dbfName, prjName, cpgName) = siblingNames("$shpBase.shp")
        val shxName = "$shpBase.shx"
        val want = mapOf(
            "$shpBase.shp".lowercase() to "shp",
            shxName.lowercase() to "shx",
            dbfName.lowercase() to "dbf",
            prjName.lowercase() to "prj",
            cpgName.lowercase() to "cpg",
        )
        var copied = 0L
        fun report(delta: Int) {
            copied += delta
            onProgress(copied, -1L)
        }
        var shpFile: File? = null
        var shxFile: File? = null
        var dbfFile: File? = null
        var prjFile: File? = null
        var cpgFile: File? = null
        ZipInputStream(input.buffered()).use { zip ->
            var entry: ZipEntry? = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val base = entry.name.substringAfterLast('/')
                    onEntry?.invoke(base)
                    when (want[base.lowercase()]) {
                        "shp" -> {
                            val dest = File(destDir, "$shpBase.shp")
                            copyStream(zip, entry.size, dest, ::report)
                            shpFile = dest
                        }
                        "shx" -> {
                            val dest = File(destDir, shxName)
                            copyStream(zip, entry.size, dest, ::report)
                            shxFile = dest
                        }
                        "dbf" -> {
                            val dest = File(destDir, dbfName)
                            copyStream(zip, entry.size, dest, ::report)
                            dbfFile = dest
                        }
                        "prj" -> {
                            val dest = File(destDir, prjName)
                            copyStream(zip, entry.size, dest, ::report)
                            prjFile = dest
                        }
                        "cpg" -> {
                            val dest = File(destDir, cpgName)
                            copyStream(zip, entry.size, dest, ::report)
                            cpgFile = dest
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        val shp = shpFile ?: return null
        return ShpSet(shp, dbfFile, prjFile, cpgFile, shxFile)
    }

    /**
     * zip 导入结果（v0.2.2 / r22 修复项 2）。
     *
     * 旧实现无 shp 时返回 null，调用方只能回落 KML 链、最后统一报
     * 「无法识别的图层文件」——解压成功但件不全与「文件后缀丢了」在用户侧长得一样。
     * 现把「包内件名」带出来，由 [com.example.xiaofucamera.data.parser.ImportSniffDiagnostics]
     * 生成可执行文案。
     */
    sealed class ZipImport {
        /** 解出 shp（dbf/prj/cpg 可能缺）+ 包内件名（供缺件提示）。 */
        data class Success(val set: ShpSet, val entryNames: List<String>) : ZipImport()

        /** 包能打开但没有 .shp（KML 包或发错文件）。[entryNames] 为空 = 空包。 */
        data class NoShp(val entryNames: List<String>) : ZipImport()

        /** 包打不开（传输截断 / 加密 / 权限）。 */
        data class Unreadable(val reason: String) : ZipImport()
    }

    /**
     * 从 zip（SAF 单文件 uri）解出第一个 .shp 及同名 .dbf/.prj/.cpg。
     *
     * 两遍流式扫描：第 1 遍选 shp 条目名，第 2 遍按名拷贝并顺路收集件名
     * （单遍边解边配对在 .dbf 条目排前于 .shp 时必漏——SAF 流可重开，无回退代价）。
     *
     * ⚠️ 目标目录的清理**推迟到确认包内有 shp 之后**：旧实现先 deleteRecursively
     * 再探测，包坏了也会把上一次导入的文件删干净。
     */
    fun extractFromZip(
        context: Context,
        zipUri: Uri,
        baseName: String,
        destDirOverride: File? = null,
        onProgress: (copiedBytes: Long, totalBytes: Long) -> Unit,
    ): ZipImport {
        val resolver = context.contentResolver
        val shpEntryName = try {
            resolver.openInputStream(zipUri)?.use { scanFirstShpEntry(it) }
        } catch (e: Exception) {
            return ZipImport.Unreadable(e.message ?: e.javaClass.simpleName)
        } ?: return diagnoseNoShp(context, zipUri)

        // 块2a-3：调用方可传入 dataRoot 下的暂存目录（不再落私有 vector_import）
        val destDir = destDirOverride ?: importDir(context, baseName)
        if (!destDir.exists()) destDir.mkdirs()
        val total = querySize(context, zipUri)
        val entryNames = ArrayList<String>()
        return try {
            val set = resolver.openInputStream(zipUri)?.use { input ->
                extractShpEntries(
                    input = input,
                    shpEntryName = shpEntryName,
                    destDir = destDir,
                    onEntry = { entryNames.add(it) },
                ) { copied, _ -> onProgress(copied, total) }
            } ?: return ZipImport.Unreadable("无法打开压缩包（权限被拒或文件已被移动）")
            ZipImport.Success(set, entryNames)
        } catch (e: Exception) {
            ZipImport.Unreadable(e.message ?: e.javaClass.simpleName)
        }
    }

    /** 包能打开但没有 .shp → 收集件名做诊断；连开都开不了则报 Unreadable。 */
    private fun diagnoseNoShp(context: Context, zipUri: Uri): ZipImport = try {
        val names = context.contentResolver.openInputStream(zipUri)?.use { scanZipEntryNames(it) }
        if (names == null) {
            ZipImport.Unreadable("无法打开压缩包（权限被拒或文件已被移动）")
        } else {
            ZipImport.NoShp(names)
        }
    } catch (e: Exception) {
        ZipImport.Unreadable(e.message ?: e.javaClass.simpleName)
    }

    // ---- 内部 ----

    private fun querySize(context: Context, uri: Uri): Long = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
            ?.use { c -> if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else -1L }
            ?: -1L
    }.getOrDefault(-1L)

    private fun copyDocument(
        context: Context,
        doc: DocumentFile,
        destDir: File,
        report: (Int) -> Unit,
    ): File {
        val dest = File(destDir, doc.name ?: throw CopyException("文件名读取失败"))
        context.contentResolver.openInputStream(doc.uri)?.use { input ->
            copyStream(input, doc.length(), dest, report)
        } ?: throw CopyException("无法打开 ${doc.name}")
        return dest
    }

    /**
     * 拷贝至 [dest]（进度按已读字节回报；纯 JVM 可测）。
     * [fromLen] > 0 时校验完整性（provider 中途截断立即报错，别拖到解析期）；
     * < 0（流式 zip 条目大小未知）不校验。
     */
    internal fun copyStream(
        from: InputStream,
        fromLen: Long,
        dest: File,
        report: (Int) -> Unit,
    ): File {
        FileOutputStream(dest).use { out ->
            val buf = ByteArray(BUFFER)
            var written = 0L
            while (true) {
                val n = from.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                written += n
                report(n)
            }
            // 完整性：文档声明的长度须一致（provider 中途截断时立即报错，别等到解析期）
            if (fromLen > 0 && written != fromLen) {
                throw CopyException("拷贝不完整：$dest（期望 $fromLen，实得 $written）")
            }
        }
        return dest
    }
}
