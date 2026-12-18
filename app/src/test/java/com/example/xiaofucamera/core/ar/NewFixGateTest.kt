package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 新解判据（0.8.2-①，12-16 破案产物）。
 *
 * 钉死的口径（12-16 现场机制，`tem/d88/field_1216/`）：
 * - **timeMillis 单调**是唯一判据：GNSS 停产新解后 LocationManager 以 ~2Hz 重投递
 *   两份**冻结缓存解**（A/B 交替，各自 time 不变）——两份都判缓存；
 * - 缓存解若入样，站定采样器会以 spread=0 全票通过把缓存解焊进原点（红线级）；
 * - `timeMillis <= 0`（设备没给时间）按新解放行但**不建立基准**——缺值不能伪装成
 *   确定结论（与 [ColdStartGate] UNKNOWN_AGE 同一纪律）；
 * - 时钟回拨（混合源时间抖动）判缓存：漏一帧真解安全，缓存当新解危险。
 */
class NewFixGateTest {

    @Test
    fun `单调时间戳逐个判新解`() {
        val gate = NewFixGate()
        assertTrue(gate.onFix(1_000L))
        assertTrue(gate.onFix(1_100L))
        assertTrue(gate.onFix(1_200L))
        assertEquals(0, gate.cachedSkip)
    }

    @Test
    fun `同一时间戳重投递判缓存并计数`() {
        val gate = NewFixGate()
        assertTrue(gate.onFix(5_000L))
        assertFalse(gate.onFix(5_000L))
        assertFalse(gate.onFix(5_000L))
        assertEquals(2, gate.cachedSkip)
    }

    @Test
    fun `两份冻结缓存解交替全部判缓存_破案场景`() {
        // 12-16 现场：A=09:44:38.2（acc30.0）与 B=09:48:17.5（acc4.9）以 ~2Hz 交替。
        val gate = NewFixGate()
        val a = 1_734_000_000L + 38_200L
        val b = 1_734_000_000L + 37_500L // B 的 time 冻结在比 A 更早的时刻
        gate.reset()
        assertTrue(gate.onFix(a))     // A 先到一次（任一份先建立基准）
        // 此后 A/B 交替：B 比 A 旧（判缓存），A 与基准相同（判缓存）——振荡期全缓存
        assertFalse(gate.onFix(b))
        assertFalse(gate.onFix(a))
        assertFalse(gate.onFix(b))
        assertFalse(gate.onFix(a))
        assertEquals(4, gate.cachedSkip)
    }

    @Test
    fun `时间回拨判缓存_不更新基准`() {
        val gate = NewFixGate()
        assertTrue(gate.onFix(2_000L))
        assertFalse(gate.onFix(1_500L)) // 回拨：判缓存，基准仍 2000
        assertTrue(gate.onFix(2_100L))  // 前进：新解
        assertEquals(1, gate.cachedSkip)
    }

    @Test
    fun `无时间戳按新解放行且不建立基准`() {
        val gate = NewFixGate()
        assertTrue(gate.onFix(0L))
        assertTrue(gate.onFix(0L))      // 0 不会把基准钉死在 0
        assertTrue(gate.onFix(7_000L))  // 之后正常时间仍能成为新解
        assertEquals(0, gate.cachedSkip)
    }

    @Test
    fun `reset 清基准与计数`() {
        val gate = NewFixGate()
        assertTrue(gate.onFix(1_000L))
        assertFalse(gate.onFix(1_000L))
        assertEquals(1, gate.cachedSkip)
        gate.reset()
        assertEquals(0, gate.cachedSkip)
        assertTrue(gate.onFix(1_000L)) // reset 后同一时间戳重新算新解
    }
}
