package com.example.xiaofucamera.core.ar

import com.example.xiaofucamera.core.ar.GeoMath.offsetMeters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * AR 环「现场姿态」回归（**用 r39 真机实测数字写死**）。
 *
 * 背景：真机自证时手机平放在桌上，镜头朝下 34°、罗盘 47°，选中的图斑在 30m 外
 * 只比地平线低 2.9°，投影日志报「视锥内顶点=0」。这到底是**几何正确**还是**算错了**，
 * 光看屏幕分不出来，所以把当时的两个顶点真值抄进测试：
 *
 * ```
 * 首点相机系 x=30.3 y=12.0 z=20.8 横比=1.45(限0.49) 纵比=0.58(限0.65)
 * ```
 *
 * 这个类锚定两件事：
 * 1. **偏轴就如实剔除**（不画一条错位的线——外业里错 50m 的红线比没有线更危险）；
 * 2. **姿态对准时环必须完整落在屏幕内**（举手机看向地块即可见），
 *    这样"看不到环"可以被明确归因为姿态，而不是叠加层坏了。
 */
class ArSpotRingFieldPoseTest {

    private companion object {
        /** 真机实测定位（r39，2026-11-30 10:54）。 */
        const val LON = 114.484953
        const val LAT = 29.605510
        const val ALT = 88.2

        /** 真机主摄（XC_Camera 日志同值）：fx=763.95，竖直帧 753×1000。 */
        val PROFILE = CameraProfile(
            focalLengthMm = 5.58,
            sensorWidthMm = 7.3,
            sensorHeightMm = 5.5,
            sensorOrientationDegrees = 90
        )
        val INTRINSICS: CameraIntrinsics = PROFILE.intrinsicsForPreview()!!

        /** 真机实测姿态：罗盘 47°、俯角 34°、无横滚。 */
        const val YAW = 47.0
        const val PITCH_DOWN = 34.0

        /** 实测：图斑 5 第 1 个顶点在 30.1m 外、方位 97.3°。 */
        const val VERTEX_BEARING = 97.3
        const val VERTEX_DISTANCE = 30.1
    }

    /** 以相机为原点，按「方位 + 水平距离」放一个 6m 见方的图斑。 */
    private fun ringAt(bearingDeg: Double, distanceM: Double, halfM: Double): List<GeoPoint> {
        val rad = Math.toRadians(bearingDeg)
        val c = offsetMeters(
            LON, LAT,
            eastM = distanceM * Math.sin(rad),
            northM = distanceM * Math.cos(rad)
        )
        val corners = listOf(
            offsetMeters(c[0], c[1], -halfM, -halfM),
            offsetMeters(c[0], c[1], halfM, -halfM),
            offsetMeters(c[0], c[1], halfM, halfM),
            offsetMeters(c[0], c[1], -halfM, halfM)
        )
        return corners.map { GeoPoint(lonDeg = it[0], latDeg = it[1], altM = null) }
    }

    // ------------------------------------------------------------------
    // 姿态 1：真机当时的姿态（朝下 34°，偏轴 50°）→ 必须剔除
    // ------------------------------------------------------------------

    @Test
    fun offAxisRight_isCulled_notDrawnInWrongPlace() {
        val ring = ringAt(VERTEX_BEARING, VERTEX_DISTANCE, halfM = 3.0)
        val pose = CameraPose.of(LON, LAT, ALT, yawDeg = YAW, pitchDownDeg = PITCH_DOWN)
        val frame = SpotOverlayProjection.project(ring, pose, INTRINSICS)

        assertFalse("偏轴 50° 的图斑不该出环", frame.isVisible)
        assertTrue("裁空后 ring 必须为空", frame.ring.isEmpty())
        // 距离/方位仍要能给 HUD 指路（"图斑在你右边 50°、30m 上下"）。
        // 环心 30.1m、6m 见方 → 最近顶点约 26.9m，只断言量级落在 25~31m。
        assertTrue(
            "nearest 应在 25~31m：${frame.nearestDistanceM}",
            frame.nearestDistanceM!! in 25.0..31.0
        )

        // 单点投影同样为 null：侧方点不允许返回天文数字像素（6 面视锥的存在意义）
        val projector = PinholeProjector(pose, INTRINSICS, frame.groundAltM)
        assertNull(projector.projectPoint(ring.first().copy(altM = frame.groundAltM)))
    }

