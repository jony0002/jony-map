package com.example.xiaofucamera.core.ar

/**
 * 陀螺漂移的**在线**跟踪器（D2.5 任务 2 的落地外壳）。
 *
 * ## 它解决什么
 *
 * [GyroDriftCorrector] 只做"给我若干段观测，我算中位数"。真正的难点在**怎么切段**：
 * 现场用户不是"走 50m 然后停下让我算"，而是一直走着、时不时停下看图、偶尔转个身。
 * 本类负责把连续的 GNSS 点流切成一段段"够长、够直、够快"的观测，喂给校正器。
 *
 * ## 与初始对齐的分工（关键，别混）
 *
 * | 阶段 | 谁负责 | 为什么 |
 * |---|---|---|
 * | 初始对齐（陀螺零点 → 真北） | 行走校准对话框 / 一键对齐桥边 | 零点是**任意**的，必须先有一个绝对基准 |
 * | 在线校偏（真北 → 不漂走） | 本类 | 已有绝对基准，只需把它按住 |
 *
 * 因此本类**只在已对齐后启用**，且要求"手机朝向 ≈ 行进方向"——
 * 这条闸门在初始对齐时是**无意义**的（那时两者差多少都是未知的），
 * 但对在线校偏是**必需**的：手机斜着拿时的夹角会被误当成漂移。
 *
 * ## 切段规则
 *
 * 1. 速度 ≥ [GyroDriftCorrector.MIN_SPEED_MPS] 的点才进段（站着不算）；
 * 2. 段内累计距离 ≥ [segmentLengthM] → 收段并评估；
 * 3. 中途停下（速度掉下去）且已有 ≥ [GyroDriftCorrector.MIN_LENGTH_M] → 提前收段；
 * 4. 段内超过 [maxSegmentMillis] 强制收段——十几分钟的一"段"里漂移本身就在变，
 *    摊平它没有意义。
 *
 * 段的"行进航向"取**首末点连线方位角**（不是逐点平均）：逐点平均在 S 形路径上
 * 会给出一个谁都没走过的方向，而首末连线至少是真实位移方向。
 *
 * ## 为什么不直接改 `headingOffsetDeg`
 *
 * 本类**只算不动**：把算出的修正量交出去，由 ViewModel 决定是否写回
 * [com.example.xiaofucamera.core.GameRotationSource]。这样"什么时候允许改朝向"
 * 这个业务判断留在 ViewModel（那里才知道当前是不是在拍、有没有一键对齐过）。
 *
 * 纯 JVM、无 Android 依赖。
 */
