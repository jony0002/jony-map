package com.example.xiaofucamera.core.ar

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import kotlin.math.abs

/**
 * 世界原点（任务 7 / 7.1）。
 *
 * ## 为什么必须有这一层
 *
 * v0.2.8 及以前，相机位置**每帧等于原始 GPS**：`stableFix → CameraPose`。
 * 手动平移只是在每帧的 GPS 上叠加一个常量（`ArCalibrationOffset.shiftedLonLat`），
 * 于是"偏移没丢、但位置仍在抖"——这正是现场看到"推完线还是漂"的原因。
 *
 * ArcGIS 官方文档对同一现象的表述（world scale scene / one-time vs continuous）：
 * > Because the origin camera is constantly being reset, you can't use panning to
 * > manually correct position errors.
 *
 * 参考项目的共同解法是**先定一个世界原点**，之后所有几何都相对它表达，GPS 只用于
 * 修正原点附近的位置估计（gisar `IUserLocationManager`：`GetOriginLocation` /
 * `UpdateOriginLocation` / `SetOriginRotation`）。本类即那一层的落点。
 *
 * ## 一次设定，之后只读
 *
 * 原点**不允许被后续 GPS 帧改写**——这是它与"位置"的根本区别。唯一的写入口是
 * [ArOriginManager.updateOriginLocation]，其它模块只能读。若允许随手写，
 * 就会出现"每帧换一个原点"，等价于没有原点（正是 continuous 模式的病）。
 *
 * @property lonDeg 原点经度（度）
 * @property latDeg 原点纬度（度）
 * @property altM 原点海拔（米）；`NaN` = 无海拔。只用于 ENU 换算的站心高程，
 *   水平分量与它无关，所以缺了也不影响横向精度
 * @property accuracyM 取样期的平均水平精度（米）；`NaN` = 未记录
 * @property sampleCount 参与平均的定位样本数（手动设定 = 1）
 * @property establishedAtMillis 原点建立时刻（epoch millis）
 * @property source 来源（手动 / 静止自动）
 * @property lowPrecision **低精度原点**（V1.5-004 / P0-2，Q4）：60s 最长等待到点、
 *   绿门/采样仍不达标，用户在确认框明确点「仍要设」后写入的原点。
 *   ⛔ 禁止静默放行——该位为 true 时状态行**常显**「低精度原点」并提示
 *   「建议用 7.3 平移锚点微调」，直到重设原点。中位数/均值压随机抖动、压不掉
 *   系统偏差，平移锚点是低精度原点的标配补救。
 */
data class ArOrigin(
    val lonDeg: Double,
    val latDeg: Double,
    val altM: Double = Double.NaN,
    val accuracyM: Double = Double.NaN,
    val sampleCount: Int = 1,
    val establishedAtMillis: Long = 0L,
    val source: ArOriginSource = ArOriginSource.MANUAL,
    val lowPrecision: Boolean = false
) {

    /** 是否可用（经纬度有限）。 */
    val isValid: Boolean
        get() = lonDeg.isFinite() && latDeg.isFinite() &&
            abs(lonDeg) <= 180.0 && abs(latDeg) <= 90.0

    /**
     * 日志/存档文本。
     *
     * 必须同时带**精度与样本数**：原点本身有 ±3m 误差时，后面所有"横向偏差"都含这一项，
     * 事后判读"这 1.5m 是原点错还是投影错"全靠这两个数。
     */
    fun logText(): String = String.format(
        Locale.ROOT,
        "原点=%.7f,%.7f 来源=%s 样本=%d 取样精度=%s 时间=%s%s",
        lonDeg,
        latDeg,
        source.name,
        sampleCount,
        if (accuracyM.isFinite()) String.format(Locale.ROOT, "%.1fm", accuracyM) else "未知",
        establishedAtMillis.toString(),
        if (lowPrecision) " 低精度原点=true" else ""
    )
}

/** 原点来源。 */
enum class ArOriginSource {
    /** 用户点「设为原点」：单帧，精度即该帧精度。 */
    MANUAL,

    /** 静止 + 精度达标后自动取 10~20 秒均值（噪声按 √n 收敛）。 */
    AUTO_STATIC
}

