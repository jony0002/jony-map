package com.example.xiaofucamera.core.ar

/**
 * 定位的**静止冻结 + 修正量插值**（纯 JVM，零 Android 依赖）。
 *
 * ## 治什么（任务 5 的 ②）
 *
 * 近距（0~4m）看图斑时，位置误差 `Δpos` 会按 `atan(Δpos / d)` 放大：
 * 2s 内跳 2m、距离 4m → 方位摆 27°；跳 3m → 37°。这是**几何必然**，不是投影坏了。
 * 参考项目的渲染位姿来自 ARCore VIO，GNSS 只做慢变量修正，所以结构上没有这个问题；
 * 我们的位姿直连 GPS，只能退一步做两件事——而这两件事正是参考项目在**对齐层**做的：
 *
 * | 本类 | 参考项目出处 |
 * |---|---|
 * | 静止冻结 | vSite `PositionCorrectionMode.Stay` + `SPEED_THRESHOLD_METERS_PER_SECOND=0.1` |
 * | 修正量插值 | Trimble `SmoothedAlignment`（`_interpolatingDelta` / `GetInterpolationTime` / `MapRange`） |
 *
 * **不做低通**（用户 12-05 裁定）：低通必然引入滞后，而且会把"跳变"抹成"缓慢漂移"，
 * 现场更难判读是定位问题还是投影问题。
 *
 * ## 两条规则的精确定义
 *
 * 1. **静止冻结**：平台速度 < 0.1 m/s，或（速度缺失时）与冻结锚点的距离 < `STATIC_RADIUS_M`。
 *    冻结期间输出**完全不动**——这是"站定看读数"能用的前提。
 * 2. **修正量插值**：非静止时，输出向目标按 `INTERP_MILLIS` 为**时间常数**指数收敛，
 *    但**速度上限**保证正常步行（1.4 m/s）永远是"直接跟上"，不引入滞后；
 *    只有**大跳变**（> `MAX_STEP_MPS` × dt）才会被摊成滑动。
 *
 * 换句话说：走路不吃滞后，跳变不瞬移。这两条同时成立靠的是
 * `step = min(dist, max(MAX_STEP_MPS×dt, dist×dt/INTERP))`。
 */
