package com.example.xiaofucamera.core.ar

import kotlin.math.abs

/**
 * 0.7.0（V1.5-001）：行走对齐检测器 —— 用行走时的 GNSS 轨迹航向建立陀螺**首次**对齐。
 *
 * ## 为什么需要它（R5 根因的正面修复）
 *
 * R5 定性（0.6.2 注记）：`gnss_heading_deg` 的唯一赋值点是
 * [com.example.xiaofucamera.core.GameRotationSource.setHeadingOffset]，
 * 而它的调用者只有"一键对齐（磁罗盘定基准）"与"已对齐后的漂移校偏"——
 * **"走一段直线自动把基准定下来"这条路径从来没接线**。两趟外业全程 MAGNETIC、
 * 对齐事件零次，两列全空就是这个缺口的表现，不是写入 bug。
 *
 * 本类补上这条路径：行走时用 GNSS 轨迹的首末连线方位角作为真北参考，
 * 与陀螺原始方位角相减得到对齐偏移。
 *
 * ## 分工（与 [GyroDriftTracker] 同一纪律）
 *
 * 本类**只算不动**：解出偏移交出去，由 ViewModel 决定是否写回
 * `GameRotationSource`（那里才知道当前模式、是否已对齐、是否在拍照）。
 *
 * ## 判据（常量全部可调、单测钉死）
 *
 * - **步行速度区间** `[0.6, 3.0] m/s`：太慢 = 站着（GNSS 航向无意义），太快 = 车/骑（不是外业步态）
 * - **精度 ≤15m**：坏解航向不可信
 * - **最短路径 8m + 至少 4 个解**：2s 定位间隔下 ≈ 12s 步行，样本足才敢定基准
 * - **直度**：累计路程 ≤ 首末连线 ×1.5（S 形路径的"平均方向"谁都没走过）
 * - **与 GNSS course 一致性**（有 course 时）：轨迹方位与 device course 差 ≤35°
 * - **单步 >50m = 瞬移**（基站切换/跳变）→ 整段作废重开
 * - **超时 40s** 强制收段：太久之前的点和现在的陀螺零点未必可比
 *
 * 纯 JVM，无 Android 依赖。
 */
