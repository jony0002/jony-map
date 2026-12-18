package com.example.xiaofucamera.core.ar

/**
 * 叠加可信度分级。
 *
 * 用途只有一个：让用户知道"现在能不能信这条线"。外业场景里，
 * 一条画错 50m 的红线比不画更危险——用户会照着它走到错误的地块上。
 */
enum class ConfidenceLevel {
    /** 可参考（开阔地、GPS 好、航向稳）。 */
    GOOD,

    /** 仅供参考（精度下降，需人工核对）。 */
    FAIR,

    /** 仅供参照（用于提示"请换开阔地 / 做 8 字校准 / 勿据此判断"）。 */
    POOR
}

/**
 * 叠加状态快照（供 UI 顶部提示条与角标显示）。
 *
 * @property gpsAccuracyM `Location.accuracy`（米，68% 置信半径）；null = 无定位
 * @property headingAccuracyDeg 航向不确定度（度）。ROTATION_VECTOR 不直接给此值，
 *   由精度档位或经验值折算（见 [OverlayConfidenceEvaluator]）
 * @property groundAssumed 是否处于平坦地形假设（MVP 恒 true）
 * @property nearestTargetMeters 最近可见图斑的水平距离（米）；null = 视野内无目标
 * @property level 综合分级
 * @property reasons 降级原因（人类可读，直接上屏）
 */
data class OverlayConfidence(
    val gpsAccuracyM: Float?,
    val headingAccuracyDeg: Float?,
    val groundAssumed: Boolean,
    val nearestTargetMeters: Double?,
    val level: ConfidenceLevel,
    val reasons: List<String>
) {

    /** 是否应当显示叠加层。POOR 时建议仍显示但加"不可信"角标（比突然消失更不吓人）。 */
    val shouldRender: Boolean = gpsAccuracyM != null
}

/**
 * 可信度评估（纯函数）。
 *
 * ## 判据来源
 *
 * - **定位误差**：GPS 误差在距离 d 处造成的横向偏差 ≈ 误差本身（米），
 *   换算角度 `atan(err/d)`。50m 处 5m 误差 ≈ 5.7°。
 * - **航向误差**：磁力计典型 ±5~15°，直接是角度误差，与距离无关——
 *   这是远距离时的主要误差源。
 * - **近距离放大**：目标越近，同样的高度/定位误差占的比例越大。
 *   20m 内 1m 高差就有 2.9° 偏差，故 <20m 降一档。
 *
 * ## 阈值为什么这么定
 *
 * 目标业务是"看清红线大致落在哪块地上"，不是量测。按「偏差约等于图斑宽度的
 * 1/3 以内算可参考」反推：典型耕地小图斑几十米宽，50m 处允许偏差 ~5m →
 * GPS ≤5m 且航向 ≤8° 才给 GOOD。
 *
 * ## V1.5-004 / P0-3（12-15 拍板）改动
 *
 * - GPS 档位**不再用本类写死的 5/15**，改读 [DisplayThresholds]（默认 3/8，现场可调）——
 *   **角标与图斑 ±N m 标注必须同一份配置、同一结论**，否则会出现"角标说可靠、标注是灰"。
 * - 新增解龄入参：解龄超限（默认 >30s）**降一档**并加原因"解龄超限"。
 * - 航向档（≤8°/≤15°）与 <20m 近距降档**保留不动**。
 */
object OverlayConfidenceEvaluator {

    /** GOOD 的航向不确定度上限（度）。 */
    const val GOOD_HEADING_DEG: Float = 8f

    /** FAIR 的航向不确定度上限（度）。 */
    const val FAIR_HEADING_DEG: Float = 15f

    /** 近距离门槛（米）：比这更近时高度/定位误差占比过大，降一档。 */
    const val CLOSE_RANGE_M: Double = 20.0

