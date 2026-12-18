package com.example.xiaofucamera.data.photomark

import com.example.xiaofucamera.domain.model.PhotoMarkGroup
import com.example.xiaofucamera.domain.model.PhotoMarkGroupType
import com.example.xiaofucamera.domain.model.PhotoMarkItem
import com.example.xiaofucamera.domain.model.PhotoMarkSpotGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 照片标记层「每层两开关」规则（v0.2.2 子项②③，r28 修订）：
 * - 加载照片关 → 该层不显示在面板树、地图无箭头，但**分组内容不被清空**
 *   （清空会让「加载图层」下拉丢掉该层，r28 回归锁 [unloadedSpotGroup_keepsContent]）；
 * - 地图显示关 → 已加载也不进地图；
 * - 直接拍照/未定位组常驻，不受任何开关影响；
 * - 默认规则只在命中热点层时返回全开。
 */
class PhotoMarkLayerRulesTest {

    private fun item(path: String, lat: Double? = 31.0, lon: Double? = 121.0) =
        PhotoMarkItem(
            path = path,
            name = path.substringAfterLast('/'),
            latitude = lat,
            longitude = lon,
            azimuth = null,
            capturedAt = 0L,
        )

    private fun spotGroup(name: String, vararg paths: String) = PhotoMarkGroup(
        name = name,
        type = PhotoMarkGroupType.SPOT,
        spotGroups = listOf(PhotoMarkSpotGroup("1785", paths.map { item(it) })),
    )

    private fun directGroup(vararg paths: String) = PhotoMarkGroup(
        name = "直接拍照",
        type = PhotoMarkGroupType.DIRECT,
        directItems = paths.map { item(it) },
    )

    // ---- 加载照片开关 ----

    /**
     * r28 回归锁：开关**不得**收敛分组内容。
     *
     * 一旦把未加载层清空，该层照片数变 0，「加载图层」下拉（只列有照片的层）
     * 就会把它过滤掉——r27 真机现象「下拉只剩直接拍照一个」即由此而来。
     */
    @Test
    fun unloadedSpotGroup_keepsContent() {
        val g = spotGroup("t1500", "t1500/1785/a.jpg")
        val flags = PhotoMarkLayerKeys.Flags(loadPhotos = false)
        assertFalse(PhotoMarkLayerRules.isLoaded(g, flags))
        assertEquals(1, g.totalCount) // 内容原样
        // 但地图不画它 —— 开关的作用只在这里
        assertEquals(0, PhotoMarkLayerRules.mapItems(listOf(g), mapOf("t1500" to flags)).size)
    }

    // ---- 地图显示开关 ----

    @Test
    fun mapItems_spotGroupNeedsBothSwitches() {
        val groups = listOf(spotGroup("t1500", "t1500/1785/a.jpg"))
        assertEquals(
            0,
            PhotoMarkLayerRules.mapItems(
                groups,
                mapOf("t1500" to PhotoMarkLayerKeys.Flags(loadPhotos = true, mapVisible = false))
            ).size
        )
        assertEquals(
            1,
            PhotoMarkLayerRules.mapItems(
                groups,
                mapOf("t1500" to PhotoMarkLayerKeys.Flags(loadPhotos = true, mapVisible = true))
            ).size
        )
        assertEquals(0, PhotoMarkLayerRules.mapItems(groups, emptyMap()).size) // 未登记 = 关
    }

    @Test
    fun mapItems_directGroupAlwaysShown() {
        val groups = listOf(directGroup("直接拍照/a.jpg"))
        assertEquals(1, PhotoMarkLayerRules.mapItems(groups, emptyMap()).size)
    }

    @Test
    fun mapItems_keepsGroupOrderAndFlattens() {
        val groups = listOf(
            spotGroup("a", "a/1/x.jpg", "a/1/y.jpg"),
            directGroup("直接拍照/z.jpg"),
        )
        val items = PhotoMarkLayerRules.mapItems(
            groups,
            mapOf("a" to PhotoMarkLayerKeys.Flags(loadPhotos = true, mapVisible = true))
        )
        assertEquals(listOf("x.jpg", "y.jpg", "z.jpg"), items.map { it.name })
    }

    @Test
    fun isLoaded_unregisteredLayerIsOff() {
        val g = spotGroup("t1500", "t1500/1785/a.jpg")
        assertFalse(PhotoMarkLayerRules.isLoaded(g, null))
        assertFalse(PhotoMarkLayerRules.isMapVisible(g, null))
    }
}
