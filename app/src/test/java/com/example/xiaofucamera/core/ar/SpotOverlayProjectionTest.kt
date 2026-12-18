package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * 图斑叠加的单帧投影：把「地理环 + 位姿 + 内参」压成图像像素。
 *
 * 这里锚定的是**整条链**（地面平面假设 → 6 面视锥 → 针孔），
 * 而不是某一个中间函数——桌面端移植时最容易错的就是链路口径（俯角符号、fy 口径、
 * 旋转方向），单点断言抓不到。
 *
 * 所有期望值手算写死在断言里，不复制实现表达式。
 */
class SpotOverlayProjectionTest {

    private companion object {
        const val LON = 116.0
        const val LAT = 30.0

        /** 典型手机主摄（与 CameraProfileTest 同一组物理量），竖屏安装角 90°。 */
        val PROFILE = CameraProfile(
            focalLengthMm = 4.0,
            sensorWidthMm = 5.6,
            sensorHeightMm = 4.2,
            sensorOrientationDegrees = 90
        )

        /** 竖直帧内参：750×1000，fx = fy = 714.2857，主点 (375, 500)。 */
        val INTRINSICS: CameraIntrinsics = PROFILE.intrinsicsForPreview()!!

        const val CX = 375.0
        const val CY = 500.0
        const val FX = 714.2857

        /** 地面在相机下方 1.5m 时，d 米处的竖直像素偏移量。 */
        fun groundDropPx(distanceM: Double): Double = FX * GroundPlane.DEFAULT_HANDHELD_HEIGHT_M / distanceM
    }

    // ------------------------------------------------------------------
    // 构造工具
    // ------------------------------------------------------------------

    /** 以 (centerLon, centerLat) 为中心、边长为 2*half 米的正方形环（顶点不带高程）。 */
    private fun squareRing(centerLon: Double, centerLat: Double, half: Double): List<GeoPoint> {
        val corners = listOf(
            GeoMath.offsetMeters(centerLon, centerLat, -half, -half),
            GeoMath.offsetMeters(centerLon, centerLat, half, -half),
            GeoMath.offsetMeters(centerLon, centerLat, half, half),
            GeoMath.offsetMeters(centerLon, centerLat, -half, half)
        )
        return corners.map { GeoPoint(lonDeg = it[0], latDeg = it[1], altM = null) }
    }

    /** 以相机为原点，按「方位角 + 水平距离」取中心点后的方块环。 */
    private fun squareAtBearing(bearingDeg: Double, distanceM: Double, half: Double): List<GeoPoint> {
        val rad = Math.toRadians(bearingDeg)
        val center = GeoMath.offsetMeters(
            LON, LAT,
            eastM = distanceM * sin(rad),
            northM = distanceM * cos(rad)
        )
        return squareRing(center[0], center[1], half)
    }

    private fun centroid(points: List<ScreenPoint>): Pair<Double, Double> {
        var su = 0.0
        var sv = 0.0
        for (p in points) {
            su += p.u
            sv += p.v
        }
        return Pair(su / points.size, sv / points.size)
    }

    // ------------------------------------------------------------------
    // 正前方：水平拍摄，环心 50m 正北
    // ------------------------------------------------------------------

    @Test
    fun frontRing_landsOnCenterColumn_slightlyBelowHorizon() {
        val ring = squareAtBearing(0.0, 50.0, half = 5.0)
        val pose = CameraPose.of(LON, LAT, altM = 100.0, yawDeg = 0.0, pitchDownDeg = 0.0)

        val frame = SpotOverlayProjection.project(ring, pose, INTRINSICS)
        assertTrue("正前方 50m 的环必须可见", frame.isVisible)

        val (u, v) = centroid(frame.ring)
        // 偏航与目标方位一致 → 水平居中（±2px 容差来自透视对方块重心的影响）
        assertEquals(CX, u, 2.0)
        // 地面在相机下方 1.5m，50m 处俯角 atan(1.5/50)=1.719° →
        // 偏移 = fx * 1.5/50 = 21.43px（图像 v 朝下 → 在中心下方）
        assertEquals(CY + groundDropPx(50.0), v, 2.0)
    }

