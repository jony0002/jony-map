package com.example.xiaofucamera.core.ar

import java.util.Locale
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * 位置锁定模式（任务 7 / 7.4，来源 gisar `PositionCorrectionMode`）。
 *
 * gisar 原枚举 `Stay = 0 / Always = 1 / Hybrid = 2`
 * （`D:\work\gis\recovery\full_dump\dump.cs:44100` 附近）。
 *
 * | 模式 | 静止时 | 移动时 | 现场用途 |
 * |---|---|---|---|
 * | [STAY] | **完全不动** | **完全不动** | 「锁线」：站着看读数、拍照取证，线钉死 |
 * | [ALWAYS] | 跟随 GPS | 跟随 GPS | 诊断用：看原始定位到底怎么抖 |
 * | [HYBRID] | 慢修正（死区 + 0.05m/s） | 跟随 | **默认**：日常外业 |
 */
enum class PositionLockMode {
    HYBRID,
    STAY,
    ALWAYS;

    /** 界面显示：锁线 / 跟随 / 原始。 */
    fun display(): String = when (this) {
        STAY -> "锁线"
        ALWAYS -> "原始"
        HYBRID -> "跟随"
    }

    /** 点一下循环到下一个（UI 只有一个按钮，省地方）。 */
    fun next(): PositionLockMode = when (this) {
        HYBRID -> STAY
        STAY -> ALWAYS
        ALWAYS -> HYBRID
    }
}

/** 精度门控状态（任务 7 / 7.4：> 8m 冻结、5~8m 降权、< 5m 正常）。 */
enum class GateState {
    /** accuracy ≤ 5m：全权重。 */
    NORMAL,

    /** 5m < accuracy ≤ 8m：按比例降权。 */
    DOWNWEIGHT,

    /** accuracy > 8m：本帧不参与修正（位置冻结）。 */
    FROZEN,

    /** 精度未知（设备未上报）：按正常处理——否则没有精度回报的机型永远冻结。 */
    UNKNOWN,

    /** 未启用（原点未设定，新链路透传）。 */
    BYPASS;

    fun display(): String = when (this) {
        NORMAL -> "正常"
        DOWNWEIGHT -> "降权"
        FROZEN -> "冻结"
        UNKNOWN -> "精度未知"
        BYPASS -> "未启用"
    }
}

/** 本帧是否发生了「位置跳变直接贴合」（对应参考实现的 snap 豁免）。 */
enum class PositionSnap {
    NONE,
    POSITION;

    fun display(): String = if (this == NONE) "无" else "位置"
}

/**
 * 慢修正参数（任务 7 / 7.4 的参数表，全部可配）。
 *
 * ## 与参考实现的原值对照
 *
 * | 参数 | 参考原值 | 本实现 | 改动理由 |
 * |---|---|---|---|
 * | 精度冻结门限 | gisar 0.07~0.15m（RTK） | **8m** | 民用 GPS；cm 级门限会全程冻结 |
 * | 降权区间 | 无（硬门限） | **5~8m** | 民用精度是连续量，硬门限会在 5m 处跳变 |
 * | 死区 | gisar 2m | **2m（沿用）** | 与我们的 ±3m 同量级，直接可用 |
 * | 静止修正速率 | gisar 移动 0.1m / 静止 0.04m（每帧） | **0.05 m/s** | 改成速率口径（与帧率解耦） |
 * | EMA 时间上限 | Trimble 2.0s | **3.0s** | 我们是 ±3m 不是 cm 级，需要更强的平滑 |
 * | 位置 snap 门限 | Trimble 1.0m（40Hz 采样） | **max(1.0m, 3×预期步长)** | ⚠️ 见下 |
 *
 * ### ⚠️ snap 门限为什么不能照抄 1.0m
 *
 * 参考实现按 **40Hz** 取位姿（gisar `CAMERA_HERTZ = 40`），1m/帧 = 40m/s，那是"瞬移"。
 * 我们的定位是 **1Hz**，步行 1.4m/s ⇒ 每帧正常位移就有 1.4m —— 照抄 1.0m 会让
 * **每一帧都触发 snap**，等于没有任何平滑。
 *
 * 所以改成"相对预期步长"：`max(1.0, 3 × 速度 × dt)`。静止时（速度≈0）仍是 1.0m，
 * 与任务书的真机复核（1.2m 处触发）口径一致；步行时门槛自动放大到 4m 级。
 */
