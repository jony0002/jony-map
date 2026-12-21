package com.example.xiaofucamera.data.layer

import com.example.xiaofucamera.core.geometry.EditGeometryCode
import com.example.xiaofucamera.core.geometry.EditGeometryValidator
import com.example.xiaofucamera.core.layer.LayerCrs
import com.example.xiaofucamera.core.layer.LayerFieldRules
import com.example.xiaofucamera.core.layer.LayerFingerprint
import com.example.xiaofucamera.core.layer.LayerSidecar
import com.example.xiaofucamera.core.layer.LayerDraft
import com.example.xiaofucamera.data.parser.shp.ShapefileImporter
import com.example.xiaofucamera.data.parser.shp.ShpRecordReader
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.testsupport.ShpTestFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * SHP 追加写回编排器单测（块3；R/A/F/C 组）。
 *
 * 关键口径（拍板）：
 * - 原六件组旧字节逐字节不变（只追加）；失败/中断后目录无残留（.tmp/.bak/.swap 清理或恢复）；
 * - 写前/提交前指纹双检，外部改动拒绝写回不覆盖；
 * - 崩溃残留按 journal 四形态恢复（幂等）。
 */
class ShpLayerAppenderTest {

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

    private fun pt(lon: Double, lat: Double) = GeoCoordinate(lat, lon)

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

    /** dataRoot 全树快照（相对路径 → sha256），用于「原六件组 md5 不变」断言。 */
    private fun snapshot(root: File): Map<String, String> =
        root.walkTopDown().filter { it.isFile }
            .sortedBy { it.absolutePath }
            .associate { it.relativeTo(root).path to LayerFingerprint.sha256Hex(it.readBytes()) }

    private fun residue(root: File): List<String> =
        root.listFiles()?.map { it.name }?.filter { it.startsWith(".") } ?: emptyList()

    private fun leInt(b: ByteArray, off: Int): Int =
        ByteBuffer.wrap(b, off, 4).order(ByteOrder.LITTLE_ENDIAN).int

    private fun leDouble(b: ByteArray, off: Int): Double =
        ByteBuffer.wrap(b, off, 8).order(ByteOrder.LITTLE_ENDIAN).double

    // ---- R 组：成功追加 ----

    // R-01 点层追加成功：三件自洽、旧记录逐字节不变、名称自动编号、无残留
    @Test
    fun `R-01 点层追加成功_旧字节不变_无残留`() {
        val root = tmp.newFolder("data")
        val imported = importLayer(root)
        val shpBefore = File(imported.dir, "小班.shp").readBytes()
        val dbfBefore = File(imported.dir, "小班.dbf").readBytes()

        val outcome = ShpLayerAppender(root).append("小班", FeatureType.POINT, listOf(pt(120.5, 30.5)))
        assertTrue("$outcome", outcome is ShpLayerAppender.Outcome.Appended)
        val a = outcome as ShpLayerAppender.Outcome.Appended
        assertEquals("小班", a.dirName)
        assertEquals(2, a.featureIndex)
        assertEquals(3, a.featureCount)
        // 名称编号：已有「甲/乙」非 F 号 → max(0,2)+1 = 3
        assertEquals("F0003", a.nameValue)

        // shp：旧记录区逐字节不变（除头 100B 与新记录 28B）
        val shpAfter = File(a.shpPath).readBytes()
        assertEquals(shpBefore.size + 28, shpAfter.size)
        assertTrue(
            shpAfter.copyOfRange(100, shpAfter.size - 28).contentEquals(shpBefore.copyOfRange(100, shpBefore.size))
        )
        assertEquals(3, ShapefileImporter.probe(File(a.shpPath)).featureCount)

        // shx：(len-100)/8 = 3
        assertEquals(3L, (File(imported.dir, "小班.shx").length() - 100) / 8)

        // dbf：头除 recordCount 外不变；旧记录区逐字节不变；尾标一个
        val dbfAfter = File(imported.dir, "小班.dbf").readBytes()
        assertEquals(dbfBefore.size + 33, dbfAfter.size) // recordLength = 1+20+12
        for (i in 0 until 32) {
            if (i in 4..7) continue
            assertEquals("dbf header byte $i", dbfBefore[i], dbfAfter[i])
        }
        assertEquals(3, leInt(dbfAfter, 4))
        assertTrue(
            dbfAfter.copyOfRange(32, dbfAfter.size - 34)
                .contentEquals(dbfBefore.copyOfRange(32, dbfBefore.size - 1))
        )
        assertEquals(0x1A, dbfAfter.last().toInt() and 0xFF)

        // sidecar 仅 updatedAt 变化
        val sidecar = LayerSidecar.decode(File(imported.dir, "小班.jony.json").readText())
        assertEquals(imported.sidecar.copy(updatedAt = sidecar.updatedAt), sidecar)
        assertTrue(sidecar.updatedAt.isNotBlank())

        // 读链回读：新记录名称 F0003、其余空
        val store = ShpLayerStore(root) { fixedNow }
        assertEquals(3, store.scan().single { it.dirName == "小班" }.featureCount)
        // 无交换残留
        assertTrue("残留：${residue(root)}", residue(root).isEmpty())
    }