    @Test
    fun worldEastward_mapsToImageRight() {
        // 竖直帧的铁律：世界的"东"必须落在图像 +u（屏幕右）。
        // 若内参用了传感器读出方向（横置帧）而 ViewMapping 又转 90°，东会落到 +v，
        // 20×20m 的方块会画成一条竖线——2026-11-28 模拟器实测就是这个现象。
        val north = GeoMath.offsetMeters(LON, LAT, 0.0, 50.0)
        val east = GeoMath.offsetMeters(north[0], north[1], 8.0, 0.0)
        val west = GeoMath.offsetMeters(north[0], north[1], -8.0, 0.0)
        val ring = listOf(
            GeoPoint(north[0], north[1]),
            GeoPoint(east[0], east[1]),
            GeoPoint(west[0], west[1])
        )
        val pose = CameraPose.of(LON, LAT, 100.0, 0.0, 0.0)
        val frame = SpotOverlayProjection.project(ring, pose, INTRINSICS)

        assertEquals(3, frame.ring.size)
        val (centerU, centerV) = frame.ring[0].let { Pair(it.u.toDouble(), it.v.toDouble()) }
        val eastU = frame.ring[1].u.toDouble()
        val westU = frame.ring[2].u.toDouble()
        assertTrue("东侧顶点应落在图像右侧：east=$eastU west=$westU", eastU > centerU && centerU > westU)
        // 三者都在同一水平线上（正前方、无横滚）
        assertEquals(centerV, frame.ring[1].v.toDouble(), 0.5)
        assertEquals(centerV, frame.ring[2].v.toDouble(), 0.5)
    }

    @Test
    fun groundOffsetScalesInverselyWithDistance() {
        // 不同距离下 v 偏移 ∝ 1/d：25m → 2 倍偏移，100m → 1/2
        val near = SpotOverlayProjection.project(
            squareAtBearing(0.0, 25.0, 2.0),
            CameraPose.of(LON, LAT, 100.0, 0.0, 0.0),
            INTRINSICS
        )
        val far = SpotOverlayProjection.project(
            squareAtBearing(0.0, 100.0, 8.0),
            CameraPose.of(LON, LAT, 100.0, 0.0, 0.0),
            INTRINSICS
        )
        val nearOffset = centroid(near.ring).second - CY
        val farOffset = centroid(far.ring).second - CY
        assertEquals(groundDropPx(25.0), nearOffset, 3.0)
        assertEquals(groundDropPx(100.0), farOffset, 1.0)
    }

    // ------------------------------------------------------------------
    // 偏轴组合（纪律要求：yaw≠0 ∧ pitch≠0 ∧ 点偏离中轴）
    // ------------------------------------------------------------------

    @Test
    fun offAxis_yawMatchesBearing_staysHorizontallyCentered() {
        val ring = squareAtBearing(30.0, 50.0, half = 5.0)
        // 俯角 20°（低头看地），偏航 30°（正对目标方位）
        val pose = CameraPose.of(LON, LAT, altM = 100.0, yawDeg = 30.0, pitchDownDeg = 20.0)

        val frame = SpotOverlayProjection.project(ring, pose, INTRINSICS)
        assertTrue(frame.isVisible)

        val (u, v) = centroid(frame.ring)
        assertEquals("偏航与目标方位一致时仍应水平居中", CX, u, 3.0)
        // 视轴压低 20°，目标只低 1.72° → 落在画面上半部，远离中心
        // 手算：v = 500 − fx·tan(20°−1.719°) = 500 − 714.2857·0.3304 ≈ 264
        assertEquals(CY - FX * tan(Math.toRadians(20.0) - Math.toRadians(1.719)), v, 6.0)
    }

    @Test
    fun offAxis_bearingOffsetMapsToExpectedPixelShift() {
        // 目标方位偏离视轴 10°：水平偏移 = fx·tan(10°) ≈ 125.9px，落在右侧
        val ring = squareAtBearing(10.0, 50.0, half = 5.0)
        val pose = CameraPose.of(LON, LAT, 100.0, yawDeg = 0.0, pitchDownDeg = 10.0)

        val frame = SpotOverlayProjection.project(ring, pose, INTRINSICS)
        val (u, _) = centroid(frame.ring)
        // 方块中心在 10° 处，边缘 ±5.7° 让重心略偏内，容差放宽到 8px
        assertEquals(CX + FX * tan(Math.toRadians(10.0)), u, 8.0)
    }

