package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * R9（v0.6.0）→ **0.8.5 记录制（R40 + 12-17 修正口径）演进**。
 *
 * ## 这组用例钉的事，随门制演进换过三次口径
 *
 * - v0.6.0（R9）：「重设与首次同门」——`chipEnabled` 签名里没有 `hasOrigin`，
 *   重设不可能绕过 R7。
 * - **0.8.5（现行）**：门制改记录制——手机单点 GPS 不承担绝对精度，按钮**恒可点**；
 *   拦截职责转移到**点击路径的底线门**（[ArOriginGate.recordRejection]，acc≤5m），
 *   显示/点击同源（§3.6）。质量门结论降级为观察数据（日志），不再参与"能不能点"。
 * - 形状要求不变：`chipEnabled` 签名里依旧没有 `hasOrigin`——重设与首次必然同策略。
 */
class OriginEditPolicyTest {

    private fun quality(allowed: Boolean, kind: String = BLOCK_NONE, reason: String = "") =
        OriginQuality(
            allowed = allowed,
            blockKind = kind,
            blockReason = reason,
            qualifiedFixes = if (allowed) 4 else 1,
            spreadM = if (allowed) 0.4 else 19.8,
            accuracyM = 4.9,
            fixAgeMillis = 800L
        )

    /** 记录制：质量门不过按钮照样可点（拦截在点击路径的底线门，acc≤5m）。 */
    @Test
    fun `记录制下质量门不过按钮也可点`() {
        val blocked = quality(allowed = false, kind = BLOCK_SPREAD, reason = "坐标离散 19.8m（>2.0m）")
        assertTrue(
            "记录制（R40）：按钮不再替用户预判，点击后由底线门给明确拒因",
            OriginEditPolicy.chipEnabled(blocked)
        )
    }

    /** 形状要求不变：chipEnabled 对"有没有原点"不敏感 → 重设与首次同策略。 */
    @Test
    fun `首次与重设同策略`() {
        val ok = quality(allowed = true)
        assertEquals(
            OriginEditPolicy.chipEnabled(ok),
            OriginEditPolicy.chipEnabled(ok, bypassed = true)
        )
        assertTrue(OriginEditPolicy.chipEnabled(ok))
    }

    /** 记录制：按钮恒可点，与 bypassed 无关（自检豁免概念随门制退役）。 */
    @Test
    fun `bypassed 不再影响可点性`() {
        val blocked = quality(allowed = false, kind = BLOCK_FIX_AGE, reason = "解龄 47s")
        assertTrue(OriginEditPolicy.chipEnabled(blocked, bypassed = true))
        assertTrue(OriginEditPolicy.chipEnabled(blocked, bypassed = false))
    }

    @Test
    fun `已设原点时按钮文案是重设原点`() {
        assertEquals("原点", OriginEditPolicy.label(hasOrigin = false))
        assertEquals(
            "「原点✓」只说了设过了，没说还能换——现场反馈直接就是找不到重设的地方",
            "重设原点",
            OriginEditPolicy.label(hasOrigin = true)
        )
    }

    /** 记录制：按钮不再置灰，blockReason 恒空串。 */
    @Test
    fun `blockReason 恒为空`() {
        val blocked = quality(allowed = false, kind = BLOCK_ACCURACY, reason = "精度 8.2m（>5m）")
        assertEquals("", OriginEditPolicy.blockReason(blocked, bypassed = false))
        assertEquals("", OriginEditPolicy.blockReason(blocked, bypassed = true))
        assertEquals("", OriginEditPolicy.blockReason(quality(allowed = true), bypassed = false))
    }

    @Test
    fun `重设由头常量与evidence口径一致`() {
        // 证据字段允许两个取值；v0.6.0 只会产出 manual，ageHint 留给 R7b 的提示上线后
        assertEquals("manual", OriginEditPolicy.RESET_REASON_MANUAL)
        assertEquals("ageHint", OriginEditPolicy.RESET_REASON_AGE_HINT)
    }
}