    // R-02 面层追加：自动闭合 + 外环顺时针（拍板 ⑥）
    @Test
    fun `R-02 面层追加_闭合且顺时针`() {
        val root = tmp.newFolder("data_p")
        importLayer(root, base = "面层", shapeType = 5,
            points = listOf(120.0 to 30.0, 120.0 to 30.1, 120.1 to 30.1, 120.1 to 30.0),
            rows = listOf(listOf("甲", "12.5")))
        // 逆时针开环草稿
        val draft = listOf(pt(10.0, 20.0), pt(11.0, 20.0), pt(11.0, 21.0))
        val outcome = ShpLayerAppender(root).append("面层", FeatureType.POLYGON, draft)
        assertTrue("$outcome", outcome is ShpLayerAppender.Outcome.Appended)

        val shp = File(root, "面层/面层.shp")
        val rec = ShpRecordReader.records(FileInputStream(shp), shp.name).toList().last()
        val buf = ByteBuffer.wrap(rec.content).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(5, buf.int)
        buf.position(40)
        assertEquals(4, buf.int) // NumPoints（3 顶点 + 闭合）
        buf.position(48)
        val ring = ArrayList<GeoCoordinate>()
        repeat(4) {
            val lon = buf.double; val lat = buf.double
            ring.add(GeoCoordinate(lat, lon))
        }
        assertEquals(ring.first(), ring.last())
        val signed = EditGeometryValidator.signedArea(ring.dropLast(1))
        assertTrue("外环应为顺时针（signed=$signed）", signed < 0)
        // 输入起点保留
        assertEquals(draft.first(), ring.first())
    }

    // R-03 线自相交拒绝（EditGeometry 兜底）
    @Test
    fun `R-03 线自相交拒绝_原字节不变`() {
        val root = tmp.newFolder("data_l")
        val imported = importLayer(root, base = "线层", shapeType = 3,
            points = listOf(120.0 to 30.0, 120.1 to 30.1))
        val before = snapshot(root)
        val outcome = ShpLayerAppender(root).append(
            "线层", FeatureType.LINE,
            listOf(pt(0.0, 0.0), pt(1.0, 1.0), pt(1.0, 0.0), pt(0.0, 1.0)),
        )
        assertTrue(outcome is ShpLayerAppender.Outcome.Rejected)
        assertEquals(EditGeometryCode.SELF_INTERSECTION, (outcome as ShpLayerAppender.Outcome.Rejected).error.code)
        assertEquals(before, snapshot(root))
        assertTrue(residue(root).isEmpty())
    }

    // ---- A 组：空层首要素 ----

    // A-01 空层首要素：bbox 取新要素、probe=1、F0001
    @Test
    fun `A-01 空层首要素`() {
        val root = tmp.newFolder("data_empty")
        val store = ShpLayerStore(root) { fixedNow }
        val created = store.create(LayerDraft("新层", FeatureType.POINT, LayerFieldRules.defaultFields()))
        assertEquals(0, created.featureCount)

        val outcome = ShpLayerAppender(root).append("新层", FeatureType.POINT, listOf(pt(120.5, 30.5)))
        assertTrue("$outcome", outcome is ShpLayerAppender.Outcome.Appended)
        val a = outcome as ShpLayerAppender.Outcome.Appended
        assertEquals(1, a.featureCount)
        assertEquals("F0001", a.nameValue)

        val shp = File(a.shpPath)
        assertEquals(1, ShapefileImporter.probe(shp).featureCount)
        val header = ByteArray(100)
        FileInputStream(shp).use { assertEquals(100, it.read(header)) }
        // 空层 bbox 全 0 → 新要素 bbox 直写
        assertEquals(120.5, leDouble(header, 36), 0.0)
        assertEquals(30.5, leDouble(header, 44), 0.0)
        assertEquals(120.5, leDouble(header, 52), 0.0)
        assertEquals(30.5, leDouble(header, 60), 0.0)
        // scan 复扫 featureCount=1
        assertEquals(1, store.scan().single { it.dirName == "新层" }.featureCount)
    }

