package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 针孔投影单测：跨语言黄金值 + 独立判据。
 *
 * ## 黄金值来源
 *
 * `D:\work\tem\ar_golden2.py`——把桌面端 `photo_ar_projector.py` 的投影链路
 * （WGS84→ECEF→ENU→相机基→针孔）逐字复刻为纯 Python（去掉 pyproj，改标准椭球公式），
 * 在同一组内参/位姿下算出参考像素。
 *
 * 场景：图像 1920×1440（传感器横向读出）、focal 4.0mm / 传感器宽 5.6mm →
 * `fx = fy = 1371.428571429`、主点 (960, 720)；机位 (114°E, 30°N)、机高 1.5m、
 * 地面平面高程 0、水平朝北（pitch=0, yaw=0）。
 *
 * ## 变异验证要点
 *
 * - [CameraPose.basis] 里 `pitchRad = toRadians(-pitchDeg)` 的负号去掉 →
 *   `golden_*` 全部 FAILED（视轴朝天，地面点跑到画面上方或背后）；
 * - [CameraIntrinsics.fromPhysical] 的 `fy = fx` 改成 `fy = fx * 0.75` →
 *   `golden_north50_ground` 的 v 偏差约 25px → FAILED；
 * - [PinholeProjector] 的 [PinholeProjector.isInsideFrustum] 只保留 `z >= near`、
 *   去掉侧锥面 → `eastPoint_isRejectedNotExploded` FAILED（返回 6e8 而不是 null）。
 */
class PinholeProjectorTest {

    // ---- 场景常量（与 ar_golden2.py 严格一致）----

    private val imageW = 1920
    private val imageH = 1440

    private val intrinsics: CameraIntrinsics =
        CameraIntrinsics.fromPhysical(
            focalMm = 4.0,
            sensorWidthMm = 5.6,
            imageWidth = imageW,
            imageHeight = imageH
        )!!

    private val camLon = 114.0
    private val camLat = 30.0
    private val camAlt = 1.5
    private val groundAlt = 0.0

    /** 水平朝北（pitch=0 俯角、yaw=0）。 */
    private val poseLevelNorth = CameraPose.of(
        lonDeg = camLon, latDeg = camLat, altM = camAlt,
        yawDeg = 0.0, pitchDownDeg = 0.0
    )

    private fun projector(pose: CameraPose = poseLevelNorth): PinholeProjector =
        PinholeProjector(pose = pose, intrinsics = intrinsics, groundAltM = groundAlt)

    /** 以相机为原点、向东/北偏移若干米的地面点。 */
    private fun groundPoint(eastM: Double, northM: Double, altM: Double = groundAlt): GeoPoint {
        val p = GeoMath.offsetMeters(camLon, camLat, eastM, northM)
        return GeoPoint(p[0], p[1], altM)
    }

    // ==================================================================
    // 内参
    // ==================================================================

    @Test
    fun intrinsics_physicalFocalMatchesGolden() {
        assertEquals(1371.4285714285713, intrinsics.fx, 1e-9)
        assertEquals("方像素下 fy 必须等于 fx", intrinsics.fx, intrinsics.fy, 1e-12)
        assertEquals(960.0, intrinsics.cx, 1e-9)
        assertEquals(720.0, intrinsics.cy, 1e-9)
    }

    @Test
    fun intrinsics_fovMatchesPhysicalExpectation() {
        // 水平半宽/焦距 → FOV；与 ar_golden2.py 打印的 HFOV=69.9840 / VFOV=55.3989 对齐
        assertEquals(69.9840, intrinsics.horizontalFovDeg, 1e-3)
        assertEquals(55.3989, intrinsics.verticalFovDeg, 1e-3)
    }

