package com.example.xiaofucamera.presentation.screen

import android.view.MotionEvent
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Overlay

/**
 * 地图点选手势 Overlay（v0.2 R1，v0.2.4 现场阻塞修复）。
 *
 * 刻意**不消费**事件（恒返回 false）：osmdroid 按叠加序的逆序派发点按，
 * 照片标记等可点击 overlay 排在列表更后（先拿到事件），命中时返回 true
 * 中止派发——本 overlay 自然收不到，避免「点箭头误选图斑」；
 * 空白处点按才会落到这里，交给 [onTap] 做图斑命中判定。
 *
 * ## 真机实测结论（2026-11-30，Mate 20 Pro / osmdroid 6.1.15）
 *
 * 现场"点图斑毫无反应、logcat 也空"的实际链路是：
 * 1. `onDown` / `onSingleTapUp` **都正常到达**（手势从未被拦截）；
 * 2. 老实现在这里写 `fromPixels(...) ?: return false` —— 一旦投影返回 null
 *    就**静默退出**：不打日志、不回调、不出 Toast，看起来就是"没反应"；
 * 3. `onSingleTapConfirmed` 在本机型上**实测不派发**（6.1.15 的双击监听器
 *    路径没走到），所以不能把派发挂在那里。
 *
 * 因此派发留在 `onSingleTapUp`（唯一实测可用的入口），并**必须把投影失败打成日志**：
 * 「异常必须可观测」——静默 return 是这次现场排查绕的最大一个弯。
 */
class SpotTapOverlay(
    private val onTap: (latitude: Double, longitude: Double) -> Unit,
) : Overlay() {

    /** 诊断用：ACTION_DOWN 是否到达（区分"外层拦截"与"osmdroid 内部丢弃"）。 */
    override fun onDown(e: MotionEvent, mapView: MapView): Boolean {
        android.util.Log.i(
            "XC_SpotTap", "手势 onDown x=${e.x.toInt()} y=${e.y.toInt()}"
        )
        return false
    }

    override fun onSingleTapUp(e: MotionEvent, mapView: MapView): Boolean {
        val p = runCatching {
            mapView.projection.fromPixels(e.x.toInt(), e.y.toInt())
        }.getOrNull()
        if (p == null) {
            // 不静默：投影拿不到就是"点了没反应"的直接原因，必须留痕
            android.util.Log.e(
                "XC_SpotTap",
                "点选投影失败：x=${e.x.toInt()} y=${e.y.toInt()}" +
                    "（MapView 未就绪 / 尚未 attach）"
            )
            return false
        }
        android.util.Log.i(
            "XC_SpotTap", "手势 onSingleTapUp x=${e.x.toInt()} y=${e.y.toInt()}" +
                " → lat=${p.latitude} lon=${p.longitude}"
        )
        onTap(p.latitude, p.longitude)
        return false
    }

    /**
     * 保留覆写只为诊断（本机型实测不派发，见类注释）；
     * 若哪天 osmdroid 升级后开始派发，这里只记录、不重复回调，避免一次点击选两次。
     */
    override fun onSingleTapConfirmed(e: MotionEvent, mapView: MapView): Boolean {
        android.util.Log.i(
            "XC_SpotTap", "手势 onSingleTapConfirmed x=${e.x.toInt()} y=${e.y.toInt()}（已由 up 派发，跳过）"
        )
        return false
    }
}
