package com.example.xiaofucamera.data.layer

import com.example.xiaofucamera.core.geometry.EditGeometryCode
import com.example.xiaofucamera.core.layer.LayerCrs
import com.example.xiaofucamera.core.layer.LayerFingerprint
import com.example.xiaofucamera.core.layer.LayerSidecar
import com.example.xiaofucamera.data.parser.dbf.DbfReader
import com.example.xiaofucamera.data.parser.shp.ShapefileImporter
import com.example.xiaofucamera.data.parser.shp.ShpRecordReader
import com.example.xiaofucamera.testsupport.ShpTestFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * SHP 要素删除编排器单测（12-22 晚拍板：选中图斑/点可删除；D/R/F 组）。
 *
 * 关键口径（与追加同一安全链）：
 * - 剩余记录内容逐字节不变（shp 重编号 / dbf 只删记录区一条 + recordCount-1）；
 * - 失败/中断后目录无残留（.tmp/.bak/.swap 清理或恢复），原六件组 md5 不变；
 * - 写前/提交前指纹双检，外部改动拒绝不覆盖。
 */
class ShpLayerDeleterTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val fixedNow = 1_766_000_000_000L

    private val dbfSpec = ShpTestFiles.DbfSpec(
        fields = listOf(
            ShpTestFiles.DbfSpec.Field("NAME", 'C', 20),
            ShpTestFiles.DbfSpec.Field("AREA", 'N', 12, 3),
        ),
        rows = listOf(listOf("甲", "12.5"), listOf("乙", "3.25")),
    )

    /** dataRoot 全树快照（相对路径 → sha256），用于「原六件组 md5 不变」断言。 */
    private fun snapshot(root: File): Map<String, String> =
        root.walkTopDown().filter { it.isFile }
            .sortedBy { it.absolutePath }
            .associate { it.relativeTo(root).path to LayerFingerprint.sha256Hex(it.readBytes()) }

    private fun residue(root: File): List<String> =
        root.listFiles()?.map { it.name }?.filter { it.startsWith(".") } ?: emptyList()

    private fun leInt(b: ByteArray, off: Int): Int =
        ByteBuffer.wrap(b, off, 4).order(ByteOrder.LITTLE_ENDIAN).int

    private fun importLayer(
        root: File,
        base: String = "小班",
        shapeType: Int = 1,
        points: List<Pair<Double, Double>> = listOf(120.0 to 30.0, 120.1 to 30.1),
        cpg: String? = "UTF-8",
        rows: List<List<String>> = dbfSpec.rows,
    ): ShpLayerImporter.Outcome.Imported {
        val srcDir = tmp.newFolder("src_$base")
        val shp = File(srcDir, "$base.shp")
        when (shapeType) {
            3 -> ShpTestFiles.writeShpPolyline(shp, listOf(points), shapeType = 3)
            5 -> ShpTestFiles.writeShpPolygon(shp, listOf(points + points.first()), shapeType = 5)
            else -> ShpTestFiles.writeShpPoints(shp, points)
        }
        ShpTestFiles.writeDbf(File(srcDir, "$base.dbf"), ShpTestFiles.DbfSpec(dbfSpec.fields, rows))
        File(srcDir, "$base.prj").writeText(LayerCrs.ESRI_WKT, Charsets.UTF_8)
        if (cpg != null) File(srcDir, "$base.cpg").writeText(cpg, Charsets.US_ASCII)
        return ShpLayerImporter(root) { fixedNow }.import(shp) as ShpLayerImporter.Outcome.Imported
    }

    // ---- D 组：成功删除 ----

    // D-01 点层删首条：shp 重编号 1..N-1、剩余内容逐字节不变、dbf 删对应行、无残留
    @Test
    fun `D-01 点层删首条_剩余内容不变_无残留`() {
        val root = tmp.newFolder("data")
        val imported = importLayer(root)
        val shpBefore = File(imported.dir, "小班.shp").readBytes()
        val dbfBefore = File(imported.dir, "小班.dbf").readBytes()

        val outcome = ShpLayerDeleter(root).delete("小班", 0)
        assertTrue("$outcome", outcome is ShpLayerDeleter.Outcome.Deleted)
        val d = outcome as ShpLayerDeleter.Outcome.Deleted
        assertEquals("小班", d.dirName)
        assertEquals(0, d.deletedIndex)
        assertEquals(1, d.featureCount)

        // shp：剩余记录（原第 2 条）内容逐字节不变、重编号为 1
        val shp = File(d.shpPath)
        val records = FileInputStream(shp).use { ShpRecordReader.records(it, shp.name).toList() }
        assertEquals(1, records.size)
        val originalList = ShpRecordReader.records(shpBefore.inputStream(), "小班.shp").toList()
        assertTrue(records[0].content.contentEquals(originalList[1].content))
        // 新文件长度 = 100 头 + 1×(8 记录头 + 原第 2 条内容)
        assertEquals(
            100 + 8 + originalList[1].content.size,
            shp.length().toInt()
        )

        // 头：文件长度字段与实际一致；shapeType 不变
        val header = ByteArray(100)
        FileInputStream(shp).use { assertEquals(100, it.read(header)) }
        assertEquals(shp.length() / 2, ByteBuffer.wrap(header, 24, 4).order(ByteOrder.BIG_ENDIAN).int.toLong())
        assertEquals(1, leInt(header, 32))

        // shx：(len-100)/8 = 1
        assertEquals(1L, (File(imported.dir, "小班.shx").length() - 100) / 8)

        // dbf：recordCount-1；剩余记录区 = 原第 2 条字节；尾标 0x1A
        val dbfAfter = File(imported.dir, "小班.dbf").readBytes()
        assertEquals(1, leInt(dbfAfter, 4))
        val recordLength = 1 + dbfSpec.fields.sumOf { it.length } // 33 = 删除标记 1 + NAME 20 + AREA 12
        assertEquals(33, recordLength)
        assertEquals(97 + recordLength + 1, dbfAfter.size) // 头 97 = 32+32×2字段+终止符
        assertEquals(0x1A, dbfAfter.last().toInt() and 0xFF)
        val headerLen = 97 // 32+32×2字段+0x0D 终止符（与 writeDbf 构造一致）
        assertTrue(
            "剩余记录区应与原第 2 条逐字节相同",
            dbfAfter.copyOfRange(headerLen, headerLen + recordLength)
                .contentEquals(dbfBefore.copyOfRange(headerLen + recordLength, headerLen + 2 * recordLength))
        )
        // 读链回读：剩余名称 = 乙
        val names = ArrayList<String?>()
        DbfReader.open({ FileInputStream(File(imported.dir, "小班.dbf")) }, "UTF-8")
            .scan(intArrayOf(0)) { _, values -> names.add(values[0]); true }
        assertEquals(listOf("乙"), names)

        // probe / 索引器
        assertEquals(1, ShapefileImporter.probe(shp).featureCount)
        val index = LayerFeatureIndexer.index(shp)
        assertEquals(1, index.recordCount)
        assertFalse(index.truncated)

        // sidecar 仅 updatedAt 变化
        val sidecar = LayerSidecar.decode(File(imported.dir, "小班.jony.json").readText())
        assertEquals(imported.sidecar.copy(updatedAt = sidecar.updatedAt), sidecar)

        // 无交换残留
        assertTrue("残留：${residue(root)}", residue(root).isEmpty())
    }

    // D-02 点层删末条：删后剩 1 条（首条内容不变）
    @Test
    fun `D-02 点层删末条`() {
        val root = tmp.newFolder("data_d2")
        val imported = importLayer(root)
        val outcome = ShpLayerDeleter(root).delete("小班", 1)
        assertTrue("$outcome", outcome is ShpLayerDeleter.Outcome.Deleted)
        assertEquals(1, (outcome as ShpLayerDeleter.Outcome.Deleted).featureCount)
        val shp = File(imported.dir, "小班.shp")
        val records = FileInputStream(shp).use { ShpRecordReader.records(it, shp.name).toList() }
        assertEquals(1, records.size)
        val names = ArrayList<String?>()
        DbfReader.open({ FileInputStream(File(imported.dir, "小班.dbf")) }, "UTF-8")
            .scan(intArrayOf(0)) { _, values -> names.add(values[0]); true }
        assertEquals(listOf("甲"), names)
        assertTrue(residue(root).isEmpty())
    }

    // D-03 删到空层：shp 头长度=100、bbox 全 0、probe=0；空层仍可再追加（append 链回归）
    @Test
    fun `D-03 删到空层_仍可再追加`() {
        val root = tmp.newFolder("data_d3")
        val imported = importLayer(root)
        var outcome = ShpLayerDeleter(root).delete("小班", 0)
        assertTrue("$outcome", outcome is ShpLayerDeleter.Outcome.Deleted)
        outcome = ShpLayerDeleter(root).delete("小班", 0)
        assertTrue("$outcome", outcome is ShpLayerDeleter.Outcome.Deleted)
        assertEquals(0, (outcome as ShpLayerDeleter.Outcome.Deleted).featureCount)

        val shp = File(imported.dir, "小班.shp")
        assertEquals(100L, shp.length())
        val header = shp.readBytes()
        assertEquals(0.0, ByteBuffer.wrap(header, 36, 8).order(ByteOrder.LITTLE_ENDIAN).double, 0.0)
        assertEquals(0, ShapefileImporter.probe(shp).featureCount)

        // 空层回归：再追加 1 条成功（F0001；追加器要求无删除记录、记录数一致）
        val append = ShpLayerAppender(root).append(
            "小班", com.example.xiaofucamera.domain.model.FeatureType.POINT,
            listOf(com.example.xiaofucamera.domain.model.GeoCoordinate(30.5, 120.5)),
        )
        assertTrue("$append", append is ShpLayerAppender.Outcome.Appended)
        assertEquals(1, (append as ShpLayerAppender.Outcome.Appended).featureCount)
        assertTrue(residue(root).isEmpty())
    }

    // D-04 线/面层删除（内容逐字节不变）
    @Test
    fun `D-04 面层删除_剩余内容不变`() {
        val root = tmp.newFolder("data_d4")
        importLayer(
            root, base = "面层", shapeType = 5,
            points = listOf(120.0 to 30.0, 120.0 to 30.1, 120.1 to 30.1, 120.1 to 30.0),
            rows = listOf(listOf("甲", "12.5")),
        )
        val outcome = ShpLayerDeleter(root).delete("面层", 0)
        assertTrue("$outcome", outcome is ShpLayerDeleter.Outcome.Deleted)
        assertEquals(0, (outcome as ShpLayerDeleter.Outcome.Deleted).featureCount)
        val shp = File(root, "面层/面层.shp")
        val records = FileInputStream(shp).use { ShpRecordReader.records(it, shp.name).toList() }
        assertEquals(0, records.size)
        assertEquals(0, ShapefileImporter.probe(shp).featureCount)
        assertTrue(residue(root).isEmpty())
    }

    // ---- R 组：拒绝 ----

    // R-01 下标越界
    @Test
    fun `R-01 下标越界拒绝`() {
        val root = tmp.newFolder("data_r1")
        importLayer(root)
        val before = snapshot(root)
        listOf(-1, 2, 99).forEach { idx ->
            val outcome = ShpLayerDeleter(root).delete("小班", idx)
            assertTrue("$outcome", outcome is ShpLayerDeleter.Outcome.Rejected)
            assertEquals(
                EditGeometryCode.NOT_COLLECTABLE,
                (outcome as ShpLayerDeleter.Outcome.Rejected).error.code
            )
        }
        assertEquals(before, snapshot(root))
        assertTrue(residue(root).isEmpty())
    }

    // R-02 只读层拒绝（缺 cpg）：不写任何字节
    @Test
    fun `R-02 缺cpg只读拒绝`() {
        val root = tmp.newFolder("data_r2")
        importLayer(root, base = "无cpg", cpg = null)
        val before = snapshot(root)
        val outcome = ShpLayerDeleter(root).delete("无cpg", 0)
        assertTrue(outcome is ShpLayerDeleter.Outcome.Rejected)
        assertEquals(EditGeometryCode.NOT_COLLECTABLE, (outcome as ShpLayerDeleter.Outcome.Rejected).error.code)
        assertEquals(before, snapshot(root))
        assertTrue(residue(root).isEmpty())
    }

    // R-03 提交前外部改动 → FILE_CHANGED，不覆盖
    @Test
    fun `R-03 外部改动拒绝`() {
        val root = tmp.newFolder("data_r3")
        val imported = importLayer(root)
        val before = snapshot(root)
        val shpFile = File(imported.dir, "小班.shp")
        val hooks = ShpLayerDeleter.Hooks(
            beforeCommit = { shpFile.appendBytes(byteArrayOf(0x00)) },
        )
        val outcome = ShpLayerDeleter(root, hooks = hooks).delete("小班", 0)
        assertTrue(outcome is ShpLayerDeleter.Outcome.Rejected)
        assertEquals(EditGeometryCode.FILE_CHANGED, (outcome as ShpLayerDeleter.Outcome.Rejected).error.code)
        val after = snapshot(root)
        assertEquals(before.size, after.size)
        after.forEach { (path, hash) ->
            if (!path.endsWith("小班.shp")) assertEquals(path, before[path], hash)
        }
        assertTrue(residue(root).isEmpty())
    }

    // R-04 旧目录改名失败：原样拒绝、无残留
    @Test
    fun `R-04 改名失败无残留`() {
        val root = tmp.newFolder("data_r4")
        val imported = importLayer(root)
        val before = snapshot(root)
        val hooks = ShpLayerDeleter.Hooks(rename = { from, _ -> from.name != "小班" })
        val outcome = ShpLayerDeleter(root, hooks = hooks).delete("小班", 0)
        assertTrue(outcome is ShpLayerDeleter.Outcome.Rejected)
        assertEquals(EditGeometryCode.IO_ERROR, (outcome as ShpLayerDeleter.Outcome.Rejected).error.code)
        assertEquals(before, snapshot(root))
        assertTrue(residue(root).isEmpty())
        assertTrue(imported.dir.isDirectory)
    }

    // R-05 自检失败注入（临时 DBF 损坏）→ 拒绝、原字节不变
    @Test
    fun `R-05 自检失败注入`() {
        val root = tmp.newFolder("data_r5")
        val imported = importLayer(root)
        val before = snapshot(root)
        val hooks = ShpLayerDeleter.Hooks(
            afterWrite = { tempDir -> File(tempDir, "小班.dbf").writeBytes(ByteArray(10)) },
        )
        val outcome = ShpLayerDeleter(root, hooks = hooks).delete("小班", 0)
        assertTrue(outcome is ShpLayerDeleter.Outcome.Rejected)
        assertEquals(EditGeometryCode.IO_ERROR, (outcome as ShpLayerDeleter.Outcome.Rejected).error.code)
        assertEquals(before, snapshot(root))
        assertTrue(residue(root).isEmpty())
    }

    // R-06 新目录就位失败 → bak 回滚原目录（原六件组 md5 不变）
    @Test
    fun `R-06 新目录就位失败回滚`() {
        val root = tmp.newFolder("data_r6")
        val imported = importLayer(root)
        val before = snapshot(root)
        var tmpRenameAttempts = 0
        val hooks = ShpLayerDeleter.Hooks(rename = { from, to ->
            if (from.name.startsWith(".tmp-")) {
                tmpRenameAttempts++
                false
            } else {
                from.renameTo(to)
            }
        })
        val outcome = ShpLayerDeleter(root, hooks = hooks).delete("小班", 0)
        assertTrue(outcome is ShpLayerDeleter.Outcome.Rejected)
        val message = (outcome as ShpLayerDeleter.Outcome.Rejected).error.message
        assertTrue(message, message.contains("回滚"))
        assertEquals(1, tmpRenameAttempts)
        assertEquals(before, snapshot(root))
        assertTrue(residue(root).isEmpty())
        assertTrue(imported.dir.isDirectory)
    }

    // R-07 非法目录名（穿越/隐藏）拒绝
    @Test
    fun `R-07 目录名非法拒绝`() {
        val root = tmp.newFolder("data_r7")
        importLayer(root)
        val before = snapshot(root)
        listOf("../小班", ".tmp-x", "小班/子").forEach { dir ->
            val outcome = ShpLayerDeleter(root).delete(dir, 0)
            assertTrue("$dir -> $outcome", outcome is ShpLayerDeleter.Outcome.Rejected)
            assertEquals(
                EditGeometryCode.NOT_COLLECTABLE,
                (outcome as ShpLayerDeleter.Outcome.Rejected).error.code
            )
        }
        assertEquals(before, snapshot(root))
    }

    // R-08 崩溃残留恢复复用追加器的 journal 逻辑（base 在位 → 清残留）
    @Test
    fun `R-08 删除前恢复残留journal`() {
        val root = tmp.newFolder("data_r8")
        importLayer(root)
        val before = snapshot(root)
        File(root, ".bak-u").writeBytes(ByteArray(3))
        File(root, ".tmp-u").writeBytes(ByteArray(3))
        File(root, ".swap-u.json").writeText(
            """{"base":"小班","tmp":".tmp-u","bak":".bak-u","phase":"prepared"}""",
            Charsets.UTF_8,
        )
        ShpLayerDeleter(root).delete("小班", 0)
        // 恢复逻辑先跑：bak/tmp/journal 清掉，删除本身成功
        assertTrue(residue(root).isEmpty())
        val names = ArrayList<String?>()
        DbfReader.open({ FileInputStream(File(root, "小班/小班.dbf")) }, "UTF-8")
            .scan(intArrayOf(0)) { _, values -> names.add(values[0]); true }
        assertEquals(listOf("乙"), names)
    }
}
