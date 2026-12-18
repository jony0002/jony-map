package com.example.xiaofucamera.core.layer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 项目目录路径契约单测（块2a-1，D-01 / D-02）。 */
class LayerDirectoryTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `D-01 路径常量契约`() {
        val publicRoot = tmp.newFolder("sdcard")
        val cacheDir = tmp.newFolder("cache")
        val filesDir = tmp.newFolder("files")
        assertEquals(File(publicRoot, "JonyMap/data"), LayerDirectory.dataRoot(publicRoot))
        assertEquals(File(publicRoot, "JonyMap/export"), LayerDirectory.exportRoot(publicRoot))
        assertEquals(File(cacheDir, "layers"), LayerDirectory.cacheLayersRoot(cacheDir))
        assertEquals(File(filesDir, "logs"), LayerDirectory.logsRoot(filesDir))
    }

    @Test
    fun `D-02 目录创建幂等_不可建时返回false不崩`() {
        val publicRoot = tmp.newFolder("sdcard2")
        val cacheDir = tmp.newFolder("cache2")
        val filesDir = tmp.newFolder("files2")
        assertTrue(LayerDirectory.ensureBaseDirs(publicRoot, cacheDir, filesDir))
        assertTrue(LayerDirectory.dataRoot(publicRoot).isDirectory)
        assertTrue(LayerDirectory.exportRoot(publicRoot).isDirectory)
        assertTrue(LayerDirectory.cacheLayersRoot(cacheDir).isDirectory)
        assertTrue(LayerDirectory.logsRoot(filesDir).isDirectory)
        // 幂等
        assertTrue(LayerDirectory.ensureBaseDirs(publicRoot, cacheDir, filesDir))

        // 父路径是普通文件 → 返回 false 不抛
        val blocker = File(tmp.root, "blocker")
        blocker.writeText("x")
        assertFalse(LayerDirectory.ensureDir(File(blocker, "child")))
    }
}