    @Test
    fun intrinsics_orientedSwapsSensorWidthOnQuarterTurn() {
        // 传感器 5.6×4.2（4:3），图像 1440×1920（竖屏 = 旋转 90°）
        val rotated = CameraIntrinsics.fromPhysicalOriented(
            focalMm = 4.0,
            sensorWidthMm = 5.6,
            sensorHeightMm = 4.2,
            imageWidth = 1440,
            imageHeight = 1920,
            sensorRotationDegrees = 90
        )!!
        // 旋转 90° → 图像宽方向对应传感器高 4.2mm
        assertEquals(4.0 / 4.2 * 1440, rotated.fx, 1e-9)
    }

    // ==================================================================
    // 黄金值（跨语言对齐）
    // ==================================================================

    @Test
    fun golden_north50_ground() {
        val p = projector().projectPoint(groundPoint(0.0, 50.0))
        assertNotNull(p)
        assertEquals(960.000000, p!!.u.toDouble(), GOLDEN_TOLERANCE_PX)
        assertEquals(761.148254, p.v.toDouble(), GOLDEN_TOLERANCE_PX)
        assertEquals("沿视轴深度应≈50m", 50.0, p.depthM.toDouble(), 0.02)
    }

    @Test
    fun golden_north20_ground() {
        val p = projector().projectPoint(groundPoint(0.0, 20.0))!!
        assertEquals(960.000000, p.u.toDouble(), GOLDEN_TOLERANCE_PX)
        assertEquals(822.859301, p.v.toDouble(), GOLDEN_TOLERANCE_PX)
    }

    @Test
    fun golden_north100_ground() {
        val p = projector().projectPoint(groundPoint(0.0, 100.0))!!
        assertEquals(960.000000, p.u.toDouble(), GOLDEN_TOLERANCE_PX)
        assertEquals(740.582223, p.v.toDouble(), GOLDEN_TOLERANCE_PX)
    }

    @Test
    fun golden_north5_ground() {
        val p = projector().projectPoint(groundPoint(0.0, 5.0))!!
        assertEquals(960.000000, p.u.toDouble(), GOLDEN_TOLERANCE_PX)
        assertEquals(1131.429109, p.v.toDouble(), GOLDEN_TOLERANCE_PX)
    }

    @Test
    fun golden_north50_height10() {
        val p = projector().projectPoint(groundPoint(0.0, 50.0, altM = 10.0))!!
        assertEquals(960.000000, p.u.toDouble(), GOLDEN_TOLERANCE_PX)
        assertEquals(486.862916, p.v.toDouble(), GOLDEN_TOLERANCE_PX)
    }

    @Test
    fun golden_north50_sameHeightAsCamera() {
        val p = projector().projectPoint(groundPoint(0.0, 50.0, altM = camAlt))!!
        assertEquals(960.000000, p.u.toDouble(), GOLDEN_TOLERANCE_PX)
        assertEquals(720.005398, p.v.toDouble(), GOLDEN_TOLERANCE_PX)
    }

    @Test
    fun golden_east50_whenFacingEast() {
        val poseEast = CameraPose.of(
            lonDeg = camLon, latDeg = camLat, altM = camAlt,
            yawDeg = 90.0, pitchDownDeg = 0.0
        )
        val p = projector(poseEast).projectPoint(groundPoint(50.0, 0.0))!!
        assertEquals(959.996899, p.u.toDouble(), GOLDEN_TOLERANCE_PX)
        assertEquals(761.148228, p.v.toDouble(), GOLDEN_TOLERANCE_PX)
    }

    @Test
    fun golden_nadir_directlyBelow() {
        val poseNadir = CameraPose.of(
            lonDeg = camLon, latDeg = camLat, altM = 100.0,
            yawDeg = 0.0, pitchDownDeg = 90.0
        )
        val projector = PinholeProjector(poseNadir, intrinsics, groundAltM = 0.0)
        val p = projector.projectPoint(groundPoint(0.0, 0.0))!!
        assertEquals(960.0, p.u.toDouble(), GOLDEN_TOLERANCE_PX)
        assertEquals(720.0, p.v.toDouble(), GOLDEN_TOLERANCE_PX)
    }

