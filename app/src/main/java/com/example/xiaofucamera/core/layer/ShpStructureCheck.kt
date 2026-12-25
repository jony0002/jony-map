package com.example.xiaofucamera.core.layer

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

/**
 * SHP / SHX 结构检查纯函数（阶段 3 R1，Q-FD-11 / D-A10-03 选 A：**判定口径不放宽**）。
 *
 * 从 `ShpLayerAppender.scanShp` / `ShpLayerDeleter.scanShp` / `scanShxCount` 的写前门抄出，
 * 文案与判定次序逐字一致（`ShpLayerAppenderTest` / `ShpLayerDeleterTest` 的非法夹具原文案
 * `recordNo 非连续（期望 2，实际 1）` 必须原样复现）。R1 不动旧写侧文件，R2 删除旧写侧后
 * 本对象是唯一结构检查实现；**改这里必须同步对照旧实现与夹具单测，禁止放宽**。
 */
object ShpStructureCheck {

    const val MAGIC = 9994
    const val HEADER_BYTES = 100

    data class ShpScanResult(
        val valid: Boolean,
        val count: Int,
        val shapeType: Int,
        val fileLengthWords: Int,
        val reason: String?,
    )

    /** `.shp` 记录区结构扫描：recordNo 必须 1..N 连续、记录边界/文件长度自洽。 */
    fun scanShp(shpFile: File): ShpScanResult {
        val empty = ShpScanResult(false, 0, 0, 0, "未知")
        val fileLen = shpFile.length()
        if (fileLen < HEADER_BYTES) return empty.copy(reason = "文件不足 100 字节")
        val header = ByteArray(HEADER_BYTES)
        FileInputStream(shpFile).use { raw ->
            val input = BufferedInputStream(raw, 64 * 1024)
            if (!readFully(input, header, 0, header.size)) return empty.copy(reason = "头不完整")
            if (beInt(header, 0) != MAGIC) return empty.copy(reason = "magic 非法")
            val fileLenWords = beInt(header, 24)
            val shapeType = leInt(header, 32)
            var count = 0
            var pos = HEADER_BYTES.toLong()
            val recHeader = ByteArray(8)
            while (true) {
                val first = input.read()
                if (first < 0) break
                recHeader[0] = first.toByte()
                if (!readFully(input, recHeader, 1, 7)) {
                    return ShpScanResult(false, count, shapeType, fileLenWords, "记录头不完整")
                }
                val recordNo = beInt(recHeader, 0)
                val contentWords = beInt(recHeader, 4)
                if (contentWords <= 0 || contentWords > Int.MAX_VALUE / 2) {
                    return ShpScanResult(false, count, shapeType, fileLenWords, "contentLen 非法")
                }
                if (recordNo != count + 1) {
                    return ShpScanResult(
                        false, count, shapeType, fileLenWords,
                        "recordNo 非连续（期望 ${count + 1}，实际 $recordNo）"
                    )
                }
                val contentBytes = contentWords.toLong() * 2
                val recEnd = pos + 8 + contentBytes
                if (recEnd > fileLen) {
                    return ShpScanResult(false, count, shapeType, fileLenWords, "记录超出文件长度")
                }
                if (!skipFully(input, contentBytes)) {
                    return ShpScanResult(false, count, shapeType, fileLenWords, "记录内容不完整")
                }
                pos = recEnd
                count++
            }
            if (pos != fileLen) {
                return ShpScanResult(false, count, shapeType, fileLenWords, "记录区末尾与文件长度不一致")
            }
            if (fileLenWords.toLong() * 2 != fileLen) {
                return ShpScanResult(false, count, shapeType, fileLenWords, "头文件长度与文件大小不一致")
            }
            return ShpScanResult(true, count, shapeType, fileLenWords, null)
        }
    }

    /** SHX 记录数：`(len-100)/8`，且头 magic/文件长度（50+4N）自洽；否则 -1。 */
    fun scanShxCount(shxFile: File): Int {
        val len = shxFile.length()
        if (len < 100 || (len - 100) % 8 != 0L) return -1
        val count = ((len - 100) / 8).toInt()
        val header = ByteArray(100)
        FileInputStream(shxFile).use { input ->
            if (!readFully(input, header, 0, 100)) return -1
        }
        if (beInt(header, 0) != MAGIC) return -1
        if (beInt(header, 24) != 50 + 4 * count) return -1
        return count
    }

    private fun readFully(input: InputStream, buf: ByteArray, off: Int, len: Int): Boolean {
        var read = 0
        while (read < len) {
            val n = input.read(buf, off + read, len - read)
            if (n <= 0) return false
            read += n
        }
        return true
    }

    private fun skipFully(input: InputStream, length: Long): Boolean {
        var remaining = length
        val sink = ByteArray(64 * 1024)
        while (remaining > 0) {
            val n = input.read(sink, 0, minOf(sink.size.toLong(), remaining).toInt())
            if (n <= 0) return false
            remaining -= n
        }
        return true
    }

    private fun beInt(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)

    private fun leInt(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)
}
