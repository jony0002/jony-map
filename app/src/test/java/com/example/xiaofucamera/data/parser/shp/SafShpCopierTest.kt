package com.example.xiaofucamera.data.parser.shp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/**
 * v0.2.1 第 1/2 件单测（纯 JVM）：SAF 拷贝循环、zip-SHP dbf 有无两分支、
 * 目录授权缓存决策。
 *
 * ⚠️ 条目序回归（2026-11-10 复查发现并修复）：zip 单遍流式「边解边配对」在
 * .dbf 条目排前于 .shp 时必漏（字母序 d<p<s，按名压缩的包 dbf 几乎必然在前），
 * 已改两遍扫描（第 1 遍选 shp 条目名，第 2 遍按名拷贝）——测试锁定该语义。
 */
class SafShpCopierTest {

    @get:Rule
    val tmp = TemporaryFolder()

    // ---- 工具：内存 zip ----

    private fun zipBytes(vararg entries: Pair<String, ByteArray>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zos ->
            for ((name, data) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return bos.toByteArray()
    }

    private fun extract(
        zip: ByteArray,
        destDir: java.io.File,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): SafShpCopier.ShpSet? {
        val shpEntry = SafShpCopier.scanFirstShpEntry(ByteArrayInputStream(zip))
            ?: return null
        return SafShpCopier.extractShpEntries(
            ByteArrayInputStream(zip), shpEntry, destDir, onProgress = onProgress
        )
    }

    // ---- zip-SHP：dbf 有无两分支 + 条目序回归 ----

    @Test
    fun `zip dbf prj 排在 shp 之前也能配对（条目序回归）`() {
        val shp = Random(1).nextBytes(64)
        val dbf = Random(2).nextBytes(32)
        val prj = "GEOGCS".toByteArray()
        // 字母序压缩：dbf < prj < shp（真实压缩包常见序，单遍流式必漏的形态）
        val zip = zipBytes("t10.dbf" to dbf, "t10.prj" to prj, "t10.shp" to shp)
        val dir = tmp.newFolder()
        val set = extract(zip, dir)!!
        assertEquals("t10.shp", set.shpFile.name)
        assertArrayEquals(shp, set.shpFile.readBytes())
        assertTrue("dbf 必须配对成功（条目序回归）", set.dbfFile != null)
        assertArrayEquals(dbf, set.dbfFile!!.readBytes())
        assertTrue(set.prjFile != null)
        assertArrayEquals(prj, set.prjFile!!.readBytes())
    }

    @Test
    fun `zip 仅 shp 无 dbf → 纯渲染分支（dbfFile 为 null）`() {
        val shp = Random(3).nextBytes(48)
        val zip = zipBytes("t10.shp" to shp)
        val set = extract(zip, tmp.newFolder())!!
        assertArrayEquals(shp, set.shpFile.readBytes())
        assertNull("无 dbf → dbfFile 为 null（调用方建纯渲染层 + Toast 明示）", set.dbfFile)
        assertNull(set.prjFile)
    }

    @Test
    fun `zip 大小写混合与子目录条目按 basename 配对`() {
        val shp = "SHPDATA".toByteArray()
        val dbf = "DBFDATA".toByteArray()
        // shp 带子目录前缀、dbf 大写扩展名（provider 导出的包常见混排）
        val zip = zipBytes("DATA/T10.SHP" to shp, "T10.DBF" to dbf)
        val dir = tmp.newFolder()
        val set = extract(zip, dir)!!
        assertEquals("T10.shp", set.shpFile.name)
        assertArrayEquals(shp, set.shpFile.readBytes())
        assertTrue(set.dbfFile != null)
        assertArrayEquals(dbf, set.dbfFile!!.readBytes())
    }

    @Test
    fun `zip 无 shp 条目 → null（回落 KML KMZ 链）`() {
        val zip = zipBytes("a.kml" to "<kml/>".toByteArray(), "readme.txt" to "x".toByteArray())
        assertNull(SafShpCopier.scanFirstShpEntry(ByteArrayInputStream(zip)))
        assertNull(extract(zip, tmp.newFolder()))
    }

    // ---- 修复项 2（r22）：件名收集（诊断文案的证据） ----

    @Test
    fun `scanZipEntryNames 列出 basename 且不含目录条目`() {
        val zip = zipBytes(
            "out/t1500.shp" to ByteArray(8),
            "out/t1500.dbf" to ByteArray(8),
            "out/t1500.shx" to ByteArray(8),
            "out/t1500.prj" to ByteArray(8),
        )
        val names = SafShpCopier.scanZipEntryNames(ByteArrayInputStream(zip))
        assertEquals(listOf("t1500.shp", "t1500.dbf", "t1500.shx", "t1500.prj"), names)
    }

    @Test
    fun `scanZipEntryNames 尊重 limit 上限（防超大包刷屏）`() {
        val entries = (1..30).map { "f$it.txt" to ByteArray(1) }.toTypedArray()
        val zip = zipBytes(*entries)
        assertEquals(5, SafShpCopier.scanZipEntryNames(ByteArrayInputStream(zip), limit = 5).size)
    }

    @Test
    fun `extractShpEntries 顺路回报全部件名（供缺件提示）`() {
        val zip = zipBytes(
            "t9.shx" to ByteArray(4),
            "t9.dbf" to ByteArray(4),
            "t9.shp" to ByteArray(4),
        )
        val seen = ArrayList<String>()
        SafShpCopier.extractShpEntries(
            ByteArrayInputStream(zip), "t9.shp", tmp.newFolder(),
            onEntry = { seen.add(it) },
        ) { _, _ -> }
        assertEquals(listOf("t9.shx", "t9.dbf", "t9.shp"), seen)
    }

    @Test
    fun `zip 解压进度回报累计等于条目字节和`() {
        val shp = Random(4).nextBytes(200_000)
        val dbf = Random(5).nextBytes(100_000)
        val zip = zipBytes("t10.dbf" to dbf, "t10.shp" to shp)
        val seen = ArrayList<Long>()
        val set = extract(zip, tmp.newFolder()) { copied, _ -> seen.add(copied) }!!
        val totalBytes = (shp.size + dbf.size).toLong()
        assertEquals(totalBytes, seen.last())
        assertTrue("进度须单调不减", seen.zipWithNext().all { (a, b) -> a <= b })
        assertTrue("至少多次回报", seen.size >= 2)
    }

    // ---- 拷贝循环 ----

    @Test
    fun `copyStream 全量拷贝字节一致且进度单调`() {
        val data = Random(6).nextBytes(1_000_000) // > BUFFER(256KB)，多 chunk
        val dest = java.io.File(tmp.newFolder(), "big.shp")
        val seen = ArrayList<Int>()
        SafShpCopier.copyStream(
            ByteArrayInputStream(data), data.size.toLong(), dest
        ) { n -> seen.add(n) }
        assertArrayEquals(data, dest.readBytes())
        assertEquals(data.size.toLong(), seen.sum().toLong())
        assertTrue("每次回调都是正增量", seen.all { it > 0 })
        assertTrue("1MB 应产生多次 chunk 回报", seen.size >= 3)
    }

    @Test
    fun `copyStream 截断流立即报错不静默`() {
        val data = ByteArray(500) { it.toByte() }
        val dest = java.io.File(tmp.newFolder(), "cut.shp")
        val e = runCatching {
            SafShpCopier.copyStream(
                ByteArrayInputStream(data), 1000L, dest
            ) { }
        }.exceptionOrNull()
        assertTrue("截断必须抛 CopyException", e is SafShpCopier.CopyException)
        assertTrue(e!!.message!!.contains("拷贝不完整"))
    }

    @Test
    fun `copyStream 未知长度（流式 zip 条目）不校验完整性`() {
        val data = "stream-entry".toByteArray()
        val dest = java.io.File(tmp.newFolder(), "s.shp")
        SafShpCopier.copyStream(ByteArrayInputStream(data), -1L, dest) { }
        assertArrayEquals(data, dest.readBytes())
    }

    // ---- 目录授权缓存决策 ----

    @Test
    fun `授权缓存 无缓存或空白 → 需弹选框`() {
        assertNull(SafShpCopier.resolveCachedTreeRaw(null, listOf("content://tree/x")))
        assertNull(SafShpCopier.resolveCachedTreeRaw("", listOf("content://tree/x")))
        assertNull(SafShpCopier.resolveCachedTreeRaw("  ", listOf("content://tree/x")))
    }

    @Test
    fun `授权缓存 授权仍在名单内才复用`() {
        val tree = "content://com.android.externalstorage.documents/tree/primary%3ADownload"
        assertEquals(
            tree,
            SafShpCopier.resolveCachedTreeRaw(tree, listOf("content://tree/other", tree))
        )
        assertNull("授权已被用户撤销（不在持久化名单）→ 重弹选框", SafShpCopier.resolveCachedTreeRaw(tree, listOf("content://tree/other")))
        assertNull("无任何持久化授权 → 重弹选框", SafShpCopier.resolveCachedTreeRaw(tree, emptyList()))
    }
}
