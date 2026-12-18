package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 采集进度与卡死判定（v0.3.4 卡 30% 修复）。
 *
 * ## 现场故障复现
 *
 * 12-07 中午桥上：点「采原点」→ 进度涨到 30% 后**五分钟一动不动**，按钮点不动。
 * 根因两层，这里各钉一条：
 *
 * 1. **进度寄生在数据事件上**：`progress()` 只在"新定位回调"里求值，芯片进入
 *    位置保持后回调不来，进度就停在最后一次算出的值。→ 本类验证 `progress`
 *    是**纯时间函数**，不喂新帧也能被求值。
 * 2. **时间项会越过样本项**：原公式 `max(byTime, byCount*0.8)` 在定时器驱动下，
 *    样本停在 3 个而 `byTime` 一路涨到 1.0 —— 界面显示 100% 却永不完成，
 *    比"冻住"更误导。→ 本类验证样本不增长时进度**封顶在 byCount**。
 *
 * ## 为什么卡死必须"放弃"而不是"到点收口"
 *
 * 20 秒超时收口的前提是样本在增长；只剩 3 个样本时收口，等于把同一个粘滞解
 * 取平均后当原点（误差可达几十米，比不设原点更糟）。所以 [ArOriginCapture.isStalled]
 * 只负责判定"该放弃了"，不负责产出原点。
 */
class ArOriginStallTest {

    private val lon0 = 114.4973868
    private val lat0 = 29.6074961

    /** 精度 4m、速度为 0 的合格静止帧。 */
    private fun feed(cap: ArOriginCapture, nowMillis: Long, lonOffset: Double = 0.0): ArOrigin? =
        cap.onFix(
            lonDeg = lon0 + lonOffset,
            latDeg = lat0,
            altM = 30.0,
            accuracyM = 4.0,
            speedMps = 0.0,
            nowMillis = nowMillis
        )

    @Test
    fun `正常采集过程中不判卡死`() {
        val cap = ArOriginCapture()
        // 1Hz 连喂 5 帧（5 秒，未到 20 秒超时，也不会提前收口）
        for (i in 0 until 5) {
            feed(cap, 1_000L * i)
        }
        assertEquals(5, cap.sampleCount)
        // 刚刚喂过 → 距最近样本 0
        assertEquals(0L, cap.stalledForMillis(4_000L))
        assertFalse(cap.isStalled(4_000L))
    }

    @Test
    fun `五秒无新样本不判卡死_一分钟也不判`() {
        val cap = ArOriginCapture()
        for (i in 0 until 3) feed(cap, 1_000L * i)
        val lastSampleAt = 2_000L
        // 芯片"憋住后一次性补帧"的停顿量级（几十秒）不能算故障
        assertFalse(cap.isStalled(lastSampleAt + 60_000L))
        assertEquals(60_000L, cap.stalledForMillis(lastSampleAt + 60_000L))
    }

    @Test
    fun `超过五分钟无新样本判卡死`() {
        val cap = ArOriginCapture()
        for (i in 0 until 3) feed(cap, 1_000L * i)
        val lastSampleAt = 2_000L
        // 边界：恰好 5 分钟即判（>= 而不是 >）
        assertTrue(
            cap.isStalled(lastSampleAt + ArOriginCapture.STALL_TIMEOUT_MILLIS)
        )
        assertFalse(
            cap.isStalled(lastSampleAt + ArOriginCapture.STALL_TIMEOUT_MILLIS - 1L)
        )
    }

    @Test
    fun `没有样本时不判卡死`() {
        val cap = ArOriginCapture()
        // 一个样本都没收到 = 还没开始采，不是"卡住"
        assertFalse(cap.isStalled(1_000_000L))
        assertEquals(0L, cap.stalledForMillis(1_000_000L))
    }

    @Test
    fun `样本停止增长时进度封顶在样本比例`() {
        val cap = ArOriginCapture()
        for (i in 0 until 3) feed(cap, 1_000L * i) // count = 3, minSamples = 8
        // 只求值、不喂新帧（模拟芯片位置保持）：时间过去 5 分钟
        val p = cap.progress(2_000L + 300_000L)
        val cap3 = 3.0 / ArOriginCapture.MIN_SAMPLES
        assertTrue(
            "进度不能越过样本比例（$cap3），实际 $p —— 越过就意味着界面显示完成但永远不完成",
            p <= cap3 + 1e-9
        )
        assertTrue("进度必须仍在推进（不能倒退到 0），实际 $p", p > 0.0)
    }

    @Test
    fun `七个样本时进度未满`() {
        val cap = ArOriginCapture()
        // 连喂到足够样本（第 8 帧起 byCount = 1.0）
        for (i in 0 until 7) feed(cap, 1_000L * i)
        assertEquals(7, cap.sampleCount)
        // 7 个样本 → byCount = 0.875，进度不该是 1
        assertTrue(cap.progress(6_000L) < 1.0)
    }

    @Test
    fun `卡死后 reset 能回到干净状态`() {
        val cap = ArOriginCapture()
        for (i in 0 until 3) feed(cap, 1_000L * i)
        assertTrue(cap.active)
        cap.reset()
        assertFalse(cap.active)
        assertEquals(0, cap.sampleCount)
        assertEquals(0.0, cap.progress(999_999L), 1e-9)
        assertFalse(cap.isStalled(999_999L))
    }

    /**
     * 精度违例在 v0.3.5 从"整段作废"改为"衰减"（count 减半），所以这里的期望值
     * 由 `0` 变为 `1`（3/2=1）。关键性质没变：**当下不判卡死**——帧还在来，
     * 只是质量差，那是"采集困难"不是"引擎停了"，卡死判定要留给真的没有帧。
     */
    @Test
    fun `精度不达标时衰减_当下不进入卡死判定`() {
        val cap = ArOriginCapture()
        for (i in 0 until 3) feed(cap, 1_000L * i)
        assertEquals(3, cap.sampleCount)
        // 一帧坏精度 → 衰减到 1（v0.3.5：不再清零）
        val done = cap.onFix(
            lonDeg = lon0,
            latDeg = lat0,
            altM = 30.0,
            accuracyM = 30.0, // 超 5m 门
            speedMps = 0.0,
            nowMillis = 3_000L
        )
        assertEquals(null, done)
        assertEquals("衰减到一半（3/2=1），不是清零", 1, cap.sampleCount)
        // 刚发生违例的当下不判卡死（距最近有效样本才 1 秒）
        assertFalse(cap.isStalled(3_000L))
    }
}
