package com.example.xiaofucamera.data.writer.shp

import com.example.xiaofucamera.data.parser.shp.ShpBytes
import com.example.xiaofucamera.data.parser.shp.ShpRecordReader
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.IOException

/**
 * SHX 索引构建/重建（块2a-3）：由 `.shp` 记录头生成 `.shx`（100 字节头 + 每记录 8 字节：
 * 大端「记录头偏移(16-bit word) / 内容长度(16-bit word)」），与 [ShpRecordReader] 同口径。
 *
 * 用途：
 * - 导入源缺 `.shx` 时补齐（只读 `.shp`，不改源文件）；
 * - 块3 追加记录后更新索引（复用同一实现）。
 */
object ShxBuilder {

    private const val HEADER_BYTES = 100
    private const val RECORD_HEADER_BYTES = 8
    private const val BUFFER_BYTES = 64 * 1024

    /**
     * 按 [shpFile] 重建 [shxFile]（覆盖写）。
     *
     * @throws IOException `.shp` 头非法/读取失败
     */
    fun rebuild(shpFile: File, shxFile: File) {
        if (!shpFile.isFile) throw IOException("找不到 .shp：${shpFile.absolutePath}")
        val header = ByteArray(HEADER_BYTES)
        FileInputStream(shpFile).use { raw ->
            val input = BufferedInputStream(raw, BUFFER_BYTES)
            if (!ShpBytes.readFully(input, header, HEADER_BYTES)) throw IOException(".shp 头不完整")
            if (ShpBytes.beInt(header, 0) != ShpRecordReader.FILE_MAGIC) {
                throw IOException("不是合法的 .shp（magic=${ShpBytes.beInt(header, 0)}）")
            }
            val out = ByteArrayOutputStream(HEADER_BYTES + 256)
            // 先占位写头，记录条目收集完再回填文件长度（word 数 = 50 + 4×记录数）
            val entries = ArrayList<Pair<Int, Int>>()
            var offsetWords = HEADER_BYTES / 2 // 50
            val recHeader = ByteArray(RECORD_HEADER_BYTES)
            while (true) {
                if (!ShpBytes.readFully(input, recHeader, RECORD_HEADER_BYTES)) break
                val contentWords = ShpBytes.beInt(recHeader, 4)
                if (contentWords <= 0 || contentWords > Int.MAX_VALUE / 2) break
                val contentBytes = contentWords * 2
                entries.add(offsetWords to contentWords)
                offsetWords += RECORD_HEADER_BYTES / 2 + contentWords
                if (!ShpBytes.skipFully(input, contentBytes.toLong(), BUFFER_BYTES)) {
                    // 截断：该条记录不完整，不计入索引（与 ShpRecordReader 停读一致）
                    entries.removeAt(entries.size - 1)
                    break
                }
            }
            val outHeader = header.copyOf()
            // SHX 文件长度 = 50（头）+ 4×记录数（每条 8 字节 = 4 word），与 SHP 记录偏移无关
            writeBeInt(outHeader, 24, HEADER_BYTES / 2 + entries.size * 4)
            out.write(outHeader)
            for ((off, len) in entries) {
                val buf = ByteArray(8)
                writeBeInt(buf, 0, off)
                writeBeInt(buf, 4, len)
                out.write(buf)
            }
            shxFile.writeBytes(out.toByteArray())
        }
    }

    private fun writeBeInt(b: ByteArray, off: Int, v: Int) {
        b[off] = ((v shr 24) and 0xFF).toByte()
        b[off + 1] = ((v shr 16) and 0xFF).toByte()
        b[off + 2] = ((v shr 8) and 0xFF).toByte()
        b[off + 3] = (v and 0xFF).toByte()
    }
}
