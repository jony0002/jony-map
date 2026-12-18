package com.example.xiaofucamera.core.ar

import com.example.xiaofucamera.domain.model.GeoCoordinate

/**
 * 选中要素在 AR 里的**绘制形态**（2026-12-04 空心走廊修正）。
 *
 * ## 为什么不再把一切都塞成"环"
 *
 * r52 为了让点/线也能出 AR，把所有几何都展开成"顶点数 ≥3 的闭合环"：
 * 点 → 小方框，线 → 0.7m 宽的细带（`ribbon`）。当时的理由是 AR 管线只吃闭合环。
 *
 * 但 r56c 之后 AR 线形态改成**只描边不填充**，细带的"填充"没了，剩下的就是
 * 两条平行边——现场看到的是一个**空心走廊**：15m 处带宽约 50px，两条边明显分开，
 * 既不像线也不像地块，比不画更让人迷惑。
 *
 * 所以这里显式区分两种形态：
 * - [closed] = true：面图斑 / 点方框，投影走闭合环裁剪（Sutherland–Hodgman），
 *   贴边时由锥面连接边补上缺口；
 * - [closed] = false：线要素，**直接以折线描边**，投影走开放折线裁剪
 *   （[PinholeProjector.projectPolyline]，跨锥进出会被切成多段，不补连接边）。
 *
 * 一句话：地图上是什么形态，实景里就是什么形态——面是框，线是线。
 *
 * @property points 顶点（WGS84，已过滤非法坐标）
 * @property closed 是否闭合（末点是否需要回到首点）
 */
data class ArSpotShape(
    val points: List<GeoCoordinate>,
    val closed: Boolean,
) {

    /** 进入投影管线所需的最小顶点数：闭合环 3，开放折线 2。 */
    val minVertices: Int get() = if (closed) CLOSED_MIN_VERTICES else OPEN_MIN_VERTICES

    /** 顶点够不够画。不够时整层不绘制（宁可没有，也不画一条错位/退化的线）。 */
    val isRenderable: Boolean get() = points.size >= minVertices

    companion object {
        /** 闭合环最小顶点数（与 [PinholeProjector.MIN_RING_VERTICES] 同口径）。 */
        const val CLOSED_MIN_VERTICES: Int = 3

        /** 开放折线最小顶点数：两个点才构成一段。 */
        const val OPEN_MIN_VERTICES: Int = 2
    }
}
