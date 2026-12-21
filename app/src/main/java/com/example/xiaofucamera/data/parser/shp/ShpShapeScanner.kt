package com.example.xiaofucamera.data.parser.shp

import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream

/**
 * SHP 记录 shapeType 扫描（块2a-3）：只读每条记录的 8 字节记录头 + 4 字节 shapeType，
 * 跳过记录内容（不建几何对象），用于判定混合类型 / Z·M / 不支持类型。
 *
 * 截断/损坏时停在已读处（与 [ShpRecordReader.records] 的安静停语义一致）。
 */
object ShpShapeScanner {

    private const val HEADER_BYTES = 100
    private const val RECORD_HEADER_BYTES = 8
    private const val BUFFER_BYTES = 64 * 1024

    fun scanRecordShapeTypes(shpFile: File): Set<Int> {
        if (!shpFile.isFile) return emptySet()
        return runCatching {
            FileInputStream(shpFile).use { raw ->
                val input = BufferedInputStream(raw, BUFFER_BYTES)
                val header = ByteArray(HEADER_BYTES)
                if (!ShpBytes.readFully(input, header, HEADER_BYTES)) return emptySet()
                if (ShpBytes.beInt(header, 0) != ShpRecordReader.FILE_MAGIC) return emptySet()
                val types = LinkedHashSet<Int>()
                val recHeader = ByteArray(RECORD_HEADER_BYTES)
                val shapeTypeBuf = ByteArray(4)
                while (true) {
                    if (!ShpBytes.readFully(input, recHeader, RECORD_HEADER_BYTES)) break
                    val contentWords = ShpBytes.beInt(recHeader, 4)
                    if (contentWords <= 0 || contentWords > Int.MAX_VALUE / 2) break
                    val contentBytes = contentWords * 2
                    if (contentBytes < 4) {
                        if (!ShpBytes.skipFully(input, contentBytes.toLong(), BUFFER_BYTES)) break
                        continue
                    }
                    if (!ShpBytes.readFully(input, shapeTypeBuf, 4)) break
                    types.add(ShpBytes.leInt(shapeTypeBuf, 0))
                    if (!ShpBytes.skipFully(input, (contentBytes - 4).toLong(), BUFFER_BYTES)) break
                }
                types
            }
        }.getOrDefault(emptySet())
    }
}
