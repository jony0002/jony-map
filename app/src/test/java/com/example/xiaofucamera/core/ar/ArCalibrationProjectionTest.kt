package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 现场微调偏移**在投影链路上的实际效果**（不是只测算术）。
 *
 * 三条被钉住的不变量：
 * 1. 朝向偏移为正 → 环整体**右移**；
 * 2. 高度偏移为正 → 环整体**下移**；
 * 3. 两个偏移都**只生效一次**（位移量与理论值同量级，翻倍会在这里被抓住）。
 *
 * 为什么必须测整条链：偏移是"人眼拧出来的"，一旦符号反了，现场会把人往反方向拽，
 * 而屏幕上的现象和"设备本来就偏"完全一样——不靠数值断言根本分不清。
 */
class ArCalibrationProjectionTest {

    private companion object {
        const val LON = 116.0
        const val LAT = 30.0
        const val CAMERA_ALT_M = 100.0

        val PROFILE = CameraProfile(
            focalLengthMm = 4.0,
            sensorWidthMm = 5.6,
            sensorHeightMm = 4.2,
            sensorOrientationDegrees = 90
        )
        val INTRINSICS: CameraIntrinsics = PROFILE.intrinsicsForPreview()!!

        /** 环中心离相机 20m（正北），边长 4m——整环稳稳落在画面内，不会被裁。 */
        const val RING_DISTANCE_M = 20.0
        const val RING_HALF_M = 2.0

        val RING: List<GeoPoint> = run {
            val center = GeoMath.offsetMeters(LON, LAT, 0.0, RING_DISTANCE_M)
            listOf(
                GeoMath.offsetMeters(center[0], center[1], -RING_HALF_M, -RING_HALF_M),
                GeoMath.offsetMeters(center[0], center[1], RING_HALF_M, -RING_HALF_M),
                GeoMath.offsetMeters(center[0], center[1], RING_HALF_M, RING_HALF_M),
                GeoMath.offsetMeters(center[0], center[1], -RING_HALF_M, RING_HALF_M)
            ).map { GeoPoint(lonDeg = it[0], latDeg = it[1], altM = null) }
        }

        /** 正北朝向、俯角 12°（低头看 20m 外地面时的手持常见姿态）。 */
        val POSE: CameraPose = CameraPose.of(
            lonDeg = LON,
            latDeg = LAT,
            altM = CAMERA_ALT_M,
            yawDeg = 0.0,
            pitchDownDeg = 12.0,
            rollDeg = 0.0
        )

        fun project(calibration: ArCalibrationOffset): SpotOverlayFrame =
            projectRing(RING, calibration)

        /** 任意环 + 偏移 → 投影帧（平移与朝向都作用在构建位姿这一处，与 ArSpotOverlay 同构）。 */
        fun projectRing(ring: List<GeoPoint>, calibration: ArCalibrationOffset): SpotOverlayFrame {
            val shifted = calibration.shiftedLonLat(POSE.lonDeg, POSE.latDeg)
            return SpotOverlayProjection.project(
                ring = ring,
                pose = POSE.copy(
                    yawDeg = calibration.adjustedAzimuthDeg(POSE.yawDeg),
                    lonDeg = shifted[0],
                    latDeg = shifted[1]
                ),
                intrinsics = INTRINSICS,
                handheldHeightM = calibration.adjustedHandheldHeightM()
            )
        }

        /** 正北 [distanceM] 处、边长 0.4m 的小三角：只为量"这个距离上的横向像素位移"。 */
        fun tinyRing(distanceM: Double): List<GeoPoint> {
            val c = GeoMath.offsetMeters(LON, LAT, 0.0, distanceM)
            return listOf(
                GeoMath.offsetMeters(c[0], c[1], -0.2, 0.0),
                GeoMath.offsetMeters(c[0], c[1], 0.2, 0.0),
                GeoMath.offsetMeters(c[0], c[1], 0.0, 0.2)
            ).map { GeoPoint(lonDeg = it[0], latDeg = it[1], altM = null) }
        }

        fun SpotOverlayFrame.meanU(): Double = ring.map { it.u.toDouble() }.average()
        fun SpotOverlayFrame.meanV(): Double = ring.map { it.v.toDouble() }.average()
    }

    @Test
    fun baselineRingIsFullyInsideFrame() {
        // 基线必须完整可见，否则"位移"里混进了裁剪，后面的断言就没意义了
        val frame = project(ArCalibrationOffset())
        assertEquals(4, frame.ring.size)
        // 20m 外、机高 1.5m：环心约在 fy·1.5/20 ≈ 54px 上方，主点 500 → 约 445
        val v = frame.meanV()
        assertTrue("基线 v=$v 应明显高于主点（地面上方）", v < 480.0)
        assertTrue("基线 v=$v 应明显低于画面上沿", v > 300.0)
    }

    @Test
    fun positiveHeadingOffsetShiftsRingToTheRight() {
        val base = project(ArCalibrationOffset()).meanU()
        val shifted = project(ArCalibrationOffset(headingDeg = 2.0)).meanU()
        val delta = shifted - base
        // 2° 在 fx=714.3 上的理论位移 = 714.3·tan(2°) ≈ 24.9px
        assertTrue("朝向 +2° 必须右移，实测 Δu=$delta", delta > 0.0)
        assertTrue("右移量应在 15~35px（一次生效），实测 Δu=$delta", delta in 15.0..35.0)
    }

