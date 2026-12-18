package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地面假设与可信度评估单测。
 *
 * 变异验证要点：
 * - 把 [GroundPlane.groundElevationM] 的减号改成加号，`groundIsBelowCamera` FAILED；
 * - 把 [OverlayConfidenceEvaluator.evaluate] 的近距离降档分支删掉，
 *   `nearTarget_downgradesLevel` FAILED（近距离误差放大必须降级）。
 */
class GroundPlaneTest {

    @Test
    fun groundIsBelowCamera() {
        assertEquals(98.5, GroundPlane.groundElevationM(100.0), 1e-9)
        assertEquals(0.0, GroundPlane.groundElevationM(1.5), 1e-9)
    }

    @Test
    fun customHandheldHeightRespected() {
        assertEquals(97.0, GroundPlane.groundElevationM(100.0, handheldHeightM = 3.0), 1e-9)
    }

    @Test
    fun handheldHeightIsClampedToSaneRange() {
        // 0.1m（贴地）会被抬到下限 0.3；5m 会被压到上限 3.0
        assertEquals(100.0 - 0.3, GroundPlane.groundElevationM(100.0, 0.1), 1e-9)
        assertEquals(100.0 - 3.0, GroundPlane.groundElevationM(100.0, 5.0), 1e-9)
        // 非法值走默认 1.5
        assertEquals(98.5, GroundPlane.groundElevationM(100.0, Double.NaN), 1e-9)
    }

    @Test
    fun lieOnGround_setsAltitudeWithoutMutatingInput() {
        val input = listOf(
            GeoPoint(114.0, 30.0),
            GeoPoint(114.001, 30.001, altM = 999.0)
        )
        val out = GroundPlane.lieOnGround(input, cameraAltM = 10.0, handheldHeightM = 1.5)
        assertEquals(8.5, out[0].altM!!, 1e-9)
        assertEquals("已有高程也应被地面平面覆盖", 8.5, out[1].altM!!, 1e-9)
        assertNull("原列表不得被修改", input[0].altM)
        assertEquals(999.0, input[1].altM!!, 1e-9)
    }

    @Test
    fun relativeHeightOffsetCancelsDatumError() {
        // GPS 口径若是 MSL 正高（比椭球高低 20m），相机与地面同基准相减后
        // 相对高差仍是 1.5m —— 这正是「只用相对量」的意义
        val cameraMsl = 100.0
        val groundMsl = GroundPlane.groundElevationM(cameraMsl)
        assertEquals(1.5, cameraMsl - groundMsl, 1e-9)

        val cameraEllipsoid = 120.0     // 同一地点，椭球高口径
        val groundEllipsoid = GroundPlane.groundElevationM(cameraEllipsoid)
        assertEquals(1.5, cameraEllipsoid - groundEllipsoid, 1e-9)
    }

    // ---- 可信度 ----

    @Test
    fun goodConditions_yieldGood() {
        val c = OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = 3f,
            headingAccuracyDeg = 5f,
            nearestTargetMeters = 60.0
        )
        assertEquals(ConfidenceLevel.GOOD, c.level)
        assertTrue(c.shouldRender)
    }

    @Test
    fun noGps_yieldsPoorAndNoRender() {
        val c = OverlayConfidenceEvaluator.evaluate(gpsAccuracyM = null, headingAccuracyDeg = 5f)
        assertEquals(ConfidenceLevel.POOR, c.level)
        assertFalse(c.shouldRender)
        assertTrue(c.reasons.any { it.contains("无有效定位") })
    }

    @Test
    fun badGps_yieldsPoor() {
        val c = OverlayConfidenceEvaluator.evaluate(gpsAccuracyM = 40f, headingAccuracyDeg = 5f)
        assertEquals(ConfidenceLevel.POOR, c.level)
    }

    @Test
    fun fairConditions_yieldFair() {
        // V1.5-004 P0-3：FAIR 的 GPS 上限改读 DisplayThresholds（默认 8m）
        val c = OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = 8f,
            headingAccuracyDeg = 12f,
            nearestTargetMeters = 80.0
        )
        assertEquals(ConfidenceLevel.FAIR, c.level)
    }

    @Test
    fun nearTarget_downgradesLevel() {
        // 同样精度，目标只有 12m → 误差被放大 → 降一档
        val far = OverlayConfidenceEvaluator.evaluate(3f, 5f, nearestTargetMeters = 80.0)
        val near = OverlayConfidenceEvaluator.evaluate(3f, 5f, nearestTargetMeters = 12.0)
        assertEquals(ConfidenceLevel.GOOD, far.level)
        assertEquals(ConfidenceLevel.FAIR, near.level)
        assertTrue(near.reasons.any { it.contains("误差放大") })
    }

    @Test
    fun unknownHeading_fallsBackToConservative12Deg() {
        val c = OverlayConfidenceEvaluator.evaluate(3f, null, nearestTargetMeters = 80.0)
        assertEquals(12f, c.headingAccuracyDeg!!, 1e-6f)
        assertTrue(c.reasons.any { it.contains("航向精度未知") })
    }

    @Test
    fun sensorStatusMapping_isConservative() {
        assertEquals(3f, OverlayConfidenceEvaluator.headingAccuracyFromSensorStatus(3), 1e-6f)
        assertEquals(8f, OverlayConfidenceEvaluator.headingAccuracyFromSensorStatus(2), 1e-6f)
        assertEquals(15f, OverlayConfidenceEvaluator.headingAccuracyFromSensorStatus(1), 1e-6f)
        assertEquals(25f, OverlayConfidenceEvaluator.headingAccuracyFromSensorStatus(0), 1e-6f)
    }

    @Test
    fun groundAssumedAlwaysReported() {
        val c = OverlayConfidenceEvaluator.evaluate(3f, 5f, nearestTargetMeters = 80.0)
        assertTrue(c.groundAssumed)
        assertTrue(c.reasons.any { it.contains("平坦地形假设") })
    }
}
