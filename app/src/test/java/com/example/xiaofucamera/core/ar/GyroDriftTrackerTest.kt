package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [GyroDriftTracker] 的切段逻辑。
 *
 * 关注三件事，都是现场真会碰上的：
 * 1. **站着不动不产生段**（否则满屏零长度段，中位数被 0 污染）；
 * 2. **走够一段才收段**，且行进航向取首末连线而不是逐点平均；
 * 3. **定位跳变要作废本段**（否则 50m 瞬移会把航向拉飞）。
 */
class GyroDriftTrackerTest {

    /** 造一条从 (lat0, lon0) 向 bearingDeg 走 totalM 米的点流。 */
    private fun walkSamples(
        lat0: Double,
        lon0: Double,
        bearingDeg: Double,
        totalM: Double,
        stepM: Double,
        cameraHeadingDeg: Double,
        speedMps: Double = 1.5,
        startMillis: Long = 1_000L,
        stepMillis: Long = 1_000L
    ): List<GyroDriftTracker.Sample> {
        val out = ArrayList<GyroDriftTracker.Sample>()
        val steps = (totalM / stepM).toInt()
        for (i in 0..steps) {
            val d = i * stepM
            val east = d * kotlin.math.sin(Math.toRadians(bearingDeg))
            val north = d * kotlin.math.cos(Math.toRadians(bearingDeg))
            val lonLat = GeoMath.offsetMeters(lon0, lat0, east, north)
            out += GyroDriftTracker.Sample(
                latDeg = lonLat[1],
                lonDeg = lonLat[0],
                timeMillis = startMillis + i * stepMillis,
                speedMps = speedMps,
                cameraHeadingDeg = cameraHeadingDeg
            )
        }
        return out
    }

    @Test
    fun `走够一段收段并解出漂移`() {
        val tracker = GyroDriftTracker(segmentLengthM = 30.0)
        // 真北行走，相机报 5° → 漂移 +5
        val samples = walkSamples(30.0, 120.0, bearingDeg = 0.0, totalM = 40.0, stepM = 5.0,
            cameraHeadingDeg = 5.0)
        var report: GyroDriftTracker.SegmentReport? = null
        for (s in samples) report = tracker.onSample(s) ?: report
        assertNotNull(report)
        assertEquals(5.0, report!!.driftDeg, 0.3)
        assertEquals(0.0, report.walkBearingDeg, 0.3)
        assertEquals(5.0, report.cameraHeadingDeg, 0.3)
        assertTrue(report.accepted)
    }

    @Test
    fun `站着不动不产生段`() {
        val tracker = GyroDriftTracker(segmentLengthM = 30.0)
        val samples = walkSamples(30.0, 120.0, bearingDeg = 0.0, totalM = 200.0, stepM = 5.0,
            cameraHeadingDeg = 0.0, speedMps = 0.1)
        for (s in samples) assertNull(tracker.onSample(s))
        assertEquals(0, tracker.acceptedSegments)
        assertEquals(0, tracker.segmentCount)
    }

    @Test
    fun `行进航向取首末连线而非逐点平均`() {
        // 段长要能包住整个 L 形（40m 东 + 5m 北），否则会在东段中途就收段
        val tracker = GyroDriftTracker(segmentLengthM = 44.0)
        // 先向东 20m 再向北 20m：逐点平均会给出 45°，首末连线是 atan(20/20)=45°…换成
        // 更尖锐的 L 形：东 40m 再北 5m → 首末连线 ≈ 82.9°，逐点平均 ≈ 45°
        val east = walkSamples(30.0, 120.0, bearingDeg = 90.0, totalM = 40.0, stepM = 5.0,
            cameraHeadingDeg = 82.9)
        val last = east.last()
        val north = walkSamples(
            last.latDeg, last.lonDeg, bearingDeg = 0.0, totalM = 5.0, stepM = 1.0,
            cameraHeadingDeg = 82.9, startMillis = last.timeMillis + 1000L
        )
        var report: GyroDriftTracker.SegmentReport? = null
        for (s in east + north) report = tracker.onSample(s) ?: report
        assertNotNull(report)
        // 首末连线 ≈ 82.9°：相机报 82.9 → 漂移接近 0
        assertEquals(82.9, report!!.walkBearingDeg, 2.0)
        assertEquals(0.0, report.driftDeg, 2.0)
    }

    @Test
    fun `定位跳变作废本段`() {
        val tracker = GyroDriftTracker(segmentLengthM = 30.0)
        val samples = walkSamples(30.0, 120.0, bearingDeg = 0.0, totalM = 20.0, stepM = 5.0,
            cameraHeadingDeg = 0.0).toMutableList()
        // 插一个 200m 外的"瞬移"点
        val jump = GeoMath.offsetMeters(120.0, 30.0, 0.0, 200.0)
        samples += GyroDriftTracker.Sample(
            latDeg = jump[1],
            lonDeg = jump[0],
            timeMillis = samples.last().timeMillis + 1000L,
            speedMps = 1.5,
            cameraHeadingDeg = 0.0
        )
        for (s in samples) tracker.onSample(s)
        // 本段被作废重开，累计距离归零附近（只有跳变点之后的一小步）
        assertTrue(tracker.currentSegmentMeters < GyroDriftTracker.MAX_STEP_M)
        assertEquals(0, tracker.acceptedSegments)
    }

