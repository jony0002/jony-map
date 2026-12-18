package com.example.xiaofucamera.core.ar

import java.util.Locale

/**
 * 站定采集原点采样器（V1.5-004 / P0-2 子项 B；12-15 R30 拍板）。
 *
 * ## 流程（唯一入口：点击「原点」过 [ArOriginGate] + [OriginQualityGate]（红态先二次确认）后启动）
 *
 * 1. **采集**：站定不动，逐个新解入样（`acc ≤ [qualifiedAccM]`（复用绿门 5m）才算合格样本；
 *    精度差的新解**不入样也不推进度**——凑数样本只会把中位数拖歪）。
 * 2. **达标写入**：同时满足 已用时长 ≥ [minDurationMillis]（30s）**且** 合格样本 ≥ [minSamples]（8）
 *    → 输出 [Result.Write]（经/纬/海拔**分量中位数**，不是均值）。
 * 3. **离散超限 → 提示继续等**：合格样本两两最大距离 > [maxSpreadM]（复用绿门 2.0）时输出
 *    [Status.SPREAD_TOO_BIG]，**滑动淘汰最老样本**继续收（不立刻作废整段——人刚站定头几个解
 *    往往带着走动残差，等它们滑出窗口就干净了）。
 * 4. **断解暂停**：距上个合格解超过 [stallPauseMillis]（10s）→ 计时暂停（防断流期凑墙钟），
 *    状态 [Status.STALLED]；新解到达即恢复。
 * 5. **最长等待**：已用时长（不含暂停段）≥ [maxWaitMillis]（60s）仍未达标 →
 *    **低精度原点**分支：有定位且 最新合格解 `acc ≤ [lowPrecisionMaxAccM]`（复用
 *    [ArOriginGate.MAX_ACCURACY_M]=15m，与原点按钮红灯门槛同源，Q4）且 合格样本 ≥
 *    [lowPrecisionMinSamples]（3）→ 输出 [Result.ConfirmLowPrecision]（**必须弹确认框，
 *    用户明确点"仍要设"才写，⛔ 禁止静默放行**）；不满足 → [Status.WAIT_MORE]（提示再等）。
 * 6. **作废**：ACC > 5m 持续 / NO_FIX / 移动（速度门由上游 ArOriginGate 管）→ 上游调
 *    [abort]，整段重来（保持期安全边界同源，不放宽）。
 *
 * ## 为什么写分量中位数、为什么仍要 7.3 手动平移锚点
 *
 * 均值与中位数都只能压**随机抖动**（零均值噪声，σ/√N 或中位数收敛），**压不掉系统偏差**
 * （多径、电离层/对流层、林冠遮挡、坐标/高程基准偏移、手机天线相位中心偏移——这些是单向
 * 偏移，平均再多次也留在原点上）。因此 **7.3 手动平移锚点（锚点=校准偏移快照）仍为必要
 * 功能**，本轮不改、不弱化；原点的"绝对正确"仍要靠现场对齐/锚点校准兜底，中位数只让
 * "同一个位置重复报的值"更稳。低精度原点写入后状态行须提示「建议用 7.3 平移锚点微调」。
 *
 * 本类**不用墙钟算时长**：调用方传单调时钟（`SystemClock.elapsedRealtime`）。
 */
