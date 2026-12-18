package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 世界系（ENU 米）路径的稳定器（v0.4.0）。
 *
 * 判据与 [PositionStabilizerTest] 完全同源——**故意写两套测试**：两条路径的
 * 输入量纲不同（经纬度 vs 原点站心的米），一旦哪天只改了一条，"另一条也该有的
 * 行为"就会静默丢掉。这里的每个用例在旧路径里都有对应用例，名字一一可对。
 *
 * 本批最重要的不是"冻结住"，而是**冻结的是相机、不是世界**：
 * 冻结期间几何在世界系里一位都不动，只有相机输出被钉住。
 */
class PositionStabilizerEnuTest {

    // ------------------------------------------------------------------
    // 首帧与冻结
    // ------------------------------------------------------------------

    @Test
    fun `首帧直接采纳`() {
        val s = PositionStabilizer()
        val out = s.pushEnu(eastM = 12.0, northM = -30.0, upM = 1.5, speedMps = 0.0, nowMillis = 0L)
        assertTrue(out.valid)
        assertEquals(12.0, out.eastM, 1e-12)
        assertEquals(-30.0, out.northM, 1e-12)
        assertFalse(out.frozen)
    }

    /** 站着不动：芯片把相机位置推了 3m，输出必须一位不动（和旧路径同判据）。 */
    @Test
    fun `站着不动时平移量完全冻结_3米跳动也不动`() {
        val s = PositionStabilizer()
        s.pushEnu(0.0, 0.0, 1.5, speedMps = 0.0, nowMillis = 0L)
        val out = s.pushEnu(3.0, 0.0, 1.5, speedMps = 0.0, nowMillis = 2_000L)
        assertTrue("第二帧连续静止就该冻结", out.frozen)
        assertEquals(0.0, out.eastM, 1e-12)
        assertEquals(0.0, out.northM, 1e-12)
    }

    /** 单帧速度报 0 不能冻结（步行中偶发报 0 是常态，见 STATIC_STREAK_MIN 注释）。 */
    @Test
    fun `单帧速度为零不够冻结`() {
        val s = PositionStabilizer()
        s.pushEnu(0.0, 0.0, 1.5, speedMps = 1.4, nowMillis = 0L)
        val out = s.pushEnu(1.4, 0.0, 1.5, speedMps = 0.0, nowMillis = 1_000L)
        assertFalse(out.frozen)
        assertEquals("这一步要真的跟上", 1.4, out.eastM, 0.05)
    }

    /** 速度缺失时退化为"离锚点 < 1.5m"判静止。 */
    @Test
    fun `无速度时用小位移判静止`() {
        val s = PositionStabilizer()
        s.pushEnu(0.0, 0.0, 1.5, speedMps = null, nowMillis = 0L)
        val out = s.pushEnu(0.8, 0.0, 1.5, speedMps = null, nowMillis = 2_000L)
        assertTrue("0.8m 在 1.5m 半径内", out.frozen)
        assertEquals(0.0, out.eastM, 1e-12)
    }

    @Test
    fun `无速度时大位移不冻结`() {
        val s = PositionStabilizer()
        s.pushEnu(0.0, 0.0, 1.5, speedMps = null, nowMillis = 0L)
        val out = s.pushEnu(5.0, 0.0, 1.5, speedMps = null, nowMillis = 2_000L)
        assertFalse("5m 超出静止半径", out.frozen)
    }

    // ------------------------------------------------------------------
    // 跟随与插值
    // ------------------------------------------------------------------

    /** 正常步行 1.4m/s：一秒一步必须直接跟上，不能有滞后。 */
    @Test
    fun `正常步行直接跟随不滞后`() {
        val s = PositionStabilizer()
        s.pushEnu(0.0, 0.0, 1.5, speedMps = 1.4, nowMillis = 0L)
        val out = s.pushEnu(1.4, 0.0, 1.5, speedMps = 1.4, nowMillis = 1_000L)
        assertFalse(out.frozen)
        assertEquals(1.4, out.eastM, 1e-9)
        assertFalse("不该插值", s.enuInterpolating)
    }

    /**
     * 10m 的大跳变要被摊开：步长 = `max(dist×dt/1200, 5×dt)` = 8.33m（1s）。
     *
     * ⚠️ 不是"一秒只走 5m"——5m/s 是**下限**（保证正常步行永远直接跟上），
     * 时间常数 1.2s 才是摊开的真正来源。这两个量容易记混，测试里按公式钉。
     */
    @Test
    fun `十米跳变一秒走八成`() {
        val s = PositionStabilizer()
        s.pushEnu(0.0, 0.0, 1.5, speedMps = 1.4, nowMillis = 0L)
        val out = s.pushEnu(10.0, 0.0, 1.5, speedMps = 1.4, nowMillis = 1_000L)
        assertTrue(s.enuInterpolating)
        assertEquals(10.0 * 1_000.0 / PositionStabilizer.INTERP_MILLIS, out.eastM, 0.05)
    }

