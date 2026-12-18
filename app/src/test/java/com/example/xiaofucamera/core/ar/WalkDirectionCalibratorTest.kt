package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * 行走方向校准（D2）单测——**纯 JVM，无 Android、无真机**。
 *
 * ## 四类轨迹（用户批复的验收口径）
 *
 * | 用例 | 轨迹 | 期望 |
 * |---|---|---|
 * | 直线好样本 | 匀速直线 + 亚米级噪声 | 放行，航向误差 < 1.5°，偏移符号正确 |
 * | 停留污染 | 走一半停一半（同一点重复） | 拒（[WalkRejectReason.STOPS]） |
 * | 侧移污染 | 走一半后 90° 横转 | 拒（[WalkRejectReason.SIDE_MOVES]） |
 * | GPS 抖动 | 精度合格但位置大幅跳变 / 精度持续 >10m | 拒（LINEARITY / ACCURACY） |
 *
 * ## 合成轨迹的构造口径
 *
 * 用 [GeoMath.offsetMeters] 从起点按「东 e / 北 n」推经纬度——与投影用的是同一套
 * 椭球数学，所以"造一条正东 20m 的轨迹"在解算侧就是正东 20m，不会因为造数据的近似
 * 把被测代码判成错。
 */
class WalkDirectionCalibratorTest {

    // ------------------------------------------------------------ 四类轨迹

    @Test
    fun `直线好样本_给出解且偏移等于罗盘减行走航向`() {
        val c = WalkDirectionCalibrator()
        // 正东 90° 走 20 点（1s 一个点、1.2m/s → 22.8m）
        feedTrack(c, bearingDeg = 90.0, count = 20)
        // 罗盘比真实行进方向偏大 5° → 需要把环往右拧 5°
        feedCompass(c, 95.0, times = 30)

        val result = c.evaluate()
        assertTrue("应为 Solved，实际 $result", result is WalkCalibrationResult.Solved)
        val solved = result as WalkCalibrationResult.Solved

        assertEquals(90.0, solved.report.walkBearingDeg, 1.5)
        assertEquals(95.0, solved.report.compassBearingDeg, 0.01)
        assertEquals(5.0, solved.solution.headingDeg, 1.5)
        assertEquals(CalibrationSource.WALK_SOLVE, solved.solution.source)
        assertEquals(20, solved.solution.sampleCount)
        assertTrue("σ 应很小，实际 ${solved.solution.sigmaDeg}", solved.solution.sigmaDeg < 2.0)
        assertTrue("可信度应偏高，实际 ${solved.solution.confidence}", solved.solution.confidence > 0.8)
    }

    @Test
    fun `停留污染_走一半停一半_拒绝为STOPS`() {
        val c = WalkDirectionCalibrator()
        // 前 10 点正常走，后 10 点原地不动（同一点重复，时刻照常前进）
        val moving = track(bearingDeg = 0.0, count = 10)
        val last = moving.last()
        val stay = List(10) { last.copy(timeMillis = last.timeMillis + (it + 1) * 1_000L) }
        (moving + stay).forEach { c.addFix(it) }
        feedCompass(c, 0.0)

        val result = c.evaluate()
        assertTrue("应被拒，实际 $result", result is WalkCalibrationResult.Rejected)
        val rejected = result as WalkCalibrationResult.Rejected
        assertEquals(WalkRejectReason.STOPS, rejected.reason)
        assertTrue(
            "停留占比应 > 20%，实际 ${rejected.report.stayFraction}",
            rejected.report.stayFraction > WalkDirectionCalibrator.STAY_FRACTION_MAX
        )
        // 净位移够、直线度也够——说明它确实是被"停留"这一道闸门挡下的，不是别的
        assertTrue(rejected.report.netDisplacementMeters > 8.0)
    }