    @Test
    fun golden_nadir_north50() {
        val poseNadir = CameraPose.of(
            lonDeg = camLon, latDeg = camLat, altM = 100.0,
            yawDeg = 0.0, pitchDownDeg = 90.0
        )
        val projector = PinholeProjector(poseNadir, intrinsics, groundAltM = 0.0)
        val p = projector.projectPoint(groundPoint(0.0, 50.0))!!
        assertEquals(960.0, p.u.toDouble(), GOLDEN_TOLERANCE_PX)
        assertEquals(34.287040, p.v.toDouble(), GOLDEN_TOLERANCE_PX)
    }

    @Test
    fun golden_nadir_east50() {
        val poseNadir = CameraPose.of(
            lonDeg = camLon, latDeg = camLat, altM = 100.0,
            yawDeg = 0.0, pitchDownDeg = 90.0
        )
        val projector = PinholeProjector(poseNadir, intrinsics, groundAltM = 0.0)
        val p = projector.projectPoint(groundPoint(50.0, 0.0))!!
        assertEquals(1645.712943, p.u.toDouble(), GOLDEN_TOLERANCE_PX)
        assertEquals(719.998450, p.v.toDouble(), GOLDEN_TOLERANCE_PX)
    }

    @Test
    fun golden_pitch30_north2p6() {
        val poseTilt = CameraPose.of(
            lonDeg = camLon, latDeg = camLat, altM = camAlt,
            yawDeg = 0.0, pitchDownDeg = 30.0
        )
        val p = projector(poseTilt).projectPoint(groundPoint(0.0, 2.6))!!
        assertEquals(960.0, p.u.toDouble(), GOLDEN_TOLERANCE_PX)
        assertEquals(719.560730, p.v.toDouble(), GOLDEN_TOLERANCE_PX)
    }

    // ---- 偏轴场景：yaw≠0 且 pitch≠0 且点偏离中轴 ----
    //
    // 这组是变异验证补出来的：原黄金值全在 yaw=0 或 yaw=90 + pitch=0 的中轴线上，
    // 而 `right` 基向量取错（取行而非取列）在这些姿态下恰好与正确值重合，
    // 10 项黄金值全绿、只有正交性测试报红。加入偏轴用例后才真正锚住 right 向量。

    @Test
    fun golden_offAxis_yaw45_pitch20() {
        val pose = CameraPose.of(
            lonDeg = camLon, latDeg = camLat, altM = camAlt,
            yawDeg = 45.0, pitchDownDeg = 20.0
        )
        val p = projector(pose).projectPoint(groundPoint(eastM = 40.0, northM = 20.0))!!
        assertEquals(1440.296497, p.u.toDouble(), GOLDEN_TOLERANCE_PX)
        assertEquals(275.059436, p.v.toDouble(), GOLDEN_TOLERANCE_PX)
    }

    @Test
    fun golden_offAxis_forwardDirection60m_landsAtCenter() {
        // 点方位 45°、距离 60m，与 yaw=45 的视轴同向 → 必然落在画面水平中心
        val pose = CameraPose.of(
            lonDeg = camLon, latDeg = camLat, altM = camAlt,
            yawDeg = 45.0, pitchDownDeg = 20.0
        )
        val d = 60.0
        val p = projector(pose).projectPoint(
            groundPoint(eastM = d * 0.7071067811865476, northM = d * 0.7071067811865476)
        )!!
        assertEquals(959.995817, p.u.toDouble(), GOLDEN_TOLERANCE_PX)
        assertEquals(259.325618, p.v.toDouble(), GOLDEN_TOLERANCE_PX)
    }

