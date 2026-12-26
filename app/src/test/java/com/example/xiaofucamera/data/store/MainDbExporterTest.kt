package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.data.parser.shp.ShpRecordReader
import com.example.xiaofucamera.testsupport.FakeMainDb
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream

/** 三出口导出往返（T-D08：字段/几何/坐标一致）。 */
class MainDbExporterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val fields = listOf(
        FieldDefRow(1, "名称", type = "TEXT", ord = 0),
        FieldDefRow(2, "地类", type = "TEXT", ord = 1),
    )

    private fun sample(i: Int) = MainDbExporter.ExportFeature(
        jonyid = i + 1L,
        type = FeatureType.POLYGON,
        coordinates = listOf(
            GeoCoordinate(30.0 + i * 0.01, 114.0),
            GeoCoordinate(30.0 + i * 0.01, 115.0),
            GeoCoordinate(30.1 + i * 0.01, 115.0),
            GeoCoordinate(30.1 + i * 0.01, 114.0),
            GeoCoordinate(30.0 + i * 0.01, 114.0),
        ),
        attrs = mapOf("名称" to "图斑${i + 1}", "地类" to "林地"),
    )

    @Test
    fun `T-D08 GeoJSON 往返（几何、属性、jonyid）`() {
        val exporter = MainDbExporter(FakeMainDb())
        val json = exporter.toGeoJson(listOf(sample(0), sample(1)))
        assertTrue(json.startsWith("{\"type\":\"FeatureCollection\""))
        assertTrue(json.contains("\"jonyid\":1"))
        assertTrue(json.contains("\"名称\":\"图斑1\""))
        assertTrue(json.contains("\"type\":\"Polygon\""))
        // 解析回验（kotlinx JSON）
        val parsed = kotlinx.serialization.json.Json.parseToJsonElement(json)
        assertEquals("FeatureCollection", parsed.toString().let { json.substringAfter("\"type\":\"").substringBefore('"') })
        assertEquals(2, json.split("\"type\":\"Feature\"").size - 1)
    }

    @Test
    fun `T-D08 GPKG 8 字节头（magic GP、version 0、flags 0、srs 4490）`() {
        val exporter = MainDbExporter(FakeMainDb())
        val model = exporter.toGpkgModel("林地", listOf(sample(0), sample(1)))
        assertEquals("feat_林地", model.tableName)
        val blob = model.features[0].geomBlob
        assertEquals('G'.code.toByte(), blob[0])
        assertEquals('P'.code.toByte(), blob[1])
        assertEquals(0, blob[2].toInt())
        assertEquals(0, blob[3].toInt())
        val srs = ((blob[4].toInt() and 0xFF) shl 24) or ((blob[5].toInt() and 0xFF) shl 16) or
            ((blob[6].toInt() and 0xFF) shl 8) or (blob[7].toInt() and 0xFF)
        assertEquals(4490, srs)
        // 三元表 DDL 与 srs 行
        assertTrue(model.ddl.any { it.contains("gpkg_spatial_ref_sys") })
        assertTrue(model.ddl.any { it.contains("gpkg_contents") })
        assertTrue(model.ddl.any { it.contains("gpkg_geometry_columns") })
        assertTrue(model.srsRows.any { it.contains(4490) })
        assertEquals(4490, model.geomColumnsRow[3])
    }

    @Test
    fun `T-D08 SHP 导出往返（读回几何、属性、数量一致）`() {
        val exporter = MainDbExporter(FakeMainDb())
        val features = (0 until 5).map { sample(it) }
        val base = File(tmp.root, "export_林地")
        val files = exporter.writeShp(features, fields, base)
        // 五件（12-23 拍板「SHP 导出文件组完整」）：shp/shx/dbf/prj/cpg
        assertEquals(5, files.size)
        assertTrue(files[0].isFile && files[1].isFile && files[2].isFile)
        assertEquals("GEOGCS", files[3].readText().substring(0, 6))
        assertTrue("prj 引 CGCS2000", files[3].readText().contains("CGCS2000"))
        assertEquals("UTF-8", files[4].readText())
        // 用现有读取链回验（读回即规格）
        FileInputStream(files[0]).use { fin ->
            val records = ShpRecordReader.records(BufferedInputStream(fin), "export")
            val back = records.toList()
            assertEquals(5, back.size)
            val first = com.example.xiaofucamera.data.parser.ShpParser.parse(
                ByteArrayInputStream(files[0].readBytes()), "export"
            )
            assertEquals(5, first.size)
            assertEquals(FeatureType.POLYGON, first[0].type)
            assertEquals(114.0, first[0].coordinates.first().longitude, 1e-9)
        }
        // DBF 记录数回验（头 4..7 recordCount）
        val dbf = files[2].readBytes()
        val count = (dbf[4].toInt() and 0xFF) or ((dbf[5].toInt() and 0xFF) shl 8) or
            ((dbf[6].toInt() and 0xFF) shl 16) or ((dbf[7].toInt() and 0xFF) shl 24)
        assertEquals(5, count)
        // 列名 ASCII 还原（"名称"→非 ASCII 全滤 → f1/f2 占位）
        val colNames = exporter.asciiColumnNames(fields)
        assertEquals("f1", colNames[0].first)
        assertEquals("f2", colNames[1].first)
    }

    @Test
    fun `T-D08 readAll 分页聚合（假实现每页 5000 条）`() {
        val db = FakeMainDb()
        val layerId = db.registerLayer("L", "POLYGON", null, "import", emptyList(), "t")
        val rows = (1..12).map { i ->
            FeatureInsert(
                jonyid = i.toLong(),
                geom = WkbCodec.encode(FeatureType.POINT, listOf(GeoCoordinate(30.0, 114.0)))!!,
                attrs = emptyMap(),
                bbox = doubleArrayOf(114.0, 114.0, 30.0, 30.0),
                createdAt = "t", updatedAt = "t",
            )
        }
        db.insertFeatureBatch(layerId, rows, emptyList(), bboxFallback = false)
        val exporter = MainDbExporter(db)
        val all = exporter.readAll(layerId)
        assertEquals(12, all.size)
        assertArrayEquals((1L..12L).toList().toLongArray(), all.map { it.jonyid }.toLongArray())
    }

    @Test
    fun `GPKG 收敛（12-23 拍板）：toGpkgModel 仅建模无写出器，要素表无属性列不进导出 UI`() {
        val exporter = MainDbExporter(FakeMainDb())
        val model = exporter.toGpkgModel("林地", listOf(sample(0)))
        // 拍板后 GPKG 只保留建模（无文件写出器、不进导出 UI）——钉住 DDL 无属性列口径，
        // 防止有人"顺手"把 attrs 写进 GPKG 而不补写出器（静默丢半截）。
        val featDdl = model.ddl.first { it.contains("CREATE TABLE feat_") }
        assertTrue("拍板口径：要素表 DDL 无属性列", !featDdl.contains("名称") && !featDdl.contains("地类"))
        // 五件 SHP 的 .prj 与 GPKG srs definition 同源
        assertTrue(exporter.CGCS2000_WKT.contains("CGCS2000"))
    }

    @Test
    fun `KML 出口往返（KmlParser 回读：几何与属性与 jonyid 一致，多层平铺）`() {
        val exporter = MainDbExporter(FakeMainDb())
        val features = (0 until 3).map { sample(it) }
        val kml = exporter.toKmlDocument(listOf("林地" to features, "空层" to emptyList()))
        val back = com.example.xiaofucamera.data.parser.KmlParser
            .parse(java.io.StringReader(kml))
        assertEquals(3, back.size) // 空层 Folder 不产 Placemark
        assertEquals(FeatureType.POLYGON, back[0].type)
        assertEquals(114.0, back[0].coordinates.first().longitude, 1e-9)
        assertEquals(30.0, back[0].coordinates.first().latitude, 1e-9)
        assertEquals("图斑1", back[0].extendedData["名称"])
        assertEquals("林地", back[0].extendedData["地类"])
        assertEquals("1", back[0].extendedData["jonyid"])
        assertEquals("林地", back[0].extendedData["图层"]) // 平铺口径：层名进属性
        // XML 转义：属性值含特殊字符不出结构错
        val tricky = listOf(
            MainDbExporter.ExportFeature(
                jonyid = 9, type = FeatureType.POINT,
                coordinates = listOf(GeoCoordinate(30.0, 114.0)),
                attrs = mapOf("怪" to "<a>&\"'"),
            )
        )
        val k2 = exporter.toKmlDocument(listOf("T" to tricky))
        val b2 = com.example.xiaofucamera.data.parser.KmlParser.parse(java.io.StringReader(k2))
        assertEquals("<a>&\"'", b2[0].extendedData["怪"])
    }

    @Test
    fun `导出文件名默认值（默认工程_yyyyMMddHHmm 口径）`() {
        val name = com.example.xiaofucamera.data.store.MainDbBridge.suggestedExportFileName(
            java.time.LocalDateTime.of(2026, 12, 23, 9, 53)
        )
        assertEquals("default_202612230953", name)
    }

    @Test
    fun `附件收集（纯 File 逻辑：层下递归收图片，保持层或唯一值形态，非图片滤除）`() {
        val root = tmp.newFolder("photos")
        val layerDir = File(root, "xiaoban4490")
        File(layerDir, "A001").also { it.mkdirs() }
            .let { File(it, "A001_20261223_090000_000.jpg").writeBytes(byteArrayOf(1)) }
        File(layerDir, "A002").also { it.mkdirs() }
            .let { File(it, "A002_20261223_090500_000.png").writeBytes(byteArrayOf(2)) }
        File(layerDir, "A002").let { File(it, "notes.txt").writeText("x") } // 非图片滤除
        File(root, "zm4490").also { it.mkdirs() } // 空层
        val pairs = com.example.xiaofucamera.data.store.MainDbBridge
            .photoAttachmentPairs(root, "xiaoban4490")
        assertEquals(2, pairs.size)
        val rels = pairs.map { it.second }.sorted()
        assertEquals("xiaoban4490/A001/A001_20261223_090000_000.jpg", rels[0])
        assertEquals("xiaoban4490/A002/A002_20261223_090500_000.png", rels[1])
        // 空层与不存在层 = 空表（不报错）
        assertTrue(com.example.xiaofucamera.data.store.MainDbBridge
            .photoAttachmentPairs(root, "zm4490").isEmpty())
        assertTrue(com.example.xiaofucamera.data.store.MainDbBridge
            .photoAttachmentPairs(root, "不存在").isEmpty())
    }

    // ---- Q-PERF-02 / Q-PERF-05（流式化前：上限前置拒绝 + keyset 分页；d026 批次 1）----

    private fun seedPoints(db: FakeMainDb, n: Int): Long {
        val layerId = db.registerLayer("L", "POINT", null, "import", emptyList(), "t")
        val rows = (1..n).map { i ->
            FeatureInsert(
                jonyid = i.toLong(),
                geom = WkbCodec.encode(FeatureType.POINT, listOf(GeoCoordinate(30.0 + i * 0.001, 114.0)))!!,
                attrs = emptyMap(),
                bbox = doubleArrayOf(114.0, 114.0, 30.0, 32.0),
                createdAt = "t", updatedAt = "t",
            )
        }
        rows.chunked(5).forEach { db.insertFeatureBatch(layerId, it, emptyList(), bboxFallback = false) }
        return layerId
    }

    @Test
    fun `Q-PERF-05 readAll 走 keyset 分页_跨页无重无漏_按 fid 升序`() {
        val db = FakeMainDb()
        val layerId = seedPoints(db, 12)
        val exporter = MainDbExporter(db, readPageSize = 5)
        val all = exporter.readAll(layerId)
        assertEquals((1L..12L).toList(), all.map { it.jonyid })
        // 12 行 / 页 5 → 5,5,2 共 3 次（若页恰满会多一次空页调用，此处 12%5!=0，恰 3 次）
        assertEquals(3, db.queryViewportAfterFidCalls)
        assertEquals("不得回退 OFFSET 分页", 0, db.queryViewportCalls)
    }

    @Test
    fun `Q-PERF-02 readAll 超读取上限显式拒绝_不再静默截断`() {
        val db = FakeMainDb()
        val layerId = seedPoints(db, 12)
        val exporter = MainDbExporter(db, readPageSize = 5, maxReadRows = 10)
        val e = try {
            exporter.readAll(layerId); null
        } catch (x: IllegalStateException) {
            x
        }
        assertTrue("超限应抛 IllegalStateException", e != null)
        assertTrue(e!!.message!!.contains("不静默截断"))
        assertTrue(e.message!!.contains("10"))
    }

    @Test
    fun `Q-PERF-02 导出上限_边界与拒绝文案（SHP单层20万_KML合计10万_db不限）`() {
        // 常量按拍板钉死（改上限须同时改契约与测试）
        assertEquals(500_000, MainDbExporter.MAX_EXPORT_ROWS)
        assertEquals(200_000, MainDbExporter.MAX_EXPORT_SHP_ROWS)
        assertEquals(100_000, MainDbExporter.MAX_EXPORT_KML_ROWS)
        // SHP：单层 20 万放行（含等号），另一小层/另一层 200001 拒绝
        assertNull(MainDbExporter.exportLimitError(MainDbBridge.ExportFormat.SHP, listOf("A" to 200_000)))
        assertNull(MainDbExporter.exportLimitError(MainDbBridge.ExportFormat.SHP, listOf("A" to 199_999, "B" to 1)))
        val shp = MainDbExporter.exportLimitError(MainDbBridge.ExportFormat.SHP, listOf("A" to 10, "B" to 200_001))
        assertTrue(shp!!.contains("图层「B」"))
        assertTrue(shp.contains("200001"))
        assertTrue(shp.contains("已拒绝导出"))
        // KML：所选图层合计 10 万放行（空层 0 计入无影响），合计 100001 拒绝
        assertNull(MainDbExporter.exportLimitError(MainDbBridge.ExportFormat.KML, listOf("A" to 60_000, "B" to 40_000, "空" to 0)))
        val kml = MainDbExporter.exportLimitError(MainDbBridge.ExportFormat.KML, listOf("A" to 60_000, "B" to 40_001))
        assertTrue(kml!!.contains("100001"))
        assertTrue(kml.contains("已拒绝导出"))
        // db：整库副本不限（1M 实测成功）
        assertNull(MainDbExporter.exportLimitError(MainDbBridge.ExportFormat.DB, listOf("A" to 1_000_000)))
    }
}