data class ArSlowCorrectionConfig(
    /** accuracy 超过此值 → 冻结（米）。 */
    val frozenAccuracyM: Double = 8.0,
    /** accuracy 低于此值 → 全权重（米）。 */
    val downweightAccuracyM: Double = 5.0,
    /** 创新量小于此值不修正（米）。 */
    val deadZoneM: Double = 2.0,
    /** 静止时的修正速率上限（米/秒）。 */
    val staticRateMps: Double = 0.05,
    /** 移动时的修正速率上限（米/秒）；仅用于兜底防跳变，不构成步行瓶颈。 */
    val movingRateMps: Double = 2.0,
    /** EMA 速度区间下限（米/秒）。 */
    val emaSpeedLowMps: Double = 0.6,
    /** EMA 速度区间上限（米/秒）。 */
    val emaSpeedHighMps: Double = 3.0,
    /** EMA 时间常数上限（秒）。 */
    val emaTimeMaxSec: Double = 3.0,
    /** EMA 时间常数下限（秒）。 */
    val emaTimeMinSec: Double = 0.0,
    /** 位置 snap 基准门限（米）。 */
    val positionSnapM: Double = 1.0,
    /** snap 门限相对预期步长的倍数。 */
    val snapStepFactor: Double = 3.0,
    /**
     * 静止判定的速度阈值（米/秒）。
     *
     * v0.2.9 是 `movingSpeedMps = 0.3` 且**单帧**判定，与任务 7.4 批复原文
     * 「静止时冻结（沿用 速度<0.1m/s 两帧）」不符。任务 7.5 裁决①改为 0.1 + 两帧，
     * 判定逻辑搬到 [StaticDetector]（那边有完整判定表与理由）。
     */
    val staticSpeedMps: Double = StaticDetector.DEFAULT_THRESHOLD_MPS,
    /** 确认静止所需的连续帧数（任务 7.5 裁决①：两帧）。 */
    val staticConfirmFrames: Int = StaticDetector.DEFAULT_CONFIRM_FRAMES
)

/** 一帧估计输出。 */
data class ArPositionOutput(
    /** 最终用于投影的经纬度（ENU 估计值换算回 WGS84）。 */
    val lonDeg: Double,
    val latDeg: Double,
    /** 校正后 GPS（= 原始 GPS + 平移量，即"去掉偏差向量后的测量"）。 */
    val correctedLonDeg: Double,
    val correctedLatDeg: Double,
    val gate: GateState,
    val snap: PositionSnap,
    /** 本帧创新量（米）：校正后测量与当前估计的距离。 */
    val residualM: Double,
    /** 本帧实际修正了多少米。 */
    val stepM: Double,
    /** 本帧是否判定为移动。 */
    val moving: Boolean,
    val mode: PositionLockMode,
    /**
     * 本帧的**判定输入速度**（米/秒，任务 7.5 裁决①；7.6 换源后语义更新）。
     *
     * 任务 7.6：主源 = 平台 doppler（`Location.getSpeed()`），旁路 = 位置差分。
     * 最终值见 [FrameSpeeds.judge] 的解析规则（恒 0 劣化旁路 + 多径尖峰抑制）。
     *
     * CSV 的 `speed_mps` 列写的就是它 —— 名字保留 `gpsSpeedMps` 是为了
     * 渲染层（`ArSpotOverlay`）零改动，语义已不是"差分"。
     * 真正的差分值在 [diffSpeedMps]，可离线从 `lon_deg`/`lat_deg`/`time_iso` 复算。
     *
     * `NaN` = 本帧不可判（首帧、时间差 ≤0、坐标缺失）。
     */
    val gpsSpeedMps: Double = Double.NaN,
    /** 本帧平台 doppler 原值（米/秒）；`NaN` = 设备未提供（老机型/无速度解算）。 */
    val dopplerSpeedMps: Double = Double.NaN,
    /** 本帧位置差分原值（米/秒）；`NaN` = 不可判。诊断/旁路用，不占 CSV 列。 */
    val diffSpeedMps: Double = Double.NaN
)

/**
 * 一帧的三种速度（任务 7.6 双源冗余）。
 *
 * 分开存的理由：判定只用 [judge]，但现场复盘时要能回答"这一帧到底是
 * doppler 说的还是差分说的"——尤其是恒 0 劣化和多径尖峰两种异常，
 * 只有把三列并排看才能区分"芯片坏了"和"环境坏了"。
 */
internal data class FrameSpeeds(
    /** 判定输入（[resolveJudgeSpeed] 的产物）。 */
    val judge: Double,
    /** 平台 doppler 原值。 */
    val doppler: Double,
    /** 位置差分原值。 */
    val diff: Double
) {
    companion object {
        val UNKNOWN = FrameSpeeds(Double.NaN, Double.NaN, Double.NaN)
    }
}

