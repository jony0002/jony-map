package com.example.xiaofucamera.core.ar

import kotlin.math.abs
import kotlin.math.hypot

/**
 * 渲染侧的**跳变冻结守卫**（原 v0.4.1 / P1「解冻守卫」；V1.5-004 / P0-1 改造触发判据，Q7）。
 *
 * ## 本轮改了什么（12-15 评审 Q7）
 *
 * 旧触发要求「解冻证据」（冻结间隔 ≥5s 或连续 3 帧同坐标）**且**（跳变 >5m 或 acc>15m）。
 * 12-15 现场与 R24/R28 证明：真正伤现场的是**单次位置跳变**（切页重建首帧一次性放行 9.9m、
 * 断流复解跳），等解冻证据往往等不到，画面已经跳了。本轮改为：
 *
 * - **触发**：新解与**上个好位置**（会话级 [GoodPositionCache]）的水平距离 >
 *   [jumpThresholdM]（= `max(2 × 当前误差, 5.0m)`），**或** 当前帧 `acc` 非有限 / >15m；
 * - 不再要求解冻证据前置；单次跳变即冻结。
 * - **动作**：位置钉在**上个好位置**（缓存），本帧不进估计器；图斑照画、标灰「冻结中·仅供参考」。
 * - **解除**（硬切，不做插值；完整插值留 P1-4）：
 *   1. `near`：新解回到冻结基准附近（距离 ≤ 阈值）且 acc 合格；
 *   2. `settled`：连续 2 帧互距 ≤3m 且 acc ≤30m（显示级）；
 *   3. `timeout`：30s 兜底，不把画面焊死。
 *
 * 守卫实例由 ViewModel 的 [ArSession] 持有（会话级），切页/组合重建**不丢**缓存；
 * 回页首帧以缓存为基准判定，不再一次性放行残差（R24 收口）。
 */
