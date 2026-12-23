package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.data.layer.ShpLayerImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * d012 staging 修复（C5/C1-C3）单测：SHP 双轨数据根裁决 + staging 私有根参数化。
 *
 * 验收判据（d012 纸面 §3.4 / 执行单 §10）：
 * - A10 legacy（sdk<30 且 legacyAccess）→ 公共根 preferred=true（现状契约逐位回归，C8）；
 * - A11+ 已授 MANAGE → 公共根 preferred=true（C8）；
 * - A11+ 无 MANAGE → 私有 `getExternalFilesDir(null)/layers/` preferred=false（C5）；
 *   ⛔ 不进 Download（主库兜底才是 Download，SHP 兜底是私有）；
 * - 私有根不可用（null）→ 回退 extRoot/layers，仍 preferred=false（不吞错）。
 */
class ShpDataRootTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun extRoot(): File = tmp.newFolder("ext")

    private fun publicRoot(ext: File): String = File(ext, "JonyMap/data").absolutePath

    // ---------- C8：公共根（现状契约） ----------

    @Test
    fun a10_legacy_走公共根() {
        val ext = extRoot()
        val d = ShpDataRoot.resolve(29, manageGranted = false, legacyAccess = true, extRoot = ext, privateFilesRoot = null)
        assertTrue(d.preferred)
        assertEquals(publicRoot(ext), d.root.absolutePath)
    }

    @Test
    fun a11_已授MANAGE_走公共根() {
        val ext = extRoot()
        val d = ShpDataRoot.resolve(31, manageGranted = true, legacyAccess = false, extRoot = ext, privateFilesRoot = null)
        assertTrue(d.preferred)
        assertEquals(publicRoot(ext), d.root.absolutePath)
    }

    @Test
    fun a12_已授MANAGE_走公共根() {
        val ext = extRoot()
        val d = ShpDataRoot.resolve(34, manageGranted = true, legacyAccess = false, extRoot = ext, privateFilesRoot = null)
        assertTrue(d.preferred)
        assertEquals(publicRoot(ext), d.root.absolutePath)
    }

    // ---------- C5：私有根（A11+ 无 MANAGE） ----------

    @Test
    fun a11_无MANAGE_走私有layers根() {
        val ext = extRoot()
        val priv = tmp.newFolder("private")
        val d = ShpDataRoot.resolve(31, manageGranted = false, legacyAccess = false, extRoot = ext, privateFilesRoot = priv)
        assertFalse(d.preferred)
        assertEquals(File(priv, "layers").absolutePath, d.root.absolutePath)
        // ⛔ 不进 Download：私有根绝不等于公共根，也绝不含 Download 段
        assertFalse(d.root.absolutePath == publicRoot(ext))
        assertFalse(d.root.absolutePath.contains("Download"))
    }

    @Test
    fun 私有根不可用_回退extRoot私有段_仍非preferred() {
        val ext = extRoot()
        val d = ShpDataRoot.resolve(31, manageGranted = false, legacyAccess = false, extRoot = ext, privateFilesRoot = null)
        assertFalse(d.preferred)
        assertEquals(File(ext, "layers").absolutePath, d.root.absolutePath)
    }

    @Test
    fun a10_非legacy无MANAGE_也走私有兜底() {
        // A10 上 legacy 探测失败（FUSE 制式机型）时同样兜底私有，不吞错
        val ext = extRoot()
        val priv = tmp.newFolder("private2")
        val d = ShpDataRoot.resolve(29, manageGranted = false, legacyAccess = false, extRoot = ext, privateFilesRoot = priv)
        assertFalse(d.preferred)
        assertEquals(File(priv, "layers").absolutePath, d.root.absolutePath)
    }

    // ---------- 同源判定（与 StoragePolicy 同判的钉子） ----------

    @Test
    fun preferred语义与StoragePolicy同源_公共根恒true_兜底恒false() {
        val ext = extRoot()
        val priv = tmp.newFolder("private3")
        // 与 StoragePolicy.resolve 同判：三态里只有"授权态"才 preferred=true
        assertTrue(ShpDataRoot.resolve(31, true, false, ext, priv).preferred)
        assertTrue(ShpDataRoot.resolve(29, false, true, ext, priv).preferred)
        assertFalse(ShpDataRoot.resolve(31, false, false, ext, priv).preferred)
    }

    // ---------- C1-C3：staging 私有根参数化（File 逻辑部分） ----------

    @Test
    fun staging私有段常量_与裁决段一致() {
        // 常量单一来源：staging 私有根和 SHP 数据根私有段共用 "layers" 语义
        assertEquals("layers", ShpDataRoot.PRIVATE_SEGMENT)
    }

    @Test
    fun newStagingDir_参数化根_目录落在传入根下() {
        val root = tmp.newFolder("staging-root")
        val dataRoot = File(tmp.newFolder("data"), "data")
        val importer = ShpLayerImporter(dataRoot)
        val staging = importer.newStagingDir(root)
        assertTrue(staging.absolutePath.startsWith(root.absolutePath))
    }
}
