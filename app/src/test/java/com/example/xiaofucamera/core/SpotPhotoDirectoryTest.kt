package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * v0.2.1 第 8 件：图斑照片目录推导 + 直读纯函数测试。
 * 写入侧真实结构（块2a-1 R3 拍板 5）：Documents/JonyMap/photos/{layerBase}/{spotId}/，无日期子层。
 */
class SpotPhotoDirectoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    // ---- 目录推导 ----

    @Test
    fun `推导 - 标准层与图斑两级路径`() {
        val root = tmp.root
        val dir = SpotPhotoDirectory.spotPhotoDir(root, "t1500/916")
        assertEquals(
            listOf("Documents", "JonyMap", "photos", "t1500", "916"),
            dir.toPath().toList().map { it.toString() }.takeLast(5)
        )
    }

    @Test
    fun `推导 - 空路径落到归档根`() {
        val root = tmp.root
        val dir = SpotPhotoDirectory.spotPhotoDir(root, "")
        assertEquals("photos", dir.name)
        assertEquals("JonyMap", dir.parentFile?.name)
        assertEquals("Documents", dir.parentFile?.parentFile?.name)
        assertEquals(root, dir.parentFile?.parentFile?.parentFile)
    }

    @Test
    fun `推导 - 空段与相对段被过滤`() {
        val root = tmp.root
        val dir = SpotPhotoDirectory.spotPhotoDir(root, "/t1500//../916/")
        assertEquals(
            listOf("Documents", "JonyMap", "photos", "t1500", "916"),
            dir.toPath().toList().map { it.toString() }.takeLast(5)
        )
    }

    @Test
    fun `推导 - 段清洗与写入侧契约同规则`() {
        val root = tmp.root
        // 非法字符 → _（SpotIdSanitizer 契约规则）
        val dir = SpotPhotoDirectory.spotPhotoDir(root, "a*b/t:x")
        assertEquals(
            listOf("Documents", "JonyMap", "photos", "a_b", "t_x"),
            dir.toPath().toList().map { it.toString() }.takeLast(5)
        )
    }

    // ---- 目录直读 ----

    private fun newFile(dir: File, name: String, lastModified: Long): File {
        val f = File(dir, name)
        f.writeBytes(byteArrayOf(1))
        assertTrue(f.setLastModified(lastModified))
        return f
    }

    @Test
    fun `直读 - 只收 jpg png 且按修改时间倒序`() {
        val dir = tmp.newFolder("Documents", "JonyMap", "photos", "t1500", "916")
        val old = newFile(dir, "916_20261120_100000_000.jpg", 1_000_000L)
        val mid = newFile(dir, "916_20261120_110000_000.jpg", 2_000_000L)
        val newest = newFile(dir, "916_20261120_120000_000.png", 3_000_000L)
        // 不参与：子目录、非图片扩展名、无扩展名
        tmp.newFolder("Documents", "JonyMap", "photos", "t1500", "916", "sub")
        newFile(dir, "notes.txt", 4_000_000L)
        newFile(dir, "README", 5_000_000L)

        val photos = SpotPhotoDirectory.listSpotPhotos(dir)

        assertEquals(listOf(newest, mid, old).map { it.name }, photos.map { it.name })
        assertEquals(3_000_000L, photos.first().lastModified)
        assertEquals(newest.length(), photos.first().size)
    }

    @Test
    fun `直读 - jpeg 扩展名兼容`() {
        val dir = tmp.newFolder("layer", "spot")
        newFile(dir, "a.jpeg", 1L)
        assertEquals(listOf("a.jpeg"), SpotPhotoDirectory.listSpotPhotos(dir).map { it.name })
    }

    @Test
    fun `直读 - 空目录返回空列表`() {
        val dir = tmp.newFolder("layer", "spot")
        assertTrue(SpotPhotoDirectory.listSpotPhotos(dir).isEmpty())
    }

    @Test
    fun `直读 - 目录不存在返回空列表（空态路径）`() {
        val missing = File(tmp.root, "Documents/JonyMap/photos/none/none")
        assertTrue(SpotPhotoDirectory.listSpotPhotos(missing).isEmpty())
    }
}