/**
 * 位置估计器（任务 7 / 7.2 + 7.4）。
 *
 * ## 它替换了什么
 *
 * 旧链路：`相机位置 = 原始 GPS`（每帧全量替换）。
 * 新链路：`相机位置 = 原点系里的一个估计值`，GPS 只通过两条通道影响它：
 *
 * 1. **跟随通道**（走路必须动）：把相邻两帧的 GPS 位移积分进估计值；
 * 2. **修正通道**（把长期漂移拉回来）：创新量超过死区时，按速率上限 + 速度自适应 EMA 逼近。
 *
 * ## 三条必须写清楚的取舍
 *
 * ### ① 死区只作用在"修正"，不作用在"跟随"
 *
 * 若"创新量 < 2m 不修正"也管跟随：步行 1.4m/s、1Hz ⇒ 每帧位移 1.4m < 2m，
 * 位置**永远不更新**，走 50m 线就飞出画面。所以跟随无死区。
 *
 * ### ② 速率上限 0.05 m/s 只在静止时成立
 *
 * 0.05m/s 修正 3m 要 60 秒——静止时正是我们要的（验收①：30 秒漂移 ≤0.5m）；
 * 移动时若也 0.05，走 50m 后累计偏差追不回来。移动时放宽到 2m/s（≈步行速度），
 * 它只用于兜底防跳变，不构成瓶颈。
 *
 * ### ③ EMA 作用在"修正量"而不是"位移增量"
 *
 * 参考实现的 `T = MapRange(速度, 0.6, 3.0, 2.0, 0.0)` 作用在**位姿修正**上，
 * 因为它们的位姿来自 ARCore VIO，滞后的是修正量。我们没有 VIO，位移唯一来源就是 GPS；
 * 若把 EMA 作用在位移增量上，步行时位置滞后 `T×v ≈ 2×1.4 = 2.8m`，
 * 与"沿桥走 50m"直接冲突。所以本类把 EMA 放在修正通道上，公式与上限照搬。
 *
 * ## 一期不承诺 VIO 级精度
 *
 * 步行中的横向误差仍受 GPS 噪声支配（这是几何必然：没有第二个位移源）。
 * 本类的价值在于：静止时不漂、系统偏差被锚点吃掉、跳变不瞬移。
 *
 * ## 线程
 *
 * 非线程安全，按"渲染循环单线程持有"使用（与 [PositionStabilizer] 同口径）。
 */
