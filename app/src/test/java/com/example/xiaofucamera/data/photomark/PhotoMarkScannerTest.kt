package com.example.xiaofucamera.data.photomark

import com.example.xiaofucamera.domain.model.PhotoMarkGroupType
import com.example.xiaofucamera.domain.model.PhotoMarkItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * 照片标记扫描与分组单测（v0.2.1 第 12 件 + 打磨批次第 2 件两级分组批复锁死项）：
 * 两级契约 {一级=图层基名}/{二级=图斑ID} → 图层组.图斑组；
 * **跨图层同图斑 ID 隔离（打磨批复 2-3）**；浅层 → 直接拍照组（隔离）；
 * 无 GPS → 未定位组（禁静默丢弃）；组内时间倒序、组间图层→直接→未定位。
 */
class PhotoMarkScannerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    /** 归档根（每个测试只建一次，root()/photoFile() 共用）。 */
    private val rootDir: File by lazy { tmp.newFolder("JonyMap") }

    private fun root(): File = rootDir

    /** 在归档根下建相对路径（含父目录链），返回图片文件。 */
    private fun photoFile(relPath: String): File {
        val f = File(rootDir, relPath)
        f.parentFile.mkdirs()
        f.writeText("x")
        return f
    }

    private fun item(path: File, lat: Double?, lon: Double?, at: Long = 0L) =
        PhotoMarkItem(
            path = path.absolutePath,
            name = path.name,
            latitude = lat,
            longitude = lon,
            azimuth = null,
            capturedAt = at,
        )

    /** 1) 两级契约 {root}/{图层基名}/{图斑ID}/xxx.jpg → 图层组下的图斑组。 */
    @Test
    fun twoLevelContract_layerGroupWithSpotGroup() {
        val r = root()
        val f = photoFile("t1500/916/a.jpg")
        val groups = PhotoMarkScanner.buildGroups(
            listOf(f to item(f, 40.2, 116.4)), r
        )
        assertEquals(3, groups.size) // 图层组 + 直接拍照 + 未定位
        val layer = groups[0]
        assertEquals(PhotoMarkGroupType.SPOT, layer.type)
        assertEquals("t1500", layer.name)
        assertEquals(1, layer.spotGroups.size)
        assertEquals("916", layer.spotGroups[0].spotId)
        assertEquals(1, layer.spotGroups[0].items.size)
        assertEquals(1, layer.totalCount)
    }

    /** 2) 打磨批复 2-3：跨图层同图斑 ID 隔离——t10/916 与 t1500/916 不合并。 */
    @Test
    fun sameSpotIdAcrossLayers_staysIsolated() {
        val r = root()
        val f1 = photoFile("t10/916/a.jpg")
        val f2 = photoFile("t1500/916/b.jpg")
        val groups = PhotoMarkScanner.buildGroups(
            listOf(f1 to item(f1, 29.6, 114.4), f2 to item(f2, 29.6, 114.4)), r
        )
        val spotLayers = groups.filter { it.type == PhotoMarkGroupType.SPOT }
        assertEquals(2, spotLayers.size)
        // 每个图层组各自持有自己的 916 图斑组，互不混
        assertEquals(listOf("t10", "t1500"), spotLayers.map { it.name })
        assertTrue(spotLayers.all { it.spotGroups.size == 1 && it.spotGroups[0].spotId == "916" })
        assertTrue(spotLayers.all { it.spotGroups[0].items.size == 1 })
    }

    /** 3) 打磨批复 2-3：直接拍照隔离——根目录与一级目录照片不进任何图层组。 */
    @Test
    fun directPhotos_isolatedFromLayerGroups() {
        val r = root()
        val fRoot = photoFile("b.jpg")
        val fL1 = photoFile("20260101/c.jpg")
        val fSpot = photoFile("t10/916/d.jpg")
        val groups = PhotoMarkScanner.buildGroups(
            listOf(
                fRoot to item(fRoot, 29.6, 114.4),
                fL1 to item(fL1, 29.6, 114.4),
                fSpot to item(fSpot, 29.6, 114.4),
            ),
            r
        )
        val direct = groups.first { it.type == PhotoMarkGroupType.DIRECT }
        assertEquals(2, direct.directItems.size)
        assertTrue(direct.spotGroups.isEmpty())
        val layer = groups.first { it.type == PhotoMarkGroupType.SPOT }
        assertEquals("t10", layer.name)
        assertEquals(1, layer.totalCount)
    }

    /** 4) 无 EXIF GPS → 显式「未定位」分组（禁止静默丢弃，优先于目录契约）。 */
    @Test
    fun missingGps_goesToUnlocatedGroup() {
        val r = root()
        val f = photoFile("t10/916/d.jpg")
        val groups = PhotoMarkScanner.buildGroups(listOf(f to item(f, null, null)), r)
        val unlocated = groups.last()
        assertEquals(PhotoMarkGroupType.UNLOCATED, unlocated.type)
        assertEquals(PhotoMarkScanner.GROUP_UNLOCATED, unlocated.name)
        assertEquals(1, unlocated.directItems.size)
        // 有 GPS 的同路径照片不会进未定位
        val f2 = photoFile("e.jpg")
        val groups2 = PhotoMarkScanner.buildGroups(listOf(f2 to item(f2, 29.6, 114.4)), r)
        assertTrue(groups2.last().directItems.isEmpty())
    }

    /** 5) 组内按拍摄时间倒序；图层组按名排序在前、图斑组按名排序。 */
    @Test
    fun ordering_layersByName_spotsByName_timeDesc() {
        val r = root()
        val f1 = photoFile("packB/916/x1.jpg")
        val f2 = photoFile("packB/916/x2.jpg")
        val f3 = photoFile("packA/915/x3.jpg")
        val f4 = photoFile("packA/917/x4.jpg")
        val groups = PhotoMarkScanner.buildGroups(
            listOf(
                f1 to item(f1, 29.6, 114.4, at = 1000L),
                f2 to item(f2, 29.6, 114.4, at = 2000L),
                f3 to item(f3, 29.6, 114.4, at = 3000L),
                f4 to item(f4, 29.6, 114.4, at = 4000L),
            ),
            r
        )
        assertEquals(listOf("packA", "packB"), groups.take(2).map { it.name })
        assertEquals(listOf("915", "917"), groups[0].spotGroups.map { it.spotId })
        val spot916 = groups[1].spotGroups.first { it.spotId == "916" }
        assertEquals(listOf(2000L, 1000L), spot916.items.map { it.capturedAt })
    }

    /** 7) 收尾批次第 3 件契约：「直接拍照/」一级子目录 → 直接拍照组（与归档根散落同组）。 */
    @Test
    fun directCaptureSubDir_goesToDirectGroup() {
        val r = root()
        val fDir = photoFile("直接拍照/a.jpg")
        val fRoot = photoFile("b.jpg")
        val groups = PhotoMarkScanner.buildGroups(
            listOf(
                fDir to item(fDir, 29.6, 114.4),
                fRoot to item(fRoot, 29.6, 114.4),
            ),
            r
        )
        val direct = groups.first { it.type == PhotoMarkGroupType.DIRECT }
        assertEquals(2, direct.directItems.size)
        assertTrue(groups.filter { it.type == PhotoMarkGroupType.SPOT }.isEmpty())
    }

    // ---- 质检 B 批次：浅扫/层扫/关层跳过/空壳组 已随死链删除，对应用例一并移除 ----

    /** 6) 增量合并：未变化文件不重读 EXIF，变更/新增文件重读，删除随磁盘剔除。 */
    @Test
    fun indexMerge_onlyChangedFilesNeedExif() {
        val r = root()
        val kept = tmp.newFile("kept.jpg").apply { writeText("x") }
        val changed = tmp.newFile("changed.jpg").apply { writeText("xx") }
        val fresh = tmp.newFile("fresh.jpg").apply { writeText("x") }
        val cached = mapOf(
            kept.absolutePath to PhotoMarkIndexStore.CachedEntry(
                path = kept.absolutePath,
                lastModified = kept.lastModified(),
                size = kept.length(),
                latitude = 29.6,
                longitude = 114.4,
            ),
            // changed：缓存的时间戳已过期（模拟 EXIF 重写/覆盖保存）
            changed.absolutePath to PhotoMarkIndexStore.CachedEntry(
                path = changed.absolutePath,
                lastModified = changed.lastModified() - 10_000,
                size = changed.length(),
            ),
            // 磁盘已删除的文件不应出现在结果中
            "gone.jpg" to PhotoMarkIndexStore.CachedEntry(
                path = "gone.jpg", lastModified = 1L, size = 1L
            ),
        )
        val result = PhotoMarkIndexStore.merge(listOf(kept, changed, fresh), cached)
        assertEquals(listOf(changed, fresh), result.needExifRead)
        assertEquals(1, result.carriedOver.size)
        assertEquals(kept.absolutePath, result.carriedOver.first().path)
    }

    // ---- r28：下拉只剩「直接拍照」的根因回归 ----

    /**
     * 13) **两层深照片必须被扫到**——这是 r27 下拉只剩一层的根因之一。
     *
     * 归档契约把照片放在 `{图层}/{图斑}/` 两层深；曾经的「浅扫」只列举 0/1 段，
     * 于是四个图层连一张照片都拿不到（照片数 0 → 被下拉按「只列有照片的层」过滤）。
     * 现在生产只有整盘扫这一条路径，用例锁住「四个图层目录的照片全部进结果」。
     */
    @Test
    fun deepLayerPhotos_foundByWholeRootScan() {
        val r = root()
        listOf("t1500", "t10", "test", "任务包A").forEachIndexed { index, layer ->
            photoFile("$layer/${900 + index}/a.jpg")
        }
        assertEquals("整盘扫必须找到全部 4 张", 4, PhotoMarkScanner.collectImageFiles(r).size)
    }

    /**
     * 14) 多图层文件夹分组：4 个图层目录 → 4 个图层组（+ 直接拍照 + 未定位），
     * 且各组照片数正确 —— 下拉据此列出「全部有照片的图层」。
     */
    @Test
    fun multiLayerFolders_allAppearAsGroups() {
        val r = root()
        val files = listOf("t1500" to 2, "t10" to 1, "test" to 3, "任务包A" to 1)
            .flatMap { (layer, count) ->
                (1..count).map { photoFile("$layer/916/p$it.jpg") }
            }
        val groups = PhotoMarkScanner.buildGroups(
            files.map { it to item(it, 29.6, 114.4) }, r
        )
        val layers = groups.filter { it.type == PhotoMarkGroupType.SPOT }
        assertEquals(setOf("t1500", "t10", "test", "任务包A"), layers.map { it.name }.toSet())
        assertEquals(2, layers.first { it.name == "t1500" }.totalCount)
        assertEquals(3, layers.first { it.name == "test" }.totalCount)
    }

    /**
     * 15) **无缓存语义**：新目录/新照片落盘后重扫，结果里立刻出现
     * （面板每次打开/展开都走同一条整盘扫路径，不做结果缓存）。
     */
    @Test
    fun rescan_afterNewLayerDir_appearsImmediately() {
        val r = root()
        photoFile("t1500/916/a.jpg")
        val before = PhotoMarkScanner.buildGroups(
            PhotoMarkScanner.collectImageFiles(r).map { it to item(it, 29.6, 114.4) }, r
        )
        assertEquals(
            setOf("t1500"),
            before.filter { it.type == PhotoMarkGroupType.SPOT }.map { it.name }.toSet()
        )

        // 外业现场新建图层目录 + 新拍一张（同一进程内，无任何缓存清理动作）
        val added = photoFile("新图层/917/b.jpg")
        val after = PhotoMarkScanner.buildGroups(
            PhotoMarkScanner.collectImageFiles(r).map { it to item(it, 29.7, 114.5) }, r
        )
        val names = after.filter { it.type == PhotoMarkGroupType.SPOT }.map { it.name }.toSet()
        assertEquals(setOf("t1500", "新图层"), names)
        assertTrue(
            after.first { it.name == "新图层" }.spotGroups.single().items
                .any { it.path == added.absolutePath }
        )
    }
}
