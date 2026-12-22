package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 采集手绘状态机单测（块3 拍板 ①；**12-22 完成策略改版**：完成=提交草稿并退出，
 * 手绘钮两态保留草稿；旧「完成拒退」A-5/A-5b/A-5c 相应改版）。
 */
class CollectAppendFlowRulesTest {

    private fun pt(lon: Double, lat: Double) = GeoCoordinate(lat, lon)

    // A-1 手绘钮两态（12-22：绘制开关，暂停保留草稿）
    @Test
    fun `A-1 手绘钮_未绘制进入_绘制中暂停保草稿`() {
        assertEquals(
            CollectAppendFlowRules.DrawAction.Start,
            CollectAppendFlowRules.onDrawToolClick(drawing = false),
        )
        assertEquals(
            CollectAppendFlowRules.DrawAction.Pause,
            CollectAppendFlowRules.onDrawToolClick(drawing = true),
        )
    }

    // A-2 落点：点层 1 点替换；线/面追加且相邻同点忽略
    @Test
    fun `A-2 落点_点层替换_线面追加_同点忽略`() {
        val tap1 = pt(120.0, 30.0)
        val tap2 = pt(120.1, 30.1)
        assertEquals(listOf(tap2), CollectAppendFlowRules.onTap(true, listOf(tap1), FeatureType.POINT, tap2))

        val line = CollectAppendFlowRules.onTap(true, listOf(tap1), FeatureType.LINE, tap2)
        assertEquals(listOf(tap1, tap2), line)
        assertEquals(line, CollectAppendFlowRules.onTap(true, line, FeatureType.POLYGON, tap2))
        // 非绘制态不消费
        assertEquals(listOf(tap1), CollectAppendFlowRules.onTap(false, listOf(tap1), FeatureType.LINE, tap2))
    }

    // A-3 回退：撤上一顶点；空草稿/非绘制原样（空草稿返回空）
    @Test
    fun `A-3 回退撤上一顶点`() {
        val pts = listOf(pt(0.0, 0.0), pt(1.0, 1.0), pt(2.0, 2.0))
        assertEquals(pts.dropLast(1), CollectAppendFlowRules.onBack(true, pts))
        assertEquals(emptyList<GeoCoordinate>(), CollectAppendFlowRules.onBack(true, emptyList()))
        assertEquals(pts, CollectAppendFlowRules.onBack(false, pts))
    }

    // A-4 回退按钮可用性 = 绘制中且草稿非空
    @Test
    fun `A-4 回退按钮可用性`() {
        assertFalse(CollectAppendFlowRules.hasUndoableDraft(false, listOf(pt(0.0, 0.0))))
        assertFalse(CollectAppendFlowRules.hasUndoableDraft(true, emptyList()))
        assertTrue(CollectAppendFlowRules.hasUndoableDraft(true, listOf(pt(0.0, 0.0))))
    }

    // A-5 完成钮三态（12-22 拍板：草稿非空 → 提交写回并退出；删除旧「拒退」策略）
    @Test
    fun `A-5 完成钮_退出_空草稿退出_有草稿提交后退出`() {
        assertEquals(
            CollectAppendFlowRules.DoneAction.EXIT,
            CollectAppendFlowRules.onDoneClick(drawing = false, pointCount = 0),
        )
        assertEquals(
            CollectAppendFlowRules.DoneAction.STOP_DRAWING_AND_EXIT,
            CollectAppendFlowRules.onDoneClick(drawing = true, pointCount = 0),
        )
        assertEquals(
            CollectAppendFlowRules.DoneAction.SUBMIT_AND_EXIT,
            CollectAppendFlowRules.onDoneClick(drawing = true, pointCount = 2),
        )
        // 暂停态（未在绘制）但草稿非空 → 同样提交（保最后一个图斑）
        assertEquals(
            CollectAppendFlowRules.DoneAction.SUBMIT_AND_EXIT,
            CollectAppendFlowRules.onDoneClick(drawing = false, pointCount = 1),
        )
    }

    // A-5b 完成钮值域钉死：任意输入组合只产出三语义，写回语义=SUBMIT_AND_EXIT 唯一入口
    //（UI DONE 分支按枚举穷尽 when，枚举增成员即编译失败，新增语义必须显式过这道门）
    @Test
    fun `A-5b 完成钮动作值域钉死`() {
        assertEquals(
            listOf("EXIT", "STOP_DRAWING_AND_EXIT", "SUBMIT_AND_EXIT"),
            CollectAppendFlowRules.DoneAction.entries.map { it.name },
        )
        for (drawing in listOf(false, true)) {
            for (n in listOf(-1, 0, 1, 2, 3, 100)) {
                val action = CollectAppendFlowRules.onDoneClick(drawing, n)
                assertTrue(
                    "完成钮出现意外动作 $action (drawing=$drawing n=$n)",
                    action == CollectAppendFlowRules.DoneAction.EXIT ||
                        action == CollectAppendFlowRules.DoneAction.STOP_DRAWING_AND_EXIT ||
                        action == CollectAppendFlowRules.DoneAction.SUBMIT_AND_EXIT,
                )
                if (n > 0) {
                    assertEquals(CollectAppendFlowRules.DoneAction.SUBMIT_AND_EXIT, action)
                }
            }
        }
    }