class PositionStabilizer(
    private val staticSpeedMps: Double = STATIC_SPEED_MPS,
    private val staticRadiusM: Double = STATIC_RADIUS_M,
    private val maxStepMps: Double = MAX_STEP_MPS,
    private val interpMillis: Long = INTERP_MILLIS
) {

    private var outLat = Double.NaN
    private var outLon = Double.NaN
    private var outAlt = Double.NaN
    private var lastMillis = 0L

    /** 连续判为"静止"的帧数：**必须连续两帧才冻结**，见 [STATIC_STREAK_MIN]。 */
    private var staticStreak = 0

    /** 是否处于"静止冻结"状态（日志与界面用）。 */
    var frozen: Boolean = false
        private set

    /** 本次 push 是否发生了跳变插值（诊断用）。 */
    var interpolating: Boolean = false
        private set

    /** 上一帧的原始输入（诊断到底跳了多少）。 */
    var lastRawJumpM: Double = 0.0
        private set

    fun reset() {
        outLat = Double.NaN
        outLon = Double.NaN
        outAlt = Double.NaN
        lastMillis = 0L
        staticStreak = 0
        frozen = false
        interpolating = false
        lastRawJumpM = 0.0
        resetEnu()
    }

    // ==================================================================
    // v0.4.0：世界系（ENU 米）路径
    // ==================================================================
    //
    // 为什么不把经纬度那条改掉、而要并存：
    //
    // ① 未设原点时必须**逐位**回到 v0.3.9 行为（原点 null → 估计器旁路 → 位置等于
    //    原始 GPS）。那条路径上没有世界系可言，硬塞一个"原点"等于凭空造坐标系。
    // ② 两条路径的**判据完全相同**，只是量纲从"经纬度"换成"原点站心的米"。
    //    故意写两份而不是抽公共泛型：泛型要传入距离/位移/方位三个函数对象，
    //    读起来比这 60 行更难对账，而这两条恰恰是最不能出错的路径。
    //
    // 下面的字段与方法一一对应上面那组，语义逐条对齐。

    private var enuEast = Double.NaN
    private var enuNorth = Double.NaN
    private var enuUp = Double.NaN
    private var enuLastMillis = 0L
    private var enuStaticStreak = 0

    /** 世界系路径是否处于静止冻结。 */
    var enuFrozen: Boolean = false
        private set

    /** 世界系路径本帧是否发生跳变插值。 */
    var enuInterpolating: Boolean = false
        private set

    /** 世界系路径上一帧的原始跳变量（米）。 */
    var enuLastRawJumpM: Double = 0.0
        private set

    /** 清空世界系路径的状态（换原点 / 重设基准时必须调）。 */
    fun resetEnu() {
        enuEast = Double.NaN
        enuNorth = Double.NaN
        enuUp = Double.NaN
        enuLastMillis = 0L
        enuStaticStreak = 0
        enuFrozen = false
        enuInterpolating = false
        enuLastRawJumpM = 0.0
    }

    /**
     * 喂一帧「相机在世界系中的平移量」，返回**应当用于投影**的平移量。
     *
     * 与 [push] 的判据完全一致（速度优先、连续两帧才冻结、正常步行直接跟、
     * 大跳变摊成滑动），只有两点不同：
     * - 距离用欧氏米（`hypot(ΔE, ΔN)`），不走球面公式——世界系本来就是切平面；
     * - 位移直接加在 ENU 分量上，不做方位反算。
     *
     * 语义上的关键差别（这是本次改动的目的）：冻结冻结的是**相机**，
     * 几何在世界系里的坐标一动不动。旧路径冻结经纬度时，几何的 ENU 坐标
     * 也随相机每帧重算，"世界"其实每帧重建一次。
     *
     * @param eastM 相机相对世界原点的东向位移（米）
     * @param northM 北向位移（米）
     * @param upM 天向位移（米，`NaN` = 本帧无高程）
     * @param speedMps 平台速度；`null` = 设备未提供（退化用位移判静止）
     */
    fun pushEnu(
        eastM: Double,
        northM: Double,
        upM: Double,
        speedMps: Double?,
        nowMillis: Long
    ): StabilizedEnu {
        if (!eastM.isFinite() || !northM.isFinite()) {
            return StabilizedEnu(enuEast, enuNorth, enuUp, frozen = enuFrozen, valid = enuEast.isFinite())
        }
        if (!enuEast.isFinite()) {
            enuEast = eastM
            enuNorth = northM
            enuUp = upM
            enuLastMillis = nowMillis
            enuFrozen = false
            enuInterpolating = false
            enuLastRawJumpM = 0.0
            enuStaticStreak =
                if (speedMps != null && speedMps.isFinite() && speedMps >= staticSpeedMps) 0 else 1
            return StabilizedEnu(enuEast, enuNorth, enuUp, frozen = false, valid = true)
        }

        val dtMs = (nowMillis - enuLastMillis).coerceAtLeast(1L)
        enuLastMillis = nowMillis

        val distFromAnchor = kotlin.math.hypot(eastM - enuEast, northM - enuNorth)
        enuLastRawJumpM = distFromAnchor

        val rawStatic = if (speedMps != null && speedMps.isFinite()) {
            speedMps < staticSpeedMps
        } else {
            distFromAnchor < staticRadiusM
        }
        enuStaticStreak = if (rawStatic) enuStaticStreak + 1 else 0
        if (rawStatic && enuStaticStreak >= STATIC_STREAK_MIN) {
            enuFrozen = true
            enuInterpolating = false
            return StabilizedEnu(enuEast, enuNorth, enuUp, frozen = true, valid = true)
        }
        enuFrozen = false

        val dtSec = dtMs / 1000.0
        val interpStep = distFromAnchor * (dtMs.toDouble() / interpMillis.toDouble())
        val maxStep = maxStepMps * dtSec
        val step = minOf(distFromAnchor, maxOf(interpStep, maxStep))
        enuInterpolating = step < distFromAnchor - SNAP_EPSILON_M

        if (!enuInterpolating) {
            enuEast = eastM
            enuNorth = northM
        } else if (step > 0.0 && distFromAnchor > 0.0) {
            val k = step / distFromAnchor
            enuEast += (eastM - enuEast) * k
            enuNorth += (northM - enuNorth) * k
        }

        if (upM.isFinite()) {
            enuUp = if (!enuUp.isFinite()) {
                upM
            } else {
                val dUp = upM - enuUp
                if (kotlin.math.abs(dUp) <= maxStep * ALT_STEP_FACTOR) {
                    upM
                } else {
                    val sign = if (dUp > 0) 1.0 else -1.0
                    enuUp + sign * maxStep * ALT_STEP_FACTOR
                }
            }
        }

        return StabilizedEnu(enuEast, enuNorth, enuUp, frozen = false, valid = true)
    }

    /**
     * 喂一帧定位，返回**应当用于投影**的位置。
     *
     * @param latDeg 纬度
     * @param lonDeg 经度
     * @param altM 海拔（米）；`NaN` 表示本帧没有海拔
     * @param speedMps 平台速度；`null` = 设备未提供（退化用位移判静止）
     * @param nowMillis 当前时刻
     */
    fun push(
        latDeg: Double,
        lonDeg: Double,
        altM: Double,
        speedMps: Double?,
        nowMillis: Long
    ): StabilizedPosition {
        if (!latDeg.isFinite() || !lonDeg.isFinite()) {
            // 坏帧不污染输出：原样返回上一帧，让调用方按"无定位"处理
            return StabilizedPosition(outLat, outLon, outAlt, frozen = frozen, valid = outLat.isFinite())
        }
        if (!outLat.isFinite()) {
            // 首帧直接采纳：没有锚点就没有可冻结/可插值的东西
            outLat = latDeg
            outLon = lonDeg
            outAlt = altM
            lastMillis = nowMillis
            frozen = false
            interpolating = false
            lastRawJumpM = 0.0
            // 首帧也算一次"静止证据"（速度缺失或无速度时按静止起步）：
            // 否则"站定 → 冻结"永远要等第三帧，1Hz 定位下等于多等 2 秒才锁定。
            staticStreak = if (speedMps != null && speedMps.isFinite() && speedMps >= staticSpeedMps) {
                0
            } else {
                1
            }
            return StabilizedPosition(outLat, outLon, outAlt, frozen = false, valid = true)
        }

        val dtMs = (nowMillis - lastMillis).coerceAtLeast(1L)
        lastMillis = nowMillis

        val distFromAnchor = GeoMath.horizontalDistanceMeters(outLon, outLat, lonDeg, latDeg)
        lastRawJumpM = distFromAnchor

        // ---- ① 静止判定：速度优先，缺失时用"离锚点距离 < 半径" ----
        val rawStatic = if (speedMps != null && speedMps.isFinite()) {
            speedMps < staticSpeedMps
        } else {
            distFromAnchor < staticRadiusM
        }
        staticStreak = if (rawStatic) staticStreak + 1 else 0
        // ⚠️ 必须**连续两帧**才冻结：手机上 `Location.getSpeed()` 会在正常步行中偶发报 0，
        // 单帧就冻结会把"走了 2.8m"当成"没动"，下一帧再一次性补上 = 凭空多一次跳变。
        // 连续两帧（≈2~4s）既不误冻步行，也够识别真的站定。
        if (rawStatic && staticStreak >= STATIC_STREAK_MIN) {
            // 冻结：位置一个字节都不动。海拔同样冻结——垂直误差比水平还大，
            // 站着不动时地平面跟着跳正是"环整体上下飘"的直接原因。
            frozen = true
            interpolating = false
            return StabilizedPosition(outLat, outLon, outAlt, frozen = true, valid = true)
        }
        frozen = false

        // ---- ② 修正量插值：正常步行一步就跟上，大跳变摊成滑动 ----
        val dtSec = dtMs / 1000.0
        val interpStep = distFromAnchor * (dtMs.toDouble() / interpMillis.toDouble())
        val maxStep = maxStepMps * dtSec
        val step = minOf(distFromAnchor, maxOf(interpStep, maxStep))
        interpolating = step < distFromAnchor - SNAP_EPSILON_M

        if (!interpolating) {
            outLat = latDeg
            outLon = lonDeg
        } else if (step > 0.0) {
            // 沿当前输出 → 目标的方位推进 step 米（GeoMath 用东北增量，先拆分量）
            val bearing = GeoMath.bearingDegrees(outLon, outLat, lonDeg, latDeg)
            val rad = Math.toRadians(bearing)
            val moved = GeoMath.offsetMeters(
                lonDeg = outLon,
                latDeg = outLat,
                eastM = step * kotlin.math.sin(rad),
                northM = step * kotlin.math.cos(rad)
            )
            outLon = moved[0]
            outLat = moved[1]
        }

        // 海拔：同一套逻辑（跳变摊开，正常变化直接跟）
        if (altM.isFinite()) {
            outAlt = if (!outAlt.isFinite()) {
                altM
            } else {
                val dAlt = altM - outAlt
                if (kotlin.math.abs(dAlt) <= maxStep * ALT_STEP_FACTOR) {
                    altM
                } else {
                    val sign = if (dAlt > 0) 1.0 else -1.0
                    outAlt + sign * maxStep * ALT_STEP_FACTOR
                }
            }
        }

        return StabilizedPosition(outLat, outLon, outAlt, frozen = false, valid = true)
    }

    companion object {

        /** 静止判定速度（米/秒）——与 vSite `SPEED_THRESHOLD_METERS_PER_SECOND` 同值。 */
        const val STATIC_SPEED_MPS: Double = WalkDirectionCalibrator.STATIC_SPEED_MPS

        /**
         * 无速度时的静止半径（米）。
         *
         * 取 1.5m 而不是"精度 × 系数"：这个判据的作用是"站定时不要把噪声当移动"，
         * 而民用 GPS 的水平噪声本身就在 3~5m 量级——用精度做半径等于永远冻结。
         * 1.5m 是"人真的挪了一步"与"噪声抖动"之间的经验分界。
         */
        const val STATIC_RADIUS_M: Double = 1.5

        /** 插值期间允许的最大位移速度（米/秒）：正常步行 1.4m/s 不受影响。 */
        const val MAX_STEP_MPS: Double = 5.0

        /** 插值时长（毫秒）：一次跳变在这段时间内被摊开。 */
        const val INTERP_MILLIS: Long = 1_200L

        /** 海拔插值的斜率系数（垂直比水平收敛慢一档：垂直误差本身更大）。 */
        const val ALT_STEP_FACTOR: Double = 0.5

        /** 小于此距离视为已到目标（米）。 */
        const val SNAP_EPSILON_M: Double = 0.02

        /**
         * 连续多少帧判为静止才真正冻结。
         *
         * 取 2：手机平台速度在正常步行中会偶发报 0，单帧冻结会把 2.8m 的真实位移
         * 当成"没动"，下一帧再补回来 = 凭空造出一次跳变。
         */
        const val STATIC_STREAK_MIN: Int = 2
    }
}

