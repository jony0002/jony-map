package com.example.xiaofucamera.core.ar

import java.util.Locale
import kotlin.math.abs

/**
 * 手动锚点（任务 7 / 7.3）。
 *
 * ## 锚点是什么，不是什么
 *
 * 锚点**不是** ARCore 的空间锚点（我们没有 ARCore），也不是"一个固定的世界坐标"。
 * 它是一次**对齐动作的完整快照**：
 *
 * | 字段 | 语义 |
 * |---|---|
 * | [lonDeg]/[latDeg] | 对齐那一刻**相机**在哪（原始 GPS，用于判"走远了"） |
 * | [biasEastM]/[biasNorthM] | GPS 偏差向量（米）——`校正后测量 = 原始 GPS − 偏差向量` |
 * | [headingDeg] | 当时的朝向偏置（与任务 3 合并记录） |
 * | [savedAtMillis] | 对齐时刻（判过期） |
 *
 * ## 为什么偏差向量 = −平移量
 *
 * v0.2.8 的 `shiftEastM/NorthM` 是**相机位移**（`相机 = GPS + shift`）。
 * 偏差向量的定义是"GPS 比真值偏了多少"（`真值 = GPS − bias`）。两者差一个符号：
 *
 * ```
 * bias = −shift
 * ```
 *
 * 本批**不改 CSV 列名与符号**（`shift_east_m` / `shift_north_m` 保持 v0.2.8 语义），
 * 只在锚点里换算一次，避免跨版本对照时把符号搞反。
 *
 * ## 为什么锚点不能被 GPS 更新
 *
 * 锚点一旦被 GPS 帧改写，就退化成"每帧重算偏差"——偏差会跟着 GPS 噪声跑，
 * 等于没有锚定（这正是 continuous 模式的病）。所以本类**只在用户对齐时创建**，
 * 之后只读；唯一的变化途径是"重新对齐"（创建新锚点）。
 *
 * ## 落库后的重启语义（2026-12-07 裁定：**沿用 + 重置 100m/30min 计时**）
 *
 * ⚠️ 现状：锚点仍是**纯内存**（重启即丢，界面上不做任何"已保存"暗示）。
 * 本节是**落库时的既定结论**，随 AR 专业版落库直接执行，不要再重新讨论一遍。
 *
 * ### 结论
 *
 * 重启后，如果 prefs 里存着上次的锚点：
 *
 * 1. **沿用它的位置与偏差**（`lonDeg/latDeg/biasEastM/biasNorthM/headingDeg` 原样恢复）；
 * 2. **把 [savedAtMillis] 覆盖成"恢复那一刻"**（不是原保存时刻）→ `[ArAnchorPolicy.evaluate]`
 *    的 30 分钟有效期从**本次启动**重新计时；
 * 3. **100m 距离判据照旧**按锚点坐标算——重设的是时间，不是位置。
 *
 * ### 为什么是"重置计时"而不是"沿用原时刻后立刻判失效"
 *
 * | 理由 | 说明 |
 * |---|---|
 * | 偏移快照的物理含义不随进程重启改变 | `bias` 是"GPS 与真值之差"，它与这回 App 开了多久毫无关系；重启不会让 GPS 忽然变准或变歪 |
 * | 与原点沿用对称 | 原点是**同一场作业的基准**，用户已裁定"重启默认沿用、手动重设入口保留"（任务 1.2）。同一场"原点活着、锚点死了"没有道理：那时算出来的偏差与刚存下那一刻是同一个 |
 * | freshness 的本职是捕捉**漂移**，不是数"开了多久" | 30 分钟这条门槛拦的是"磁/陀螺基准和环境慢慢变了"。重启会重建世界、重新标定朝向基准，恰好把漂移清零——因此重启本身就是一次"重新起算"，把旧计时继续往下走反而是**多扣**了一次 |
 *
 * 反过来说，如果"沿用并立刻判失效"，每次重开 App 都会提示重校（外业一天要开十几次），
 * 提示会迅速退化成噪声，真正该重校时反而没人看。
 *
 * ### 落库时要一起做的（别只做一半）
 *
 * - 编码：⛔ 不能用 `putFloat` 存经纬度/偏差（约 1m 误差），须按 double `toRawBits()` 存 long
 *   （照抄 [com.example.xiaofucamera.core.ar.ArOriginPrefs] 的做法）；
 * - 恢复后**必须**重算一次 `_arAnchorFreshness`（`nowMillis = 恢复时刻`），不能把旧值搬过来；
 * - 清原点时是否连带清锚点：**不清**（原点是世界基准，锚点是校准凭证，两者生命周期独立），
 *   但界面上要能让用户单独清锚点。
 */
