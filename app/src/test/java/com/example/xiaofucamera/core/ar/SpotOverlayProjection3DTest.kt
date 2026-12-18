package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 顶点高程投影（D2.5 第二包）。
 *
 * 锚定两件事：
 * 1. 顶点 z 真的参与投影（抬高 5m 在 50m 处应上移约 `fy·5/50` 像素）；
 * 2. z = 地面时与旧的"地面平面"路径**逐像素一致**（同一份几何不该因为换了入口而漂）。
 */
class SpotOverlayProjection3DTest {

    private companion object {
        const val LON = 116.0
        const val LAT = 30.0

        val PROFILE = CameraProfile(
            focalLengthMm = 4.0,
            sensorWidthMm = 5.6,
            sensorHeightMm = 4.2,
            sensorOrientationDegrees = 90
        )
        val INTRINSICS: CameraIntrinsics = PROFILE.intrinsicsForPreview()!!

        /** 相机高程 100m、机高 1.5m → 地面 98.5m。 */
        const val CAMERA_ALT = 100.0
        const val GROUND_ALT = 98.5

        val POSE = CameraPose.of(
            lonDeg = LON,
            latDeg = LAT,
            altM = CAMERA_ALT,
            yawDeg = 0.0,
            pitchDownDeg = 0.0
        )

        /** 正北 [northM] 米处的点。 */
        fun northPoint(northM: Double, altM: Double): GeoPoint {
            val p = GeoMath.offsetMeters(LON, LAT, 0.0, northM)
            return GeoPoint(lonDeg = p[0], latDeg = p[1], altM = altM)
        }
    }

    @Test
    fun `顶点抬高五米_画面按焦距比例上移`() {
        val low = SpotOverlayProjection.projectAbsolute(
            ring = listOf(northPoint(50.0, GROUND_ALT), northPoint(60.0, GROUND_ALT)),
            pose = POSE,
            intrinsics = INTRINSICS,
            groundAltM = GROUND_ALT,
            closed = false
        )
        val high = SpotOverlayProjection.projectAbsolute(
            ring = listOf(northPoint(50.0, GROUND_ALT + 5.0), northPoint(60.0, GROUND_ALT + 5.0)),
            pose = POSE,
            intrinsics = INTRINSICS,
            groundAltM = GROUND_ALT,
            closed = false
        )
        assertTrue(low.isVisible && high.isVisible)
        val vLow = low.paths.first().first().v
        val vHigh = high.paths.first().first().v
        // 抬高 5m 在 50m 处 → 上移 fy·5/50 ≈ 71.4px
        assertEquals(INTRINSICS.fy * 5.0 / 50.0, (vLow - vHigh).toDouble(), 2.0)
        assertTrue("抬高后应更靠画面上方", vHigh < vLow)
    }

    @Test
    fun `z等于地面时与地面平面路径一致`() {
        val ring = listOf(northPoint(30.0, GROUND_ALT), northPoint(40.0, GROUND_ALT))
        val absolute = SpotOverlayProjection.projectAbsolute(
            ring = ring,
            pose = POSE,
            intrinsics = INTRINSICS,
            groundAltM = GROUND_ALT,
            closed = false
        )
        val planar = SpotOverlayProjection.project(
            ring = ring.map { it.copy(altM = null) },
            pose = POSE,
            intrinsics = INTRINSICS,
            handheldHeightM = GroundPlane.DEFAULT_HANDHELD_HEIGHT_M,
            closed = false
        )
        assertTrue(absolute.isVisible && planar.isVisible)
        assertEquals(
            planar.paths.first().first().v.toDouble(),
            absolute.paths.first().first().v.toDouble(),
            0.5
        )
    }

    @Test
    fun `顶点不足时不画`() {
        val frame = SpotOverlayProjection.projectAbsolute(
            ring = listOf(northPoint(10.0, GROUND_ALT)),
            pose = POSE,
            intrinsics = INTRINSICS,
            groundAltM = GROUND_ALT,
            closed = false
        )
        assertTrue(!frame.isVisible)
    }
}
