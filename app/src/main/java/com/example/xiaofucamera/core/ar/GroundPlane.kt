package com.example.xiaofucamera.core.ar

/**
 * 平坦地形假设（MVP）。
 *
 * ## 核心思想：只用相对高差
 *
 * 手机 GPS 的 `Location.altitude` 官方口径是 WGS84 椭球高，但国内不少机型/定制 ROM
 * 给的是 MSL 正高（相对大地水准面），两者在中国区域相差约 −10~−30m。若直接把
 * 这个值当椭球高、再把地面取 0，会引入**几十米的系统性高程误差**——
 * 在 1.5m 机高的手持场景下，这等于彻底失效。
 *
 * 规避方式不是"猜口径"，而是**根本不用绝对高程**：
 *
 * ```
 * 地面平面高程 = 相机高程 − 持握手高
 * ```
 *
 * 相机与地面用同一个（可能是错的）基准相减，基准偏差自动抵消，只留下
 * 1.5m 这个我们真正关心的相对量。这也是 MVP 能成立的关键设计，不是精度妥协。
 *
 * ## 已知边界（必须告知用户）
 *
 * 该假设等价于「脚下是一块水平面」。实际地形起伏时偏差按 `atan(Δh/d)` 放大：
 *
 * | 距离 | Δh=2m | Δh=5m |
 * |---|---|---|
 * | 20m | ≈360px | 出画面 |
 * | 50m | ≈150px | ≈360px |
 * | 100m | ≈75px | ≈185px |
 *
 * （1080×1920、fl35=27、fy=2160 口径下估算）
 *
 * 所以 UI 必须常显「平坦地形假设」提示，且**禁止**基于叠加位置做定点/量测。
 */
object GroundPlane {

    /**
     * 默认持握手高（米）。
     *
     * 1.5m 取自桌面端 `DEFAULT_HANDHELD_HEIGHT`（成年男性胸口持握的行业惯例值）。
     * 举过头顶俯拍、或蹲姿贴地拍摄时偏差较大，后续可在 UI 上让用户调。
     */
    const val DEFAULT_HANDHELD_HEIGHT_M: Double = 1.5

    /** 允许的持握手高范围（米）：低于 0.3 不像手持，高于 3 不像人举着。 */
    val HANDHELD_HEIGHT_RANGE_M: ClosedFloatingPointRange<Double> = 0.3..3.0

    /**
     * AR 地面平面额外允许的**地形修正**幅度（米）。
     *
     * 投影里那个「机高」参数在现场其实混着两件事：真实持握高度（0.3~3.0m）和
     * **地块与站位的高差**（人站在坡下看坡上的地，地面平面就在相机上方，机高为负）。
     * 微调旋钮拧的就是后者，所以 AR 这一条链的夹取边界要在机高范围之外再放这么宽，
     * 否则旋钮拧过 ±1.2/1.5 之后会被 [HANDHELD_HEIGHT_RANGE_M] 夹死——
     * 界面照常响应、画面一动不动（r47 数值实验实测到的"静默失效"，见
     * `ArHeightOffsetRangeScanTest`）。
     *
     * 5.0m 与现场微调的最大偏移同量级（[ArCalibrationOffset.HEIGHT_RANGE_M]）：
     * 1.5m 基准机高 ±5m ⇒ −3.5~6.5m，落在下面 [AR_GROUND_HEIGHT_RANGE_M] 内。
     */
    const val GROUND_OFFSET_MARGIN_M: Double = 5.0

    /**
     * AR 叠加允许的「相机相对地面平面的高度」范围（米）= 机高范围 ± [GROUND_OFFSET_MARGIN_M]。
     *
     * ⚠️ **只有 AR 投影链用这个范围**（[SpotOverlayProjection.project] 与
     * `ArCalibrationOffset.adjustedHandheldHeightM`）。其它地方（HUD 读数、校验、
     * 调试环的物理机高）仍用 [HANDHELD_HEIGHT_RANGE_M]——那里 5m 高的"机高"确实是脏数据。
     */
    val AR_GROUND_HEIGHT_RANGE_M: ClosedFloatingPointRange<Double> =
        (HANDHELD_HEIGHT_RANGE_M.start - GROUND_OFFSET_MARGIN_M)..
            (HANDHELD_HEIGHT_RANGE_M.endInclusive + GROUND_OFFSET_MARGIN_M)