data class ArAnchor(
    val lonDeg: Double,
    val latDeg: Double,
    val biasEastM: Double,
    val biasNorthM: Double,
    val headingDeg: Double,
    val savedAtMillis: Long
) {

    /** 偏差向量模长（米）——现场"这次推了多远"的那个数。 */
    val biasMagnitudeM: Double get() = kotlin.math.hypot(biasEastM, biasNorthM)

    fun logText(): String = String.format(
        Locale.ROOT,
        "锚点=%.7f,%.7f 偏差=东%+.1fm 北%+.1fm 模长=%.1fm 朝向=%+.1f° 时间=%d",
        lonDeg, latDeg, biasEastM, biasNorthM, biasMagnitudeM, headingDeg, savedAtMillis
    )
}

/** 锚点新鲜度（任务 7.3：离锚点 > 100m 或过期 → 提示重新对齐）。 */
enum class AnchorFreshness {
    /** 没有锚点。 */
    NONE,

    /** 可用。 */
    OK,

    /** 离锚点太远（GPS 偏差与要素绘制误差都随位置变，旧锚点不再可信）。 */
    TOO_FAR,

    /** 过期（时间久了，磁/陀螺基准、定位环境都可能变）。 */
    EXPIRED;

    fun display(): String = when (this) {
        NONE -> "无锚点"
        OK -> "有效"
        TOO_FAR -> "离锚点过远"
        EXPIRED -> "锚点过期"
    }

    /** 是否需要提示用户重新对齐。 */
    val needsRealign: Boolean get() = this == TOO_FAR || this == EXPIRED
}

/**
 * 锚点新鲜度判定（纯函数，便于单测与日志复现）。
 *
 * 两个门槛都可配：现场如果发现 100m 太宽松（GPS 偏差在 100m 内就能变 1m），
 * 改 [DEFAULT_MAX_DISTANCE_M] 即可，不必改逻辑。
 *
 * 📌 落库后的重启语义已裁定为**"沿用 + 重置计时"**：恢复时 `savedAtMillis` 要覆盖成恢复时刻，
 * 所以这里**不需要**（也不该）知道"进程启动时刻"。理由见 [ArAnchor] 类注释同名小节。
 */
object ArAnchorPolicy {

    /** 离锚点最大距离（米）。 */
    const val DEFAULT_MAX_DISTANCE_M: Double = 100.0

    /** 锚点有效期（毫秒）：30 分钟。 */
    const val DEFAULT_MAX_AGE_MILLIS: Long = 30L * 60L * 1000L

    /**
     * 判一次。
     *
     * @param anchor 当前锚点；`null` → [AnchorFreshness.NONE]
     * @param nowMillis 现在
     * @param lonDeg 当前经度；`NaN` = 无定位 → 只判过期，不判距离
     * @param latDeg 当前纬度
     */
    fun evaluate(
        anchor: ArAnchor?,
        nowMillis: Long,
        lonDeg: Double = Double.NaN,
        latDeg: Double = Double.NaN,
        maxDistanceM: Double = DEFAULT_MAX_DISTANCE_M,
        maxAgeMillis: Long = DEFAULT_MAX_AGE_MILLIS
    ): AnchorFreshness {
        if (anchor == null) return AnchorFreshness.NONE
        if (maxAgeMillis > 0 && nowMillis > 0 && anchor.savedAtMillis > 0) {
            val age = nowMillis - anchor.savedAtMillis
            if (age > maxAgeMillis) return AnchorFreshness.EXPIRED
        }
        if (lonDeg.isFinite() && latDeg.isFinite() && anchor.lonDeg.isFinite()) {
            val d = GeoMath.horizontalDistanceMeters(anchor.lonDeg, anchor.latDeg, lonDeg, latDeg)
            if (d.isFinite() && d > maxDistanceM) return AnchorFreshness.TOO_FAR
        }
        return AnchorFreshness.OK
    }

