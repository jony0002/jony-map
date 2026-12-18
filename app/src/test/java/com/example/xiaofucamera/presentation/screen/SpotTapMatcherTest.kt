package com.example.xiaofucamera.presentation.screen

import com.example.xiaofucamera.domain.model.VectorSpotLayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 修 1 点选诊断语义（v0.2.1）：hitTestSpot 区分「可选命中」与
 * 「几何命中但 spotId 空（geoHitNoId）」——设计闸门三连坑之一
 * （未设字段/空字段时点选静默丢弃）的自动化回归。
 */
class SpotTapMatcherTest {

    /** 2×2 网格面库（同 SpotGeometryStoreHitTestTest 合成方式）。 */
    private fun buildGridStore(): com.example.xiaofucamera.data.spot.SpotGeometryStore {
        val n = 4
        val rings = ArrayList<FloatArray?>(n)
        val mbrs = ArrayList<FloatArray?>(n)
        val centroids = DoubleArray(n * 2)
        for (i in 0 until n) {
            val x0 = (i % 2) * 0.001f
            val y0 = (i / 2) * 0.001f
            rings.add(
                floatArrayOf(
                    x0, y0, x0 + 0.001f, y0, x0 + 0.001f, y0 + 0.001f, x0, y0 + 0.001f
                )
            )
            mbrs.add(floatArrayOf(x0, y0, x0 + 0.001f, y0 + 0.001f))
            centroids[i * 2] = (x0 + 0.0005).toDouble()
            centroids[i * 2 + 1] = (y0 + 0.0005).toDouble()
        }
        return com.example.xiaofucamera.data.spot.SpotGeometryStore(
            featureCount = n,
            rings = rings,
            mbrs = mbrs,
            centroids = centroids,
            recordOffsets = IntArray(n) { 100 + it * 8 },
            recordContentLens = IntArray(n) { 100 },
            shpPath = null,
            prjWkt = null,
        )
    }

    private fun layer(
        name: String,
        idField: String,
        spotIds: Array<String?>,
    ) = VectorSpotLayer(
        layerName = name,
        sourceName = "$name.shp",
        idField = idField,
        spotIds = spotIds,
        rawSpotIds = spotIds,
        store = buildGridStore(),
    )

    @Test
    fun `可选命中返回 selected`() = runBlocking(Dispatchers.IO) {
        val layer = layer("t10", "TBBH", arrayOf("A1", "A2", null, "A4"))
        val hit = hitTestSpot(listOf(layer), emptyMap(), 0.0005, 0.0005)
        assertEquals("t10", hit.selected?.first?.layerName)
        assertEquals(0, hit.selected?.second)
        assertNull(hit.geoHitNoId)
    }

    @Test
    fun `未设字段层几何命中记入 geoHitNoId 且 selected 为空`() = runBlocking(Dispatchers.IO) {
        // 未设字段 = idField 空串（ShapefileImporter.build 的 idField ?: ""）+ spotIds 全 null
        val layer = layer("t10", "", arrayOfNulls(4))
        val hit = hitTestSpot(listOf(layer), emptyMap(), 0.0005, 0.0005)
        assertNull(hit.selected)
        assertEquals("t10", hit.geoHitNoId?.first?.layerName)
        assertEquals(0, hit.geoHitNoId?.second)
    }

    @Test
    fun `空字段层命中后继续找下层可选命中优先`() = runBlocking(Dispatchers.IO) {
        // 层1：字段全空值（修 3 的 N=0 场景）；层2：同几何可选——selected 应落层2
        val emptyField = layer("t10", "TBBH", arrayOfNulls(4))
        val selectable = layer("t1500", "TBBH", arrayOf("B1", "B2", "B3", "B4"))
        val hit = hitTestSpot(listOf(emptyField, selectable), emptyMap(), 0.0005, 0.0005)
        assertEquals("t1500", hit.selected?.first?.layerName)
        assertEquals("t10", hit.geoHitNoId?.first?.layerName)
    }

    @Test
    fun `R5 selectable 关闭的层整层跳过`() = runBlocking(Dispatchers.IO) {
        val layer = layer("t10", "TBBH", arrayOfNulls(4))
        val prefs = mapOf(
            "t10" to com.example.xiaofucamera.data.spot.VectorLayerPrefs.Flags(
                visible = true, selectable = false
            )
        )
        val hit = hitTestSpot(listOf(layer), prefs, 0.0005, 0.0005)
        assertNull(hit.selected)
        assertNull(hit.geoHitNoId)
    }

    // ---- Bug B（v0.2.1 复验发现）：visible 关闭的层不参与点选 ----

    @Test
    fun `BugB visible 关闭的层整层跳过`() = runBlocking(Dispatchers.IO) {
        val layer = layer("t10", "TBBH", arrayOf("A1", "A2", "A3", "A4"))
        val prefs = mapOf(
            "t10" to com.example.xiaofucamera.data.spot.VectorLayerPrefs.Flags(
                visible = false, selectable = true
            )
        )
        val hit = hitTestSpot(listOf(layer), prefs, 0.0005, 0.0005)
        assertNull(hit.selected)
        assertNull(hit.geoHitNoId)
    }

    @Test
    fun `BugB visible 关闭层之后可见可选层正常命中`() = runBlocking(Dispatchers.IO) {
        // 隐藏层不拦截循环：跳过后下层照常参与点选
        val hidden = layer("t10", "TBBH", arrayOf("A1", "A2", "A3", "A4"))
        val shown = layer("t1500", "TBBH", arrayOf("B1", "B2", "B3", "B4"))
        val prefs = mapOf(
            "t10" to com.example.xiaofucamera.data.spot.VectorLayerPrefs.Flags(
                visible = false, selectable = true
            )
        )
        val hit = hitTestSpot(listOf(hidden, shown), prefs, 0.0005, 0.0005)
        assertEquals("t1500", hit.selected?.first?.layerName)
    }

    // ---- v0.2.1 第 6 件：空白处取消选择（三态转移全覆盖） ----

    @Test
    fun `决策 全miss 清除选择`() {
        val action = decideTapAction(TapHitResult(selected = null, geoHitNoId = null))
        assertEquals(TapAction.ClearSelection, action)
    }

    @Test
    fun `决策 geoHitNoId 保持原选中 不触发取消`() {
        val layer = layer("t10", "", arrayOfNulls(4))
        val action = decideTapAction(
            TapHitResult(selected = null, geoHitNoId = layer to 2)
        )
        assertEquals(TapAction.KeepSelection, action)
    }

    @Test
    fun `决策 命中新目标 切换选中`() {
        val layer = layer("t10", "TBBH", arrayOf("A1", "A2", null, "A4"))
        val action = decideTapAction(
            TapHitResult(selected = layer to 3, geoHitNoId = null)
        )
        val sel = action as TapAction.Select
        assertEquals("t10", sel.layer.layerName)
        assertEquals(3, sel.featureIndex)
    }
}