    @Test
    fun positiveHeightOffsetShiftsRingUp() {
        // v0.2.7 符号翻转：`+` = 线在画面里上升（现场 UX 问题①）
        val base = project(ArCalibrationOffset()).meanV()
        val shifted = project(ArCalibrationOffset(heightM = 0.5)).meanV()
        val delta = shifted - base
        // 机高 −0.5m 在 20m 处少压 0.5/20 rad，理论位移 = 714.3·0.025 ≈ 17.9px（v 变小 = 上移）
        assertTrue("高度 +0.5m 必须上移，实测 Δv=$delta", delta < 0.0)
        assertTrue("上移量应在 10~26px（一次生效），实测 Δv=$delta", -delta in 10.0..26.0)
    }

    @Test
    fun offsetsAreAppliedExactlyOnce() {
        // 若某个消费端又减了一次（本项目磁偏角踩过的坑），位移会直接翻倍
        for (deg in listOf(1.0, 2.0, 4.0)) {
            val delta = project(ArCalibrationOffset(headingDeg = deg)).meanU() -
                project(ArCalibrationOffset()).meanU()
            val expectedOnce = INTRINSICS.fx * Math.tan(Math.toRadians(deg))
            assertTrue(
                "朝向 ${deg}° 位移 $delta 偏离一次生效值 $expectedOnce 太多（疑似重复应用）",
                abs(delta - expectedOnce) < expectedOnce * 0.15
            )
        }
    }

    @Test
    fun offsetsDoNotDisturbHorizontalDistanceReadout() {
        // HUD 的最近距离是水平量，与"机位多高""朝向偏几度"无关；
        // 若高度偏移改了它，现场会把"环没动"误判成"距离没变所以没生效"
        val base = project(ArCalibrationOffset()).nearestDistanceM
        val heading = project(ArCalibrationOffset(headingDeg = 3.0)).nearestDistanceM
        val height = project(ArCalibrationOffset(heightM = 0.8)).nearestDistanceM
        assertEquals(base!!, heading!!, 0.01)
        assertEquals(base, height!!, 0.01)
        assertEquals(RING_DISTANCE_M - RING_HALF_M, base, 0.2)
    }

    /**
     * 极值偏移不能让环「消失」或「穿模」。
     *
     * 现场担心的失败形态：把高度拧到边界后环被剔除逻辑误判掉，屏幕上什么都不剩——
     * 那就分不清「偏移没生效」和「投影坏了」，白跑一趟现场。
     *
     * r47 起高度范围是 ±5.0m（数值实验定值，见 `docs/ar_height_offset_range.md`），
     * 所以这里把**新边界**（含朝向与高度同时到边）各跑一遍，另加一个越界输入
     * `heightM = -99`（步进器夹在 ±5，硬传也不能算出 NaN）。
     * 断言三条：顶点数不变、u/v 有限、环心仍在画布内。
     */
    @Test
    fun extremeOffsetsKeepRingProjectedInsideFrame() {
        // 越界必须被**步进**夹住：这是「拧不出范围」的唯一保证。
        // 注意夹取在 step* 里，不在构造器里（构造器保留原值，唯一入口是步进回调），
        // 所以断言要按界面真实路径走 step，直接 `ArCalibrationOffset(heightM = -99.0)`
        // 是绕过去的写法，只用于下面那个「硬传也不能算崩」的用例。
        // 这两条也是本条用例里唯一能被变异毒死的断言（去掉 quantize 的 coerceIn 即红）。
        assertEquals(-5.0, ArCalibrationOffset().stepHeight(-500).heightM, 0.0)
        assertEquals(5.0, ArCalibrationOffset().stepHeight(500).heightM, 0.0)
        assertEquals(10.0, ArCalibrationOffset().stepHeading(400).headingDeg, 0.0)
        val cases = listOf(
            ArCalibrationOffset(headingDeg = 0.0, heightM = -5.0),
            ArCalibrationOffset(headingDeg = 0.0, heightM = 5.0),
            ArCalibrationOffset(headingDeg = -10.0, heightM = -5.0),
            ArCalibrationOffset(headingDeg = 10.0, heightM = 5.0),
            // 越界（夹取到 −5.0m）：绝对不能算出 NaN/Inf 漏进 Canvas
            ArCalibrationOffset(heightM = -99.0),
        )
        for (cal in cases) {
            val tag = cal.displayText()
            val frame = project(cal)
            assertEquals("$tag 下顶点数变了（环被裁掉一截）", 4, frame.ring.size)
            frame.ring.forEach { p ->
                assertTrue("$tag 下 u=${p.u} 非有限", p.u.isFinite())
                assertTrue("$tag 下 v=${p.v} 非有限", p.v.isFinite())
            }
            val u = frame.meanU()
            val v = frame.meanV()
            assertTrue(
                "$tag 下环心 u=$u 飞出画布（宽 ${INTRINSICS.imageWidth}）",
                u > 0.0 && u < INTRINSICS.imageWidth.toDouble()
            )
            assertTrue(
                "$tag 下环心 v=$v 飞出画布（高 ${INTRINSICS.imageHeight}）",
                v > 0.0 && v < INTRINSICS.imageHeight.toDouble()
            )
            // 距离剔除的输入是水平距离，与偏移无关：极值下也必须仍是同一个值
            assertEquals(
                "$tag 下最近距离被偏移污染了",
                project(ArCalibrationOffset()).nearestDistanceM!!,
                frame.nearestDistanceM!!,
                0.01
            )
        }
    }