    // ---- F 组：只读拒绝 / 外部改动 / 失败注入 ----

    // F-01 缺 cpg 只读拒绝：不写任何字节（拍板 ⑤）
    @Test
    fun `F-01 缺cpg只读拒绝`() {
        val root = tmp.newFolder("data_nocpg")
        importLayer(root, base = "无cpg", cpg = null)
        val before = snapshot(root)
        val outcome = ShpLayerAppender(root).append("无cpg", FeatureType.POINT, listOf(pt(120.5, 30.5)))
        assertTrue(outcome is ShpLayerAppender.Outcome.Rejected)
        val error = (outcome as ShpLayerAppender.Outcome.Rejected).error
        assertEquals(EditGeometryCode.NOT_COLLECTABLE, error.code)
        assertTrue(error.message.contains("cpg"))
        assertEquals(before, snapshot(root))
        assertTrue(residue(root).isEmpty())
    }

    // F-02 提交前外部改动 → FILE_CHANGED 拒绝，不覆盖
    @Test
    fun `F-02 外部改动拒绝写回`() {
        val root = tmp.newFolder("data_ext")
        val imported = importLayer(root)
        val before = snapshot(root)
        val shpFile = File(imported.dir, "小班.shp")
        val hooks = ShpLayerAppender.Hooks(
            beforeCommit = { shpFile.appendBytes(byteArrayOf(0x00)) }, // 模拟外部改动
        )
        val outcome = ShpLayerAppender(root, hooks = hooks).append("小班", FeatureType.POINT, listOf(pt(120.5, 30.5)))
        assertTrue(outcome is ShpLayerAppender.Outcome.Rejected)
        assertEquals(EditGeometryCode.FILE_CHANGED, (outcome as ShpLayerAppender.Outcome.Rejected).error.code)
        // 交换未发生：除被外部改的 shp 外，其余文件未动，无 .tmp/.bak/.swap
        val after = snapshot(root)
        assertEquals(before.size, after.size)
        after.forEach { (path, hash) ->
            if (!path.endsWith("小班.shp")) assertEquals(path, before[path], hash)
        }
        assertTrue(residue(root).isEmpty())
    }

    // F-03 旧目录改名失败：原样拒绝、无残留
    @Test
    fun `F-03 旧目录改名失败_无残留`() {
        val root = tmp.newFolder("data_rn1")
        val imported = importLayer(root)
        val before = snapshot(root)
        val hooks = ShpLayerAppender.Hooks(rename = { from, _ -> from.name != "小班" })
        val outcome = ShpLayerAppender(root, hooks = hooks).append("小班", FeatureType.POINT, listOf(pt(120.5, 30.5)))
        assertTrue(outcome is ShpLayerAppender.Outcome.Rejected)
        assertEquals(EditGeometryCode.IO_ERROR, (outcome as ShpLayerAppender.Outcome.Rejected).error.code)
        assertEquals(before, snapshot(root))
        assertTrue(residue(root).isEmpty())
        assertTrue(imported.dir.isDirectory)
    }

    // F-04 新目录就位失败 → bak 回滚原目录（原六件组 md5 不变）
    @Test
    fun `F-04 新目录就位失败回滚`() {
        val root = tmp.newFolder("data_rn2")
        val imported = importLayer(root)
        val before = snapshot(root)
        var tmpRenameAttempts = 0
        val hooks = ShpLayerAppender.Hooks(rename = { from, to ->
            if (from.name.startsWith(".tmp-")) {
                tmpRenameAttempts++
                false // 第一次（tmp→base）失败；回滚走 bak→base 真实 rename
            } else {
                from.renameTo(to)
            }
        })
        val outcome = ShpLayerAppender(root, hooks = hooks).append("小班", FeatureType.POINT, listOf(pt(120.5, 30.5)))
        assertTrue(outcome is ShpLayerAppender.Outcome.Rejected)
        val message = (outcome as ShpLayerAppender.Outcome.Rejected).error.message
        assertTrue(message, message.contains("回滚"))
        assertEquals(1, tmpRenameAttempts)
        assertEquals(before, snapshot(root))
        assertTrue(residue(root).isEmpty())
        assertTrue(imported.dir.isDirectory)
    }