class GyroDriftTracker(
    /** 一段的目标长度（米）。超过即收段。 */
    private val segmentLengthM: Double = 30.0,
    /** 一段的最长时长（毫秒）。超时强制收段。 */
    private val maxSegmentMillis: Long = 120_000L,
    /** 最多保留多少段历史（滚动窗口）。 */
    private val maxSegments: Int = 7
) {

    /** 一次定位观测 + 当时的渲染朝向。 */
    data class Sample(
        val latDeg: Double,
        val lonDeg: Double,
        val timeMillis: Long,
        val speedMps: Double,
        /** 当时**渲染实际使用**的朝向（已含对齐偏移），度。 */
        val cameraHeadingDeg: Double
    )

    /** 一段走完的产出。 */
    data class SegmentReport(
        /** 该段解出的漂移量（度，`cameraHeading − walkBearing`），`(−180,180]`。 */
        val driftDeg: Double,
        val walkBearingDeg: Double,
        val cameraHeadingDeg: Double,
        val lengthM: Double,
        val durationMillis: Long,
        val accepted: Boolean,
        val rejectReason: GyroDriftCorrector.RejectReason?
    )

    // ---- 当前段累积 ----
    private var segStartLat = Double.NaN
    private var segStartLon = Double.NaN
    private var segStartTime = 0L
    private var segLastLat = Double.NaN
    private var segLastLon = Double.NaN
    private var segLastTime = 0L
    private var segDistanceM = 0.0
    private var segHeadingSin = 0.0
    private var segHeadingCos = 0.0
    private var segHeadingCount = 0
    /** 段内朝向累计转角（用于估转速），度。 */
    private var segTurnAbsDeg = 0.0
    private var segLastHeading = Double.NaN
    private var segLastSpeed = 0.0
    private var segSpeedSum = 0.0
    private var segSpeedCount = 0

    /** 已收的段（滚动窗口，最新在末尾）。 */
    private val history = ArrayList<GyroDriftCorrector.Segment>()

    /** 最近一次收段报告；`null` = 还没收过段。 */
    var lastReport: SegmentReport? = null
        private set

    /** 已收段数（含被拒的）。 */
    val segmentCount: Int get() = history.size + rejectedCount

    private var rejectedCount = 0

    /** 当前段已累计的距离（米），供角标/日志显示进度。 */
    val currentSegmentMeters: Double get() = segDistanceM

    fun reset() {
        segStartLat = Double.NaN
        segStartLon = Double.NaN
        segStartTime = 0L
        segLastLat = Double.NaN
        segLastLon = Double.NaN
        segLastTime = 0L
        segDistanceM = 0.0
        segHeadingSin = 0.0
        segHeadingCos = 0.0
        segHeadingCount = 0
        segTurnAbsDeg = 0.0
        segLastHeading = Double.NaN
        segLastSpeed = 0.0
        segSpeedSum = 0.0
        segSpeedCount = 0
        history.clear()
        rejectedCount = 0
        lastReport = null
    }

    /**
     * 喂一个点。
     *
     * @return 若本次调用**刚好收了一段**，返回该段报告；否则 `null`
     */
    fun onSample(sample: Sample): SegmentReport? {
        if (!sample.latDeg.isFinite() || !sample.lonDeg.isFinite()) return null
        if (!sample.cameraHeadingDeg.isFinite()) return null

        val moving = sample.speedMps >= GyroDriftCorrector.MIN_SPEED_MPS

        // 段还没开：只有"在走"才开段。站着的时间直接丢弃，不产生零长度段
        if (segStartLat.isNaN()) {
            if (!moving) return null
            openSegment(sample)
            return null
        }

        // 段已开但用户停下了：够长就提前收段，不够长就整段作废重开
        if (!moving) {
            val report = if (segDistanceM >= GyroDriftCorrector.MIN_LENGTH_M) {
                closeSegment(sample.timeMillis)
            } else {
                abandonSegment()
                null
            }
            return report
        }

        // 正常推进：累加距离与朝向
        val stepM = GeoMath.horizontalDistanceMeters(
            segLastLon, segLastLat, sample.lonDeg, sample.latDeg
        )
        // 单步位移 > 50m 的"瞬移"（基站切换/定位跳变）会把航向带歪，直接作废本段
        if (stepM > MAX_STEP_M) {
            abandonSegment()
            openSegment(sample)
            return null
        }
        segDistanceM += stepM
        segLastLat = sample.latDeg
        segLastLon = sample.lonDeg
        segLastTime = sample.timeMillis
        segLastSpeed = sample.speedMps
        segSpeedSum += sample.speedMps
        segSpeedCount++

        val rad = Math.toRadians(sample.cameraHeadingDeg)
        segHeadingSin += kotlin.math.sin(rad)
        segHeadingCos += kotlin.math.cos(rad)
        segHeadingCount++

        // 逐点转角累加 → 转速（度/秒）。转角用最短有向差，避免 0/360 跨界
        if (segLastHeading.isFinite()) {
            segTurnAbsDeg += kotlin.math.abs(
                GameRotationMath.normalizeSigned(sample.cameraHeadingDeg - segLastHeading)
            )
        }
        segLastHeading = sample.cameraHeadingDeg

        val reached = segDistanceM >= segmentLengthM
        val timeout = sample.timeMillis - segStartTime >= maxSegmentMillis
        return if (reached || timeout) closeSegment(sample.timeMillis) else null
    }

    private fun openSegment(sample: Sample) {
        segStartLat = sample.latDeg
        segStartLon = sample.lonDeg
        segStartTime = sample.timeMillis
        segLastLat = sample.latDeg
        segLastLon = sample.lonDeg
        segLastTime = sample.timeMillis
        segDistanceM = 0.0
        segHeadingSin = 0.0
        segHeadingCos = 0.0
        segHeadingCount = 0
        segTurnAbsDeg = 0.0
        segLastHeading = sample.cameraHeadingDeg
        segLastSpeed = sample.speedMps
        segSpeedSum = sample.speedMps
        segSpeedCount = 1
    }

    private fun abandonSegment() {
        segStartLat = Double.NaN
        segStartLon = Double.NaN
        segStartTime = 0L
        segLastLat = Double.NaN
        segLastLon = Double.NaN
        segDistanceM = 0.0
        segHeadingCount = 0
        segHeadingSin = 0.0
        segHeadingCos = 0.0
        segTurnAbsDeg = 0.0
        segLastHeading = Double.NaN
        segSpeedSum = 0.0
        segSpeedCount = 0
    }

    /** 收段：算出该段观测并入库，返回报告。 */
    private fun closeSegment(nowMillis: Long): SegmentReport? {
        if (segHeadingCount == 0 || segDistanceM < 1.0) {
            abandonSegment()
            return null
        }
        val duration = (nowMillis - segStartTime).coerceAtLeast(1L)
        val walkBearing = GeoMath.bearingDegrees(segStartLon, segStartLat, segLastLon, segLastLat)
        // 段内朝向取圆均值（不能算术平均：跨 0/360 会被拉成 180）
        val cameraHeading = GameRotationMath.normalize360(
            Math.toDegrees(kotlin.math.atan2(segHeadingSin, segHeadingCos))
        )
        val drift = GameRotationMath.normalizeSigned(cameraHeading - walkBearing)
        val turnRate = segTurnAbsDeg / (duration / 1000.0)
        val meanSpeed = if (segSpeedCount > 0) segSpeedSum / segSpeedCount else 0.0

        val segment = GyroDriftCorrector.Segment(
            offsetDeg = drift,
            // 手机朝向与行进方向的夹角：**取绝对值**，斜着拿无论偏左偏右都该拒
            cameraTravelAngleDeg = kotlin.math.abs(drift),
            turnRateDps = turnRate,
            lengthM = segDistanceM,
            meanSpeedMps = meanSpeed
        )
        val reason = GyroDriftCorrector.rejectOf(segment)
        if (reason == null) {
            history += segment
            while (history.size > maxSegments) history.removeAt(0)
        } else {
            rejectedCount++
        }
        val report = SegmentReport(
            driftDeg = drift,
            walkBearingDeg = walkBearing,
            cameraHeadingDeg = cameraHeading,
            lengthM = segDistanceM,
            durationMillis = duration,
            accepted = reason == null,
            rejectReason = reason
        )
        lastReport = report
        abandonSegment()
        return report
    }

    /**
     * 当前应施加的修正量（度）。
     *
     * 含义：**把渲染朝向减掉这个量**就回到真北。`null` = 还没有可用段
     * （段数不足 [MIN_SEGMENTS_FOR_CORRECTION] 或全部被拒）。
     *
     * 为什么至少要 2 段：单段的"手机朝向 vs 行进方向"夹角里混着**持机习惯角**
     * （人走路时手机天然偏 5°~10°）。两段以上且中位数稳定，才更像真漂移。
     */
    fun correctionDeg(): Double? {
        if (history.size < MIN_SEGMENTS_FOR_CORRECTION) return null
        val result = GyroDriftCorrector.evaluate(history)
        val offset = result.offsetDeg ?: return null
        return offset.coerceIn(-MAX_CORRECTION_DEG, MAX_CORRECTION_DEG)
    }

    /** 已收段的中位数解（不做夹取，供日志对照）。 */
    fun rawCorrectionDeg(): Double? = GyroDriftCorrector.evaluate(history).offsetDeg

    /** 已通过闸门的段数。 */
    val acceptedSegments: Int get() = history.size

    companion object {
        /** 单步位移超过此值视为定位跳变（米）。 */
        const val MAX_STEP_M: Double = 50.0

        /** 允许自动校偏所需的最少通过段数。 */
        const val MIN_SEGMENTS_FOR_CORRECTION: Int = 2

        /**
         * 小于此幅度的修正**不施加**（度）。
         *
         * 1° 以内的"漂移"与 GNSS 航向噪声、持机晃动同量级，改了也说不清是修好了还是抖了；
         * 反复施加小量还会让朝向在两三个值之间来回蹭。
         */
        const val MIN_APPLY_DEG: Double = 1.0

        /**
         * 单次自动修正的最大幅度（度）。
         *
         * 超过这个量更可能是"持机习惯角"或 GNSS 偏置，不是陀螺漂移——
         * 陀螺漂移是 0.5~3°/min 量级，十几分钟也就几度。硬夹住，宁可不修
         * 也不要把一个对齐好的朝向掰歪。
         */
        const val MAX_CORRECTION_DEG: Double = 8.0
    }
}