/**
 * 稳定后的位置。
 *
 * @property frozen 本帧是否处于"静止冻结"（界面可据此提示"已锁定位置"）
 * @property valid 是否有可用值（`false` = 还没有任何有效定位帧）
 */
data class StabilizedPosition(
    val latDeg: Double,
    val lonDeg: Double,
    val altM: Double,
    val frozen: Boolean,
    val valid: Boolean
) {
    /** 是否有海拔（`altM` 可能是 `NaN`）。 */
    val hasAltitude: Boolean get() = altM.isFinite()

    /** 日志段：`稳定定位=冻结(31.2345,121.5678)` / `稳定定位=跟随(+1.2m)`。 */
    fun logText(rawJumpM: Double): String {
        val mode = if (frozen) "冻结" else "跟随"
        return String.format(
            java.util.Locale.ROOT,
            "稳定定位=%s 跳变=%.1fm", mode, rawJumpM
        )
    }
}

/**
 * 世界系（原点站心 ENU）下稳定后的**相机平移量**（v0.4.0）。
 *
 * @property eastM 东向位移（米）
 * @property northM 北向位移（米）
 * @property upM 天向位移（米，可能是 `NaN`）
 * @property frozen 本帧是否处于"静止冻结"
 * @property valid 是否有可用值
 */
data class StabilizedEnu(
    val eastM: Double,
    val northM: Double,
    val upM: Double,
    val frozen: Boolean,
    val valid: Boolean
) {
    /** 是否有高程。 */
    val hasUp: Boolean get() = upM.isFinite()

    /**
     * 水平模长（米）——"相机离原点多远"。日志里这个数最能说明问题：
     * 站定看读数时它应当**一位小数都不变**。
     */
    val horizontalM: Double get() = if (!valid) Double.NaN else kotlin.math.hypot(eastM, northM)

    /** 日志段：`稳定平移=冻结 E+0.00 N-100.00 跳变=0.0m`。 */
    fun logText(rawJumpM: Double): String {
        val mode = if (frozen) "冻结" else "跟随"
        return String.format(
            java.util.Locale.ROOT,
            "稳定平移=%s E%+.1f N%+.1f 跳变=%.1fm", mode, eastM, northM, rawJumpM
        )
    }
}