    @Test
    fun `侧移污染_走一半后九十度横转_拒绝为SIDE_MOVES`() {
        val c = WalkDirectionCalibrator()
        // 正北走 10 点，然后正东走 10 点（典型的"横着挪过去"）
        val northLeg = track(bearingDeg = 0.0, count = 10)
        val corner = northLeg.last()
        // 第二段从拐点起走：时刻接着上一段（否则时间倒流，窗口算不出来），
        // 丢掉与拐点重合的第 0 个点（否则会凭空多出一段"静止"）
        val eastLeg = track(
            bearingDeg = 90.0,
            count = 11,
            originLat = corner.latDeg,
            originLon = corner.lonDeg,
            timeOffsetPoints = 10
        ).drop(1)
        (northLeg + eastLeg).forEach { c.addFix(it) }
        feedCompass(c, 0.0)

        val result = c.evaluate()
        assertTrue("应被拒，实际 $result", result is WalkCalibrationResult.Rejected)
        val rejected = result as WalkCalibrationResult.Rejected
        assertEquals(WalkRejectReason.SIDE_MOVES, rejected.reason)
        assertTrue("侧移闸门应可评估", rejected.report.sideMoveEvaluable)
        assertTrue(
            "侧移占比应 > 30%，实际 ${rejected.report.sideMoveFraction}",
            rejected.report.sideMoveFraction > WalkDirectionCalibrator.SIDE_FRACTION_MAX
        )
    }

    @Test
    fun `GPS抖动_精度合格但位置大幅跳变_拒绝为LINEARITY`() {
        val c = WalkDirectionCalibrator()
        // 位置噪声 ±20m（精度却报 3m）：不是"走歪"，是轨迹本身不可用
        val fixes = track(
            bearingDeg = 90.0,
            count = 20,
            accuracyM = 3.0,
            noiseM = 20.0
        )
        fixes.forEach { c.addFix(it) }
        feedCompass(c, 90.0)

        val result = c.evaluate()
        assertTrue("应被拒，实际 $result", result is WalkCalibrationResult.Rejected)
        val rejected = result as WalkCalibrationResult.Rejected
        // 可能先被侧移闸门挡（噪声把长弦方向也带偏了），两者都算"抖动导致不可用"；
        // 但绝不能放行
        assertTrue(
            "抖动应被质量闸门挡下，实际 ${rejected.reason}",
            rejected.reason == WalkRejectReason.LINEARITY ||
                rejected.reason == WalkRejectReason.SIDE_MOVES ||
                rejected.reason == WalkRejectReason.LOW_CONFIDENCE
        )
        assertTrue("残差应超限，实际 ${rejected.report.rmsMeters}", rejected.report.rmsMeters > 5.0)
    }

    @Test
    fun `GPS抖动_精度持续差于十米_拒绝为ACCURACY`() {
        val c = WalkDirectionCalibrator()
        val fixes = track(bearingDeg = 90.0, count = 20, accuracyM = 15.0)
        fixes.forEach { c.addFix(it) }
        feedCompass(c, 90.0)

        val result = c.evaluate()
        assertTrue("应被拒，实际 $result", result is WalkCalibrationResult.Rejected)
        val rejected = result as WalkCalibrationResult.Rejected
        assertEquals(WalkRejectReason.ACCURACY, rejected.reason)
        assertEquals(20, rejected.report.droppedByAccuracy)
        assertEquals(0, rejected.report.acceptedFixes)
    }

    @Test
    fun `好坏点混合_好点凑不够二十个_拒绝为ACCURACY`() {
        val c = WalkDirectionCalibrator()
        // 10 个好点 + 10 个坏点：剔掉的与留下的相等 → 判"持续差"而不是"样本少"
        track(bearingDeg = 90.0, count = 10).forEach { c.addFix(it) }
        track(bearingDeg = 90.0, count = 10, accuracyM = 12.0).forEach { c.addFix(it) }
        feedCompass(c, 90.0)

        val rejected = c.evaluate() as WalkCalibrationResult.Rejected
        assertEquals(WalkRejectReason.ACCURACY, rejected.reason)
        assertEquals(10, rejected.report.acceptedFixes)
        assertEquals(10, rejected.report.droppedByAccuracy)
    }

