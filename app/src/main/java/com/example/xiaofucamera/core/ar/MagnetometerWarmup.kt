package com.example.xiaofucamera.core.ar

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * 「画 8 字」姿态预热的收敛判据（**纯 JVM**，不依赖 Android 传感器 API）。
 *
 * ## 这一段要解决什么
 *
 * 磁力计出厂未标定时，`TYPE_ROTATION_VECTOR` 给出的航向可以错 20°~40°，而且是
 * **随姿态变化**的错（不是恒定偏一个角）——这种误差走线校准也救不了：走的时候是一个
 * 姿态、举起来看屏幕是另一个姿态，同一个偏移量在两种姿态下对应的真值不同。
 *
 * 画 8 字的物理意义是让设备经过**全部朝向**，让系统把硬磁（固定偏置）与软铁
 * （随朝向变化的缩放）都解出来。Android 把这个解算结果直接暴露成
 * `SensorManager.SENSOR_STATUS_*` 精度档位，所以我们**不需要自己反解椭球**，
 * 只需要判断"解算是否已经收敛"。
 *
 * ## 三条判据（缺一不可）
 *
 * | 判据 | 量 | 为什么是它 |
 * |---|---|---|
 * | ① 模长稳定 | 窗口内磁场模长的**标准差** | 理想情况下地球磁场模长与你怎幺转无关（25~65 µT 因地而异，同一地点是常数）。模长随朝向起伏 = 软铁干扰未消，见 [REASON_FIELD_UNSTABLE] |
 * | ② 朝向覆盖 | 窗口内方位角的**圆周覆盖跨度** | 覆盖不足说明用户只是举着手机轻微晃，没真画 8 字——此时①可能"稳定"但完全没标定过 |
 * | ③ 平台档位 | `SENSOR_STATUS_HIGH` | 系统自己的结论，最硬的一条 |
 *
 * ## 一个刻意的取舍：**不用航向方差**
 *
 * 「画 8 字」过程中航向本来就要大幅变化（这正是它的目的），所以航向方差大是**预期**
 * 而非故障。拿它当收敛判据会得到「越认真画越判不收敛」的荒谬结果。这里用**覆盖度**
 * 替代：判据关心的是"转过没有"，不是"稳不稳"。
 *
 * ## 阈值来源与降级
 *
 * 所有阈值都是**本机标定口径**（Mate 20 Pro），不是行业标准值：
 * - 模长标准差 2.5 µT：地球场 45 µT 量级，2.5 µT ≈ 5.5%，肉眼可见的软铁干扰通常 >8%；
 * - 覆盖 200°：8 字一次完整笔画自然超过 300°，200° 是"确实转了大半圈"的下限；
 * - 精度档位 HIGH：`MEDIUM` 仍可能差 10°+，对外业对齐不够。
 *
 * 换机型应重新确认这三条（与 P2 结论的适用范围限定同纪律）。
 */
