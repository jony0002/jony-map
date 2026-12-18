package com.example.xiaofucamera.core

import com.example.xiaofucamera.data.photomark.PhotoMarkLayerKeys
import com.example.xiaofucamera.domain.model.PhotoMarkGroup
import com.example.xiaofucamera.domain.model.PhotoMarkGroupType
import com.example.xiaofucamera.domain.model.PhotoMarkItem
import com.example.xiaofucamera.domain.model.PhotoMarkSpotGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.2.3 第 3 件：照片标记层「加载图层」下拉框纯逻辑测试。
 *
 * 下拉是「恢复既有能力」的入口——选中即把该层照片标记加载到地图。
 * 这里锁死三件事：**列谁**（只列有照片的图斑层）、**怎么排**（已加载优先）、
 * **文案三态**（占位 / 层名 / 已加载 N 层）。面板与 ViewModel 都直接吃这些结果。
 */
class PhotoLoadSelectorRulesTest {

    private fun item(path: String) = PhotoMarkItem(path = path, name = path.substringAfterLast('/'))

    private fun spotGroup(name: String, spotIdsWithPhotos: Map<String, Int>): PhotoMarkGroup =
        PhotoMarkGroup(
            name = name,
            type = PhotoMarkGroupType.SPOT,
            spotGroups = spotIdsWithPhotos.map { (spotId, count) ->
                PhotoMarkSpotGroup(
                    spotId = spotId,
                    items = (1..count).map { item("/dcim/$name/$spotId/$it.jpg") }
                )
            }
        )

    private fun directGroup(name: String, count: Int): PhotoMarkGroup =
        PhotoMarkGroup(
            name = name,
            type = PhotoMarkGroupType.DIRECT,
            directItems = (1..count).map { item("/dcim/$name/$it.jpg") }
        )

    private val loaded = PhotoMarkLayerKeys.Flags(loadPhotos = true, mapVisible = true)

    // ---------- 选项集合 ----------

    @Test
    fun `只列有照片的组`() {
        val groups = listOf(
            spotGroup("t1500", mapOf("14048" to 1)),
            spotGroup("空层", emptyMap()),
            directGroup(PhotoMarkSelectorDirect.NAME, 3)
        )
        val options = PhotoLoadSelectorRules.options(groups, emptyMap())
        assertEquals(listOf("t1500", PhotoMarkSelectorDirect.NAME), options.map { it.name })
        assertEquals(1, options.first().photoCount)
    }

    @Test
    fun `直接拍照与未定位也进选项`() {
        // 第 4 轮批复「列出所有有照片的图层」：这两个是常驻分组而非矢量层，
        // 但不进选项它们的照片就再也没有入口（以前默认摊开时还能看到）
        val groups = listOf(
            spotGroup("t1500", mapOf("1" to 2)),
            directGroup(PhotoMarkSelectorDirect.NAME, 5),
            PhotoMarkGroup(
                name = "未定位",
                type = PhotoMarkGroupType.UNLOCATED,
                directItems = listOf(item("/a.jpg"))
            )
        )
        val names = PhotoLoadSelectorRules.options(groups, emptyMap()).map { it.name }
        assertEquals(listOf("t1500", PhotoMarkSelectorDirect.NAME, "未定位"), names)
    }

    @Test
    fun `照片数按图斑累加`() {
        val groups = listOf(spotGroup("t1500", mapOf("1" to 2, "2" to 3)))
        assertEquals(5, PhotoLoadSelectorRules.options(groups, emptyMap()).single().photoCount)
    }

    @Test
    fun `已加载的排最前 其余保持组序`() {
        val groups = listOf(
            spotGroup("b层", mapOf("1" to 1)),
            spotGroup("a层", mapOf("1" to 1)),
            spotGroup("c层", mapOf("1" to 1))
        )
        val flags = mapOf("c层" to loaded)
        val options = PhotoLoadSelectorRules.options(groups, flags)
        // 稳定排序：已加载的提前，其余不动（扫描器给的组序原样保留）
        assertEquals(listOf("c层", "b层", "a层"), options.map { it.name })
        assertTrue(options.first().loaded)
        assertFalse(options[1].loaded)
    }

    // ---------- 下拉文案 ----------

    @Test
    fun `未加载任何层时显示占位`() {
        val groups = listOf(spotGroup("t1500", mapOf("1" to 1)))
        assertEquals(
            PhotoLoadSelectorRules.PLACEHOLDER,
            PhotoLoadSelectorRules.label(groups, emptyMap())
        )
    }

    @Test
    fun `只加载一层时显示层名`() {
        val groups = listOf(spotGroup("t1500", mapOf("1" to 1)), spotGroup("test", mapOf("2" to 1)))
        val flags = mapOf("test" to loaded)
        assertEquals("test", PhotoLoadSelectorRules.label(groups, flags))
    }

