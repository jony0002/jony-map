package com.example.xiaofucamera.core.ar

/**
 * 陀螺长期漂移校偏（D2.5 任务 2）。
 *
 * ## 为什么需要它
 *
 * `TYPE_GAME_ROTATION_VECTOR` 由陀螺 + 加速度计融合，**不含磁力计**，因此
 * 短时（分钟级）非常稳，但偏航角存在缓慢漂移（典型 0.5°~3°/min，受温度与
 * 器件差异影响）。现场一次采集十几分钟，漂移足以让"对齐好的桥边"又歪回去。
 *
 * 唯一的外部绝对参考是 **GNSS 轨迹航向**（走直线时的行进方向）。用它做校偏，
 * 但**不能无脑用**：
 *
 * | 闸门 | 阈值 | 为什么 |
 * |---|---|---|
 * | 手机朝向与行进方向夹角 | ≤ [MAX_CAMERA_TRAVEL_ANGLE_DEG] | 手机歪着拿时"镜头方向"与"行进方向"差一个固定角，直接当偏差会把它算进偏移里 |
 * | 段内平均转速 | ≤ [MAX_TURN_RATE_DPS] | 边走边转的轨迹，"平均航向"没有物理意义 |
 * | 轨迹长度 | ≥ [MIN_LENGTH_M] | 20m 以下 GNSS 噪声占主导（端点 3m 误差 ≈ 8.5°） |
 * | 平均速度 | ≥ [MIN_SPEED_MPS] | 站着挪两步也会算出一条"航向"，但方向不可信 |
 *
 * 通过闸门的段取**中位数**（不是均值）：漂移是单向缓慢量，中位数能剔掉个别
 * 被磁/多径污染的解，而均值会被一个坏段整体拉偏。
 *
 * 纯 JVM、无 Android 依赖。
 */
object GyroDriftCorrector {

    /** 手机朝向与行进方向允许的最大夹角（度）。 */
    const val MAX_CAMERA_TRAVEL_ANGLE_DEG: Double = 30.0

    /** 段内允许的最大平均转速（度/秒）。 */
    const val MAX_TURN_RATE_DPS: Double = 20.0

    /** 段最小轨迹长度（米）。 */
    const val MIN_LENGTH_M: Double = 20.0

    /** 段最小平均速度（米/秒）。 */
    const val MIN_SPEED_MPS: Double = 1.0

    /**
     * 一段行走的观测。
     *
     * @property offsetDeg 该段解出的偏移（= 陀螺航向均值 − 行走航向，度）
     * @property cameraTravelAngleDeg 手机朝向与行进方向的夹角（度，绝对值）
     * @property turnRateDps 段内平均转速（度/秒）
     * @property lengthM 轨迹长度（米）
     * @property meanSpeedMps 平均速度（米/秒）
     */
    data class Segment(
        val offsetDeg: Double,
        val cameraTravelAngleDeg: Double,
        val turnRateDps: Double,
        val lengthM: Double,
        val meanSpeedMps: Double
    )

    /** 拒绝原因（现场文案由 `CalibrationHintCatalog` 统一给出）。 */
    enum class RejectReason(val text: String) {
        CAMERA_NOT_FORWARD("手机朝向与行进方向夹角过大（应竖直持机、镜头朝行进方向）"),
        TURNING("行走时转动过多（请走直线，不要边走边转）"),
        TOO_SHORT("轨迹太短（建议 ≥50m）"),
        TOO_SLOW("速度太慢（正常步行即可）"),
        INVALID("该段解无效")
    }

    /**
     * 合成结果。
     *
     * @property offsetDeg 中位数偏移；null = 没有可用段
     */
    data class Result(
        val offsetDeg: Double?,
        val accepted: List<Segment>,
        val rejected: List<Pair<Segment, RejectReason>>
    ) {
        val usable: Boolean get() = offsetDeg != null

        /** 主拒收原因（用于提示文案）：取出现次数最多的那类。 */
        val dominantReject: RejectReason?
            get() = rejected.groupingBy { it.second }.eachCount()
                .maxByOrNull { it.value }?.key
    }

    /** 单段是否可用；返回 null 表示通过。 */
    fun rejectOf(segment: Segment): RejectReason? = when {
        !segment.offsetDeg.isFinite() -> RejectReason.INVALID
        segment.cameraTravelAngleDeg > MAX_CAMERA_TRAVEL_ANGLE_DEG -> RejectReason.CAMERA_NOT_FORWARD
        segment.turnRateDps > MAX_TURN_RATE_DPS -> RejectReason.TURNING
        segment.lengthM < MIN_LENGTH_M -> RejectReason.TOO_SHORT
        segment.meanSpeedMps < MIN_SPEED_MPS -> RejectReason.TOO_SLOW
        else -> null
    }

    /** 逐段过闸门，通过段取中位数。 */
    fun evaluate(segments: List<Segment>): Result {
        val accepted = ArrayList<Segment>(segments.size)
        val rejected = ArrayList<Pair<Segment, RejectReason>>()
        for (s in segments) {
            val reason = rejectOf(s)
            if (reason == null) accepted += s else rejected += (s to reason)
        }
        val offset = if (accepted.isEmpty()) {
            null
        } else {
            val sorted = accepted.map { it.offsetDeg }.sorted()
            val n = sorted.size
            if (n % 2 == 1) {
                sorted[n / 2]
            } else {
                (sorted[n / 2 - 1] + sorted[n / 2]) / 2.0
            }
        }
        return Result(offset, accepted, rejected)
    }
}
