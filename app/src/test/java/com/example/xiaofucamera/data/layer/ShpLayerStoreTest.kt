package com.example.xiaofucamera.data.layer

import com.example.xiaofucamera.core.layer.LayerCrs
import com.example.xiaofucamera.core.layer.LayerDraft
import com.example.xiaofucamera.core.layer.LayerFieldDef
import com.example.xiaofucamera.core.layer.LayerFieldRules
import com.example.xiaofucamera.core.layer.LayerFieldType
import com.example.xiaofucamera.core.layer.LayerFileNaming
import com.example.xiaofucamera.core.layer.LayerSidecar
import com.example.xiaofucamera.data.parser.ShpParser
import com.example.xiaofucamera.data.parser.shp.ShapefileImporter
import com.example.xiaofucamera.domain.model.FeatureType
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
 * SHP 文件扫描 / 最小注册单测（块2a-1，R4 补条 1/2/4/5）。
 * 覆盖：空层 0 要素不消失、半套文件不进列表、临时目录忽略、改名只改 sidecar、
 * 重启扫描出现、.prj 不识别时 sidecar 兜底、非法坐标系不进列表。
 */
class ShpLayerStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun store(root: File) = ShpLayerStore(root) { 1_766_000_000_000L }

    private fun draft(name: String, type: FeatureType = FeatureType.POINT) = LayerDraft(
        name = name,
        geometryType = type,
        fields = LayerFieldRules.defaultFields() + listOf(
            LayerFieldDef(displayName = "编号", type = LayerFieldType.TEXT, length = 50)
        ),
    )

    @Test
    fun `S-01 新建空层后立即可扫到_0要素不消失`() {
        val root = tmp.newFolder("data")
        val s = store(root)
        val created = s.create(draft("小班点"))
        assertEquals("小班点", created.dirName)
        assertEquals(0, created.featureCount)
        assertEquals("小班点", created.sidecar.name)
        assertEquals(LayerCrs.Source.PRJ_GEOGCS, created.crs.source)
        assertTrue(created.crs.accepted)

        val scanned = s.scan()
        assertEquals(1, scanned.size)
        assertEquals("小班点", scanned.first().sidecar.name)
        assertEquals(0, scanned.first().featureCount)
        // 现有导入 probe 容忍空层
        val probe = ShapefileImporter.probe(scanned.first().shpFile)
        assertEquals(0, probe.featureCount)
        assertEquals(1, probe.shapeType)
        assertTrue(probe.dbfSchema!!.fields.isNotEmpty())
        // ShpParser 空层返回空列表
        val parsed = scanned.first().shpFile.inputStream().use { ShpParser.parse(it, "小班点.shp") }
        assertTrue(parsed.isEmpty())
    }

    @Test
    fun `S-02 重启扫描出现_新store实例同样扫到`() {
        val root = tmp.newFolder("data2")
        store(root).create(draft("线层", FeatureType.LINE))
        val reopened = store(root).scan()
        assertEquals(listOf("线层"), reopened.map { it.sidecar.name })
    }

    @Test
    fun `S-03 半套文件不进列表`() {
        val root = tmp.newFolder("data3")
        val s = store(root)
        val created = s.create(draft("半套"))
        // 缺 .dbf → 不算完整
        File(created.dir, "半套.dbf").delete()
        assertTrue(s.scan().isEmpty())
        assertNull(s.inspect(created.dir))
    }

    @Test
    fun `S-04 临时目录与隐藏目录被忽略`() {
        val root = tmp.newFolder("data4")
        val s = store(root)
        File(root, ".tmp-abc").mkdirs()
        File(root, ".hidden").mkdirs()
        assertTrue(s.scan().isEmpty())
    }

    @Test
    fun `S-05 坏sidecar或未知schema不进列表`() {
        val root = tmp.newFolder("data5")
        val s = store(root)
        val created = s.create(draft("坏sidecar"))
        val sidecar = File(created.dir, LayerFileNaming.sidecarName("坏sidecar"))
        sidecar.writeText("not json")
        assertTrue(s.scan().isEmpty())

        val created2 = s.create(draft("旧schema"))
        val sc2 = File(created2.dir, LayerFileNaming.sidecarName("旧schema"))
        sc2.writeText(sc2.readText().replace(LayerSidecar.SCHEMA, "jony.layer.v0"))
        assertTrue(s.scan().isEmpty())
    }

    @Test
    fun `S-06 同名新建_目录_2且首层不受影响`() {
        val root = tmp.newFolder("data6")
        val s = store(root)
        val a = s.create(draft("重名"))
        val b = s.create(draft("重名"))
        assertEquals("重名", a.dirName)
        assertEquals("重名_2", b.dirName)
        val scanned = s.scan()
        assertEquals(listOf("重名", "重名_2"), scanned.map { it.dirName })
        assertTrue(File(a.dir, "重名.shp").isFile)
        assertTrue(File(b.dir, "重名_2.shp").isFile)
    }

    @Test
    fun `S-07 改名只改sidecar显示名_目录与文件名不迁移`() {
        val root = tmp.newFolder("data7")
        val s = store(root)
        val created = s.create(draft("原名"))
        val oldDir = created.dir
        assertTrue(s.renameDisplayName(created.shpFile.absolutePath, "新显示名"))
        assertTrue(oldDir.isDirectory)
        assertTrue(File(oldDir, "原名.shp").isFile)
        assertFalse(File(root, "新显示名").exists())
        val scanned = s.scan()
        assertEquals(1, scanned.size)
        assertEquals("新显示名", scanned.first().sidecar.name)
        assertEquals("原名", scanned.first().dirName)
        // 非法名拒绝
        assertFalse(s.renameDisplayName(created.shpFile.absolutePath, "   "))
    }

    @Test
    fun `S-08 移除图层删除本层目录_越界路径拒绝`() {
        val root = tmp.newFolder("data8")
        val s = store(root)
        val created = s.create(draft("待删"))
        assertTrue(s.deleteLayer(created.shpFile.absolutePath))
        assertFalse(created.dir.exists())
        assertTrue(s.scan().isEmpty())
        // 不在 dataRoot 下的路径拒绝
        val outside = tmp.newFolder("outside")
        val file = File(outside, "x.shp")
        file.writeText("x")
        assertFalse(s.deleteLayer(file.absolutePath))
        assertTrue(file.exists())
    }

    @Test
    fun `S-09 prj不识别时sidecar兜底_不静默当WGS84`() {
        val root = tmp.newFolder("data9")
        val s = store(root)
        val created = s.create(draft("坏prj"))
        // 把 .prj 改成 PrjTransform 不认识的文本：sidecar crs=EPSG:4490 兜底
        File(created.dir, "坏prj.prj").writeText("NOT_A_VALID_WKT")
        val fallback = s.scan()
        assertEquals(1, fallback.size)
        assertEquals(LayerCrs.Source.SIDECAR_FALLBACK, fallback.first().crs.source)
        assertTrue(fallback.first().crs.accepted)

        // sidecar crs 也改成非 4490 → 两者都不可信 → 不进列表（不静默当 WGS84）
        val sidecarFile = File(created.dir, LayerFileNaming.sidecarName("坏prj"))
        val bad = LayerSidecar.decode(sidecarFile.readText()).copy(crs = "EPSG:4326")
        sidecarFile.writeText(LayerSidecar.encode(bad))
        assertTrue(s.scan().isEmpty())
    }

    @Test
    fun `S-10 字段映射校验_probe字段与sidecar不一致不进列表`() {
        val root = tmp.newFolder("data10")
        val s = store(root)
        val created = s.create(draft("字段校验"))
        val sidecarFile = File(created.dir, LayerFileNaming.sidecarName("字段校验"))
        val original = LayerSidecar.decode(sidecarFile.readText())
        val tampered = original.copy(
            fields = original.fields.map { if (it.dbfName == "F001") it.copy(length = 30) else it }
        )
        sidecarFile.writeText(LayerSidecar.encode(tampered))
        assertTrue(s.scan().isEmpty())
    }

    @Test
    fun `S-11 新建非法草稿抛错且不残留文件`() {
        val root = tmp.newFolder("data11")
        val s = store(root)
        val bad = LayerDraft(
            name = "坏字段",
            geometryType = FeatureType.POINT,
            fields = LayerFieldRules.defaultFields() + listOf(
                LayerFieldDef(displayName = "id", type = LayerFieldType.TEXT)
            ),
        )
        assertNotNull(runCatching { s.create(bad) }.exceptionOrNull())
        assertTrue(root.listFiles()?.isEmpty() ?: true)
    }
}