    @Test
    fun offAxisVertex_landsOutsideRightCone() {
        // 锚定"剔除的理由"：x/z 必须真的超出 cx/fx，否则剔除就是 bug
        val ring = ringAt(VERTEX_BEARING, VERTEX_DISTANCE, halfM = 3.0)
        val pose = CameraPose.of(LON, LAT, ALT, yawDeg = YAW, pitchDownDeg = PITCH_DOWN)
        val groundAlt = GroundPlane.groundElevationM(
            ALT, GroundPlane.DEFAULT_HANDHELD_HEIGHT_M
        )
        val cam = PinholeProjector(pose, INTRINSICS, groundAlt)
            .toCameraSpace(ring.first().copy(altM = groundAlt))

        assertTrue("必须在相机前方（z>0）才会因为偏轴被剔除", cam[2] > 0.0)
        assertTrue(
            "横向比值须超限：${cam[0] / cam[2]} vs ${INTRINSICS.cx / INTRINSICS.fx}",
            cam[0] / cam[2] > INTRINSICS.cx / INTRINSICS.fx
        )
        // 纵向是够的——说明"看不到"不是高度问题，纯粹是没转身
        assertTrue(
            "纵向比值应在限内：${cam[1] / cam[2]} vs ${INTRINSICS.cy / INTRINSICS.fy}",
            cam[1] / cam[2] <= INTRINSICS.cy / INTRINSICS.fy
        )
    }

    // ------------------------------------------------------------------
    // 姿态 2：把手机转向图斑并大致水平（现场正常姿势）→ 环必须完整可见
    // ------------------------------------------------------------------

    @Test
    fun aimedPose_makesRingVisibleAndInsidePreview() {
        val ring = ringAt(VERTEX_BEARING, VERTEX_DISTANCE, halfM = 3.0)
        // 站在 30m 外看地面：俯角 atan(1.5/30) ≈ 2.9°。取 5° 属正常手持抬头余量
        val pose = CameraPose.of(
            LON, LAT, ALT,
            yawDeg = VERTEX_BEARING,
            pitchDownDeg = 5.0
        )
        val frame = SpotOverlayProjection.project(ring, pose, INTRINSICS)
        assertTrue("姿态对准后必须出环", frame.isVisible)
        assertEquals(4, frame.ring.size)

        // 再走一遍 View 映射（真机 1080×2340 预览区）：4 个顶点都要落在画布内
        val mapping = ViewMapping(
            viewWidth = 1080,
            viewHeight = 2340,
            imageWidth = INTRINSICS.imageWidth,
            imageHeight = INTRINSICS.imageHeight,
            rotationDegrees = 0
        )
        var inside = 0
        frame.ring.forEach { p ->
            val (x, y) = mapping.toView(p)
            if (x in 0f..1080f && y in 0f..2340f) inside++
        }
        assertEquals("对准后 4 个顶点都应落在预览区内", 4, inside)
    }

    @Test
    fun aimedPose_ringStaysNearHorizon_notAtFeet() {
        // 30m 外、1.5m 手持高度 → 环心只比地平线低几度，落在地平线附近（不是脚下）。
        // 这条防止"地面平面高程取错"把环压到画面底部。
        val ring = ringAt(VERTEX_BEARING, VERTEX_DISTANCE, halfM = 3.0)
        val pose = CameraPose.of(
            LON, LAT, ALT,
            yawDeg = VERTEX_BEARING,
            pitchDownDeg = 5.0
        )
        val frame = SpotOverlayProjection.project(ring, pose, INTRINSICS)
        val centerV = frame.ring.map { it.v }.average()

        // 期望：目标俯角 2.86°、相机俯角 5° → 目标在视轴上方 2.14°
        // v = cy − fy·tan(2.14°) ≈ 500 − 763.95×0.0374 ≈ 471.4
        assertEquals(471.4, centerV, 12.0)
    }
}
