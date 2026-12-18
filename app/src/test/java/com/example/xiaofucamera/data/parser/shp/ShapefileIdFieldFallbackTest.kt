package com.example.xiaofucamera.data.parser.shp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream

/**
 * 修复项 1（v0.2.2 / r22）：同名图层残留 ID 字段配置的降级。
 *
 * 现场成因（2026-11-26，两份同名 t1500 数据）：
 * - Mate 20 Pro 的点数据 6 个字段：ID/NAME/SP/DBH/HGT/AGE，用户选了 NAME；
 * - Mate 9 的面数据 54 个字段，**没有 NAME**；
 * - 导入按图层名带出记忆字段 NAME → 旧实现 `check(idIdx >= 0)` 直接抛
 *   「ID 字段不存在：NAME」，整次导入失败（数据完好，用户只看到建层失败）。
 *
 * 现约定：字段不存在 → 不失败，回退 **DBF 第一个字段**，并经回调上报
 * （原字段, 实际字段），由 UI 用 Toast 明确告知「已改用 XX」。
 */
class ShapefileIdFieldFallbackTest {

    @get:Rule
    val tmp = TemporaryFolder()

    // ---- 构造最小 shp/dbf ----

    private fun writeShp(file: File, count: Int = 2): File {
        DataOutputStream(FileOutputStream(file)).use { out ->
            val contentLen = 48 + 16 * 5
            val header = ByteArray(100)
            writeBeInt(header, 0, 9994)
            writeBeInt(header, 24, (100 + count * (8 + contentLen)) / 2)
            writeLeInt(header, 32, 5)
            out.write(header)
            for (i in 0 until count) {
                val x0 = i * 100.0
                val pts = listOf(
                    x0 to 0.0, x0 + 100 to 0.0, x0 + 100 to 100.0, x0 to 100.0, x0 to 0.0
                )
                val c = ByteArray(contentLen)
                writeLeInt(c, 0, 5)
                writeLeDouble(c, 4, x0); writeLeDouble(c, 12, 0.0)
                writeLeDouble(c, 20, x0 + 100); writeLeDouble(c, 28, 100.0)
                writeLeInt(c, 36, 1); writeLeInt(c, 40, 5); writeLeInt(c, 44, 0)
                pts.forEachIndexed { p, (x, y) ->
                    writeLeDouble(c, 48 + p * 16, x)
                    writeLeDouble(c, 48 + p * 16 + 8, y)
                }
                val rh = ByteArray(8)
                writeBeInt(rh, 0, i + 1)
                writeBeInt(rh, 4, contentLen / 2)
                out.write(rh); out.write(c)
            }
        }
        return file
    }

    /** fields = (名, 类型, 长度)；rows 每行按字段顺序给值（不足补空）。 */
    private fun writeDbf(
        file: File,
        fields: List<Triple<String, Char, Int>>,
        rows: List<List<String>>,
    ): File {
        val headerLength = 32 + 32 * fields.size + 1
        val recordLength = 1 + fields.sumOf { it.third }
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x03, 0x63, 0x0C, 0x1F))
        fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
        fun le32(v: Int) = byteArrayOf(
            v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte()
        )
        out.write(le32(rows.size)); out.write(le16(headerLength)); out.write(le16(recordLength))
        repeat(16) { out.write(0) }; out.write(0); out.write(0x4D); repeat(2) { out.write(0) }
        fields.forEach { (name, type, len) ->
            out.write(name.toByteArray(Charsets.US_ASCII).copyOf(11))
            out.write(type.code); repeat(4) { out.write(0) }
            out.write(len); out.write(0); repeat(14) { out.write(0) }
        }
        out.write(0x0D)
        rows.forEach { row ->
            out.write(0x20)
            fields.forEachIndexed { i, (_, _, len) ->
                val bytes = ByteArray(len) { 0x20 }
                val src = (row.getOrNull(i) ?: "").toByteArray(Charsets.US_ASCII)
                System.arraycopy(src, 0, bytes, 0, minOf(len, src.size))
                out.write(bytes)
            }
        }
        file.writeBytes(out.toByteArray())
        return file
    }

    private fun writeLeInt(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v shr 8) and 0xFF).toByte()
        b[off + 2] = ((v shr 16) and 0xFF).toByte()
        b[off + 3] = ((v shr 24) and 0xFF).toByte()
    }

    private fun writeBeInt(b: ByteArray, off: Int, v: Int) {
        b[off] = ((v shr 24) and 0xFF).toByte()
        b[off + 1] = ((v shr 16) and 0xFF).toByte()
        b[off + 2] = ((v shr 8) and 0xFF).toByte()
        b[off + 3] = (v and 0xFF).toByte()
    }

    private fun writeLeDouble(b: ByteArray, off: Int, v: Double) {
        val bits = java.lang.Double.doubleToLongBits(v)
        for (i in 0 until 8) b[off + i] = (bits shr (8 * i)).toByte()
    }

    // ---- 三分支 ----

    @Test
    fun `分支一_残留配置字段不存在_回退第一个字段并上报`() {
        val shp = writeShp(tmp.newFile("t1500.shp"), count = 2)
        writeDbf(
            tmp.newFile("t1500.dbf"),
            fields = listOf(
                Triple("OBJECTID", 'N', 9),
                Triple("SHENG", 'C', 2),
            ),
            rows = listOf(listOf("1", "43"), listOf("2", "43")),
        )
        var reported: Pair<String, String>? = null
        val layer = ShapefileImporter.build(
            shpFile = shp,
            idField = "NAME",
            onIdFieldFallback = { requested, used -> reported = requested to used },
        )
        assertEquals("NAME" to "OBJECTID", reported)
        assertEquals("OBJECTID", layer.idField)
        // 降级后必须真的能点选（不是只改了个字段名）
        assertEquals(listOf("1", "2"), layer.selectableIndices.map { layer.spotIds[it] })
    }

    @Test
    fun `分支二_字段存在_不降级不上报`() {
        val shp = writeShp(tmp.newFile("t1500.shp"), count = 2)
        writeDbf(
            tmp.newFile("t1500.dbf"),
            fields = listOf(
                Triple("OBJECTID", 'N', 9),
                Triple("SHENG", 'C', 2),
            ),
            rows = listOf(listOf("1", "43"), listOf("2", "44")),
        )
        var called = false
        val layer = ShapefileImporter.build(
            shpFile = shp,
            idField = "SHENG",
            onIdFieldFallback = { _, _ -> called = true },
        )
        assertEquals(false, called)
        assertEquals("SHENG", layer.idField)
        assertEquals(listOf("43", "44"), layer.selectableIndices.map { layer.spotIds[it] })
    }

    @Test
    fun `分支三_无残留配置_纯渲染层不上报`() {
        val shp = writeShp(tmp.newFile("t1500.shp"), count = 2)
        writeDbf(
            tmp.newFile("t1500.dbf"),
            fields = listOf(Triple("OBJECTID", 'N', 9)),
            rows = listOf(listOf("1"), listOf("2")),
        )
        var called = false
        val layer = ShapefileImporter.build(
            shpFile = shp,
            idField = null,
            onIdFieldFallback = { _, _ -> called = true },
        )
        assertEquals(false, called)
        assertEquals("", layer.idField)
        assertTrue("纯渲染层不应有任何可选图斑", layer.selectableIndices.isEmpty())
        assertNull(layer.spotIds[0])
    }
}
