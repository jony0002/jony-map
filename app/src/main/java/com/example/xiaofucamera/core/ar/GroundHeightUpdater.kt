package com.example.xiaofucamera.core.ar

import kotlin.math.abs

/**
 * 地面高度（由 GPS 海拔推得）的**死区 + 慢更新**闸门（纯 JVM，零 Android 依赖）。
 *
 * ## 治什么
 *
 * 投影里的地平面是 `相机高程 − 有效机高`。民用 GPS 的**垂直**误差常有 3~10m，
 * 而且是**跳变式**的（定位源从网络切到 GPS、多路径变化），不是平滑噪声。
 * 若每帧都跟着它走，画面会在两帧之间整体上下平移 3m——现场看到的正是
 * "环突然整体抬高/沉下去"。
 *
 * ## 参考项目的口径（本类的两个常量逐条可对）
 *
 * vSite `GnssHeightCorrector`：
 * - `HEIGHT_UPDATE_THRESHOLD_METERS = 2` → 本类 [HEIGHT_DEADBAND_M]
 * - `HEIGHT_UPDATE_INTERVAL_WHEN_WALK_SECONDS = 3` → 本类 [HEIGHT_MIN_INTERVAL_MILLIS]
 * - `PositionCorrectionMode{Stay, Always, Hybrid}` → 本类 `walking` 参数（站着不动 = Stay）
 *
 * Trimble 侧是同思路的另一半：`MinMoveDistance`（没走动就不更新对齐）+
 * `ArTiltCorrectionJumpFactor`（跳变抑制）。两家都不做"低通滤波"——低通会引入滞后，
 * 而且把跳变抹成缓慢漂移后现场更难判读；**死区 + 限频**才是它们的做法。
 *
 * ## 三条规则
 *
 * 1. **首值立即采纳**：没有基准时不该有死区，否则前 2m 一直是 0 海拔。
 * 2. **站着不动不更新**：`walking == false` 时直接返回旧值（`Stay` 模式）。
 * 3. **走动时最快 3 秒一次，且变化 ≤ 2m 不动**：既挡住"每帧跳"，也挡住"一步一抖"。
 *
 * 代价必须说清：上/下坡时地面会**滞后最多 2m**。这比"每帧跳 3m"好得多——
 * 滞后是稳定可预期的，现场会把它当成"坡度"，而跳变会被判成"投影坏了"。
 */
class GroundHeightUpdater(
    /** 死区（米）：变化小于它就不更新。 */
    private val deadbandM: Double = HEIGHT_DEADBAND_M,
    /** 最小更新间隔（毫秒）：走动时最快多久更新一次。 */
    private val minIntervalMillis: Long = HEIGHT_MIN_INTERVAL_MILLIS
) {

    private var adoptedAltM: Double = Double.NaN

    private var lastUpdateMillis: Long = 0L

    /** 已采纳的地面基准海拔（米）；`NaN` = 还没采到。 */
    val currentAltM: Double get() = adoptedAltM

    /** 被死区/限频挡掉的次数（日志与单测用）。 */
    var heldCount: Int = 0
        private set

    /** 因"变化超过死区"而真正更新过几次（诊断上坡滞后用）。 */
    var adoptedCount: Int = 0
        private set

    fun reset() {
        adoptedAltM = Double.NaN
        lastUpdateMillis = 0L
        heldCount = 0
        adoptedCount = 0
    }

    /**
     * 喂一帧相机海拔，返回**应当用于投影**的高度。
     *
     * @param cameraAltM 本帧相机海拔（米）
     * @param walking 是否在走动（`false` → 冻结，等同 vSite 的 `Stay` 模式）
     * @param nowMillis 当前时刻（`SystemClock.elapsedRealtime()`）
     */
    fun update(cameraAltM: Double, walking: Boolean, nowMillis: Long): Double {
        if (!cameraAltM.isFinite()) return adoptedAltM
        if (!adoptedAltM.isFinite()) {
            // 首值立即采纳：没有基准时有死区等于把海拔当 0
            adoptedAltM = cameraAltM
            lastUpdateMillis = nowMillis
            adoptedCount = 1
            return adoptedAltM
        }
        if (!walking) {
            heldCount++
            return adoptedAltM
        }
        if (nowMillis - lastUpdateMillis < minIntervalMillis) {
            heldCount++
            return adoptedAltM
        }
        lastUpdateMillis = nowMillis
        val delta = cameraAltM - adoptedAltM
        if (abs(delta) < deadbandM) {
            heldCount++
            return adoptedAltM
        }
        adoptedAltM = cameraAltM
        adoptedCount++
        return adoptedAltM
    }

    companion object {

        /** 死区（米）——vSite `HEIGHT_UPDATE_THRESHOLD_METERS`。 */
        const val HEIGHT_DEADBAND_M: Double = 2.0

        /** 最小更新间隔（毫秒）——vSite `HEIGHT_UPDATE_INTERVAL_WHEN_WALK_SECONDS = 3`。 */
        const val HEIGHT_MIN_INTERVAL_MILLIS: Long = 3_000L

        /**
         * 判定"在走动"的速度阈值（米/秒）——与 [WalkDirectionCalibrator.STATIC_SPEED_MPS] 同源。
         *
         * 刻意复用同一个数：静止判定在全工程只该有一个口径，
         * 否则会出现"校准认为在走、高度认为没走"的分裂。
         */
        const val WALKING_SPEED_MPS: Double = WalkDirectionCalibrator.STATIC_SPEED_MPS
    }
}
