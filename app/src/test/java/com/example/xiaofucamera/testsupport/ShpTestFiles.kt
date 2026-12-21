package com.example.xiaofucamera.testsupport

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 2a-3 测试用最小 SHP/DBF 构造器（JVM 单测）：生成真实可被 ShapefileImporter/ShpParser 读取的
 * 点/线/面 SHP（含记录）与 DBF（含字段描述符与记录）。
 */
object ShpTestFiles {

    data class DbfSpec(val fields: List<Field>, val rows: List<List<String>>) {
        data class Field(val name: String, val type: Char, val length: Int, val decimals: Int = 0)
    }

    fun writeShpPoints(file: File, points: List<Pair<Double, Double>>, shapeType: Int = 1) {
        val recs = points.map { (x, y) ->
            val content = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(1).putDouble(x).putDouble(y).array()
            content
        }
        writeShp(file, shapeType, recs, points.flatMap { listOf(it.first, it.second) })
    }

    fun writeShpPolyline(file: File, lines: List<List<Pair<Double, Double>>>, shapeType: Int = 3) {
        val parts = lines.map { pts ->
            val n = pts.size
            val buf = ByteBuffer.allocate(48 + n * 16).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(3)
            putBox(buf, pts)
            buf.putInt(1)
            buf.putInt(n)
            buf.putInt(0)
            pts.forEach { buf.putDouble(it.first); buf.putDouble(it.second) }
            buf.array()
        }
        writeShp(file, shapeType, parts, lines.flatten().flatMap { listOf(it.first, it.second) })
    }

    fun writeShpPolygon(file: File, rings: List<List<Pair<Double, Double>>>, shapeType: Int = 5) {
        val recs = rings.map { pts ->
            val n = pts.size
            val buf = ByteBuffer.allocate(48 + n * 16).order(ByteOrder.LITTLE_ENDIAN)
            buf.putInt(5)
            putBox(buf, pts)
            buf.putInt(1)
            buf.putInt(n)
            buf.putInt(0)
            pts.forEach { buf.putDouble(it.first); buf.putDouble(it.second) }
            buf.array()
        }
        writeShp(file, shapeType, recs, rings.flatten().flatMap { listOf(it.first, it.second) })
    }

    /** 直接给记录 content 字节（混合/异常类型测试用）。 */
    fun writeShpRaw(file: File, headerShapeType: Int, contents: List<ByteArray>, xy: List<Double>) {
        writeShp(file, headerShapeType, contents, xy)
    }

    private fun putBox(buf: ByteBuffer, pts: List<Pair<Double, Double>>) {
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        pts.forEach { (x, y) ->
            if (x < minX) minX = x
            if (y < minY) minY = y
            if (x > maxX) maxX = x
            if (y > maxY) maxY = y
        }
        buf.putDouble(minX); buf.putDouble(minY); buf.putDouble(maxX); buf.putDouble(maxY)
    }

    private fun writeShp(file: File, shapeType: Int, contents: List<ByteArray>, xy: List<Double>) {
        val header = ByteArray(100)
        val full = ByteBuffer.allocate(100 + contents.sumOf { 8 + it.size })
        val headerBuf = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
        headerBuf.putInt(0, 9994)
        headerBuf.putInt(24, (100 + contents.sumOf { 8 + it.size }) / 2)
        headerBuf.putInt(28, 1000) // 需 LE 写
        // 用小端重写 28/32 与 bbox
        val le = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        le.putInt(28, 1000)
        le.putInt(32, shapeType)
        var minX = Double.POSITIVE_INFINITY
        var minY = Double.POSITIVE_INFINITY
        var maxX = Double.NEGATIVE_INFINITY
        var maxY = Double.NEGATIVE_INFINITY
        for (i in xy.indices step 2) {
            val x = xy[i]; val y = xy[i + 1]
            if (x < minX) minX = x
            if (y < minY) minY = y
            if (x > maxX) maxX = x
            if (y > maxY) maxY = y
        }
        if (xy.isNotEmpty()) {
            le.putDouble(36, minX); le.putDouble(44, minY); le.putDouble(52, maxX); le.putDouble(60, maxY)
        }
        full.put(header)
        var offsetWords = 50
        contents.forEachIndexed { i, c ->
            val rec = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
            rec.putInt(i + 1)
            rec.putInt(c.size / 2)
            full.put(rec.array())
            full.put(c)
            offsetWords += 4 + c.size / 2
        }
        file.writeBytes(full.array())
    }

    fun writeDbf(file: File, spec: DbfSpec) {
        val headerLength = 32 + 32 * spec.fields.size + 1
        val recordLength = 1 + spec.fields.sumOf { it.length }
        val out = ByteArrayOutputStream()
        val head = ByteBuffer.allocate(32).order(ByteOrder.LITTLE_ENDIAN)
        head.put(0, 0x03)
        head.put(1, 126) // 2026
        head.put(2, 12)
        head.put(3, 21)
        head.putInt(4, spec.rows.size)
        head.putShort(8, headerLength.toShort())
        head.putShort(10, recordLength.toShort())
        head.put(29, 0)
        out.write(head.array())
        for (f in spec.fields) {
            val desc = ByteArray(32)
            val nameBytes = f.name.toByteArray(Charsets.US_ASCII)
            require(nameBytes.size <= 10)
            nameBytes.copyInto(desc, 0)
            desc[11] = f.type.code.toByte()
            desc[16] = f.length.toByte()
            desc[17] = f.decimals.toByte()
            out.write(desc)
        }
        out.write(0x0D)
        for (row in spec.rows) {
            val rec = ByteArray(recordLength) { 0x20 }
            rec[0] = 0x20
            var off = 1
            for (i in spec.fields.indices) {
                val f = spec.fields[i]
                val v = row.getOrElse(i) { "" }
                val bytes = v.toByteArray(Charsets.UTF_8)
                when (f.type) {
                    'N', 'F' -> {
                        val start = off + f.length - v.length
                        v.toByteArray(Charsets.US_ASCII).copyInto(rec, start.coerceAtLeast(off))
                    }
                    else -> bytes.copyInto(rec, off, 0, minOf(bytes.size, f.length))
                }
                off += f.length
            }
            out.write(rec)
        }
        out.write(0x1A)
        file.writeBytes(out.toByteArray())
    }
}