class WalkAlignmentDetector(
    /** 最少解数（不含开段点）。 */
    private val minSamples: Int = 4,
    /** 最短路径（米）。 */
    private val minPathM: Double = 8.0,
    /** 步行速度下限（m/s）。 */
    private val minSpeedMps: Double = 0.6,
    /** 步行速度上限（m/s）。 */
    private val maxSpeedMps: Double = 3.0,
    /** 精度上限（米）。 */
    private val maxAccuracyM: Double = 15.0,
    /** 首末连线与累计路程的最大比值（直度）。 */
    private val maxPathToChordRatio: Double = 1.5,
    /** 轨迹方位与 GNSS course 的最大夹角（度）。 */
    private val maxCourseSpreadDeg: Double = 35.0,
    /** 一段最长时长（毫秒）。 */
    private val maxDurationMillis: Long = 40_000L
) {

    /** 一次定位观测。 */
    data class Fix(
        val latDeg: Double,
        val lonDeg: Double,
        val timeMillis: Long,
        val speedMps: Double,
        /** 定位自带行进航向（度）；`NaN` = 该解没有航向（仍可用轨迹方位） */
        val courseDeg: Double,
        val accuracyM: Double
    )

    /**
     * 对齐解。
     *
     * @property offsetDeg 要写入 `GameRotationSource` 的偏移（度，`(−180,180]`）
     * @property gnssHeadingDeg 本次使用的轨迹方位（度，真北）——写进 CSV 的 `gnss_heading_deg`
     * @property pathM 累计路程（米）
     * @property samples 参与解算的解数
     */
    data class Decision(
        val offsetDeg: Double,
        val gnssHeadingDeg: Double,
        val pathM: Double,
        val samples: Int,
        val durationMillis: Long
    )

    // ---- 当前段 ----
    private var anchorLat = Double.NaN
    private var anchorLon = Double.NaN
    private var anchorTime = 0L
    private var lastLat = Double.NaN
    private var lastLon = Double.NaN
    private var lastTime = 0L
    private var pathM = 0.0
    private var samples = 0

    /** 当前段累计路程（米），供 UI 进度提示。 */
    val currentPathM: Double get() = pathM

    /** 段是否已开。 */
    val tracking: Boolean get() = !anchorLat.isNaN()

    fun reset() {
        anchorLat = Double.NaN
        anchorLon = Double.NaN
        anchorTime = 0L
        lastLat = Double.NaN
        lastLon = Double.NaN
        lastTime = 0L
        pathM = 0.0
        samples = 0
    }

    /**
     * 喂一个定位解。
     *
     * @param gyroRawDeg 当前陀螺**原始**方位角（相对零点，未加对齐偏移）；非有限值直接忽略
     * @return 攒够且合格 → 对齐解（**只出一次**，内部自动 reset）；否则 `null`
     */
    fun onFix(fix: Fix, gyroRawDeg: Double): Decision? {
        if (!fix.latDeg.isFinite() || !fix.lonDeg.isFinite()) return null
        if (!gyroRawDeg.isFinite()) return null

        // 站着不动 → 段作废：没有位移就没有方向
        val walking = fix.speedMps.isFinite() &&
            fix.speedMps in minSpeedMps..maxSpeedMps
        if (!walking) {
            reset()
            return null
        }
        // 坏解 → 段作废：航向不可信
        if (!fix.accuracyM.isFinite() || fix.accuracyM > maxAccuracyM) {
            reset()
            return null
        }

        // 开段
        if (anchorLat.isNaN()) {
            anchorLat = fix.latDeg
            anchorLon = fix.lonDeg
            anchorTime = fix.timeMillis
            lastLat = fix.latDeg
            lastLon = fix.lonDeg
            lastTime = fix.timeMillis
            pathM = 0.0
            samples = 0
            return null
        }

        val stepM = GeoMath.horizontalDistanceMeters(lastLon, lastLat, fix.lonDeg, fix.latDeg)
        // 瞬移（基站切换/跳变）→ 整段作废，以当前点重开
        if (!stepM.isFinite() || stepM > MAX_STEP_M) {
            reset()
            return null
        }

        pathM += stepM
        lastLat = fix.latDeg
        lastLon = fix.lonDeg
        lastTime = fix.timeMillis
        samples++

        val duration = fix.timeMillis - anchorTime
        if (duration < 0L) {
            reset()
            return null
        }

        val chordM = GeoMath.horizontalDistanceMeters(anchorLon, anchorLat, fix.lonDeg, fix.latDeg)
        val enough = samples >= minSamples && chordM >= minPathM
        // 未攒够：等下一个解（超时才作废）
        if (!enough) {
            if (duration > maxDurationMillis) reset()
            return null
        }

        // 直度：走过去的路不应比首末连线长太多
        if (pathM > chordM * maxPathToChordRatio) {
            reset()
            return null
        }

        val trackBearing = GeoMath.bearingDegrees(anchorLon, anchorLat, fix.lonDeg, fix.latDeg)
        if (!trackBearing.isFinite()) {
            reset()
            return null
        }

        // 有 GNSS course 时必须与轨迹方位一致（两路互相印证，单路不采信）
        if (fix.courseDeg.isFinite()) {
            val gap = abs(GameRotationMath.normalizeSigned(fix.courseDeg - trackBearing))
            if (gap > maxCourseSpreadDeg) {
                reset()
                return null
            }
        }

        val offset = GameRotationMath.alignmentOffset(gyroRawDeg, trackBearing)
        // 先取值再清零：reset() 会把累计字段抹掉，报告必须用清零前的副本
        val decision = if (offset == null || !offset.isFinite()) {
            null
        } else {
            Decision(
                offsetDeg = offset,
                gnssHeadingDeg = trackBearing,
                pathM = pathM,
                samples = samples,
                durationMillis = duration
            )
        }
        reset()
        return decision
    }

    companion object {
        /** 单步位移上限（米）：超过即视为定位瞬移。 */
        const val MAX_STEP_M: Double = 50.0
    }
}
