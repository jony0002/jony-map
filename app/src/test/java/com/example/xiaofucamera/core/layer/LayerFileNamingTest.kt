package com.example.xiaofucamera.core.layer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** 图层目录/文件命名规则单测（块2a-1，D-03 ~ D-05，R4 拍板 A）。 */
class LayerFileNamingTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `N-01 基名清洗_中文保留_非法字符下划线_首尾点空格裁剪`() {
        assertEquals("小班边界", LayerFileNaming.sanitize("  小班边界  "))
        assertEquals("a_b_c", LayerFileNaming.sanitize("a/b:c"))
        assertEquals("a_b_c_d_e_f_g_h_", LayerFileNaming.sanitize("a\\b:c*d?e\"f<g>h|"))
        assertEquals("层_名", LayerFileNaming.sanitize("层\u0001名"))
        assertEquals("abc", LayerFileNaming.sanitize("..abc.."))
        assertEquals("abc", LayerFileNaming.sanitize(" . abc . "))
    }

    @Test
    fun `N-02 空名兜底layer_超长截断到80`() {
        assertEquals("layer", LayerFileNaming.sanitize(""))
        assertEquals("layer", LayerFileNaming.sanitize("   "))
        assertEquals("layer", LayerFileNaming.sanitize("..."))
        val long = "长".repeat(100)
        assertEquals(80, LayerFileNaming.sanitize(long).length)
    }

    @Test
    fun `N-03 Windows保留名后缀下划线`() {
        listOf("CON", "prn", "Aux", "nul", "COM1", "lpt9").forEach { reserved ->
            val sanitized = LayerFileNaming.sanitize(reserved)
            assertEquals("${reserved}_", sanitized)
        }
        assertEquals("CONSOLE", LayerFileNaming.sanitize("CONSOLE"))
    }

    @Test
    fun `N-04 唯一目录名_同名追加_2_3`() {
        val root = tmp.root
        assertEquals("层", LayerFileNaming.uniqueDirName(root, "层"))
        File(root, "层").mkdirs()
        assertEquals("层_2", LayerFileNaming.uniqueDirName(root, "层"))
        File(root, "层_2").mkdirs()
        assertEquals("层_3", LayerFileNaming.uniqueDirName(root, "层"))
    }

    @Test
    fun `N-05 组内五件套与sidecar同名同基`() {
        val base = "小班边界"
        assertEquals(
            listOf("小班边界.shp", "小班边界.shx", "小班边界.dbf", "小班边界.prj", "小班边界.cpg"),
            LayerFileNaming.groupFileNames(base),
        )
        assertEquals("小班边界.jony.json", LayerFileNaming.sidecarName(base))
        assertEquals(6, LayerFileNaming.allFileNames(base).size)
        assertTrue(LayerFileNaming.TEMP_DIR_PREFIX.startsWith("."))
        assertFalse(LayerFileNaming.allFileNames(base).any { it.endsWith(".geojson") })
    }
}