    @Test
    fun offAxis_rollRotatesImage() {
        val ring = squareAtBearing(0.0, 50.0, half = 5.0)
        val flat = SpotOverlayProjection.project(
            ring, CameraPose.of(LON, LAT, 100.0, 0.0, 0.0, rollDeg = 0.0), INTRINSICS
        )
        val rolled = SpotOverlayProjection.project(
            ring, CameraPose.of(LON, LAT, 100.0, 0.0, 0.0, rollDeg = 90.0), INTRINSICS
        )
        val (uFlat, vFlat) = centroid(flat.ring)
        val (uRolled, vRolled) = centroid(rolled.ring)
        // 绕视轴转 90°：原本"在下方"的中心转到"左侧"（图像坐标 y 朝下的右手系）
        assertEquals(CX - (vFlat - CY), uRolled, 3.0)
        assertEquals(CY, vRolled, 3.0)
        assertEquals(CX, uFlat, 2.0)
    }

    // ------------------------------------------------------------------
    // 口径不变量（这三条是移植正确性的核心）
    // ------------------------------------------------------------------

    @Test
    fun relativeHeight_isIndependentOfAltitudeDatum() {
        // GPS 海拔基准（椭球高 / 正高）可能差几十米。只要相机与图斑同基准相减，
        // 结果必须逐像素一致——否则「平坦地形假设」就不成立。
        val ring = squareAtBearing(0.0, 50.0, half = 5.0)
        val low = SpotOverlayProjection.project(ring, CameraPose.of(LON, LAT, 100.0, 0.0, 0.0), INTRINSICS)
        val high = SpotOverlayProjection.project(ring, CameraPose.of(LON, LAT, 1000.0, 0.0, 0.0), INTRINSICS)

        assertEquals(low.ring.size, high.ring.size)
        for (i in low.ring.indices) {
            assertEquals(low.ring[i].u.toDouble(), high.ring[i].u.toDouble(), 0.01)
            assertEquals(low.ring[i].v.toDouble(), high.ring[i].v.toDouble(), 0.01)
        }
        // 同时验证绝对高程确实换了（否则上面的相等是"两边都没算"的假绿）
        assertEquals(98.5, low.groundAltM, 1e-9)
        assertEquals(998.5, high.groundAltM, 1e-9)
    }

    @Test
    fun vertexAltitudeIsIgnored_ringAlwaysLiesOnGroundPlane() {
        val base = squareAtBearing(0.0, 50.0, half = 5.0)
        val withAltitude = base.map { it.copy(altM = 500.0) }
        val pose = CameraPose.of(LON, LAT, 100.0, 0.0, 0.0)

        val a = SpotOverlayProjection.project(base, pose, INTRINSICS)
        val b = SpotOverlayProjection.project(withAltitude, pose, INTRINSICS)
        assertEquals(a.ring.size, b.ring.size)
        for (i in a.ring.indices) {
            assertEquals(a.ring[i].u.toDouble(), b.ring[i].u.toDouble(), 1e-4)
            assertEquals(a.ring[i].v.toDouble(), b.ring[i].v.toDouble(), 1e-4)
        }
    }

    @Test
    fun zoomWidensPixelOffsetProportionally() {
        // 偏 5°、半径 2m（≈2.3°）：2 倍变焦后水平半视场约 14.7°，整环仍在视锥内不触发裁剪
        val ring = squareAtBearing(5.0, 50.0, half = 2.0)
        val pose = CameraPose.of(LON, LAT, 100.0, 0.0, 0.0)
        val wide = SpotOverlayProjection.project(ring, pose, INTRINSICS)
        val zoomed = SpotOverlayProjection.project(
            ring, pose, PROFILE.intrinsicsForPreview(zoomRatio = 2.0)!!
        )
        val wideOffset = centroid(wide.ring).first - CX
        val zoomedOffset = centroid(zoomed.ring).first - CX
        assertEquals(wideOffset * 2.0, zoomedOffset, 1.0)
    }

    // ------------------------------------------------------------------
    // 可见性与附件信息
    // ------------------------------------------------------------------

    @Test
    fun ringBehindCamera_isNotVisible() {
        val ring = squareAtBearing(0.0, 50.0, half = 5.0)
        // 相机朝南 → 北侧 50m 在图斑背后
        val pose = CameraPose.of(LON, LAT, 100.0, yawDeg = 180.0, pitchDownDeg = 0.0)
        val frame = SpotOverlayProjection.project(ring, pose, INTRINSICS)
        assertFalse(frame.isVisible)
        assertTrue(frame.ring.isEmpty())
        // 但距离/方位仍要给出（HUD 指路用）：最近点是南侧两个角（东 ±5m / 北 45m）
        assertEquals(45.28, frame.nearestDistanceM!!, 0.3)
        val bearing = frame.nearestBearingDeg!!
        val deviationFromNorth = minOf(bearing, 360.0 - bearing)
        assertTrue("最近角点应接近正北，实际 $bearing°", deviationFromNorth <= 7.0)
    }

