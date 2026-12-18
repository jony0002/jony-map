package com.example.xiaofucamera.core.ar

import java.util.Locale
import kotlin.math.atan
import kotlin.math.min

/**
 * 定位精度告警（v0.2.6 / P0-4）：用**角度**而不是米判。
 *
 * ## 为什么不能用米
 *
 * 同一个 ±3m，在 5m 处是 31°，在 20m 处是 8.5°，在 50m 处是 3.4°。
 * "精度差于 3m 就报警"在近处该报的报了，但在 50m 处会把**完全够用**的定位也报成告警，
 * 现场很快就会学会无视它——告警一旦被无视，等于没有。
 *
 * 而 AR 叠加真正吃的是**角度**：横向偏差 ≈ `距离 × tan(角度误差)`，画面上就体现为
 * 图斑整体横移。所以判据只能是
 *
 * ```
 * θ = atan(±精度 / 最近距离)      θ > 5° 才告警
 * ```
 *
 * ## 5° 是怎么来的
 *
 * 屏上可见水平视场约 32.8°（`CameraProfile` 52.5° 被 FILL_CENTER 裁掉两侧后的实测值），
 * 画面宽约 1080px ⇒ **1° ≈ 33px**。5° ≈ 165px，接近屏宽的 1/7——这个量级的横移
 * 现场一眼就能看出"线没贴住"，属于"该怀疑定位"的门槛；再小就与朝向残差（实测 1~3°）
 * 混在一起，分不清是谁的锅。
 *
 * ## 与"近距提示"的分工（v0.2.8 修了一处漏亮）
 *
 * `< 5m` 时由 [CalibrationHintCatalog.nearFieldAccuracyHint] 负责（它讲的是"画面摆动是
 * 几何必然"，措辞更长）；`≥ 5m` 由本类接管，两者**互斥**，避免同一个问题弹两行。
 *
 * ⚠️ 但"互斥"不能靠**两边各自排除**实现——第 3 次上桥的 b2 就掉进了这个缝：
 * 距离 4m、精度 ±3m（角度 37°），本类因为 `< 5m` 不报，近距提示又因为
 * `精度 > 3m` 不成立而不报，于是**两行都没出现**，现场看到的是一张"没有告警"的截图。
 *
 * 现在的分工是**分区而不是各自排除**：
 * - [shouldWarn] 只回答"角度够不够大"，**不再管距离**；
 * - [isNearField] 只回答"该由近距提示说还是由我说"。
 *
 * 界面按 `shouldWarn && !isNearField` 显示角度告警、`shouldWarn && isNearField` 显示近距提示。
 * 两条判据都只看角度与距离，**覆盖是完备的**（角度 > 阈值时必有一行出现），
 * 单测 `告警与近距提示之间没有缝` 钉死这一点。
 *
 * 纯 JVM。
 */
object AccuracyAngleWarning {

    /** 告警阈值（度）。 */
    const val THRESHOLD_DEG: Double = 5.0

    /** 本类与近距提示的分界距离（米）；更近的交给 [CalibrationHintCatalog]。 */
    const val MIN_DISTANCE_M: Double = 5.0

    /**
     * 位置误差折算成的角度不确定度（度）。
     *
     * @param accuracyM 水平精度（米）；`<= 0` 视为设备未提供 → null
     * @param distanceM 相机到要素的最近水平距离（米）；`null`/非有限 → null
     * @return 角度（度，0~90）；无法判定时 null
     */
    fun uncertaintyDeg(accuracyM: Double, distanceM: Double?): Double? {
        if (!accuracyM.isFinite() || accuracyM <= 0.0) return null
        val d = distanceM?.takeIf { it.isFinite() } ?: return null
        if (d <= 0.0) return 90.0
        return Math.toDegrees(atan(accuracyM / d))
    }

    /**
     * 角度是否超过阈值（**纯角度判据，不看距离**）。
     *
     * v0.2.8 去掉了 `< 5m 一律不报` 的分支：那条分支与近距提示的 `精度 > 3m` 条件
     * 叠在一起会留下一个缝（4m / ±3m = 37°，两边都不报，见类注释）。
     * 谁来显示由 [isNearField] 决定，本方法只回答"该不该有告警"。
     */
    fun shouldWarn(accuracyM: Double, distanceM: Double?): Boolean {
        val deg = uncertaintyDeg(accuracyM, distanceM) ?: return false
        return deg > THRESHOLD_DEG
    }

    /**
     * 是否归"近距提示"那一行说（距离 < [MIN_DISTANCE_M]）。
     *
     * 只在 [shouldWarn] 为真时才有意义：两者同时成立时界面显示近距提示（措辞更长、
     * 讲的是"摆动是几何必然"），否则显示角度告警。
     */
    fun isNearField(distanceM: Double?): Boolean {
        val d = distanceM?.takeIf { it.isFinite() } ?: return false
        return d < MIN_DISTANCE_M
    }

    /**
     * 告警文案：`位置误差 ≈14°（12m 处 ±3m）`。
     *
     * 把角度放前面：现场先要知道"错多少度"，米只是解释来源。
     */
    fun text(accuracyM: Double, distanceM: Double): String {
        val deg = uncertaintyDeg(accuracyM, distanceM) ?: return "位置误差未知"
        val rounded = min(deg, 90.0)
        return String.format(
            Locale.ROOT,
            "位置误差 ≈%.0f°（%.0fm 处 ±%.0fm）",
            rounded,
            distanceM,
            accuracyM
        )
    }
}
