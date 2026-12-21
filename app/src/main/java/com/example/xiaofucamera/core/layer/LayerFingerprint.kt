package com.example.xiaofucamera.core.layer

import java.io.File
import java.security.MessageDigest

/**
 * 图层目录指纹（块2a-2，拍板 D：mtime + size + 文件集合 + sidecar 内容 hash）。
 *
 * 输入构造（[computeForDir]）：
 * - 目录名；
 * - 实际存在的组文件（shp/shx/dbf/prj/cpg）各自 `name|size|mtime`；
 * - sidecar 自身 `name|size|mtime` + **内容 SHA-256**（sidecar 很小，直接哈希全文）。
 *
 * 口径：
 * - 任一文件增删（文件集合变）/ size 变 / mtime 变 / sidecar 内容变 → 指纹变 → 该层重扫；
 * - 排序后拼接再 SHA-256，顺序无关、结果稳定；
 * - ⛔ 不对大 SHP 做全文 hash（1GB 级代价违背缓存目标）；「极端同秒同 size 且内容变」可能漏检（拍板 D 接受）。
 */
object LayerFingerprint {

    data class FileStamp(val name: String, val size: Long, val mtime: Long)

    fun compute(dirName: String, files: List<FileStamp>, sidecarHash: String): String {
        val sb = StringBuilder()
        sb.append(dirName).append('\n')
        for (f in files.sortedBy { it.name }) {
            sb.append(f.name).append('|').append(f.size).append('|').append(f.mtime).append('\n')
        }
        sb.append("sidecar=").append(sidecarHash)
        return sha256Hex(sb.toString().toByteArray(Charsets.UTF_8))
    }

    /** 计算一个图层目录的指纹；目录缺失/无 sidecar/不可读 → null。 */
    fun computeForDir(dir: File): String? {
        if (!dir.isDirectory) return null
        val dirName = dir.name
        val sidecarFile = File(dir, LayerFileNaming.sidecarName(dirName))
        if (!sidecarFile.isFile) return null
        val sidecarBytes = runCatching { sidecarFile.readBytes() }.getOrNull() ?: return null
        val stamps = ArrayList<FileStamp>()
        for (name in LayerFileNaming.groupFileNames(dirName)) {
            val f = File(dir, name)
            if (f.isFile) stamps.add(FileStamp(name, f.length(), f.lastModified()))
        }
        stamps.add(FileStamp(sidecarFile.name, sidecarFile.length(), sidecarFile.lastModified()))
        return compute(dirName, stamps, sha256Hex(sidecarBytes))
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val out = StringBuilder(digest.size * 2)
        for (b in digest) out.append(String.format("%02x", b))
        return out.toString()
    }
}
