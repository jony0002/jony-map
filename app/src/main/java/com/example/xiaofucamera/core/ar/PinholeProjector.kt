package com.example.xiaofucamera.core.ar

import kotlin.math.abs

/**
 * 屏幕点：**[相机图像]像素坐标**（不是 View 像素）。
 *
 * 要落到 View 上，还要经 [ViewMapping.toView] 做 FILL_CENTER 裁剪换算。
 * 分开两层的原因：投影只关心相机内参，与 View 尺寸无关；同一份投影结果可以在
 * 不同尺寸的预览控件（相机页全屏 / 小窗）上复用。
 *
 * @property u 水平像素（右正）
 * @property v 垂直像素（**下正**，与 Android 图像坐标一致）
 * @property depthM 沿视轴深度（米）。可用于：按深度排序绘制、近处加粗、深度淡出
 */
data class ScreenPoint(
    val u: Float,
    val v: Float,
    val depthM: Float
)

/**
 * 针孔投影器：地理坐标 → 屏幕像素。
 *
 * ## 用法
 *
 * ```kotlin
 * val projector = PinholeProjector(
 *     pose = CameraPose.fromDeviceOrientation(orientation, lon, lat, cameraAltM),
 *     intrinsics = intrinsics,           // fx/fy/cx/cy
 *     groundAltM = GroundPlane.groundElevationM(cameraAltM)
 * )
 * val ring = GroundPlane.lieOnGround(vertices, cameraAltM)   // 落到地面平面
 * val pixels = projector.projectRing(ring)                    // 视锥内 → 像素环
 * ```
 *
 * 构造一次可复用于该位姿下的全部几何（ECEF 原点、ENU 旋转、姿态基、锥面均已预计算），
 * 每帧只需 `new` 一个对象 + 遍历顶点。全部字段 `val`，**线程安全**。
 *
 * ## 与桌面端的差异（有意为之，见设计文档 §3.1）
 *
 * 桌面端只用 `z <= 1e-9` 剔除背后点。手持水平拍摄时，正侧方地面点的沿轴深度
 * 会趋近 0 但仍是正数，实测会算出 `u ≈ 3.58e8`（天文数字）。本实现改为
 * **6 面视锥裁剪**（近/远 + 左右上下锥面），侧方点被正确剔除。
 *
 * ## 两种基准（`worldOrigin`，v0.4.0）
 *
 * | `worldOrigin` | ENU 基准 | 相机在其中的角色 | 等价于 |
 * |---|---|---|---|
 * | `null` | **相机自身** | 恒在 (0,0,0)，是坐标系的原点 | v0.3.9 逐位行为 |
 * | 非 null | **固定世界原点** | 一个被投影的**对象**，位置 = 原点 ENU 下的 (E,N,U) | 本类新增路径 |
 *
 * 为什么要有第二种：基准跟着相机走时，「世界」每帧都在重建——几何的 ENU 坐标
 * 无法缓存、无法审计，也**无法做定点校核**（同一个标志物在两次观测里根本不在
 * 同一个坐标系里）。固定原点后，几何在地面系里是刚性的，相机是唯一的变量，
 * 位置平滑 / 冻结 / 插值全部作用在相机的轨迹上，而不是"整个世界"。
 *
 * ⚠️ **两种基准给出同一幅画面**（数学上严格等价，差异只在浮点舍入）。
 * 所以这不是"改精度"，而是**把世界系摆正**：验收靠等价性钉子
 * （`PinholeProjectorWorldOriginTest` 断言 1km 内差 < 1mm），不靠"看着更准"。
 *
 * @param pose 相机位姿
 * @param intrinsics 内参（图像分辨率须与预览输出一致）
 * @param groundAltM 无高程顶点的兜底高程（米）。图斑叠加请传地面高程，
 *   不要传相机高程——差 1.5m 在 20m 处就是 190px 偏差
 * @param nearMeters 近平面（米）。0.2m 足以杀掉穿过机位的退化几何，又不会切掉正常近处图斑
 * @param farMeters 远平面（米）。3000m 覆盖外业可视范围，只用于杀掉高程错填的异常点
 * @param worldOrigin 世界原点；`null` = ENU 基准取相机（未设原点的场景必须传 null，
 *   否则会凭空引入一套世界系，与估计器旁路态不一致）
 * @param cameraEnuOverride 相机在世界 ENU 中的位置 `[E,N,U]`（米）；`null` = 由 `pose`
 *   的经纬度现算。世界系渲染链路请传稳定后的平移量——先反算成经纬度再正算回来，
 *   虽然误差在毫米级，但会让"冻结住的位置"和"实际参与投影的位置"变成两次换算，
 *   排查时对不上账
 */