    @Test
    fun golden_roll25_shiftsOffAxisPoint() {
        val pose = CameraPose.of(
            lonDeg = camLon, latDeg = camLat, altM = camAlt,
            yawDeg = 45.0, pitchDownDeg = 20.0, rollDeg = 25.0
        )
        val p = projector(pose).projectPoint(groundPoint(eastM = 40.0, northM = 20.0))!!
        assertEquals(1583.336464, p.u.toDouble(), GOLDEN_TOLERANCE_PX)
        assertEquals(519.728973, p.v.toDouble(), GOLDEN_TOLERANCE_PX)
    }

    @Test
    fun basis_yaw45_pitch20_matchesGolden() {
        // 偏轴姿态的基向量金值（ar_golden2.py 输出），直接锁住 right 的取列语义
        val basis = CameraPose.of(camLon, camLat, camAlt, 45.0, 20.0).basis()
        val expected = arrayOf(
            doubleArrayOf(0.707106781, -0.707106781, 0.0),
            doubleArrayOf(0.241844763, 0.241844763, 0.939692621),
            doubleArrayOf(0.664463024, 0.664463024, -0.342020143)
        )
        val names = arrayOf("right", "up", "forward")
        for (i in 0 until 3) {
            for (j in 0 until 3) {
                assertEquals(
                    "${names[i]}[$j]",
                    expected[i][j],
                    basis[i][j],
                    1e-9
                )
            }
        }
    }

    // ==================================================================
    // 独立判据（不只对黄金值）
    // ==================================================================

    @Test
    fun forwardPointAtCameraHeight_landsAtImageCenter() {
        // 需求原话：「正前方 50 米的已知坐标点，断言投影出的屏幕坐标在画面中心」
        // 严格物理口径：与机同高才在中心；地面点因低 1.5m 会略低于中心。
        val p = projector().projectPoint(groundPoint(0.0, 50.0, altM = camAlt))!!
        assertEquals("正前方同高点应落在画面水平中心", intrinsics.cx, p.u.toDouble(), 0.5)
        assertEquals("正前方同高点应落在画面垂直中心", intrinsics.cy, p.v.toDouble(), 0.5)
    }

    @Test
    fun groundPointAt50m_isSlightlyBelowCenter() {
        // 地面点比机位低 1.5m → 视线下俯 1.72° → v 略大于 cy（图像下方）
        val p = projector().projectPoint(groundPoint(0.0, 50.0))!!
        assertTrue("地面点应在中心下方", p.v > intrinsics.cy)
        val expected = intrinsics.cy + intrinsics.fy * (camAlt - groundAlt) / 50.0
        assertEquals(expected, p.v.toDouble(), 0.5)
    }

    @Test
    fun eastPoint_isRejectedNotExploded() {
        // 关键回归：pitch=0 时正侧方地面点的沿轴深度≈0，
        // 若只判 z>0 会算出 u≈6.07e8（桌面端实测）。必须返回 null。
        val p = projector().projectPoint(groundPoint(50.0, 0.0))
        assertNull("正侧方点必须被视锥剔除，而不是返回天文数字", p)
    }

    @Test
    fun westPoint_isRejected() {
        assertNull(projector().projectPoint(groundPoint(-50.0, 0.0)))
    }

    @Test
    fun behindPoint_isRejected() {
        // 朝北时正南方 50m 在视轴后方 → z<0
        assertNull(projector().projectPoint(groundPoint(0.0, -50.0)))
    }

    @Test
    fun pointDirectlyBelow_whenLevel_isRejected() {
        // 水平拍摄时脚下地面点在视轴正下方 90°，z≈0 且 y 超锥
        assertNull(projector().projectPoint(groundPoint(0.0, 0.0)))
    }

    @Test
    fun gimbalLock_forcesRollZero() {
        val withRoll = CameraPose.of(camLon, camLat, 100.0, 0.0, 90.0, rollDeg = 25.0)
        val withoutRoll = CameraPose.of(camLon, camLat, 100.0, 0.0, 90.0, rollDeg = 0.0)
        assertTrue(withRoll.isGimbalLocked())
        val a = withRoll.basis()
        val b = withoutRoll.basis()
        for (i in 0 until 3) {
            for (j in 0 until 3) {
                assertEquals("天底时 roll 应被忽略", b[i][j], a[i][j], 1e-12)
            }
        }
    }

