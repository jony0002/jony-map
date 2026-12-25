package com.example.xiaofucamera.core.layer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 阶段 3 R1（T-FD-11~15 / T-FD-30）：迁移预检纯规则（P1~P7）+ 归档路径常量 + VFD 汇总语义。
 */
class ShpMigrationRulesTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val exts = listOf("shp", "shx", "dbf", "prj", "cpg")

    @Test
    fun `T-FD-11 P1 缺件拒绝_列明缺哪些文件`() {
        val dir = tmp.newFolder("层甲")
        File(dir, "层甲.shp").writeBytes(ByteArray(100))
        val msg = ShpMigrationRules.checkFileSet(dir, "层甲")!!
        assertTrue(msg.startsWith("文件组不完整（缺："))
        assertTrue(msg.contains("层甲.shx"))
        assertTrue(msg.contains("层甲.dbf"))
        assertTrue(msg.contains("层甲.prj"))
        assertTrue(msg.contains("层甲.cpg"))
        assertFalse("已存在的文件不应列入缺件", msg.contains("层甲.shp，") || msg.endsWith("层甲.shp）"))
        for (ext in exts.drop(1)) File(dir, "层甲.$ext").writeText("x")
        assertNull(ShpMigrationRules.checkFileSet(dir, "层甲"))
    }

    @Test
    fun `T-FD-12 P2 层名校验与 default 工程目录冲突`() {
        assertEquals("请输入图层名称", ShpMigrationRules.checkLayerName("   "))
        assertNull(ShpMigrationRules.checkLayerName("p2a12_valid2"))
        assertEquals(
            ShpMigrationRules.HINT_NAME_CONFLICT,
            ShpMigrationRules.checkProjectDirConflict("default", "其他"),
        )
        assertEquals(
            ShpMigrationRules.HINT_NAME_CONFLICT,
            ShpMigrationRules.checkProjectDirConflict("某层", "default"),
        )
        assertEquals(
            ShpMigrationRules.HINT_NAME_CONFLICT,
            ShpMigrationRules.checkProjectDirConflict(" default ", "default"),
        )
        assertNull(ShpMigrationRules.checkProjectDirConflict("小班", "小班"))
    }

    @Test
    fun `T-FD-14 P4 cpg 缺失或非 UTF-8 拒绝`() {
        assertEquals(ShpImportRules.HINT_CPG_MISSING, ShpMigrationRules.checkCpg(null))
        assertEquals(ShpImportRules.HINT_CPG_MISSING, ShpMigrationRules.checkCpg("   "))
        assertEquals(ShpImportRules.HINT_CPG_NOT_UTF8, ShpMigrationRules.checkCpg("GBK"))
        assertEquals(ShpImportRules.HINT_CPG_NOT_UTF8, ShpMigrationRules.checkCpg("UTF-8 BOM"))
        assertNull(ShpMigrationRules.checkCpg("UTF-8"))
        assertNull(ShpMigrationRules.checkCpg("utf-8"))
    }

    @Test
    fun `T-FD-15 P5 非 4490 与 Z_M 与混合几何拒绝`() {
        // Z / M（含仅记录带 Z）
        assertEquals(ShpImportRules.HINT_GEOM_ZM, ShpMigrationRules.checkGeometry(15, setOf(15), 2))
        assertEquals(ShpImportRules.HINT_GEOM_ZM, ShpMigrationRules.checkGeometry(5, setOf(5, 11), 2))
        // 混合（类型不单一 / 空记录混入）
        assertEquals(ShpImportRules.HINT_GEOM_MIXED, ShpMigrationRules.checkGeometry(1, setOf(1, 5), 2))
        assertEquals(ShpImportRules.HINT_GEOM_MIXED, ShpMigrationRules.checkGeometry(1, setOf(1, 0), 2))
        // 单一 2D 通过；空层（0 要素）按文件头类型判
        assertNull(ShpMigrationRules.checkGeometry(1, setOf(1), 2))
        assertNull(ShpMigrationRules.checkGeometry(3, setOf(3), 2))
        assertNull(ShpMigrationRules.checkGeometry(5, setOf(5), 2))
        assertNull(ShpMigrationRules.checkGeometry(5, emptySet(), 0))
        // CRS 三态
        assertEquals(
            ShpImportRules.HINT_CRS_NOT_4490,
            ShpMigrationRules.checkCrs(LayerCrsRules.CrsClass.NOT_4490),
        )
        assertEquals(
            ShpImportRules.HINT_CRS_UNKNOWN,
            ShpMigrationRules.checkCrs(LayerCrsRules.CrsClass.UNKNOWN),
        )
        assertNull(ShpMigrationRules.checkCrs(LayerCrsRules.CrsClass.EPSG_4490))
    }

    @Test
    fun `P7 其他层在途导入拒绝并列出层名`() {
        assertNull(ShpMigrationRules.checkOtherInFlight(emptyList()))
        assertEquals(
            "存在未完成的导入（层「层A」「层B」），请先完成或重试",
            ShpMigrationRules.checkOtherInFlight(listOf("层A", "层B")),
        )
    }

    @Test
    fun `VFD 结果汇总 PASS_FAIL 语义与固定顺序`() {
        val pass = ShpMigrationRules.VfdResult(
            ShpMigrationRules.VFD_IDS.associateWith { ShpMigrationRules.PASS },
            emptyList(),
        )
        assertTrue(pass.passed)
        assertEquals("PASS", pass.summary)
        val checks = LinkedHashMap(pass.checks).apply { put(ShpMigrationRules.VFD_06, ShpMigrationRules.FAIL) }
        val fail = ShpMigrationRules.VfdResult(checks, listOf("V-FD-06 未通过"))
        assertFalse(fail.passed)
        assertEquals("FAIL", fail.summary)
        assertEquals(
            listOf("V-FD-01", "V-FD-02", "V-FD-03", "V-FD-04", "V-FD-05", "V-FD-06", "V-FD-07"),
            ShpMigrationRules.VFD_IDS,
        )
    }

    @Test
    fun `T-FD-30 LayerDirectory 归档常量与 ensureBaseDirs 回归`() {
        assertEquals("archive", LayerDirectory.ARCHIVE_FOLDER)
        assertEquals("shp", LayerDirectory.ARCHIVE_SHP_FOLDER)
        val publicRoot = tmp.newFolder("pub")
        val archiveRoot = LayerDirectory.archiveShpRoot(publicRoot)
        assertEquals(File(File(File(publicRoot, "JonyMap"), "archive"), "shp"), archiveRoot)
        val cache = tmp.newFolder("cache")
        val files = tmp.newFolder("files")
        assertTrue(LayerDirectory.ensureBaseDirs(publicRoot, cache, files))
        assertTrue(File(publicRoot, "JonyMap/data").isDirectory)
        assertTrue(File(publicRoot, "JonyMap/export").isDirectory)
        assertTrue(File(cache, "layers").isDirectory)
        assertTrue(File(files, "logs").isDirectory)
        // ensureBaseDirs 不预建 archive（归档目录只在迁移时创建）
        assertFalse(archiveRoot.exists())
    }
}
