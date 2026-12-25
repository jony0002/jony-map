package com.example.xiaofucamera.core.layer

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 阶段 3 R1（Q-FD-09 / Q-FD-14 甲）：迁移归档的三段式纯文件工具。
 *
 * 口径（钉死）：
 * - 归档根：`<dataRoot 同级>/archive/shp/<层名>_<yyyyMMdd_HHmmss>/`——公共根时即
 *   `JonyMap/archive/shp/…`，A11+ 无 MANAGE 私有根时即 `getExternalFilesDir(null)/archive/shp/…`
 *   （与 [ShpDataRoot] 私有根 `…/layers/` 同构，统一公式 `File(dataRoot.parentFile, "archive/shp")`）；
 * - `manifest.json` 记：层名、源路径、归档路径、文件清单+md5+大小、要素数（行数）、字段数+字段名、
 *   JONYID 映射（1..N 源序号）、V-FD 校验结果、时间、`app_version`；
 * - 顺序：**复制全部文件 → 两端逐件 md5 一致 → 写 manifest → 校验 manifest 可读** → 才由调用方删源；
 *   任一步失败保留源与归档，不直接删源（Q-FD-14 甲）。
 */
object LayerArchive {

    const val MANIFEST_NAME = "manifest.json"
    const val SCHEMA = "jony.archive.shp.v1"

    @Serializable
    data class ArchivedFile(
        val name: String,
        val md5: String,
        val size: Long,
    )

    @Serializable
    data class Manifest(
        val schema: String = SCHEMA,
        val layerName: String,
        val sourceDir: String,
        val archiveDir: String,
        val files: List<ArchivedFile>,
        val featureCount: Int,
        val fieldCount: Int,
        val fields: List<String>,
        val nameField: String? = null,
        val mainDbLayerId: Long,
        val jonyidStart: Long,
        val jonyidEnd: Long,
        val jonyidMapping: String,
        val vfd: Map<String, String>,
        val vfdSummary: String,
        val createdAt: String,
        val appVersion: String,
        val device: String,
    )

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
    }

    /** 归档根：与 dataRoot 同构（公共根 `JonyMap/archive/shp`，私有根 `<extFiles>/archive/shp`）。 */
    fun archiveRoot(dataRoot: File): File {
        val parent = dataRoot.parentFile ?: dataRoot
        return File(File(parent, LayerDirectory.ARCHIVE_FOLDER), LayerDirectory.ARCHIVE_SHP_FOLDER)
    }

    fun timestamp(millis: Long): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(millis))

    /** 目标归档目录：`<archiveRoot>/<层名>_<时间戳>`（已存在则追加 `_2`… 不覆盖既有证据）。 */
    fun archiveDir(dataRoot: File, layerName: String, millis: Long): File {
        val root = archiveRoot(dataRoot)
        val base = "${layerName}_${timestamp(millis)}"
        var candidate = File(root, base)
        var i = 2
        while (candidate.exists()) {
            candidate = File(root, "${base}_$i")
            i++
        }
        return candidate
    }

    fun encodeManifest(manifest: Manifest): String =
        json.encodeToString(Manifest.serializer(), manifest)

    /** 解析 + schema 校验；损坏/未知 schema 返回 null。 */
    fun decodeManifest(text: String): Manifest? {
        val parsed = runCatching { json.decodeFromString(Manifest.serializer(), text) }.getOrNull()
            ?: return null
        if (parsed.schema != SCHEMA) return null
        return parsed
    }

    /** 单文件 MD5（小写十六进制）。 */
    fun md5(file: File): String {
        val digest = MessageDigest.getInstance("MD5")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** 目录内全部普通文件的相对路径（`/` 分隔，按路径排序；不含目录本身）。 */
    fun relativeFiles(dir: File): List<String> {
        if (!dir.isDirectory) return emptyList()
        return dir.walkTopDown()
            .filter { it.isFile }
            .mapNotNull { it.relativeToOrNull(dir)?.invariantSeparatorsPath }
            .sorted()
            .toList()
    }

    /**
     * 第一段：复制 [sourceDir] 全部文件到 [targetDir]（保留相对路径）。失败抛异常，调用方保留源。
     * 返回复制的相对路径清单。
     */
    fun copyAll(sourceDir: File, targetDir: File): List<String> {
        val rels = relativeFiles(sourceDir)
        if (!targetDir.isDirectory && !targetDir.mkdirs()) {
            throw IllegalStateException("归档目录不可建：${targetDir.absolutePath}")
        }
        for (rel in rels) {
            val src = File(sourceDir, rel)
            val dst = File(targetDir, rel)
            dst.parentFile?.let { p -> if (!p.isDirectory) p.mkdirs() }
            src.inputStream().use { ins ->
                dst.outputStream().use { outs -> ins.copyTo(outs, 64 * 1024) }
            }
        }
        return rels
    }

    /**
     * 第二段：两端逐件 md5 比对（源目录 vs 归档目录）。
     * @return 不一致清单（空 = 全部一致）；同时返回源侧 md5 表供 manifest。
     */
    fun verifyMd5(sourceDir: File, archiveDir: File, rels: List<String>): Pair<List<String>, List<ArchivedFile>> {
        val mismatches = ArrayList<String>()
        val archived = ArrayList<ArchivedFile>(rels.size)
        for (rel in rels) {
            val src = File(sourceDir, rel)
            val dst = File(archiveDir, rel)
            if (!src.isFile || !dst.isFile) {
                mismatches += rel
                continue
            }
            val srcMd5 = md5(src)
            val dstMd5 = md5(dst)
            if (srcMd5 != dstMd5) {
                mismatches += rel
                continue
            }
            archived += ArchivedFile(name = rel, md5 = srcMd5, size = src.length())
        }
        return mismatches to archived
    }

    /** 第三段：写 manifest 并回读校验（返回回读对象；不可读/不等 → null）。 */
    fun writeManifest(archiveDir: File, manifest: Manifest): Manifest? {
        val file = File(archiveDir, MANIFEST_NAME)
        val tmp = File(archiveDir, "$MANIFEST_NAME.tmp")
        val text = encodeManifest(manifest)
        tmp.writeText(text, Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            tmp.copyTo(file, overwrite = true)
            tmp.delete()
        }
        val back = runCatching { decodeManifest(file.readText(Charsets.UTF_8)) }.getOrNull() ?: return null
        return back.takeIf { it == manifest }
    }

    /** 回滚/审计用：按 manifest 校验归档目录当前内容（文件齐 + md5 一致）。 */
    fun verifyArchive(archiveDir: File, manifest: Manifest): Boolean {
        if (!File(archiveDir, MANIFEST_NAME).isFile) return false
        val rels = manifest.files.map { it.name }
        val actual = relativeFiles(archiveDir).filter { it != MANIFEST_NAME }
        if (actual != rels.sorted()) return false
        return manifest.files.all { f ->
            val file = File(archiveDir, f.name)
            file.isFile && file.length() == f.size && md5(file) == f.md5
        }
    }
}