    @Test
    fun nearTarget_staysInsideFrustumBounds() {
        // 脚边 2m 的环：低头 30° 让它进画面。视锥裁剪必须保证输出落在图像矩形内
        // （桌面端此处会吐出 u=6e8——只判 z<=0 的经典 bug）
        val ring = squareAtBearing(0.0, 2.0, half = 1.0)
        val pose = CameraPose.of(LON, LAT, 100.0, 0.0, pitchDownDeg = 30.0)
        val frame = SpotOverlayProjection.project(ring, pose, INTRINSICS)
        assertTrue("低头 30° 时脚边 2m 的环应可见", frame.isVisible)
        for (p in frame.ring) {
            assertTrue("u 越界：${p.u}", p.u in 0f..INTRINSICS.imageWidth.toFloat())
            assertTrue("v 越界：${p.v}", p.v in 0f..INTRINSICS.imageHeight.toFloat())
        }
    }

    @Test
    fun nearestDistanceAndBearing_areReported() {
        // 用三角形避免正方形对称带来的"最近顶点并列"：B 点唯一最近，方位恰为 90°
        val a = GeoMath.offsetMeters(LON, LAT, eastM = 50.0, northM = 0.0)
        val b = GeoMath.offsetMeters(LON, LAT, eastM = 45.0, northM = 0.0)
        val c = GeoMath.offsetMeters(LON, LAT, eastM = 50.0, northM = 8.0)
        val ring = listOf(
            GeoPoint(a[0], a[1]),
            GeoPoint(b[0], b[1]),
            GeoPoint(c[0], c[1])
        )
        val pose = CameraPose.of(LON, LAT, 100.0, 0.0, 0.0)
        val frame = SpotOverlayProjection.project(ring, pose, INTRINSICS)

        assertEquals(45.0, frame.nearestDistanceM!!, 0.1)
        assertEquals(90.0, frame.nearestBearingDeg!!, 0.5)
    }

    @Test
    fun handheldHeightIsClampedAndReported() {
        val ring = squareAtBearing(0.0, 50.0, half = 5.0)
        val pose = CameraPose.of(LON, LAT, 100.0, 0.0, 0.0)
        // AR 链的收敛范围是「机高 ±5m 地形修正」（r47：现场微调要能拧到 ±5m，
        // 用物理机高 0.3~3.0 会把它夹平，表现为"按了没反应"）。
        val frame = SpotOverlayProjection.project(ring, pose, INTRINSICS, handheldHeightM = 9.0)
        assertEquals(GroundPlane.AR_GROUND_HEIGHT_RANGE_M.endInclusive, frame.handheldHeightM, 1e-9)
        assertEquals(
            100.0 - GroundPlane.AR_GROUND_HEIGHT_RANGE_M.endInclusive,
            frame.groundAltM,
            1e-9
        )
        // 负值是坡地场景的正常取值（地块比站位高），不是脏数据，不能被夹成 0.3
        val uphill = SpotOverlayProjection.project(ring, pose, INTRINSICS, handheldHeightM = -2.0)
        assertEquals(-2.0, uphill.handheldHeightM, 1e-9)
        assertEquals(102.0, uphill.groundAltM, 1e-9)
    }

    @Test
    fun degenerateRing_returnsEmptyFrame() {
        val pose = CameraPose.of(LON, LAT, 100.0, 0.0, 0.0)
        val frame = SpotOverlayProjection.project(
            listOf(GeoPoint(LON, LAT), GeoPoint(LON + 0.001, LAT)),
            pose,
            INTRINSICS
        )
        assertFalse(frame.isVisible)
        assertNull(frame.nearestDistanceM)
    }

    // ------------------------------------------------------------------
    // 形态：闭合环 vs 开放折线（2026-12-04 空心走廊修正）
    // ------------------------------------------------------------------

    /**
     * 线要素：两个顶点就要能画，且**不能收口**。
     *
     * `ring` 别名在开放形态下必须为空——它只服务"闭合环"的旧调用；
     * 新代码走 `paths`（线可能被裁成多段，用 ring 会丢段）。
     */
    @Test
    fun openPolyline_twoVertices_projectToSinglePathWithoutClosing() {
        val west = GeoMath.offsetMeters(LON, LAT, -8.0, 50.0)
        val east = GeoMath.offsetMeters(LON, LAT, 8.0, 50.0)
        val line = listOf(GeoPoint(west[0], west[1]), GeoPoint(east[0], east[1]))
        val pose = CameraPose.of(LON, LAT, 100.0, 0.0, 0.0)

        val frame = SpotOverlayProjection.project(line, pose, INTRINSICS, closed = false)

        assertTrue("两个顶点的折线必须可画（闭合环口径会判死）", frame.isVisible)
        assertFalse(frame.closed)
        assertEquals(1, frame.paths.size)
        assertEquals(2, frame.paths[0].size)
        assertTrue("开放形态下 ring 别名必须为空", frame.ring.isEmpty())
    }