class PinholeProjector(
    val pose: CameraPose,
    val intrinsics: CameraIntrinsics,
    val groundAltM: Double = pose.altM,
    val nearMeters: Double = DEFAULT_NEAR_METERS,
    val farMeters: Double = DEFAULT_FAR_METERS,
    val worldOrigin: ArOrigin? = null,
    cameraEnuOverride: DoubleArray? = null
) {

    /** 世界原点是否生效（`null` 或非法原点都退化为"基准=相机"）。 */
    private val worldOriginActive: Boolean =
        worldOrigin != null && worldOrigin.isValid

    private val originEcef: DoubleArray = if (worldOriginActive) {
        // altM 缺失时取 0，与 [ArPositionEstimator] 的 toEnu 同口径——
        // 两处若取值不同，相机平移量会带一个纯高程的常差（水平不受影响，但 U 会）。
        GeoMath.wgs84ToEcef(
            worldOrigin!!.lonDeg,
            worldOrigin.latDeg,
            worldOrigin.altM.takeIf { it.isFinite() } ?: 0.0
        )
    } else {
        GeoMath.wgs84ToEcef(pose.lonDeg, pose.latDeg, pose.altM)
    }

    private val enuRotation: Array<DoubleArray> = if (worldOriginActive) {
        GeoMath.enuRotation(worldOrigin!!.lonDeg, worldOrigin.latDeg)
    } else {
        GeoMath.enuRotation(pose.lonDeg, pose.latDeg)
    }

    /**
     * 相机在世界 ENU 中的位置（米）。基准=相机时恒为 (0,0,0)——
     * 此时下面的 `worldToCam` 是单位阵，[toCameraSpace] 与 v0.3.9 逐位相同。
     */
    private val camEnu: DoubleArray = when {
        // 显式给定优先：这是"稳定后的相机平移量"，比从 pose 经纬度反算更接近真值
        cameraEnuOverride != null && cameraEnuOverride.size >= 3 &&
            cameraEnuOverride[0].isFinite() && cameraEnuOverride[1].isFinite() ->
            doubleArrayOf(
                cameraEnuOverride[0],
                cameraEnuOverride[1],
                if (cameraEnuOverride[2].isFinite()) cameraEnuOverride[2] else 0.0
            )
        worldOriginActive -> GeoMath.ecefToEnu(
            enuRotation,
            originEcef,
            GeoMath.wgs84ToEcef(pose.lonDeg, pose.latDeg, pose.altM)
        )
        else -> doubleArrayOf(0.0, 0.0, 0.0)
    }

    /**
     * 世界 ENU → 相机 ENU 的旋转 `M = R(cam) · R(origin)ᵀ`。
     *
     * 为什么不能直接当单位阵：相机离原点 1km 时，两处的 ENU 切平面夹角约
     * `1km / 6371km ≈ 1.6e-4 rad`，对 1km 外的顶点就是 **0.16m** 的横向偏差——
     * 正好是"看着差不多、量起来差一截"的那种错。做严格旋转后两种基准**完全等价**。
     */
    private val worldToCam: Array<DoubleArray> = if (worldOriginActive) {
        val camRot = GeoMath.enuRotation(pose.lonDeg, pose.latDeg)
        // R(cam) · R(origin)ᵀ，即 sum_j camRot[i][j] * originRot[k][j]
        Array(3) { i ->
            DoubleArray(3) { k ->
                camRot[i][0] * enuRotation[k][0] +
                    camRot[i][1] * enuRotation[k][1] +
                    camRot[i][2] * enuRotation[k][2]
            }
        }
    } else {
        arrayOf(
            doubleArrayOf(1.0, 0.0, 0.0),
            doubleArrayOf(0.0, 1.0, 0.0),
            doubleArrayOf(0.0, 0.0, 1.0)
        )
    }

    private val basis: Array<DoubleArray> = pose.basis()
    private val right: DoubleArray = basis[0]
    private val up: DoubleArray = basis[1]
    private val forward: DoubleArray = basis[2]

    /** 半宽/焦距：图像半宽在单位深度处对应的横向尺寸，也是左右锥面的斜率。 */
    private val tanHalfWidth: Double = intrinsics.cx / intrinsics.fx

    /** 半高/焦距：上下锥面斜率。 */
    private val tanHalfHeight: Double = intrinsics.cy / intrinsics.fy

    /**
     * 视锥 6 面，每面 (nx, ny, nz, d)，内部判据 `n·p + d >= 0`。
     *
     * 侧锥面过相机原点（d=0），斜率与图像边界严格对应——裁剪交点投影后
     * 必然落在图像边界上，这就是"贴边截断"效果的来源。
     */
    private val planes: Array<DoubleArray> = arrayOf(
        doubleArrayOf(0.0, 0.0, 1.0, -nearMeters),      // 近：z >= near
        doubleArrayOf(0.0, 0.0, -1.0, farMeters),       // 远：z <= far
        doubleArrayOf(1.0, 0.0, tanHalfWidth, 0.0),     // 左：x >= -tanH·z
        doubleArrayOf(-1.0, 0.0, tanHalfWidth, 0.0),    // 右：x <= tanH·z
        doubleArrayOf(0.0, 1.0, tanHalfHeight, 0.0),    // 下：y >= -tanV·z
        doubleArrayOf(0.0, -1.0, tanHalfHeight, 0.0)    // 上：y <= tanV·z
    )

    // ------------------------------------------------------------------
    // 坐标链路
    // ------------------------------------------------------------------

    /**
     * 地理点 → 相机系 (x 右, y 上, z 沿视轴，米)。
     *
     * 三步（基准为固定原点时，中间两步才真正起作用）：
     * 1. 点 → **世界** ENU（原点站心）；
     * 2. 减去相机在世界 ENU 中的位置 → 得到世界系下的相对位移；
     * 3. 世界 ENU → 相机 ENU（`worldToCam`）→ 投到 `basis` 三轴上。
     *
     * 基准=相机时 ①的站心就是相机、②的减数为 0、③的旋转为单位阵，
     * 三步退化成 v0.3.9 的两步，**逐位相同**（乘 1.0 / 加 0.0 在 IEEE754 下精确）。
     *
     * 暴露为 public 是为了让单测能直接断言中间量（例如"正前方 50m 的点 z 应≈50"），
     * 而不是只能对着最终像素猜。
     */
    fun toCameraSpace(point: GeoPoint): DoubleArray {
        val alt = point.altM ?: groundAltM
        val ecef = GeoMath.wgs84ToEcef(point.lonDeg, point.latDeg, alt)
        val enu = GeoMath.ecefToEnu(enuRotation, originEcef, ecef)
        // ② 相机在世界系中的平移量：这部分随定位更新，几何部分不动
        val de = enu[0] - camEnu[0]
        val dn = enu[1] - camEnu[1]
        val du = enu[2] - camEnu[2]
        // ③ 世界 ENU → 相机 ENU（基准=相机时为单位阵）
        val e = worldToCam[0][0] * de + worldToCam[0][1] * dn + worldToCam[0][2] * du
        val n = worldToCam[1][0] * de + worldToCam[1][1] * dn + worldToCam[1][2] * du
        val u = worldToCam[2][0] * de + worldToCam[2][1] * dn + worldToCam[2][2] * du
        return doubleArrayOf(
            e * right[0] + n * right[1] + u * right[2],
            e * up[0] + n * up[1] + u * up[2],
            e * forward[0] + n * forward[1] + u * forward[2]
        )
    }

    /**
     * 相机在当前世界系中的位置（`[E, N, U]`，米，原点站心）。基准=相机时返回 `[0,0,0]`。
     *
     * 给诊断日志与"相机是否真的动了"的判读用：投影结果对位置不透明，
     * 有了这一条就能把"画面没动"分解成"位置没变"还是"姿态没变"。
     */
    fun cameraEnuMeters(): DoubleArray = camEnu.copyOf()

    /** 相机系点 → 屏幕像素（调用方须保证 z >= near，否则除零/爆炸）。 */
    private fun toScreen(camPoint: DoubleArray): ScreenPoint {
        val z = camPoint[2]
        val u = intrinsics.cx + intrinsics.fx * camPoint[0] / z
        val v = intrinsics.cy - intrinsics.fy * camPoint[1] / z
        return ScreenPoint(u.toFloat(), v.toFloat(), z.toFloat())
    }

    // ------------------------------------------------------------------
    // 公开投影 API
    // ------------------------------------------------------------------

    /**
     * 单点投影。
     *
     * @return 视锥内返回像素点；背后 / 侧方 / 超出远近平面返回 **null**
     *   （不是无穷大坐标——调用方无需再判 NaN 或天文数字）
     */
    fun projectPoint(point: GeoPoint): ScreenPoint? {
        val cam = toCameraSpace(point)
        if (!isInsideFrustum(cam)) return null
        return toScreen(cam)
    }

    /**
     * 折线投影（KML LineString / 图斑边界）。
     *
     * 跨视锥进出处会被切成**独立段**（闭合环的"贴边闭合边"语义不适用于开放折线）。
     *
     * @return 每段至少 2 个点；全部在视锥外返回空列表
     */
    fun projectPolyline(points: List<GeoPoint>): List<List<ScreenPoint>> {
        if (points.size < 2) return emptyList()
        var strips: List<List<DoubleArray>> = listOf(points.map { toCameraSpace(it) })
        for (plane in planes) {
            strips = clipStrips(strips, plane)
            if (strips.isEmpty()) return emptyList()
        }
        val out = ArrayList<List<ScreenPoint>>(strips.size)
        for (strip in strips) {
            val cleaned = dedupe(strip)
            if (cleaned.size < 2) continue
            out.add(cleaned.map { toScreen(it) })
        }
        return out
    }

    /**
     * 闭合环投影（图斑）。
     *
     * 用 Sutherland–Hodgman 逐面裁剪：凸裁剪域下闭合环裁完仍是**单个**环，
     * 跨锥进出的缺口由沿锥面的连接边补上——正是"图斑被画面边缘平滑截断"的效果。
     *
     * @return 至少 3 点；环全在视锥外或退化返回空列表
     */
    fun projectRing(ring: List<GeoPoint>): List<ScreenPoint> {
        if (ring.size < MIN_RING_VERTICES) return emptyList()
        var camPoints = ring.map { toCameraSpace(it) }
        for (plane in planes) {
            camPoints = clipClosed(camPoints, plane)
            if (camPoints.size < MIN_RING_VERTICES) return emptyList()
        }
        val cleaned = dedupe(camPoints)
        if (cleaned.size < MIN_RING_VERTICES) return emptyList()
        return cleaned.map { toScreen(it) }
    }

    // ------------------------------------------------------------------
    // 视锥裁剪
    // ------------------------------------------------------------------

    private fun signedDistance(plane: DoubleArray, p: DoubleArray): Double =
        plane[0] * p[0] + plane[1] * p[1] + plane[2] * p[2] + plane[3]

    private fun isInsideFrustum(p: DoubleArray): Boolean {
        for (plane in planes) {
            if (signedDistance(plane, p) < 0.0) return false
        }
        return true
    }

    /** 线段 p→q 与平面交点（p 在内、q 在外，dp−dq>0 保证分母非零）。 */
    private fun planeHit(p: DoubleArray, q: DoubleArray, plane: DoubleArray): DoubleArray {
        val dp = signedDistance(plane, p)
        val dq = signedDistance(plane, q)
        val t = dp / (dp - dq)
        return doubleArrayOf(
            p[0] + t * (q[0] - p[0]),
            p[1] + t * (q[1] - p[1]),
            p[2] + t * (q[2] - p[2])
        )
    }

    /** 闭合环逐面裁剪（Sutherland–Hodgman）。 */
    private fun clipClosed(points: List<DoubleArray>, plane: DoubleArray): List<DoubleArray> {
        if (points.isEmpty()) return emptyList()
        val out = ArrayList<DoubleArray>(points.size + 2)
        for (i in points.indices) {
            val cur = points[i]
            val prev = points[if (i == 0) points.size - 1 else i - 1]
            val curIn = signedDistance(plane, cur) >= 0.0
            val prevIn = signedDistance(plane, prev) >= 0.0
            if (curIn) {
                if (!prevIn) out.add(planeHit(prev, cur, plane))
                out.add(cur)
            } else if (prevIn) {
                out.add(planeHit(prev, cur, plane))
            }
        }
        return out
    }

    /** 开放折线逐面裁剪（S–H 开链变体，出锥收口、可产出多段）。 */
    private fun clipStrips(
        input: List<List<DoubleArray>>,
        plane: DoubleArray
    ): List<List<DoubleArray>> {
        val out = ArrayList<List<DoubleArray>>(input.size)
        for (strip in input) {
            if (strip.isEmpty()) continue
            var current = ArrayList<DoubleArray>(strip.size)
            for (i in strip.indices) {
                val p = strip[i]
                val pIn = signedDistance(plane, p) >= 0.0
                if (pIn) current.add(p)
                if (i + 1 < strip.size) {
                    val q = strip[i + 1]
                    val qIn = signedDistance(plane, q) >= 0.0
                    if (pIn != qIn) {
                        current.add(planeHit(p, q, plane))
                        if (pIn) {
                            if (current.size >= 2) out.add(current)
                            current = ArrayList(strip.size)
                        }
                    }
                }
            }
            if (current.size >= 2) out.add(current)
        }
        return out
    }

    private fun dedupe(points: List<DoubleArray>): List<DoubleArray> {
        if (points.isEmpty()) return emptyList()
        val out = ArrayList<DoubleArray>(points.size)
        out.add(points[0])
        for (i in 1 until points.size) {
            val p = points[i]
            val last = out[out.size - 1]
            if (abs(p[0] - last[0]) > EPS || abs(p[1] - last[1]) > EPS ||
                abs(p[2] - last[2]) > EPS
            ) {
                out.add(p)
            }
        }
        return out
    }

    companion object {
        /** 近平面（米）。 */
        const val DEFAULT_NEAR_METERS: Double = 0.2

        /** 远平面（米）。 */
        const val DEFAULT_FAR_METERS: Double = 3000.0

        /** 环的最小顶点数。 */
        const val MIN_RING_VERTICES: Int = 3

        private const val EPS: Double = 1e-9
    }
}
