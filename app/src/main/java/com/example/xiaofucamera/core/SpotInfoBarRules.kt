package com.example.xiaofucamera.core

import com.example.xiaofucamera.core.geo.RingMetrics
import java.util.Locale

/**
 * 地图顶部状态栏（R1 信息卡）的文案规则（r29 批复）。
 *
 * 三类几何各有口径，全部由这里决定，Composable 只负责画：
 * - **点**：第二行显示经纬度值，**不写「经度/纬度」字样**，两值之间一个空格；
 *   「更多」按钮删除（弹窗内是纯展示项：图层名称/图斑/面积/周长/坐标，
 *   这些信息点层没有意义，删除不丢任何操作能力）。
 * - **线**：第二行只显示长度（**去掉面积**）；「更多」按钮同样删除。
 * - **面**：维持原样「29.3亩，1013米」+「更多」（批复「面图层状态栏不动」）。
 * - **类型未知**（老任务包 shapeType=0）：按面处理，不擅自删信息。
 *
 * 纯 JVM，无 Android 依赖。
 */
object SpotInfoBarRules {

    /** 一处量测值：面积（亩）+ 长度（米；线=线长，面=周长）。 */
    data class Measure(val areaMu: Double, val lengthMeters: Double)

    /** 状态栏第二行文案 + 是否保留「更多」入口。 */
    data class Content(val secondary: String, val showMore: Boolean)

    /** 量测未就绪时的占位（与改造前一致）。 */
    const val MEASURING = "量测中…"

    /** 无坐标时的占位。 */
    const val NO_COORDINATE = "未定位"

    /**
     * 经纬度文案：`116.123456 39.123456`（经度在前、空格分隔、六位小数、无前缀字样）。
     *
     * 顺序与「更多」弹窗、改造前底部状态栏一致（先经度后纬度）。
     */
    fun coordinateText(longitude: Double, latitude: Double): String =
        String.format(Locale.CHINA, "%.6f %.6f", longitude, latitude)

    /**
     * 状态栏第二行。
     *
     * @param shapeKind 几何类型（[LayerPanelRules.shapeKind] 的结果）
     * @param measure 量测值；null = 还在算（或几何失效）
     * @param longitude / [latitude] 点要素自身坐标、线/面取环首顶点锚点；null = 未定位
     */
    fun content(
        shapeKind: LayerPanelRules.ShapeKind,
        measure: Measure?,
        longitude: Double?,
        latitude: Double?,
    ): Content = when (shapeKind) {
        LayerPanelRules.ShapeKind.POINT -> Content(
            secondary = if (longitude != null && latitude != null) {
                coordinateText(longitude, latitude)
            } else {
                NO_COORDINATE
            },
            // 点层「更多」已删：弹窗里只剩纯展示项，删除不丢操作能力
            showMore = false
        )

        LayerPanelRules.ShapeKind.LINE -> Content(
            // 线只留长度：面积对线没有意义（旧行为显示 0.00亩）
            secondary = measure?.let { RingMetrics.formatPerimeter(it.lengthMeters) } ?: MEASURING,
            showMore = false
        )

        // 面 + 类型未知：维持原口径（亩，米）+「更多」
        LayerPanelRules.ShapeKind.POLYGON,
        LayerPanelRules.ShapeKind.UNKNOWN -> Content(
            secondary = measure?.let {
                "${RingMetrics.formatMu(it.areaMu)}，${RingMetrics.formatPerimeter(it.lengthMeters)}"
            } ?: MEASURING,
            showMore = true
        )

        // 栅格不是可点选的矢量要素，理论上走不到；保持占位不抛异常
        LayerPanelRules.ShapeKind.RASTER -> Content(MEASURING, showMore = false)
    }

    /** 「更多」入口是否显示（点/线删除，面/未知保留）。 */
    fun showMore(shapeKind: LayerPanelRules.ShapeKind): Boolean =
        content(shapeKind, null, null, null).showMore
}