    /**
     * AR 投影链的高度收敛（含地形修正）。
     *
     * 负值 = 地块比站位高（地面平面在相机上方），是坡地场景的正常取值，不是脏数据。
     */
    fun effectiveArGroundHeightM(heightM: Double): Double = when {
        !heightM.isFinite() -> DEFAULT_HANDHELD_HEIGHT_M
        heightM < AR_GROUND_HEIGHT_RANGE_M.start -> AR_GROUND_HEIGHT_RANGE_M.start
        heightM > AR_GROUND_HEIGHT_RANGE_M.endInclusive -> AR_GROUND_HEIGHT_RANGE_M.endInclusive
        else -> heightM
    }

    /**
     * 地面平面高程（米）——**物理机高**口径，入参会被 [HANDHELD_HEIGHT_RANGE_M] 收敛。
     *
     * ⚠️ AR 叠加**不要**用这个：AR 的高度参数已经由 [effectiveArGroundHeightM] 收敛过
     * （含地形修正，可为负），再走这里会被二次夹到 0.3~3.0——r47 单测实测到过这个坑：
     * 有效机高显示 8.0m，地面高程却按 3.0m 算，两者对不上。AR 请用 [groundElevationForArM]。
     *
     * @param cameraAltM 相机高程（任意基准，只要与地面同基准即可）
     * @param handheldHeightM 持握手高（米），会被裁到 [HANDHELD_HEIGHT_RANGE_M]
     */
    fun groundElevationM(
        cameraAltM: Double,
        handheldHeightM: Double = DEFAULT_HANDHELD_HEIGHT_M
    ): Double = cameraAltM - effectiveHandheldHeightM(handheldHeightM)

    /**
     * AR 口径的地面平面高程（米）：**不再夹取**。
     *
     * 调用方必须已经用 [effectiveArGroundHeightM] 收敛过 `groundHeightM`
     * （`SpotOverlayProjection.project` 与 `ArCalibrationOffset.heightLog` 都是这样做的）。
     * 分开一个函数的理由见 [groundElevationM] 的警告：两处各夹一次，界面上会是
     * "日志说 8.0m、画面按 3.0m"的分裂。
     */
    fun groundElevationForArM(cameraAltM: Double, groundHeightM: Double): Double =
        cameraAltM - groundHeightM

    /**
     * 收敛后的持握手高（米）。
     *
     * 对外暴露是为了让 HUD 能显示**实际生效**的值：用户把滑块拖到 5m 时，
     * 界面若还显示 5m 而计算用 3m，就是「显示与行为不一致」。
     */
    fun effectiveHandheldHeightM(heightM: Double): Double = sanitizeHeight(heightM)

    /**
     * 把图斑顶点落到地面平面。
     *
     * @param points 原始顶点（通常 `altM = null`）
     * @return 全部带 `altM = 地面高程` 的新列表（原列表不变）
     */
    fun lieOnGround(
        points: List<GeoPoint>,
        cameraAltM: Double,
        handheldHeightM: Double = DEFAULT_HANDHELD_HEIGHT_M
    ): List<GeoPoint> {
        val ground = groundElevationM(cameraAltM, handheldHeightM)
        return points.map { it.copy(altM = ground) }
    }

    /** 单点落到地面平面。 */
    fun lieOnGround(
        point: GeoPoint,
        cameraAltM: Double,
        handheldHeightM: Double = DEFAULT_HANDHELD_HEIGHT_M
    ): GeoPoint = point.copy(altM = groundElevationM(cameraAltM, handheldHeightM))

    private fun sanitizeHeight(heightM: Double): Double = when {
        !heightM.isFinite() -> DEFAULT_HANDHELD_HEIGHT_M
        heightM < HANDHELD_HEIGHT_RANGE_M.start -> HANDHELD_HEIGHT_RANGE_M.start
        heightM > HANDHELD_HEIGHT_RANGE_M.endInclusive -> HANDHELD_HEIGHT_RANGE_M.endInclusive
        else -> heightM
    }
}
