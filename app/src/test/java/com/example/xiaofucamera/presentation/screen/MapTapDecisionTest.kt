package com.example.xiaofucamera.presentation.screen

import com.example.xiaofucamera.core.LayerPanelRules
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.SelectedSpot
import com.example.xiaofucamera.domain.model.SpotHitCandidate
import com.example.xiaofucamera.domain.model.VectorSpotLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地图页点选决策（v0.2.4 现场阻塞修复的回归）。
 *
 * 现场症状：大地图点 KML 图斑**毫无反应**，抓 `logcat -s XC_SpotTap` 也是空。
 * 根因不是手势被拦（相机页同一套 SpotTapOverlay 能用），而是 `onMapTap` 只查
 * `vectorLayers`（SHP 直读层），用户的贴面导出 KMZ 只在 `layers` 里 →
 * 命中恒空 → 走 `ClearSelection` → 既不出 Toast 也不出高亮。
 *
 * 这组用例锁三件事：
 * 1. KML 命中不能再被当成"点了空白处"；
 * 2. SHP 命中优先级不能被 KML 抢走（既有行为不变）；
 * 3. 多命中必须弹列表，不替用户猜。
 */
class MapTapDecisionTest {

    // ---- 构造 ----

    private fun shpLayer(name: String, spotIds: Array<String?>): VectorSpotLayer {
        val n = spotIds.size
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
        return VectorSpotLayer(
            layerName = name,
            sourceName = "$name.shp",
            idField = "TBBH",
            spotIds = spotIds,
            rawSpotIds = spotIds,
            store = com.example.xiaofucamera.data.spot.SpotGeometryStore(
                featureCount = n,
                rings = rings,
                mbrs = mbrs,
                centroids = centroids,
                recordOffsets = IntArray(n) { 100 + it * 8 },
                recordContentLens = IntArray(n) { 100 },
                shpPath = null,
                prjWkt = null,
            ),
        )
    }

    private fun kml(
        vararg features: MapFeature,
        name: String = "ar",
    ) = MapLayer(name = name, type = LayerType.KMZ, features = features.toList())

    /** 以 (lat, lon) 为中心、边长 2*d 的方形环（首尾闭合，与真实 KML 导出一致）。 */
    private fun square(
        name: String,
        lat: Double,
        lon: Double,
        d: Double = 0.0005,
    ) = MapFeature(
        name = name,
        type = FeatureType.POLYGON,
        coordinates = listOf(
            GeoCoordinate(lat - d, lon - d),
            GeoCoordinate(lat - d, lon + d),
            GeoCoordinate(lat + d, lon + d),
            GeoCoordinate(lat + d, lon - d),
            GeoCoordinate(lat - d, lon - d),
        ),
    )

    private fun candidate(name: String, idx: Int? = null) = SpotHitCandidate(
        layerName = "ar",
        spotId = "sp-$name",
        rawSpotId = name,
        featureIndex = idx,
        label = name,
    )

    // ---- decideMapTap ----

    @Test
    fun `SHP 命中优先于 KML（既有行为不变）`() {
        val layer = shpLayer("林班", arrayOf("A1", "A2", "A3", "A4"))
        val decision = decideMapTap(
            hit = TapHitResult(selected = layer to 1, geoHitNoId = null),
            kmlCandidates = listOf(candidate("大班-1")),
        )
        val sel = decision as MapTapDecision.SelectVector
        assertEquals("林班", sel.layer.layerName)
        assertEquals(1, sel.index)
    }

    @Test
    fun `SHP 未命中 KML 单命中直选`() {
        val decision = decideMapTap(
            hit = TapHitResult(selected = null, geoHitNoId = null),
            kmlCandidates = listOf(candidate("大班-1", 5)),
        )
        val sel = decision as MapTapDecision.SelectKml
        assertEquals("大班-1", sel.candidate.label)
        assertEquals(5, sel.candidate.featureIndex)
    }

    @Test
    fun `SHP 未命中 KML 多命中必须弹列表`() {
        val decision = decideMapTap(
            hit = TapHitResult(selected = null, geoHitNoId = null),
            kmlCandidates = listOf(candidate("大班-1"), candidate("小班-7")),
        )
        val ask = decision as MapTapDecision.AskKml
        assertEquals(2, ask.candidates.size)
    }

    @Test
    fun `SHP 几何命中无 ID 时 KML 有命中则选 KML（可选的优先）`() {
        val layer = shpLayer("空字段层", arrayOfNulls<String>(4))
        val decision = decideMapTap(
            hit = TapHitResult(selected = null, geoHitNoId = layer to 2),
            kmlCandidates = listOf(candidate("大班-1")),
        )
        assertTrue(decision is MapTapDecision.SelectKml)
    }

