package com.example.xiaofucamera.core.ar

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 平滑后的姿态（度）。
 *
 * 与 [CameraPose] 的差别：这里**只承载角度**，位置与高程由调用方另行提供
 * （位置用原始 GPS，不参与平滑——GPS 平滑会引入滞后，而定位误差本身是低频的）。
 */
data class SmoothedPose(
    val azimuthDeg: Double,
    val pitchDeg: Double,
    val rollDeg: Double
)

/**
 * 姿态平滑器。
 *
 * ## 为什么不用滑动平均
 *
 * 1. **滞后**：窗口 10 帧（≈330ms）会在转动时造成明显拖影，手持转 90° 时图斑"跟不上手"；
 * 2. **环形灾难**：直接对 359° 与 1° 求平均会得到 180°——图斑瞬间跳到正后方。
 *
 * ## 采用方案：自适应一阶低通 + 环形双分量
 *
 * ```
 * yaw :  s ← α·sin(yaw) + (1−α)·s    ;  c ← α·cos(yaw) + (1−α)·c
 *        yaw_out = atan2(s, c)
 * roll:  同上（roll 也是环形量，−180~+180）
 * pitch: p ← α·pitch + (1−α)·p        （线性量，−90~+90）
 * ```
 *
 * 用单位向量 (sin,cos) 表示角度，两个"跨越 0/360"的读数在向量空间是相邻的，
 * 加权后取 atan2 天然正确——这是处理环形量的标准做法，不是近似。
 *
 * ## 自适应系数
 *
 * ```
 * ω = |Δyaw| / dt          （度/秒）
 * α = clamp(minAlpha + (ω/ω_fast)·(maxAlpha−minAlpha), minAlpha, maxAlpha)
 * ```
 *
 * - 静止（ω≈0）→ α≈[minAlpha]：强平滑，图斑边缘不抖；
 * - 快速转动（ω≥[fastTurnDegPerSec]）→ α≈[maxAlpha]：弱平滑，跟手。
 *
 * **默认值是起点，必须真机调**。调参判据：静止时图斑边缘抖动 < 2px；
 * 以 90°/s 转动时方位滞后 < 5°。
 *
 * ## 线程与生命周期
 *
 * 非线程安全（有可变状态），按「渲染循环单线程持有」使用。
 * 页面切走 / 暂停叠加时调 [reset]，避免旧姿态残留导致回页第一帧跳变。
 *
 * @param minAlpha 静止时的平滑系数（越小越稳、越迟钝）
 * @param maxAlpha 快速转动时的平滑系数（越大越跟手、越抖）
 * @param fastTurnDegPerSec 视为「快速转动」的角速度阈值（度/秒）
 */