class ThawRenderGuard(
    private val minJumpM: Double = MIN_JUMP_M,
    private val jumpAccFactor: Double = JUMP_ACC_FACTOR,
    private val maxAccuracyM: Double = ArOriginGate.MAX_ACCURACY_M,
    private val settleFrames: Int = SETTLE_FRAMES,
    private val settleRadiusM: Double = SETTLE_RADIUS_M,
    private val maxHoldMillis: Long = MAX_HOLD_MILLIS
) {

    /** 一帧的判定结果（渲染层照此决定"要不要跳过估计器"）。 */
    data class Decision(
        /** 是否应冻结渲染（`true` = 本帧不进估计器）。 */
        val hold: Boolean = false,
        /** 本帧刚刚进入冻结。 */
        val entered: Boolean = false,
        /** 本帧刚刚解除冻结。 */
        val released: Boolean = false,
        /** 触发时的跳变量（米）；`NaN` = 本帧没有跳变事件。 */
        val jumpM: Double = Double.NaN,
        /** 本次触发使用的阈值（米）；`NaN` = 无跳变事件。 */
        val thresholdM: Double = Double.NaN,
        /** 已冻结时长（毫秒）；未冻结为 0。 */
        val heldForMillis: Long = 0L,
        /** 解除原因：`near`（回到冻结解附近）/ `settled`（新位置自洽）/ `timeout`（超时兜底）/ `""`。 */
        val releaseReason: String = ""
    )

    /** 上个好位置缓存（会话级；冻结期间不更新）。 */
    private val cache = GoodPositionCache()

    /** 冻结基准 = 进入冻结那一刻的缓存快照。 */
    private var frozenLon = Double.NaN
    private var frozenLat = Double.NaN
    private var frozenAcc = Double.NaN

    private var holding = false
    private var holdStartMillis = 0L
    /** 冻结解除的候选锚点（新簇的上一帧）。 */
    private var settleLon = Double.NaN
    private var settleLat = Double.NaN
    private var settleCount = 0

    /** 当前是否处于冻结。 */
    val isHolding: Boolean get() = holding

    /** 是否已有缓存位置（会话级；用于区分"首次/重启"与"切页重建"）。 */
    val hasCachedPosition: Boolean get() = cache.hasFix

    val hasFrozenFix: Boolean get() = frozenLon.isFinite() && frozenLat.isFinite()

    /** 冻结基准经度（度）；无基准时 `NaN`。 */
    val frozenLonDeg: Double get() = frozenLon

    /** 冻结基准纬度（度）；无基准时 `NaN`。 */
    val frozenLatDeg: Double get() = frozenLat

    /** 冻结基准精度（米）；未知时 `NaN`。 */
    val frozenAccuracyM: Double get() = frozenAcc

    /**
     * 跳变阈值：`max(2 × 当前误差, 5.0m)`。
     * 精度差时自然放宽（2×acc），精度好时 5m 保底防误触发。
     */
    fun jumpThresholdM(accuracyM: Double): Double {
        val acc = if (accuracyM.isFinite() && accuracyM > 0.0) accuracyM else 0.0
        return maxOf(minJumpM, jumpAccFactor * acc)
    }

    private fun badAccuracy(accuracyM: Double): Boolean =
        !accuracyM.isFinite() || accuracyM <= 0.0 || accuracyM > maxAccuracyM

    /**
     * 喂一帧（每个新定位一次，用 `Location.time` 去重）。
     *
     * @param accuracyM 该帧水平精度；`NaN`/非有限按"不可信"处理
     * @param nowElapsedMillis 单调时钟（`SystemClock.elapsedRealtime`），⛔ 不要用墙钟
     */
    fun onFrame(
        lonDeg: Double,
        latDeg: Double,
        accuracyM: Double,
        nowElapsedMillis: Long
    ): Decision {
        if (!lonDeg.isFinite() || !latDeg.isFinite()) return currentDecision()

        val good = cache.current
        if (good == null) {
            // 无缓存首帧：坏精度不进缓存；好解接受并写入缓存（行为同现状，不承诺改进）
            if (badAccuracy(accuracyM)) return Decision(hold = false)
            cache.accept(lonDeg, latDeg, accuracyM, nowElapsedMillis)
            return Decision(hold = false)
        }

        if (holding) {
            return advanceHolding(lonDeg, latDeg, accuracyM, nowElapsedMillis)
        }

        val jump = horizontalDistanceMeters(good.lonDeg, good.latDeg, lonDeg, latDeg)
        val threshold = jumpThresholdM(accuracyM)
        val badAcc = badAccuracy(accuracyM)

        if (jump > threshold || badAcc) {
            // 进入冻结：钉在上个好位置（缓存），本帧不上屏
            holding = true
            holdStartMillis = nowElapsedMillis
            frozenLon = good.lonDeg
            frozenLat = good.latDeg
            frozenAcc = good.accuracyM
            settleLon = lonDeg
            settleLat = latDeg
            settleCount = 0
            return Decision(
                hold = true,
                entered = true,
                jumpM = jump,
                thresholdM = threshold,
                heldForMillis = 0L
            )
        }

        // 正常更新：刷新上个好位置
        cache.accept(lonDeg, latDeg, accuracyM, nowElapsedMillis)
        return currentDecision()
    }

    /** 冻结中：判断本帧能不能解除（硬切，不插值）。 */
    private fun advanceHolding(
        lonDeg: Double,
        latDeg: Double,
        accuracyM: Double,
        nowElapsedMillis: Long
    ): Decision {
        val heldFor = (nowElapsedMillis - holdStartMillis).coerceAtLeast(0L)
        val accOk = accuracyM.isFinite() && accuracyM > 0.0 && accuracyM <= maxAccuracyM
        val displayAccOk = accuracyM.isFinite() && accuracyM > 0.0 &&
            accuracyM <= DisplayQualityGate.DISPLAY_MAX_ACCURACY_M
        val toFrozen = horizontalDistanceMeters(frozenLon, frozenLat, lonDeg, latDeg)
        val toSettle = horizontalDistanceMeters(settleLon, settleLat, lonDeg, latDeg)
        val threshold = jumpThresholdM(accuracyM)

        // 出口 1：回到冻结基准附近（正常收敛）
        if (accOk && toFrozen.isFinite() && toFrozen <= threshold) {
            release(lonDeg, latDeg, accuracyM, nowElapsedMillis)
            return Decision(
                hold = false, released = true, jumpM = toFrozen, thresholdM = threshold,
                heldForMillis = heldFor, releaseReason = "near"
            )
        }
        // 出口 2：新位置自洽（真走开了：连续 2 帧互距 ≤3m 且显示级精度合格）→ 硬切
        if (displayAccOk && toSettle.isFinite() && toSettle <= settleRadiusM) {
            settleCount++
        } else {
            settleCount = 0
        }
        settleLon = lonDeg
        settleLat = latDeg
        if (displayAccOk && settleCount >= settleFrames) {
            release(lonDeg, latDeg, accuracyM, nowElapsedMillis)
            return Decision(
                hold = false, released = true, jumpM = toFrozen, thresholdM = threshold,
                heldForMillis = heldFor, releaseReason = "settled"
            )
        }
        // 出口 3：超时兜底（宁可放行也不把画面焊死）
        if (heldFor >= maxHoldMillis) {
            release(lonDeg, latDeg, accuracyM, nowElapsedMillis)
            return Decision(
                hold = false, released = true, jumpM = toFrozen, thresholdM = threshold,
                heldForMillis = heldFor, releaseReason = "timeout"
            )
        }
        return Decision(hold = true, heldForMillis = heldFor)
    }

    private fun release(lonDeg: Double, latDeg: Double, accuracyM: Double, nowElapsedMillis: Long) {
        holding = false
        settleCount = 0
        cache.accept(lonDeg, latDeg, accuracyM, nowElapsedMillis)
    }

    private fun currentDecision(): Decision = Decision(hold = holding)

    /** 清空全部状态（进程重置/测试；换原点不调用——缓存是绝对坐标，保留）。 */
    fun reset() {
        cache.clear()
        frozenLon = Double.NaN
        frozenLat = Double.NaN
        frozenAcc = Double.NaN
        holding = false
        holdStartMillis = 0L
        settleLon = Double.NaN
        settleLat = Double.NaN
        settleCount = 0
    }

    companion object {

        /** 跳变阈值保底（米）：与 [ThawCheck.MAX_JUMP_M] 同源。 */
        const val MIN_JUMP_M: Double = ThawCheck.MAX_JUMP_M

        /** 跳变阈值 = max(2 × acc, 5m)。 */
        const val JUMP_ACC_FACTOR: Double = 2.0

        /** 旧名保留（兼容日志/引用）；新判据见 [MIN_JUMP_M]。 */
        const val DEFAULT_MAX_JUMP_M: Double = MIN_JUMP_M

        /** 新簇自洽所需的连续帧数（彼此相距 ≤ [SETTLE_RADIUS_M]）。 */
        const val SETTLE_FRAMES: Int = 2

        /** 新簇自洽的半径（米）：2 秒一帧的步行位移上限约 3m。 */
        const val SETTLE_RADIUS_M: Double = 3.0

        /** 冻结兜底上限（毫秒）：超过就放行并打日志，不把画面焊死。 */
        const val MAX_HOLD_MILLIS: Long = 30_000L

        private const val EARTH_RADIUS_M: Double = 6_371_000.0

        /** 两点水平距离（米，等距圆柱近似，10km 内误差 <0.1%）。 */
        internal fun horizontalDistanceMeters(
            lon1: Double,
            lat1: Double,
            lon2: Double,
            lat2: Double
        ): Double {
            if (!lon1.isFinite() || !lat1.isFinite() || !lon2.isFinite() || !lat2.isFinite()) {
                return Double.NaN
            }
            val meanLatRad = Math.toRadians((lat1 + lat2) / 2.0)
            val dx = Math.toRadians(lon2 - lon1) * EARTH_RADIUS_M * Math.cos(meanLatRad)
            val dy = Math.toRadians(lat2 - lat1) * EARTH_RADIUS_M
            return hypot(dx, dy)
        }
    }
}
