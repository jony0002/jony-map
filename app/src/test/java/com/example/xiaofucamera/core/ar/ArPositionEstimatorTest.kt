package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 位置估计器（任务 7 / 7.2 + 7.4）。
 *
 * ## 这些用例在钉什么
 *
 * 1. **零回归**：原点未设定时逐位透传（否则不设原点的现场会莫名变样）；
 * 2. **死区**：静止时 ±2m 内的噪声不许移动位置（这是"站着看读数不漂"的唯一来源）；
 * 3. **速率**：超出死区也只按 0.05m/s 挪（否则噪声照样一步到位）；
 * 4. **门控**：>8m 冻结、5~8m 降权；
 * 5. **不滞后**：步行时位移全额跟随（这条最容易写错成 EMA，见类注释的取舍）；
 * 6. **平移立刻生效**：按一下旋钮必须立刻看到线动；
 * 7. **snap 标记**：1.2m 的更新在静止时必须打出 `位置`（任务 7.0 的真机复核口径）。
 */
class ArPositionEstimatorTest {

    private val origin = ArOrigin(lonDeg = 121.0, latDeg = 31.0, altM = 10.0)

    private fun ll(eastM: Double, northM: Double): DoubleArray =
        GeoMath.offsetMeters(origin.lonDeg, origin.latDeg, eastM, northM)

    /** 输出位置离原点的水平距离（米）——比直接比经纬度更好读。 */
    private fun distFromOrigin(out: ArPositionOutput): Double =
        GeoMath.horizontalDistanceMeters(origin.lonDeg, origin.latDeg, out.lonDeg, out.latDeg)

    private fun estimator() = ArPositionEstimator()

    private fun ArPositionEstimator.feed(
        eastM: Double,
        northM: Double,
        accuracyM: Double = 3.0,
        speedMps: Double? = 0.0,
        dtSec: Double = 1.0,
        shiftEastM: Double = 0.0,
        shiftNorthM: Double = 0.0,
        mode: PositionLockMode = PositionLockMode.HYBRID,
        withOrigin: Boolean = true
    ): ArPositionOutput {
        val p = ll(eastM, northM)
        return update(
            rawLonDeg = p[0],
            rawLatDeg = p[1],
            accuracyM = accuracyM,
            speedMps = speedMps,
            dtSec = dtSec,
            origin = if (withOrigin) origin else null,
            shiftEastM = shiftEastM,
            shiftNorthM = shiftNorthM,
            mode = mode
        )
    }

    // ---------------------------------------------------------------- 零回归

    @Test
    fun `原点未设定时逐位透传且门控为旁路`() {
        val est = estimator()
        val p = ll(3.0, -2.0)
        val out = est.feed(3.0, -2.0, withOrigin = false)
        assertEquals(GateState.BYPASS, out.gate)
        assertEquals(p[0], out.lonDeg, 0.0)
        assertEquals(p[1], out.latDeg, 0.0)
        assertEquals(0.0, out.stepM, 0.0)
        assertFalse(out.moving)
    }

    @Test
    fun `原点未设定时判定速度仍然有值`() {
        // v0.3.1 回归：任务 7.5b 冒烟发现原点未设时 speed_mps 整列为空
        // （270/270）。"未设原点"是外业最常见状态，等于新列在真实场景里没有数据。
        val est = estimator()
        val first = est.feed(0.0, 0.0, withOrigin = false)
        // 任务 7.6：首帧没有上一帧可差分（diff=NaN），但 doppler 不依赖上一帧
        // —— 判定输入 = doppler 默认 0.0，不再是空列
        assertTrue("首帧差分应不可判", first.diffSpeedMps.isNaN())
        assertEquals("首帧 doppler 可判（feed 默认 0）", 0.0, first.gpsSpeedMps, 1e-9)

        val second = est.feed(1.0, 0.0, withOrigin = false)
        assertEquals("1 米 / 1 秒", 1.0, second.gpsSpeedMps, 0.02)
    }

    @Test
    fun `原点未设定时速度不改变逐位透传`() {
        val est = estimator()
        est.feed(0.0, 0.0, withOrigin = false)
        val p = ll(4.0, -3.0)
        val out = est.feed(4.0, -3.0, withOrigin = false)
        assertEquals(GateState.BYPASS, out.gate)
        assertEquals("位置必须仍逐位等于原始 GPS", p[0], out.lonDeg, 0.0)
        assertEquals(p[1], out.latDeg, 0.0)
        assertEquals(0.0, out.stepM, 0.0)
        assertFalse(out.moving)
        assertEquals("但速度列要有值", 5.0, out.gpsSpeedMps, 0.05)
    }

