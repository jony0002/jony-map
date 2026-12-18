package com.example.xiaofucamera.domain.altitude

import kotlin.math.abs
import kotlin.math.pow

/**
 * 海拔取值结果。
 *
 * @property meters 最终海拔（米）。null = 卫星与气压计都没有可用值，水印这一行不渲染。
 * @property estimated true = 值来自气压计估算（不是真海拔），文案要写「海拔约 xx 米」。
 * @property calibrateBarometerWith 非空 = 调用方应当把它喂给气压计做校准基准
 *   （只有拿到有效卫星海拔时才非空）。
 */
data class ResolvedAltitude(
    val meters: Double?,
    val estimated: Boolean,
    val calibrateBarometerWith: Double?
)

/**
 * 海拔取值策略（纯函数，零 Android 依赖）。
 *
 * 为什么要有这个类：同一套「卫星优先 → 气压计兜底 → 顺手校准」的策略原先在**两处**各写一遍
 * （取景预览的 `rememberBarometricAltitude` 与成片的 `CaptureMetadataProvider.collect`），
 * 行为一致全靠「两处同时改对」。合并到这里之后，两处只负责**取数时刻**
 * （预览取当前值、成片取拍摄瞬间值）与把结果塞给 UI / PhotoMetadata，
 * 优先级、兜底、校准判据只有这一份。
 *
 * 规则（顺序即优先级）：
 * 1. 卫星海拔有效（|h| > [MIN_GNSS_ALTITUDE_ABS_METERS]）→ 用它，且把它作为气压计的校准基准；
 * 2. 否则用气压计估算值 → 标记 [ResolvedAltitude.estimated]（写「海拔约」）；
 * 3. 两者都没有 → [ResolvedAltitude.meters] 为 null，调用方不要渲染海拔行。
 *
 * 为什么门槛是 0.5 米而不是「非 0」：华为等机型在只有基站/Wi-Fi 定位时
 * `Location.hasAltitude()` 返回 true 但值是 `0.0`，也有机器给 ±0.1 这种噪声值。
 * 直接用会写出「海拔 0.0 米」这种假精确值，比没有更糟。所以判断用绝对值，
 * 负海拔（如死海、矿井）同样成立。
 */
object AltitudeResolver {

    /**
     * 卫星海拔的可用门槛（米）。
     * 注意这是「绝对值」门槛：-1.2 米的负海拔同样有效。
     */
    const val MIN_GNSS_ALTITUDE_ABS_METERS = 0.5

    /**
     * 解析海拔。
     *
     * @param gnssAltitudeMeters 位置源报的卫星海拔；没有位置或 `hasAltitude()` 为 false 时传 null。
     *   **不要**在这里预先过滤 0.0 —— 无效值的判定统一在本函数内，避免调用方各写一套阈值。
     * @param barometricMeters 气压计估算值（已叠加校准偏差）；无气压计或尚无读数时传 null。
     */
    fun resolve(
        gnssAltitudeMeters: Double?,
        barometricMeters: Double?
    ): ResolvedAltitude {
        val gnss = gnssAltitudeMeters?.takeIf { abs(it) > MIN_GNSS_ALTITUDE_ABS_METERS }
        return when {
            gnss != null -> ResolvedAltitude(
                meters = gnss,
                estimated = false,
                // 拿到真海拔就顺手校准气压计，之后没卫星信号时误差能从几十米压到几米
                calibrateBarometerWith = gnss
            )

            barometricMeters != null -> ResolvedAltitude(
                meters = barometricMeters,
                estimated = true,
                // 估算值不能反过来当校准基准，否则误差会自我强化
                calibrateBarometerWith = null
            )

            else -> ResolvedAltitude(meters = null, estimated = false, calibrateBarometerWith = null)
        }
    }

    // ------------------------------------------------------------------
    // 气压高度公式（国际标准大气，44330·(1-(p/p0)^(1/5.255))）。
    // 只有两处变体，收在这里防止公式再散成两份；调用方见 core/BarometerAltitude。
    // ------------------------------------------------------------------

    /** 海平面基准气压的国际标准值（hPa）。 */
    const val STANDARD_SEA_LEVEL_HPA = 1013.25

    /** 压力高度公式的指数 1/5.255。 */
    private const val INV_EXPONENT = 1.0 / 5.255

    /**
     * 未校准时的绝对高度：以「当地海平面气压（QNH）」为基准。
     *
     * 基准传 [STANDARD_SEA_LEVEL_HPA] 就是老行为（标准大气）——但天气会让真实 QNH
     * 偏离标准值很多：2026-10-26 通山实测 QNH 1023.4 hPa，比标准高 10.1 hPa，
     * 每 1 hPa ≈ 8.4 米，合计 **85 米**的系统偏差（真机显示「海拔约 -20 米」，
     * 真实约 65 米）。QNH 兜底正是为这种日子准备的，见 core/SeaLevelPressure。
     */
    fun absoluteMeters(pressureHpa: Double, seaLevelPressureHpa: Double): Double =
        44330.0 * (1.0 - (pressureHpa / seaLevelPressureHpa).pow(INV_EXPONENT))

    /**
     * 校准后的相对高度：从「校准时刻的气压 + 卫星海拔」推算当前海拔的变化量。
     *
     * 比「offset（GNSS − 绝对高度）」更物理正确：气压计测**相对**高度非常准
     * （p 降 → 升高），而绝对高度取决于基准气压——基准一变（天气/QNH 刷新），
     * offset 语义就漂移；相对公式对基准完全不敏感，p 与 p_ref 又来自同一台气压计。
     */
    fun relativeMeters(pressureNowHpa: Double, pressureRefHpa: Double): Double =
        44330.0 * ((pressureRefHpa / pressureNowHpa).pow(INV_EXPONENT) - 1.0)
}