class PoseSmoother(
    private val minAlpha: Double = DEFAULT_MIN_ALPHA,
    private val maxAlpha: Double = DEFAULT_MAX_ALPHA,
    private val fastTurnDegPerSec: Double = DEFAULT_FAST_TURN_DEG_PER_SEC
) {

    private var hasPrevious = false

    // 环形量的双分量状态（单位向量，模长≈1）
    private var sinYaw = 0.0
    private var cosYaw = 1.0
    private var sinRoll = 0.0
    private var cosRoll = 1.0

    // 线性量
    private var pitch = 0.0

    // 上一帧原始值（算角速度用）
    private var lastAzimuth = 0.0
    private var lastPitch = 0.0
    private var lastRoll = 0.0

    /** 上一帧实际使用的 α（供调试面板显示，便于真机调参）。 */
    var lastAlpha: Double = minAlpha
        private set

    /** 上一帧是否走了「旋转跳变直接贴合」（诊断用）。 */
    var snapped: Boolean = false
        private set

    /** 清空状态：下一次 [update] 视为首帧，直接吸附不做平滑。 */
    fun reset() {
        hasPrevious = false
    }

    /**
     * 喂入一帧原始姿态，取出平滑后姿态。
     *
     * @param azimuthDeg 罗盘方位角（度，任意范围，内部归一）
     * @param pitchDeg 俯角（度，与 [CameraPose.pitchDeg] 同口径）
     * @param rollDeg 横滚（度，任意范围，内部归一）
     * @param dtSeconds 距上一帧间隔；≤0 或首帧 → 直接吸附
     * @return 平滑后姿态（azimuth 归一化到 [0,360)）
     */
    fun update(
        azimuthDeg: Double,
        pitchDeg: Double,
        rollDeg: Double,
        dtSeconds: Double
    ): SmoothedPose {
        val az = normalize360(azimuthDeg)

        if (!hasPrevious || dtSeconds <= 0.0 || !dtSeconds.isFinite()) {
            // 首帧：吸附，避免"从 0 平滑到真实值"的甩镜
            sinYaw = sin(Math.toRadians(az))
            cosYaw = cos(Math.toRadians(az))
            sinRoll = sin(Math.toRadians(rollDeg))
            cosRoll = cos(Math.toRadians(rollDeg))
            pitch = pitchDeg
            lastAzimuth = az
            lastPitch = pitchDeg
            lastRoll = rollDeg
            hasPrevious = true
            lastAlpha = maxAlpha
            return SmoothedPose(az, pitchDeg, normalizeSigned(rollDeg))
        }

        val deltaYaw = shortestDeltaDeg(lastAzimuth, az)

        // ---- 旋转跳变豁免（v0.2.9 / 任务 7.4）----
        // 出处：recovered `SmoothedAlignment.CalculateTransform` 反编译
        // （`tem/research/decomp/03_SmoothedAlignment__CalculateTransform.c:1408`）：
        //     if ( vabdd_f64(previousRotation, currentRotation) >= 0.5 )  → 直接贴合
        // 0.5 rad ≈ 28.6°。语义是"这不是转动，是参考系跳了"（VIO 重定位 / 陀螺重新注册），
        // 此时平滑只会把一次真实跳变抹成一段缓慢的甩镜，现场看到"环慢慢滑过去"，
        // 比直接跳更容易误判成投影坏了。
        if (abs(deltaYaw) >= SNAP_ROTATION_RAD * 180.0 / Math.PI) {
            sinYaw = sin(Math.toRadians(az))
            cosYaw = cos(Math.toRadians(az))
            sinRoll = sin(Math.toRadians(rollDeg))
            cosRoll = cos(Math.toRadians(rollDeg))
            pitch = pitchDeg
            lastAzimuth = az
            lastPitch = pitchDeg
            lastRoll = rollDeg
            lastAlpha = 1.0
            snapped = true
            return SmoothedPose(az, pitchDeg, normalizeSigned(rollDeg))
        }
        snapped = false

        val angularRate = abs(deltaYaw) / dtSeconds
        val alpha = alphaFor(angularRate)
        lastAlpha = alpha

        val sinAz = sin(Math.toRadians(az))
        val cosAz = cos(Math.toRadians(az))
        sinYaw = alpha * sinAz + (1.0 - alpha) * sinYaw
        cosYaw = alpha * cosAz + (1.0 - alpha) * cosYaw

        val sinR = sin(Math.toRadians(rollDeg))
        val cosR = cos(Math.toRadians(rollDeg))
        sinRoll = alpha * sinR + (1.0 - alpha) * sinRoll
        cosRoll = alpha * cosR + (1.0 - alpha) * cosRoll

        pitch = alpha * pitchDeg + (1.0 - alpha) * pitch

        lastAzimuth = az
        lastPitch = pitchDeg
        lastRoll = rollDeg

        return SmoothedPose(
            azimuthDeg = normalize360(Math.toDegrees(atan2(sinYaw, cosYaw))),
            pitchDeg = pitch,
            rollDeg = normalizeSigned(Math.toDegrees(atan2(sinRoll, cosRoll)))
        )
    }

    private fun alphaFor(rateDegPerSec: Double): Double {
        if (fastTurnDegPerSec <= 0.0) return maxAlpha
        val ratio = (rateDegPerSec / fastTurnDegPerSec).coerceIn(0.0, 1.0)
        return (minAlpha + ratio * (maxAlpha - minAlpha)).coerceIn(minAlpha, maxAlpha)
    }

    companion object {
        /** 静止时平滑系数。 */
        const val DEFAULT_MIN_ALPHA: Double = 0.15

        /** 快速转动时的平滑系数。 */
        const val DEFAULT_MAX_ALPHA: Double = 0.60

        /** 「快速转动」角速度阈值（度/秒）。 */
        const val DEFAULT_FAST_TURN_DEG_PER_SEC: Double = 60.0

        /**
         * 旋转跳变豁免阈值（弧度）：**0.5 rad ≈ 28.6°**。
         *
         * 出处：recovered `SmoothedAlignment.CalculateTransform` 反编译原值，见
         * `tem/research/decomp/03_SmoothedAlignment__CalculateTransform.c:1408`。
         * 原实现用弧度比较（`vabdd_f64(...) >= 0.5`），这里保持弧度常量，
         * 在比较处换算成度，避免"0.5 到底是度还是弧度"这类跨版本歧义。
         */
        const val SNAP_ROTATION_RAD: Double = 0.5

        /** 归一化到 [0, 360)。 */
        fun normalize360(deg: Double): Double {
            val r = deg % 360.0
            return if (r < 0.0) r + 360.0 else r
        }

        /** 归一化到 (−180, 180]。 */
        fun normalizeSigned(deg: Double): Double {
            var r = deg % 360.0
            if (r > 180.0) r -= 360.0
            if (r <= -180.0) r += 360.0
            return r
        }

        /**
         * 从 from 到 to 的最短有向角差（度，(−180,180]）。
         *
         * 例：350° → 10° 得 +20°（不是 −340°）。这是所有角度插值/速度计算的前提。
         */
        fun shortestDeltaDeg(fromDeg: Double, toDeg: Double): Double =
            normalizeSigned(toDeg - fromDeg)
    }
}