    /**
     * ROTATION_VECTOR 的精度档位 → 航向不确定度的经验折算（度）。
     *
     * Android 的 `SensorManager.SENSOR_STATUS_*` 只给 4 档，不直接给角度。
     * 折算值取各档的行业经验上限，**宁可保守**（高估误差不会害人，低估会）。
     */
    fun headingAccuracyFromSensorStatus(status: Int): Float = when (status) {
        3 -> 3f     // SENSOR_STATUS_ACCURACY_HIGH
        2 -> 8f     // SENSOR_STATUS_ACCURACY_MEDIUM
        1 -> 15f    // SENSOR_STATUS_ACCURACY_LOW
        else -> 25f // UNRELIABLE / 未知
    }

    /**
     * 综合评估。
     *
     * @param gpsAccuracyM `Location.accuracy`；null/非正 → 直接 POOR（无定位不算可信）
     * @param headingAccuracyDeg 航向不确定度；null = 未知，按 12° 保守处理
     * @param nearestTargetMeters 最近目标距离；null 表示视野内没有目标（不影响分级）
     * @param thresholds GPS 三档阈值（V1.5-004 P0-3；与图斑 ±N m 标注同源）
     * @param fixAgeMillis 当前解龄（毫秒；`-1` = 未知，不降档）；超 [DisplayThresholds.ageLimitMillis] 降一档
     */
    fun evaluate(
        gpsAccuracyM: Float?,
        headingAccuracyDeg: Float?,
        nearestTargetMeters: Double? = null,
        groundAssumed: Boolean = true,
        thresholds: DisplayThresholds = DisplayThresholds.DEFAULT,
        fixAgeMillis: Long = -1L
    ): OverlayConfidence {
        val reasons = ArrayList<String>(3)

        if (gpsAccuracyM == null || !gpsAccuracyM.isFinite() || gpsAccuracyM <= 0f) {
            reasons.add("无有效定位")
            return OverlayConfidence(
                gpsAccuracyM = gpsAccuracyM,
                headingAccuracyDeg = headingAccuracyDeg,
                groundAssumed = groundAssumed,
                nearestTargetMeters = nearestTargetMeters,
                level = ConfidenceLevel.POOR,
                reasons = reasons
            )
        }

        val heading = if (headingAccuracyDeg == null || !headingAccuracyDeg.isFinite()) {
            reasons.add("航向精度未知，按 ±12° 估算")
            12f
        } else {
            headingAccuracyDeg
        }

        var level = when {
            gpsAccuracyM <= thresholds.greenMaxM.toFloat() && heading <= GOOD_HEADING_DEG ->
                ConfidenceLevel.GOOD
            gpsAccuracyM <= thresholds.yellowMaxM.toFloat() && heading <= FAIR_HEADING_DEG ->
                ConfidenceLevel.FAIR
            else -> ConfidenceLevel.POOR
        }

        if (gpsAccuracyM > thresholds.greenMaxM.toFloat()) {
            reasons.add("定位精度 ±${gpsAccuracyM.toInt()}m")
        }
        if (heading > GOOD_HEADING_DEG) {
            reasons.add("航向精度 ±${heading.toInt()}°")
        }
        if (groundAssumed) {
            reasons.add("平坦地形假设")
        }
        // 解龄超限降一档（V1.5-004 P0-3；只降不升，与三档标注同一判定）
        if (thresholds.ageExceeded(fixAgeMillis)) {
            reasons.add("解龄超限")
            level = when (level) {
                ConfidenceLevel.GOOD -> ConfidenceLevel.FAIR
                else -> ConfidenceLevel.POOR
            }
        }

        // 近距离降档：同样的绝对误差，近距离时角度误差成倍放大
        val near = nearestTargetMeters
        if (near != null && near > 0.0 && near < CLOSE_RANGE_M) {
            reasons.add("目标距离仅 ${near.toInt()}m，误差放大")
            level = when (level) {
                ConfidenceLevel.GOOD -> ConfidenceLevel.FAIR
                else -> ConfidenceLevel.POOR
            }
        }

        return OverlayConfidence(
            gpsAccuracyM = gpsAccuracyM,
            headingAccuracyDeg = heading,
            groundAssumed = groundAssumed,
            nearestTargetMeters = nearestTargetMeters,
            level = level,
            reasons = reasons
        )
    }
}
