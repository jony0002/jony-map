package com.example.xiaofucamera.data.layer

import com.example.xiaofucamera.core.layer.LayerCrs
import com.example.xiaofucamera.core.layer.LayerFileNaming
import com.example.xiaofucamera.core.layer.LayerSidecar
import com.example.xiaofucamera.core.layer.ShpImportRules
import com.example.xiaofucamera.data.parser.ShpParser
import com.example.xiaofucamera.data.parser.shp.ShpRecordReader
import com.example.xiaofucamera.data.parser.shp.ShpShapeScanner
import com.example.xiaofucamera.data.writer.shp.ShxBuilder
import com.example.xiaofucamera.testsupport.ShpTestFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream

/** SHP 导入落 data/ 单测（块2a-3：I-01 ~ I-12 / S-01 ~ S-04 / 坐标系 / 几何只读）。 */
class ShpLayerImporterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val fixedNow = 1_766_000_000_000L

    private val defaultDbf = ShpTestFiles.DbfSpec(
        fields = listOf(
            ShpTestFiles.DbfSpec.Field("NAME", 'C', 20),
            ShpTestFiles.DbfSpec.Field("AREA", 'N', 12, 3),
        ),
        rows = listOf(listOf("甲", "12.5"), listOf("乙", "3.25")),
    )

    private fun importer(root: File) = ShpLayerImporter(root) { fixedNow }

    private fun source(
        dirName: String = "src",
        shapeType: Int = 1,
        points: List<Pair<Double, Double>> = listOf(120.0 to 30.0, 120.1 to 30.1),
        prj: String? = LayerCrs.ESRI_WKT,
        cpg: String? = LayerCrs.CPG_TEXT,
        dbf: ShpTestFiles.DbfSpec = defaultDbf,
        withShp: Boolean = true,
        withShx: Boolean = true,
    ): File {
        val dir = tmp.newFolder(dirName)
        val shp = File(dir, "小班.shp")
        when (shapeType) {
            3 -> ShpTestFiles.writeShpPolyline(shp, listOf(points, points), shapeType = 3)
            5 -> ShpTestFiles.writeShpPolygon(shp, listOf(points + points.first()), shapeType = 5)
            else -> ShpTestFiles.writeShpPoints(shp, points, shapeType = shapeType)
        }
        if (withShp) {
            // 保持原样
        }
        ShpTestFiles.writeDbf(File(dir, "小班.dbf"), dbf)
        if (withShx) ShxBuilder.rebuild(shp, File(dir, "小班.shx"))
        if (prj != null) File(dir, "小班.prj").writeText(prj, Charsets.UTF_8)
        if (cpg != null) File(dir, "小班.cpg").writeText(cpg, Charsets.US_ASCII)
        return shp
    }

    private fun filesIn(dir: File): List<String> = dir.listFiles()?.map { it.name }?.sorted() ?: emptyList()

    @Test
    fun `I-01_02_03 导入点SHP落data六件_sidecar与注册元数据正确`() {
        val root = tmp.newFolder("data")
        val src = source()
        val srcDir = src.parentFile
        val out = importer(root).import(src)
        assertTrue(out is ShpLayerImporter.Outcome.Imported)
        val imported = out as ShpLayerImporter.Outcome.Imported
        assertEquals("小班", imported.base)
        assertEquals(
            listOf("小班.cpg", "小班.dbf", "小班.jony.json", "小班.prj", "小班.shp", "小班.shx"),
            filesIn(imported.dir)
        )
        // 源字节原样复制（不转换/不改写）
        assertTrue(File(srcDir, "小班.shp").readBytes().contentEquals(File(imported.dir, "小班.shp").readBytes()))
        assertTrue(File(srcDir, "小班.dbf").readBytes().contentEquals(File(imported.dir, "小班.dbf").readBytes()))
        assertTrue(File(srcDir, "小班.prj").readBytes().contentEquals(File(imported.dir, "小班.prj").readBytes()))
        assertTrue(File(srcDir, "小班.cpg").readBytes().contentEquals(File(imported.dir, "小班.cpg").readBytes()))

        val sidecar = imported.sidecar
        assertEquals(LayerSidecar.ORIGIN_IMPORTED, sidecar.origin)
        assertEquals("EPSG:4490", sidecar.crs)
        assertEquals("NAME", sidecar.nameField)
        assertEquals(listOf("小班.shp", "小班.shx", "小班.dbf", "小班.prj", "小班.cpg"), sidecar.files)
        assertEquals(listOf("NAME", "AREA"), sidecar.fields.map { it.dbfName })
        assertEquals(listOf("NAME", "AREA"), sidecar.fields.map { it.displayName })
        assertEquals(2, sidecar.fields.size)
        assertEquals(20, sidecar.fields[0].length)
        assertEquals(3, sidecar.fields[1].decimals)
        assertTrue(sidecar.updatedAt.isNotBlank())

        assertEquals(2, imported.meta.featureCount)
        assertEquals("IMPORTED", imported.meta.origin)
        assertTrue(imported.meta.collectable)
        assertEquals("NAME", imported.meta.nameField)

        // 扫描器回读：meta 与注册一致
        val store = ShpLayerStore(root) { fixedNow }
        val scanned = store.scan().single()
        assertEquals(2, scanned.featureCount)
        assertEquals(imported.meta, scanned.meta)
        assertEquals("小班", scanned.sidecar.name)
    }

    @Test
    fun `I-04 缺shx由ShpBuilder重建_记录数一致`() {
        val root = tmp.newFolder("data_shx")
        val src = source(withShx = false)
        val imported = importer(root).import(src) as ShpLayerImporter.Outcome.Imported
        val shx = File(imported.dir, "小班.shx")
        assertTrue(shx.isFile)
        assertEquals((100 + 8 * 2).toLong(), shx.length())
        val records = FileInputStream(File(imported.dir, "小班.shp")).use { ShpParser.parse(it, "小班.shp") }
        assertEquals(2, records.size)
        assertEquals(setOf(1), ShpShapeScanner.scanRecordShapeTypes(File(imported.dir, "小班.shp")))
    }

    @Test
    fun `I-05 缺dbf拒绝导入_不落任何目录`() {
        val root = tmp.newFolder("data_nodbf")
        val src = source()
        File(src.parentFile, "小班.dbf").delete()
        val out = importer(root).import(src)
        assertTrue(out is ShpLayerImporter.Outcome.Rejected)
        assertTrue(filesIn(root).isEmpty())
    }

    @Test
    fun `I-06 缺prj导入成功但只读_UNKNOWN`() {
        val root = tmp.newFolder("data_noprj")
        val src = source(prj = null)
        val imported = importer(root).import(src) as ShpLayerImporter.Outcome.Imported
        assertEquals("UNKNOWN", imported.sidecar.crs)
        assertFalse(imported.meta.collectable)
        assertEquals(ShpImportRules.HINT_CRS_UNKNOWN, imported.meta.blockReason)
        assertEquals(4, imported.sidecar.files.size)
        assertFalse(File(imported.dir, "小班.prj").exists())
    }

    @Test
    fun `I-07_08_12 同名需决策_另存_2_3_覆盖原子替换`() {
        val root = tmp.newFolder("data_dup")
        val imp = importer(root)
        val first = imp.import(source("s1")) as ShpLayerImporter.Outcome.Imported
        val originalBytes = File(first.dir, "小班.dbf").readBytes()

        val src2 = source(
            "s2",
            dbf = ShpTestFiles.DbfSpec(
                fields = defaultDbf.fields,
                rows = listOf(listOf("丙", "1.0")),
            ),
            points = listOf(121.0 to 31.0),
        )
        val decision = imp.import(src2)
        assertTrue(decision is ShpLayerImporter.Outcome.NeedsDecision)
        assertEquals("小班", (decision as ShpLayerImporter.Outcome.NeedsDecision).existingBase)

        val saved = imp.import(src2, policy = ShpLayerImporter.Policy.SAVE_AS) as ShpLayerImporter.Outcome.Imported
        assertEquals("小班_2", saved.base)
        assertEquals("小班_2", saved.sidecar.name)
        assertTrue(File(saved.dir, "小班_2.shp").isFile)
        assertEquals(2, ShpLayerStore(root) { fixedNow }.scan().first { it.dirName == "小班" }.featureCount)
        assertTrue(File(first.dir, "小班.dbf").readBytes().contentEquals(originalBytes))

        val saved3 = imp.import(src2, policy = ShpLayerImporter.Policy.SAVE_AS) as ShpLayerImporter.Outcome.Imported
        assertEquals("小班_3", saved3.base)

        // 覆盖：原子替换原目录（同名同路径、返回完整副本）
        val over = imp.import(src2, policy = ShpLayerImporter.Policy.OVERWRITE) as ShpLayerImporter.Outcome.Imported
        assertEquals("小班", over.base)
        assertEquals(first.shpFile.absolutePath, over.shpFile.absolutePath)
        assertEquals(1, over.meta.featureCount)
        val scanned = ShpLayerStore(root) { fixedNow }.scan()
        assertEquals(listOf("小班", "小班_2", "小班_3"), scanned.map { it.dirName })
        assertEquals(1, scanned.first { it.dirName == "小班" }.featureCount)
        // 无临时目录残留
        assertTrue(filesIn(root).none { it.startsWith(".") })
    }

    @Test
    fun `I-09 坏源拒绝导入_无临时目录残留`() {
        val root = tmp.newFolder("data_bad")
        val dir = tmp.newFolder("src_bad")
        val shp = File(dir, "坏层.shp")
        shp.writeBytes(ByteArray(64) { 1 })
        ShpTestFiles.writeDbf(File(dir, "坏层.dbf"), defaultDbf)
        val out = importer(root).import(shp)
        assertTrue(out is ShpLayerImporter.Outcome.Rejected)
        assertTrue(filesIn(root).isEmpty())
    }

    @Test
    fun `I-10 空SHP导入_块3放开可选_缺cpg只读`() {
        val root = tmp.newFolder("data_empty")
        val src = source(
            "s_empty",
            points = emptyList(),
            dbf = ShpTestFiles.DbfSpec(defaultDbf.fields, emptyList()),
        )
        val imported = importer(root).import(src) as ShpLayerImporter.Outcome.Imported
        assertEquals(0, imported.meta.featureCount)
        // 块3 拍板 ②：空层（4490 + NAME + cpg=UTF-8 + 单一 2D）→ 可选可手绘首要素
        assertTrue(imported.meta.collectable)
        assertNull(imported.meta.blockReason)
        assertTrue(ShpLayerStore(root) { fixedNow }.scan().isNotEmpty())

        // 块3 拍板 ⑤：空层缺 cpg 同样只读拒绝（不替补）
        val root2 = tmp.newFolder("data_empty_nocpg")
        val src2 = source(
            "s_empty2",
            points = emptyList(),
            cpg = null,
            dbf = ShpTestFiles.DbfSpec(defaultDbf.fields, emptyList()),
        )
        val imported2 = importer(root2).import(src2) as ShpLayerImporter.Outcome.Imported
        assertFalse(imported2.meta.collectable)
        assertEquals(ShpImportRules.HINT_CPG_MISSING, imported2.meta.blockReason)

        // 非 cpg 样式（声明 GBK）同样只读
        val root3 = tmp.newFolder("data_empty_gbk")
        val src3 = source(
            "s_empty3",
            points = emptyList(),
            cpg = "GBK",
            dbf = ShpTestFiles.DbfSpec(defaultDbf.fields, emptyList()),
        )
        val imported3 = importer(root3).import(src3) as ShpLayerImporter.Outcome.Imported
        assertFalse(imported3.meta.collectable)
        assertEquals(ShpImportRules.HINT_CPG_NOT_UTF8, imported3.meta.blockReason)
    }

    @Test
    fun `I-11 不再写私有vector_import_暂存落传入根不在data下`() {
        val root = tmp.newFolder("data_only")
        val stagingRoot = tmp.newFolder("staging_root")
        val imp = importer(root)
        // d012 C1-C3：staging 不再建在 dataRoot 下——落点由调用方给（应用私有根/缓存根）
        val staging = imp.newStagingDir(stagingRoot)
        assertEquals(true, staging.isDirectory)
        assertTrue(staging.name.startsWith(".stage-"))
        assertTrue(staging.absolutePath.startsWith(stagingRoot.absolutePath))
        // 暂存目录不被扫描器当成图层
        assertTrue(ShpLayerStore(root) { fixedNow }.scan().isEmpty())
        imp.cleanupStaging(staging)
        assertFalse(staging.exists())
    }

    @Test
    fun `R-07 WGS84与Z_M与混合只读_字节不变`() {
        val root = tmp.newFolder("data_ro")
        val imp = importer(root)
        val wgs = "GEOGCS[\"GCS_WGS_1984\",DATUM[\"D_WGS_1984\",SPHEROID[\"WGS_1984\",6378137.0,298.257223563]]]"
        val wgsShp = source("s_wgs", prj = wgs)
        val wgsBytes = wgsShp.readBytes()
        val wgsOut = imp.import(wgsShp, displayName = "wgs层") as ShpLayerImporter.Outcome.Imported
        assertEquals("NOT_4490", wgsOut.sidecar.crs)
        assertFalse(wgsOut.meta.collectable)
        assertEquals(ShpImportRules.HINT_CRS_NOT_4490, wgsOut.meta.blockReason)
        assertTrue(wgsBytes.contentEquals(File(wgsOut.dir, "wgs层.shp").readBytes()))
        assertTrue(File(wgsShp.parentFile, "小班.prj").readBytes().contentEquals(File(wgsOut.dir, "wgs层.prj").readBytes()))

        // Z/M（header shapeType 11）
        val zmShp = source("s_zm", shapeType = 11)
        val zm = imp.import(zmShp, displayName = "zm层") as ShpLayerImporter.Outcome.Imported
        assertFalse(zm.meta.collectable)
        assertEquals(ShpImportRules.HINT_GEOM_ZM, zm.meta.blockReason)

        // 混合：header 1，记录里混一条线（shapeType 3）
        val mixedDir = tmp.newFolder("s_mixed")
        val mixedShp = File(mixedDir, "混合.shp")
        val pointContent = java.nio.ByteBuffer.allocate(20).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putInt(1).putDouble(120.0).putDouble(30.0).array()
        val lineContent = java.nio.ByteBuffer.allocate(80).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putInt(3).putDouble(120.0).putDouble(30.0).putDouble(120.0).putDouble(30.0)
            .putDouble(121.0).putDouble(31.0).putInt(1).putInt(2).putInt(0).array()
        ShpTestFiles.writeShpRaw(mixedShp, 1, listOf(pointContent, lineContent), listOf(120.0, 30.0, 121.0, 31.0))
        ShpTestFiles.writeDbf(
            File(mixedDir, "混合.dbf"),
            ShpTestFiles.DbfSpec(defaultDbf.fields, listOf(listOf("甲", "1"), listOf("乙", "2")))
        )
        val mixed = imp.import(mixedShp) as ShpLayerImporter.Outcome.Imported
        assertFalse(mixed.meta.collectable)
        assertEquals(ShpImportRules.HINT_GEOM_MIXED, mixed.meta.blockReason)
    }

    @Test
    fun `F-04 缺名称字段导入只读_原因命中`() {
        val root = tmp.newFolder("data_noname")
        val dbf = ShpTestFiles.DbfSpec(
            fields = listOf(ShpTestFiles.DbfSpec.Field("CNT", 'N', 8)),
            rows = listOf(listOf("1"), listOf("2")),
        )
        val src = source("s_noname", dbf = dbf)
        val imported = importer(root).import(src) as ShpLayerImporter.Outcome.Imported
        assertNull(imported.sidecar.nameField)
        assertFalse(imported.meta.collectable)
        assertEquals(ShpImportRules.HINT_NO_NAME_FIELD, imported.meta.blockReason)
        // 不改 DBF 结构（1 个字段原样）
        assertEquals(1, imported.sidecar.fields.size)
        assertEquals("CNT", imported.sidecar.fields.single().dbfName)
    }

    @Test
    fun `I-01b 面层与线层导入分类正确`() {
        val root = tmp.newFolder("data_geom")
        val imp = importer(root)
        val oneRow = ShpTestFiles.DbfSpec(defaultDbf.fields, listOf(listOf("甲", "1.0")))
        val polygon = imp.import(
            source(
                "s_poly", shapeType = 5,
                points = listOf(120.0 to 30.0, 120.0 to 30.1, 120.1 to 30.1, 120.1 to 30.0),
                dbf = oneRow
            ),
            displayName = "面层"
        ) as ShpLayerImporter.Outcome.Imported
        assertEquals(com.example.xiaofucamera.domain.model.FeatureType.POLYGON, polygon.meta.geometryType)
        assertTrue(polygon.meta.collectable)
        val line = imp.import(
            source("s_line", shapeType = 3, points = listOf(120.0 to 30.0, 120.1 to 30.1), dbf = oneRow),
            displayName = "线层"
        ) as ShpLayerImporter.Outcome.Imported
        assertEquals(com.example.xiaofucamera.domain.model.FeatureType.LINE, line.meta.geometryType)
        assertTrue(line.meta.collectable)
        // 覆盖后保留 id 属应用层；导入器只保证同名同路径
        assertNotNull(line.shpFile.absolutePath)
        @Suppress("UNUSED_VARIABLE") val unused = LayerFileNaming.SIDECAR_SUFFIX
    }
}
