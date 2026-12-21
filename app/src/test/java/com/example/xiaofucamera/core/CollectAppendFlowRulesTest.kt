package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 采集手绘状态机单测（块3，拍板 ①；U-A1 ~ U-A8）。 */
class CollectAppendFlowRulesTest {

    private fun pt(lon: Double, lat: Double) = GeoCoordinate(lat, lon)

    // A-1 手绘钮三态
    @Test
    fun `A-1 手绘钮_未绘制进入_空草稿退出_有草稿提交`() {
        assertEquals(
            CollectAppendFlowRules.DrawAction.Start,
            CollectAppendFlowRules.onDrawToolClick(drawing = false, pointCount = 0),
        )
        assertEquals(
            CollectAppendFlowRules.DrawAction.StopNoWrite,
            CollectAppendFlowRules.onDrawToolClick(drawing = true, pointCount = 0),
        )
        assertEquals(
            CollectAppendFlowRules.DrawAction.Submit,
            CollectAppendFlowRules.onDrawToolClick(drawing = true, pointCount = 3),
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

    // A-5 完成钮三态（拍板 ①：未提交草稿拒绝退出）
    @Test
    fun `A-5 完成钮_退出_空草稿退出_未提交拒绝`() {
        assertEquals(
            CollectAppendFlowRules.DoneAction.EXIT,
            CollectAppendFlowRules.onDoneClick(drawing = false, pointCount = 0),
        )
        assertEquals(
            CollectAppendFlowRules.DoneAction.STOP_DRAWING_AND_EXIT,
            CollectAppendFlowRules.onDoneClick(drawing = true, pointCount = 0),
        )
        assertEquals(
            CollectAppendFlowRules.DoneAction.BLOCK_UNCOMMITTED,
            CollectAppendFlowRules.onDoneClick(drawing = true, pointCount = 2),
        )
    }

    // A-5b 完成钮值域钉死：任意输入组合只产出退出/拒退两语义，永不产出写回
    //（d007 验收误报复盘：ui_submit/onAppendFeature 唯一入口在「手绘」钮 Submit 动作；
    //  本测试以枚举成员集钉死 DoneAction 无写回成员——UI DONE 分支按枚举穷尽 when，
    //  枚举增成员即编译失败，新增写回语义必须显式过这道门）
    @Test
    fun `A-5b 完成钮动作值域不含写回`() {
        assertEquals(
            listOf("EXIT", "STOP_DRAWING_AND_EXIT", "BLOCK_UNCOMMITTED"),
            CollectAppendFlowRules.DoneAction.entries.map { it.name },
        )
        for (drawing in listOf(false, true)) {
            for (n in listOf(-1, 0, 1, 2, 3, 100)) {
                val action = CollectAppendFlowRules.onDoneClick(drawing, n)
                assertTrue(
                    "完成钮出现意外动作 $action (drawing=$drawing n=$n)",
                    action == CollectAppendFlowRules.DoneAction.EXIT ||
                        action == CollectAppendFlowRules.DoneAction.STOP_DRAWING_AND_EXIT ||
                        action == CollectAppendFlowRules.DoneAction.BLOCK_UNCOMMITTED,
                )
            }
        }
    }

    // A-5c 写回动作只属于「手绘」钮路径：onDrawToolClick(绘制中且草稿非空)=Submit，
    // 完成/回退/落点规则均不返回 DrawAction——「只有点手绘提交才写回」（拍板 §7-1）
    @Test
    fun `A-5c 写回动作仅手绘钮路径`() {
        assertEquals(
            CollectAppendFlowRules.DrawAction.Submit,
            CollectAppendFlowRules.onDrawToolClick(drawing = true, pointCount = 3),
        )
        // 完成钮对同一状态只拒退不写回
        assertEquals(
            CollectAppendFlowRules.DoneAction.BLOCK_UNCOMMITTED,
            CollectAppendFlowRules.onDoneClick(drawing = true, pointCount = 3),
        )
        // 拒退提示与「先提交或回退」口径一致（保持采集态，不退出、不写文件）
        assertEquals("有未提交草稿，请先点手绘提交，或回退/取消", CollectAppendFlowRules.HINT_UNCOMMITTED)
    }

    // A-6 提示文案钉死
    @Test
    fun `A-6 提示文案`() {
        assertEquals("有未提交草稿，请先点手绘提交，或回退/取消", CollectAppendFlowRules.HINT_UNCOMMITTED)
        assertEquals("点选顶点，再点「手绘」提交", CollectAppendFlowRules.HINT_START_DRAW)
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
}