class MagnetometerWarmup(
    /** 少于此帧数一律判"还在采"：单帧无法求标准差。 */
    private val minSamples: Int = MIN_SAMPLES,
    /** 只统计最近这段时间内的帧：用户先放着不动、后画 8 字时，早先的帧不该拖累判据。 */
    private val windowMillis: Long = WINDOW_MILLIS,
    /** 磁场模长标准差上限（µT）。 */
    private val magnitudeStdMaxMicroTesla: Double = MAGNITUDE_STD_MAX_MICRO_TESLA,
    /** 方位角圆周覆盖下限（度）。 */
    private val requiredSpanDeg: Double = REQUIRED_SPAN_DEG
) {

    private val magnitudes = ArrayList<Double>(CAPACITY)
    private val azimuths = ArrayList<Double>(CAPACITY)
    private val times = ArrayList<Long>(CAPACITY)

    /** 最近一帧的精度档位；初值"未知"而不是 0（0 = UNRELIABLE 是真的差）。 */
    var accuracy: Int = ACCURACY_UNKNOWN
        private set

    /** 累计喂进来的帧数（含被窗口淘汰的），用于日志「8 字收敛帧数」。 */
    var totalSamples: Int = 0
        private set

    /** 收敛发生的时刻（毫秒）；未收敛为 null。 */
    var convergedAtMillis: Long? = null
        private set

    fun reset() {
        magnitudes.clear()
        azimuths.clear()
        times.clear()
        accuracy = ACCURACY_UNKNOWN
        totalSamples = 0
        convergedAtMillis = null
    }

    /**
     * 喂一帧。
     *
     * @param magnitudeMicroTesla 磁场模长（µT）。非有限值或 ≤0 的帧**直接丢弃**：
     *   传感器偶发 NaN 时把它算进标准差会把"稳定"判成"不稳"，用户白画。
     * @param azimuthDeg 该帧的真北方位角（度）。不需要归一，内部会归一到 `[0,360)`。
     * @param sensorAccuracy `SensorManager.SENSOR_STATUS_*`
     * @param timeMillis 帧时刻（毫秒，同一时钟即可）
     */
    fun addSample(
        magnitudeMicroTesla: Double,
        azimuthDeg: Double,
        sensorAccuracy: Int,
        timeMillis: Long
    ) {
        accuracy = sensorAccuracy
        if (!magnitudeMicroTesla.isFinite() || magnitudeMicroTesla <= 0.0) return
        if (!azimuthDeg.isFinite()) return
        totalSamples += 1
        magnitudes.add(magnitudeMicroTesla)
        azimuths.add(aziNormalize(azimuthDeg))
        times.add(timeMillis)
        trimToWindow()
    }

    /** 出一份判据快照（**不改变内部状态**，可以随便多调）。 */
    fun evaluate(nowMillis: Long): WarmupEvaluation {
        trimToWindow()
        val n = magnitudes.size
        val mean = if (n > 0) magnitudes.sum() / n else 0.0
        val std = if (n > 1) {
            var acc = 0.0
            for (v in magnitudes) {
                val d = v - mean
                acc += d * d
            }
            sqrt(acc / (n - 1))
        } else {
            0.0
        }
        val span = if (n > 2) circularSpanDeg(azimuths) else 0.0
        val elapsed = if (n > 1) times[n - 1] - times[0] else 0L

        val reason: WarmupReason? = when {
            n == 0 -> WarmupReason.NO_SAMPLE
            n < minSamples -> WarmupReason.TOO_FEW_SAMPLES
            std > magnitudeStdMaxMicroTesla -> WarmupReason.FIELD_UNSTABLE
            span < requiredSpanDeg -> WarmupReason.HEADING_NOT_COVERED
            accuracy != ACCURACY_HIGH -> WarmupReason.ACCURACY_LOW
            else -> null
        }
        if (reason == null && convergedAtMillis == null) {
            convergedAtMillis = nowMillis
        }
        return WarmupEvaluation(
            converged = reason == null,
            reason = reason,
            windowSamples = n,
            totalSamples = totalSamples,
            minSamples = minSamples,
            magnitudeMeanMicroTesla = mean,
            magnitudeStdMicroTesla = std,
            magnitudeStdMaxMicroTesla = magnitudeStdMaxMicroTesla,
            headingSpanDeg = span,
            requiredSpanDeg = requiredSpanDeg,
            accuracy = accuracy,
            windowMillis = elapsed,
            convergedAtMillis = convergedAtMillis
        )
    }

    /**
     * 只留窗口内的帧。
     *
     * ⚠️ 窗口按**最新一帧的时刻**回推，**不能用调用方传进来的 `now`**：
     * `evaluate(now)` 的 `now` 通常是"当前时钟"，比最后一帧晚（UI 里晚 300ms、
     * 单测里可能晚十几秒）。用它回推会把整批有效帧当成过期数据丢掉——
     * 首个实现就是这么错的：120 帧被裁到 20 帧，判据恒报「样本不够」。
     */
    private fun trimToWindow() {
        if (times.size < 2) return
        val cutoff = times[times.size - 1] - windowMillis
        var drop = 0
        while (drop < times.size && times[drop] < cutoff) drop++
        if (drop == 0) return
        magnitudes.subList(0, drop).clear()
        azimuths.subList(0, drop).clear()
        times.subList(0, drop).clear()
    }

    companion object {

        /** 最少帧数：`SENSOR_DELAY_UI` 下磁力计约 10~15Hz，60 帧 ≈ 4~6 秒。 */
        const val MIN_SAMPLES: Int = 60

        /** 统计窗口（毫秒）：超出这个时长的旧帧不参与判据。 */
        const val WINDOW_MILLIS: Long = 20_000L

        /** 磁场模长标准差上限（µT）。本机口径，见类注释。 */
        const val MAGNITUDE_STD_MAX_MICRO_TESLA: Double = 2.5

        /** 方位角圆周覆盖下限（度）。本机口径，见类注释。 */
        const val REQUIRED_SPAN_DEG: Double = 200.0

        /** 精度未知（`onAccuracyChanged` 还没报过）。 */
        const val ACCURACY_UNKNOWN: Int = -1

        /** 与 `SensorManager.SENSOR_STATUS_ACCURACY_HIGH` 同值；**不引 Android 常量**以保纯 JVM。 */
        const val ACCURACY_HIGH: Int = 3

        private const val CAPACITY = 512

        /**
         * 圆周覆盖跨度 = `360 − 最大空隙`。
         *
         * 直接取 `max−min` 会在角度跨 0° 时算出 350° 这种假覆盖（实际只扫了 10°），
         * 所以必须按**排序后相邻间隔的最大缺口**回推。
         */
        internal fun circularSpanDeg(values: List<Double>): Double {
            if (values.size < 2) return 0.0
            val sorted = values.sorted()
            var maxGap = 0.0
            for (i in 1 until sorted.size) {
                val gap = sorted[i] - sorted[i - 1]
                if (gap > maxGap) maxGap = gap
            }
            // 首尾相接的缺口也要算（0° 处那一段）
            val wrapGap = sorted[0] + 360.0 - sorted[sorted.size - 1]
            if (wrapGap > maxGap) maxGap = wrapGap
            return (360.0 - maxGap).coerceIn(0.0, 360.0)
        }

        /** 归一到 `[0, 360)`；非有限值原样返回（调用方已过滤）。 */
        internal fun aziNormalize(deg: Double): Double {
            if (!deg.isFinite()) return deg
            return ((deg % 360.0) + 360.0) % 360.0
        }
    }
}

