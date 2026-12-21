package com.example.xiaofucamera.data.layer

import com.example.xiaofucamera.core.layer.CachedFeatureRef
import com.example.xiaofucamera.core.layer.CachedField
import com.example.xiaofucamera.core.layer.CachedLayer
import com.example.xiaofucamera.core.layer.LayerCachePlanner
import com.example.xiaofucamera.core.layer.LayerCacheQuery
import com.example.xiaofucamera.core.layer.LayerCacheState
import com.example.xiaofucamera.core.layer.LayerCacheStats
import com.example.xiaofucamera.core.layer.LayerCrs
import com.example.xiaofucamera.core.layer.LayerFingerprint
import com.example.xiaofucamera.testsupport.ShpTestFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException

/**
 * 缓存编排单测（块2a-2）：用假后端验证加载/复用/失效/坏库重建/异常回退纯扫描。
 * ⚠️ 真实 SQLite 行为（建表/查询/R-tree/坏库）不在这里（JVM 无 SQLite），由模拟器/真机实测 + Python 审库。
 */
class LayerCacheManagerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val fixedNow = 1_766_000_000_000L

    private val dbf = ShpTestFiles.DbfSpec(
        fields = listOf(
            ShpTestFiles.DbfSpec.Field("NAME", 'C', 20),
            ShpTestFiles.DbfSpec.Field("AREA", 'N', 12, 3),
        ),
        rows = listOf(listOf("甲", "12.5"), listOf("乙", "3.25")),
    )

    private fun importLayer(
        dataRoot: File,
        base: String,
        points: List<Pair<Double, Double>> = listOf(120.0 to 30.0, 120.1 to 30.1),
    ): ShpLayerImporter.Outcome.Imported {
        val srcDir = tmp.newFolder("src_$base")
        val shp = File(srcDir, "$base.shp")
        ShpTestFiles.writeShpPoints(shp, points)
        ShpTestFiles.writeDbf(File(srcDir, "$base.dbf"), dbf)
        File(srcDir, "$base.prj").writeText(LayerCrs.ESRI_WKT, Charsets.UTF_8)
        File(srcDir, "$base.cpg").writeText("UTF-8", Charsets.US_ASCII)
        val out = ShpLayerImporter(dataRoot) { fixedNow }.import(shp)
        return out as ShpLayerImporter.Outcome.Imported
    }

    private fun snapshot(root: File): Map<String, String> =
        root.walkTopDown().filter { it.isFile }
            .sortedBy { it.absolutePath }
            .associate { it.relativeTo(root).path to LayerFingerprint.sha256Hex(it.readBytes()) }

    /** 内存假后端：只验证编排逻辑（复用/重扫/删除/回退），不碰真实 SQLite。 */
    private class FakeBackend(var openState: LayerCacheState) : LayerCacheBackend {
        val layerRows = LinkedHashMap<String, CachedLayer>()
        val fieldRows = HashMap<String, List<CachedField>>()
        val featureRows = HashMap<String, List<CachedFeatureRef>>()
        val upserted = ArrayList<String>()
        val deleted = ArrayList<String>()
        var openError: Throwable? = null
        var openCalls = 0
        var rtree = true
        private var state = openState

        override fun open(): LayerCacheState {
            openCalls++
            openError?.let { throw it }
            state = openState
            if (openState == LayerCacheState.MISSING) openState = LayerCacheState.OK
            return state
        }

        override fun state(): LayerCacheState = state

        override fun rtreeAvailable(): Boolean = rtree

        override fun readFingerprints(): List<LayerCachePlanner.Previous> =
            layerRows.values.map { LayerCachePlanner.Previous(it.dirName, it.fingerprint) }.sortedBy { it.dirName }

        override fun deleteLayer(dirName: String) {
            deleted.add(dirName)
            layerRows.remove(dirName)
            fieldRows.remove(dirName)
            featureRows.remove(dirName)
        }

        override fun upsertLayer(layer: CachedLayer, fields: List<CachedField>, features: List<CachedFeatureRef>) {
            upserted.add(layer.dirName)
            layerRows[layer.dirName] = layer
            fieldRows[layer.dirName] = fields
            featureRows[layer.dirName] = features
        }

        override fun layers(): List<CachedLayer> = layerRows.values.sortedBy { it.dirName }

        override fun fields(dirName: String): List<CachedField> = fieldRows[dirName] ?: emptyList()

        override fun queryBbox(
            dirName: String,
            minX: Double,
            minY: Double,
            maxX: Double,
            maxY: Double,
        ): List<CachedFeatureRef> {
            val bbox = LayerCacheQuery.normalize(minX, minY, maxX, maxY) ?: return emptyList()
            return LayerCacheQuery.filterSorted(featureRows[dirName] ?: emptyList(), bbox)
        }

        override fun stats(): LayerCacheStats = LayerCacheStats(
            layerCount = layerRows.size,
            fieldCount = fieldRows.values.sumOf { it.size },
            featureCount = featureRows.values.sumOf { it.size },
            rtreeAvailable = rtree,
            rtreeRows = if (rtree) featureRows.values.sumOf { it.size } else 0,
            schemaVersion = 1,
            enabled = true,
        )

        override fun invalidate(dirName: String?) {
            if (dirName == null) {
                layerRows.clear(); fieldRows.clear(); featureRows.clear()
            } else {
                deleteLayer(dirName)
            }
        }

        override fun close() = Unit
    }

    @Test
    fun `M-01 首次加载 建库重扫全部有效层 半套不进缓存`() {
        val dataRoot = tmp.newFolder("data_m01")
        val cacheRoot = File(tmp.root, "cache_m01/layers")
        val a = importLayer(dataRoot, "甲班")
        importLayer(dataRoot, "乙班")
        // 半套目录：只有 sidecar（缺 shp/shx/dbf）→ inspect 返回 null
        val half = File(dataRoot, "半套").apply { mkdirs() }
        File(a.dir, "甲班.jony.json").copyTo(File(half, "半套.jony.json"))

        val fake = FakeBackend(LayerCacheState.MISSING)
        val logs = ArrayList<String>()
        val mgr = LayerCacheManager(dataRoot, cacheRoot, ShpLayerStore(dataRoot), { fake }, { fixedNow }) { logs.add(it) }
        val result = mgr.load()

        assertTrue(result.cacheEnabled)
        assertEquals(listOf("乙班", "甲班"), result.layers.map { it.dirName })
        assertEquals(listOf("乙班", "甲班"), fake.upserted.sorted())
        assertEquals(setOf("甲班", "乙班"), fake.layerRows.keys)
        assertEquals(listOf("NAME", "AREA"), fake.fieldRows.getValue("甲班").map { it.dbfName })
        assertEquals(2, fake.fieldRows.getValue("甲班").size)
        assertEquals(2, fake.featureRows.getValue("甲班").size)
        assertEquals(listOf(0, 1), fake.featureRows.getValue("甲班").map { it.fid })
        assertTrue(fake.deleted.contains("半套"))
        assertTrue(logs.any { it.contains("inspect 失败") })
        assertEquals(2, result.stats.layerCount)
        assertEquals(4, result.stats.featureCount)
        assertTrue(result.stats.enabled)
        assertEquals(LayerCacheState.MISSING, fake.state())
        assertTrue(logs.any { it.contains("首次建库") || it.contains("缓存加载完成") })
    }

    @Test
    fun `M-02 二次加载指纹未变全部复用 不重扫 元数据原样还原`() {
        val dataRoot = tmp.newFolder("data_m02")
        val cacheRoot = File(tmp.root, "cache_m02/layers")
        val a = importLayer(dataRoot, "甲班")
        importLayer(dataRoot, "乙班")
        val fake = FakeBackend(LayerCacheState.MISSING)
        val factory: (File) -> LayerCacheBackend = { fake }
        val first = LayerCacheManager(dataRoot, cacheRoot, ShpLayerStore(dataRoot), factory, { fixedNow }).load()
        assertEquals(2, fake.upserted.size)

        val second = LayerCacheManager(dataRoot, cacheRoot, ShpLayerStore(dataRoot), factory, { fixedNow }).load()
        assertEquals("复用不应重扫", 2, fake.upserted.size)
        assertEquals(first.layers, second.layers)
        val restored = second.layers.first { it.dirName == "甲班" }
        assertEquals(a.shpFile.absolutePath, restored.shpPath)
        assertEquals("甲班", restored.displayName)
        assertEquals(2, restored.meta.featureCount)
        assertTrue(restored.meta.collectable)
        assertEquals("NAME", restored.meta.nameField)
        assertEquals("EPSG:4490", restored.meta.crsClass)
        assertEquals("IMPORTED", restored.meta.origin)
    }

    @Test
    fun `M-03 外部改 sidecar 只重扫该层 其余复用`() {
        val dataRoot = tmp.newFolder("data_m03")
        val cacheRoot = File(tmp.root, "cache_m03/layers")
        val a = importLayer(dataRoot, "甲班")
        importLayer(dataRoot, "乙班")
        val fake = FakeBackend(LayerCacheState.MISSING)
        val factory: (File) -> LayerCacheBackend = { fake }
        LayerCacheManager(dataRoot, cacheRoot, ShpLayerStore(dataRoot), factory, { fixedNow }).load()
        assertEquals(2, fake.upserted.size)

        assertTrue(ShpLayerStore(dataRoot).renameDisplayName(a.shpFile.absolutePath, "甲班改名"))
        val second = LayerCacheManager(dataRoot, cacheRoot, ShpLayerStore(dataRoot), factory, { fixedNow }).load()
        assertEquals("只应重扫被改的那一层", listOf("甲班"), fake.upserted.drop(2))
        assertEquals("甲班改名", second.layers.first { it.dirName == "甲班" }.displayName)
        assertEquals("乙班", second.layers.first { it.dirName == "乙班" }.displayName)
    }

    @Test
    fun `M-04 外部删层目录 删缓存行且不进结果`() {
        val dataRoot = tmp.newFolder("data_m04")
        val cacheRoot = File(tmp.root, "cache_m04/layers")
        importLayer(dataRoot, "甲班")
        importLayer(dataRoot, "乙班")
        val fake = FakeBackend(LayerCacheState.MISSING)
        val factory: (File) -> LayerCacheBackend = { fake }
        LayerCacheManager(dataRoot, cacheRoot, ShpLayerStore(dataRoot), factory, { fixedNow }).load()

        assertTrue(File(dataRoot, "乙班").deleteRecursively())
        val second = LayerCacheManager(dataRoot, cacheRoot, ShpLayerStore(dataRoot), factory, { fixedNow }).load()
        assertTrue(fake.deleted.contains("乙班"))
        assertFalse(fake.layerRows.containsKey("乙班"))
        assertEquals(listOf("甲班"), second.layers.map { it.dirName })
    }

    @Test
    fun `M-05 后端异常回退纯文件扫描 结果与扫描一致`() {
        val dataRoot = tmp.newFolder("data_m05")
        val cacheRoot = File(tmp.root, "cache_m05/layers")
        importLayer(dataRoot, "甲班")
        importLayer(dataRoot, "乙班")

        val fake1 = FakeBackend(LayerCacheState.OK).apply { openError = IllegalStateException("boom") }
        val logs1 = ArrayList<String>()
        val r1 = LayerCacheManager(dataRoot, cacheRoot, ShpLayerStore(dataRoot), { fake1 }, { fixedNow }) { logs1.add(it) }.load()
        assertFalse(r1.cacheEnabled)
        assertEquals("RUNTIME_ERROR", r1.fallbackReason)
        assertFalse(r1.stats.enabled)
        assertEquals(listOf("乙班", "甲班"), r1.layers.map { it.dirName })
        assertTrue(logs1.any { it.contains("回退") })

        val fake2 = FakeBackend(LayerCacheState.OK).apply { openError = IOException("disk") }
        val r2 = LayerCacheManager(dataRoot, cacheRoot, ShpLayerStore(dataRoot), { fake2 }, { fixedNow }) {}.load()
        assertFalse(r2.cacheEnabled)
        assertEquals("IO_ERROR", r2.fallbackReason)
        assertEquals(listOf("乙班", "甲班"), r2.layers.map { it.dirName })
        // 回退结果与纯扫描同形
        val scanned = ShpLayerStore(dataRoot).scan().map { it.dirName to it.sidecar.name }
        assertEquals(scanned, r2.layers.map { it.dirName to it.displayName })
    }

    @Test
    fun `M-06 坏库自动删缓存重试 不动 data 文件`() {
        val dataRoot = tmp.newFolder("data_m06")
        val cacheRoot = tmp.newFolder("cache_m06")
        importLayer(dataRoot, "甲班")
        importLayer(dataRoot, "乙班")
        val dbFile = File(cacheRoot, "layers.db").apply { writeText("not a sqlite database") }
        val before = snapshot(dataRoot)

        val corrupt = FakeBackend(LayerCacheState.CORRUPT)
        val fresh = FakeBackend(LayerCacheState.MISSING)
        var calls = 0
        val logs = ArrayList<String>()
        val factory: (File) -> LayerCacheBackend = { if (calls++ == 0) corrupt else fresh }
        val result = LayerCacheManager(dataRoot, cacheRoot, ShpLayerStore(dataRoot), factory, { fixedNow }) { logs.add(it) }.load()

        assertTrue(result.cacheEnabled)
        assertFalse("坏库文件应被删除", dbFile.exists())
        assertEquals(2, calls)
        assertEquals(2, fresh.upserted.size)
        assertEquals(listOf("乙班", "甲班"), result.layers.map { it.dirName })
        assertTrue(logs.any { it.contains("CORRUPT") && it.contains("DELETE_REBUILD") })
        assertEquals(before, snapshot(dataRoot))
    }

    @Test
    fun `M-07 data 目录不存在返回 NO_DATA 不建库`() {
        val dataRoot = File(tmp.root, "missing/data")
        val cacheRoot = File(tmp.root, "cache_m07/layers")
        var created = 0
        val result = LayerCacheManager(
            dataRoot, cacheRoot, ShpLayerStore(dataRoot),
            { created++; FakeBackend(LayerCacheState.MISSING) },
            { fixedNow },
        ) {}.load()
        assertFalse(result.cacheEnabled)
        assertEquals("NO_DATA", result.fallbackReason)
        assertTrue(result.layers.isEmpty())
        assertEquals(0, created)
        assertFalse(cacheRoot.exists())
    }

    @Test
    fun `M-08 失效某层只删该层缓存行`() {
        val dataRoot = tmp.newFolder("data_m08")
        val cacheRoot = tmp.newFolder("cache_m08")
        importLayer(dataRoot, "甲班")
        importLayer(dataRoot, "乙班")
        val fake = FakeBackend(LayerCacheState.MISSING)
        val factory: (File) -> LayerCacheBackend = { fake }
        val mgr = LayerCacheManager(dataRoot, cacheRoot, ShpLayerStore(dataRoot), factory, { fixedNow })
        mgr.load()
        // invalidateLayer 仅在库文件存在时执行（真实场景由 load 建库）
        File(cacheRoot, LayerCacheSchema.DB_NAME).writeText("dummy")
        mgr.invalidateLayer("甲班")
        assertFalse(fake.layerRows.containsKey("甲班"))
        assertTrue(fake.layerRows.containsKey("乙班"))
        mgr.invalidateLayer(null)
        assertTrue(fake.layerRows.isEmpty())
    }
}
