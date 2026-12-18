package com.example.xiaofucamera.core.ar

/**
 * 一帧叠加结果（**相机图像像素**，未做 View 映射）。
 *
 * @property paths 裁剪后的**绘制路径**：闭合环时只有一条（≥3 点）；开放折线（线要素）
 *   可能被视锥切成多段，每段 ≥2 点。空 = 几何不在视野内
 * @property closed 这批路径要不要闭合（面/点 = true，线 = false）
 * @property nearestDistanceM 相机到最近顶点的水平距离（米），HUD 显示用
 * @property nearestBearingDeg 最近顶点的真方位角（度，北 0 顺时针），HUD 显示用
 * @property groundAltM 本次使用的地面平面高程（米，与 [CameraPose.altM] 同基准）
 * @property handheldHeightM 本次使用的持握手高（米）
 */
data class SpotOverlayFrame(
    val paths: List<List<ScreenPoint>>,
    val closed: Boolean,
    val nearestDistanceM: Double?,
    val nearestBearingDeg: Double?,
    val groundAltM: Double,
    val handheldHeightM: Double
) {

    /**
     * 闭合环时的唯一环（兼容 r52 起的既有调用与测试）；开放折线返回空列表。
     *
     * 新代码请直接用 [paths]——线要素可能有多段，用 [ring] 会丢掉除第一段以外的部分。
     */
    val ring: List<ScreenPoint>
        get() = if (closed) paths.firstOrNull().orEmpty() else emptyList()

    /** 是否有可绘制路径。 */
    val isVisible: Boolean get() = paths.isNotEmpty()
}

/**
 * 图斑叠加的单帧投影（纯函数，无 Android 依赖）。
 *
 * 把「地理顶点 + 位姿 + 内参」压成「一组图像像素路径」，UI 层只剩
 * `ViewMapping.toView` + `Path` 两件事。这样做的原因：
 * 投影口径（俯角符号、平坦地形、相对高差）全部收敛在这一层，Compose 层不碰数学，
 * 出偏差时能直接对着单测定位，而不是在 Canvas 里猜。
 *
 * ## 两种形态（[closed]）
 *
 * - `closed = true`（面图斑 / 点方框）：走 [PinholeProjector.projectRing] 的
 *   Sutherland–Hodgman 闭合裁剪，贴边时由锥面连接边补上缺口；
 * - `closed = false`（线要素）：走 [PinholeProjector.projectPolyline] 的开放裁剪，
 *   跨锥进出被切成多段，**不补连接边**——补了就会凭空多出一条横穿画面的假边。
 *
 * ## 高程口径（**不要绕过这一层**）
 *
 * 图斑顶点通常不带高程。本函数统一用「相机高程 − 持握手高」作为地面平面，
 * 二者同基准相减，GPS 高程基准（椭球高 / 正高）无论哪个都不会引入系统性偏差——
 * 详见 [GroundPlane]。若调用方自己先把顶点落到某个绝对高程上，就会重新引入
 * 几十米的基准差。
 */
object SpotOverlayProjection {

    /**
     * 投影一帧。
     *
     * @param ring 顶点序列（WGS84，`altM` 会被忽略并统一落到地面平面）。闭合环与
     *   开放折线共用这一个参数，形态由 [closed] 决定
     * @param pose 相机位姿（俯角口径，见 [CameraPose]）
     * @param intrinsics 内参（已含变焦）
     * @param handheldHeightM 相机相对地面平面的高度（米）。**AR 链路口径**：
     *   既含物理机高（1.5m），也含现场微调折进来的地形高差，故按
     *   [GroundPlane.AR_GROUND_HEIGHT_RANGE_M] 收敛（比物理机高范围宽 ±5m）；
     *   越界值（脏数据）仍会被夹住，不会漏进 Canvas
     * @param closed 是否按闭合环处理（面/点 true，线 false）
     * @param worldOrigin 世界原点（v0.4.0）；`null` = ENU 基准取相机，与 v0.3.9 逐位相同
     * @param cameraEnuM 相机在世界系中的位置（米）；`null` = 由 pose 现算
     */
    fun project(
        ring: List<GeoPoint>,
        pose: CameraPose,
        intrinsics: CameraIntrinsics,
        handheldHeightM: Double = GroundPlane.DEFAULT_HANDHELD_HEIGHT_M,
        closed: Boolean = true,
        worldOrigin: ArOrigin? = null,
        cameraEnuM: DoubleArray? = null,
    ): SpotOverlayFrame {
        // 相机高程保持 GPS 原值，图斑落到「相机高程 − 机高」——
        // 这 1.5m 是唯一真正参与计算的绝对量，其余基准差自动抵消。
        // 收敛用 AR 口径（机高 ± 地形修正），不能用 HANDHELD_HEIGHT_RANGE_M：
        // 后者会把现场微调拧过 ±1.2m 的部分夹平，表现为"按了没反应"（r47 实测）。
        val handheld = GroundPlane.effectiveArGroundHeightM(handheldHeightM)
        // ⚠️ 必须用 AR 口径（不再夹取）的那个：`groundElevationM` 内部会按物理机高
        // 0.3~3.0 再夹一次，偏移拧过 ±1.5m 后就会出现"handheld 显示 8.0、地面按 3.0 算"。
        val groundAltM = GroundPlane.groundElevationForArM(pose.altM, handheld)

        val minVertices = if (closed) {
            PinholeProjector.MIN_RING_VERTICES
        } else {
            ArSpotShape.OPEN_MIN_VERTICES
        }
        if (ring.size < minVertices) {
            return SpotOverlayFrame(
                paths = emptyList(),
                closed = closed,
                nearestDistanceM = null,
                nearestBearingDeg = null,
                groundAltM = groundAltM,
                handheldHeightM = handheld
            )
        }

        val grounded = ring.map { it.copy(altM = groundAltM) }

        val projector = PinholeProjector(
            pose = pose,
            intrinsics = intrinsics,
            groundAltM = groundAltM,
            worldOrigin = worldOrigin,
            cameraEnuOverride = cameraEnuM
        )
        val paths: List<List<ScreenPoint>> = if (closed) {
            val single = projector.projectRing(grounded)
            if (single.isEmpty()) emptyList() else listOf(single)
        } else {
            projector.projectPolyline(grounded)
        }

        // 最近距离 / 方位：用原始顶点算（与裁剪无关，图斑在视野外也能给 HUD 指路）
        var nearest: GeoPoint? = null
        var nearestM = Double.MAX_VALUE
        for (p in ring) {
            val d = GeoMath.horizontalDistanceMeters(
                lon1Deg = pose.lonDeg,
                lat1Deg = pose.latDeg,
                lon2Deg = p.lonDeg,
                lat2Deg = p.latDeg,
                altM = groundAltM
            )
            if (d < nearestM) {
                nearestM = d
                nearest = p
            }
        }
        val nearestPoint = nearest
        return SpotOverlayFrame(
            paths = paths,
            closed = closed,
            nearestDistanceM = if (nearestPoint == null) null else nearestM,
            nearestBearingDeg = nearestPoint?.let {
                GeoMath.bearingDegrees(pose.lonDeg, pose.latDeg, it.lonDeg, it.latDeg)
            },
            groundAltM = groundAltM,
            handheldHeightM = handheld
        )
    }