    @Test
    fun `手工叠开多层时如实显示层数`() {
        val groups = listOf(spotGroup("t1500", mapOf("1" to 1)), spotGroup("test", mapOf("2" to 1)))
        val flags = mapOf("t1500" to loaded, "test" to loaded)
        assertEquals("已加载 2 层", PhotoLoadSelectorRules.label(groups, flags))
    }

    @Test
    fun `直接拍照被选中时计入已选层`() {
        val groups = listOf(
            spotGroup("t1500", mapOf("1" to 1)),
            directGroup(PhotoMarkSelectorDirect.NAME, 2)
        )
        // 常驻组现在也能通过下拉选中，文案必须如实显示它，否则用户以为没选中
        val flags = mapOf(PhotoMarkSelectorDirect.NAME to loaded)
        assertEquals(PhotoMarkSelectorDirect.NAME, PhotoLoadSelectorRules.label(groups, flags))
    }

    // ---------- 面板显示哪些层（第 4 轮批复核心） ----------

    @Test
    fun `未选任何层时下面不列任何图层`() {
        val groups = listOf(
            spotGroup("t1500", mapOf("1" to 1)),
            directGroup(PhotoMarkSelectorDirect.NAME, 2)
        )
        assertTrue(PhotoLoadSelectorRules.visibleGroups(groups, emptyMap()).isEmpty())
    }

    @Test
    fun `只选一层时只出这一层`() {
        val groups = listOf(spotGroup("t1500", mapOf("1" to 1)), spotGroup("test", mapOf("2" to 1)))
        val flags = mapOf("test" to loaded)
        assertEquals(
            listOf("test"),
            PhotoLoadSelectorRules.visibleGroups(groups, flags).map { it.name }
        )
    }

    @Test
    fun `手工叠开多层时逐层列出`() {
        val groups = listOf(spotGroup("t1500", mapOf("1" to 1)), spotGroup("test", mapOf("2" to 1)))
        val flags = mapOf("t1500" to loaded, "test" to loaded)
        assertEquals(
            listOf("t1500", "test"),
            PhotoLoadSelectorRules.visibleGroups(groups, flags).map { it.name }
        )
    }

    @Test
    fun `选项文本带照片张数`() {
        val option = PhotoLoadSelectorRules.Option(name = "t1500", photoCount = 7, loaded = false)
        assertEquals("t1500（7 张）", PhotoLoadSelectorRules.optionText(option))
    }

    // ---------- r28：多图层必须全进下拉 ----------

    /** r28 真机现象锁死：四个图层目录 → 下拉四项全在（不只「直接拍照」）。 */
    @Test
    fun `四个图层目录都进选项`() {
        val groups = listOf(
            spotGroup("t1500", mapOf("916" to 3)),
            spotGroup("t10", mapOf("917" to 2)),
            spotGroup("test", mapOf("918" to 1)),
            spotGroup("任务包A", mapOf("919" to 4)),
            directGroup(PhotoMarkSelectorDirect.NAME, 5)
        )
        val names = PhotoLoadSelectorRules.options(groups, emptyMap()).map { it.name }
        assertEquals(
            listOf("t1500", "t10", "test", "任务包A", PhotoMarkSelectorDirect.NAME),
            names
        )
    }

    /**
     * r28 根因回归：**未加载的层也必须留在选项里**（照片数照旧）。
     *
     * 旧实现单选后把其余层 loadPhotos 写 false，同时内容被收敛成空壳，
     * 照片数变 0 → 被本方法的「只列有照片的层」过滤掉 → 下拉只剩一层，
     * 用户再也切不回去。
     */
    @Test
    fun `未加载层仍在选项里且照片数不减`() {
        val groups = listOf(
            spotGroup("t1500", mapOf("916" to 3)),
            spotGroup("t10", mapOf("917" to 2))
        )
        val flags = mapOf("t10" to loaded) // t1500 未加载
        val options = PhotoLoadSelectorRules.options(groups, flags)
        assertEquals(listOf("t10", "t1500"), options.map { it.name })
        assertEquals(3, options.first { it.name == "t1500" }.photoCount)
        assertFalse(options.first { it.name == "t1500" }.loaded)
    }

    /** 单选只影响面板树（visibleGroups），不影响可选项集合。 */
    @Test
    fun `单选一层时其余层仍是可选项`() {
        val groups = listOf(
            spotGroup("t1500", mapOf("916" to 1)),
            spotGroup("t10", mapOf("917" to 1))
        )
        val flags = mapOf("t10" to loaded)
        assertEquals(1, PhotoLoadSelectorRules.visibleGroups(groups, flags).size)
        assertEquals(2, PhotoLoadSelectorRules.options(groups, flags).size)
    }

    /** 仅用于构造直接拍照组名的常量（避免测试里写死中文多次）。 */
    private object PhotoMarkSelectorDirect {
        const val NAME = "直接拍照"
    }
}
