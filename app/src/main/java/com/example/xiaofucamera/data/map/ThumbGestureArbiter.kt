package com.example.xiaofucamera.data.map

/**
 * 小地图面板的手势仲裁（r50 用户裁定，含当天追加的语义修正）：
 *
 * | 手势 | 结果 |
 * |---|---|
 * | **长按面板**（按住不动约 350ms）→ 后续移动 | **拖移面板**（挪整个小地图在屏幕上的位置） |
 * | **按下后有位移**（无论快慢、无论按多久） | **拖动地图内容**（框内平移） |
 * | **轻点**（没位移、没长按） | 进全屏地图 |
 * | **落第二指** | **捏合缩放**框内地图 |
 *
 * 四者互斥，一次触摸只走一条，**没有 NONE 分支**（"移动过头什么都不做"已被废除：
 * 有位移就是拖地图）。
 *
 * ## 为什么要有这个类
 *
 * Compose 自带的 `clickable` 只知道轻点，`detectTransformGestures` 一有位移就回调 `pan`，
 * 两者叠在一起会互相抢：想拖面板却把地图拖走了、想拖地图却跳进了大地图。
 * 把判定抽成纯 Kotlin 状态机（时间戳由调用方传入，不读系统时钟）之后，
 * 单测可以逐帧驱动、精确钉住"哪一刻算长按""抬起时算哪条路径"。
 *
 * ## 判别口径（关键）
 *
 * **位移优先于时间**：只要位移超过 [tapSlopPx]，一律判"拖地图"，与按了多久无关——
 * 这是用户明确要求的"无论快慢、无论按多久"。所以长按只在**手指基本没动**时才成立：
 * 位移一旦超容差，[onMove] 会先把路径锁定成 [Path.MAP_PAN]，[tick] 也就不再动作
 * （它只在 [Path.PENDING] 上改判）。反过来，一旦 [Path.PANEL_DRAG] 成立，
 * 之后的位移全部归面板，**不会**再被改判成拖地图。
 *
 * 只有 16ms 量级的边界模糊：手指恰好卡在长按阈值那一帧开始移动，而 ticker 还没推进，
 * 会判成拖地图。人手无法稳定复现，不做额外处理。
 *
 * @param longPressMs 长按确认时长。裁定给的是"约 300~400ms"，取 [LONG_PRESS_MS]=350
 *   （Compose 默认的 `viewConfiguration.longPressTimeoutMillis` 是 500ms，太慢，
 *   现场戴手套按下去到抬手常常只有 400ms 左右）
 * @param tapSlopPx 轻点容差（像素）。位移超过它就不再是轻点。调用方按密度换算后传入
 */
class ThumbGestureArbiter(
    private val longPressMs: Long = LONG_PRESS_MS,
    private val tapSlopPx: Float = DEFAULT_TAP_SLOP_PX
) {

    /** 本次触摸当前落在哪条路径上（全部是终态，一经判定不再改判）。 */
    enum class Path {
        /** 还没有手指按下。 */
        IDLE,

        /** 手指已按下，尚未确认长按，也还没有位移/第二指——轻点、拖地图、拖面板都还可能。 */
        PENDING,

        /** 位移已超容差：本次触摸归"拖动地图内容"。 */
        MAP_PAN,

        /** 长按已确认（按住不动够久）：本次触摸的后续移动全部归"拖移面板"。 */
        PANEL_DRAG,

        /** 双指（或更多）：本次触摸归捏合缩放。 */
        PINCH
    }

    /** 抬手时对本手势的最终判定。 */
    enum class UpResult {
        /** 轻点 → 进大地图。 */
        TAP,

        /** 拖动地图内容结束（不许再触发进大地图）。 */
        MAP_PAN,

        /** 拖移面板结束（不许再触发进大地图）。 */
        PANEL_DRAG,

        /** 捏合结束（不许再触发进大地图）。 */
        PINCH
    }

    var path: Path = Path.IDLE
        private set

    private var downAtMs: Long = 0L
    private var maxMovedPx: Float = 0f

    /** 按下时调用一次。重置本手势的全部状态。 */
    fun onDown(timeMs: Long) {
        path = Path.PENDING
        downAtMs = timeMs
        maxMovedPx = 0f
    }

    /**
     * 每次收到事件时告知当前按下的手指数（含本次）。≥2 立即进入 [Path.PINCH]。
     *
     * 只有 `PENDING` 才改判：已经在拖面板/拖地图时再落下第二根手指，不该突然变成缩放
     * （画面正被手指带着走，中途改语义只会让画面跳）。
     */
    fun onPointerCount(count: Int) {
        if (count >= 2 && path == Path.PENDING) path = Path.PINCH
    }

    /**
     * 更新"离按下点最远时走了多远"（像素）。
     *
     * 只记最大值而不是末值：手指先甩出去 200px 再拉回来，仍然不是轻点。
     * 超过容差立即判 [Path.MAP_PAN]——**不看时间**，这是"位移优先"的落点。
     */
    fun onMove(distancePx: Float) {
        if (distancePx > maxMovedPx) maxMovedPx = distancePx
        if (path == Path.PENDING && maxMovedPx > tapSlopPx) path = Path.MAP_PAN
    }

    /**
     * 由外部定时器驱动（Compose 里是每 16ms 一次的 ticker）：到点 → [Path.PANEL_DRAG]。
     *
     * `AwaitPointerEventScope` 里不能 `withTimeout`，而手指静止时又没有事件可等，
     * 所以"按住够久"必须由外部时钟推进——这也是本类时间全部由参数传入的原因。
     *
     * 只判时间不判位移：`path == PENDING` 本身已经蕴含"没有超容差的位移、也没有第二根手指"
     * （这两个事实各自会把路径改成 [Path.MAP_PAN] / [Path.PINCH]，且都是终态）。
     */
    fun tick(timeMs: Long): Path {
        if (path == Path.PENDING && timeMs - downAtMs >= longPressMs) {
            path = Path.PANEL_DRAG
        }
        return path
    }

    /**
     * 抬手时调用一次，给出最终判定（互斥，永不返回两条）。
     *
     * `PENDING` 分支的 `heldMs` 判断是兜底：ticker 可能晚一帧没推进，
     * 但"按满 350ms 再松手"绝不该被当成轻点而跳进大地图。
     *
     * @return null 只在 [Path.IDLE]（没有按下就抬手，理论上不会走到）出现
     */
    fun onUp(timeMs: Long): UpResult? = when (path) {
        Path.PENDING ->
            if (timeMs - downAtMs < longPressMs) UpResult.TAP else UpResult.PANEL_DRAG
        Path.MAP_PAN -> UpResult.MAP_PAN
        Path.PANEL_DRAG -> UpResult.PANEL_DRAG
        Path.PINCH -> UpResult.PINCH
        Path.IDLE -> null
    }

    companion object {
        /** 长按确认时长（裁定 300~400ms 取中值，见类注释）。 */
        const val LONG_PRESS_MS: Long = 350L

        /** 轻点容差：8dp。外业戴手套按下去常有 3~5px 抖动，再小会把轻点判成"移动"。 */
        const val TAP_SLOP_DP: Float = 8f

        /** 无密度信息时（单测）的默认容差：按 2 倍密度折算 8dp。 */
        const val DEFAULT_TAP_SLOP_PX: Float = 16f
    }
}
