package com.example.xiaofucamera.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * r29：地图顶部状态栏按几何类型分口径。
 *
 * 用户批复原文：
 * - 点：「图层名-id-经纬度值」，**不写「经度/纬度」字样**，两值之间留空格；
 * - 线：去掉面积，只显示「图层名-id-长度」；
 * - 面：不动（「亩，米」+ 更多）。
 */
class SpotInfoBarRulesTest {

    private val measure = SpotInfoBarRules.Measure(areaMu = 29.34, lengthMeters = 1013.0)

    private fun content(
        kind: LayerPanelRules.ShapeKind,
        lon: Double? = 114.512345,
        lat: Double? = 29.401234,
        measure: SpotInfoBarRules.Measure? = this.measure,
    ) = SpotInfoBarRules.content(kind, measure, lon, lat)

    // ---------- 点图层 ----------

    @Test
    fun `点图层 显示经纬度值 不带经度纬度字样`() {
        val c = content(LayerPanelRules.ShapeKind.POINT)
        assertEquals("114.512345 29.401234", c.secondary)
        assertFalse("不得出现「经度」", c.secondary.contains("经度"))
        assertFalse("不得出现「纬度」", c.secondary.contains("纬度"))
        assertFalse("不得出现亩", c.secondary.contains("亩"))
    }

    @Test
    fun `点图层 两值之间只有一个空格`() {
        val c = content(LayerPanelRules.ShapeKind.POINT)
        // 六位小数 + 单空格：两段纯数字、用 1 个空格分隔（不留逗号/竖线等分隔符）
        val parts = c.secondary.split(" ")
        assertEquals(2, parts.size)
        assertTrue(parts.all { it.toDoubleOrNull() != null })
        assertEquals(c.secondary, c.secondary.trim())
    }

    @Test
    fun `点图层 无坐标时显示未定位`() {
        val c = content(LayerPanelRules.ShapeKind.POINT, lon = null, lat = null)
        assertEquals(SpotInfoBarRules.NO_COORDINATE, c.secondary)
    }

    @Test
    fun `点图层 没有更多入口`() {
        assertFalse(content(LayerPanelRules.ShapeKind.POINT).showMore)
    }

    @Test
    fun `点图层 不出现量测中`() {
        // r30 回归锁：点几何没有面积/长度概念，量测恒为 null 也不该显示中间态
        val c = SpotInfoBarRules.content(
            LayerPanelRules.ShapeKind.POINT,
            measure = null,
            longitude = 114.512345,
            latitude = 29.401234
        )
        assertEquals("114.512345 29.401234", c.secondary)
        assertFalse(c.secondary.contains(SpotInfoBarRules.MEASURING))
    }

    // ---------- 线图层 ----------

    @Test
    fun `线图层 只显示长度 不含亩`() {
        val c = content(LayerPanelRules.ShapeKind.LINE)
        assertEquals("1013米", c.secondary)
        assertFalse("线图层去掉了面积", c.secondary.contains("亩"))
        assertFalse("线图层不显示逗号拼接的两段", c.secondary.contains("，"))
    }

    @Test
    fun `线图层 没有更多入口`() {
        assertFalse(content(LayerPanelRules.ShapeKind.LINE).showMore)
    }

    @Test
    fun `线图层 量测未就绪时显示量测中`() {
        val c = content(LayerPanelRules.ShapeKind.LINE, measure = null)
        assertEquals(SpotInfoBarRules.MEASURING, c.secondary)
    }

    // ---------- 面图层（不动） ----------

    @Test
    fun `面图层 保持亩和米两段且带更多`() {
        val c = content(LayerPanelRules.ShapeKind.POLYGON)
        assertEquals("29.3亩，1013米", c.secondary)
        assertTrue(c.showMore)
    }

    @Test
    fun `类型未知时按面处理 不擅自删信息`() {
        val c = content(LayerPanelRules.ShapeKind.UNKNOWN)
        assertEquals("29.3亩，1013米", c.secondary)
        assertTrue(c.showMore)
    }

    @Test
    fun `showMore 与 content 同源`() {
        LayerPanelRules.ShapeKind.values().forEach { kind ->
            assertEquals(
                SpotInfoBarRules.content(kind, null, null, null).showMore,
                SpotInfoBarRules.showMore(kind)
            )
        }
    }

    // ---------- 坐标格式 ----------

    @Test
    fun `坐标顺序为经度在前 六位小数`() {
        assertEquals("114.512345 29.401234", SpotInfoBarRules.coordinateText(114.512345, 29.401234))
        assertEquals("114.500000 29.400000", SpotInfoBarRules.coordinateText(114.5, 29.4))
    }
}
