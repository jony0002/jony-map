package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 世界原点（任务 7 / 7.1）。
 *
 * 三件事必须钉死：
 * 1. **均值**：原点取 10~20 秒均值而不是单帧（单帧 = 把 ±3m 永久焊进世界系）；
 * 2. **违例处理按性质分开**（v0.3.5）：精度尖峰 → 衰减一半（同一位置的噪声，降权即可）；
 *    在走路 → 整段作废（样本来自不同位置，横跨两个位置的均值比单帧还糟）；
 * 3. **单一写入口**：无效原点被拒绝，且不覆盖已有原点（一次坏帧不该弄乱整场几何）。
 */
class ArOriginTest {

    private val lon0 = 121.0
    private val lat0 = 31.0

    @Test
    fun `静止十秒后取均值`() {
        val cap = ArOriginCapture()
        var done: ArOrigin? = null
        // 1Hz、每帧东西抖 ±0.0001°（约 ±10m，故意比真实噪声大，验证的是"取平均"这件事）
        for (i in 0..12) {
            val sign = if (i % 2 == 0) 1.0 else -1.0
            val lon = lon0 + sign * 0.0001
            done = cap.onFix(
                lonDeg = lon,
                latDeg = lat0,
                altM = 10.0,
                accuracyM = 3.0,
                speedMps = 0.0,
                nowMillis = i * 1000L
            )
            if (done != null) break
        }
        assertNotNull("10 秒后应采集完成", done)
        val o = done!!
        assertEquals(ArOriginSource.AUTO_STATIC, o.source)
        assertTrue("样本数应 ≥8，实际 ${o.sampleCount}", o.sampleCount >= 8)
        // 抖动对称（11 个样本里 6 正 5 负），均值应回到 lon0 附近：
        // 残差上限取抖动量级的 1/5（±0.0001° ≈ ±10m → 允许 2m），
        // 只验证"确实在平均"，不假装能精确到毫米
        assertEquals(lon0, o.lonDeg, 2e-5)
        assertEquals(lat0, o.latDeg, 2e-5)
        assertEquals(10.0, o.altM, 1e-6)
        assertEquals(3.0, o.accuracyM, 1e-6)
        assertTrue(o.isValid)
    }

    /**
     * v0.3.5 改了这里的行为：精度违例从"整段作废"改为**衰减**（count 减半）。
     *
     * 原用例断言 `sampleCount == 0`——那正是 12-07 下午现场"13%→0"的病：
     * 一帧精度尖峰就把已经站住的几秒全废掉。现在只降一半权重，
     * 均值不变（由 `ArOriginDecayTest` 逐位验证），用户能接着采下去。
     */
    @Test
    fun `精度不达标时衰减而非清零`() {
        val cap = ArOriginCapture()
        repeat(5) {
            assertNull(cap.onFix(lon0, lat0, 10.0, 3.0, 0.0, it * 1000L))
        }
        assertEquals(5, cap.sampleCount)
        // 一帧 accuracy=9m（> 5m 门槛）→ 5 个样本衰减到 2 个（不是清零）
        assertNull(cap.onFix(lon0, lat0, 10.0, 9.0, 0.0, 5000L))
        assertEquals("衰减到一半（5/2=2），不是清零", 2, cap.sampleCount)
        assertTrue("衰减后仍在采集", cap.active)
    }

    @Test
    fun `在走路时整段作废`() {
        val cap = ArOriginCapture()
        repeat(5) {
            assertNull(cap.onFix(lon0, lat0, 10.0, 3.0, 0.0, it * 1000L))
        }
        assertEquals(5, cap.sampleCount)
        assertNull("速度 1.4m/s = 在走路", cap.onFix(lon0, lat0, 10.0, 3.0, 1.4, 5000L))
        assertEquals(0, cap.sampleCount)
    }

    @Test
    fun `速度缺失时按离首样本距离判静止`() {
        val cap = ArOriginCapture()
        assertNull(cap.onFix(lon0, lat0, 10.0, 3.0, null, 0L))
        // 走开 3m（> 1.5m 半径）→ 作废
        val moved = GeoMath.offsetMeters(lon0, lat0, 3.0, 0.0)
        assertNull(cap.onFix(moved[0], moved[1], 10.0, 3.0, null, 1000L))
        assertEquals(0, cap.sampleCount)
    }

    @Test
    fun `超时也至少要有三个样本`() {
        val cap = ArOriginCapture()
        // 只有 2 个样本，时间已过 20 秒：不够 3 个 → 不完成
        assertNull(cap.onFix(lon0, lat0, 10.0, 3.0, 0.0, 0L))
        assertNull(cap.onFix(lon0, lat0, 10.0, 3.0, 0.0, 20_000L))
        // 第 3 个 → 完成
        assertNotNull(cap.onFix(lon0, lat0, 10.0, 3.0, 0.0, 21_000L))
    }

    @Test
    fun `管理器拒绝无效坐标且不覆盖已有原点`() {
        val mgr = ArOriginManager()
        assertNull(mgr.getOriginLocation())

        val good = ArOrigin(lonDeg = lon0, latDeg = lat0, establishedAtMillis = 1L)
        assertTrue(mgr.updateOriginLocation(good))
        assertEquals(good, mgr.getOriginLocation())

        // 经度 200° 非法 → 拒绝，旧值保留
        val bad = ArOrigin(lonDeg = 200.0, latDeg = lat0, establishedAtMillis = 2L)
        assertFalse(mgr.updateOriginLocation(bad))
        assertEquals("拒绝后必须保留旧原点", good, mgr.getOriginLocation())
    }

    @Test
    fun `清空后回到未设定`() {
        val mgr = ArOriginManager()
        mgr.updateOriginLocation(ArOrigin(lon0, lat0, establishedAtMillis = 1L))
        mgr.setOriginRotation(123.4)
        assertEquals(123.4, mgr.rotationDeg.value, 1e-9)
        mgr.clear()
        assertNull(mgr.getOriginLocation())
        assertTrue(mgr.rotationDeg.value.isNaN())
    }

    @Test
    fun `朝向基准归一到零到三百六十`() {
        val mgr = ArOriginManager()
        mgr.setOriginRotation(-90.0)
        assertEquals(270.0, mgr.rotationDeg.value, 1e-9)
        mgr.setOriginRotation(450.0)
        assertEquals(90.0, mgr.rotationDeg.value, 1e-9)
        mgr.setOriginRotation(Double.NaN)
        assertTrue(mgr.rotationDeg.value.isNaN())
    }

    @Test
    fun `日志同时带精度与样本数`() {
        val text = ArOrigin(lon0, lat0, 10.0, 2.4, 11, 1700000000000L, ArOriginSource.AUTO_STATIC)
            .logText()
        assertTrue(text, text.contains("来源=AUTO_STATIC"))
        assertTrue(text, text.contains("样本=11"))
        assertTrue(text, text.contains("2.4m"))
    }
}
