package com.example.xiaofucamera.core.test

import com.example.xiaofucamera.core.ar.OriginRejection
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⑥ 指纹门一次性豁免（v0.6.0，12-10 裁定 ⑥ 候选 ②）。
 *
 * ## 钉的是那三条约束
 *
 * 1. **只豁免指纹门** —— `MOVING` 等其他门照拒；
 * 2. **每个 ⑥ 段只豁免一次** —— 第二次点必须回到门链；
 * 3. **额度不能被别的门白烧** —— 被 `MOVING` 拒的那一次不算用掉额度。
 *
 * 第 3 条看着像细节，其实是现场流程决定的：`走两步 → 停下 → 解冻 → 5 秒内点`
 * 这个动作序列里，人常常还带着一点速度（`speed ≥0.1`）就被 `MOVING` 拒一次。
 * 如果那次把额度烧掉，等真正站定、真正只剩指纹门的时候反而没得豁免了。
 */
class ThawFingerprintExemptionTest {

    @Test
    fun `⑥窗口内被指纹门拦_豁免一次`() {
        val e = ThawFingerprintExemption()
        assertTrue(
            e.tryExempt(TestId.THAW_WINDOW, OriginRejection.FINGERPRINT_HOLD, inThawWindow = true)
        )
        assertTrue("额度已用", e.consumed)
    }

    @Test
    fun `每个⑥段只豁免一次`() {
        val e = ThawFingerprintExemption()
        assertTrue(e.tryExempt(TestId.THAW_WINDOW, OriginRejection.FINGERPRINT_HOLD, true))
        assertFalse(
            "第二次必须回到门链：否则 ⑥ 里什么都放行",
            e.tryExempt(TestId.THAW_WINDOW, OriginRejection.FINGERPRINT_HOLD, true)
        )
        // 新的一段重新给一次
        e.reset()
        assertTrue(e.tryExempt(TestId.THAW_WINDOW, OriginRejection.FINGERPRINT_HOLD, true))
    }

    @Test
    fun `MOVING不被豁免`() {
        val e = ThawFingerprintExemption()
        assertFalse(
            "在走与解冻无关，不能免",
            e.tryExempt(TestId.THAW_WINDOW, OriginRejection.MOVING, inThawWindow = true)
        )
    }

    @Test
    fun `被MOVING拒的那次不烧额度`() {
        val e = ThawFingerprintExemption()
        assertFalse(e.tryExempt(TestId.THAW_WINDOW, OriginRejection.MOVING, true))
        assertFalse("额度仍在", e.consumed)
        assertTrue(
            "站定后仍能豁免指纹门",
            e.tryExempt(TestId.THAW_WINDOW, OriginRejection.FINGERPRINT_HOLD, true)
        )
    }

    @Test
    fun `不在解冻窗口内不豁免`() {
        val e = ThawFingerprintExemption()
        assertFalse(
            "还没解冻就豁免，等于给日常设原点开后门",
            e.tryExempt(TestId.THAW_WINDOW, OriginRejection.FINGERPRINT_HOLD, inThawWindow = false)
        )
        assertFalse("也不该烧额度", e.consumed)
    }

    @Test
    fun `只有⑥段享受豁免`() {
        listOf(TestId.FINGERPRINT, TestId.LOOP, TestId.FIX_AGE, null).forEach { id ->
            val e = ThawFingerprintExemption()
            assertFalse(
                "${id?.code ?: "无段"} 不该拿到豁免",
                e.tryExempt(id, OriginRejection.FINGERPRINT_HOLD, inThawWindow = true)
            )
        }
    }

    @Test
    fun `没被拒时不需要豁免`() {
        val e = ThawFingerprintExemption()
        assertFalse(e.tryExempt(TestId.THAW_WINDOW, null, inThawWindow = true))
        assertFalse(e.consumed)
    }
}
