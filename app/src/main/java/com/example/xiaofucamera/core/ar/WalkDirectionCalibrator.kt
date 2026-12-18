package com.example.xiaofucamera.core.ar

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 一个行走轨迹点（**纯 JVM，零 Android 依赖**）。
 *
 * 刻意不直接用 [com.example.xiaofucamera.domain.model.GeoFix]：那是「当前实时读数」，
 * 带海拔/时刻语义；本类只需要「求航向」用得上的四件（经纬度、精度、时刻、速度）。
 * 两者之间的转换在 UI 层一次做完，核心算法不粘 Android 类型，单测才能纯 JVM 跑。
 *
 * @property accuracyM 水平精度（米）。`0` = 设备未提供（按未知处理，见
 *   [WalkDirectionCalibrator.MAX_ACCURACY_M] 的注释）
 * @property timeMillis 定位时刻（epoch millis）
 * @property speedMps 平台速度（米/秒）；`null` = 设备未提供，退化为「位移/时间」反推
 */
data class WalkFix(
    val latDeg: Double,
    val lonDeg: Double,
    val accuracyM: Double,
    val timeMillis: Long,
    val speedMps: Double? = null
)

/** 行走校准被拒的原因（每一种都对应一个具体、可行动的现场处置）。 */
enum class WalkRejectReason {
    /** 一个点都没收到（定位没开 / 权限被拒 / 刚进页面还没首帧）。 */
    NO_FIX,

    /** 有效样本不足（默认 20）。多因采样率低或刚走几步。 */
    TOO_FEW_SAMPLES,

    /** 时间窗没走满（样本够了但跨度不够，航向仍然不可信）。 */
    WINDOW_NOT_FULL,

    /** GPS 持续差于 10m：点被成批剔除，凑不出样本。 */
    ACCURACY,

    /** 净位移太小（原地打转/走得太慢），方向不可分辨。 */
    DISPLACEMENT,

    /** 停留点占比超限：走两步停一步，轨迹里大半是同一个位置。 */
    STOPS,

    /** 侧移占比超限：不是沿直线走（横着挪、来回折返、绕圈）。 */
    SIDE_MOVES,

    /** 直线度超限：轨迹本身弯/抖，拟合出的方向没有意义。 */
    LINEARITY,

    /** 航向标准差 σ 太大：几何上就不足以定方向（走得太短）。 */
    LOW_CONFIDENCE,

    /** 没有罗盘样本：无从求差（姿态源无有效数据 / 磁力计被禁用）。 */
    NO_COMPASS
}

/**
 * 闸门诊断报告——**拒绝时也必须带出来**。
 *
 * 「校准失败」在现场只看到一句话，但原因有十种。把每个量都留在报告里，
 * 界面可以直接显示「停留占比 45%（限 20%）」而不是「校准失败，请重试」，
 * 用户才知道该"别站着"还是该"走直一点"。
 */
data class WalkGateReport(
    /** 参与解算的有效样本数（已过精度门槛） */
    val acceptedFixes: Int = 0,
    /** 因精度差被剔除的点数 */
    val droppedByAccuracy: Int = 0,
    /** 窗口实际覆盖时长（毫秒） */
    val windowMillis: Long = 0L,
    /** 轨迹累计路程（米，逐段求和） */
    val walkedMeters: Double = 0.0,
    /** 首末点净位移（米） */
    val netDisplacementMeters: Double = 0.0,
    /** 停留点占比 `0..1`（相邻段判静止的比例） */
    val stayFraction: Double = 0.0,
    /** 侧移占比 `0..1`（长弦方向偏离总航向超 22.5° 的比例） */
    val sideMoveFraction: Double = 0.0,
    /** 侧移闸门是否可评估（弦长不足以压过噪声时为 false，闸门跳过而不是硬拒） */
    val sideMoveEvaluable: Boolean = false,
    /** 垂直拟合直线的残差 RMS（米） */
    val rmsMeters: Double = 0.0,
    /** 航向标准差估计（度）；几何退化时为 NaN */
    val sigmaDeg: Double = Double.NaN,
    /** 罗盘样本数 */
    val compassSamples: Int = 0,
    /** GNSS 轨迹解出的航向（度，真北 0 顺时针） */
    val walkBearingDeg: Double = Double.NaN,
    /** 罗盘航向的圆均值（度，真北） */
    val compassBearingDeg: Double = Double.NaN
)