    /**
     * 顶点级高程投影（D2.5 第二包）：**每个顶点用自带 z**，不落到任何地面平面。
     *
     * 与 [project] 的唯一区别是**不覆盖 altM**：
     * - 3D 要素（`design`/`survey`）的 z 就是几何本身，压到地面等于改写设计数据；
     * - `groundAltM` 只作 HUD 读数与"顶点缺 z 时"的兜底，不参与实际落位。
     *
     * ⚠️ 调用方必须已经把 `vertical_datum` 换算成**绝对高程**（`基准 + z`）填进
     * `altM`。本函数不做基准换算——基准是用户标定的外部量，混进投影层会让
     * "同一个 z 在不同基准下画出不同结果"变得不可追溯。
     *
     * @param ring 顶点（`altM` 必须非空，否则按 [groundAltM] 兜底）
     */
    fun projectAbsolute(
        ring: List<GeoPoint>,
        pose: CameraPose,
        intrinsics: CameraIntrinsics,
        groundAltM: Double,
        closed: Boolean = false,
        worldOrigin: ArOrigin? = null,
        cameraEnuM: DoubleArray? = null
    ): SpotOverlayFrame {
        val minVertices = if (closed) {
            PinholeProjector.MIN_RING_VERTICES
        } else {
            ArSpotShape.OPEN_MIN_VERTICES
        }
        if (ring.size < minVertices) {
            return SpotOverlayFrame(
                paths = emptyList(),
                closed = closed,
                nearestDistanceM = null,
                nearestBearingDeg = null,
                groundAltM = groundAltM,
                handheldHeightM = GroundPlane.DEFAULT_HANDHELD_HEIGHT_M
            )
        }
        val projector = PinholeProjector(
            pose = pose,
            intrinsics = intrinsics,
            groundAltM = groundAltM,
            worldOrigin = worldOrigin,
            cameraEnuOverride = cameraEnuM
        )
        val paths: List<List<ScreenPoint>> = if (closed) {
            val single = projector.projectRing(ring)
            if (single.isEmpty()) emptyList() else listOf(single)
        } else {
            projector.projectPolyline(ring)
        }
        var nearest: GeoPoint? = null
        var nearestM = Double.MAX_VALUE
        for (p in ring) {
            val d = GeoMath.horizontalDistanceMeters(
                lon1Deg = pose.lonDeg,
                lat1Deg = pose.latDeg,
                lon2Deg = p.lonDeg,
                lat2Deg = p.latDeg,
                altM = p.altM ?: groundAltM
            )
            if (d < nearestM) {
                nearestM = d
                nearest = p
            }
        }
        val nearestPoint = nearest
        return SpotOverlayFrame(
            paths = paths,
            closed = closed,
            nearestDistanceM = if (nearestPoint == null) null else nearestM,
            nearestBearingDeg = nearestPoint?.let {
                GeoMath.bearingDegrees(pose.lonDeg, pose.latDeg, it.lonDeg, it.latDeg)
            },
            groundAltM = groundAltM,
            handheldHeightM = GroundPlane.DEFAULT_HANDHELD_HEIGHT_M
        )
    }
}
