package com.example.xiaofucamera.data.parser.shp

import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile

/**
 * 一条原始 SHP 记录。
 *
 * [content] = 记录头之后的 shapeType + 几何（不含 8 字节记录头）；
 * [offset] = 该 content 在文件里的绝对偏移（用于点选时按偏移重读原始环）。
 */
data class ShpRecord(
    val index: Int,
    val offset: Long,
    val content: ByteArray
) {
    // data class 带 ByteArray 必须手写 equals/hashCode，否则比较的是引用
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ShpRecord) return false
        return index == other.index && offset == other.offset && content.contentEquals(other.content)
    }

    override fun hashCode(): Int {
        var result = index
        result = 31 * result + offset.hashCode()
        result = 31 * result + content.contentHashCode()
        return result
    }
}

/**
 * SHP 记录读取的**唯一底层入口**（r57a G1/G2 收敛点）。
 *
 * 现状（12-05）：`ShpParser` 与 `ShapefileImporter` 各有一份 `beInt/leInt/readFully`，
 * 且"按偏移读单条记录"藏在 Importer 私有方法里。本类把这两件事收成一处：
 * - [records]：流式遍历（不整文件读入，单条 > 32MB 跳过并记日志，与现行为一致）；
 * - [readAt]：按文件偏移重读单条 content（点选原始环校验用）。
 *
 * ⚠️ **尚未接线**：生产代码还没有调用方，单测是唯一消费者。按 r57a 设计稿 §3.1，
 * 接线要同时改 `ShpParser` / `ShapefileImporter`（决策点 1，待批复）；在那之前
 * 现有两份实现保持原样，避免"改一半"的中间态。
 */
object ShpRecordReader {

    const val FILE_MAGIC = 9994

    /** 单条记录上限：与 [ShpParser] 的 32MB 红线一致。 */
    const val MAX_RECORD_BYTES = 32 * 1024 * 1024

    private const val HEADER_BYTES = 100
    private const val RECORD_HEADER_BYTES = 8
    private const val BUFFER_BYTES = 64 * 1024

    /**
     * 流式遍历记录。文件头 magic 不对时返回空序列（可能是 zip 或其他格式）。
     *
     * 截断/损坏时**安静停下**并保留已读记录（与 [ShpParser] 的 break 语义一致）。
     */
    fun records(input: InputStream, fileNameHint: String = "SHP图层"): Sequence<ShpRecord> = sequence {
        val stream = if (input is BufferedInputStream) {
            input
        } else {
            BufferedInputStream(input, BUFFER_BYTES)
        }

        val header = ByteArray(HEADER_BYTES)
        if (!ShpBytes.readFully(stream, header, HEADER_BYTES)) return@sequence
        if (ShpBytes.beInt(header, 0) != FILE_MAGIC) return@sequence

        val recordHeader = ByteArray(RECORD_HEADER_BYTES)
        var index = 0
        var position = HEADER_BYTES.toLong()
        while (true) {
            if (!ShpBytes.readFully(stream, recordHeader, RECORD_HEADER_BYTES)) break
            val contentWords = ShpBytes.beInt(recordHeader, 4)
            // 长度按 16-bit word 计；负数/溢出说明文件截断或损坏
            if (contentWords <= 0 || contentWords > Int.MAX_VALUE / 2) break
            val contentBytes = contentWords * 2
            val contentOffset = position + RECORD_HEADER_BYTES
            if (contentBytes > MAX_RECORD_BYTES) {
                android.util.Log.w(
                    "XC_Shp",
                    "$fileNameHint：第 ${index + 1} 条记录 $contentBytes B 超过 " +
                        "$MAX_RECORD_BYTES B 上限，已跳过"
                )
                if (!ShpBytes.skipFully(stream, contentBytes.toLong(), BUFFER_BYTES)) break
                position += RECORD_HEADER_BYTES + contentBytes
                index++
                continue
            }
            val content = ByteArray(contentBytes)
            if (!ShpBytes.readFully(stream, content, contentBytes)) break
            yield(ShpRecord(index = index, offset = contentOffset, content = content))
            position += RECORD_HEADER_BYTES + contentBytes
            index++
        }
    }

    /**
     * 按文件偏移重读单条 content。
     *
     * @return null = 偏移/长度越界、文件读失败或长度非法（调用方按"原始环不可用"降级）。
     */
    fun readAt(file: File, offset: Long, contentLength: Int): ByteArray? {
        if (offset < 0L || contentLength <= 0 || contentLength > MAX_RECORD_BYTES) return null
        if (!file.isFile || file.length() < offset + contentLength) return null
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(offset)
                val buffer = ByteArray(contentLength)
                raf.readFully(buffer)
                buffer
            }
        }.getOrNull()
    }
}
