package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate

/**
 * 采集手绘状态机规则（块3，2026-12-21 拍板 ①）。
 *
 * 口径：
 * - 点「手绘」：未在绘制 → 进入绘制；已在绘制且草稿非空 → **提交写回**；
 *   已在绘制但草稿为空 → 退出绘制（不写回）；
 * - 地图落点：点层 1 点（再点替换位置）；线/面逐点追加（相邻完全同点忽略，提交时仍由
 *   [com.example.xiaofucamera.core.geometry.EditGeometryValidator] 兜底拒绝零长度段）；
 * - 「回退」：撤上一顶点（草稿非空才启用）；
 * - 「完成」：有未提交草稿（绘制中且点数 > 0）→ 拒绝退出并提示（保持采集态，不写文件）；
 *   空草稿/未绘制 → 退出采集态；写回入口唯一在「手绘」钮 Submit 动作（拍板 §7-1 复核钉死）。
 * - 写回失败：草稿保留、仍在绘制态（由 UI 按 [AppendFeatureResult] 分支处理）。
 *
 * 纯函数，不依赖 Android / Compose，JVM 单测直接钉。
 */
object CollectAppendFlowRules {

    const val HINT_UNCOMMITTED = "有未提交草稿，请先点手绘提交，或回退/取消"
    const val HINT_START_DRAW = "点选顶点，再点「手绘」提交"
    const val HINT_ONLY_SHP = "仅 SHP 数据层支持追加"
    const val HINT_WRITING = "正在写入，请稍候"

    sealed class DrawAction {
        /** 进入绘制模式（草稿清空）。 */
        object Start : DrawAction()

        /** 空草稿再点「手绘」→ 退出绘制模式（不写回）。 */
        object StopNoWrite : DrawAction()

        /** 草稿非空再点「手绘」→ 提交写回。 */
        object Submit : DrawAction()
    }

    enum class DoneAction {
        /** 未在绘制 → 直接退出采集态。 */
        EXIT,

        /** 绘制中但草稿为空 → 退出绘制并退出采集态。 */
        STOP_DRAWING_AND_EXIT,

        /** 有未提交草稿 → 拒绝退出，提示「有未提交草稿，请先点手绘提交，或回退/取消」。 */
        BLOCK_UNCOMMITTED,
    }

    fun onDrawToolClick(drawing: Boolean, pointCount: Int): DrawAction = when {
        !drawing -> DrawAction.Start
        pointCount > 0 -> DrawAction.Submit
        else -> DrawAction.StopNoWrite
    }

    /** 地图落点（绘制态才生效；非绘制态原样返回，不消费点击）。 */
    fun onTap(
        drawing: Boolean,
        points: List<GeoCoordinate>,
        type: FeatureType,
        tap: GeoCoordinate,
    ): List<GeoCoordinate> {
        if (!drawing) return points
        return when (type) {
            FeatureType.POINT -> listOf(tap)
            FeatureType.LINE, FeatureType.POLYGON -> {
                val last = points.lastOrNull()
                if (last != null && samePoint(last, tap)) points else points + tap
            }
        }
    }

    /** 回退：撤上一顶点；非绘制/空草稿原样返回。 */
    fun onBack(drawing: Boolean, points: List<GeoCoordinate>): List<GeoCoordinate> =
        if (!drawing || points.isEmpty()) points else points.dropLast(1)

    /** 回退按钮是否启用。 */
    fun hasUndoableDraft(drawing: Boolean, points: List<GeoCoordinate>): Boolean =
        drawing && points.isNotEmpty()

    fun onDoneClick(drawing: Boolean, pointCount: Int): DoneAction = when {
        !drawing -> DoneAction.EXIT
        pointCount == 0 -> DoneAction.STOP_DRAWING_AND_EXIT
        else -> DoneAction.BLOCK_UNCOMMITTED
    }

    /** 写回成功提示：「已追加第 N 条要素」（N = 追加后总要素数）。 */
    fun submitHint(featureCount: Int): String = "已追加第 $featureCount 条要素"

    fun samePoint(a: GeoCoordinate, b: GeoCoordinate): Boolean =
        a.latitude == b.latitude && a.longitude == b.longitude
}
