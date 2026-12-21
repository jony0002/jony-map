package com.example.xiaofucamera.core.layer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 目录指纹单测（块2a-2 §5.1：P-01 / P-02）。 */
class LayerFingerprintTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun stamp(name: String, size: Long, mtime: Long) = LayerFingerprint.FileStamp(name, size, mtime)

    @Test
    fun `P-01 同一文件集指纹稳定且与输入顺序无关`() {
        val files = listOf(
            stamp("L.shp", 100, 1000),
            stamp("L.dbf", 50, 2000),
            stamp("L.jony.json", 20, 3000),
        )
        val a = LayerFingerprint.compute("L", files, "sidecar-hash")
        val b = LayerFingerprint.compute("L", files.reversed(), "sidecar-hash")
        assertEquals(a, b)
        assertEquals(64, a.length)
        // 不同目录名 → 不同指纹
        assertNotEquals(a, LayerFingerprint.compute("M", files, "sidecar-hash"))
    }

    @Test
    fun `P-02 mtime size sidecarHash 文件集合任一变化都改变指纹`() {
        val base = listOf(stamp("L.shp", 100, 1000), stamp("L.dbf", 50, 2000))
        val fp = LayerFingerprint.compute("L", base, "h1")
        assertNotEquals(fp, LayerFingerprint.compute("L", base, "h2"))
        assertNotEquals(
            fp,
            LayerFingerprint.compute("L", listOf(stamp("L.shp", 101, 1000), stamp("L.dbf", 50, 2000)), "h1")
        )
        assertNotEquals(
            fp,
            LayerFingerprint.compute("L", listOf(stamp("L.shp", 100, 1001), stamp("L.dbf", 50, 2000)), "h1")
        )
        assertNotEquals(
            fp,
            LayerFingerprint.compute("L", base + stamp("L.prj", 10, 1000), "h1")
        )
    }

    @Test
    fun `P-02b computeForDir 读磁盘 mtime size 与 sidecar 内容`() {
        val dir = tmp.newFolder("L")
        val sidecar = File(dir, "L.jony.json")
        val shp = File(dir, "L.shp")
        shp.writeBytes(ByteArray(16))
        sidecar.writeText("{\"v\":\"a\"}", Charsets.UTF_8)
        sidecar.setLastModified(1_700_000_000_000L)
        val f1 = LayerFingerprint.computeForDir(dir)!!
        // sidecar 内容变（保持大小与 mtime 不变，靠 sidecar hash 捕获）
        sidecar.writeText("{\"v\":\"b\"}", Charsets.UTF_8)
        sidecar.setLastModified(1_700_000_000_000L)
        val f2 = LayerFingerprint.computeForDir(dir)!!
        assertNotEquals(f1, f2)
        // 组文件 size 变
        shp.writeBytes(ByteArray(32))
        val f3 = LayerFingerprint.computeForDir(dir)!!
        assertNotEquals(f2, f3)
        // 新增组文件（文件集合变）
        File(dir, "L.prj").writeText("wkt")
        val f4 = LayerFingerprint.computeForDir(dir)!!
        assertNotEquals(f3, f4)
        // 无 sidecar → null
        sidecar.delete()
        assertNull(LayerFingerprint.computeForDir(dir))
    }
}