    @Test
    fun `原点丢失后差分基准不丢`() {
        // 原点有效 → 突然为 null（每帧都会 reset()，reset 会清差分基准）。
        // 若基准没补回，之后每帧速度都是空，CSV 又变成整列无值。
        val est = estimator()
        est.feed(0.0, 0.0)
        est.feed(1.0, 0.0)
        val lost = est.feed(2.0, 0.0, withOrigin = false)
        assertEquals("原点丢失这一帧就该有速度", 1.0, lost.gpsSpeedMps, 0.02)
        val next = est.feed(3.0, 0.0, withOrigin = false)
        assertEquals("下一帧仍要能算", 1.0, next.gpsSpeedMps, 0.02)
    }

    @Test
    fun `首帧直接采纳当前位置`() {
        val est = estimator()
        val out = est.feed(5.0, 3.0)
        assertEquals(GateState.NORMAL, out.gate)
        assertEquals(kotlin.math.hypot(5.0, 3.0), distFromOrigin(out), 0.02)
    }

    // ---------------------------------------------------------------- 死区与速率

    @Test
    fun `静止确认后死区内的噪声不移动位置`() {
        val est = estimator()
        // 先攒够两帧速度样本把"静止"确认下来（任务 7.5 两帧确认，比单帧晚一帧）
        est.feed(0.0, 0.0) // 首帧采纳
        est.feed(0.0, 0.0) // 速度样本 1：0.0
        val confirmed = est.feed(0.0, 0.0) // 速度样本 2：确认静止
        assertFalse("连续两帧 0 m-s 应判静止", confirmed.moving)

        // 之后每帧偏 5cm（0.05 m-s < 0.1 阈值，仍是静止；也远小于死区 2m）
        for ((e, n) in listOf(0.05 to 0.0, -0.05 to 0.0, 0.03 to 0.03, -0.03 to -0.03)) {
            val out = est.feed(e, n)
            assertFalse("0.05 m-s 应保持静止", out.moving)
            assertEquals("死区内不该动", 0.0, out.stepM, 1e-9)
        }
        assertEquals("位置应仍在原点", 0.0, distFromOrigin(est.feed(0.05, 0.0)), 0.05)
    }

    @Test
    fun `位置差分三米每秒被判运动并全额跟随`() {
        // ⚠️ 这不是"期望行为"，是本批口径变化的**直接后果**，用测试钉住便于对账：
        // 平台 speed 说 0（GPS 芯片认为没动），但原始 GPS 位置跳了 3m。
        // 新口径（任务 7.5）以位置差分为准 → 3 m-s → 判运动 → 位置全额跟随 3m。
        // 旧口径（0.3 单帧 + 平台 speed）会判静止、把位置冻住。
        // 两条口径对"静止时 GPS 漂 3m"的处理完全相反，报告 §7.5-冲突 有量化对照。
        val est = estimator()
        est.feed(0.0, 0.0)
        val out = est.feed(3.0, 0.0, speedMps = 0.0)
        assertTrue("位置差分 3 m-s 必须判运动", out.moving)
        assertEquals("判定输入是位置差分，不是平台的 0", 3.0, out.gpsSpeedMps, 0.02)
        assertEquals("运动通道无死区，位移全额跟随", 3.0, distFromOrigin(out), 0.05)
    }

