package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v0.2.3 第 2 件：图层管理面板纯逻辑测试。
 *
 * 覆盖三处有分支的判断：显示排序（后添加在最上）、影像行可用性、
 * 几何类型符号映射。面板 Composable 直接调用这些函数，测试失败即代表 UI 行为回归。
 *
 * 三轮批复已下线「所有」行（全选眼睛/全选勾选），相应用例随之删除——
 * 留着会变成「测一个 UI 上不存在的入口」，反而掩盖回归。
 */
class LayerPanelRulesTest {

    // ---------- 显示顺序 ----------

    @Test
    fun `默认新添加的排最上`() {
        val added = listOf("老图层", "中图层", "新图层")
        assertEquals(listOf("新图层", "中图层", "老图层"), LayerPanelRules.ordered(added))
    }

    @Test
    fun `newestFirst 关闭时保持添加顺序`() {
        val added = listOf("老图层", "中图层", "新图层")
        assertEquals(added, LayerPanelRules.ordered(added, false))
    }

    @Test
    fun `空列表与单元素不受排序影响`() {
        assertTrue(LayerPanelRules.ordered(emptyList<String>()).isEmpty())
        assertEquals(listOf("唯一"), LayerPanelRules.ordered(listOf("唯一")))
    }

    @Test
    fun `排序不修改原列表`() {
        val added = mutableListOf("a", "b")
        LayerPanelRules.ordered(added)
        assertEquals(listOf("a", "b"), added)
    }

    // ---------- 几何类型符号（点/线/面/栅格） ----------

    @Test
    fun `点线面主类型映射正确`() {
        assertEquals(LayerPanelRules.ShapeKind.POINT, LayerPanelRules.shapeKind(1))
        assertEquals(LayerPanelRules.ShapeKind.LINE, LayerPanelRules.shapeKind(3))
        assertEquals(LayerPanelRules.ShapeKind.POLYGON, LayerPanelRules.shapeKind(5))
    }

    @Test
    fun `Z和M变体归到同类`() {
        // 11/21=PointZ/PointM，13/23=PolylineZ/M，15/25=PolygonZ/M
        assertEquals(LayerPanelRules.ShapeKind.POINT, LayerPanelRules.shapeKind(11))
        assertEquals(LayerPanelRules.ShapeKind.POINT, LayerPanelRules.shapeKind(21))
        assertEquals(LayerPanelRules.ShapeKind.LINE, LayerPanelRules.shapeKind(13))
        assertEquals(LayerPanelRules.ShapeKind.LINE, LayerPanelRules.shapeKind(23))
        assertEquals(LayerPanelRules.ShapeKind.POLYGON, LayerPanelRules.shapeKind(15))
        assertEquals(LayerPanelRules.ShapeKind.POLYGON, LayerPanelRules.shapeKind(25))
    }

    @Test
    fun `未知类型不猜成面`() {
        // 老任务包没有 shapeType 记录（存 0），猜成面会给出错误符号
        assertEquals(LayerPanelRules.ShapeKind.UNKNOWN, LayerPanelRules.shapeKind(0))
        assertEquals(LayerPanelRules.ShapeKind.UNKNOWN, LayerPanelRules.shapeKind(31))
    }

    @Test
    fun `图层信息类型文案`() {
        assertEquals("SHP 点", LayerPanelRules.shapeKindLabel(1))
        assertEquals("SHP 线", LayerPanelRules.shapeKindLabel(3))
        assertEquals("SHP 面", LayerPanelRules.shapeKindLabel(5))
        assertEquals("矢量（类型未知）", LayerPanelRules.shapeKindLabel(0))
    }

    // ---------- 几何类型兜底（r30：未知类型按真实几何） ----------

    @Test
    fun `header 命中时压过几何兜底`() {
        // 面层 header=5，即使环尺寸看着像点（极端脏数据）也不改判
        assertEquals(
            LayerPanelRules.ShapeKind.POLYGON,
            LayerPanelRules.shapeKindOrGeometry(5, 2)
        )
        assertEquals(
            LayerPanelRules.ShapeKind.POINT,
            LayerPanelRules.shapeKindOrGeometry(1, 200)
        )
    }

