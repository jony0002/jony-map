package com.example.xiaofucamera.core.ar

import kotlin.math.abs

/**
 * **0.8.5 记录制写入窗口（R40 + 12-17 修正口径）**：短窗中位数 + 跳变剔除。
 *
 * 裁定口径（用户原话）："保留自报 acc≤5m 作为单点可设硬上限，**窗口中位数≤5m**；
 * 离散/解龄/速度不再阻断；**跳变剔除保留**；屏显与日志同源低精度标识。"
 *
 * 与已退役的 [StationaryOriginSampler]（30s 且 ≥8 解、离散门、速度作废）的区别：
 * 这里**不等待、不判离散、不看速度**——点击时窗口里有什么就写什么（最少 1 解 = 单点直写），
 * 唯一的数据清洗是"跳变剔除"：距点击解 > [jumpRadiusM] 的历史解不进中位数
 * （解冻跳变/漂移尖峰不污染基准；渲染层 [ThawRenderGuard] 照旧独立工作）。
 *
 * ⛔ 只喂**新解**（调用方在 NewFixGate 放行之后喂）：缓存重投递冻结解不得进窗，
 * 这是 0.8.2-① 红线在记录制下的落点。
 *
 * 精度口径：写入 [OriginOrigin.accuracyM][Origin.accuracyM] = 窗内样本自报精度的中位数；
 * 中位数 ≤5m 由硬上限门（[ArOriginGate.recordRejection] 只放行 acc≤5 的点击帧）+
 * 剔除后样本同源（均来自点击前后 10s 内的合格帧）保证。
 */
class OriginRecordWindow(
    /** 窗口时长（毫秒）：只保留最近这么新的解。 */
    private val maxAgeMillis: Long = 10_000L,
    /** 跳变剔除半径（米）：距点击解超过它的历史解不进中位数。 */
    private val jumpRadiusM: Double = 5.0
) {

    /**
     * 一帧原始 GPS 解（未经任何偏移/平滑）。
     *
     * `atMillis`（0.8.11 / R47 修正）必须是**解生成时刻**（`Location.time`），
     * 不是接收/点击时刻——否则窗口老化与「窗内解龄」会恒报 0s，掩盖陈旧解。
     */
    data class Sample(
        val lonDeg: Double,
        val latDeg: Double,
        val altM: Double,
        val accuracyM: Double,
        val atMillis: Long
    )

    private val samples = ArrayDeque<Sample>()

    /** 喂一帧新解（⛔ 调用方保证是 NewFixGate 放行的新解）。 */
    fun onFix(sample: Sample) {
        if (!sample.lonDeg.isFinite() || !sample.latDeg.isFinite()) return
        samples.addLast(sample)
        trim(sample.atMillis)
    }

    private fun trim(nowMillis: Long) {
        while (samples.isNotEmpty() && nowMillis - samples.first().atMillis > maxAgeMillis) {
            samples.removeFirst()
        }
        while (samples.size > MAX_SAMPLES) samples.removeFirst()
    }

    /**
     * 点击时取写入样本：窗口内距锚点（= 当前解）≤[jumpRadiusM] 的全部样本（含锚点自身）。
     *
     * @param anchor 点击时用的那帧解（必须在窗内；调用方先 `onFix` 再调本方法）
     * @return 剔除跳变后的样本列表；**至少含锚点 1 帧**（保证"点即设"永远有东西可写）
     */
    fun keptSamples(anchor: Sample): List<Sample> {
        trim(anchor.atMillis)
        val kept = samples.filter {
            GeoMath.horizontalDistanceMeters(anchor.lonDeg, anchor.latDeg, it.lonDeg, it.latDeg) <= jumpRadiusM
        }
        return if (kept.any { it === anchor || it == anchor }) kept else kept + anchor
    }

    /** 分量中位数（偶数个取中间两值均值；与 StationaryOriginSampler 的"分量中位数"同口径）。 */
    fun median(values: List<Double>): Double {
        require(values.isNotEmpty()) { "median of empty list" }
        val sorted = values.sorted()
        val mid = sorted.size / 2
        return if (sorted.size % 2 == 1) sorted[mid] else (sorted[mid - 1] + sorted[mid]) / 2.0
    }

    /** 解龄（毫秒）；[Long.MIN_VALUE] = 窗口空。日志知情字段（记录制不阻断，只明说）。 */
    fun newestAgeMillis(nowMillis: Long): Long {
        val last = samples.lastOrNull() ?: return Long.MIN_VALUE
        return (nowMillis - last.atMillis).coerceAtLeast(0L)
    }

    fun clear() = samples.clear()

    companion object {
        /** 窗口内最多保留的解数（定位节奏 ~2s，10s ≈ 5 解；留余量防补帧风暴）。 */
        const val MAX_SAMPLES: Int = 8
    }
}