class StationaryOriginSampler(
    private val minDurationMillis: Long = MIN_DURATION_MILLIS,
    private val maxWaitMillis: Long = MAX_WAIT_MILLIS,
    private val minSamples: Int = MIN_SAMPLES,
    private val maxSpreadM: Double = OriginQualityGate.MAX_SPREAD_M,
    private val qualifiedAccM: Double = OriginQualityGate.MAX_ACCURACY_M,
    private val lowPrecisionMaxAccM: Double = ArOriginGate.MAX_ACCURACY_M,
    private val lowPrecisionMinSamples: Int = LOW_PRECISION_MIN_SAMPLES,
    private val stallPauseMillis: Long = STALL_PAUSE_MILLIS
) {

    /** 采集中的状态（UI 按它提示）。 */
    enum class Status {
        /** 正常采集（含"还没收满最短时长"）。 */
        COLLECTING,

        /** 离散超限：提示"离散偏大，继续站定"（滑动淘汰继续收）。 */
        SPREAD_TOO_BIG,

        /** 断解暂停：提示"没有新解（等好解）"，计时暂停。 */
        STALLED,

        /** 60s 到点但低精度原点条件也不满足：提示"再等一会儿"。 */
        WAIT_MORE
    }

    /** 采集的输出。 */
    sealed class Result {
        /** 达标：写分量中位数原点。 */
        data class Write(
            val lonDeg: Double,
            val latDeg: Double,
            val altM: Double?,
            val accuracyM: Double,
            val sampleCount: Int,
            val maxAccuracyM: Double,
            val elapsedMillis: Long
        ) : Result()

        /** 最长等待到点：条件够 → 弹低精度确认框（列 精度/离散/样本数/等待秒数）。 */
        data class ConfirmLowPrecision(
            val accuracyM: Double,
            val spreadM: Double,
            val sampleCount: Int,
            val elapsedMillis: Long
        ) : Result()
    }

    /** 一次喂解的结论（采集中 `result` 为 `null`）。 */
    data class Tick(
        val status: Status,
        val result: Result?,
        val sampleCount: Int,
        val spreadM: Double,
        val elapsedMillis: Long,
        val remainSeconds: Int
    )

    /** 合格样本（时间升序）。 */
    private data class SampledFix(
        val wallMillis: Long,
        val lonDeg: Double,
        val latDeg: Double,
        val altM: Double?,
        val accuracyM: Double
    )

    private val samples = ArrayList<SampledFix>()

    /** 窗口起点 = 启动时刻。 */
    private var startMillis = 0L

    /** 已结算的断解段累计（断解时长全额不计时）。 */
    private var pausedTotalMillis = 0L

    /** 上一个合格样本时刻（判断断解）。 */
    private var lastSampleMillis = 0L

    private var started = false
    private var finished = false

    val isRunning: Boolean get() = started && !finished
    val sampleCount: Int get() = samples.size

    /** 启动采集。 */
    fun start(nowElapsedMillis: Long) {
        reset()
        started = true
        startMillis = nowElapsedMillis
    }

    /** 整段作废重来（ACC 持续破线 / NO_FIX / 用户取消）。 */
    fun abort() = reset()

    private fun reset() {
        samples.clear()
        started = false
        finished = false
        startMillis = 0L
        pausedTotalMillis = 0L
        lastSampleMillis = 0L
    }

    /**
     * 已用时长（毫秒）。**断解段全额扣除**：距上个合格解超过 [stallPauseMillis] 的时段
     * （含尚未被新解结算的"正卡在断解中"时段）一律不计——防断流期凑墙钟。
     */
    fun elapsedMillis(nowElapsedMillis: Long): Long {
        if (!started) return 0L
        var paused = pausedTotalMillis
        if (lastSampleMillis > 0L) {
            val gap = (nowElapsedMillis - lastSampleMillis).coerceAtLeast(0L)
            if (gap >= stallPauseMillis) paused += gap
        }
        return (nowElapsedMillis - startMillis - paused).coerceAtLeast(0L)
    }

    /**
     * 喂一个新解（调用方负责按 `Location.time` 去重）。
     *
     * @param accuracyM 该解水平精度；非有限/超 [qualifiedAccM] 按坏解处理（不入样）
     * @param altM 该解海拔（可为 null；写中位数用）
     */
    fun onFix(
        lonDeg: Double,
        latDeg: Double,
        altM: Double?,
        accuracyM: Double,
        nowElapsedMillis: Long
    ): Tick {
        if (!started || finished) {
            return Tick(Status.COLLECTING, null, sampleCount, spreadM(), 0L, 0)
        }

        val gap = if (lastSampleMillis > 0L) {
            (nowElapsedMillis - lastSampleMillis).coerceAtLeast(0L)
        } else {
            0L
        }
        // 跨过了断解段：这段墙钟全额不计时（⛔ 先结算再算 elapsed，顺序不能反）
        val bridgedStall = gap >= stallPauseMillis
        if (bridgedStall) {
            pausedTotalMillis += gap
        }

        val good = accuracyM.isFinite() && accuracyM > 0.0 && accuracyM <= qualifiedAccM &&
            lonDeg.isFinite() && latDeg.isFinite()
        if (good) {
            samples.add(SampledFix(nowElapsedMillis, lonDeg, latDeg, altM, accuracyM))
            lastSampleMillis = nowElapsedMillis
        }

        val elapsed = elapsedMillis(nowElapsedMillis)
        val spread = spreadM()

        // ① 达标：30s 且 ≥8 个合格样本，且离散在绿门内 → 写分量中位数
        if (elapsed >= minDurationMillis && samples.size >= minSamples && spread <= maxSpreadM) {
            finished = true
            return Tick(Status.COLLECTING, writeResult(elapsed), samples.size, spread, elapsed, 0)
        }

        // ② 最长等待到点 → 低精度原点分支（⛔ 必须确认，禁止静默放行）
        if (elapsed >= maxWaitMillis) {
            val latestAcc = samples.lastOrNull()?.accuracyM ?: Double.NaN
            if (samples.size >= lowPrecisionMinSamples && latestAcc.isFinite() &&
                latestAcc > 0.0 && latestAcc <= lowPrecisionMaxAccM
            ) {
                finished = true
                return Tick(
                    Status.COLLECTING,
                    Result.ConfirmLowPrecision(
                        accuracyM = latestAcc,
                        spreadM = spread,
                        sampleCount = samples.size,
                        elapsedMillis = elapsed
                    ),
                    samples.size,
                    spread,
                    elapsed,
                    0
                )
            }
            // 条件不够：只提示再等（不给出任何写入路径）
            return Tick(Status.WAIT_MORE, null, samples.size, spread, elapsed, 0)
        }

        // ③ 离散超限：滑动淘汰最老样本（把走动残差滑出去），提示继续站定
        if (samples.size >= minSamples && spread > maxSpreadM) {
            if (samples.size > minSamples) samples.removeAt(0)
            return Tick(Status.SPREAD_TOO_BIG, null, samples.size, spread, elapsed, remainSeconds(elapsed))
        }

        // ④ 断解：刚跨过断解段（或正卡在断解中）→ 提示"没有新解"，计时已暂停
        if (bridgedStall || (lastSampleMillis > 0L && nowElapsedMillis - lastSampleMillis >= stallPauseMillis)) {
            return Tick(Status.STALLED, null, samples.size, spread, elapsed, remainSeconds(elapsed))
        }

        return Tick(Status.COLLECTING, null, samples.size, spread, elapsed, remainSeconds(elapsed))
    }

    private fun remainSeconds(elapsed: Long): Int {
        val target = if (samples.size >= minSamples) maxWaitMillis else minDurationMillis
        return ((target - elapsed).coerceAtLeast(0L) / 1000L).toInt()
    }

    private fun writeResult(elapsed: Long): Result.Write {
        val accAvg = samples.map { it.accuracyM }.average().takeIf { it.isFinite() } ?: Double.NaN
        return Result.Write(
            lonDeg = median(samples.map { it.lonDeg }),
            latDeg = median(samples.map { it.latDeg }),
            altM = samples.mapNotNull { it.altM }.takeIf { it.isNotEmpty() }?.let { median(it) },
            accuracyM = accAvg,
            sampleCount = samples.size,
            maxAccuracyM = samples.maxOf { it.accuracyM },
            elapsedMillis = elapsed
        )
    }

    /** 合格样本的两两最大距离（米；复用绿门口径）。 */
    fun spreadM(): Double = OriginQualityGate.maxPairwiseM(
        samples.map { FixSample(it.wallMillis, it.lonDeg, it.latDeg, it.accuracyM) }
    )

    /**
     * 低精度原点确认后取写入值：当前样本的分量中位数（⛔ 只在 [Result.ConfirmLowPrecision]
     * 被用户确认后调用——确认前不存在任何写入路径）。
     * 样本数少于 [lowPrecisionMinSamples] 时返回 null（理论不可达，防御用）。
     */
    fun medianWrite(elapsedMillis: Long = 0L): Result.Write? {
        if (!started || samples.size < lowPrecisionMinSamples) return null
        return writeResult(elapsedMillis)
    }

    /** 当前（不喂新解）是否正处在断解中：距上个合格解 ≥ [stallPauseMillis]。UI 定时器轮询用。 */
    fun isStalledAt(nowElapsedMillis: Long): Boolean =
        started && !finished && lastSampleMillis > 0L &&
            nowElapsedMillis - lastSampleMillis >= stallPauseMillis

    /** 上个合格解的时刻（单调时钟）；未收到过为 0。 */
    val lastSampleAtMillis: Long get() = lastSampleMillis

    /** 展示用的一行（日志/进度提示文案）。 */
    fun progressText(tick: Tick): String = when (tick.status) {
        Status.SPREAD_TOO_BIG -> String.format(
            Locale.ROOT, "离散偏大 %.1fm，继续站定（样本 %d）", tick.spreadM, tick.sampleCount
        )
        Status.STALLED -> "没有新解（等好解），计时已暂停"
        Status.WAIT_MORE -> "定位还差一点，再等一会儿"
        Status.COLLECTING -> String.format(
            Locale.ROOT, "站定采集中…%ds（样本 %d）", tick.remainSeconds, tick.sampleCount
        )
    }

    private fun median(values: List<Double>): Double {
        val sorted = values.sorted()
        val n = sorted.size
        return if (n % 2 == 1) sorted[n / 2] else (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0
    }

    companion object {
        /** 最短站定时长（毫秒）。 */
        const val MIN_DURATION_MILLIS: Long = 30_000L

        /** 最长等待（毫秒）；到点走低精度原点分支。 */
        const val MAX_WAIT_MILLIS: Long = 60_000L

        /** 达标最少合格样本数（复用 ArOriginCapture.MIN_SAMPLES=8 口径）。 */
        const val MIN_SAMPLES: Int = 8

        /** 低精度原点最少样本数（Q4）。 */
        const val LOW_PRECISION_MIN_SAMPLES: Int = 3

        /** 断解暂停阈值（毫秒）。 */
        const val STALL_PAUSE_MILLIS: Long = 10_000L
    }
}
