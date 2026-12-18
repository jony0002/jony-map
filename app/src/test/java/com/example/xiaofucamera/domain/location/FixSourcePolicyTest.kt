package com.example.xiaofucamera.domain.location

import com.example.xiaofucamera.core.ar.ArOriginGate
import com.example.xiaofucamera.domain.model.GeoFix
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 0.8.7 数据卫生 G2/G3（R44）——provider/降级/新鲜度唯一策略的关系单测。
 *
 * 钉住的口径（12-17 外业 `tem/d93/` 事故）：
 * - GPS 可用（主解新鲜）时 NETWORK 绝不混入；
 * - 无新鲜主解时 NETWORK 只能以 degraded=true 进入；
 * - PASSIVE/未知 provider 一律不进流；
 * - 解龄未知不算新鲜；30s 是唯一上限且与 ArOriginGate 同源。
 */
class FixSourcePolicyTest {

    private fun gps(degraded: Boolean = false) = GeoFix(
        latitude = 29.6054,
        longitude = 114.4850,
        accuracyMeters = 4.9f,
        timeMillis = 1_000L,
        provider = "gps",
        degraded = degraded
    )

    private fun network() = GeoFix(
        latitude = 29.60534,
        longitude = 114.48494,
        accuracyMeters = 30.0f,
        timeMillis = 1_000L,
        provider = "network",
        degraded = true
    )

    @Test
    fun `GPS主解直接接收_甚至在大窗之外也接收`() {
        assertEquals(
            FixSourcePolicy.Admission.ACCEPT_PRIMARY,
            FixSourcePolicy.admit("gps", hasFreshPrimary = true)
        )
        assertEquals(
            FixSourcePolicy.Admission.ACCEPT_PRIMARY,
            FixSourcePolicy.admit("gnss", hasFreshPrimary = false)
        )
    }

    @Test
    fun `有新鲜主解时NETWORK一律丢弃_不静默混入`() {
        assertEquals(
            FixSourcePolicy.Admission.DROP,
            FixSourcePolicy.admit("network", hasFreshPrimary = true)
        )
    }

    @Test
    fun `无新鲜主解时NETWORK才可降级_且必须标degraded`() {
        assertEquals(
            FixSourcePolicy.Admission.ACCEPT_DEGRADED,
            FixSourcePolicy.admit("network", hasFreshPrimary = false)
        )
        val degradedFix = network()
        assertTrue(degradedFix.degraded)
        assertEquals("network", degradedFix.provider)
        assertFalse(FixSourcePolicy.qualifiesForGate(degradedFix))
    }

    @Test
    fun `PASSIVE与未知provider不进流`() {
        assertEquals(FixSourcePolicy.Admission.DROP, FixSourcePolicy.admit("passive", false))
        assertEquals(FixSourcePolicy.Admission.DROP, FixSourcePolicy.admit(null, false))
        assertEquals(FixSourcePolicy.Admission.DROP, FixSourcePolicy.admit("fused", false))
    }

    @Test
    fun `主解新鲜窗口30s_边界含30s_31s即失效`() {
        assertFalse(FixSourcePolicy.hasFreshPrimary(-1L, 10_000L))
        assertTrue(FixSourcePolicy.hasFreshPrimary(1_000L, 31_000L))
        assertFalse(FixSourcePolicy.hasFreshPrimary(1_000L, 31_001L))
        assertTrue(FixSourcePolicy.hasFreshPrimary(1_000L, 1_000L))
    }

    @Test
    fun `解龄换算_未知不伪装成0_时钟回拨夹0`() {
        assertEquals(FixSourcePolicy.AGE_UNKNOWN, FixSourcePolicy.ageMillis(0L, 50_000L))
        assertEquals(FixSourcePolicy.AGE_UNKNOWN, FixSourcePolicy.ageMillis(-5L, 50_000L))
        assertEquals(15_000L, FixSourcePolicy.ageMillis(35_000L, 50_000L))
        assertEquals(0L, FixSourcePolicy.ageMillis(60_000L, 50_000L))
    }

    @Test
    fun `陈旧判据_未知不算超龄_超30s才是陈旧`() {
        assertFalse(FixSourcePolicy.isStale(FixSourcePolicy.AGE_UNKNOWN))
        assertFalse(FixSourcePolicy.isStale(30_000L))
        assertTrue(FixSourcePolicy.isStale(30_001L))
    }

    @Test
    fun `写坐标新鲜判据_未知必须拒_30s边界可写_31s拒`() {
        assertFalse(FixSourcePolicy.isFreshForCoordinate(FixSourcePolicy.AGE_UNKNOWN))
        assertFalse(FixSourcePolicy.isFreshForCoordinate(-5L))
        assertTrue(FixSourcePolicy.isFreshForCoordinate(0L))
        assertTrue(FixSourcePolicy.isFreshForCoordinate(30_000L))
        assertFalse(FixSourcePolicy.isFreshForCoordinate(30_001L))
    }

    @Test
    fun `合格判定_只有非降级主解可参与门与AR位姿`() {
        assertTrue(FixSourcePolicy.qualifiesForGate(gps()))
        assertFalse(FixSourcePolicy.qualifiesForGate(gps(degraded = true)))
        assertFalse(FixSourcePolicy.qualifiesForGate(network()))
        // 即使调用方忘了标 degraded，network 也不是主解
        assertFalse(FixSourcePolicy.qualifiesForGate(network().copy(degraded = false)))
        assertFalse(FixSourcePolicy.qualifiesForGate(null))
    }

    @Test
    fun `降级标志与状态行同源字段`() {
        assertTrue(FixSourcePolicy.isDegraded(network()))
        assertFalse(FixSourcePolicy.isDegraded(gps()))
        assertFalse(FixSourcePolicy.isDegraded(null))
    }

    @Test
    fun `MAX_FIX_AGE_MILLIS单一来源_原点门引用同一定义`() {
        // 用户确认 A：一处定义另一处引用。若有人把常量复制成两份独立数值，这里立刻红。
        assertEquals(FixSourcePolicy.MAX_FIX_AGE_MILLIS, ArOriginGate.MAX_FIX_AGE_MILLIS)
        assertEquals(30_000L, FixSourcePolicy.MAX_FIX_AGE_MILLIS)
        assertEquals(
            FixSourcePolicy.MAX_FIX_AGE_MILLIS,
            FixSourcePolicy.PRIMARY_FRESH_WINDOW_MILLIS
        )
    }
}