class ArPositionEstimator(
    private val config: ArSlowCorrectionConfig = ArSlowCorrectionConfig()
) {

    private var estE = Double.NaN
    private var estN = Double.NaN
    private var lastMeasE = Double.NaN
    private var lastMeasN = Double.NaN
    private var lastShiftE = 0.0
    private var lastShiftN = 0.0

    /**
     * 上一帧的**原始 GPS**（不是估计值）。
     *
     * 只用于算判定速度。绝不能换成 `estE/estN`：那是被慢修正与 EMA 改过的输出，
     * 拿它反算速度等于"用判定结果当判定输入"（任务 7.5 一-1 明令禁止的自证）。
     */
    private var lastRawLon = Double.NaN
    private var lastRawLat = Double.NaN

    /**
     * 上一帧的判定输入速度（任务 7.6，多径尖峰抑制时用来"沿用上一帧"）。
     *
     * 为什么不用 0 而用上一帧：尖峰帧若直接当 0，静止确认窗口会被推进一帧，
     * 造成"多径越多、越容易确认静止"的反直觉效果。沿用上一帧则状态完全不动。
     */
    private var lastJudgeSpeed = Double.NaN

    /** 静止判定器（0.1 m/s 连续两帧）。 */
    private val staticDetector = StaticDetector(
        thresholdMps = config.staticSpeedMps,
        confirmFrames = config.staticConfirmFrames
    )

    /** 最近一次输出的诊断量（界面/日志用）。 */
    var lastGate: GateState = GateState.BYPASS
        private set
    var lastSnap: PositionSnap = PositionSnap.NONE
        private set
    var lastResidualM: Double = Double.NaN
        private set
    var lastStepM: Double = 0.0
        private set
    var lastMoving: Boolean = false
        private set

    /**
     * 最近一帧的判定输入速度（米/秒，诊断用）。
     *
     * 任务 7.6 起 = doppler 为主、差分旁路后的结果（[FrameSpeeds.judge]），
     * 不再是裸差分。名字保留是为了调用点（日志/CSV）零改动。
     */
    var lastGpsSpeedMps: Double = Double.NaN
        private set

    fun reset() {
        estE = Double.NaN
        estN = Double.NaN
        lastMeasE = Double.NaN
        lastMeasN = Double.NaN
        lastShiftE = 0.0
        lastShiftN = 0.0
        lastRawLon = Double.NaN
        lastRawLat = Double.NaN
        lastJudgeSpeed = Double.NaN
        staticDetector.reset()
        lastGate = GateState.BYPASS
        lastSnap = PositionSnap.NONE
        lastResidualM = Double.NaN
        lastStepM = 0.0
        lastMoving = false
        lastGpsSpeedMps = Double.NaN
    }

    /**
     * 喂一帧定位，返回用于投影的位置。
     *
     * @param rawLonDeg 原始 GPS 经度
     * @param rawLatDeg 原始 GPS 纬度
     * @param accuracyM 水平精度（米）；`NaN` = 未提供
     * @param speedMps 平台速度；`null` = 未提供
     * @param dtSec 距上一帧的秒数
     * @param origin 世界原点；`null` = 新链路不启用（原样返回原始 GPS）
     * @param shiftEastM 手动平移的东向分量（米，= 相机位移）
     * @param shiftNorthM 手动平移的北向分量（米）
     * @param mode 锁定模式
     */
    fun update(
        rawLonDeg: Double,
        rawLatDeg: Double,
        accuracyM: Double,
        speedMps: Double?,
        dtSec: Double,
        origin: ArOrigin?,
        shiftEastM: Double,
        shiftNorthM: Double,
        mode: PositionLockMode
    ): ArPositionOutput {
        // ---- 判定速度（任务 7.6：主源 doppler + 旁路差分）----
        // 差分仍然算，但**不再直接喂判定**：7.5b 真机实测证明它在两种场景失效——
        // ① 爬行 0.1 m/s 时芯片位置保持、坐标不更新 → 差分恒 0（C 组 bug 的真机制）；
        // ② 多径时单帧跳 13.6m → 差分爆表。
        // 差分现在的角色是「旁路证据」：只在 doppler 疑似劣化（恒 0）时接管。
        val dt = if (dtSec.isFinite() && dtSec > 0.0) dtSec else 0.0
        val rawOk = rawLonDeg.isFinite() && rawLatDeg.isFinite()
        val diffSpeed = if (rawOk) rawGpsSpeedMps(rawLonDeg, rawLatDeg, dt) else Double.NaN
        if (rawOk) {
            lastRawLon = rawLonDeg
            lastRawLat = rawLatDeg
        }
        val speeds = resolveJudgeSpeed(speedMps, diffSpeed)

        // 原点未设定 → 透传（= v0.2.8 行为，零回归）
        if (origin == null || !origin.isValid) {
            reset()
            return passthrough(rawLonDeg, rawLatDeg, mode, speeds)
        }
        if (!rawOk) {
            return passthrough(rawLonDeg, rawLatDeg, mode, speeds)
        }

        // 校正后测量 = 原始 GPS + 相机平移（= 原始 GPS − GPS 偏差向量）
        val corrected = GeoMath.offsetMeters(rawLonDeg, rawLatDeg, shiftEastM, shiftNorthM)
        val meas = toEnu(corrected[0], corrected[1], origin)
        if (!meas[0].isFinite() || !meas[1].isFinite()) {
            return passthrough(rawLonDeg, rawLatDeg, mode, speeds)
        }

        val gate = gateFor(accuracyM)

        // 首帧：直接采纳（没有估计值就没有可修正的东西）
        if (!estE.isFinite() || !estN.isFinite()) {
            estE = meas[0]
            estN = meas[1]
            lastMeasE = meas[0]
            lastMeasN = meas[1]
            lastShiftE = shiftEastM
            lastShiftN = shiftNorthM
            lastGate = gate
            lastSnap = PositionSnap.NONE
            lastResidualM = 0.0
            lastStepM = 0.0
            lastMoving = false
            lastGpsSpeedMps = speeds.judge
            return output(corrected, origin, gate, PositionSnap.NONE, 0.0, 0.0, false, mode, speeds)
        }

        // ---- 手动平移变化 → 立刻跟着走（现场按一下要立刻看到线动）----
        val dShiftE = shiftEastM - lastShiftE
        val dShiftN = shiftNorthM - lastShiftN
        if (abs(dShiftE) > 1e-9 || abs(dShiftN) > 1e-9) {
            estE += dShiftE
            estN += dShiftN
            if (lastMeasE.isFinite()) {
                lastMeasE += dShiftE
                lastMeasN += dShiftN
            }
            lastShiftE = shiftEastM
            lastShiftN = shiftNorthM
        }

        val measJump = if (lastMeasE.isFinite()) {
            hypot(meas[0] - lastMeasE, meas[1] - lastMeasN)
        } else {
            0.0
        }
        // 静止判定：0.1 m/s 连续两帧（任务 7.5 裁决①的阈值/帧数不变）。
        // 任务 7.6 只换**输入源**：speeds.judge = doppler 为主、差分旁路，
        // 而不是原来的裸差分。阈值与确认帧数一个字没动。
        val moving = staticDetector.update(speeds.judge)
        lastGpsSpeedMps = speeds.judge

        // ---- 精度门控：冻结帧不移动估计值，但仍记录"GPS 认为在哪"----
        // 记录 lastMeas 是为了解冻后不把冻结期间的漂移一次性算成位移（否则解冻瞬间跳一下）
        if (gate == GateState.FROZEN) {
            lastMeasE = meas[0]
            lastMeasN = meas[1]
            lastGate = gate
            lastSnap = PositionSnap.NONE
            lastStepM = 0.0
            lastMoving = moving
            val residual = hypot(meas[0] - estE, meas[1] - estN)
            lastResidualM = residual
            return output(corrected, origin, gate, PositionSnap.NONE, residual, 0.0, moving, mode, speeds)
        }

        val weight = weightFor(gate, accuracyM)
        // 跳变标记：**不分模式都算**。它同时承担两件事：
        // 1. 现场复核用（任务 7.0 的"1.2m 处触发一次更新，看是米还是度"——
        //    站着不动时门槛就是 1.0m，1.2m 的更新会打出 `snap=位置`）；
        // 2. CSV 分析用（哪一帧是"跳过来的"，一眼能挑出来）。
        // 本架构下位置本来就全额跟随，所以它不改变位置，只是标记。
        val snap = if (measJump > snapThresholdM(speedMps, dt)) {
            PositionSnap.POSITION
        } else {
            PositionSnap.NONE
        }
        var stepM = 0.0

        if (mode == PositionLockMode.STAY) {
            // 锁线：位置一动不动（手动平移已在上面单独处理）
            lastMeasE = meas[0]
            lastMeasN = meas[1]
        } else if (mode == PositionLockMode.ALWAYS || moving) {
            // ---- 跟随通道：位移**全额**跟随 ----
            //
            // ⚠️ 这里刻意**不做 EMA**，与参考实现不同，理由必须写清楚：
            //
            // 参考实现的 `est += alpha·(meas − est)` 作用在**位姿修正**上，因为它们的
            // 位姿来自 ARCore VIO——平滑的是"修正量"，不是位移本身，所以不产生滞后。
            // 我们没有 VIO，位移唯一来源就是 GPS；把 EMA 作用在位移上，
            // 稳态滞后 = `v × T`：正常步行 1.4m/s、T=2.0s ⇒ **滞后 2.8m**。
            // 贴线场景里 2.8m 是致命的（比 GPS 本身的 ±3m 好不了多少），
            // 所以一期选择"走路不滞后、抖动交给下游稳定器"。
            //
            // EMA（以及 T 的速度自适应公式）仍然保留，作用在**修正通道**上（见下），
            // 那里才是它该待的地方：修正量小、频率低，滞后无副作用。
            val dE = meas[0] - lastMeasE
            val dN = meas[1] - lastMeasN
            estE += dE
            estN += dN
            stepM = hypot(dE, dN)
            lastMeasE = meas[0]
            lastMeasN = meas[1]
        } else {
            // ---- 静止 + HYBRID：不动，只等修正通道 ----
            // 静止时也更新 lastMeas：否则下次移动的第一帧会把"静止期间的全部漂移"
            // 当成一次位移，凭空造出一个大跳变
            lastMeasE = meas[0]
            lastMeasN = meas[1]
        }

        // ---- 修正通道：绝对慢修正（死区 + 速率上限 + 速度自适应 EMA）----
        // 静止时它把长期漂移拉回来；移动时它只兜"冻结/锁线期间攒下的偏差"。
        if (mode != PositionLockMode.STAY) {
            val residual = hypot(meas[0] - estE, meas[1] - estN)
            if (residual > config.deadZoneM) {
                val alpha = emaAlpha(speedMps, dt) * weight
                val want = residual * alpha
                val cap = (if (moving) config.movingRateMps else config.staticRateMps) * dt
                val correct = if (cap > 0.0) minOf(want, cap) else want
                if (correct > 0.0) {
                    val ux = (meas[0] - estE) / residual
                    val uy = (meas[1] - estN) / residual
                    estE += ux * correct
                    estN += uy * correct
                    stepM = hypot(ux * correct, uy * correct)
                }
            }
        }

        val residualAfter = hypot(meas[0] - estE, meas[1] - estN)
        lastGate = gate
        lastSnap = snap
        lastResidualM = residualAfter
        lastStepM = stepM
        lastMoving = moving
        return output(corrected, origin, gate, snap, residualAfter, stepM, moving, mode, speeds)
    }

    /** 估计值 → 经纬度。 */
    fun currentLonLat(origin: ArOrigin): DoubleArray {
        if (!estE.isFinite() || !estN.isFinite()) return doubleArrayOf(Double.NaN, Double.NaN)
        return GeoMath.offsetMeters(origin.lonDeg, origin.latDeg, estE, estN)
    }

    /**
     * 估计值在世界系中的水平位置 `[E, N, U]`（米，原点站心，v0.4.0）。
     *
     * 与 [currentLonLat] 是**同一份数据**的两种表达，二选一即可：
     * 世界系渲染链路（固定原点）用这个，绕开"ENU → 经纬度 → ENU"的往返；
     * 其它消费方（CSV、提示文案）继续用经纬度。
     *
     * `U` 恒为 `NaN`：高程不进本估计器（垂直误差另有 GroundHeightUpdater 治理），
     * 硬塞一个天向分量会让调用方以为这里做过垂直滤波。
     */
    fun currentEnu(): DoubleArray =
        if (!estE.isFinite() || !estN.isFinite()) {
            doubleArrayOf(Double.NaN, Double.NaN, Double.NaN)
        } else {
            doubleArrayOf(estE, estN, Double.NaN)
        }

    /**
     * 原样透传（新链路旁路 / 坏帧）。
     *
     * @param speeds 本帧三种速度。任务 7.5b 冒烟实测：原点未设时走这条分支，
     *   若不传速度，CSV `speed_mps` 整列为空（270/270），而"未设原点"恰恰是
     *   外业最常见状态，等于新列在真实场景里完全没数据。
     *   速度只进诊断列，**不参与投影**，所以透传的位置输出与 v0.2.8 逐位相同。
     */
    private fun passthrough(
        lon: Double,
        lat: Double,
        mode: PositionLockMode,
        speeds: FrameSpeeds = FrameSpeeds.UNKNOWN
    ): ArPositionOutput {
        lastGate = GateState.BYPASS
        lastSnap = PositionSnap.NONE
        lastResidualM = Double.NaN
        lastStepM = 0.0
        lastMoving = false
        lastGpsSpeedMps = speeds.judge
        // 差分基准要补回：reset()（原点丢失时每帧都会调）会把它清成 NaN，
        // 清了就永远算不出下一帧速度。只在坐标合法时写，坏帧不能当基准。
        if (lon.isFinite() && lat.isFinite()) {
            lastRawLon = lon
            lastRawLat = lat
        }
        return ArPositionOutput(
            lonDeg = lon,
            latDeg = lat,
            correctedLonDeg = lon,
            correctedLatDeg = lat,
            gate = GateState.BYPASS,
            snap = PositionSnap.NONE,
            residualM = Double.NaN,
            stepM = 0.0,
            moving = false,
            mode = mode,
            gpsSpeedMps = speeds.judge,
            dopplerSpeedMps = speeds.doppler,
            diffSpeedMps = speeds.diff
        )
    }

    private fun output(
        corrected: DoubleArray,
        origin: ArOrigin,
        gate: GateState,
        snap: PositionSnap,
        residual: Double,
        stepM: Double,
        moving: Boolean,
        mode: PositionLockMode,
        speeds: FrameSpeeds = FrameSpeeds.UNKNOWN
    ): ArPositionOutput {
        val ll = currentLonLat(origin)
        return ArPositionOutput(
            lonDeg = ll[0],
            latDeg = ll[1],
            correctedLonDeg = corrected[0],
            correctedLatDeg = corrected[1],
            gate = gate,
            snap = snap,
            residualM = residual,
            stepM = stepM,
            moving = moving,
            mode = mode,
            gpsSpeedMps = speeds.judge,
            dopplerSpeedMps = speeds.doppler,
            diffSpeedMps = speeds.diff
        )
    }

    /**
     * 解析本帧的判定输入速度（任务 7.6：主源 doppler、旁路差分）。
     *
     * ## 为什么换源
     *
     * 7.5b 真机实测（16 份 CSV）证明差分速度有两种结构性失效：
     *
     * - **爬行恒 0**：0.1 m/s 时芯片做位置保持、坐标不更新，差分算出来必然是 0
     *   （S4 段：doppler 0.115、差分中位 0.000、非 0 帧仅 2~5%）；
     * - **多径爆表**：静止时单帧坐标跳 13.649m，差分跟着报 13.649 m/s。
     *
     * doppler 与位置解算独立，两条都不受影响，所以升为主源。
     *
     * ## 三条规则（按优先级）
     *
     * 1. **没有 doppler**（`hasSpeed()=false` / 老机型）→ 退化为差分。
     *    本机 doppler 健康不代表部署设备都有，不能假设。
     * 2. **多径尖峰抑制**：doppler ≥ [SPIKE_MIN_MPS] 而差分 < 阈值
     *    （速度说在跑、位置说没挪）→ 物理不自洽 → 判伪值，**沿用上一帧判定输入**。
     * 3. **恒 0 劣化旁路**：doppler < [DOPPLER_ZERO_EPS] 而差分 ≥ 阈值
     *    （doppler 说没动、位置说在走）→ 判 doppler 失效，改用差分。
     *    宁可误判运动，也不能让劣化芯片把位置永远冻住。
     *
     * ## 爬行不会被规则 2 吃掉（关键）
     *
     * 爬行时 doppler 0.115 < SPIKE_MIN_MPS(1.0)，根本走不到尖峰分支。
     * 这是「本机芯片位置保持」场景仍能判运动的前提，写死在
     * `ArPositionEstimatorDopplerTest.爬行时坐标冻结仍判运动`。
     */
    private fun resolveJudgeSpeed(dopplerMps: Double?, diffMps: Double): FrameSpeeds {
        val dop = if (dopplerMps != null && dopplerMps.isFinite()) abs(dopplerMps) else Double.NaN
        val out = when {
            // 规则 1：没有 doppler → 差分兜底（旁路列留空，避免自己跟自己重复）
            !dop.isFinite() -> FrameSpeeds(diffMps, Double.NaN, diffMps)
            // 规则 2：多径尖峰 —— 速度大但位置一帧没动
            dop >= SPIKE_MIN_MPS && diffMps.isFinite() && diffMps < config.staticSpeedMps ->
                FrameSpeeds(if (lastJudgeSpeed.isFinite()) lastJudgeSpeed else 0.0, dop, diffMps)
            // 规则 3：恒 0 劣化 —— doppler 报 0 但位置确实在走
            dop < DOPPLER_ZERO_EPS && diffMps.isFinite() && diffMps >= config.staticSpeedMps ->
                FrameSpeeds(diffMps, dop, diffMps)
            // 正常：doppler 说了算
            else -> FrameSpeeds(dop, dop, diffMps)
        }
        lastJudgeSpeed = out.judge
        return out
    }

    private fun gateFor(accuracyM: Double): GateState = when {
        !accuracyM.isFinite() -> GateState.UNKNOWN
        accuracyM > config.frozenAccuracyM -> GateState.FROZEN
        accuracyM > config.downweightAccuracyM -> GateState.DOWNWEIGHT
        else -> GateState.NORMAL
    }

    private fun weightFor(gate: GateState, accuracyM: Double): Double = when (gate) {
        GateState.NORMAL -> 1.0
        GateState.UNKNOWN -> 1.0
        GateState.DOWNWEIGHT -> {
            val span = config.frozenAccuracyM - config.downweightAccuracyM
            if (span <= 0.0) 0.0
            else ((config.frozenAccuracyM - accuracyM) / span).coerceIn(0.0, 1.0)
        }
        GateState.FROZEN, GateState.BYPASS -> 0.0
    }

    /**
     * 判定速度：**原始 GPS** 相邻两点距离 ÷ 时间差（米/秒）。
     *
     * 三条边界，都返回 `NaN`（= 本帧不可判，[StaticDetector] 会沿用上一状态）：
     * 1. 没有上一帧原始坐标（冷启动首帧）；
     * 2. 时间差 ≤0 或非有限（时钟回退、同一帧重复投递）；
     * 3. 时间差 > [SPEED_MAX_DT_SEC]（定位断档后突然恢复，用长间隔算平均速度
     *    会把"断档期间走了 20m"稀释成 0.5m/s 的小速度，判成慢走）。
     *
     * 距离用 [GeoMath.horizontalDistanceMeters]（椭球 ENU 平面距离）。任务书写的是
     * "大圆距离"，两者在 1Hz 步行尺度（单帧 ≤ 数米）差 < 1mm，远小于 GPS 自身噪声；
     * 用 ENU 版是为了与投影/显示共用同一套椭球数学，避免三个地方算出三个距离。
     */
    private fun rawGpsSpeedMps(rawLonDeg: Double, rawLatDeg: Double, dtSec: Double): Double {
        if (!lastRawLon.isFinite() || !lastRawLat.isFinite()) return Double.NaN
        if (!dtSec.isFinite() || dtSec <= 0.0) return Double.NaN
        if (dtSec > SPEED_MAX_DT_SEC) return Double.NaN
        val d = GeoMath.horizontalDistanceMeters(lastRawLon, lastRawLat, rawLonDeg, rawLatDeg)
        if (!d.isFinite()) return Double.NaN
        return d / dtSec
    }

    /** snap 门限：静止 1.0m；移动时按 3×预期步长放大（见 [ArSlowCorrectionConfig]）。 */
    private fun snapThresholdM(speedMps: Double?, dtSec: Double): Double {
        val v = if (speedMps != null && speedMps.isFinite()) abs(speedMps) else 0.0
        return maxOf(config.positionSnapM, v * dtSec * config.snapStepFactor)
    }

    /**
     * 速度自适应 EMA 系数：`alpha = clamp01(dt / T)`，
     * `T = MapRange(速度, 0.6, 3.0, 3.0, 0.0)`。
     *
     * 公式与参考实现逐字一致（`GetInterpolationTime` 反编译：
     * `MapRange(sqrt(vx²+vz²), 0.6, 3.0, 2.0, 0.0)`），仅上限按任务书放大到 3.0。
     */
    private fun emaAlpha(speedMps: Double?, dtSec: Double): Double {
        if (dtSec <= 0.0) return 1.0
        val v = if (speedMps != null && speedMps.isFinite()) abs(speedMps) else 0.0
        val t = mapRange(v, config.emaSpeedLowMps, config.emaSpeedHighMps,
            config.emaTimeMaxSec, config.emaTimeMinSec)
        if (t <= 0.0) return 1.0
        return (dtSec / t).coerceIn(0.0, 1.0)
    }

    /** 经纬度 → 原点 ENU（米）。只取水平分量，高程用原点的高程（缺失按 0）。 */
    private fun toEnu(lonDeg: Double, latDeg: Double, origin: ArOrigin): DoubleArray {
        val alt = if (origin.altM.isFinite()) origin.altM else 0.0
        val rotation = GeoMath.enuRotation(origin.lonDeg, origin.latDeg)
        val originEcef = GeoMath.wgs84ToEcef(origin.lonDeg, origin.latDeg, alt)
        val pointEcef = GeoMath.wgs84ToEcef(lonDeg, latDeg, alt)
        val enu = GeoMath.ecefToEnu(rotation, originEcef, pointEcef)
        return doubleArrayOf(enu[0], enu[1])
    }

    companion object {

        /**
         * 线性映射 + 两端夹紧（与参考实现 `MapRange` 逐字等价）。
         *
         * 反编译确认原版：`(toMax-toMin) * ((clamp(v,fMin,fMax) - fMin)/(fMax-fMin)) + toMin`，
         * **不外推**——速度超过 3.0m/s 时 T 仍是 0，不会变成负数。
         */
        fun mapRange(value: Double, fromMin: Double, fromMax: Double, toMin: Double, toMax: Double): Double {
            if (!value.isFinite() || fromMax == fromMin) return toMin
            val clamped = value.coerceIn(fromMin, fromMax)
            return (toMax - toMin) * ((clamped - fromMin) / (fromMax - fromMin)) + toMin
        }

        /** 一行诊断（logcat 与 CSV 共用口径）。 */
        fun logLine(out: ArPositionOutput): String = String.format(
            Locale.ROOT,
            "位置估计：模式=%s 门控=%s 移动=%s 速度=%s 残差=%s 修正=%s snap=%s",
            out.mode.display(),
            out.gate.display(),
            if (out.moving) "是" else "否",
            if (out.gpsSpeedMps.isFinite()) String.format(Locale.ROOT, "%.3fm/s", out.gpsSpeedMps) else "—",
            if (out.residualM.isFinite()) String.format(Locale.ROOT, "%.2fm", out.residualM) else "—",
            String.format(Locale.ROOT, "%.2fm", out.stepM),
            out.snap.display()
        )

        /** 两点水平距离（米），诊断用。 */
        fun distanceM(lon1: Double, lat1: Double, lon2: Double, lat2: Double): Double {
            if (!lon1.isFinite() || !lat1.isFinite() || !lon2.isFinite() || !lat2.isFinite()) {
                return Double.NaN
            }
            return GeoMath.horizontalDistanceMeters(lon1, lat1, lon2, lat2)
        }

        /** 供单测断言用的常量（避免测试里写魔法数）。 */
        const val DEFAULT_DEAD_ZONE_M: Double = 2.0
        const val DEFAULT_STATIC_RATE_MPS: Double = 0.05
        const val DEFAULT_FROZEN_ACCURACY_M: Double = 8.0
        const val DEFAULT_DOWNWEIGHT_ACCURACY_M: Double = 5.0
        const val DEFAULT_EMA_TIME_MAX_SEC: Double = 3.0

        /**
         * 判定速度的最大可信时间差（秒）。
         *
         * 1Hz 定位正常 dt≈1s，GPS 偶尔 2~3s；超过 5s 说明定位断过档。
         * 用断档后的大 dt 算平均速度会把长距离稀释成小速度（走 20m / 40s = 0.5m/s，
         * 明明是走动却判成慢走），所以直接判"本帧不可判"。
         */
        const val SPEED_MAX_DT_SEC: Double = 5.0

        /**
         * 多径尖峰判定下界（米/秒，任务 7.6）。
         *
         * 取 1.0 的理由：正常步行的最低速度就在 0.8~1.0 这一段，低于 1.0 时
         * "位置一帧没动"是**正常现象**（芯片低速位置保持，7.5b 实测爬行
         * 0.115 m/s 时坐标完全冻结），不能当尖峰；高于 1.0 还一帧没动，
         * 物理上只有一种解释——那个速度值是假的（多径）。
         */
        const val SPIKE_MIN_MPS: Double = 1.0

        /**
         * doppler 视为 0 的容差（米/秒，任务 7.6）。
         *
         * 7.5b 实测：开阔地静止 4 份样本 doppler 全部 <0.05（3 份 100%、
         * 1 份 91.7% 且超标帧全在段首放下手机的头 8 秒）。所以 <0.05 可安全
         * 视为"芯片认为没动"，用于识别"报 0 但位置在走"的恒 0 劣化。
         */
        const val DOPPLER_ZERO_EPS: Double = 0.05

        /** 平方和开方（与 `hypot` 二选一，这里显式写出来便于单测对照）。 */
        internal fun magnitude(a: Double, b: Double): Double = sqrt(a * a + b * b)

        /**
         * 降权系数（单测直接钉它，避免"被速率上限截断后看不出权重差异"）。
         *
         * 与实例内的 [weightFor] 同一公式：5m → 1.0、8m → 0.0，中间线性。
         */
        internal fun weightForTest(gate: GateState, accuracyM: Double): Double = when (gate) {
            GateState.NORMAL, GateState.UNKNOWN -> 1.0
            GateState.DOWNWEIGHT -> {
                if (!accuracyM.isFinite()) {
                    1.0
                } else {
                    ((DEFAULT_FROZEN_ACCURACY_M - accuracyM) /
                        (DEFAULT_FROZEN_ACCURACY_M - DEFAULT_DOWNWEIGHT_ACCURACY_M))
                        .coerceIn(0.0, 1.0)
                }
            }
            GateState.FROZEN, GateState.BYPASS -> 0.0
        }
    }
}