    @Test
    fun `手机歪着拿的段被闸门拒收`() {
        val tracker = GyroDriftTracker(segmentLengthM = 30.0)
        // 真北行走、相机报 90°：夹角 90° 远超 30° 闸门
        val samples = walkSamples(30.0, 120.0, bearingDeg = 0.0, totalM = 40.0, stepM = 5.0,
            cameraHeadingDeg = 90.0)
        var report: GyroDriftTracker.SegmentReport? = null
        for (s in samples) report = tracker.onSample(s) ?: report
        assertNotNull(report)
        assertEquals(
            GyroDriftCorrector.RejectReason.CAMERA_NOT_FORWARD,
            report!!.rejectReason
        )
        assertEquals(0, tracker.acceptedSegments)
    }

    @Test
    fun `单段不足以触发修正`() {
        val tracker = GyroDriftTracker(segmentLengthM = 30.0)
        val samples = walkSamples(30.0, 120.0, bearingDeg = 0.0, totalM = 40.0, stepM = 5.0,
            cameraHeadingDeg = 4.0)
        for (s in samples) tracker.onSample(s)
        assertEquals(1, tracker.acceptedSegments)
        assertNull(tracker.correctionDeg())
    }

    @Test
    fun `两段一致后给出修正且夹在上下限内`() {
        val tracker = GyroDriftTracker(segmentLengthM = 30.0)
        var t = 1_000L
        repeat(2) {
            val samples = walkSamples(30.0, 120.0, bearingDeg = 0.0, totalM = 40.0, stepM = 5.0,
                cameraHeadingDeg = 6.0, startMillis = t)
            for (s in samples) tracker.onSample(s)
            // 中间站一会儿，强制断开两段
            val stop = samples.last()
            tracker.onSample(stop.copy(timeMillis = stop.timeMillis + 1000L, speedMps = 0.0))
            t = stop.timeMillis + 3000L
        }
        assertEquals(2, tracker.acceptedSegments)
        assertEquals(6.0, tracker.correctionDeg()!!, 0.5)
    }

    @Test
    fun `修正量被夹到上限`() {
        val tracker = GyroDriftTracker(segmentLengthM = 30.0)
        var t = 1_000L
        repeat(2) {
            // 相机报 25°：仍在 30° 闸门内，但超过 8° 的自动修正上限
            val samples = walkSamples(30.0, 120.0, bearingDeg = 0.0, totalM = 40.0, stepM = 5.0,
                cameraHeadingDeg = 25.0, startMillis = t)
            for (s in samples) tracker.onSample(s)
            val stop = samples.last()
            tracker.onSample(stop.copy(timeMillis = stop.timeMillis + 1000L, speedMps = 0.0))
            t = stop.timeMillis + 3000L
        }
        assertEquals(2, tracker.acceptedSegments)
        assertEquals(GyroDriftTracker.MAX_CORRECTION_DEG, tracker.correctionDeg()!!, 1e-9)
        // 未夹取的原始值仍可查（日志对照用）
        assertEquals(25.0, tracker.rawCorrectionDeg()!!, 1.0)
    }

    @Test
    fun `reset 清空历史与当前段`() {
        val tracker = GyroDriftTracker(segmentLengthM = 30.0)
        val samples = walkSamples(30.0, 120.0, bearingDeg = 0.0, totalM = 40.0, stepM = 5.0,
            cameraHeadingDeg = 4.0)
        for (s in samples) tracker.onSample(s)
        assertEquals(1, tracker.acceptedSegments)
        tracker.reset()
        assertEquals(0, tracker.acceptedSegments)
        assertEquals(0, tracker.segmentCount)
        assertNull(tracker.correctionDeg())
        assertNull(tracker.lastReport)
        assertEquals(0.0, tracker.currentSegmentMeters, 1e-9)
    }

    @Test
    fun `停下且段不够长时整段作废`() {
        val tracker = GyroDriftTracker(segmentLengthM = 100.0)
        // 只走 8m（< MIN_LENGTH_M 20m）然后停下
        val samples = walkSamples(30.0, 120.0, bearingDeg = 0.0, totalM = 8.0, stepM = 2.0,
            cameraHeadingDeg = 3.0)
        for (s in samples) tracker.onSample(s)
        val stop = samples.last()
        tracker.onSample(stop.copy(timeMillis = stop.timeMillis + 1000L, speedMps = 0.0))
        assertEquals(0, tracker.segmentCount)
        assertEquals(0.0, tracker.currentSegmentMeters, 1e-9)
    }

    @Test
    fun `非法输入被忽略`() {
        val tracker = GyroDriftTracker()
        assertNull(
            tracker.onSample(
                GyroDriftTracker.Sample(Double.NaN, 120.0, 1L, 2.0, 0.0)
            )
        )
        assertNull(
            tracker.onSample(
                GyroDriftTracker.Sample(30.0, 120.0, 1L, 2.0, Double.NaN)
            )
        )
        assertEquals(0, tracker.segmentCount)
    }
}