    @Test
    fun basis_isOrthonormal_forArbitraryPose() {
        val cases = listOf(
            Triple(0.0, 0.0, 0.0),
            Triple(37.5, 12.0, -20.0),
            Triple(180.0, 45.0, 90.0),
            Triple(270.0, -15.0, 33.0),
            Triple(90.0, 89.0, 5.0)
        )
        for ((yaw, pitch, roll) in cases) {
            val (rgt, up, fwd) = CameraPose.of(camLon, camLat, camAlt, yaw, pitch, roll)
                .basis().let { Triple(it[0], it[1], it[2]) }
            assertEquals(1.0, norm(rgt), 1e-12)
            assertEquals(1.0, norm(up), 1e-12)
            assertEquals(1.0, norm(fwd), 1e-12)
            assertEquals(0.0, dot(rgt, up), 1e-12)
            assertEquals(0.0, dot(up, fwd), 1e-12)
            assertEquals(0.0, dot(fwd, rgt), 1e-12)
        }
    }

    // ==================================================================
    // 折线 / 环（"一根线能投影"的核心验收）
    // ==================================================================

    @Test
    fun polyline_threePoints_projectInOrder() {
        // 一条南北向 100m 的线：20m → 50m → 100m
        val line = listOf(
            groundPoint(0.0, 20.0),
            groundPoint(0.0, 50.0),
            groundPoint(0.0, 100.0)
        )
        val segments = projector().projectPolyline(line)
        assertEquals("整条线都在视锥内，应只要一段", 1, segments.size)
        val pts = segments[0]
        assertEquals(3, pts.size)
        for (p in pts) {
            assertEquals("南北向直线在水平方向应保持在中心", 960.0, p.u.toDouble(), 0.05)
        }
        // 越远 → 越靠画面上方（v 越小）
        assertTrue("近点应在下方", pts[0].v > pts[1].v)
        assertTrue("远点应在上方", pts[1].v > pts[2].v)
        assertEquals(822.859301, pts[0].v.toDouble(), GOLDEN_TOLERANCE_PX)
        assertEquals(740.582223, pts[2].v.toDouble(), GOLDEN_TOLERANCE_PX)
    }

    @Test
    fun polyline_crossingFrustum_isSplitIntoSegments() {
        // 一条从东侧 200m 到西侧 200m 的线，仅在中间穿越视野 → 应被切成 1 段且端点贴边
        val line = listOf(
            groundPoint(200.0, 50.0),
            groundPoint(0.0, 50.0),
            groundPoint(-200.0, 50.0)
        )
        val segments = projector().projectPolyline(line)
        assertTrue("跨视野线应至少有一段", segments.isNotEmpty())
        for (seg in segments) {
            assertTrue("每段至少 2 点", seg.size >= 2)
        }
        val all = segments.flatten()
        forEachInsideImage(all)
    }

    @Test
    fun ring_smallPolygon_projectsWithSameVertexCount() {
        // 相机正北 50m 处、边长 20m 的方形图斑
        val ring = listOf(
            groundPoint(-10.0, 40.0),
            groundPoint(10.0, 40.0),
            groundPoint(10.0, 60.0),
            groundPoint(-10.0, 60.0)
        )
        val pixels = projector().projectRing(ring)
        assertEquals("完整在视锥内的环不应被裁剪", 4, pixels.size)
        // 左右两条边分别在中心两侧
        val lefts = pixels.filter { it.u < 960f }
        val rights = pixels.filter { it.u > 960f }
        assertEquals(2, lefts.size)
        assertEquals(2, rights.size)
        forEachInsideImage(pixels)
    }

