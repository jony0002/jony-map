package com.example.xiaofucamera.data.layer

import com.example.xiaofucamera.core.layer.CachedFeatureRef
import java.io.File
import java.io.RandomAccessFile

/**
 * SHP 要素 bbox/偏移索引器（块2a-2 §3.2 / §5.4）。
 *
 * 只读 `.shp`（**不修改源文件**），逐条记录读 8 字节记录头 + 内容前缀（最多 36 字节），
 * 不建几何对象、不读属性：
 * - `offset` = **记录头起始字节偏移**（与 `SpotGeometryStore` 同口径：读原始环时 `seek(offset + 8)`）；
 * - `contentLen` = 记录内容字节数（不含 8 字节记录头）；
 * - bbox：
 *   - 点（1/11/21）→ 取 X/Y 自身；
 *   - 线/面/多点/多面体（3/5/8/13/15/18/23/25/28/31）→ 取记录内容自带的 box（偏移 4..36，原值不转换）；
 *   - NullShape（0）→ 无 bbox，**跳过该行**（fid 仍按记录序号前进，保持与 DBF 行号对齐）；
 * - 截断/损坏：与 `ShpRecordReader` 同口径——**安静停在最后一条完整记录**（[Result.truncated]=true），
 *   不静默错位；单条 > 32MB 与 `ShpRecordReader` 一致跳过（fid 前进）。
 *
 * ⚠️ 抽样口径差异：`probe.featureCount` 优先取 DBF 头声明记录数；本索引器数的是 `.shp` 实际完整记录。
 * 两者不一致时由编排层记日志（不静默补行）。
 */
object LayerFeatureIndexer {

    private const val HEADER_BYTES = 100
    private const val RECORD_HEADER_BYTES = 8
    private const val FILE_MAGIC = 9994
    private const val MAX_RECORD_BYTES = 32 * 1024 * 1024
    private const val PREFIX_BYTES = 36

    private val POINT_TYPES = setOf(1, 11, 21)
    private val BOX_TYPES = setOf(3, 5, 8, 13, 15, 18, 23, 25, 28, 31)

    data class Result(
        val features: List<CachedFeatureRef>,
        /** 读到的记录总数（含被跳过的 NullShape/超限记录）。 */
        val recordCount: Int,
        /** 无 bbox 被跳过的记录数（NullShape / 未知类型）。 */
        val skippedNoBbox: Int,
        /** 是否因截断/损坏提前停止。 */
        val truncated: Boolean,
    )

    /**
     * 索引一个 `.shp`。
     *
     * @throws IllegalArgumentException 文件不足 100 字节或 magic 不是 9994（与 `ShapefileImporter.probe` 同口径拒绝）
     */
    fun index(shpFile: File): Result {
        val features = ArrayList<CachedFeatureRef>()
        var skippedNoBbox = 0
        var truncated = false
        var recordIndex = 0
        RandomAccessFile(shpFile, "r").use { raf ->
            val fileLen = raf.length()
            if (fileLen < HEADER_BYTES) {
                throw IllegalArgumentException("SHP 头不完整：${shpFile.name}")
            }
            val header = ByteArray(HEADER_BYTES)
            raf.readFully(header)
            val magic = beInt(header, 0)
            require(magic == FILE_MAGIC) { "不是合法的 .shp（magic=$magic）：${shpFile.name}" }

            val recordHeader = ByteArray(RECORD_HEADER_BYTES)
            val prefix = ByteArray(PREFIX_BYTES)
            var pos = HEADER_BYTES.toLong()
            while (true) {
                if (pos == fileLen) break
                if (pos + RECORD_HEADER_BYTES > fileLen) {
                    truncated = true
                    break
                }
                raf.seek(pos)
                raf.readFully(recordHeader)
                val contentWords = beInt(recordHeader, 4)
                if (contentWords <= 0 || contentWords > Int.MAX_VALUE / 2) {
                    truncated = true
                    break
                }
                val contentBytes = contentWords * 2
                val contentStart = pos + RECORD_HEADER_BYTES
                if (contentStart + contentBytes > fileLen) {
                    truncated = true
                    break
                }
                if (contentBytes > MAX_RECORD_BYTES) {
                    // 与 ShpRecordReader 一致：超限记录跳过，fid 仍按记录序号前进
                    recordIndex++
                    pos = contentStart + contentBytes
                    continue
                }
                val toRead = minOf(contentBytes, PREFIX_BYTES)
                raf.seek(contentStart)
                raf.readFully(prefix, 0, toRead)
                val shapeType = leInt(prefix, 0)
                val bbox = bboxOf(shapeType, prefix, toRead, contentBytes)
                val finiteBbox = bbox != null && bbox.all { it.isFinite() }
                if (bbox == null || !finiteBbox) {
                    if (bbox != null) {
                        // 坐标非有限值（损坏记录）：跳过该行，不让 NaN/Inf 进库/R-tree
                        skippedNoBbox++
                    } else if (shapeType == 0 || !POINT_TYPES.contains(shapeType) && !BOX_TYPES.contains(shapeType)) {
                        skippedNoBbox++
                    } else {
                        // 声称是已知类型但内容长度不够 → 记录损坏，停在最后一条完整记录
                        truncated = true
                        break
                    }
                } else {
                    if (pos > Int.MAX_VALUE) {
                        throw IllegalStateException("SHP 记录偏移超出 32 位范围：${shpFile.name}")
                    }
                    features.add(
                        CachedFeatureRef(
                            fid = recordIndex,
                            minX = bbox[0],
                            minY = bbox[1],
                            maxX = bbox[2],
                            maxY = bbox[3],
                            offset = pos.toInt(),
                            contentLen = contentBytes,
                        )
                    )
                }
                recordIndex++
                pos = contentStart + contentBytes
            }
        }
        return Result(
            features = features,
            recordCount = recordIndex,
            skippedNoBbox = skippedNoBbox,
            truncated = truncated,
        )
    }

    /** 返回 `[minX, minY, maxX, maxY]`；类型无 bbox 返回 null；内容不足返回 null（由调用方区分类型判断）。 */
    private fun bboxOf(shapeType: Int, buf: ByteArray, available: Int, contentBytes: Int): DoubleArray? {
        if (shapeType == 0) return null
        if (POINT_TYPES.contains(shapeType)) {
            if (contentBytes < 20 || available < 20) return null
            val x = leDouble(buf, 4)
            val y = leDouble(buf, 12)
            return doubleArrayOf(x, y, x, y)
        }
        if (BOX_TYPES.contains(shapeType)) {
            if (contentBytes < 36 || available < 36) return null
            return doubleArrayOf(leDouble(buf, 4), leDouble(buf, 12), leDouble(buf, 20), leDouble(buf, 28))
        }
        return null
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

    private fun leDouble(b: ByteArray, off: Int): Double {
        var v = 0L
        for (i in 7 downTo 0) v = (v shl 8) or (b[off + i].toLong() and 0xFF)
        return Double.fromBits(v)
    }
}