/**
 * 采集进度（界面读它显示「样本 8/20、已走 12m」）。
 *
 * 把 `requiredSamples` / `requiredWindowMillis` 一起带出来，是为了让界面显示的
 * 「还差多少」与闸门实际判的**是同一个数**——否则界面说"走够 15 秒了"、
 * 闸门说"样本不足"，现场只会以为校准坏了。
 */
data class WalkProgress(
    val samples: Int,
    val droppedByAccuracy: Int,
    val elapsedMillis: Long,
    val walkedMeters: Double,
    val requiredSamples: Int,
    val requiredWindowMillis: Long,
    val ready: Boolean
)

/** 行走校准的结果：要么给出解，要么给出可行动的拒绝原因（都带诊断报告）。 */sealed interface WalkCalibrationResult {

    data class Solved(
        val solution: CalibrationSolution,
        val report: WalkGateReport
    ) : WalkCalibrationResult

    data class Rejected(
        val reason: WalkRejectReason,
        val report: WalkGateReport
    ) : WalkCalibrationResult
}

/**
 * 行走方向校准：**用 GNSS 轨迹求「真北航向」，与罗盘航向求差**，得到朝向偏移。
 *
 * ## 为什么要有它（预研报告 §3.3 的结论）
 *
 * vSite 2.95.1 与 Trimble SiteVision **都不信任罗盘**：罗盘只当"初值"，
 * 用行走（或双 QR）给出独立观测。我们目前完全信任罗盘 + 人工微调，
 * 这是 AR 校准链最大的架构差距。本类就是把 vSite `DirectionCorrector`
 * 的结构降级到民用 GPS 后的实现。
 *
 * ## 与 vSite 的对应关系（常量逐个可对）
 *
 * | vSite 常量 | 本类 | 说明 |
 * |---|---|---|
 * | `GNSS_PATH_TIME_LIMIT_SECONDS = 15` | [WINDOW_MILLIS] | 滑动窗口，只取最近一段轨迹 |
 * | `SPEED_THRESHOLD_METERS_PER_SECOND = 0.1` | [STATIC_SPEED_MPS] | 低于此值判静止 |
 * | `STAY_THRESHOLD_FRACTION = 0.2` | [STAY_FRACTION_MAX] | 停留占比 > 20% 判无效 |
 * | `SIDE_MOVE_INDICATOR_DEGREES = 22.5` | [SIDE_MOVE_ANGLE_DEG] | 侧移判定角 |
 * | `SIDE_MOVE_THRESHOLD_FRACTION = 0.3` | [SIDE_FRACTION_MAX] | 侧移占比 > 30% 判无效 |
 * | `CalculateDistanceRms` | [RMS_MAX_M] | 直线度（残差 RMS）闸门 |
 * | `HORIZONTAL_ACCURACY_LIMIT = 0.04`（RTK 口径） | [MAX_ACCURACY_M] = 10.0 | **降级点**：民用 GPS 的 10m |
 *
 * ### 三处「降级」必须说清楚，否则会被当成实现走样
 *
 * 1. **精度门槛 4cm → 10m**：vSite 面向 RTK 外接 GNSS；手机内置 GPS 到不了。
 * 2. **侧移判定的"弦"必须长于噪声**：vSite 用相邻采样点的方向判侧移（4cm 精度下没问题）；
 *    民用 10m 精度下相邻两点（2s × 1.2m/s ≈ 2.4m）的方向噪声可达 60°，
 *    照搬会把「走得很直」判成「侧移」。所以这里用**长弦**（跨度 ≥ 4×精度）判方向，
 *    弦长不足时**跳过该闸门**（[WalkGateReport.sideMoveEvaluable] = false）而不是硬拒。
 * 3. **窗口可能自动延长**：`15s × 0.5Hz ≈ 8 点`，凑不到 20 个样本。
 *    窗口取 `max(15s, (MIN_SAMPLES−1) × 采样间隔)`（上限 60s）——
 *    保的是「至少 20 个样本」这个信息量口径，而不是"恰好 15 秒"这个数字。
 *
 * ## 解的口径（与既有管线唯一衔接点）
 *
 * 管线里 `yaw = 原始真北方位角 − headingDeg`（见 [ArCalibrationOffset.adjustedAzimuthDeg]）。
 * 我们希望走起来以后 `yaw` 等于**实际行进方向**，所以：
 *
 * ```
 * headingDeg = 罗盘真北圆均值 − 行走航向
 * ```
 *
 * 正号语义因此与人工步进器完全一致（正 = 把环往右拧），可以叠加、可以再手拧。
 *
 * ## 使用方式
 *
 * ```kotlin
 * val c = WalkDirectionCalibrator()
 * locationFlow.collect { c.addFix(it.toWalkFix()) }      // 定位点
 * orientationFlow.collect { c.addCompassBearing(it.trueAzimuth) }  // 罗盘（真北）
 * when (val r = c.evaluate()) {
 *     is WalkCalibrationResult.Solved -> apply(r.solution)
 *     is WalkCalibrationResult.Rejected -> showHint(r.reason, r.report)
 * }
 * ```
 */
