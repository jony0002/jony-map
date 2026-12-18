package com.example.xiaofucamera.core.render

import com.example.xiaofucamera.domain.model.PointShape

/**
 * 点符号的几何比例常量（r55b 定值，r56c 起**唯一出处**）。
 *
 * 原来这几个常量写在 `FeatureOverlay` 的 private companion 里，绘制端用它画点。
 * r56c 多了「后台线程建快照 Path」这条路径，如果它自己再抄一份，
 * 快照画出来的方点/三角点就会和逐要素兜底路径差一档——同一份数据在
 * 「刚进页面」和「拖动之后」长得不一样，是现场最难解释的那类问题。
 */
object PointShapeGeometry {

    /** 长方形点的高宽比：宽 = 2r，高 = 1.2r（设施符号常要"扁一点"）。 */
    const val RECTANGLE_HEIGHT_RATIO = 0.6f

    /** 等边三角形的半底（cos30°）：外接圆半径 r 时底边半宽 = 0.866r。 */
    const val TRIANGLE_HALF_BASE = 0.866f

    /** 等边三角形底边到中心的距离（sin30° = 0.5r）。 */
    const val TRIANGLE_HALF_HEIGHT = 0.5f

    /**
     * 形状点在屏幕上的顶点（相对中心 `(cx, cy)`，单位 px）。
     *
     * 返回值长度为 `顶点数 × 2`（x,y 交替）；[PointShape.CIRCLE] / [PointShape.ICON]
     * 没有多边形顶点，返回空数组（它们走 `drawCircle` / `Drawable.draw`）。
     */
    fun vertices(shape: PointShape, cx: Float, cy: Float, radius: Float): FloatArray = when (shape) {
        PointShape.SQUARE -> floatArrayOf(
            cx - radius, cy - radius,
            cx + radius, cy - radius,
            cx + radius, cy + radius,
            cx - radius, cy + radius,
        )
        PointShape.RECTANGLE -> {
            val halfH = radius * RECTANGLE_HEIGHT_RATIO
            floatArrayOf(
                cx - radius, cy - halfH,
                cx + radius, cy - halfH,
                cx + radius, cy + halfH,
                cx - radius, cy + halfH,
            )
        }
        PointShape.TRIANGLE -> floatArrayOf(
            cx, cy - radius,
            cx + TRIANGLE_HALF_BASE * radius, cy + TRIANGLE_HALF_HEIGHT * radius,
            cx - TRIANGLE_HALF_BASE * radius, cy + TRIANGLE_HALF_HEIGHT * radius,
        )
        PointShape.CIRCLE, PointShape.ICON -> FloatArray(0)
    }
}