    /** 插值方向必须沿"当前 → 目标"的直线，不能串到另一条轴上。 */
    @Test
    fun `斜向跳变按分量等比推进`() {
        val s = PositionStabilizer()
        s.pushEnu(0.0, 0.0, 1.5, speedMps = 1.4, nowMillis = 0L)
        // 目标 (100,100) 距离 141.42m；1s 走 141.42×1000/1200 = 117.85m，两轴各 83.33m
        val out = s.pushEnu(100.0, 100.0, 1.5, speedMps = 1.4, nowMillis = 1_000L)
        assertEquals(83.33, out.eastM, 0.1)
        assertEquals(83.33, out.northM, 0.1)
    }

    /** 连续推进：第一帧摊开，剩余量小于单帧上限时一步补齐，不会一直追不上。 */
    @Test
    fun `连续帧逐步逼近目标`() {
        val s = PositionStabilizer()
        s.pushEnu(0.0, 0.0, 1.5, speedMps = 1.4, nowMillis = 0L)
        val first = s.pushEnu(20.0, 0.0, 1.5, speedMps = 1.4, nowMillis = 1_000L)
        assertEquals("首帧走 20×1/1.2 = 16.67m", 16.67, first.eastM, 0.1)
        val second = s.pushEnu(20.0, 0.0, 1.5, speedMps = 1.4, nowMillis = 2_000L)
        assertEquals("剩 3.33m 小于上限 5m → 一步到位", 20.0, second.eastM, 0.01)
    }

    // ------------------------------------------------------------------
    // 高程与异常帧
    // ------------------------------------------------------------------

    /** 高程跳 3m 要摊开（垂直误差比水平大，同旧路径 ALT_STEP_FACTOR=0.5）。 */
    @Test
    fun `高程大跳变被摊开`() {
        val s = PositionStabilizer()
        s.pushEnu(0.0, 0.0, 1.5, speedMps = 1.4, nowMillis = 0L)
        // 水平不动（步长 5m）、高程跳 3m → 只允许 5×0.5=2.5m
        val out = s.pushEnu(0.0, 0.0, 4.5, speedMps = 1.4, nowMillis = 1_000L)
        assertEquals(1.5 + PositionStabilizer.MAX_STEP_MPS * PositionStabilizer.ALT_STEP_FACTOR,
            out.upM, 0.01)
    }

    /** 坏帧（NaN）不得污染输出：原样返回上一帧，且 valid 保持。 */
    @Test
    fun `坏帧返回上一帧而不是NaN`() {
        val s = PositionStabilizer()
        s.pushEnu(2.0, 3.0, 1.5, speedMps = 1.4, nowMillis = 0L)
        val out = s.pushEnu(Double.NaN, 3.0, 1.5, speedMps = 1.4, nowMillis = 1_000L)
        assertTrue(out.valid)
        assertEquals(2.0, out.eastM, 1e-12)
        assertEquals(3.0, out.northM, 1e-12)
    }

    /** resetEnu 之后一切归零，首帧重新采纳（换原点必须走这条）。 */
    @Test
    fun `resetEnu 后首帧重新采纳`() {
        val s = PositionStabilizer()
        s.pushEnu(100.0, 100.0, 1.5, speedMps = 0.0, nowMillis = 0L)
        s.pushEnu(100.0, 100.0, 1.5, speedMps = 0.0, nowMillis = 1_000L)
        assertTrue(s.enuFrozen)
        s.resetEnu()
        assertFalse(s.enuFrozen)
        val out = s.pushEnu(-5.0, 8.0, 1.5, speedMps = 0.0, nowMillis = 2_000L)
        assertEquals(-5.0, out.eastM, 1e-12)
        assertEquals(8.0, out.northM, 1e-12)
    }

    /** `reset()` 要同时清两条路径（调用方不必记得调两次）。 */
    @Test
    fun `总 reset 同时清空 ENU 路径`() {
        val s = PositionStabilizer()
        s.pushEnu(9.0, 9.0, 1.5, speedMps = 0.0, nowMillis = 0L)
        s.reset()
        val out = s.pushEnu(1.0, 1.0, 1.5, speedMps = 0.0, nowMillis = 1_000L)
        assertEquals("reset 后是一次全新首帧", 1.0, out.eastM, 1e-12)
    }

    /** 水平模长是给日志判读用的"相机离原点多远"。 */
    @Test
    fun `水平模长等于勾股`() {
        val s = PositionStabilizer()
        val out = s.pushEnu(3.0, 4.0, 1.5, speedMps = 1.4, nowMillis = 0L)
        assertEquals(5.0, out.horizontalM, 1e-12)
        assertTrue(out.logText(0.0).contains("E+3.0"))
    }
}