    @Test
    fun ring_hugePolygon_isClippedToImageBounds() {
        // 把相机包在中间的 800m 大方块：原始 4 点全在视锥外 → 裁剪后应贴在图像边界内
        val ring = listOf(
            groundPoint(-400.0, -400.0),
            groundPoint(400.0, -400.0),
            groundPoint(400.0, 400.0),
            groundPoint(-400.0, 400.0)
        )
        val pixels = projector().projectRing(ring)
        assertTrue("跨视野大环裁剪后应仍是有效环", pixels.size >= 3)
        forEachInsideImage(pixels)
    }

    @Test
    fun ring_fullyOutside_returnsEmpty() {
        // 相机背后（南侧 100~120m）的方块
        val ring = listOf(
            groundPoint(-10.0, -120.0),
            groundPoint(10.0, -120.0),
            groundPoint(10.0, -100.0),
            groundPoint(-10.0, -100.0)
        )
        assertTrue("完全在背后的环应返回空", projector().projectRing(ring).isEmpty())
    }

    @Test
    fun ring_degenerate_returnsEmpty() {
        val twoPoints = listOf(groundPoint(0.0, 50.0), groundPoint(0.0, 60.0))
        assertTrue(projector().projectRing(twoPoints).isEmpty())
    }

    @Test
    fun projectionIsContinuous_acrossDistance() {
        // 距离从 10m 连续变到 200m：
        // - v 必须严格单调递减（越远越靠画面顶部，趋近地平线）；
        // - 不允许出现 NaN / 无穷 / 符号翻转；
        // - 远距离段（≥30m）相邻差分应收敛到 <50px。
        //
        // 不给全段设绝对差分阈值：v ∝ 1/d，5m→10m 的差分天然就有 200px+，
        // 那是物理正确而不是跳变。近距离的大差分正是"高度误差在近距离被放大"的体现。
        var previousDistance = 0.0
        var previousV: Float? = null
        var d = 10.0
        while (d <= 200.0) {
            val p = projector().projectPoint(groundPoint(0.0, d)) ?: break
            assertTrue("v 不得为 NaN/无穷", p.v.isFinite())
            previousV?.let { last ->
                assertTrue("距离 $d m 处 v 应继续减小（实际 ${p.v} ≥ 上一步 $last）", p.v < last)
                if (d >= 30.0) {
                    val delta = abs(p.v - last)
                    assertTrue("远距离段 $d m 处跳变 ${delta}px", delta < 50f)
                }
            }
            previousV = p.v
            previousDistance = d
            d += 5.0
        }
        assertTrue("应至少覆盖到 200m（实际到 $previousDistance m）", previousDistance >= 200.0)
    }

    @Test
    fun farPointBeyondFarPlane_isRejected() {
        val farProjector = PinholeProjector(
            pose = poseLevelNorth,
            intrinsics = intrinsics,
            groundAltM = groundAlt,
            farMeters = 100.0
        )
        assertNull("超出远平面应剔除", farProjector.projectPoint(groundPoint(0.0, 500.0)))
    }

    // ---- 辅助 ----

    private fun forEachInsideImage(points: List<ScreenPoint>) {
        for (p in points) {
            assertTrue("u=${p.u} 越界", p.u >= -EPS_BOUND)
            assertTrue("u=${p.u} 越界", p.u <= imageW + EPS_BOUND)
            assertTrue("v=${p.v} 越界", p.v >= -EPS_BOUND)
            assertTrue("v=${p.v} 越界", p.v <= imageH + EPS_BOUND)
        }
    }

    private fun norm(v: DoubleArray): Double =
        kotlin.math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])

    private fun dot(a: DoubleArray, b: DoubleArray): Double =
        a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    private companion object {
        /** 黄金值容差（像素）。公式同源，浮点差异应在 1e-6 量级，0.01 足够宽松。 */
        const val GOLDEN_TOLERANCE_PX: Double = 0.01

        /** 裁剪后像素越界容差。 */
        const val EPS_BOUND: Float = 0.01f
    }
}
