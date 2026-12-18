package com.example.xiaofucamera.data.spot

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * KML/KMZ 图层的「眼睛 / 勾选」两语义（v0.2.4 批复三）。
 *
 * 批复原文：「勾选（参与点选/拍照）+ 眼睛（渲染显示），两语义分开」。
 * 这两条以前在 KML 行上分别是"永远显示"和"没有勾选位"，测试锁住它们**不再互相顶替**：
 * - 眼睛关 → 不渲染，也不参与点选（看不见的点不到）；
 * - 勾选关 → 仍然渲染（看得见），但点选/拍照不参与。
 */
class MapLayerDisplayRulesSelectableTest {

    private fun layer(name: String, visible: Boolean) = MapLayer(
        name = name,
        type = LayerType.KML,
        isVisible = visible,
        features = listOf(
            MapFeature(
                name = "a",
                type = FeatureType.POLYGON,
                coordinates = listOf(GeoCoordinate(29.0, 119.0)),
            )
        ),
    )

    private val visible = layer("可见层", true)
    private val hidden = layer("隐藏层", false)

    @Test
    fun defaultFlags_bothParticipate() {
        val out = MapLayerDisplayRules.selectableMapLayers(
            listOf(visible), emptyMap()
        )
        assertEquals(1, out.size)
    }

    @Test
    fun eyeOff_excludesFromTapEvenIfChecked() {
        val flags = mapOf("隐藏层" to VectorLayerPrefs.Flags(visible = true, selectable = true))
        assertFalse(MapLayerDisplayRules.isSelectable(hidden, flags))
        assertTrue(MapLayerDisplayRules.selectableMapLayers(listOf(hidden), flags).isEmpty())
    }

    @Test
    fun checkboxOff_keepsRenderingButExcludesFromTap() {
        val flags = mapOf("可见层" to VectorLayerPrefs.Flags(visible = true, selectable = false))
        // 眼睛仍然开着 → 该渲染
        assertEquals(1, MapLayerDisplayRules.visibleMapLayers(listOf(visible)).size)
        // 但勾选关了 → 不参与点选
        assertFalse(MapLayerDisplayRules.isSelectable(visible, flags))
        assertTrue(MapLayerDisplayRules.selectableMapLayers(listOf(visible), flags).isEmpty())
    }

    @Test
    fun flagsOfOtherLayerDoNotLeak() {
        // 偏好表按图层名分组：别的层的勾选关掉不能影响本层
        val flags = mapOf("别的层" to VectorLayerPrefs.Flags(selectable = false))
        assertTrue(MapLayerDisplayRules.isSelectable(visible, flags))
    }

    @Test
    fun orderIsPreserved() {
        val a = layer("A", true)
        val b = layer("B", true)
        val c = layer("C", true)
        val flags = mapOf("B" to VectorLayerPrefs.Flags(selectable = false))
        val out = MapLayerDisplayRules.selectableMapLayers(listOf(a, b, c), flags)
        assertEquals(listOf("A", "C"), out.map { it.name })
    }
}
