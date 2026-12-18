package com.example.xiaofucamera.core.ar

import kotlin.math.abs
import kotlin.math.max

/**
 * 世界标记类型（v0.3.4 渲染批）。
 *
 * 两者在数据层是不同东西——原点是一次性世界基准，锚点是"对齐快照"——
 * 但在**实景里它们是同一种视觉需求**："我刚打的那个点，在相机里到底在哪"。
 * 所以投影这一层把它们统一成"世界坐标 → 屏幕落位"，绘制层再用颜色区分。
 */
enum class ArMarkerKind {
    /** 世界原点（ENU 站心）。 */
    ORIGIN,

    /** 手动锚点（对齐时的相机位置）。 */
    ANCHOR
}

/**
 * 一个标记的屏幕落位结果。
 *
 * @property u 相机图像像素横坐标
 * @property v 相机图像像素纵坐标（下正）
 * @property inView 是否真的在视锥内。`false` 时 [u]/[v] 是**边缘指示点**
 *   （贴着画面边界），含义是"往这个方向转就能看到"
 * @property distanceM 相机到标记的水平距离（米）
 * @property bearingDeg 相机 → 标记的真方位角（度，北 0 顺时针）
 * @property relativeDeg 标记相对**视轴**的偏角（度）：负=左，正=右，±180 内
 */
data class ArMarkerScreen(
    val kind: ArMarkerKind,
    val u: Float,
    val v: Float,
    val inView: Boolean,
    val distanceM: Double,
    val bearingDeg: Double,
    val relativeDeg: Double
)

/**
 * 世界标记（原点 / 锚点）→ 屏幕像素的投影（纯函数，无 Android 依赖）。
 *
 * ## 为什么单独一层而不是塞进 `SpotOverlayProjection`
 *
 * 图斑投影要处理"顶点序列 + 视锥裁剪 + 闭合/开放"三种形态，是**几何批处理**；
 * 标记只是**一个点**，而且需求相反：图斑出了视锥就裁掉（画不了），
 * 标记出了视锥**必须仍然给出方向**（否则现场"打了原点却看不到"就完全没有信息）。
 * 两者共用 [PinholeProjector] 的数学，但出口语义不同，硬塞在一起会让
 * "裁空"和"在画面外"这两种情况混在一个返回值里。
 *
 * ## 高程口径
 *
 * 标记一律落到**地面平面**（与图斑同一口径 [GroundPlane.groundElevationForArM]）。
 * 原点/锚点记录的是"人站的位置"，不是"手机举的位置"——落到相机高程会浮在半空，
 * 距离越近偏得越离谱（1.5m 机高在 3m 处就是 26° 的俯角误差）。
 */
object ArMarkerProjection {

    /**
     * 把"当前原点 / 当前锚点"组装成待投影的标记表（纯函数）。
     *
     * 抽出来是为了让**恢复链路**能被测到：原点现在会从持久化恢复（任务 1.2），
     * 而渲染是新建的（v0.3.4）——两者组合出一条此前没跑过的路径
     * 「启动 → 从 prefs 恢复 → 投影」。若渲染层自己写一段 `origin?.let {...}`，
     * 这段逻辑就只存在于 Compose 里，JVM 单测碰不到，"恢复后圆点不出现"只能到现场才发现。
     */
    fun buildMarkers(
        origin: ArOrigin?,
        anchor: ArAnchor?
    ): List<Pair<ArMarkerKind, GeoPoint>> {
        val list = ArrayList<Pair<ArMarkerKind, GeoPoint>>(2)
        origin?.let { list.add(ArMarkerKind.ORIGIN to GeoPoint(it.lonDeg, it.latDeg)) }
        anchor?.let { list.add(ArMarkerKind.ANCHOR to GeoPoint(it.lonDeg, it.latDeg)) }
        return list
    }