    // ------------------------------------------------------------ 收敛与拒绝路径

    @Test
    fun `收敛判据_样本翻倍后sigma按一比根号二下降`() {
        val sigma20 = solveSigma(count = 20)
        val sigma40 = solveSigma(count = 40)
        assertTrue("σ 应随样本增加而下降：$sigma20 → $sigma40", sigma40 < sigma20)
        // 理论上 ×(1/√2)≈0.707；给到 0.85 的宽容带，只钉"确实在收敛"
        assertTrue(
            "σ 下降幅度应接近 1/√n，实际 ${sigma40 / sigma20}",
            sigma40 / sigma20 < 0.85
        )
    }

    @Test
    fun `样本不足_拒绝为TOO_FEW_SAMPLES`() {
        val c = WalkDirectionCalibrator()
        track(bearingDeg = 90.0, count = 10).forEach { c.addFix(it) }
        feedCompass(c, 90.0)
        val rejected = c.evaluate() as WalkCalibrationResult.Rejected
        assertEquals(WalkRejectReason.TOO_FEW_SAMPLES, rejected.reason)
    }

    @Test
    fun `采样太密_样本够但时间窗没走满_拒绝为WINDOW_NOT_FULL`() {
        val c = WalkDirectionCalibrator()
        // 20 个点挤在 5 秒里（250ms 一个）：点数够、时间跨度不够
        track(bearingDeg = 90.0, count = 20, intervalMs = 250L).forEach { c.addFix(it) }
        feedCompass(c, 90.0)
        val rejected = c.evaluate() as WalkCalibrationResult.Rejected
        assertEquals(WalkRejectReason.WINDOW_NOT_FULL, rejected.reason)
        assertTrue(rejected.report.windowMillis < WalkDirectionCalibrator.WINDOW_MILLIS)
    }

    @Test
    fun `净位移不足_拒绝为DISPLACEMENT`() {
        val c = WalkDirectionCalibrator()
        // 20 个点只挪了 3m（0.15m/s）：点数与时长都够，但方向不可分辨
        track(bearingDeg = 90.0, count = 20, speedMps = 0.15).forEach { c.addFix(it) }
        feedCompass(c, 90.0)
        val rejected = c.evaluate() as WalkCalibrationResult.Rejected
        assertEquals(WalkRejectReason.DISPLACEMENT, rejected.reason)
        assertTrue(rejected.report.netDisplacementMeters < 8.0)
    }

    @Test
    fun `没有罗盘样本_拒绝为NO_COMPASS`() {
        val c = WalkDirectionCalibrator()
        track(bearingDeg = 90.0, count = 20).forEach { c.addFix(it) }
        // 刻意不喂罗盘
        val rejected = c.evaluate() as WalkCalibrationResult.Rejected
        assertEquals(WalkRejectReason.NO_COMPASS, rejected.reason)
        assertEquals(0, rejected.report.compassSamples)
    }

    @Test
    fun `一个点都没有_拒绝为NO_FIX`() {
        val c = WalkDirectionCalibrator()
        val rejected = c.evaluate() as WalkCalibrationResult.Rejected
        assertEquals(WalkRejectReason.NO_FIX, rejected.reason)
    }

    @Test
    fun `原地不动_被停留闸门挡下而不是给出一个假航向`() {
        val c = WalkDirectionCalibrator()
        // 同一点喂 25 次
        val p = track(bearingDeg = 0.0, count = 1).first()
        repeat(25) { c.addFix(p.copy(timeMillis = p.timeMillis + it * 1000L)) }
        feedCompass(c, 0.0)
        val rejected = c.evaluate() as WalkCalibrationResult.Rejected
        // 净位移 0 → 先被 DISPLACEMENT 挡（在 STOPS 之前），两条都算"不给出解"
        assertTrue(
            "原地不动必须拒绝，实际 ${rejected.reason}",
            rejected.reason == WalkRejectReason.DISPLACEMENT || rejected.reason == WalkRejectReason.STOPS
        )
    }