    @Test
    fun `静止确认后超出死区按每秒零点零五米修正`() {
        val est = estimator()
        // 造"静止 + 大残差"的物理场景：锁线走开 5m（位置不动），停稳后切回跟随。
        // 这是新口径下唯一还能同时成立"静止"与"残差 > 死区"的组合——
        // 若直接喂一帧 5m 跳变，位置差分 5 m-s 会判运动，残差被跟随通道吃掉。
        est.feed(0.0, 0.0, mode = PositionLockMode.STAY) // 首帧
        est.feed(5.0, 0.0, mode = PositionLockMode.STAY) // 走 5m：速度 5 → 运动，但锁线不动
        est.feed(5.0, 0.0, mode = PositionLockMode.STAY) // 停：速度样本 1 = 0
        val settled = est.feed(5.0, 0.0, mode = PositionLockMode.HYBRID) // 确认静止 + 切回
        assertFalse(settled.moving)
        // 残差 5m > 死区 2m；alpha=dt-T=1-3.0，want=1.67m，但速率上限 0.05m-s × 1s
        assertEquals(0.05, settled.stepM, 1e-6)
        assertEquals(4.95, settled.residualM, 0.02)
        // 连续 10 帧只挪 0.5m（这正是验收①"30 秒 ≤0.5m"的来源）
        var last = settled
        repeat(9) { last = est.feed(5.0, 0.0, mode = PositionLockMode.HYBRID) }
        assertTrue("10 秒累计不超过 0.5m，实际 ${distFromOrigin(last)}", distFromOrigin(last) <= 0.52)
    }

    @Test
    fun `定位断档超过五秒不算差分速度`() {
        val est = estimator()
        est.feed(0.0, 0.0)
        // 断档 10s 后恢复：位移 3m / 10s = 0.3 m-s，会把"走了一段"稀释成"慢走"，
        // 所以差分直接判"本帧不可判"。
        // 任务 7.6：判定源是 doppler（不依赖上一帧），断档不影响它；
        // 但差分必须仍是 NaN —— 否则断档后的大位移会被稀释成假慢走。
        val out = est.feed(3.0, 0.0, dtSec = 10.0)
        assertTrue("差分速度应不可判", out.diffSpeedMps.isNaN())
        assertEquals("doppler 仍可用（feed 默认 0）", 0.0, out.dopplerSpeedMps, 1e-9)
    }

    @Test
    fun `MapRange 两端夹紧且上限为三秒`() {
        // 参考实现原值是 (0.6, 3.0, 2.0, 0.0)，本批按任务书放大到 3.0：
        // 我们是 ±3m 不是 cm 级，需要更强的平滑
        assertEquals(3.0, ArPositionEstimator.mapRange(0.0, 0.6, 3.0, 3.0, 0.0), 1e-9)
        assertEquals(3.0, ArPositionEstimator.mapRange(0.6, 0.6, 3.0, 3.0, 0.0), 1e-9)
        assertEquals(1.5, ArPositionEstimator.mapRange(1.8, 0.6, 3.0, 3.0, 0.0), 1e-9)
        assertEquals(0.0, ArPositionEstimator.mapRange(3.0, 0.6, 3.0, 3.0, 0.0), 1e-9)
        // 两端夹紧，不外推（参考实现 MapRange 的语义）
        assertEquals(3.0, ArPositionEstimator.mapRange(-1.0, 0.6, 3.0, 3.0, 0.0), 1e-9)
        assertEquals(0.0, ArPositionEstimator.mapRange(9.0, 0.6, 3.0, 3.0, 0.0), 1e-9)
    }

    // ---------------------------------------------------------------- 门控

    @Test
    fun `精度超过八米冻结`() {
        val est = estimator()
        est.feed(0.0, 0.0)
        val out = est.feed(4.0, 0.0, accuracyM = 12.0)
        assertEquals(GateState.FROZEN, out.gate)
        assertEquals(0.0, out.stepM, 1e-9)
        assertEquals(0.0, distFromOrigin(out), 0.05)
    }

    @Test
    fun `五到八米之间按比例降权`() {
        val est = estimator()
        est.feed(0.0, 0.0)
        val out = est.feed(3.0, 0.0, accuracyM = 6.5)
        assertEquals(GateState.DOWNWEIGHT, out.gate)
        // 权重是连续量而不是硬门限：5m→1.0、6.5m→0.5、8m→0.0
        assertEquals(1.0, ArPositionEstimator.weightForTest(GateState.DOWNWEIGHT, 5.0), 1e-9)
        assertEquals(0.5, ArPositionEstimator.weightForTest(GateState.DOWNWEIGHT, 6.5), 1e-9)
        assertEquals(0.0, ArPositionEstimator.weightForTest(GateState.DOWNWEIGHT, 8.0), 1e-9)
        assertEquals(1.0, ArPositionEstimator.weightForTest(GateState.NORMAL, 3.0), 1e-9)
    }