/** 未收敛原因。**每条都要能直接翻译成"接着做什么"**，不带数字的提示等于没说。 */
enum class WarmupReason {
    /** 一帧都没有：磁力计不可用或还没开始画。 */
    NO_SAMPLE,

    /** 帧数不够（刚点开始）。 */
    TOO_FEW_SAMPLES,

    /** 磁场模长随朝向起伏过大：软铁干扰未消，继续画 8 字或远离钢结构/车辆。 */
    FIELD_UNSTABLE,

    /** 朝向覆盖不足：只是举着晃，没真画 8 字。 */
    HEADING_NOT_COVERED,

    /** 平台档位未到 HIGH。 */
    ACCURACY_LOW
}

/**
 * 判据快照。字段全部是**界面与日志要显示的数**，不留"内部量"——
 * 现场判读只能看到屏幕和日志，看不到调用栈。
 */
data class WarmupEvaluation(
    val converged: Boolean,
    /** null = 已收敛。 */
    val reason: WarmupReason?,
    val windowSamples: Int,
    val totalSamples: Int,
    val minSamples: Int,
    val magnitudeMeanMicroTesla: Double,
    val magnitudeStdMicroTesla: Double,
    val magnitudeStdMaxMicroTesla: Double,
    val headingSpanDeg: Double,
    val requiredSpanDeg: Double,
    val accuracy: Int,
    val windowMillis: Long,
    /** 首次收敛时刻；未收敛为 null。 */
    val convergedAtMillis: Long?
) {

    /** 进度 0~1（按帧数），用于界面进度提示。 */
    val progress: Float
        get() = if (minSamples <= 0) 1f else (windowSamples.toFloat() / minSamples).coerceIn(0f, 1f)

    /** `模长 45.2µT σ=1.3 覆盖 268° 档位=3 帧=72/60`。 */
    fun logText(): String = buildString {
        append("模长=")
        append(fmt(magnitudeMeanMicroTesla, 1)).append("µT")
        append(" σ=").append(fmt(magnitudeStdMicroTesla, 2))
        append(" 覆盖=").append(fmt(headingSpanDeg, 0)).append("°")
        append(" 档位=").append(accuracy)
        append(" 窗口帧=").append(windowSamples).append("/").append(minSamples)
        append(" 累计帧=").append(totalSamples)
        append(" 时长=").append(windowMillis / 1000).append("s")
    }

    private fun fmt(v: Double, decimals: Int): String =
        if (v.isFinite()) {
            val p = Math.pow(10.0, decimals.toDouble())
            val r = Math.round(v * p) / p
            if (decimals == 0) r.toLong().toString() else String.format(java.util.Locale.ROOT, "%.${decimals}f", r)
        } else {
            "NaN"
        }

    /** 是否"磁场稳定但覆盖不够"之外的噪声情形；供界面挑文案时用。 */
    val isFieldNoisy: Boolean get() = abs(magnitudeStdMicroTesla) > magnitudeStdMaxMicroTesla
}