    @Test
    fun `未知类型加单点环判为点`() {
        // 点图层的真实形态：header 缺失(0) + 环只有 [lon,lat] 两个 float
        assertEquals(
            LayerPanelRules.ShapeKind.POINT,
            LayerPanelRules.shapeKindOrGeometry(0, 2)
        )
    }

    @Test
    fun `未知类型加环几何判为面`() {
        // 线与面在环长度上无法可靠区分（闭合点可能被抽稀丢弃）→ 保留信息量最大的面模板
        assertEquals(
            LayerPanelRules.ShapeKind.POLYGON,
            LayerPanelRules.shapeKindOrGeometry(0, 6)
        )
        assertEquals(
            LayerPanelRules.ShapeKind.POLYGON,
            LayerPanelRules.shapeKindOrGeometry(0, 42)
        )
    }

    @Test
    fun `未知类型且无几何才保持未知`() {
        assertEquals(
            LayerPanelRules.ShapeKind.UNKNOWN,
            LayerPanelRules.shapeKindOrGeometry(0, null)
        )
        assertEquals(
            LayerPanelRules.ShapeKind.UNKNOWN,
            LayerPanelRules.shapeKindOrGeometry(31, null)
        )
    }

    // ---------- 影像行可用性 ----------

    @Test
    fun `天地图底图时标注行可用`() {
        assertTrue(LayerPanelRules.annotationRowEnabled(LayerPanelRules.TIANDITU_IMAGERY))
    }

    @Test
    fun `ArcGIS 底图时标注行灰显`() {
        assertFalse(LayerPanelRules.annotationRowEnabled("ARCGIS_WAYBACK"))
    }

    @Test
    fun `未知底图名不误判为可用`() {
        assertFalse(LayerPanelRules.annotationRowEnabled("GOOGLE_IMAGERY"))
        assertFalse(LayerPanelRules.annotationRowEnabled(""))
    }

    // ---------- 图层图标：按层内要素真实几何（r54d） ----------

    @Test
    fun `纯点图层显示点图标`() {
        assertEquals(
            LayerPanelRules.ShapeKind.POINT,
            LayerPanelRules.shapeKindOfFeatures(
                listOf(FeatureType.POINT, FeatureType.POINT, FeatureType.POINT)
            )
        )
    }

    @Test
    fun `纯线图层显示线图标`() {
        // 回归点：KML 线图层原来按来源一律给方框（面图标），现场会认错图层类型
        assertEquals(
            LayerPanelRules.ShapeKind.LINE,
            LayerPanelRules.shapeKindOfFeatures(listOf(FeatureType.LINE, FeatureType.LINE))
        )
    }

    @Test
    fun `纯面图层显示面图标`() {
        assertEquals(
            LayerPanelRules.ShapeKind.POLYGON,
            LayerPanelRules.shapeKindOfFeatures(listOf(FeatureType.POLYGON))
        )
    }

    @Test
    fun `混合图层取多数几何`() {
        assertEquals(
            LayerPanelRules.ShapeKind.LINE,
            LayerPanelRules.shapeKindOfFeatures(
                listOf(FeatureType.POINT, FeatureType.LINE, FeatureType.LINE)
            )
        )
    }

    @Test
    fun `混合图层并列时判不出来`() {
        // 1 点 1 线：不能随要素在文件里的顺序摇摆，统一退回 UNKNOWN
        assertEquals(
            LayerPanelRules.ShapeKind.UNKNOWN,
            LayerPanelRules.shapeKindOfFeatures(listOf(FeatureType.POINT, FeatureType.LINE))
        )
    }

    @Test
    fun `空图层判不出来`() {
        assertEquals(
            LayerPanelRules.ShapeKind.UNKNOWN,
            LayerPanelRules.shapeKindOfFeatures(emptyList())
        )
    }