    @Test
    fun `精度未知按正常处理而不是冻结`() {
        val est = estimator()
        est.feed(0.0, 0.0)
        val out = est.feed(3.0, 0.0, accuracyM = Double.NaN)
        assertEquals(GateState.UNKNOWN, out.gate)
        // 未冻结 → 位置照常跟随（对比 `精度超过八米冻结` 里同样的 4m 跳变留在原地）
        assertEquals("UNKNOWN 不该像 FROZEN 那样挡住位置", 3.0, distFromOrigin(out), 0.05)
    }

    // ---------------------------------------------------------------- 跟随与锁线

    @Test
    fun `步行时位移全额跟随不滞后`() {
        val est = estimator()
        est.feed(0.0, 0.0, speedMps = 1.4)
        // 每帧东移 1.4m（1Hz × 1.4m/s）：位置必须同步到 1.4 / 2.8 / 4.2
        for (i in 1..3) {
            val out = est.feed(1.4 * i, 0.0, speedMps = 1.4)
            assertEquals("第 $i 帧应零滞后", 1.4 * i, distFromOrigin(out), 0.03)
            assertTrue("残差应≈0，实际 ${out.residualM}", out.residualM < 0.05)
        }
    }

    @Test
    fun `锁线模式位置完全不动`() {
        val est = estimator()
        est.feed(0.0, 0.0)
        val out = est.feed(8.0, 0.0, speedMps = 1.4, mode = PositionLockMode.STAY)
        assertEquals(0.0, distFromOrigin(out), 0.03)
        assertEquals(0.0, out.stepM, 1e-9)
        assertTrue("残差要如实记录，现场据此知道锁住了多少", out.residualM > 7.9)
    }

    @Test
    fun `原始模式静止也跟随`() {
        val est = estimator()
        est.feed(0.0, 0.0)
        val out = est.feed(2.5, 0.0, speedMps = 0.0, mode = PositionLockMode.ALWAYS)
        assertEquals(2.5, distFromOrigin(out), 0.05)
    }

    // ---------------------------------------------------------------- 平移与 snap

    @Test
    fun `手动平移立刻生效`() {
        val est = estimator()
        est.feed(0.0, 0.0)
        // 原始 GPS 没变，但相机被推了 1.2m 东 → 位置必须立刻跟着走 1.2m
        val out = est.feed(0.0, 0.0, shiftEastM = 1.2)
        assertEquals(1.2, distFromOrigin(out), 0.03)
    }

    @Test
    fun `静止时一米二的更新打出位置 snap`() {
        val est = estimator()
        est.feed(0.0, 0.0)
        // 任务 7.0 的真机复核口径：站着不动时门槛 = 1.0m，1.2m 必须标记
        val out = est.feed(1.2, 0.0, speedMps = 0.0)
        assertEquals(PositionSnap.POSITION, out.snap)
    }

    @Test
    fun `静止时一米以内的更新不打 snap`() {
        val est = estimator()
        est.feed(0.0, 0.0)
        val out = est.feed(0.8, 0.0, speedMps = 0.0)
        assertEquals(PositionSnap.NONE, out.snap)
    }

    @Test
    fun `步行时 snap 门槛随速度放大`() {
        val est = estimator()
        est.feed(0.0, 0.0, speedMps = 1.4)
        // 1.4m/s × 1s × 3 = 4.2m 门槛：1.4m 的正常步进不该被当成瞬移
        val out = est.feed(1.4, 0.0, speedMps = 1.4)
        assertEquals(PositionSnap.NONE, out.snap)
    }

    // ---------------------------------------------------------------- 状态迁移

    @Test
    fun `重置后回到首帧状态`() {
        val est = estimator()
        est.feed(0.0, 0.0)
        est.feed(5.0, 0.0, speedMps = 1.4)
        est.reset()
        val out = est.feed(2.0, 0.0)
        assertEquals(2.0, distFromOrigin(out), 0.03)
        assertEquals(0.0, out.stepM, 1e-9)
    }

    @Test
    fun `坏帧不污染估计值`() {
        val est = estimator()
        est.feed(3.0, 0.0)
        val out = est.feed(Double.NaN, Double.NaN)
        assertEquals(GateState.BYPASS, out.gate)
        // 再来一个好帧，位置应仍在 3m 附近（没有被 NaN 弄成 0）
        val after = est.feed(3.0, 0.0)
        assertEquals(3.0, distFromOrigin(after), 0.05)
    }
}
