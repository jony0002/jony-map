package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 地面高度死区 + 走动慢更新（任务 4 方案A）。
 *
 * 对齐 vSite `GnssHeightCorrector` 的两个常量；断言口径是"什么情况下**不**更新"，
 * 因为现场的真实故障是"更新得太勤"（环整体上下跳），而不是"不更新"。
 */
class GroundHeightUpdaterTest {

    private fun updater() = GroundHeightUpdater()

    @Test
    fun `首值立即采纳——没有基准时不该有死区`() {
        val u = updater()
        assertEquals(100.0, u.update(100.0, walking = false, nowMillis = 0L), 1e-9)
        assertEquals(100.0, u.currentAltM, 1e-9)
    }

    @Test
    fun `变化小于2米不动——挡住每帧抖动`() {
        val u = updater()
        u.update(100.0, walking = true, nowMillis = 0L)
        // 1.9m 变化 + 已过 3s：仍在死区内
        val out = u.update(101.9, walking = true, nowMillis = 4_000L)
        assertEquals(100.0, out, 1e-9)
        assertTrue(u.heldCount >= 1)
    }

    @Test
    fun `变化超过2米且已过3秒——采纳`() {
        val u = updater()
        u.update(100.0, walking = true, nowMillis = 0L)
        val out = u.update(102.5, walking = true, nowMillis = 4_000L)
        assertEquals(102.5, out, 1e-9)
        assertEquals(2, u.adoptedCount) // 首值一次 + 本次一次
    }

    @Test
    fun `不到3秒不更新——挡住一步一抖`() {
        val u = updater()
        u.update(100.0, walking = true, nowMillis = 0L)
        val out = u.update(110.0, walking = true, nowMillis = 1_000L)
        assertEquals(100.0, out, 1e-9)
    }

    @Test
    fun `站着不动完全不更新——Stay模式`() {
        val u = updater()
        u.update(100.0, walking = true, nowMillis = 0L)
        // 即使过了很久、变化很大，只要没走动就不动
        val out = u.update(120.0, walking = false, nowMillis = 60_000L)
        assertEquals(100.0, out, 1e-9)
    }

    @Test
    fun `重新走动后能补上——冻结不是永久`() {
        val u = updater()
        u.update(100.0, walking = true, nowMillis = 0L)
        u.update(120.0, walking = false, nowMillis = 10_000L)
        val out = u.update(120.0, walking = true, nowMillis = 11_000L)
        assertEquals(120.0, out, 1e-9)
    }

    @Test
    fun `非有限海拔被忽略——不把NaN当地面`() {
        val u = updater()
        u.update(100.0, walking = true, nowMillis = 0L)
        val out = u.update(Double.NaN, walking = true, nowMillis = 10_000L)
        assertEquals(100.0, out, 1e-9)
    }
}