    /** 离锚点距离（米）；无锚点或无定位 → `NaN`。 */
    fun distanceM(anchor: ArAnchor?, lonDeg: Double, latDeg: Double): Double {
        if (anchor == null) return Double.NaN
        if (!lonDeg.isFinite() || !latDeg.isFinite()) return Double.NaN
        return GeoMath.horizontalDistanceMeters(anchor.lonDeg, anchor.latDeg, lonDeg, latDeg)
    }

    /** 由当前平移量构造锚点（`bias = −shift`，见 [ArAnchor] 类注释）。 */
    fun fromCalibration(
        calibration: ArCalibrationOffset,
        lonDeg: Double,
        latDeg: Double,
        nowMillis: Long
    ): ArAnchor = ArAnchor(
        lonDeg = lonDeg,
        latDeg = latDeg,
        biasEastM = -calibration.shiftEastM,
        biasNorthM = -calibration.shiftNorthM,
        headingDeg = calibration.headingDeg,
        savedAtMillis = nowMillis
    )

    /** 锚点 → 平移量（反向换算，供"沿用锚点"写回偏移）。 */
    fun toShift(anchor: ArAnchor): ArCalibrationOffset = ArCalibrationOffset(
        headingDeg = anchor.headingDeg,
        shiftEastM = -anchor.biasEastM,
        shiftNorthM = -anchor.biasNorthM
    )

    /** 偏差向量是否"实质为零"（米）。 */
    fun isZeroBias(anchor: ArAnchor, epsilonM: Double = 0.05): Boolean =
        abs(anchor.biasEastM) < epsilonM && abs(anchor.biasNorthM) < epsilonM
}

/**
 * 锚点相关提示语的**唯一定义**（v0.3.6）。
 *
 * ## 为什么要抽成常量，而不是直接写在界面里
 *
 * 12-07 现场：零偏移时点「锚点」，弹出的原话是
 * 「锚点未保存：还没有任何偏移，先推平移/调朝向再存」——
 * 现场读成"按钮坏了 / 采原点期间被锁住"，于是反复点、反复试，
 * 最后在 17:27~17:30 连点了 6 次（日志有据）。
 *
 * 病根不是文案太短，而是**它把"没有可存的内容"说成了"你操作错了"**。
 * 锚点存的是**校准偏移的快照**（见 [ArAnchor] 类注释），所以正确的说法是
 * "它拿什么当内容、要先做什么"，而不是抱怨"怎么是空的"。
 *
 * 抽成常量是为了让"改文案"这件事有测试盯着：这句是**外业能读懂的契约**，
 * 不该在后续重构里被悄悄改回去。
 */
object ArAnchorHint {

    /**
     * 零偏移时的提示（替换 v0.3.4 那句"像故障"的文案）。
     *
     * 语义三件套都要在：①锚点存的是什么（校准偏移）②为什么这次没存（还没校准）
     * ③下一步做什么（先校准图斑）。少任何一件，现场就会开始猜。
     */
    const val NEEDS_CALIBRATION: String = "锚点用于保存校准偏移，请先校准图斑再存"

    /** 日志里的同义表述（保留"当前无任何偏移"的机械事实，便于事后 grep）。 */
    const val NEEDS_CALIBRATION_LOG: String =
        "锚点未保存：当前无任何偏移（朝向/高度/平移全 0） → 锚点用于保存校准偏移，请先校准图斑再存"
}
