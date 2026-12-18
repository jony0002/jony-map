package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 任务 7.6：判定源换 doppler 后的防御用例。
 *
 * ## 依据（全部来自 7.5b 真机实测，`tem/d31/REPORT.md`）
 *
 * - **爬行位置保持**：S4 段按 ≈0.1 m/s 爬行，doppler 中位 0.115（正中阈值），
 *   而芯片把坐标冻住（差分中位 0.000、非 0 帧仅 2~5%）——
 *   差分源在这个场景结构性失效，doppler 是唯一能看见 0.1 量级运动的源；
 * - **多径尖峰**：r1-S2a 手持静止，doppler 单帧尖到 1.19、差分单帧 13.649 m/s，
 *   位置 0→17.2m 跳；单帧尖峰不许把静止态打回运动；
 * - **恒 0 劣化**：廉价芯片存在 `getSpeed()` 恒返 0 的劣化，
 *   若无旁路会把位置永远冻住——差分作为旁路证据接管。
 *
 * 判定器本体（0.1 m/s 两帧确认）没动，动的是喂给它的速度
 * （见 `ArPositionEstimator.resolveJudgeSpeed` 三条规则）。
 */
class ArPositionEstimatorDopplerTest {

    private val origin = ArOrigin(lonDeg = 121.0, latDeg = 31.0, altM = 10.0)

    private fun ll(eastM: Double, northM: Double): DoubleArray =
        GeoMath.offsetMeters(origin.lonDeg, origin.latDeg, eastM, northM)

    private fun ArPositionEstimator.feed(
        eastM: Double,
        northM: Double,
        dopplerMps: Double?,
        dtSec: Double = 1.0
    ): ArPositionOutput {
        val p = ll(eastM, northM)
        return update(
            rawLonDeg = p[0],
            rawLatDeg = p[1],
            accuracyM = 3.0,
            speedMps = dopplerMps,
            dtSec = dtSec,
            origin = origin,
            shiftEastM = 0.0,
            shiftNorthM = 0.0,
            mode = PositionLockMode.HYBRID
        )
    }

    // ---------------------------------------------------------- 恒 0 劣化防御

    @Test
    fun `doppler恒0劣化时差分旁路接管判运动`() {
        val est = ArPositionEstimator()
        // 首帧：建立差分基准（首帧分支固定 moving=false，不参与判定断言）
        est.feed(0.0, 0.0, dopplerMps = 0.0)
        // 劣化芯片：doppler 恒返 0，但人以 1 m/s 在走（坐标每帧 +1m → 差分 1.0）
        // 规则 3：doppler < 0.05 且差分 ≥ 0.1 → 判 doppler 失效，改用差分
        var lastOut: ArPositionOutput? = null
        for (i in 2..10) {
            val out = est.feed((i - 1) * 1.0, 0.0, dopplerMps = 0.0)
            assertTrue("第 $i 帧：doppler 恒 0 但差分 1.0 ≥ 0.1，必须判运动", out.moving)
            assertEquals("判定输入应等于差分（旁路接管）", 1.0, out.gpsSpeedMps, 0.02)
            assertEquals("doppler 原值应如实记录 0（不伪造）", 0.0, out.dopplerSpeedMps, 1e-9)
            lastOut = out
        }
        // 位置必须跟着走（劣化芯片不能把位置冻在原地）
        val out = lastOut!!
        assertEquals(
            "10 帧 1m/s 后应离原点约 9m（未被冻住）",
            9.0,
            GeoMath.horizontalDistanceMeters(origin.lonDeg, origin.latDeg, out.lonDeg, out.latDeg),
            0.5
        )
    }

    // ---------------------------------------------------------- 爬行回归

    @Test
    fun `爬行时坐标冻结仍判运动`() {
        val est = ArPositionEstimator()
        // 7.5b S4 真机复现：doppler 报 0.1±0.02，坐标被位置保持冻住（差分=0）
        // 序列保证不出现连续两帧 <0.1（0.09/0.08 后面紧跟 ≥0.1 的帧），
        // 所以两帧确认不应把爬行判成静止
        est.feed(0.0, 0.0, dopplerMps = 0.12)  // 首帧：建立基准（首帧分支固定 moving=false）
        val dopplerSeq = listOf(0.09, 0.11, 0.08, 0.12, 0.10, 0.09, 0.13, 0.08, 0.11)
        for ((i, dop) in dopplerSeq.withIndex()) {
            val out = est.feed(0.0, 0.0, dopplerMps = dop)
            assertTrue("第 ${i + 2} 帧 doppler=$dop（≈0.1 爬行）必须判运动", out.moving)
        }
    }

    @Test
    fun `doppler恰等于阈值判运动_严格小于`() {
        val est = ArPositionEstimator()
        est.feed(0.0, 0.0, dopplerMps = 0.0)
        est.feed(0.0, 0.0, dopplerMps = 0.0)
        // 前两帧 0.0 → 已确认静止；第 3 帧 doppler = 0.1（恰在阈值上）
        val out = est.feed(0.0, 0.0, dopplerMps = 0.1)
        assertTrue("0.1 不严格小于 0.1，应判运动", out.moving)
    }

    // ---------------------------------------------------------- 多径尖峰

    @Test
    fun `多径单帧尖峰被吸收不误判运动`() {
        val est = ArPositionEstimator()
        // 先建立静止（两帧 doppler≈0，坐标不动）
        est.feed(0.0, 0.0, dopplerMps = 0.0)
        est.feed(0.0, 0.0, dopplerMps = 0.0)
        val staticOut = est.feed(0.0, 0.0, dopplerMps = 0.0)
        assertTrue("前提：三帧后应已确认静止", !staticOut.moving)
        // 多径尖峰帧：doppler 单帧 13.0（r1-S2a 实测 1~15 量级），坐标仍冻结
        val spikeOut = est.feed(0.0, 0.0, dopplerMps = 13.0)
        assertTrue(
            "单帧尖峰必须被吸收（沿用上一帧判定输入），不许把静止打回运动",
            !spikeOut.moving
        )
        assertEquals("尖峰帧判定输入应沿用上一帧的 0", 0.0, spikeOut.gpsSpeedMps, 1e-9)
        assertEquals("尖峰原值应如实记录（不抹掉）", 13.0, spikeOut.dopplerSpeedMps, 1e-9)
        // 尖峰过后回到 0：静止态保持，确认窗口不被尖峰推进或清掉
        val after = est.feed(0.0, 0.0, dopplerMps = 0.0)
        assertTrue("尖峰过后应保持静止", !after.moving)
    }

    // ---------------------------------------------------------- doppler 缺失兜底

    @Test
    fun `doppler缺失时退化为差分`() {
        val est = ArPositionEstimator()
        est.feed(0.0, 0.0, dopplerMps = null)  // 首帧：建立基准（无差分值可断言）
        // 老机型 hasSpeed()=false → speedMps=null：规则 1，差分兜底
        val out = est.feed(1.0, 0.0, dopplerMps = null)
        assertEquals("判定输入应等于差分", 1.0, out.gpsSpeedMps, 0.02)
        assertEquals("差分旁路列应有值", 1.0, out.diffSpeedMps, 0.02)
        assertTrue("1.0 m/s 应判运动", out.moving)
        assertTrue("doppler 列应标缺失", out.dopplerSpeedMps.isNaN())
    }
}