    @Test
    fun `SHP 头类型与要素几何同口径`() {
        // SHP 走 shapeType → 同一套 ShapeKind；线(3)必须与要素判定结果一致
        assertEquals(
            LayerPanelRules.shapeKindOfFeatures(listOf(FeatureType.LINE)),
            LayerPanelRules.shapeKind(3)
        )
        assertEquals(
            LayerPanelRules.shapeKindOfFeatures(listOf(FeatureType.POINT)),
            LayerPanelRules.shapeKind(1)
        )
        assertEquals(
            LayerPanelRules.shapeKindOfFeatures(listOf(FeatureType.POLYGON)),
            LayerPanelRules.shapeKind(5)
        )
    }

    // ---------- 分组折叠（块2a-1 收口：只做展开/折叠，不动数据逻辑） ----------

    @Test
    fun `分组折叠默认两组都展开`() {
        val state = LayerPanelRules.GroupExpansion()
        assertTrue(state.vectorExpanded)
        assertTrue(state.photoExpanded)
        assertTrue(state.rowsVisible(LayerPanelRules.Group.VECTOR))
        assertTrue(state.rowsVisible(LayerPanelRules.Group.PHOTO))
    }

    @Test
    fun `折叠矢量和影像只影响本组`() {
        val collapsed = LayerPanelRules.GroupExpansion().toggle(LayerPanelRules.Group.VECTOR)
        assertFalse(collapsed.vectorExpanded)
        assertFalse(collapsed.rowsVisible(LayerPanelRules.Group.VECTOR))
        assertTrue(collapsed.photoExpanded)
        assertTrue(collapsed.rowsVisible(LayerPanelRules.Group.PHOTO))
    }

    @Test
    fun `再次点击恢复展开`() {
        val base = LayerPanelRules.GroupExpansion()
        val roundTrip = base
            .toggle(LayerPanelRules.Group.VECTOR)
            .toggle(LayerPanelRules.Group.VECTOR)
        assertEquals(base, roundTrip)
        assertTrue(roundTrip.rowsVisible(LayerPanelRules.Group.VECTOR))
    }

    @Test
    fun `折叠照片标记层不影响矢量组`() {
        val collapsed = LayerPanelRules.GroupExpansion().toggle(LayerPanelRules.Group.PHOTO)
        assertTrue(collapsed.vectorExpanded)
        assertTrue(collapsed.rowsVisible(LayerPanelRules.Group.VECTOR))
        assertFalse(collapsed.photoExpanded)
        assertFalse(collapsed.rowsVisible(LayerPanelRules.Group.PHOTO))
    }

    @Test
    fun `两组可同时折叠且互不覆盖`() {
        val both = LayerPanelRules.GroupExpansion()
            .toggle(LayerPanelRules.Group.VECTOR)
            .toggle(LayerPanelRules.Group.PHOTO)
        assertFalse(both.vectorExpanded)
        assertFalse(both.photoExpanded)
        val reopenVector = both.toggle(LayerPanelRules.Group.VECTOR)
        assertTrue(reopenVector.vectorExpanded)
        assertFalse(reopenVector.photoExpanded)
    }

    @Test
    fun `折叠不改计数且计数与折叠状态无关`() {
        // 计数公式只吃图层数量，不含展开相关参数：折叠前后组标题的 (N) 不变
        assertEquals(2 + 1 + 3, LayerPanelRules.vectorGroupCount(2, 1))
        assertEquals(LayerPanelRules.IMAGERY_ROW_COUNT, LayerPanelRules.vectorGroupCount(0, 0))
        val before = LayerPanelRules.vectorGroupCount(2, 1)
        val collapsed = LayerPanelRules.GroupExpansion().toggle(LayerPanelRules.Group.VECTOR)
        assertFalse(collapsed.rowsVisible(LayerPanelRules.Group.VECTOR))
        assertEquals(before, LayerPanelRules.vectorGroupCount(2, 1))
    }
}
