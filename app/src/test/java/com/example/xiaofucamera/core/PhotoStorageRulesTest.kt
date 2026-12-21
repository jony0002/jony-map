package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 照片路径单源规则测试（块2a-1，R3 拍板 5 / R4 补条 3，P-01 ~ P-08）。
 */
class PhotoStorageRulesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    // P-01 常量 + P-09 回退已生效（2026-12-21 真机 Android 10：MediaStore Images 拒绝
    // Primary directory Documents，仅允许 [DCIM, Pictures] → 按 R4 补条 3 切回退根）
    @Test
    fun `P-01 归档根常量与回退常量`() {
        assertEquals("Documents/JonyMap/photos", SpotPhotoDirectory.RELATIVE_ROOT)
        assertEquals("DCIM/JonyMap", SpotPhotoDirectory.FALLBACK_RELATIVE_ROOT)
        assertEquals(SpotPhotoDirectory.FALLBACK_RELATIVE_ROOT, SpotPhotoDirectory.ACTIVE_RELATIVE_ROOT)
        assertEquals(listOf("DCIM", "JonyMap"), SpotPhotoDirectory.activeSegments())
    }

    @Test
    fun `P-09 回退开关已切到DCIM并保持单源`() {
        assertEquals(SpotPhotoDirectory.FALLBACK_RELATIVE_ROOT, SpotPhotoDirectory.ACTIVE_RELATIVE_ROOT)
        assertEquals("DCIM/JonyMap/", SpotPhotoDirectory.mediaRelativePathPrefix())
        assertTrue(SpotPhotoDirectory.mediaRelativePath("林地/916").startsWith("DCIM/JonyMap/"))
    }

    // P-02 spotPhotoDir 以生效归档根（回退后 DCIM/JonyMap）为根
    @Test
    fun `P-02 spotPhotoDir 以项目路径为根`() {
        val root = tmp.root
        val dir = SpotPhotoDirectory.spotPhotoDir(root, "林地/916")
        assertEquals(
            File(root, "DCIM/JonyMap/林地/916").absolutePath,
            dir.absolutePath,
        )
        assertEquals(
            File(root, SpotPhotoDirectory.ACTIVE_RELATIVE_ROOT).absolutePath,
            SpotPhotoDirectory.photoRoot(root).absolutePath,
        )
    }

    // P-03 MediaStore relative_path 生成（含尾斜杠）
    @Test
    fun `P-03 MediaStore相对路径与查询前缀同源`() {
        assertEquals("DCIM/JonyMap/", SpotPhotoDirectory.mediaRelativePathPrefix())
        assertEquals(
            "DCIM/JonyMap/林地/916/",
            SpotPhotoDirectory.mediaRelativePath("林地/916"),
        )
        assertEquals(
            "DCIM/JonyMap/",
            SpotPhotoDirectory.mediaRelativePath(""),
        )
        // 清洗规则与 spotPhotoDir 一致
        assertEquals(
            "DCIM/JonyMap/a_b/t_x/",
            SpotPhotoDirectory.mediaRelativePath("a*b/t:x"),
        )
        val dir = SpotPhotoDirectory.spotPhotoDir(tmp.root, "林地/916")
        assertTrue(dir.absolutePath.replace('\\', '/').endsWith("/DCIM/JonyMap/林地/916"))
    }

    // P-04 查询前缀同源（Gallery 用的前缀 = mediaRelativePathPrefix）
    @Test
    fun `P-04 查询前缀随单点开关派生`() {
        val prefix = SpotPhotoDirectory.mediaRelativePathPrefix()
        assertTrue(prefix.startsWith(SpotPhotoDirectory.ACTIVE_RELATIVE_ROOT))
        assertEquals(SpotPhotoDirectory.ACTIVE_RELATIVE_ROOT + "/", prefix)
        assertFalse(prefix.contains("Documents"))
    }

    // P-05 关于页文案指向新路径且保留隔离/不迁移说明
    @Test
    fun `P-05 关于页文案指向新路径`() {
        val candidates = listOf(
            File("src/main/res/values/strings.xml"),
            File("app/src/main/res/values/strings.xml"),
        )
        val file = candidates.firstOrNull { it.isFile }
        assertTrue("找不到 strings.xml（cwd=${File(".").absolutePath}）", file != null)
        val text = file!!.readText(Charsets.UTF_8)
        val line = text.lines().firstOrNull { it.contains("about_photo_dir_note") }
        assertTrue(line != null)
        assertTrue(line!!.contains("DCIM/JonyMap"))
        assertFalse(line.contains("Documents/JonyMap"))
        assertTrue(line.contains("JONY外业相机"))
        assertTrue(line.contains("不迁移"))
    }

    // P-06 所有派生路径/查询同源（单点开关：都从 ACTIVE_RELATIVE_ROOT 派生）
    @Test
    fun `P-06 派生路径全部同源`() {
        val root = tmp.root
        val active = SpotPhotoDirectory.ACTIVE_RELATIVE_ROOT
        assertEquals(File(root, active), SpotPhotoDirectory.photoRoot(root))
        assertEquals(active + "/", SpotPhotoDirectory.mediaRelativePathPrefix())
        assertTrue(SpotPhotoDirectory.mediaRelativePath("x/y").startsWith(active + "/"))
        assertTrue(SpotPhotoDirectory.spotPhotoDir(root, "x/y").absolutePath.endsWith(active.replace('/', File.separatorChar) + File.separator + "x" + File.separator + "y"))
        assertEquals(active, ArchiveLayerPath.ROOT_MARKER)
    }

    // P-08 门禁：main 源码不再直接使用 Environment.DIRECTORY_DCIM 拼照片路径
    @Test
    fun `P-08 主源码无DIRECTORY_DCIM硬编码照片路径`() {
        val roots = listOf(File("src/main/java"), File("app/src/main/java")).filter { it.isDirectory }
        assertTrue(roots.isNotEmpty())
        val hits = ArrayList<String>()
        roots.forEach { root ->
            root.walkTopDown().filter { it.isFile && it.extension == "kt" }.forEach { f ->
                val rel = f.relativeTo(root).invariantSeparatorsPath
                if (rel.startsWith("com/example/xiaofucamera/core/ar/")) return@forEach
                f.readLines(Charsets.UTF_8).forEachIndexed { idx, line ->
                    if (line.contains("DIRECTORY_DCIM")) hits.add("$rel:${idx + 1}: ${line.trim()}")
                }
            }
        }
        assertTrue("仍存在 DIRECTORY_DCIM 硬编码：$hits", hits.isEmpty())
    }
}