/**
 * 原点管理器（任务 7 / 7.1）。
 *
 * 形状照搬 gisar `IUserLocationManager`（`D:\work\gis\recovery\full_dump\dump.cs:745193`）
 * 的三件套：
 *
 * | gisar | 本类 | 说明 |
 * |---|---|---|
 * | `GetOriginLocation` | [getOriginLocation] / [origin] | 读 |
 * | `UpdateOriginLocation` | [updateOriginLocation] | **唯一写入口** |
 * | `SetOriginRotation` | [setOriginRotation] | 世界系的朝向基准（一期只存不用） |
 *
 * ## 为什么"唯一写入口"是硬约束
 *
 * 原点一旦能被多处写，就等于回到"每帧换原点"的 continuous 模式。所有调用方
 * （界面按钮、自动采集、二期视觉锚定）都必须走 [updateOriginLocation]，
 * 这样日志里"原点变更"只有一条路径可追。
 *
 * ## 朝向基准（[setOriginRotation]）一期只存不用
 *
 * 一期朝向仍由陀螺维持（v0.2.8 已保留对齐），世界系不另设旋转基准——否则会出现
 * "两套朝向基准"打架。这里先把接口留出来，二期接 VIO 时用。
 */
class ArOriginManager {

    private val _origin = MutableStateFlow<ArOrigin?>(null)

    /** 当前原点；`null` = 未设定（此时整条新链路不启用，行为等同 v0.2.8）。 */
    val origin: StateFlow<ArOrigin?> = _origin.asStateFlow()

    private val _rotationDeg = MutableStateFlow(Double.NaN)

    /** 世界系朝向基准（度，真北顺时针）；`NaN` = 未设定。一期不参与投影。 */
    val rotationDeg: StateFlow<Double> = _rotationDeg.asStateFlow()

    /** 读原点（gisar `GetOriginLocation`）。 */
    fun getOriginLocation(): ArOrigin? = _origin.value

    /**
     * 写原点（gisar `UpdateOriginLocation`）——**唯一入口**。
     *
     * @return 是否被接受（无效原点被拒绝，不覆盖已有值：宁可保留旧原点，
     *   也不要因为一次坏帧把整场几何弄乱）
     */
    fun updateOriginLocation(next: ArOrigin): Boolean {
        if (!next.isValid) return false
        _origin.value = next
        return true
    }

    /** 设世界系朝向基准（gisar `SetOriginRotation`）。一期只存，不参与投影。 */
    fun setOriginRotation(headingDeg: Double) {
        _rotationDeg.value = if (headingDeg.isFinite()) {
            ((headingDeg % 360.0) + 360.0) % 360.0
        } else {
            Double.NaN
        }
    }

    /** 清空原点（回到 v0.2.8 的纯 GPS 行为）。 */
    fun clear() {
        _origin.value = null
        _rotationDeg.value = Double.NaN
    }
}

/**
 * 原点自动采集（静止 + 精度达标 → 10~20 秒均值）。
 *
 * ## 为什么是均值而不是单帧
 *
 * 民用 GPS 单帧误差 ±3m，但**同一位置的多帧噪声是零均值的**：N 帧平均的误差按
 * `σ/√N` 收敛。15 秒、1Hz、σ=3m ⇒ 约 1.2m。单帧直接当原点，等于把 ±3m 的
 * 误差永久焊进世界系——后面无论怎么慢修正都追不回来（原点偏 3m，全线偏 3m）。
 *
 * ## 为什么必须"静止"
 *
 * 走动中取平均等于把一段路径的平均位置当原点（误差可达几十米）。判据用平台速度
 * （多普勒/载波相位，量级正确）；速度缺失时退化为"离首个样本 < 1.5m"。
 *
 * ## 违例帧：精度差要"衰减"，在走路要"整段作废"（v0.3.5 区分）
 *
 * 原来两者都是"整段丢弃"（count 归零）。12-07 下午现场 13%→0 的现象说明清零太狠：
 * 一帧精度尖峰就把已经站住的几秒全部作废，用户永远等不到完成。
 *
 * 现在按**违例的性质**分开处理：
 *
 * | 违例 | 处理 | 理由 |
 * |---|---|---|
 * | 精度差（单帧噪声尖峰） | [decaySamples]：count 减半、均值不变 | 尖峰是**同一位置**上的噪声，降权即可；清零等于白站 |
 * | 在走路 | 整段作废 | 走动意味着样本**来自不同位置**，保留一半会让均值横跨两个位置——比单帧还糟 |
 *
 * 衰减只对孤立尖峰有效：连续 4 帧坏精度就会 8→4→2→1→0，回到"没在采"。
 * 也就是说它不会把一段持续不合格的采集"拖"成原点。
 *
 * @param minSamples 最少样本数（1Hz 下 8 个 ≈ 8 秒）
 * @param minDurationMillis 最短时长（10 秒）
 * @param maxDurationMillis 最长时长（20 秒：够了就收，不让用户干等）
 * @param maxAccuracyM 单帧精度门槛（米）
 * @param staticSpeedMps 静止速度门槛（米/秒）
 */