    /**
     * 折线跨远平面进出 → 被切成多段，而不是"补一条连接边"把两段连起来。
     *
     * 这正是闭合环裁剪（Sutherland–Hodgman）与开放折线裁剪的区别：
     * 前者会给缺口补锥面连接边，用在线上就是一条横穿画面的假边。
     */
    @Test
    fun openPolyline_leavingAndReenteringFrustum_isSplitIntoSeparateStrips() {
        val near = GeoMath.offsetMeters(LON, LAT, 0.0, 50.0)
        val far = GeoMath.offsetMeters(LON, LAT, 0.0, 6000.0) // 远平面 3000m 之外
        val back = GeoMath.offsetMeters(LON, LAT, 0.0, 60.0)
        val line = listOf(
            GeoPoint(near[0], near[1]),
            GeoPoint(far[0], far[1]),
            GeoPoint(back[0], back[1])
        )
        val pose = CameraPose.of(LON, LAT, 100.0, 0.0, 0.0)

        val frame = SpotOverlayProjection.project(line, pose, INTRINSICS, closed = false)

        assertEquals("出锥再进锥必须切成两段", 2, frame.paths.size)
        frame.paths.forEach { assertEquals(2, it.size) }
    }

    /** 闭合形态（面/点）保持单条路径，且 `ring` 别名照旧可用。 */
    @Test
    fun closedRing_stillYieldsSinglePathAndRingAlias() {
        val ring = squareAtBearing(0.0, 50.0, half = 5.0)
        val pose = CameraPose.of(LON, LAT, 100.0, 0.0, 0.0)

        val frame = SpotOverlayProjection.project(ring, pose, INTRINSICS)

        assertTrue(frame.closed)
        assertEquals(1, frame.paths.size)
        assertEquals(frame.paths[0], frame.ring)
    }
    // ------------------------------------------------------------------
    // 锥切边界（2026-12-04 补：跨 ±180° / 全出锥 / 贴边单段 / 远平面进出）
    // ------------------------------------------------------------------

    /**
     * 线要素跨 ±180° 经线：投影走 WGS84→ECEF→ENU，**不该出现"绕地球一圈"**。
     *
     * 若哪天有人把链路改成 Δlon 直减（`-179.99991 - 179.99991 = -359.99982`），
     * 这里要么整条线不可见、要么 u 跳到几万像素——两种都当场失败。
     */
    @Test
    fun openPolyline_acrossAntimeridian_staysShortAndInsideImage() {
        // 相机在日界线上（lon 180 / lat 0，赤道），线在正北 50m 处东西各 10m 横跨日界线。
        // 纬度必须真的挪到 50m 北：同纬度就是正侧方（±90°），会被左右锥面整条剔掉。
        val lat50 = 50.0 / 111319.49079327358
        val west = GeoPoint(lonDeg = 179.99991, latDeg = lat50, altM = null)
        val east = GeoPoint(lonDeg = -179.99991, latDeg = lat50, altM = null)
        val pose = CameraPose.of(180.0, 0.0, altM = 100.0, yawDeg = 0.0, pitchDownDeg = 0.0)

        val frame = SpotOverlayProjection.project(
            listOf(west, east), pose, INTRINSICS, closed = false
        )

        assertTrue("跨日界线的线必须可见", frame.isVisible)
        assertEquals(1, frame.paths.size)
        val seg = frame.paths[0]
        assertEquals(2, seg.size)
        for (p in seg) {
            assertTrue("u 越界（疑似经度直减导致的绕圈）：${p.u}", p.u in 0f..INTRINSICS.imageWidth.toFloat())
            assertTrue("v 越界：${p.v}", p.v in 0f..INTRINSICS.imageHeight.toFloat())
            assertEquals("两端都应约 50m 深", 50.0f, p.depthM, 1.0f)
        }
        // 东西各 10m、50m 深 → 水平张角 ±11.3° → 两个端点在图像上相距 ≈ 2·fx·tan(11.3°) ≈ 286px
        val span = kotlin.math.abs(seg[0].u - seg[1].u)
        assertEquals("跨日界线后两点水平间距应≈286px（不是整幅宽度）", 286.0, span.toDouble(), 20.0)
        // HUD 距离同样不能绕圈：最近点 ≈ sqrt(50²+10²)
        assertEquals(50.99, frame.nearestDistanceM!!, 0.6)
    }