    /**
     * 投影一批标记。
     *
     * @param markers 标记（类型 + 地理坐标；坐标的 `altM` 会被忽略并统一落到地面）
     * @param pose 相机位姿
     * @param intrinsics 内参
     * @param handheldHeightM 相机相对地面的高度（米），口径同图斑投影
     * @param edgeMarginPx 边缘指示点距画面边界的最小像素（避免贴边被裁掉一半）
     * @param worldOrigin 世界原点（v0.4.0）；`null` = ENU 基准取相机
     * @param cameraEnuM 相机在世界系中的位置（米）；`null` = 由 pose 现算
     */
    fun project(
        markers: List<Pair<ArMarkerKind, GeoPoint>>,
        pose: CameraPose,
        intrinsics: CameraIntrinsics,
        handheldHeightM: Double = GroundPlane.DEFAULT_HANDHELD_HEIGHT_M,
        edgeMarginPx: Float = DEFAULT_EDGE_MARGIN_PX,
        worldOrigin: ArOrigin? = null,
        cameraEnuM: DoubleArray? = null
    ): List<ArMarkerScreen> {
        if (markers.isEmpty()) return emptyList()
        val handheld = GroundPlane.effectiveArGroundHeightM(handheldHeightM)
        val groundAltM = GroundPlane.groundElevationForArM(pose.altM, handheld)
        val projector = PinholeProjector(
            pose = pose,
            intrinsics = intrinsics,
            groundAltM = groundAltM,
            worldOrigin = worldOrigin,
            cameraEnuOverride = cameraEnuM
        )
        return markers.map { (kind, geo) ->
            val grounded = GeoPoint(geo.lonDeg, geo.latDeg, groundAltM)
            val cam = projector.toCameraSpace(grounded)
            val distanceM = GeoMath.horizontalDistanceMeters(
                lon1Deg = pose.lonDeg,
                lat1Deg = pose.latDeg,
                lon2Deg = geo.lonDeg,
                lat2Deg = geo.latDeg,
                altM = groundAltM
            )
            val bearingDeg = GeoMath.bearingDegrees(
                pose.lonDeg, pose.latDeg, geo.lonDeg, geo.latDeg
            )
            val relativeDeg = normalizeSigned(bearingDeg - pose.yawDeg)
            val hit = projector.projectPoint(grounded)
            if (hit != null) {
                ArMarkerScreen(
                    kind = kind,
                    u = hit.u,
                    v = hit.v,
                    inView = true,
                    distanceM = distanceM,
                    bearingDeg = bearingDeg,
                    relativeDeg = relativeDeg
                )
            } else {
                // 视锥外：把相机系方向夹到画面边界上，给出"往哪转"的指示。
                // 用 |z| 而不是 z 做分母：点在背后（z<0）时符号翻转会把指示甩到反方向，
                // 取绝对值后 x/y 的左右上下符号保持不变，指示才是对的。
                val zAbs = max(abs(cam[2]), 1e-6)
                var tx = cam[0] / zAbs
                var ty = cam[1] / zAbs
                val txMax = intrinsics.cx / intrinsics.fx
                val tyMax = intrinsics.cy / intrinsics.fy
                // 按超出比例整体收缩：保持方向不变，只把它压回画面矩形边界
                val scale = max(
                    abs(tx) / max(txMax, 1e-6),
                    abs(ty) / max(tyMax, 1e-6)
                )
                if (scale > 1.0) {
                    tx /= scale
                    ty /= scale
                }
                val u = (intrinsics.cx + intrinsics.fx * tx).toFloat()
                val v = (intrinsics.cy - intrinsics.fy * ty).toFloat()
                ArMarkerScreen(
                    kind = kind,
                    u = u.coerceIn(edgeMarginPx, max(edgeMarginPx, intrinsics.imageWidth - edgeMarginPx)),
                    v = v.coerceIn(edgeMarginPx, max(edgeMarginPx, intrinsics.imageHeight - edgeMarginPx)),
                    inView = false,
                    distanceM = distanceM,
                    bearingDeg = bearingDeg,
                    relativeDeg = relativeDeg
                )
            }
        }
    }

    /** 归一化到 (−180, 180]。 */
    internal fun normalizeSigned(deg: Double): Double {
        if (!deg.isFinite()) return Double.NaN
        var d = deg % 360.0
        if (d > 180.0) d -= 360.0
        if (d <= -180.0) d += 360.0
        return d
    }

    /** 边缘指示点默认离画面边界的像素距离。 */
    const val DEFAULT_EDGE_MARGIN_PX: Float = 26f

    /** 小于此距离的标记视为"脚下"，绘制层可改为固定位置提示。 */
    const val UNDERFOOT_M: Double = 1.0

    /**
     * 小于此距离时**不显示方位**（v0.3.8，12-08 裁定 3）。
     *
     * 两点重合时方位是 `atan2(0, 0)` 的产物——恒为 0（正北），减掉当前朝向就得到
     * 一个"看起来很像真的"的读数。12-08 D 段回环到原点时标签显示「左89° 0.0m」：
     * 89.39° 恰好等于当时的朝向，也就是说那个方位**只反映手机朝哪边**，
     * 与目标在哪毫无关系。数字一旦显示出来就会被当成测量结果，所以近到没有方向可言时
     * 干脆不显示（显示 `—`），而不是给一个确定性错误的数。
     */
    const val BEARING_MEANINGLESS_M: Double = 0.5

    /**
     * 按深度排序的绘制顺序：**远的先画**，近的压在上面。
     *
     * 原点与锚点常常重合（对齐完就存锚点），谁在上层必须确定，
     * 否则同一份数据在不同帧里会闪。
     */
    fun drawOrder(list: List<ArMarkerScreen>): List<ArMarkerScreen> =
        list.sortedByDescending { it.distanceM }

    /** 距离文案（米，>1000 转公里）——绘制层与日志共用，避免两处格式不一致。 */
    fun distanceText(distanceM: Double): String = when {
        !distanceM.isFinite() -> "--"
        distanceM >= 1000.0 -> String.format(java.util.Locale.ROOT, "%.2fkm", distanceM / 1000.0)
        distanceM >= 10.0 -> String.format(java.util.Locale.ROOT, "%.0fm", distanceM)
        else -> String.format(java.util.Locale.ROOT, "%.1fm", distanceM)
    }

    /**
     * 偏角文案（左/右/正前）。
     *
     * @param relativeDeg 目标相对朝向的偏角（度，右正左负）
     * @param distanceM 到目标的距离（米）。**必须传**：近到 [BEARING_MEANINGLESS_M] 以内时
     *   方位没有意义（两点重合，见该常量的注释），返回 `—` 而不是一个数。
     *   刻意**不给默认值**——漏传就是把这个 bug 又装回去，编译期就该拦住。
     */
    fun directionText(relativeDeg: Double, distanceM: Double): String {
        if (!relativeDeg.isFinite()) return "--"
        if (distanceM.isFinite() && distanceM < BEARING_MEANINGLESS_M) return "—"
        val a = abs(relativeDeg)
        return when {
            a <= 12.0 -> "正前"
            a >= 168.0 -> "正后"
            relativeDeg < 0 -> "左${a.toInt()}°"
            else -> "右${a.toInt()}°"
        }
    }
}