class ArOriginCapture(
    private val minSamples: Int = MIN_SAMPLES,
    private val minDurationMillis: Long = MIN_DURATION_MILLIS,
    private val maxDurationMillis: Long = MAX_DURATION_MILLIS,
    private val maxAccuracyM: Double = MAX_ACCURACY_M,
    private val staticSpeedMps: Double = STATIC_SPEED_MPS
) {

    private var sumLon = 0.0
    private var sumLat = 0.0
    private var sumAlt = 0.0
    private var altCount = 0
    private var sumAccuracy = 0.0
    private var count = 0
    private var startedAtMillis = 0L

    /**
     * 最近一个**被接受样本**的时刻（v0.3.4 卡死检测用）。
     *
     * 与 [startedAtMillis] 的区别：前者随每帧推进，后者只在首帧写一次。
     * 「卡住」的定义是**这个时刻不再前进**——桥上实测的卡 30% 就是芯片进入位置保持后
     * 不再产生新解，`onFix` 压根没被调用，所以只有它停住而 `now` 在走。
     */
    private var lastSampleAtMillis = 0L
    private var anchorLon = Double.NaN
    private var anchorLat = Double.NaN

    /** 已采集样本数（界面进度用）。 */
    val sampleCount: Int get() = count

    /** 是否正在采集（有样本且未完成）。 */
    val active: Boolean get() = count > 0

    /**
     * 采集进度 0~1（界面进度条用）。
     *
     * ⚠️ **时间项不能越过样本项**（v0.3.4 修正）。原实现是
     * `max(byTime, byCount*0.8)`：一旦进度改由定时器求值（而不是只在新定位回调时求值），
     * `byTime` 会一路涨到 1.0——样本明明停在 3 个，界面却显示 100% 且永不完成，
     * 比原来"冻在 30%"更容易误导现场。
     *
     * 现在时间项只负责把进度**补到样本数允许的上限**（`min(byTime, byCount)`），
     * 样本不增长 → 进度就停在 `byCount`，与真实状态一致。
     */
    fun progress(nowMillis: Long): Double {
        if (count == 0) return 0.0
        val byTime = (nowMillis - startedAtMillis).toDouble() / maxDurationMillis.toDouble()
        val byCount = count.toDouble() / minSamples.toDouble()
        return minOf(1.0, maxOf(byCount * 0.8, minOf(byTime, byCount)))
    }

    /**
     * 距最近一个有效样本的毫秒数；未在采集返回 0。
     *
     * 现场用它回答"到底是没定位、还是定位来了但样本被作废"：
     * 前者这个数一直涨，后者会被 `onFix` 里的 reset 清零重新开始。
     */
    fun stalledForMillis(nowMillis: Long): Long {
        if (count == 0) return 0L
        if (lastSampleAtMillis <= 0L) return 0L
        return (nowMillis - lastSampleAtMillis).coerceAtLeast(0L)
    }

    /**
     * 是否已判定卡死（有样本但超过 [STALL_TIMEOUT_MILLIS] 没有新样本）。
     *
     * 为什么不靠 [MAX_DURATION_MILLIS] 收口：20 秒超时收口的前提是**样本在增长**，
     * 只剩 3 个样本时收口等于把一次粘滞解当原点（误差可达几十米）。
     * 卡住时必须**放弃采集并让用户换位置**，不能"到点就交差"。
     */
    fun isStalled(nowMillis: Long): Boolean =
        count > 0 && stalledForMillis(nowMillis) >= STALL_TIMEOUT_MILLIS

    fun reset() {
        sumLon = 0.0
        sumLat = 0.0
        sumAlt = 0.0
        altCount = 0
        sumAccuracy = 0.0
        count = 0
        startedAtMillis = 0L
        lastSampleAtMillis = 0L
        anchorLon = Double.NaN
        anchorLat = Double.NaN
    }

    /**
     * 违例帧的样本衰减（v0.3.5）：count 减半，**各均值保持不变**。
     *
     * 为什么不是简单 `count /= 2`：求和项（sumLon/sumLat/sumAccuracy/sumAlt）是按旧 count
     * 累加的，只改 count 会让均值整体漂移（等于把原点往第一帧的方向拽）。这里先算出均值，
     * 再按新 count 重算求和项，所以"衰减"只降低**样本权重**，不改变**已经采到的位置**。
     *
     * 海拔单独处理：它的样本数是 `altCount`（可能小于 count，缺高度的帧不参与），
     * 同比衰减但**至少保留 1 个**——否则 `altM` 变 NaN，等于把已知的站心高程丢掉。
     */
    private fun decaySamples() {
        val oldCount = count
        val newCount = oldCount / 2
        if (newCount <= 0) {
            // 样本本来就只有 1 个：没有"一半"可留，等价于整段作废
            reset()
            return
        }
        val meanLon = sumLon / oldCount
        val meanLat = sumLat / oldCount
        val meanAccuracy = sumAccuracy / oldCount
        val meanAlt = if (altCount > 0) sumAlt / altCount else Double.NaN
        count = newCount
        sumLon = meanLon * newCount
        sumLat = meanLat * newCount
        sumAccuracy = meanAccuracy * newCount
        if (meanAlt.isFinite()) {
            altCount = maxOf(1, altCount * newCount / oldCount)
            sumAlt = meanAlt * altCount
        } else {
            altCount = 0
            sumAlt = 0.0
        }
    }

    /**
     * 喂一帧定位。
     *
     * @return 采集完成时返回原点；否则 `null`（继续采或已作废）
     */
    fun onFix(
        lonDeg: Double,
        latDeg: Double,
        altM: Double,
        accuracyM: Double,
        speedMps: Double?,
        nowMillis: Long
    ): ArOrigin? {
        if (!lonDeg.isFinite() || !latDeg.isFinite()) {
            reset()
            return null
        }
        // 精度不达标：**衰减**而不是清零（v0.3.5）。孤立尖峰不该把已站住的几秒全废掉。
        if (!accuracyM.isFinite() || accuracyM > maxAccuracyM) {
            decaySamples()
            return null
        }
        // 速度不达标：整段作废（走动 = 样本来自不同位置，保留一半会让均值横跨两个位置）。
        // 速度缺失时用"离首个样本的距离"兜底
        val moving = if (speedMps != null && speedMps.isFinite()) {
            speedMps >= staticSpeedMps
        } else if (anchorLon.isFinite()) {
            GeoMath.horizontalDistanceMeters(anchorLon, anchorLat, lonDeg, latDeg) > STATIC_RADIUS_M
        } else {
            false
        }
        if (moving) {
            reset()
            return null
        }

        if (count == 0) {
            startedAtMillis = nowMillis
            anchorLon = lonDeg
            anchorLat = latDeg
        }
        sumLon += lonDeg
        sumLat += latDeg
        sumAccuracy += accuracyM
        if (altM.isFinite()) {
            sumAlt += altM
            altCount++
        }
        count++
        lastSampleAtMillis = nowMillis

        val elapsed = nowMillis - startedAtMillis
        val enoughSamples = count >= minSamples
        val enoughTime = elapsed >= minDurationMillis
        val timedOut = elapsed >= maxDurationMillis

        if ((enoughSamples && enoughTime) || (timedOut && count >= MIN_SAMPLES_HARD)) {
            val origin = ArOrigin(
                lonDeg = sumLon / count,
                latDeg = sumLat / count,
                altM = if (altCount > 0) sumAlt / altCount else Double.NaN,
                accuracyM = sumAccuracy / count,
                sampleCount = count,
                establishedAtMillis = nowMillis,
                source = ArOriginSource.AUTO_STATIC
            )
            reset()
            return origin
        }
        return null
    }

    companion object {
        /** 最少样本数。 */
        const val MIN_SAMPLES: Int = 8

        /** 兜底最少样本数（超时也要至少有这么多）。 */
        const val MIN_SAMPLES_HARD: Int = 3

        /** 最短采集时长（毫秒）。 */
        const val MIN_DURATION_MILLIS: Long = 10_000L

        /** 最长采集时长（毫秒）。 */
        const val MAX_DURATION_MILLIS: Long = 20_000L

        /** 单帧精度门槛（米）：与 7.4 的"< 5m 正常"同值。 */
        const val MAX_ACCURACY_M: Double = 5.0

        /**
         * 静止速度门槛（米/秒，0.8.4 起 0.5）：与 `ArOriginGate.MAX_SPEED_MPS` 同源
         * （原点链路统一 0.5）。注意：Q3 后本自动采集链路已停用（不喂不写），
         * 常量仅保持"原点链路速度门同源声明"不断链。
         * 不再与 `PositionStabilizer.STATIC_SPEED_MPS`（0.1，位置保持语义）同源。
         */
        const val STATIC_SPEED_MPS: Double = 0.5

        /** 速度缺失时的静止半径（米）。 */
        const val STATIC_RADIUS_M: Double = 1.5

        /**
         * 卡死判定的超时（毫秒）：**5 分钟无新样本**才判定卡住。
         *
         * 取值理由：正常采集 8~20 秒完成；芯片位置保持时偶尔会有几十秒的"憋住后
         * 一次性补几帧"，1 分钟以内的停顿不能算故障。5 分钟已经远超"正常憋住"的量级，
         * 再等只是让现场干耗。桥上实测卡死时长 >5 分钟（用户据此提出的口径）。
         */
        const val STALL_TIMEOUT_MILLIS: Long = 300_000L
    }
}