    // ------------------------------------------------------------ 细节口径

    @Test
    fun `方位角跨越零度_偏移按最短弧计算`() {
        val c = WalkDirectionCalibrator()
        // 真实行进 358°（近正北），罗盘读 2° → 差 +4°，而不是 −356°
        feedTrack(c, bearingDeg = 358.0, count = 20)
        feedCompass(c, 2.0)
        val solved = c.evaluate() as WalkCalibrationResult.Solved
        assertEquals(4.0, solved.solution.headingDeg, 1.5)
        assertTrue("必须在 ±180 内", abs(solved.solution.headingDeg) <= 180.0)
    }

    @Test
    fun `精度未知的点放行_但按最差精度参与弦长估算`() {
        val c = WalkDirectionCalibrator()
        // accuracy = 0 表示设备未提供：不能当成完美定位，也不该直接剔除
        track(bearingDeg = 90.0, count = 20, accuracyM = 0.0).forEach { c.addFix(it) }
        feedCompass(c, 90.0)
        val solved = c.evaluate() as WalkCalibrationResult.Solved
        assertEquals(20, solved.solution.sampleCount)
        // 按 10m 精度算弦长门槛 → 需要 40m 弦，走 22.8m 根本给不出 → 闸门不可评估
        assertFalse(solved.report.sideMoveEvaluable)
    }

    @Test
    fun `重复时刻的点被去重前的调用方过滤_校准器按样本数如实计数`() {
        val c = WalkDirectionCalibrator()
        val fixes = track(bearingDeg = 90.0, count = 20)
        fixes.forEach { c.addFix(it) }
        assertEquals(20, c.sampleCount)
        assertEquals(19_000L, c.elapsedMillis())
        assertTrue(c.isReady())
    }

    @Test
    fun `进度报告的门槛与闸门同源`() {
        val c = WalkDirectionCalibrator()
        track(bearingDeg = 90.0, count = 20).forEach { c.addFix(it) }
        val p = c.progress()
        assertEquals(20, p.samples)
        assertEquals(WalkDirectionCalibrator.MIN_SAMPLES, p.requiredSamples)
        // 1s 采样 → 窗口 = (20−1)×1s = 19s（不是 15s，也不是 20s）
        assertEquals(19_000L, p.requiredWindowMillis)
        assertTrue(p.ready)
        assertTrue(p.walkedMeters > 20.0)
    }

    @Test
    fun `reset后一切归零`() {
        val c = WalkDirectionCalibrator()
        track(bearingDeg = 90.0, count = 20).forEach { c.addFix(it) }
        feedCompass(c, 90.0)
        c.reset()
        assertEquals(0, c.sampleCount)
        assertEquals(0, c.compassSampleCount)
        assertEquals(WalkRejectReason.NO_FIX, (c.evaluate() as WalkCalibrationResult.Rejected).reason)
    }

    @Test
    fun `应用解用三十度范围而人工步进器仍是十度`() {
        // D2 补全批改口径：走线解是测量值（有 σ 背书），不能用人工微调的 ±10° 去夹。
        // 旧口径会把 23.4° 夹成 10°，现场症状正是"点了应用、画面仍差几度"。
        assertEquals(23.4, ArCalibrationOffset().withHeading(23.4).headingDeg, 1e-9)
        // 超出 30 仍兜底夹取：>30° 更可能是基准错了（手机没朝行进方向 / 解算方向反了）
        assertEquals(30.0, ArCalibrationOffset().withHeading(45.0).headingDeg, 1e-9)
        assertEquals(-30.0, ArCalibrationOffset().withHeading(-45.0).headingDeg, 1e-9)
        // 量化与步进器同一口径：0.1° 定点，不是 23.400000000000002
        assertEquals(2.3, ArCalibrationOffset().withHeading(2.34).headingDeg, 1e-9)
        assertEquals(0.0, ArCalibrationOffset().withHeading(Double.NaN).headingDeg, 1e-9)
        // 人工步进器的边界不许被这次改动带跑
        assertEquals(10.0, ArCalibrationOffset().stepHeading(200).headingDeg, 1e-9)
        assertEquals(-10.0, ArCalibrationOffset().stepHeading(-200).headingDeg, 1e-9)
    }