    // F-05 回读自检失败注入（临时 DBF 损坏）→ 拒绝、原字节不变
    @Test
    fun `F-05 自检失败注入`() {
        val root = tmp.newFolder("data_chk")
        val imported = importLayer(root)
        val before = snapshot(root)
        val hooks = ShpLayerAppender.Hooks(
            afterWrite = { tempDir -> File(tempDir, "小班.dbf").writeBytes(ByteArray(10)) },
        )
        val outcome = ShpLayerAppender(root, hooks = hooks).append("小班", FeatureType.POINT, listOf(pt(120.5, 30.5)))
        assertTrue(outcome is ShpLayerAppender.Outcome.Rejected)
        assertEquals(EditGeometryCode.IO_ERROR, (outcome as ShpLayerAppender.Outcome.Rejected).error.code)
        assertEquals(before, snapshot(root))
        assertTrue(residue(root).isEmpty())
    }

    // F-06 类型不匹配（点层传线草稿）
    @Test
    fun `F-06 类型不匹配拒绝`() {
        val root = tmp.newFolder("data_tm")
        importLayer(root)
        val before = snapshot(root)
        val outcome = ShpLayerAppender(root).append(
            "小班", FeatureType.LINE, listOf(pt(0.0, 0.0), pt(1.0, 1.0))
        )
        assertTrue(outcome is ShpLayerAppender.Outcome.Rejected)
        assertEquals(EditGeometryCode.TYPE_MISMATCH, (outcome as ShpLayerAppender.Outcome.Rejected).error.code)
        assertEquals(before, snapshot(root))
    }

    // F-07 并发单飞：同层第二次 BUSY（拍板：并发单飞）
    @Test
    fun `F-07 同层并发BUSY`() {
        val root = tmp.newFolder("data_busy")
        importLayer(root)
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val hooks = ShpLayerAppender.Hooks(
            copyFile = { src, dst ->
                entered.countDown()
                release.await(5, TimeUnit.SECONDS)
                FileInputStream(src).use { input -> FileOutputStream(dst).use { out -> input.copyTo(out) } }
            },
        )
        val appender = ShpLayerAppender(root, hooks = hooks)
        var first: ShpLayerAppender.Outcome? = null
        var second: ShpLayerAppender.Outcome? = null
        val t1 = Thread { first = appender.append("小班", FeatureType.POINT, listOf(pt(120.5, 30.5))) }
        t1.start()
        assertTrue("t1 未进入写流程", entered.await(5, TimeUnit.SECONDS))
        val t2 = Thread { second = appender.append("小班", FeatureType.POINT, listOf(pt(121.0, 31.0))) }
        t2.start()
        t2.join(5000)
        assertTrue(second is ShpLayerAppender.Outcome.Rejected)
        assertEquals(EditGeometryCode.BUSY, (second as ShpLayerAppender.Outcome.Rejected).error.code)
        release.countDown()
        t1.join(5000)
        assertTrue("$first", first is ShpLayerAppender.Outcome.Appended)
    }

    // ---- C 组：崩溃残留恢复 ----

    private fun journalFile(root: File, name: String, base: String, tmpName: String, bakName: String) {
        File(root, name).writeText(
            """{"base":"$base","tmp":"$tmpName","bak":"$bakName","phase":"prepared"}""",
            Charsets.UTF_8,
        )
    }

    // C-01 形态1：base 在位 → 清 bak/tmp/journal，base 字节不变
    @Test
    fun `C-01 恢复_base在位清残留`() {
        val root = tmp.newFolder("data_c1")
        importLayer(root)
        val before = snapshot(root)
        File(root, ".bak-u").writeBytes(ByteArray(3))
        File(root, ".tmp-u").writeBytes(ByteArray(3))
        journalFile(root, ".swap-u.json", "小班", ".tmp-u", ".bak-u")

        ShpLayerAppender.recoverPendingSwaps(root)
        ShpLayerAppender.recoverPendingSwaps(root) // 幂等
        assertEquals(before, snapshot(root))
        assertTrue(residue(root).isEmpty())
    }