    // A-5c 写回动作只属于「完成」钮路径（12-22 拍板推翻旧 §7-1「只有点手绘提交才写回」）：
    // 手绘钮只产 Start/Pause 两态（枚举成员集钉死）永不写回；草稿非空时完成钮必产 SUBMIT_AND_EXIT
    @Test
    fun `A-5c 写回动作仅完成钮路径`() {
        // DrawAction 枚举成员集钉死：只有 Start/Pause，不存在写回动作（新增成员即编译断言失败）
        assertEquals(
            CollectAppendFlowRules.DrawAction.Start,
            CollectAppendFlowRules.onDrawToolClick(drawing = false),
        )
        assertEquals(
            CollectAppendFlowRules.DrawAction.Pause,
            CollectAppendFlowRules.onDrawToolClick(drawing = true),
        )
        assertEquals(
            CollectAppendFlowRules.DoneAction.SUBMIT_AND_EXIT,
            CollectAppendFlowRules.onDoneClick(drawing = true, pointCount = 3),
        )
    }

    // A-6 提示文案钉死（旧 HINT_UNCOMMITTED 已随拒退策略删除）
    @Test
    fun `A-6 提示文案`() {
        assertEquals("点选顶点，点「完成」保存", CollectAppendFlowRules.HINT_START_DRAW)
        assertEquals("仅 SHP 数据层支持追加", CollectAppendFlowRules.HINT_ONLY_SHP)
        assertEquals("正在写入，请稍候", CollectAppendFlowRules.HINT_WRITING)
        assertEquals("已追加第 7 条要素", CollectAppendFlowRules.submitHint(7))
    }

    // A-7 同点判定（±0.0 语义）
    @Test
    fun `A-7 同点判定`() {
        assertTrue(CollectAppendFlowRules.samePoint(pt(0.0, 0.0), pt(-0.0, 0.0)))
        assertFalse(CollectAppendFlowRules.samePoint(pt(0.0, 0.0), pt(1e-12, 0.0)))
    }

    // A-8 面草稿在 UI 层不闭合，提交时才由校验器闭合（落点持续追加）
    @Test
    fun `A-8 面草稿保持开环追加`() {
        val a = pt(0.0, 0.0)
        val b = pt(1.0, 0.0)
        val c = pt(1.0, 1.0)
        val d = pt(0.0, 1.0)
        var pts = emptyList<GeoCoordinate>()
        listOf(a, b, c, d).forEach { pts = CollectAppendFlowRules.onTap(true, pts, FeatureType.POLYGON, it) }
        assertEquals(listOf(a, b, c, d), pts)
        assertFalse(pts.first() == pts.last())
    }
    // 12-22 拍板修订：面板已开未选层时点手绘的提示（MapZone 流程=先选层再画）
    @Test
    fun `A-7 未选目标层点手绘提示先选层`() {
        assertEquals("请先选择编辑图层", CollectAppendFlowRules.HINT_NO_TARGET)
    }

    // A-9 12-22 晚拍板：点层手绘落点即写回（线/面仍走草稿+完成）
    @Test
    fun `A-9 点层落点即写回_线面走完成`() {
        assertTrue(CollectAppendFlowRules.autoSubmitOnTap(drawing = true, type = FeatureType.POINT))
        assertFalse(CollectAppendFlowRules.autoSubmitOnTap(drawing = true, type = FeatureType.LINE))
        assertFalse(CollectAppendFlowRules.autoSubmitOnTap(drawing = true, type = FeatureType.POLYGON))
        // 非绘制态不触发（与落点消费同一前提）
        assertFalse(CollectAppendFlowRules.autoSubmitOnTap(drawing = false, type = FeatureType.POINT))
        // 「完成」钮必要性：点层不需要，线/面需要（>1 个点要收尾）
        assertFalse(CollectAppendFlowRules.needsDoneButton(FeatureType.POINT))
        assertTrue(CollectAppendFlowRules.needsDoneButton(FeatureType.LINE))
        assertTrue(CollectAppendFlowRules.needsDoneButton(FeatureType.POLYGON))
    }

    // A-10 12-22 晚拍板：选层后手绘默认选中（MapZone Q0 选中高亮同策略）
    @Test
    fun `A-10 选层后手绘默认选中`() {
        assertTrue(CollectAppendFlowRules.DEFAULT_DRAW_ON_LAYER_SELECT)
    }
}
