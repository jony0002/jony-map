package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.SelectedSpot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * 阶段 2 照片键单测（T-P2-31~38；纸面 §5.4）。
 *
 * 钉死：主库层照片键 = JONYID（ArchivePathResolver 零改动推导）；旧 F 号目录**只读**合并
 * （不迁移不双写）；非主库层不触发旧映射；导出附件递归仍含旧目录。
 */
class PhotoLegacyKeyResolverTest {

    private fun withTemp(block: (File) -> Unit) {
        val root = Files.createTempDirectory("p2-photo").toFile()
        try {
            block(root)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun touch(dir: File, name: String, mtime: Long) {
        if (!dir.isDirectory) dir.mkdirs()
        val f = File(dir, name)
        f.writeBytes(byteArrayOf(1, 2, 3))
        f.setLastModified(mtime)
    }

    // ---- T-P2-31 新键推导 ----

    @Test
    fun `T-P2-31 ArchivePathResolver 主库 SelectedSpot 推导 JONY 目录`() {
        val sel = SelectedSpot(packName = "小班", spotId = "JONY1", rawSpotId = "F001", featureIndex = 0)
        assertEquals("小班/JONY1", ArchivePathResolver.resolve(sel))
        // 无 spot → 直接拍照（行为不变）
        assertEquals("直接拍照", ArchivePathResolver.resolve(null))
    }

    @Test
    fun `T-P2-32 SpotPhotoDirectory 推导 JONY 路径段_清洗规则不变`() {
        withTemp { root ->
            val dir = SpotPhotoDirectory.spotPhotoDir(root, "小班/JONY1")
            assertTrue(dir.absolutePath.replace('\\', '/').endsWith("DCIM/JonyMap/小班/JONY1"))
            // MediaStore relative_path 与直读目录同源（同一套段清洗）
            assertEquals("DCIM/JonyMap/小班/JONY1/", SpotPhotoDirectory.mediaRelativePath("小班/JONY1"))
            // 清洗规则不变：非法字符逐个替换为 _，相对段过滤，JONY<n> 段本身不被改写
            assertEquals("DCIM/JonyMap/L_1/JONY12/", SpotPhotoDirectory.mediaRelativePath("L:1/JONY12"))
            assertEquals("DCIM/JonyMap/JONY1/", SpotPhotoDirectory.mediaRelativePath("../JONY1"))
            assertEquals("DCIM/JonyMap/小 班/JONY1/", SpotPhotoDirectory.mediaRelativePath("小 班/JONY1"))
            assertEquals(
                listOf("DCIM", "JonyMap"),
                SpotPhotoDirectory.activeSegments(),
            )
        }
    }

    @Test
    fun `T-P2-36 主库层新照片只落 JONY 目录_SPOT 段清洗不变`() {
        withTemp { root ->
            val dir = SpotPhotoDirectory.spotPhotoDir(root, "小班/JONY1")
            assertTrue(dir.absolutePath.replace('\\', '/').endsWith("DCIM/JonyMap/小班/JONY1"))
            // 旧 F 目录不会被推导（写入侧只经 ArchivePathResolver → JONY）
            val legacy = SpotPhotoDirectory.spotPhotoDir(root, "小班/F001")
            assertEquals(false, dir == legacy)
        }
    }

    // ---- T-P2-33/34 readDirs ----

    @Test
    fun `T-P2-33 新旧目录并存_只读返回新在前旧在后_不创建目录`() {
        withTemp { root ->
            val newDir = SpotPhotoDirectory.spotPhotoDir(root, "L/JONY1")
            val oldDir = SpotPhotoDirectory.spotPhotoDir(root, "L/F001")
            newDir.mkdirs()
            oldDir.mkdirs()
            val dirs = PhotoLegacyKeyResolver.readDirs(root, "L", "JONY1", "F001")
            assertEquals(listOf(newDir, oldDir), dirs)
            // 只读：不新建目录
            val missingOld = SpotPhotoDirectory.spotPhotoDir(root, "L/F999")
            val dirsMissing = PhotoLegacyKeyResolver.readDirs(root, "L", "JONY1", "F999")
            assertEquals(listOf(newDir), dirsMissing)
            assertTrue(!missingOld.exists())
        }
    }

    @Test
    fun `T-P2-34 旧目录不存在_raw 空_清洗后同 key 都不重复返回`() {
        withTemp { root ->
            val newDir = SpotPhotoDirectory.spotPhotoDir(root, "L/JONY1")
            newDir.mkdirs()
            // raw 空
            assertEquals(listOf(newDir), PhotoLegacyKeyResolver.readDirs(root, "L", "JONY1", null))
            assertEquals(listOf(newDir), PhotoLegacyKeyResolver.readDirs(root, "L", "JONY1", "   "))
            // 清洗后同 key
            assertEquals(listOf(newDir), PhotoLegacyKeyResolver.readDirs(root, "L", "JONY1", "JONY1"))
            // 旧目录形态清洗：F/001 → F_001 且存在才纳入
            val sanitized = SpotPhotoDirectory.spotPhotoDir(root, "L/F_001")
            sanitized.mkdirs()
            assertEquals(
                listOf(newDir, sanitized),
                PhotoLegacyKeyResolver.readDirs(root, "L", "JONY1", "F/001"),
            )
            assertEquals("F_001", PhotoLegacyKeyResolver.legacyDirName("F/001"))
            assertNull(PhotoLegacyKeyResolver.legacyDirName(""))
            assertNull(PhotoLegacyKeyResolver.legacyDirName(null))
        }
    }

    // ---- T-P2-35 合并列举排序与同名优先 ----

    @Test
    fun `T-P2-35 合并列举按时间倒序_同名以新目录优先`() {
        withTemp { root ->
            val newDir = SpotPhotoDirectory.spotPhotoDir(root, "L/JONY1")
            val oldDir = SpotPhotoDirectory.spotPhotoDir(root, "L/F001")
            touch(newDir, "same.jpg", 1_000L)
            touch(oldDir, "same.jpg", 2_000L)
            touch(oldDir, "old_only.jpg", 3_000L)
            touch(newDir, "new_only.jpg", 4_000L)
            val photos = PhotoLegacyKeyResolver.listPhotos(root, "L", "JONY1", "F001")
            assertEquals(
                listOf("new_only.jpg", "old_only.jpg", "same.jpg"),
                photos.map { it.name },
            )
            // 同名取新目录那份（路径含 JONY1）
            val same = photos.first { it.name == "same.jpg" }
            assertTrue(same.file.absolutePath.replace('\\', '/').contains("/L/JONY1/"))
        }
    }

    // ---- T-P2-37 非主库层不触发旧映射 ----

    @Test
    fun `T-P2-37 allowLegacy=false 只读 spotId 目录`() {
        withTemp { root ->
            val newDir = SpotPhotoDirectory.spotPhotoDir(root, "L/san")
            val legacyDir = SpotPhotoDirectory.spotPhotoDir(root, "L/raw")
            touch(newDir, "a.jpg", 1_000L)
            touch(legacyDir, "b.jpg", 2_000L)
            val dirs = PhotoLegacyKeyResolver.readDirs(root, "L", "san", "raw", allowLegacy = false)
            assertEquals(listOf(newDir), dirs)
            val photos = PhotoLegacyKeyResolver.listPhotos(root, "L", "san", "raw", allowLegacy = false)
            assertEquals(listOf("a.jpg"), photos.map { it.name })
        }
    }

    // ---- T-P2-38 导出附件仍含旧目录（递归既有行为回归） ----

    @Test
    fun `T-P2-38 导出附件递归收集含旧 F 目录与新 JONY 目录`() {
        withTemp { root ->
            val photoRoot = SpotPhotoDirectory.photoRoot(root)
            val newDir = SpotPhotoDirectory.spotPhotoDir(root, "L/JONY1")
            val oldDir = SpotPhotoDirectory.spotPhotoDir(root, "L/F001")
            touch(newDir, "new.jpg", 1_000L)
            touch(oldDir, "old.jpg", 2_000L)
            val pairs = com.example.xiaofucamera.data.store.MainDbBridge
                .photoAttachmentPairs(photoRoot, "L")
            assertEquals(
                setOf("L/JONY1/new.jpg", "L/F001/old.jpg"),
                pairs.map { it.second }.toSet(),
            )
        }
    }
}