    /** 整条线都在视锥外（正侧方）：必须返回空，不能吐出天文数字的 u。 */
    @Test
    fun openPolyline_entirelyOutsideFrustum_yieldsNoPaths() {
        val a = GeoMath.offsetMeters(LON, LAT, eastM = -300.0, northM = 0.0)
        val b = GeoMath.offsetMeters(LON, LAT, eastM = -300.0, northM = 20.0)
        val pose = CameraPose.of(LON, LAT, altM = 100.0, yawDeg = 0.0, pitchDownDeg = 0.0)

        val frame = SpotOverlayProjection.project(
            listOf(GeoPoint(a[0], a[1]), GeoPoint(b[0], b[1])), pose, INTRINSICS, closed = false
        )

        assertFalse(frame.isVisible)
        assertTrue(frame.paths.isEmpty())
        // 距离/方位仍要给出（HUD 指路），且是真实量级
        assertEquals(300.0, frame.nearestDistanceM!!, 1.0)
    }

    /**
     * 两个端点都在左右锥面外、中间横穿画面 → 裁成**一段**，两端贴在图像左右边缘。
     * 这是"贴边截断"的开放折线版本（闭合环靠 S–H 补边，折线不能补）。
     */
    @Test
    fun openPolyline_crossingBothSidePlanes_yieldsSingleStripAtImageEdges() {
        val west = GeoMath.offsetMeters(LON, LAT, eastM = -300.0, northM = 50.0)
        val east = GeoMath.offsetMeters(LON, LAT, eastM = 300.0, northM = 50.0)
        val pose = CameraPose.of(LON, LAT, altM = 100.0, yawDeg = 0.0, pitchDownDeg = 0.0)

        val frame = SpotOverlayProjection.project(
            listOf(GeoPoint(west[0], west[1]), GeoPoint(east[0], east[1])),
            pose, INTRINSICS, closed = false
        )

        assertEquals("横穿画面只该有一段", 1, frame.paths.size)
        val seg = frame.paths[0]
        assertEquals(2, seg.size)
        val us = seg.map { it.u }.sorted()
        assertEquals("左端应贴左边", 0.0, us[0].toDouble(), 1.0)
        assertEquals("右端应贴右边", INTRINSICS.imageWidth.toDouble(), us[1].toDouble(), 1.0)
        for (p in seg) {
            assertTrue("v 越界：${p.v}", p.v in 0f..INTRINSICS.imageHeight.toFloat())
        }
    }

    /**
     * 远平面进出的**单段/两段边界**：中间顶点在远平面内侧 → 一段；外侧 → 两段。
     *
     * 边界两边各差 20m（2990 vs 3010，远平面 3000m），断的不是"近似"而是判据本身。
     */
    @Test
    fun openPolyline_farPlaneCrossing_splitsOnlyWhenMiddleVertexIsOutside() {
        val near = GeoMath.offsetMeters(LON, LAT, 0.0, 50.0)
        val back = GeoMath.offsetMeters(LON, LAT, 0.0, 60.0)
        val inside = GeoMath.offsetMeters(LON, LAT, 0.0, 2990.0)
        val outside = GeoMath.offsetMeters(LON, LAT, 0.0, 3010.0)
        val pose = CameraPose.of(LON, LAT, altM = 100.0, yawDeg = 0.0, pitchDownDeg = 0.0)

        val single = SpotOverlayProjection.project(
            listOf(GeoPoint(near[0], near[1]), GeoPoint(inside[0], inside[1]), GeoPoint(back[0], back[1])),
            pose, INTRINSICS, closed = false
        )
        assertEquals("中间顶点在远平面内 → 单段", 1, single.paths.size)
        assertEquals(3, single.paths[0].size)

        val split = SpotOverlayProjection.project(
            listOf(GeoPoint(near[0], near[1]), GeoPoint(outside[0], outside[1]), GeoPoint(back[0], back[1])),
            pose, INTRINSICS, closed = false
        )
        assertEquals("中间顶点出远平面 → 两段", 2, split.paths.size)
        split.paths.forEach { assertEquals(2, it.size) }
    }
}