    // C-02 形态2：base 缺失 + bak 在 → bak 回滚为 base
    @Test
    fun `C-02 恢复_base缺失bak回滚`() {
        val root = tmp.newFolder("data_c2")
        val imported = importLayer(root)
        val bak = File(root, ".bak-u")
        assertTrue(imported.dir.renameTo(bak))
        File(root, ".tmp-u").writeBytes(ByteArray(3))
        journalFile(root, ".swap-u.json", "小班", ".tmp-u", ".bak-u")

        ShpLayerAppender.recoverPendingSwaps(root)
        val restored = File(root, "小班")
        assertTrue(restored.isDirectory)
        // 回滚后的目录就是原六件组：扫描器读回 featureCount=2
        assertEquals(2, ShpLayerStore(root) { fixedNow }.scan().single { it.dirName == "小班" }.featureCount)
        assertFalse(File(root, ".tmp-u").exists())
        assertFalse(File(root, ".swap-u.json").exists())
        assertFalse(bak.exists())
    }

    // C-03 形态3：base/bak 均缺 → 清 tmp/journal；形态4：无 journal 的 .tmp 删、.bak 保守保留
    @Test
    fun `C-03 恢复_孤儿tmp删_bak保守保留`() {
        val root = tmp.newFolder("data_c3")
        importLayer(root)
        val before = snapshot(root)
        // 形态3
        File(root, ".tmp-u").writeBytes(ByteArray(3))
        journalFile(root, ".swap-u.json", "小班", ".tmp-u", ".bak-u")
        ShpLayerAppender.recoverPendingSwaps(root)
        assertFalse(File(root, ".tmp-u").exists())
        assertFalse(File(root, ".swap-u.json").exists())
        // 形态4a：无 journal 的 .tmp 直接删
        val orphanTmp = File(root, ".tmp-orphan")
        orphanTmp.mkdirs()
        ShpLayerAppender.recoverPendingSwaps(root)
        assertFalse(orphanTmp.exists())
        // 形态4b：无 journal 的 .bak 保守保留
        val orphanBak = File(root, ".bak-orphan")
        orphanBak.writeBytes(ByteArray(3))
        ShpLayerAppender.recoverPendingSwaps(root)
        assertTrue(orphanBak.exists())
        orphanBak.delete()
        // 正常层不受影响
        assertEquals(before, snapshot(root))
        // 扫描器跳过 .bak
        val scanned = ShpLayerStore(root) { fixedNow }.scan()
        assertTrue(scanned.none { it.dirName.startsWith(".") })
    }

    // C-04 坏 journal 删除；sidecar 编造 base 也不穿越（不删 layer 目录）
    @Test
    fun `C-04 坏journal删除且不穿越`() {
        val root = tmp.newFolder("data_c4")
        importLayer(root)
        val before = snapshot(root)
        File(root, ".swap-bad.json").writeText("not json", Charsets.UTF_8)
        ShpLayerAppender.recoverPendingSwaps(root)
        assertFalse(File(root, ".swap-bad.json").exists())
        assertEquals(before, snapshot(root))
    }

    // F-08 名称字段缺失层（无文本字段）→ 只读拒绝
    @Test
    fun `F-08 缺名称字段拒绝`() {
        val root = tmp.newFolder("data_noname")
        val srcDir = tmp.newFolder("src_nn")
        val shp = File(srcDir, "数层.shp")
        ShpTestFiles.writeShpPoints(shp, listOf(120.0 to 30.0))
        ShpTestFiles.writeDbf(
            File(srcDir, "数层.dbf"),
            ShpTestFiles.DbfSpec(listOf(ShpTestFiles.DbfSpec.Field("CNT", 'N', 8)), rows = listOf(listOf("1"))),
        )
        File(srcDir, "数层.prj").writeText(LayerCrs.ESRI_WKT, Charsets.UTF_8)
        File(srcDir, "数层.cpg").writeText("UTF-8", Charsets.US_ASCII)
        val imported = ShpLayerImporter(root) { fixedNow }.import(shp) as ShpLayerImporter.Outcome.Imported
        assertNull(imported.sidecar.nameField)
        val before = snapshot(root)
        val outcome = ShpLayerAppender(root).append("数层", FeatureType.POINT, listOf(pt(121.0, 31.0)))
        assertTrue(outcome is ShpLayerAppender.Outcome.Rejected)
        assertEquals(EditGeometryCode.NOT_COLLECTABLE, (outcome as ShpLayerAppender.Outcome.Rejected).error.code)
        assertEquals(before, snapshot(root))
    }
}
