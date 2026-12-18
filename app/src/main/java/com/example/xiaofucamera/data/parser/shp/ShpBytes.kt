package com.example.xiaofucamera.data.parser.shp

import java.io.InputStream

/**
 * SHP 字节序读写**唯一实现**（r57a G1 收敛点）。
 *
 * 收敛前：`ShpParser` 有一份 `readBEInt/readLEInt/readLEDouble/readLELong`，
 * `ShapefileImporter` 有一份 `beInt/leInt/leDouble`，两边各自维护——
 * 历史上「.prj 直通容差」那个坑就只在一侧修过（见 `simplificationTolerance` 注释）。
 *
 * ESRI Shapefile 的字节序是混的：**文件头与记录头是大端**，
 * **记录内容（shapeType/box/parts/points）是小端**，所以两个方向的读法都必须留。
 */
internal object ShpBytes {

    /** 读满 [length] 字节；流提前结束返回 false（等价于"越界就停"）。 */
    fun readFully(stream: InputStream, buffer: ByteArray, length: Int = buffer.size): Boolean {
        var read = 0
        while (read < length) {
            val n = stream.read(buffer, read, length - read)
            if (n <= 0) return false
            read += n
        }
        return true
    }

    /** 丢弃 [length] 字节；流提前结束返回 false。 */
    fun skipFully(stream: InputStream, length: Long, bufferBytes: Int = 64 * 1024): Boolean {
        var remaining = length
        val sink = ByteArray(minOf(bufferBytes.toLong(), maxOf(remaining, 1L)).toInt())
        while (remaining > 0) {
            val n = stream.read(sink, 0, minOf(remaining, sink.size.toLong()).toInt())
            if (n <= 0) return false
            remaining -= n
        }
        return true
    }

    fun beInt(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)

    fun leInt(b: ByteArray, off: Int): Int =
        (b[off].toInt() and 0xFF) or
            ((b[off + 1].toInt() and 0xFF) shl 8) or
            ((b[off + 2].toInt() and 0xFF) shl 16) or
            ((b[off + 3].toInt() and 0xFF) shl 24)

    fun leDouble(b: ByteArray, off: Int): Double {
        var v = 0L
        for (i in 7 downTo 0) v = (v shl 8) or (b[off + i].toLong() and 0xFF)
        return Double.fromBits(v)
    }
}