class WalkDirectionCalibrator(
    /** 滑动窗口时长（毫秒）；实际生效值见 [requiredWindowMillis] */
    private val windowMillis: Long = WINDOW_MILLIS,
    /** 有效样本下限 */
    private val minSamples: Int = MIN_SAMPLES,
    /** 窗口硬上限（毫秒）：采样率极低时不无限延长 */
    private val maxWindowMillis: Long = MAX_WINDOW_MILLIS
) {

    private val fixes = ArrayList<WalkFix>()

    private var droppedByAccuracy = 0

    // 罗盘圆均值：直接累加 sin/cos 再 atan2，避免「359° 与 1° 平均成 180°」的经典错误
    private var compassSin = 0.0
    private var compassCos = 0.0
    private var compassCount = 0

    /** 已收有效样本数（过精度门槛后）。 */
    val sampleCount: Int get() = fixes.size

    /** 因精度差被剔除的点数。 */
    val droppedCount: Int get() = droppedByAccuracy

    /** 罗盘样本数。 */
    val compassSampleCount: Int get() = compassCount

    fun reset() {
        fixes.clear()
        droppedByAccuracy = 0
        compassSin = 0.0
        compassCos = 0.0
        compassCount = 0
    }

    /**
     * 喂一个定位点。
     *
     * @return `true` = 已接收；`false` = 被精度门槛剔除（会计入 [droppedCount]）
     */
    fun addFix(fix: WalkFix): Boolean {
        if (!fix.latDeg.isFinite() || !fix.lonDeg.isFinite()) return false
        if (fix.timeMillis <= 0L) return false
        prune(fix.timeMillis)
        if (isAccuracyBad(fix)) {
            droppedByAccuracy++
            return false
        }
        fixes.add(fix)
        return true
    }

    /** 喂一个罗盘航向（**真北**口径，即 [com.example.xiaofucamera.domain.model.DeviceOrientation.trueAzimuth]）。 */
    fun addCompassBearing(trueAzimuthDeg: Double) {
        if (!trueAzimuthDeg.isFinite()) return
        val rad = Math.toRadians(trueAzimuthDeg)
        compassSin += sin(rad)
        compassCos += cos(rad)
        compassCount++
    }

    /**
     * 实际生效的窗口长度（毫秒）。
     *
     * `max(windowMillis, (minSamples−1) × 采样间隔中位数)`，上限 [maxWindowMillis]。
     * 采样间隔取中位数而不是均值：定位回调偶尔丢一秒、偶尔补一帧，均值会被拉偏。
     */
    fun requiredWindowMillis(): Long {
        if (fixes.size < 2) return windowMillis
        val interval = medianIntervalMillis()
        val needed = (minSamples - 1).toLong() * interval
        return min(max(windowMillis, needed), maxWindowMillis)
    }

    /** 已经走了多久（毫秒）：首末样本时间差。 */
    fun elapsedMillis(): Long =
        if (fixes.size < 2) 0L else fixes.last().timeMillis - fixes.first().timeMillis

    /** 采集进度（界面每 0.5s 读一次；纯读，不改变内部状态）。 */
    fun progress(): WalkProgress {
        var walked = 0.0
        for (i in 1 until fixes.size) {
            walked += GeoMath.horizontalDistanceMeters(
                fixes[i - 1].lonDeg,
                fixes[i - 1].latDeg,
                fixes[i].lonDeg,
                fixes[i].latDeg
            )
        }
        return WalkProgress(
            samples = fixes.size,
            droppedByAccuracy = droppedByAccuracy,
            elapsedMillis = elapsedMillis(),
            walkedMeters = walked,
            requiredSamples = minSamples,
            requiredWindowMillis = requiredWindowMillis(),
            ready = isReady()
        )
    }

    /** 是否已满足「样本够 + 窗口满」，可以出结果了（UI 用它决定何时停止采集）。 */
    fun isReady(): Boolean =
        fixes.size >= minSamples && elapsedMillis() >= requiredWindowMillis()

    /**
     * 出结果。**不抛异常**：一切失败都走 [WalkCalibrationResult.Rejected]，
     * 因为拒绝在现场是常态（走歪了、站住了、GPS 差），必须能显示成人话。
     */
    fun evaluate(): WalkCalibrationResult {
        if (fixes.isEmpty()) {
            // 一个点都没留下时，"没收到定位"和"收到的全是 >10m 的坏点"必须分开报：
            // 前者去查权限/信号，后者去查是否在楼间/树下——现场处置完全不同。
            val reason = if (droppedByAccuracy > 0) {
                WalkRejectReason.ACCURACY
            } else {
                WalkRejectReason.NO_FIX
            }
            return WalkCalibrationResult.Rejected(
                reason,
                WalkGateReport(droppedByAccuracy = droppedByAccuracy, compassSamples = compassCount)
            )
        }

        val window = windowFixes()
        val report = measure(window)

        // ---- 闸门①：样本量与采样质量 ----
        if (window.size < minSamples) {
            val reason = if (droppedByAccuracy > 0 && droppedByAccuracy >= window.size) {
                // 「GPS 持续 >10m」：剔掉的比留下的还多，说明不是偶然一个坏点
                WalkRejectReason.ACCURACY
            } else {
                WalkRejectReason.TOO_FEW_SAMPLES
            }
            return WalkCalibrationResult.Rejected(reason, report)
        }
        if (report.windowMillis < requiredWindowMillis()) {
            return WalkCalibrationResult.Rejected(WalkRejectReason.WINDOW_NOT_FULL, report)
        }
        if (report.netDisplacementMeters < MIN_NET_DISPLACEMENT_M) {
            return WalkCalibrationResult.Rejected(WalkRejectReason.DISPLACEMENT, report)
        }

        // ---- 闸门②：三道质量闸门（对齐 vSite） ----
        if (report.stayFraction > STAY_FRACTION_MAX) {
            return WalkCalibrationResult.Rejected(WalkRejectReason.STOPS, report)
        }
        if (report.sideMoveEvaluable && report.sideMoveFraction > SIDE_FRACTION_MAX) {
            return WalkCalibrationResult.Rejected(WalkRejectReason.SIDE_MOVES, report)
        }
        if (report.rmsMeters > RMS_MAX_M) {
            return WalkCalibrationResult.Rejected(WalkRejectReason.LINEARITY, report)
        }

        // ---- 闸门③：航向收敛（σ 是"这点数据够不够定方向"的最终判据） ----
        if (!report.sigmaDeg.isFinite() || report.sigmaDeg > MAX_SIGMA_DEG) {
            return WalkCalibrationResult.Rejected(WalkRejectReason.LOW_CONFIDENCE, report)
        }

        // ---- 闸门④：没有罗盘就无从求差（不猜 0°，0° 等于"罗盘很准"的假结论） ----
        if (compassCount <= 0) {
            return WalkCalibrationResult.Rejected(WalkRejectReason.NO_COMPASS, report)
        }

        val compassBearing = compassMeanDeg()
        val heading = CalibrationSolution.normalize180(compassBearing - report.walkBearingDeg)
        val confidence = ((MAX_SIGMA_DEG - report.sigmaDeg) / MAX_SIGMA_DEG).coerceIn(0.0, 1.0)

        return WalkCalibrationResult.Solved(
            solution = CalibrationSolution(
                headingDeg = heading,
                confidence = confidence,
                source = CalibrationSource.WALK_SOLVE,
                sampleCount = window.size,
                sigmaDeg = report.sigmaDeg
            ),
            report = report.copy(compassBearingDeg = compassBearing)
        )
    }

    // ---------------------------------------------------------------- 内部

    /** 只保留 [maxWindowMillis] 内的点（防止长时间挂着采集把内存堆满）。 */
    private fun prune(nowMillis: Long) {
        val cutoff = nowMillis - maxWindowMillis
        while (fixes.isNotEmpty() && fixes.first().timeMillis < cutoff) {
            fixes.removeAt(0)
        }
    }

    /**
     * 精度门槛。
     *
     * `accuracyM <= 0` 表示**设备未提供**精度（`Location.hasAccuracy()` = false），
     * 这种情况放行但按最差值参与后续弦长估算——不能因为"没告诉我精度"就当成完美定位。
     */
    private fun isAccuracyBad(fix: WalkFix): Boolean =
        fix.accuracyM > 0.0 && fix.accuracyM > MAX_ACCURACY_M

    /** 窗口内的点：取最近 [requiredWindowMillis] 毫秒。 */
    private fun windowFixes(): List<WalkFix> {
        if (fixes.isEmpty()) return emptyList()
        val end = fixes.last().timeMillis
        val start = end - requiredWindowMillis()
        val inWindow = fixes.filter { it.timeMillis >= start }
        // ⚠️ 边界点必须保留：requiredWindow = (minSamples−1) × 采样间隔 恰好等于
        // 「minSamples 个点」的跨度，按 `>= start` 严格筛会把**第一个点**筛掉，
        // 于是 20 点的轨迹自己把自己判成"样本不足"。不足时取最后 minSamples 个点。
        return if (inWindow.size >= minSamples) inWindow else fixes.takeLast(minSamples)
    }

    private fun medianIntervalMillis(): Long {
        if (fixes.size < 2) return windowMillis
        val diffs = ArrayList<Long>(fixes.size - 1)
        for (i in 1 until fixes.size) {
            val d = fixes[i].timeMillis - fixes[i - 1].timeMillis
            if (d > 0) diffs.add(d)
        }
        if (diffs.isEmpty()) return windowMillis
        diffs.sort()
        return diffs[diffs.size / 2].coerceAtLeast(1L)
    }

    /** 罗盘圆均值（度，0~360）。 */
    private fun compassMeanDeg(): Double {
        val deg = Math.toDegrees(atan2(compassSin, compassCos))
        return (deg % 360.0 + 360.0) % 360.0
    }

    /**
     * 一次算齐所有诊断量。
     *
     * 局部平面：以窗口首点为原点，用 [GeoMath] 的椭球数学算 east/north（米）。
     * 不用「经纬度差 × 常数」——那在高纬度/大窗口下会把方向拧歪，
     * 而这正是我们要测的量。
     */
    private fun measure(window: List<WalkFix>): WalkGateReport {
        if (window.size < 2) {
            return WalkGateReport(
                acceptedFixes = window.size,
                droppedByAccuracy = droppedByAccuracy,
                compassSamples = compassCount
            )
        }
        val origin = window.first()
        val east = DoubleArray(window.size)
        val north = DoubleArray(window.size)
        for (i in window.indices) {
            val f = window[i]
            val d = GeoMath.horizontalDistanceMeters(origin.lonDeg, origin.latDeg, f.lonDeg, f.latDeg)
            val b = Math.toRadians(GeoMath.bearingDegrees(origin.lonDeg, origin.latDeg, f.lonDeg, f.latDeg))
            east[i] = d * sin(b)
            north[i] = d * cos(b)
        }

        // ---- 累计路程 / 净位移 / 停留占比 ----
        var walked = 0.0
        var staticSegments = 0
        for (i in 1 until window.size) {
            val dtMs = window[i].timeMillis - window[i - 1].timeMillis
            val dist = hypot(east[i] - east[i - 1], north[i] - north[i - 1])
            walked += dist
            if (isStaticSegment(window[i], dtMs, dist)) staticSegments++
        }
        val netDisplacement = hypot(east.last() - east.first(), north.last() - north.first())
        val stayFraction = staticSegments.toDouble() / (window.size - 1)

        // ---- 主轴拟合（最小二乘 → 主方向） ----
        val meanE = east.average()
        val meanN = north.average()
        var sxx = 0.0
        var syy = 0.0
        var sxy = 0.0
        for (i in window.indices) {
            val de = east[i] - meanE
            val dn = north[i] - meanN
            sxx += de * de
            syy += dn * dn
            sxy += de * dn
        }
        // 主方向角：2θ = atan2(2·Sxy, Sxx − Syy)，θ 为 (east, north) 平面内相对东轴的角度
        val theta = 0.5 * atan2(2.0 * sxy, sxx - syy)
        var dirE = cos(theta)
        var dirN = sin(theta)
        // 主轴无向：用净位移定符号（人走的方向，不是它的反向）
        val netE = east.last() - east.first()
        val netN = north.last() - north.first()
        if (dirE * netE + dirN * netN < 0.0) {
            dirE = -dirE
            dirN = -dirN
        }
        val walkBearing = (Math.toDegrees(atan2(dirE, dirN)) % 360.0 + 360.0) % 360.0

        // ---- 残差 RMS 与 σ ----
        var sumSqPerp = 0.0
        var sumSqAlong = 0.0
        for (i in window.indices) {
            val de = east[i] - meanE
            val dn = north[i] - meanN
            val along = de * dirE + dn * dirN
            val perp = -de * dirN + dn * dirE
            sumSqPerp += perp * perp
            sumSqAlong += along * along
        }
        val rms = sqrt(sumSqPerp / window.size)
        // 直线拟合的斜率不确定度（弧度）≈ σ_perp / √(Σ沿轴离差²)；
        // 分子是残差、分母随「走得多远」增长 → 天然满足 σ ∝ 1/√n 的收敛口径。
        val sigmaDeg = if (sumSqAlong > 0.0) {
            Math.toDegrees(rms / sqrt(sumSqAlong))
        } else {
            Double.NaN
        }

        // ---- 侧移占比（长弦） ----
        val meanAccuracy = window.map { if (it.accuracyM > 0.0) it.accuracyM else MAX_ACCURACY_M }
            .average()
        val meanSegLen = walked / (window.size - 1)
        val side = sideMoveFraction(window, east, north, walkBearing, meanAccuracy, meanSegLen)

        return WalkGateReport(
            acceptedFixes = window.size,
            droppedByAccuracy = droppedByAccuracy,
            windowMillis = window.last().timeMillis - window.first().timeMillis,
            walkedMeters = walked,
            netDisplacementMeters = netDisplacement,
            stayFraction = stayFraction,
            sideMoveFraction = side.first,
            sideMoveEvaluable = side.second,
            rmsMeters = rms,
            sigmaDeg = sigmaDeg,
            compassSamples = compassCount,
            walkBearingDeg = walkBearing
        )
    }

    /**
     * 一段位移是否算「静止」。
     *
     * 优先用平台速度（`Location.getSpeed()`，多普勒/载波相位推算，比位移反推准得多）；
     * 没有速度时用两条代理判据：
     * 1. `位移/时间 < 0.1 m/s`（vSite 口径）；
     * 2. `位移 < 0.5 × 精度`（噪声级位移）——**必须有这一条**：
     *    2s 采样下由位移反推的速度噪声可达 2.5m/s，只看速度会把"站着"判成"在走"。
     */
    private fun isStaticSegment(fix: WalkFix, dtMs: Long, dist: Double): Boolean {
        val speed = fix.speedMps
        if (speed != null && speed.isFinite()) return speed < STATIC_SPEED_MPS
        if (dtMs > 0) {
            val derived = dist / (dtMs / 1000.0)
            if (derived < STATIC_SPEED_MPS) return true
        }
        // 精度未知（0）时**不能用位移代理**：不知道噪声尺度，就无法判断"这点位移是走出来的
        // 还是噪声"。此时只信速度判据（上面两条），宁可少判静止也不能把正常行走判成停留。
        val acc = fix.accuracyM
        if (acc <= 0.0) return false
        return dist < STATIC_DISPLACEMENT_ACCURACY_FACTOR * acc
    }

    /**
     * 侧移占比：在**长弦**上判方向，返回 `(占比, 是否可评估)`。
     *
     * 弦长门槛 = [SIDE_CHORD_ACCURACY_FACTOR] × 平均精度。弦太短时噪声本身就能让方向
     * 偏出 22.5°，此时**跳过闸门**（不可评估）而不是硬拒——否则民用 GPS 下
     * "走得很直"会被判成"横着走"，这是本批最容易踩的坑。
     */
    private fun sideMoveFraction(
        window: List<WalkFix>,
        east: DoubleArray,
        north: DoubleArray,
        walkBearingDeg: Double,
        meanAccuracyM: Double,
        meanSegLenM: Double
    ): Pair<Double, Boolean> {
        val chordNeed = SIDE_CHORD_ACCURACY_FACTOR * meanAccuracyM
        if (meanSegLenM <= 0.0 || window.size < 3) return 0.0 to false
        var span = max(2, kotlin.math.ceil(chordNeed / meanSegLenM).toInt())
        // 弦至少跨 1/4 窗口、至多跨一半：短了没意义，长了样本太少
        span = max(span, window.size / 4)
        if (span > (window.size - 1) / 2) return 0.0 to false

        var sideCount = 0
        var total = 0
        for (i in 0..(window.size - 1 - span)) {
            val de = east[i + span] - east[i]
            val dn = north[i + span] - north[i]
            val chord = hypot(de, dn)
            if (chord <= 0.0) {
                total++
                sideCount++ // 原地不动的一段不算"方向一致"
                continue
            }
            val bearing = Math.toDegrees(atan2(de, dn))
            if (abs(CalibrationSolution.normalize180(bearing - walkBearingDeg)) > SIDE_MOVE_ANGLE_DEG) {
                sideCount++
            }
            total++
        }
        if (total == 0) return 0.0 to false
        return sideCount.toDouble() / total to true
    }

    companion object {

        /** 滑动窗口（毫秒）——对齐 vSite `GNSS_PATH_TIME_LIMIT_SECONDS = 15`。 */
        const val WINDOW_MILLIS: Long = 15_000L

        /** 窗口硬上限（毫秒）：采样率极低时窗口最多延到 60s。 */
        const val MAX_WINDOW_MILLIS: Long = 60_000L

        /** 有效样本下限——对齐用户批复「样本 <20 拒绝出结果」。 */
        const val MIN_SAMPLES: Int = 20

        /**
         * 水平精度门槛（米）。vSite 是 **0.04**（RTK 口径），这里降级到民用 GPS。
         * 高于此值的点整点剔除，不参与拟合。
         */
        const val MAX_ACCURACY_M: Double = 10.0

        /** 静止判定速度（米/秒）——vSite `SPEED_THRESHOLD_METERS_PER_SECOND`。 */
        const val STATIC_SPEED_MPS: Double = 0.1

        /** 无平台速度时的静止代理：位移小于「精度 × 此系数」视为没动。 */
        const val STATIC_DISPLACEMENT_ACCURACY_FACTOR: Double = 0.5

        /** 停留点占比上限——vSite `STAY_THRESHOLD_FRACTION`。 */
        const val STAY_FRACTION_MAX: Double = 0.20

        /** 侧移判定角（度）——vSite `SIDE_MOVE_INDICATOR_DEGREES`。 */
        const val SIDE_MOVE_ANGLE_DEG: Double = 22.5

        /** 侧移占比上限——vSite `SIDE_MOVE_THRESHOLD_FRACTION`。 */
        const val SIDE_FRACTION_MAX: Double = 0.30

        /** 侧移判定所需的最小弦长 = 精度 × 此系数（民用降级点，见类注释）。 */
        const val SIDE_CHORD_ACCURACY_FACTOR: Double = 4.0

        /**
         * 直线度闸门：垂直残差 RMS 上限（米）。
         *
         * vSite 的 `CalculateDistanceRms` 具体阈值未导出（B 级），这里按民用 GPS 取 5m：
         * 10m 精度下 3~5m 的残差是正常噪声，超过 5m 说明轨迹本身在弯或横着走。
         */
        const val RMS_MAX_M: Double = 5.0

        /** 净位移下限（米）：太短则方向不可分辨，与 σ 闸门互为兜底。 */
        const val MIN_NET_DISPLACEMENT_M: Double = 8.0

        /**
         * 航向标准差上限（度）。超过它说明「这点数据定不出方向」，宁可拒绝也不给错值。
         *
         * 量级参考：20 点、走 20m、残差 3m → σ ≈ 3/√(20·20²/12) ≈ 7°。
         * 取 15° 是"允许用，但界面必须显示可信度"的界线。
         */
        const val MAX_SIGMA_DEG: Double = 15.0
    }
}