    // ------------------------------------------------------------ 合成轨迹

    /**
     * 造一条直线轨迹。
     *
     * @param bearingDeg 行进方向（度，真北 0 顺时针）
     * @param count 点数
     * @param intervalMs 采样间隔
     * @param speedMps 速度（米/秒）
     * @param accuracyM 上报精度；0 = 设备未提供
     * @param noiseM 位置噪声幅度（米，**只加在横向**——纵向噪声不改变航向，
     *   横向噪声才是真正干扰方向估计的那一项；用确定性正弦，不用随机数，测试必须可复现）
     * @param timeOffsetPoints 时刻偏移（点数为单位）：接在上一段后面时用，避免时间倒流
     */
    private fun track(
        bearingDeg: Double,
        count: Int,
        intervalMs: Long = 1_000L,
        speedMps: Double = 1.2,
        accuracyM: Double = 2.0,
        noiseM: Double = 0.4,
        originLat: Double = 30.0,
        originLon: Double = 114.0,
        timeOffsetPoints: Int = 0
    ): List<WalkFix> {
        val rad = Math.toRadians(bearingDeg)
        // 横向单位向量（行进方向的右手侧）：forward=(sin b, cos b) → lateral=(cos b, −sin b)
        val lateralE = cos(rad)
        val lateralN = -sin(rad)
        val baseTime = 1_700_000_000_000L
        return (0 until count).map { i ->
            val d = speedMps * i * (intervalMs / 1000.0)
            val noise = if (noiseM > 0.0) noiseM * sin(i * 2.399963) else 0.0
            val east = d * sin(rad) + noise * lateralE
            val north = d * cos(rad) + noise * lateralN
            val lonLat = GeoMath.offsetMeters(originLon, originLat, east, north)
            WalkFix(
                latDeg = lonLat[1],
                lonDeg = lonLat[0],
                accuracyM = accuracyM,
                timeMillis = baseTime + (i + timeOffsetPoints) * intervalMs
            )
        }
    }

    private fun feedTrack(c: WalkDirectionCalibrator, bearingDeg: Double, count: Int) {
        track(bearingDeg = bearingDeg, count = count).forEach { c.addFix(it) }
    }

    /** 喂 [times] 个同一航向的罗盘样本（圆均值应等于该值）。 */
    private fun feedCompass(c: WalkDirectionCalibrator, trueAzimuthDeg: Double, times: Int = 20) {
        repeat(times) { c.addCompassBearing(trueAzimuthDeg) }
    }

    private fun solveSigma(count: Int): Double {
        // ⚠️ 必须把 minSamples 也设成 count：默认窗口是「(20−1)×采样间隔」，
        // 40 点的轨迹会被窗口截回 20 点，那样测的就不是"样本翻倍"而是同一份数据。
        val c = WalkDirectionCalibrator(minSamples = count)
        track(bearingDeg = 90.0, count = count, noiseM = 2.0).forEach { c.addFix(it) }
        feedCompass(c, 90.0)
        val result = c.evaluate()
        assertTrue("$count 点应能出解，实际 $result", result is WalkCalibrationResult.Solved)
        val sigma = (result as WalkCalibrationResult.Solved).solution.sigmaDeg
        assertTrue("σ 应有限，实际 $sigma", sigma.isFinite())
        return sigma
    }
}
