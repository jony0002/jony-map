package com.example.xiaofucamera.core.layer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 阶段 3 R1（Q-FD-09 / Q-FD-14 甲 / T-FD-22）：迁移归档三段式纯文件工具。
 *
 * 口径：归档根 `<dataRoot 同级>/archive/shp/<层>_<yyyyMMdd_HHmmss>/`（公共根 = JonyMap/archive/shp，
 * 私有根同构）；复制 → 源/归档逐件 md5 → manifest 回读 → 才由调用方删源；任一步失败保留源与归档。
 */
class LayerArchiveTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun sampleManifest(
        sourceDir: File,
        archiveDir: File,
        files: List<LayerArchive.ArchivedFile>,
    ) = LayerArchive.Manifest(
        layerName = "小班",
        sourceDir = sourceDir.absolutePath,
        archiveDir = archiveDir.absolutePath,
        files = files,
        featureCount = 2,
        fieldCount = 1,
        fields = listOf("NAME"),
        nameField = "NAME",
        mainDbLayerId = 7,
        jonyidStart = 1,
        jonyidEnd = 2,
        jonyidMapping = "源要素序号i(0基) → JONY(i+1)",
        vfd = ShpMigrationRules.VFD_IDS.associateWith { ShpMigrationRules.PASS },
        vfdSummary = "PASS",
        createdAt = "2026-12-25T10:00:00+08:00",
        appVersion = "1.2.0-test",
        device = "jvm",
    )

    @Test
    fun `归档根与数据根同构_公共根与私有根两种形态`() {
        val publicRoot = tmp.newFolder("pub")
        val dataRoot = LayerDirectory.dataRoot(publicRoot)
        assertEquals(File(publicRoot, "JonyMap/archive/shp"), LayerArchive.archiveRoot(dataRoot))
        assertEquals(LayerDirectory.archiveShpRoot(publicRoot), LayerArchive.archiveRoot(dataRoot))
        // A11+ 无 MANAGE：私有根 <extFiles>/layers → <extFiles>/archive/shp（同构，同一条公式）
        val ext = tmp.newFolder("extfiles")
        assertEquals(File(ext, "archive/shp"), LayerArchive.archiveRoot(File(ext, "layers")))
    }

    @Test
    fun `归档目录命名 层名_yyyyMMdd_HHmmss 且已存在追加序号不覆盖`() {
        val dataRoot = File(tmp.root, "data")
        val millis = 1_767_000_000_000L
        val ts = LayerArchive.timestamp(millis)
        assertTrue(ts.matches(Regex("\\d{8}_\\d{6}")))
        val first = LayerArchive.archiveDir(dataRoot, "小班", millis)
        assertEquals("小班_$ts", first.name)
        assertEquals(File(tmp.root, "archive/shp"), first.parentFile)
        assertTrue(first.mkdirs())
        val second = LayerArchive.archiveDir(dataRoot, "小班", millis)
        assertEquals("小班_${ts}_2", second.name)
        assertTrue(second.mkdirs())
        assertEquals("小班_${ts}_3", LayerArchive.archiveDir(dataRoot, "小班", millis).name)
    }

    @Test
    fun `md5 与相对文件清单_含子目录斜杠分隔`() {
        val dir = tmp.newFolder("src")
        File(dir, "a.shp").writeText("abc")
        File(File(dir, "sub").apply { mkdirs() }, "b.dbf").writeText("xyz")
        assertEquals("900150983cd24fb0d6963f7d28e17f72", LayerArchive.md5(File(dir, "a.shp")))
        assertEquals(listOf("a.shp", "sub/b.dbf"), LayerArchive.relativeFiles(dir))
        assertEquals(emptyList<String>(), LayerArchive.relativeFiles(File(dir, "不存在")))
    }

    @Test
    fun `T-FD-22 三段式 复制_逐件md5_manifest回读 且篡改被检出`() {
        val src = tmp.newFolder("data_小班")
        File(src, "小班.shp").writeText("shp-bytes")
        File(src, "小班.dbf").writeText("dbf-bytes")
        val dataRoot = src.parentFile
        val archiveDir = LayerArchive.archiveDir(dataRoot, "小班", 1_767_000_000_000L)
        // 第一段：复制
        val rels = LayerArchive.copyAll(src, archiveDir)
        assertEquals(listOf("小班.dbf", "小班.shp"), rels)
        assertTrue(File(archiveDir, "小班.shp").isFile)
        // 第二段：源/归档逐件 md5 一致
        val (mismatch, archived) = LayerArchive.verifyMd5(src, archiveDir, rels)
        assertTrue(mismatch.isEmpty())
        assertEquals(2, archived.size)
        assertTrue(archived.all { it.md5 == LayerArchive.md5(File(archiveDir, it.name)) })
        assertTrue(archived.all { it.size == File(archiveDir, it.name).length() })
        // 第三段：写 manifest + 回读相等 + 归档复核通过
        val manifest = sampleManifest(src, archiveDir, archived)
        val back = LayerArchive.writeManifest(archiveDir, manifest)
        assertNotNull(back)
        assertEquals(manifest, back)
        assertTrue(File(archiveDir, LayerArchive.MANIFEST_NAME).isFile)
        assertTrue(LayerArchive.verifyArchive(archiveDir, back!!))
        assertEquals(
            manifest,
            LayerArchive.decodeManifest(
                File(archiveDir, LayerArchive.MANIFEST_NAME).readText(Charsets.UTF_8)
            ),
        )
        // 归档文件被改 → verifyArchive false 且 verifyMd5 检出不一致（失败保留，不删源）
        File(archiveDir, "小班.dbf").writeText("tampered")
        assertFalse(LayerArchive.verifyArchive(archiveDir, back))
        val (mismatch2, _) = LayerArchive.verifyMd5(src, archiveDir, rels)
        assertEquals(listOf("小班.dbf"), mismatch2)
    }

    @Test
    fun `verifyMd5 缺件与缺归档文件都算不一致`() {
        val src = tmp.newFolder("s2")
        File(src, "a.shp").writeText("1")
        val archiveDir = tmp.newFolder("a2")
        val (mismatch, archived) = LayerArchive.verifyMd5(src, archiveDir, listOf("a.shp", "缺.dbf"))
        assertEquals(listOf("a.shp", "缺.dbf"), mismatch)
        assertTrue(archived.isEmpty())
    }

    @Test
    fun `manifest schema 不符或损坏拒绝解码`() {
        val mf = sampleManifest(tmp.newFolder("s3"), tmp.newFolder("a3"), emptyList())
        val json = LayerArchive.encodeManifest(mf)
        assertNotNull(LayerArchive.decodeManifest(json))
        assertEquals(mf, LayerArchive.decodeManifest(json))
        assertNull(LayerArchive.decodeManifest(json.replace(LayerArchive.SCHEMA, "jony.archive.shp.v9")))
        assertNull(LayerArchive.decodeManifest("{broken"))
    }
}
