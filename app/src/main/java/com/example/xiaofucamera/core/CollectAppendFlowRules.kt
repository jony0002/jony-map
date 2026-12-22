package com.example.xiaofucamera.core

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate

/**
 * 采集手绘状态机规则（块3，2026-12-21 拍板 ①；**2026-12-22 完成策略改版**）。
 *
 * 口径（12-22 拍板，推翻旧「完成遇草稿拒退」策略）：
 * - 点「手绘」：绘制开关——未在绘制 → 进入绘制（草稿非空则**保留**继续追加）；
 *   已在绘制 → 暂停绘制（**保留草稿**，不写回、不清空）；
 * - 地图落点：点层 1 点（再点替换位置，故「点两点后完成」保存的必然是最后一个）；
 *   线/面逐点追加（相邻完全同点忽略，提交时仍由
 *   [com.example.xiaofucamera.core.geometry.EditGeometryValidator] 兜底拒绝零长度段）；
 * - 「回退」：撤上一顶点（绘制中且草稿非空才启用）；
 * - 「完成」：**草稿非空（点数 > 0）→ 提交写回，成功后退出采集态**（写回入口唯一在
 *   「完成」钮）；空草稿/未绘制 → 直接退出采集态。
 *   「每次完成前只保证最后一个图斑」：未提交的草稿就是要保存的最后一条。
 * - 写回失败：草稿保留、**不退出采集态**（由 UI 按 [AppendFeatureResult] 分支处理）。
 *
 * 纯函数，不依赖 Android / Compose，JVM 单测直接钉。
 */
object CollectAppendFlowRules {

    const val HINT_START_DRAW = "点选顶点，点「完成」保存"
    const val HINT_ONLY_SHP = "仅 SHP 数据层支持追加"

    /** 12-22 拍板修订：采集面板已打开但未选编辑图层时点手绘的提示（MapZone 流程=先选层）。 */
    const val HINT_NO_TARGET = "请先选择编辑图层"
    const val HINT_WRITING = "正在写入，请稍候"

    sealed class DrawAction {
        /** 未在绘制 → 进入绘制模式（草稿非空则保留继续追加，不清空）。 */
        object Start : DrawAction()

        /** 已在绘制 → 暂停绘制（保留草稿，不写回）。 */
        object Pause : DrawAction()
    }

    enum class DoneAction {
        /** 未在绘制且草稿为空 → 直接退出采集态。 */
        EXIT,

        /** 绘制中但草稿为空 → 退出绘制并退出采集态。 */
        STOP_DRAWING_AND_EXIT,

        /** 草稿非空 → 先提交写回，成功后退出采集态（失败保草稿留采集态）。 */
        SUBMIT_AND_EXIT,
    }

    fun onDrawToolClick(drawing: Boolean): DrawAction =
        if (!drawing) DrawAction.Start else DrawAction.Pause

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
        pointCount > 0 -> DoneAction.SUBMIT_AND_EXIT
        drawing -> DoneAction.STOP_DRAWING_AND_EXIT
        else -> DoneAction.EXIT
    }

    /** 写回成功提示：「已追加第 N 条要素」（N = 追加后总要素数）。 */
    fun submitHint(featureCount: Int): String = "已追加第 $featureCount 条要素"

    fun samePoint(a: GeoCoordinate, b: GeoCoordinate): Boolean =
        a.latitude == b.latitude && a.longitude == b.longitude
}