    @Test
    fun heightOffsetMovesGroundPlaneExactlyByTheOffset() {
        val base = project(ArCalibrationOffset())
        val shifted = project(ArCalibrationOffset(heightM = 0.3))
        // v0.2.7：`+0.3` = 线上升 0.3m = 地面平面整体**抬高** 0.3m（相机高程不动）
        assertEquals(base.groundAltM + 0.3, shifted.groundAltM, 1e-6)
        // 且 HUD 显示的"实际生效机高"要跟着变小（1.5 → 1.2），不能还是 1.5
        assertEquals(1.2, shifted.handheldHeightM, 1e-9)
    }

    /**
     * 水平平移（v0.2.8 / P1-3）：相机东移 → 环在画面里**左移**。
     *
     * 这条钉的是视差方向。现场说的是"线右偏了、我要推回去"，界面上的 `＋` 传的是
     * **相机左移**；如果哪天有人"顺手"把符号改直，这里立刻红——否则现场会按一次
     * 反一次，而屏幕上的现象与"GPS 又跳了"完全一样。
     *
     * 量级：20m 外 1m 横向 = atan(1/20) = 2.86°，fx=714.3 → 714.3·tan(2.86°) ≈ 35.7px。
     */
    @Test
    fun cameraShiftEastMovesRingLeft() {
        val base = project(ArCalibrationOffset()).meanU()
        val shifted = project(ArCalibrationOffset(shiftEastM = 1.0)).meanU()
        val delta = shifted - base
        val expected = -INTRINSICS.fx * Math.tan(Math.atan(1.0 / RING_DISTANCE_M))
        assertTrue("相机东移 1m 必须让环左移，实测 Δu=$delta", delta < 0.0)
        assertTrue(
            "左移量应≈${expected}px（一次生效），实测 Δu=$delta",
            abs(delta - expected) < abs(expected) * 0.15
        )
    }

    @Test
    fun cameraShiftNorthMovesRingDownAndCloser() {
        // 相机往北走 1m → 与 20m 外的环只差 19m，环在画面里更大、更低（同样的俯角看更近的地面）
        val base = project(ArCalibrationOffset())
        val shifted = project(ArCalibrationOffset(shiftNorthM = 1.0))
        assertEquals(
            "相机北移必须改变最近距离（这是「真位移」而不是「旋转」）",
            base.nearestDistanceM!! - 1.0,
            shifted.nearestDistanceM!!,
            0.05
        )
        assertTrue(
            "更近 → 环心更低（v 变大），实测 Δv=${shifted.meanV() - base.meanV()}",
            shifted.meanV() > base.meanV()
        )
    }

    /**
     * 平移与朝向是**两种不同的修正**：平移的角位移随距离衰减，朝向不衰减。
     *
     * 这是"线与花坛边平行但不居中"必须用平移而不是朝向来修的根本原因——
     * 朝向偏移会让近端和远端偏同样多**度**，也就是远端偏更多**米**，越远越歪；
     * 平移是整体位移，远近端偏同样多**米**，平行关系保持不变。
     *
     * 用两个距离（20m / 40m）上的同一横向效果来量：平移时近处的角度是远处的 2 倍，
     * 朝向时两处一样。
     */
    @Test
    fun shiftAngleFallsWithDistanceWhileHeadingOffsetDoesNot() {
        fun uAt(distanceM: Double, cal: ArCalibrationOffset): Double =
            projectRing(tinyRing(distanceM), cal).let { f -> f.ring.map { it.u.toDouble() }.average() }

        fun shiftPx(distanceM: Double, cal: ArCalibrationOffset): Double =
            uAt(distanceM, cal) - uAt(distanceM, ArCalibrationOffset())

        val shift20 = shiftPx(20.0, ArCalibrationOffset(shiftEastM = -1.0))
        val shift40 = shiftPx(40.0, ArCalibrationOffset(shiftEastM = -1.0))
        assertEquals(
            "相机平移 1m：20m 处的角位移应是 40m 处的 2 倍（实测 ${shift20} vs ${shift40}）",
            2.0,
            shift20 / shift40,
            0.12
        )

        val head20 = shiftPx(20.0, ArCalibrationOffset(headingDeg = 2.86))
        val head40 = shiftPx(40.0, ArCalibrationOffset(headingDeg = 2.86))
        assertEquals(
            "朝向偏移：两个距离上的像素位移必须相同（实测 ${head20} vs ${head40}）",
            1.0,
            head20 / head40,
            0.06
        )
    }
}