    @Test
    fun `仅 geoHitNoId 保持原选中`() {
        val layer = shpLayer("空字段层", arrayOfNulls<String>(4))
        val decision = decideMapTap(
            hit = TapHitResult(selected = null, geoHitNoId = layer to 2),
            kmlCandidates = emptyList(),
        )
        assertEquals(MapTapDecision.KeepSelection, decision)
    }

    @Test
    fun `全无命中清空选中（既有语义）`() {
        val decision = decideMapTap(
            hit = TapHitResult(selected = null, geoHitNoId = null),
            kmlCandidates = emptyList(),
        )
        assertEquals(MapTapDecision.ClearSelection, decision)
    }

    // ---- r51：点/线多命中取最近 ----

    @Test
    fun `全是点或线时取最近者不弹列表`() {
        // hit() 已按距离升序：第一条就是最近的
        val near = candidate("近").copy(type = FeatureType.POINT)
        val far = candidate("远").copy(type = FeatureType.POINT)
        val decision = decideMapTap(
            hit = TapHitResult(selected = null, geoHitNoId = null),
            kmlCandidates = listOf(near, far),
        )
        assertTrue("多命中且都是点要素 → 直接选最近的", decision is MapTapDecision.SelectKml)
        assertEquals(near, (decision as MapTapDecision.SelectKml).candidate)
    }

    @Test
    fun `含面要素时仍弹列表`() {
        // 面叠置必须由人判断（既有口径不能因为 r51 改掉）
        val poly = candidate("面")
        val line = candidate("线").copy(type = FeatureType.LINE)
        val decision = decideMapTap(
            hit = TapHitResult(selected = null, geoHitNoId = null),
            kmlCandidates = listOf(poly, line),
        )
        assertTrue(decision is MapTapDecision.AskKml)
        assertEquals(2, (decision as MapTapDecision.AskKml).candidates.size)
    }

    // ---- 现场回归：这一条是修复本体 ----

    @Test
    fun `现场回归 KML 命中不再被当成点击空白处清空选中`() {
        // 修复前的完整链路：SHP 层存在但点击位置不在它里面 → selected=null,
        // geoHitNoId=null → decideTapAction 判 ClearSelection → 静默清空。
        // 修复后必须走 SelectKml，用户才能看到品红高亮。
        val shp = shpLayer("林班", arrayOf("A1", "A2", "A3", "A4"))
        val hit = TapHitResult(selected = null, geoHitNoId = null)
        // 老决策（只有 SHP 视角）——保留它证明"漏在哪"
        assertEquals(TapAction.ClearSelection, decideTapAction(hit))
        // 新决策带上 KML 候选
        val decision = decideMapTap(hit, listOf(candidate("大班-1")))
        assertTrue(
            "KML 命中必须变成选中，不能继续走 ClearSelection",
            decision is MapTapDecision.SelectKml,
        )
    }

    // ---- 12-05 批复：再次点击已选要素 = 取消（优先级最高） ----

    @Test
    fun `取消 再次点中已选的 KML 图斑 → Deselect`() {
        val sel = SelectedSpot(packName = "ar", spotId = "sp-大班-1", featureIndex = 5)
        val decision = decideMapTap(
            hit = TapHitResult(selected = null, geoHitNoId = null),
            kmlCandidates = listOf(candidate("大班-1", 5)),
            selection = sel,
        )
        val deselect = decision as MapTapDecision.Deselect
        assertEquals("ar", deselect.layerName)
        assertEquals("sp-大班-1", deselect.spotId)
    }

    @Test
    fun `取消 再次点中已选的 SHP 图斑 → Deselect`() {
        val layer = shpLayer("林班", arrayOf("A1", "A2", "A3", "A4"))
        val decision = decideMapTap(
            hit = TapHitResult(selected = layer to 1, geoHitNoId = null),
            kmlCandidates = emptyList(),
            selection = SelectedSpot(packName = "林班", spotId = "A2", featureIndex = 1),
        )
        val deselect = decision as MapTapDecision.Deselect
        assertEquals("林班", deselect.layerName)
        assertEquals("A2", deselect.spotId)
    }

    @Test
    fun `切换 点中同一层的另一个图斑 → 换成它`() {
        val layer = shpLayer("林班", arrayOf("A1", "A2", "A3", "A4"))
        val decision = decideMapTap(
            hit = TapHitResult(selected = layer to 2, geoHitNoId = null),
            kmlCandidates = emptyList(),
            selection = SelectedSpot(packName = "林班", spotId = "A2", featureIndex = 1),
        )
        val sel = decision as MapTapDecision.SelectVector
        assertEquals(2, sel.index)
    }

