package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 四元组指纹判据的钉子测试（v0.3.9）。
 *
 * 钉的是 12-08 晚裁定的三条硬口径，任何一条被悄悄改动都必须在这里变红：
 * 1. **门槛是 3 帧**（2 帧不算命中）——与 [PositionHoldTracker.REQUIRED_FRAMES] 同源，
 *    因为芯片"新解一帧 + 重复一帧"交替时，真走动天然会出现连续 2 帧相同；
 * 2. **只拒首帧**——本轮全同期间 `markRejected()` 之后不再拒（真静止场景的出路）；
 * 3. **指纹一变即复位**——坐标/精度/速度任一变化都算"解更新过"，
 *    同时恢复"只拒首帧"的额度（否则走动一趟之后再也拦不住）。
 */
class FixFingerprintTest {

    // 现场真实坐标（12-08 上午 09:36:47 那一帧），用真值便于和日志对照
    private val lon = 114.4849070
    private val lat = 29.6052520
    private val acc = 4.9
    private val speed = 0.0

    private fun feed(
        tracker: FixFingerprintTracker,
        lonDeg: Double = lon,
        latDeg: Double = lat,
        accuracyM: Double = acc,
        speedMps: Double? = speed
    ) = tracker.onFrame(lonDeg, latDeg, accuracyM, speedMps)

    @Test
    fun `连续两帧全同还不算命中_门槛必须是三帧`() {
        val tracker = FixFingerprintTracker()
        feed(tracker)
        feed(tracker)
        assertEquals(2, tracker.sameFrames)
        assertFalse("2 帧命中会把真实走动的正常交替判成缓存解", tracker.snapshot().shouldReject)
    }

    @Test
    fun `连续三帧逐位全同_命中且首次点击要拒`() {
        val tracker = FixFingerprintTracker()
        repeat(3) { feed(tracker) }
        assertEquals(FixFingerprintGate.REQUIRED_FRAMES, tracker.sameFrames)
        assertTrue(tracker.snapshot().hit)
        assertTrue(tracker.snapshot().shouldReject)
    }

    @Test
    fun `只拒首帧_标记已拒之后本轮不再拒`() {
        val tracker = FixFingerprintTracker()
        repeat(5) { feed(tracker) }
        assertTrue(tracker.snapshot().shouldReject)
        tracker.markRejected()
        // 继续喂同样的帧（人真的站着没动）→ 不能再拒，否则"站着永远设不上原点"
        repeat(5) { feed(tracker) }
        assertTrue("指纹仍然命中（同一份解）", tracker.snapshot().hit)
        assertFalse("但只拒一次", tracker.snapshot().shouldReject)
    }

    @Test
    fun `走动一米后指纹复位_并恢复只拒首帧的额度`() {
        val tracker = FixFingerprintTracker()
        repeat(4) { feed(tracker) }
        tracker.markRejected()
        assertFalse(tracker.snapshot().shouldReject)

        // 走约 1.1m（纬度 +0.00001° ≈ 1.1m）→ 指纹变化
        val movedLat = lat + 0.00001
        feed(tracker, latDeg = movedLat)
        assertEquals("指纹变化后重新从 1 计数", 1, tracker.sameFrames)
        assertFalse("额度恢复但还没到 3 帧", tracker.snapshot().shouldReject)

        repeat(2) { feed(tracker, latDeg = movedLat) }
        assertTrue("新一轮全同再次命中，且额度已恢复", tracker.snapshot().shouldReject)
    }

    @Test
    fun `只有精度变化也算新解_不能被误杀`() {
        val tracker = FixFingerprintTracker()
        repeat(3) { feed(tracker, accuracyM = 30.0) }
        assertTrue(tracker.snapshot().hit)
        // 芯片重收敛：坐标没动，精度从 30.00 变到 4.90 —— 这份解是**新的**
        feed(tracker, accuracyM = 4.9)
        assertEquals(1, tracker.sameFrames)
        assertFalse(tracker.snapshot().hit)
    }

    @Test
    fun `只有速度变化也算新解`() {
        val tracker = FixFingerprintTracker()
        repeat(3) { feed(tracker, speedMps = 0.0) }
        assertTrue(tracker.snapshot().hit)
        feed(tracker, speedMps = 0.244)
        assertEquals(1, tracker.sameFrames)
        assertFalse(tracker.snapshot().hit)
    }

    @Test
    fun `速度由有值变未提供也算变化`() {
        val tracker = FixFingerprintTracker()
        repeat(3) { feed(tracker, speedMps = 0.0) }
        assertTrue(tracker.snapshot().hit)
        feed(tracker, speedMps = null)
        assertEquals(1, tracker.sameFrames)
    }

