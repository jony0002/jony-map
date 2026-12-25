package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.core.MapCollectRules
import com.example.xiaofucamera.core.geometry.EditGeometryCode
import com.example.xiaofucamera.core.layer.LayerArchive
import com.example.xiaofucamera.core.layer.LayerCrs
import com.example.xiaofucamera.core.layer.LayerFieldDef
import com.example.xiaofucamera.core.layer.LayerFieldType
import com.example.xiaofucamera.core.layer.LayerFileNaming
import com.example.xiaofucamera.core.layer.LayerSidecar
import com.example.xiaofucamera.core.layer.MainDbAttrRules
import com.example.xiaofucamera.core.layer.ShpImportRules
import com.example.xiaofucamera.core.layer.ShpMigrationRules
import com.example.xiaofucamera.data.parser.dbf.DbfAttributeReader
import com.example.xiaofucamera.data.writer.shp.ShxBuilder
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.MainDbLayerMeta
import com.example.xiaofucamera.testsupport.FakeMainDb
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
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 阶段 3 R1（Q-FD-05~16 / T-FD-11~24）：存量旧 SHP 逐层迁主库。
 *
 * 真跑：真实临时 SHP/SHX/DBF/PRJ/CPG + sidecar 夹具 × FakeMainDb（内存主库）。
 * 覆盖：预检拒绝原文案（P1/P2/P3/P4/P5）、空层、点/线/面成功与 V-FD-01~07、
 * 半成品保留与续传、校验失败不归档不删源、归档三段式与 manifest。
 */
class ShpToMainDbMigratorTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val fixedMs = 1_767_000_000_000L
    private val fixedIso = "2026-12-25T10:00:00+08:00"

    private val defaultPoints = listOf(
        114.123456789 to 30.987654321,
        114.234567891 to 30.876543219,
        114.345678912 to 30.765432198,
    )
    private val defaultRows = listOf(
        listOf("甲", "林地"),
        listOf("乙", ""),
        listOf("丙", " 前导"),
    )
    private val defaultFields = listOf(
        ShpTestFiles.DbfSpec.Field("NAME", 'C', 20),
        ShpTestFiles.DbfSpec.Field("MEMO", 'C', 24),
    )

    private fun migrator(db: MainDbApi, batchSize: Int = 10) = ShpToMainDbMigrator(
        db = db,
        appVersion = "1.2.0-test",
        device = "jvm",
        nowMillis = { fixedMs },
        now = { fixedIso },
        batchSize = batchSize,
    )

    private fun dataRoot(): File = File(tmp.root, "data")

    /**
     * 构造「迁移前现场」：`<dataRoot>/<layerName>/` 下 shp/shx/dbf/prj/cpg/sidecar 齐套。
     * point: x=lon, y=lat；line 每项一条折线；polygon 每项一个已闭合外环。
     */
    private fun fixture(
        layerName: String = "合法层",
        geometry: FeatureType = FeatureType.POINT,
        pointList: List<Pair<Double, Double>> = defaultPoints,
        lineList: List<List<Pair<Double, Double>>> = emptyList(),
        ringList: List<List<Pair<Double, Double>>> = emptyList(),
        rows: List<List<String>> = defaultRows,
        dbfFields: List<ShpTestFiles.DbfSpec.Field> = defaultFields,
        prj: String? = LayerCrs.ESRI_WKT,
        cpg: String? = LayerCrs.CPG_TEXT,
        sidecarName: String? = "NAME",
        withSidecar: Boolean = true,
        withShx: Boolean = true,
        withDbf: Boolean = true,
        rawContents: List<ByteArray>? = null,
        rawHeaderType: Int = 1,
        rawXy: List<Double> = emptyList(),
        sidecarCrs: String = "EPSG:4490",
        root: File = dataRoot(),
    ): File {
        val dir = File(root, layerName).apply { mkdirs() }
        val base = layerName
        val shp = File(dir, LayerFileNaming.fileName(base, "shp"))
        if (rawContents != null) {
            ShpTestFiles.writeShpRaw(shp, rawHeaderType, rawContents, rawXy)
        } else when (geometry) {
            FeatureType.POINT -> ShpTestFiles.writeShpPoints(shp, pointList)
            FeatureType.LINE -> ShpTestFiles.writeShpPolyline(shp, lineList)
            FeatureType.POLYGON -> ShpTestFiles.writeShpPolygon(shp, ringList)
        }
        if (withDbf) {
            ShpTestFiles.writeDbf(
                File(dir, LayerFileNaming.fileName(base, "dbf")),
                ShpTestFiles.DbfSpec(dbfFields, rows),
            )
        }
        if (withShx) ShxBuilder.rebuild(shp, File(dir, LayerFileNaming.fileName(base, "shx")))
        if (prj != null) File(dir, LayerFileNaming.fileName(base, "prj")).writeText(prj)
        if (cpg != null) File(dir, LayerFileNaming.fileName(base, "cpg")).writeText(cpg)
        if (withSidecar) {
            val sidecar = LayerSidecar(
                name = base,
                geometryType = geometry,
                crs = sidecarCrs,
                dbfEncoding = "UTF-8",
                files = listOf("$base.shp", "$base.shx", "$base.dbf", "$base.prj", "$base.cpg"),
                fields = dbfFields.map {
                    LayerFieldDef(
                        displayName = it.name,
                        dbfName = it.name,
                        type = LayerFieldType.TEXT,
                        length = it.length,
                        decimals = it.decimals,
                        system = false,
                    )
                },
                origin = LayerSidecar.ORIGIN_IMPORTED,
                nameField = sidecarName,
            )
            File(dir, LayerFileNaming.sidecarName(base))
                .writeText(LayerSidecar.encode(sidecar), Charsets.UTF_8)
        }
        return dir
    }

    // ---- 预检拒绝（保持只读；不动源/不动库） ----

    @Test
    fun `T-FD-11 P1 缺 dbf 拒绝_文件组不完整且源保留库不变`() {
        val db = FakeMainDb()
        val dir = fixture(layerName = "缺件层", withDbf = false)
        val pre = migrator(db).precheck("缺件层", dir)
        assertFalse(pre.ok)
        assertTrue(pre.reason!!.startsWith("文件组不完整（缺："))
        assertTrue(pre.reason!!.contains("缺件层.dbf"))
        val outcome = migrator(db).migrate("缺件层", dir)
        assertTrue(outcome is ShpToMainDbMigrator.Outcome.Rejected)
        assertEquals(pre.reason, (outcome as ShpToMainDbMigrator.Outcome.Rejected).reason)
        assertTrue("拒绝后源目录保留", dir.isDirectory)
        assertEquals(0, db.listLayers().size)
        assertEquals(0, db.audits.size)
        assertFalse(File(tmp.root, "archive").exists())
    }

    @Test
    fun `T-FD-12 P2 default 目录冲突与主库同名层拒绝`() {
        val db = FakeMainDb()
        // 层名/目录名 default
        val defaultDir = fixture(layerName = "default", root = File(tmp.root, "data_default"))
        assertEquals(
            ShpMigrationRules.HINT_NAME_CONFLICT,
            migrator(db).precheck("default", defaultDir).reason,
        )
        // 主库已存在同名完整层 → 拒绝（不覆盖、不新增层）
        val dir = fixture(layerName = "同名层")
        val existingId = db.registerLayer(
            name = "同名层", geomType = "POINT", nameField = "NAME", source = "import",
            fields = listOf(FieldDefRow(1, "NAME", type = "TEXT", ord = 0)),
            createdAt = "t0",
        )
        val pre = migrator(db).precheck("同名层", dir)
        assertFalse(pre.ok)
        assertEquals(ShpMigrationRules.HINT_DUPLICATE_LAYER, pre.reason)
        val outcome = migrator(db).migrate("同名层", dir) as ShpToMainDbMigrator.Outcome.Rejected
        assertEquals(ShpMigrationRules.HINT_DUPLICATE_LAYER, outcome.reason)
        assertEquals(1, db.listLayers().size)
        assertEquals(existingId, db.listLayers().single().layerId)
        assertEquals(0, db.countFeatures(existingId))
        assertEquals(0, db.audits.size)
        assertTrue(dir.isDirectory)
    }

    @Test
    fun `T-FD-13 P3 recordNo 1_1 拒绝原文案_不放宽且源保留`() {
        val db = FakeMainDb()
        val dir = fixture(
            layerName = "非法层",
            pointList = listOf(114.0 to 30.0, 114.1 to 30.1),
            rows = listOf(listOf("甲", "一"), listOf("乙", "二")),
        )
        // 点记录 = 8 字节记录头 + 20 字节内容；把第 2 条 recordNo 改成 1（xiaoban4490 同结构）
        val shp = File(dir, "非法层.shp")
        val bytes = shp.readBytes()
        ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN).putInt(100 + 28, 1)
        shp.writeBytes(bytes)
        val pre = migrator(db).precheck("非法层", dir)
        assertFalse(pre.ok)
        assertEquals(
            "文件组不一致（.shp 结构异常：recordNo 非连续（期望 2，实际 1））",
            pre.reason,
        )
        val outcome = migrator(db).migrate("非法层", dir) as ShpToMainDbMigrator.Outcome.Rejected
        assertTrue(outcome.reason.contains("recordNo 非连续"))
        assertTrue(dir.isDirectory)
        assertEquals(0, db.listLayers().size)
        // 对照：同样几何但 recordNo 合法（1,2）→ 预检通过
        val okDir = fixture(
            layerName = "合法层",
            pointList = listOf(114.0 to 30.0, 114.1 to 30.1),
            rows = listOf(listOf("甲", "一"), listOf("乙", "二")),
        )
        assertTrue(migrator(db).precheck("合法层", okDir).ok)
    }

    @Test
    fun `T-FD-14 P4 cpg 非 UTF-8 拒绝`() {
        val db = FakeMainDb()
        val dir = fixture(layerName = "编码层", cpg = "GBK")
        val pre = migrator(db).precheck("编码层", dir)
        assertFalse(pre.ok)
        assertEquals(ShpImportRules.HINT_CPG_NOT_UTF8, pre.reason)
        assertTrue(dir.isDirectory)
        assertEquals(0, db.listLayers().size)
    }

    @Test
    fun `T-FD-15 P5 4326_ZM_混合 三类拒绝并保持只读`() {
        val db = FakeMainDb()
        val wgs84 = "GEOGCS[\"GCS_WGS_1984\",DATUM[\"D_WGS_1984\"," +
            "SPHEROID[\"WGS_1984\",6378137.0,298.257223563]]," +
            "PRIMEM[\"Greenwich\",0.0],UNIT[\"Degree\",0.0174532925199433]]"
        val wgsDir = fixture(layerName = "wgs84", prj = wgs84)
        assertEquals(
            ShpImportRules.HINT_CRS_NOT_4490,
            migrator(db).precheck("wgs84", wgsDir).reason,
        )

        // 带 Z（PointZ shapeType=11，记录内容 type=11）
        val pointZ = ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(11).putDouble(114.0).putDouble(30.0).putDouble(100.0).array()
        val zmDir = fixture(
            layerName = "zm4490",
            rawContents = listOf(pointZ),
            rawHeaderType = 11,
            rawXy = listOf(114.0, 30.0),
            rows = listOf(listOf("甲", "一")),
        )
        assertEquals(
            ShpImportRules.HINT_GEOM_ZM,
            migrator(db).precheck("zm4490", zmDir).reason,
        )

        // 混合几何（记录内类型 1 与 5 混存）
        val pt = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(1).putDouble(114.0).putDouble(30.0).array()
        val polyFake = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(5).putDouble(0.0).putDouble(0.0).array()
        val mixedDir = fixture(
            layerName = "mixed",
            rawContents = listOf(pt, polyFake),
            rawHeaderType = 1,
            rawXy = listOf(114.0, 30.0, 114.1, 30.1),
            rows = listOf(listOf("甲", "一"), listOf("乙", "二")),
        )
        assertEquals(
            ShpImportRules.HINT_GEOM_MIXED,
            migrator(db).precheck("mixed", mixedDir).reason,
        )

        // 三类全部拒绝后：库无层、源全保留
        assertEquals(0, db.listLayers().size)
        assertTrue(wgsDir.isDirectory && zmDir.isDirectory && mixedDir.isDirectory)
    }

    // ---- 成功迁移（V-FD-01~07） ----

    @Test
    fun `T-FD-16 P6 空层允许迁入_零要素_seq0_VFD全过`() {
        val db = FakeMainDb()
        val dir = fixture(layerName = "空层", pointList = emptyList(), rows = emptyList())
        val outcome = migrator(db).migrate("空层", dir)
        assertTrue(outcome is ShpToMainDbMigrator.Outcome.Migrated)
        val m = outcome as ShpToMainDbMigrator.Outcome.Migrated
        assertTrue(m.vfd.passed)
        assertTrue(m.vfd.checks.values.all { it == ShpMigrationRules.PASS })
        assertEquals(0, m.importedCount)
        assertEquals(0, m.featureCount)
        val layer = db.layers.getValue(m.layerId)
        assertEquals("空层", layer.name)
        assertEquals("POINT", layer.geomType)
        assertEquals(0, db.countFeatures(m.layerId))
        assertEquals(SeqRow(nextId = 1, maxUsedId = 0), db.readSeq(m.layerId))
        val importAudits = db.listAudit(m.layerId, ShpMigrationRules.OP_IMPORT)
        assertEquals(1, importAudits.size)
        assertTrue(importAudits[0].detail!!.contains("\"imported\":0"))
        assertEquals(1, db.listAudit(m.layerId, ShpMigrationRules.OP_MIGRATE).size)
        assertEquals("", db.getMeta(ShpImporter.offsetKey(m.layerId)))
        assertFalse(ShpImporter.isIncomplete(db, m.layerId))
        assertFalse(dir.exists())
        val manifest = LayerArchive.decodeManifest(m.manifestFile.readText(Charsets.UTF_8))!!
        assertEquals(0, manifest.featureCount)
        assertEquals(0L, manifest.jonyidStart)
        assertEquals(0L, manifest.jonyidEnd)
        assertEquals("PASS", manifest.vfdSummary)
    }

    @Test
    fun `T-FD-17 点层迁移成功_行数字段JONYID_seq全等_VFD全PASS`() {
        val db = FakeMainDb()
        val dir = fixture(layerName = "合法层")
        val outcome = migrator(db).migrate("合法层", dir)
        assertTrue(outcome is ShpToMainDbMigrator.Outcome.Migrated)
        val m = outcome as ShpToMainDbMigrator.Outcome.Migrated
        assertTrue(m.vfd.failures.toString(), m.vfd.passed)
        assertEquals("PASS", m.vfd.summary)
        assertEquals(ShpMigrationRules.VFD_IDS, m.vfd.checks.keys.toList())
        assertTrue(m.vfd.checks.values.all { it == ShpMigrationRules.PASS })
        assertEquals("合法层", m.layerName)
        assertEquals(3, m.importedCount)
        assertEquals(3, m.featureCount)
        assertEquals(2, m.fieldCount)

        val layer = db.layers.getValue(m.layerId)
        assertEquals("合法层", layer.name)
        assertEquals("POINT", layer.geomType)
        assertEquals("NAME", layer.nameField)
        assertEquals("import", layer.source)
        val defs = db.listFieldDefs(m.layerId)
        assertEquals(listOf("NAME", "MEMO"), defs.map { it.name })
        assertEquals(listOf("TEXT", "TEXT"), defs.map { it.type })
        val rows = db.features.getValue(m.layerId)
        assertEquals(3, rows.size)
        assertEquals(listOf(1L, 2L, 3L), rows.map { it.jonyid }.sorted())
        assertEquals(3, rows.map { it.jonyid }.distinct().size)
        assertEquals(SeqRow(nextId = 4, maxUsedId = 3), db.readSeq(m.layerId))
        assertEquals("1", db.getMeta(MainDbLayerMeta.revMetaKey(m.layerId)))
        assertEquals("", db.getMeta(ShpImporter.offsetKey(m.layerId)))
        assertFalse(ShpImporter.isIncomplete(db, m.layerId))
        assertEquals(1, db.listAudit(m.layerId, ShpMigrationRules.OP_IMPORT).size)
    }

    @Test
    fun `T-FD-18 VFD-04 几何逐位相等_点_含 bbox 降级列`() {
        val db = FakeMainDb(rtree = false)
        val dir = fixture(layerName = "点层")
        val m = migrator(db).migrate("点层", dir) as ShpToMainDbMigrator.Outcome.Migrated
        assertTrue(m.vfd.passed)
        val rows = db.features.getValue(m.layerId).sortedBy { it.jonyid }
        val expected = defaultPoints.map { (x, y) -> listOf(GeoCoordinate(y, x)) }
        rows.forEachIndexed { i, row ->
            val decoded = WkbCodec.decode(row.geom)!!
            assertEquals(FeatureType.POINT, decoded.first)
            assertEquals(expected[i], decoded.second)
            // bbox 降级列（rtree 不可用）与源几何 bbox 一致
            val bbox = db.readFeatureBbox(m.layerId, row.jonyid)!!
            assertTrue(bbox.contentEquals(ShpImporter.bboxOf(expected[i])))
        }
    }

    @Test
    fun `T-FD-18 VFD-04 几何逐位相等_线与面`() {
        val db = FakeMainDb(rtree = false)
        val linePts = listOf(
            114.111111111 to 30.111111111,
            114.222222222 to 30.222222222,
            114.333333333 to 30.333333333,
        )
        val lineDir = fixture(
            layerName = "线层",
            geometry = FeatureType.LINE,
            lineList = listOf(linePts),
            rows = listOf(listOf("线甲", "备注")),
        )
        val lm = migrator(db).migrate("线层", lineDir) as ShpToMainDbMigrator.Outcome.Migrated
        assertTrue(lm.vfd.failures.toString(), lm.vfd.passed)
        val lrow = db.features.getValue(lm.layerId).single()
        val ldec = WkbCodec.decode(lrow.geom)!!
        assertEquals(FeatureType.LINE, ldec.first)
        assertEquals(linePts.map { (x, y) -> GeoCoordinate(y, x) }, ldec.second)

        val ring = listOf(
            114.0 to 30.0,
            114.0 to 30.1,
            114.1 to 30.1,
            114.1 to 30.0,
            114.0 to 30.0,
        )
        val ringDir = fixture(
            layerName = "面层",
            geometry = FeatureType.POLYGON,
            ringList = listOf(ring),
            rows = listOf(listOf("面甲", "备注")),
        )
        val pm = migrator(db).migrate("面层", ringDir) as ShpToMainDbMigrator.Outcome.Migrated
        assertTrue(pm.vfd.failures.toString(), pm.vfd.passed)
        val prow = db.features.getValue(pm.layerId).single()
        val pdec = WkbCodec.decode(prow.geom)!!
        assertEquals(FeatureType.POLYGON, pdec.first)
        assertEquals(ring.map { (x, y) -> GeoCoordinate(y, x) }, pdec.second)
        val bbox = db.readFeatureBbox(pm.layerId, 1L)!!
        assertTrue(
            bbox.contentEquals(ShpImporter.bboxOf(ring.map { (x, y) -> GeoCoordinate(y, x) }))
        )
    }

    @Test
    fun `T-FD-19 VFD-05 属性逐位相等_空值写 null_前导空格保留`() {
        val db = FakeMainDb()
        val dir = fixture(layerName = "属性层")
        // 迁移前先读源 DBF 记录（迁移成功后源目录已删）
        val sourceRecords = (0 until 3).map { i ->
            DbfAttributeReader.open(File(dir, "属性层.dbf")).readRecord(i).toList()
        }
        assertEquals(listOf("甲", "林地"), sourceRecords[0])
        assertEquals(listOf("乙", null), sourceRecords[1])
        assertEquals(listOf("丙", " 前导"), sourceRecords[2])

        val m = migrator(db).migrate("属性层", dir) as ShpToMainDbMigrator.Outcome.Migrated
        assertTrue(m.vfd.failures.toString(), m.vfd.passed)
        val defs = db.listFieldDefs(m.layerId)
        val nameId = defs.first { it.name == "NAME" }.fieldId
        val memoId = defs.first { it.name == "MEMO" }.fieldId
        val rows = db.features.getValue(m.layerId).sortedBy { it.jonyid }
        rows.forEachIndexed { i, row ->
            assertEquals(sourceRecords[i][0], row.attrs[nameId])
            assertEquals(sourceRecords[i][1], row.attrs[memoId])
        }
        assertEquals("林地", rows[0].attrs[memoId])
        assertNull(rows[1].attrs[memoId])
        assertEquals(" 前导", rows[2].attrs[memoId])
    }

    // ---- 失败保留 / 半成品 / 续传 ----

    /** 注入：`listAudit(op=IMPORT)` 恒空 → V-FD-06 必失败，其余校验照常。 */
    private class HideImportAuditDb(private val inner: FakeMainDb) : MainDbApi by inner {
        override fun listAudit(layerId: Long, op: String?): List<AuditEntry> =
            if (op == ShpMigrationRules.OP_IMPORT) emptyList() else inner.listAudit(layerId, op)
    }

    @Test
    fun `T-FD-20 V-FD 校验失败_不归档不删源无MIGRATE_半成品保留`() {
        val inner = FakeMainDb()
        val db = HideImportAuditDb(inner)
        val dir = fixture(layerName = "校验失败层")
        val outcome = migrator(db).migrate("校验失败层", dir)
        assertTrue(outcome is ShpToMainDbMigrator.Outcome.Failed)
        val failed = outcome as ShpToMainDbMigrator.Outcome.Failed
        assertTrue(failed.reason.startsWith("V-FD 校验未通过："))
        assertNotNull(failed.layerId)
        val vfd = failed.vfd!!
        assertFalse(vfd.passed)
        assertEquals(ShpMigrationRules.FAIL, vfd.checks[ShpMigrationRules.VFD_06])
        assertEquals(ShpMigrationRules.PASS, vfd.checks[ShpMigrationRules.VFD_01])
        assertEquals(ShpMigrationRules.PASS, vfd.checks[ShpMigrationRules.VFD_04])
        assertNull(failed.archiveDir)
        // 不归档 / 不删源 / 无 MIGRATE audit
        assertTrue("校验失败源目录保留", dir.isDirectory)
        assertFalse(File(tmp.root, "archive").exists())
        assertEquals(0, inner.audits.count { it.op == ShpMigrationRules.OP_MIGRATE })
        // 导入本身已完成（offset 清空）→ 非半成品，层与要素保留以便重试/排查
        assertFalse(ShpImporter.isIncomplete(inner, failed.layerId!!))
        assertEquals(3, inner.countFeatures(failed.layerId!!))
    }

    /** 注入：第 2 次 `insertFeatureBatch` 抛异常（模拟 force-stop 中断）。 */
    private class FailSecondInsertDb(private val inner: FakeMainDb) : MainDbApi by inner {
        var inserts = 0
        override fun insertFeatureBatch(
            layerId: Long,
            rows: List<FeatureInsert>,
            columns: List<MainDbSchema.FeatureColumn>,
            bboxFallback: Boolean,
        ): Int {
            inserts++
            if (inserts == 2) throw IllegalStateException("模拟 force-stop 中断")
            return inner.insertFeatureBatch(layerId, rows, columns, bboxFallback)
        }
    }

    @Test
    fun `T-FD-21 中断保留半成品_不可采不可编_续传成功无重复`() {
        val inner = FakeMainDb()
        val dir = fixture(layerName = "续传层")
        val first = migrator(FailSecondInsertDb(inner), batchSize = 1).migrate("续传层", dir)
        assertTrue(first is ShpToMainDbMigrator.Outcome.Failed)
        val failed = first as ShpToMainDbMigrator.Outcome.Failed
        assertTrue(failed.reason.contains("导入中断"))
        assertTrue(failed.reason.contains("可重试续传"))
        assertTrue(failed.halfComplete)
        val lid = failed.layerId!!
        assertEquals(1, inner.countFeatures(lid))
        assertEquals("1", inner.getMeta(ShpImporter.offsetKey(lid)))
        assertEquals("1", inner.features.getValue(lid).single().jonyid.toString())
        assertEquals(SeqRow(nextId = 2, maxUsedId = 1), inner.readSeq(lid))
        assertTrue(ShpImporter.isIncomplete(inner, lid))
        assertTrue(dir.isDirectory)
        assertFalse(File(tmp.root, "archive").exists())
        assertEquals(0, inner.audits.count { it.op == ShpMigrationRules.OP_IMPORT })
        assertEquals(0, inner.audits.count { it.op == ShpMigrationRules.OP_MIGRATE })

        // 半成品不可采：buildMapLayer(incomplete=true) → collectable=false + 提示原因
        val layerRow = inner.layers.getValue(lid)
        val defs = inner.listFieldDefs(lid)
        val rows = inner.queryViewport(lid, -1e9, -1e9, 1e9, 1e9, 100, 0)
        val ml = MainDbBridge.buildMapLayer(
            layerRow, defs, rows,
            featureCount = inner.countFeatures(lid), rev = 0,
            incomplete = ShpImporter.isIncomplete(inner, lid),
        )
        assertFalse(ml.mainDbMeta!!.collectable)
        assertEquals(MapCollectRules.HINT_MAINDB_INCOMPLETE, ml.mainDbMeta!!.blockReason)
        assertFalse(MapCollectRules.isCollectable(ml))
        assertTrue(MapCollectRules.editDropdownLayers(listOf(ml)).isEmpty())

        // 半成品不可编：编辑器三写入口全拒（NOT_COLLECTABLE + 提示）
        val editor = MainDbFeatureEditor(inner, "1.2.0-test", "jvm", now = { fixedIso })
        val append = editor.append(
            lid, expectRev = 0, nameField = "NAME",
            type = FeatureType.POINT, points = listOf(GeoCoordinate(30.0, 114.0)),
        ) as MainDbFeatureEditor.Outcome.Rejected
        assertEquals(EditGeometryCode.NOT_COLLECTABLE, append.error.code)
        assertEquals(MapCollectRules.HINT_MAINDB_INCOMPLETE, append.error.message)
        val delete = editor.delete(lid, expectRev = 0, jonyid = 1L) as MainDbFeatureEditor.Outcome.Rejected
        assertEquals(EditGeometryCode.NOT_COLLECTABLE, delete.error.code)
        assertEquals(MapCollectRules.HINT_MAINDB_INCOMPLETE, delete.error.message)
        val update = editor.updateField(
            lid, expectRev = 0, jonyid = 1L, fieldId = defs[0].fieldId, rawValue = "改名",
        ) as MainDbFeatureEditor.Outcome.Rejected
        assertEquals(EditGeometryCode.NOT_COLLECTABLE, update.error.code)
        assertEquals(MapCollectRules.HINT_MAINDB_INCOMPLETE, update.error.message)
        // 属性模型同样只读（blockReason = 迁移未完成）
        val model = MainDbAttrRules.buildEditModel(
            layerRow, defs, rows[0], rev = 0, dictProvider = { emptyList() },
            incomplete = ShpImporter.isIncomplete(inner, lid),
        )
        assertFalse(model.editable)
        assertEquals(MapCollectRules.HINT_MAINDB_INCOMPLETE, model.blockReason)
        assertTrue(model.fields.all { !it.editable && it.readOnlyReason == MapCollectRules.HINT_MAINDB_INCOMPLETE })

        // 续传：预检识别半成品层 → resumable；重试只补剩余 2 条，无重复
        val pre = migrator(inner).precheck("续传层", dir)
        assertTrue(pre.ok)
        assertTrue(pre.resumable)
        assertEquals(lid, pre.existingLayerId)
        val second = migrator(inner).migrate("续传层", dir)
        assertTrue(second is ShpToMainDbMigrator.Outcome.Migrated)
        val m = second as ShpToMainDbMigrator.Outcome.Migrated
        assertTrue(m.vfd.failures.toString(), m.vfd.passed)
        assertEquals(lid, m.layerId)
        assertEquals(2, m.importedCount) // 只导入 offset 之后的 2 条
        assertEquals(3, m.featureCount)
        assertEquals(3, inner.countFeatures(lid))
        val ids = inner.features.getValue(lid).map { it.jonyid }.sorted()
        assertEquals(listOf(1L, 2L, 3L), ids)
        assertEquals(SeqRow(nextId = 4, maxUsedId = 3), inner.readSeq(lid))
        assertFalse(ShpImporter.isIncomplete(inner, lid))
        assertEquals(1, inner.audits.count { it.op == ShpMigrationRules.OP_IMPORT })
        assertEquals(1, inner.audits.count { it.op == ShpMigrationRules.OP_MIGRATE })
        assertFalse(dir.exists())
    }

    // ---- 归档三段式（Q-FD-14 甲）与 Q-FD-09 ----

    @Test
    fun `T-FD-22 归档成功_manifest字段与md5全对_源目录已删_MIGRATE审计`() {
        val db = FakeMainDb()
        val dir = fixture(layerName = "归档层")
        val sourceAbs = dir.absolutePath
        val outcome = migrator(db).migrate("归档层", dir)
        assertTrue(outcome is ShpToMainDbMigrator.Outcome.Migrated)
        val m = outcome as ShpToMainDbMigrator.Outcome.Migrated

        // 归档路径：<dataRoot 同级>/archive/shp/<层>_<时间戳>/
        val archiveRoot = File(tmp.root, "archive/shp")
        assertEquals(archiveRoot, m.archiveDir.parentFile)
        assertEquals("归档层_${LayerArchive.timestamp(fixedMs)}", m.archiveDir.name)
        assertEquals(File(m.archiveDir, LayerArchive.MANIFEST_NAME), m.manifestFile)
        assertTrue(m.manifestFile.isFile)

        // manifest 内容：源路径 / md5 清单 / 行数 / 字段 / JONYID 映射 / 时间 / V-FD 结果 / 归档路径
        val manifest = LayerArchive.decodeManifest(m.manifestFile.readText(Charsets.UTF_8))!!
        assertEquals("归档层", manifest.layerName)
        assertEquals(sourceAbs, manifest.sourceDir)
        assertEquals(m.archiveDir.absolutePath, manifest.archiveDir)
        assertEquals(3, manifest.featureCount)
        assertEquals(2, manifest.fieldCount)
        assertEquals(listOf("NAME", "MEMO"), manifest.fields)
        assertEquals("NAME", manifest.nameField)
        assertEquals(m.layerId, manifest.mainDbLayerId)
        assertEquals(1L, manifest.jonyidStart)
        assertEquals(3L, manifest.jonyidEnd)
        assertTrue(manifest.jonyidMapping.contains("JONY(i+1)"))
        assertEquals("PASS", manifest.vfdSummary)
        assertEquals(m.vfd.checks, manifest.vfd)
        assertEquals(fixedIso, manifest.createdAt)
        assertEquals("1.2.0-test", manifest.appVersion)
        assertEquals("jvm", manifest.device)
        assertEquals(
            listOf(
                "归档层.cpg", "归档层.dbf", "归档层.jony.json",
                "归档层.prj", "归档层.shp", "归档层.shx",
            ),
            manifest.files.map { it.name },
        )
        for (f in manifest.files) {
            val archived = File(m.archiveDir, f.name)
            assertTrue("归档缺文件 ${f.name}", archived.isFile)
            assertEquals("md5 逐件一致 ${f.name}", LayerArchive.md5(archived), f.md5)
            assertEquals(archived.length(), f.size)
        }
        assertTrue(LayerArchive.verifyArchive(m.archiveDir, manifest))

        // 源目录已删（归档复制+md5+manifest+回读全过才删）
        assertFalse("成功迁移后源目录应删除", dir.exists())

        // MIGRATE audit（汇总一条，detail 含 layerId/from/to/files/md5/vfd）
        val audits = db.listAudit(m.layerId, ShpMigrationRules.OP_MIGRATE)
        assertEquals(1, audits.size)
        val detail = audits[0].detail!!
        assertTrue(detail.contains("\"layerId\":${m.layerId}"))
        assertTrue(detail.contains("\"from\":\"${sourceAbs.replace("\\", "\\\\")}\""))
        assertTrue(detail.contains("\"featureCount\":3"))
        assertTrue(detail.contains("\"jonyid\":\"1..3\""))
        assertTrue(detail.contains("\"vfd\":PASS"))
        assertTrue(detail.contains("\"files\":["))
        assertTrue(detail.contains("归档层.shp"))
        assertEquals("1.2.0-test", audits[0].appVersion)

        // 同层再迁：主库同名层已存在 → 拒绝（无源目录时先报源目录不存在，不论哪种都不产生新层）
        val again = migrator(db).migrate("归档层", dir)
        assertTrue(again is ShpToMainDbMigrator.Outcome.Rejected)
        assertEquals(1, db.listLayers().size)
    }

    @Test
    fun `T-FD-23 迁移源码不触碰照片目录与不删归档`() {
        val src = File(sourceFile("data/store/ShpToMainDbMigrator.kt")).readText()
        assertFalse("迁移器不得写/删照片目录", src.contains("SpotPhotoDirectory"))
        assertFalse("迁移器不得碰照片标记/归档链", src.contains("photomark"))
        assertFalse(src.contains("Photo"))
        // 只允许删源目录一处 deleteRecursively
        assertEquals(1, Regex("deleteRecursively\\(\\)").findAll(src).count())
        assertTrue(src.contains("sourceDir.deleteRecursively()"))
        // 归档失败/校验失败分支必须先 return，不得走到删源
        val verifyFn = src.substringAfter("private fun verify(").substringBefore("private fun readAllRows(")
        assertFalse(verifyFn.contains("deleteRecursively"))
        assertFalse(verifyFn.contains("insertAudit"))
        val failAt = src.indexOf("归档 md5 校验不一致")
        val deleteAt = src.indexOf("sourceDir.deleteRecursively()")
        assertTrue(failAt in 0 until deleteAt)
        // audit op 只允许 CREATE/IMPORT/MIGRATE 语义（不新增 DDL）
        assertTrue(src.contains("ShpMigrationRules.OP_MIGRATE"))
    }

    private fun sourceFile(rel: String): String {
        val candidates = listOf(
            "app/src/main/java/com/example/xiaofucamera/$rel",
            "src/main/java/com/example/xiaofucamera/$rel",
        )
        return candidates.map { File(it) }.firstOrNull { it.isFile }?.path
            ?: error("找不到源码 $rel（cwd=${File(".").absolutePath}）")
    }
}