    @Test
    fun `切换 点中另一层的图斑 → 换成它（同下标也不算已选）`() {
        val other = shpLayer("小班", arrayOf("B1", "B2", "B3", "B4"))
        val decision = decideMapTap(
            hit = TapHitResult(selected = other to 1, geoHitNoId = null),
            kmlCandidates = emptyList(),
            selection = SelectedSpot(packName = "林班", spotId = "A2", featureIndex = 1),
        )
        assertTrue(decision is MapTapDecision.SelectVector)
    }

    @Test
    fun `空白 已选中时点空白 → 仍走 ClearSelection（既有语义保留）`() {
        val decision = decideMapTap(
            hit = TapHitResult(selected = null, geoHitNoId = null),
            kmlCandidates = emptyList(),
            selection = SelectedSpot(packName = "ar", spotId = "sp-大班-1", featureIndex = 5),
        )
        assertEquals(MapTapDecision.ClearSelection, decision)
    }

    @Test
    fun `回归 未选中时点中图斑 → 选中（不能因为新增取消语义而变成取消）`() {
        val decision = decideMapTap(
            hit = TapHitResult(selected = null, geoHitNoId = null),
            kmlCandidates = listOf(candidate("大班-1", 5)),
            selection = null,
        )
        assertTrue(decision is MapTapDecision.SelectKml)
        assertEquals(5, (decision as MapTapDecision.SelectKml).candidate.featureIndex)
    }

    // ---- resolveMapLayerSpotInfo（底部状态栏口径） ----

    @Test
    fun `面要素给出面积、周长与首顶点锚点`() {
        val layer = kml(square("大班-1", 29.6050, 114.4850), name = "ar")
        val info = resolveMapLayerSpotInfo(
            layers = listOf(layer),
            selection = SelectedSpot(packName = "ar", spotId = "0", featureIndex = 0),
        )
        assertNotNull(info)
        assertEquals(LayerPanelRules.ShapeKind.POLYGON, info!!.kind)
        // 锚点 = 环首顶点（不取质心：凹多边形质心可能落在外）
        assertEquals(29.6050 - 0.0005, info.anchor!!.first, 1e-9)
        assertEquals(114.4850 - 0.0005, info.anchor!!.second, 1e-9)
        // 约 0.001° × 0.001° ≈ 111m × 96.8m ≈ 16 亩量级（只要非 0 且量级对）
        val areaMu = info.metrics!!.first
        assertTrue("面积亩应在 10~25 之间，实际 $areaMu", areaMu in 10.0..25.0)
        assertTrue(info.metrics!!.second > 400.0) // 周长 ≈ 2*(111+96.8)=416m
    }

    @Test
    fun `点要素只有坐标没有面积`() {
        val point = MapFeature(
            name = "点-1",
            type = FeatureType.POINT,
            coordinates = listOf(GeoCoordinate(29.6050, 114.4850)),
        )
        val info = resolveMapLayerSpotInfo(
            layers = listOf(kml(point)),
            selection = SelectedSpot(packName = "ar", spotId = "0", featureIndex = 0),
        )
        assertNotNull(info)
        assertEquals(LayerPanelRules.ShapeKind.POINT, info!!.kind)
        assertNotNull(info.anchor)
        assertNull(info.metrics)
    }

    @Test
    fun `未选中或不是本层返回 null`() {
        val layer = kml(square("大班-1", 29.6050, 114.4850))
        assertNull(
            resolveMapLayerSpotInfo(
                layers = listOf(layer),
                selection = SelectedSpot(packName = "别的层", spotId = "0", featureIndex = 0),
            )
        )
        // 下标越界且名字对不上 → 也返回 null（不能瞎指一个要素）
        assertNull(
            resolveMapLayerSpotInfo(
                layers = listOf(layer),
                selection = SelectedSpot(packName = "ar", spotId = "不存在", featureIndex = 99),
            )
        )
    }

    @Test
    fun `同名要素按下标取信息（不被第一个同名字要素抢走）`() {
        // ArcGIS 导出的 KMZ 6 个面全叫 "0"：点第 3 个不能按名字回查到第 1 个
        val layer = kml(
            square("0", 29.6050, 114.4850),
            square("0", 29.6070, 114.4870),
            square("0", 29.6090, 114.4890),
        )
        val info = resolveMapLayerSpotInfo(
            layers = listOf(layer),
            selection = SelectedSpot(packName = "ar", spotId = "0", featureIndex = 2),
        )
        assertNotNull(info)
        assertEquals(29.6090 - 0.0005, info!!.anchor!!.first, 1e-9)
        assertEquals(114.4890 - 0.0005, info.anchor!!.second, 1e-9)
    }
}