    @Test
    fun `坐标未知时整条清空_不能把两个 NaN 当成相同`() {
        val tracker = FixFingerprintTracker()
        repeat(3) { feed(tracker) }
        assertTrue(tracker.snapshot().hit)
        feed(tracker, lonDeg = Double.NaN)
        assertEquals("NaN 帧必须 reset，不是 +1", 0, tracker.sameFrames)
        assertFalse(tracker.snapshot().hit)
    }

    @Test
    fun `精度未知时整条清空`() {
        val tracker = FixFingerprintTracker()
        feed(tracker, accuracyM = Double.NaN)
        assertEquals(0, tracker.sameFrames)
    }

    @Test
    fun `reset 之后额度与计数都归零`() {
        val tracker = FixFingerprintTracker()
        repeat(4) { feed(tracker) }
        tracker.markRejected()
        tracker.reset()
        assertEquals(0, tracker.sameFrames)
        assertFalse(tracker.snapshot().shouldReject)
        repeat(3) { feed(tracker) }
        assertTrue("reset 后重新能拒", tracker.snapshot().shouldReject)
    }

    // ---- v0.3.9 裁定 ⑥：复位原因必须可归因 ----

    /**
     * 只有精度变时，`fingerprintBreak` 必须是 `acc`。
     *
     * 这是本判据**唯一**的理论漏洞：芯片在位置保持期把 acc 从 4.90 抖到 4.70 再抖回来，
     * 计数就永远到不了 3 —— 冻着却没被拦。加这个字段之后，日志里
     * `fingerprintFrames=1 fingerprintBreak=acc` 就能直接指认"是被精度抖动打断的"，
     * 而不是让人猜"判据是不是没生效"。
     */
    @Test
    fun `只有精度变化时_复位原因记为 acc`() {
        val tracker = FixFingerprintTracker()
        feed(tracker, accuracyM = 4.9)
        feed(tracker, accuracyM = 4.9)
        // v0.4.1（P4）：`NONE` 现在只表示"从来没有断过"（首轮），
        // 不再表示"这一帧没断"——继续全同不会把断因刷掉。
        assertEquals(FingerprintBreak.UNKNOWN, tracker.snapshot().lastBreak)
        feed(tracker, accuracyM = 4.7)
        assertEquals(FingerprintBreak.ACCURACY, tracker.snapshot().lastBreak)
    }

    @Test
    fun `只有速度变化时_复位原因记为 speed`() {
        val tracker = FixFingerprintTracker()
        feed(tracker, speedMps = 0.0)
        feed(tracker)
        feed(tracker, speedMps = 0.244)
        assertEquals(FingerprintBreak.SPEED, tracker.snapshot().lastBreak)
    }

    @Test
    fun `坐标变化时_复位原因记为 coord`() {
        val tracker = FixFingerprintTracker()
        feed(tracker)
        feed(tracker, latDeg = lat + 0.00001)
        assertEquals(FingerprintBreak.COORD, tracker.snapshot().lastBreak)
    }

    @Test
    fun `首帧没有可比对象_复位原因记为 unknown`() {
        val tracker = FixFingerprintTracker()
        feed(tracker)
        assertEquals(FingerprintBreak.UNKNOWN, tracker.snapshot().lastBreak)
    }

    /**
     * 断因必须**保留到下一个真断点**（v0.4.1 / P4）。
     *
     * ⛔ 这条断言把 v0.3.9 的行为**反转**了（原来要求"全同时清零"）。
     * 反转的原因：原来只活一帧，09:14:22 那次 `frames=9 break=none` 的真断因
     * 发生在 8 秒之前（speed 0.302→0.001），现场读日志时已经看不到，只能拿 CSV 反查。
     * 现在保留，并用 `fingerprintBreakAgo` 交代它有多旧——两个字段一起读才不会误判。
     */
    @Test
    fun `断因保留到下一个真断点_并记录隔了多少帧`() {
        val tracker = FixFingerprintTracker()
        feed(tracker, speedMps = 0.0)
        feed(tracker, speedMps = 0.5)
        assertEquals(FingerprintBreak.SPEED, tracker.snapshot().lastBreak)
        assertEquals(0, tracker.snapshot().breakFramesAgo)

        // 继续全同：断因不刷掉，但"多久以前"在涨
        feed(tracker, speedMps = 0.5)
        assertEquals("全同期间断因必须保留", FingerprintBreak.SPEED, tracker.snapshot().lastBreak)
        assertEquals(1, tracker.snapshot().breakFramesAgo)
        feed(tracker, speedMps = 0.5)
        assertEquals(2, tracker.snapshot().breakFramesAgo)

        // 下一个真断点：被 coord 打破 → 断因与计数一起换新
        feed(tracker, speedMps = 0.5, latDeg = lat + 0.00002)
        assertEquals(FingerprintBreak.COORD, tracker.snapshot().lastBreak)
        assertEquals(0, tracker.snapshot().breakFramesAgo)
    }
}
