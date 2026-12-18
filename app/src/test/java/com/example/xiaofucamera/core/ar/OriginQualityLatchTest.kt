package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 甲（12-14 / R12）：**质量门保持期**。
 *
 * ## 这组用例要钉死的那件事
 *
 * 保持期的目的是"把一次满足延长成一段可点的窗口"，但它同时开了一个后门：
 * 万一让 `ACC`/`SPREAD` 也被保持吸收，就等于"在走的窗口里设原点"重新放行——
 * 那正是 R7 立项要治的病（12-10 15:04：单帧精度 4.7m，前 10 秒坐标散 19.8m）。
 *
 * 所以 T2/T3 不是"顺手加的边界用例"，它们**是修法的成立条件**：
 * 这两条红了，甲就该整体回滚，而不是"调小保持期"。
 *
 * ## 为什么不断言具体毫秒
 *
 * 保持时长要现场定档（10/30/60s）。若把 `30_000` 写进断言，改档位就红一片，
 * 于是没人敢调参数（§3.4）。这里一律用 `latched.remainMillis` / `HOLD + 1` 这种
 * **关系**来写，钉的是"超时失效"这件事，不是那个数。
 */
class OriginQualityLatchTest {

    private val hold = 30_000L

    private fun latch() = OriginQualityLatch(holdMillis = hold)

    /** 全过的一帧。 */
    private fun pass() = OriginQuality(
        allowed = true,
        blockKind = BLOCK_NONE,
        blockReason = "",
        qualifiedFixes = 4,
        spreadM = 0.4,
        accuracyM = 4.9,
        fixAgeMillis = 800L
    )

    /** 被某一类判据拦住的一帧（其余字段保持"本来不错"）。 */
    private fun blocked(kind: String, reason: String = "原因") = OriginQuality(
        allowed = false,
        blockKind = kind,
        blockReason = reason,
        qualifiedFixes = 2,
        spreadM = 1.2,
        accuracyM = 4.9,
        fixAgeMillis = 4_000L
    )

    // ---- T1：吸收生效 ----

    @Test
    fun `T1 四门全过后_保持期内解龄置灰仍可点`() {
        val l = latch()
        val t0 = 1_000_000L
        l.onEvaluate(pass(), t0)
        val out = l.onEvaluate(blocked(BLOCK_FIX_AGE, "解龄 4s，等新解"), t0 + 1_000L)
        assertTrue("解龄是更新率的代理变量，保持期内必须被吸收", out.allowed)
        assertTrue("要能分辨'真通过'与'靠保持放行'", out.latched)
        assertEquals("原始拦住它的类别必须保留，否则事后无法归因", BLOCK_FIX_AGE, out.blockKind)
        assertEquals("保持中不能还挂着'等新解'——按钮是亮的，说等新解就是自相矛盾", "", out.blockReason)
    }

    @Test
    fun `T1b 合格解数不足同样被吸收`() {
        val l = latch()
        val t0 = 2_000_000L
        l.onEvaluate(pass(), t0)
        val out = l.onEvaluate(blocked(BLOCK_COUNT, "近10秒只 1 个合格解（需 3）"), t0 + 2_000L)
        assertTrue("COUNT 与 FIX_AGE 同源（更新率），同属可吸收", out.allowed)
        assertEquals(BLOCK_COUNT, out.blockKind)
    }

    // ---- T2 / T3：安全边界（这两条挂了 = 修法作废）----

    @Test
    fun `T2 保持期内精度置灰_立刻不可点`() {
        val l = latch()
        val t0 = 3_000_000L
        l.onEvaluate(pass(), t0)
        val out = l.onEvaluate(blocked(BLOCK_ACCURACY, "精度 18.4m，等稳定"), t0 + 1_000L)
        assertFalse("精度一破必须当场撤销：允许它被吸收 = R7 防线作废", out.allowed)
        assertTrue("撤销要留痕（瞬时标记）", out.revoked)
        assertFalse("撤销后不许还标着保持中", out.latched)
    }

    @Test
    fun `T3 保持期内离散置灰_立刻不可点`() {
        val l = latch()
        val t0 = 4_000_000L
        l.onEvaluate(pass(), t0)
        val out = l.onEvaluate(blocked(BLOCK_SPREAD, "近10秒坐标散 19.8m"), t0 + 1_000L)
        assertFalse("19.8m 那次事故的防线就是离散，最不能放宽的就是它", out.allowed)
        assertTrue(out.revoked)
    }

    // ---- T4：保持有时限 ----

    @Test
    fun `T4 超过保持期后不再放行`() {
        val l = latch()
        val t0 = 5_000_000L
        l.onEvaluate(pass(), t0)
        val inside = l.onEvaluate(blocked(BLOCK_FIX_AGE), t0 + hold)
        assertTrue("恰好到期这一帧仍在窗口内", inside.allowed)
        val outside = l.onEvaluate(blocked(BLOCK_FIX_AGE), t0 + hold + 1L)
        assertFalse("超时 1ms 即失效——保持是「有时限的窗口」，不是「永久放行」", outside.allowed)
        assertEquals("超时后回到原始判定", 0L, outside.latchRemainMillis)
    }

    @Test
    fun `T4b 剩余时间随时钟递减_不刷新`() {
        val l = latch()
        val t0 = 6_000_000L
        l.onEvaluate(pass(), t0)
        val a = l.onEvaluate(blocked(BLOCK_FIX_AGE), t0 + 1_000L)
        val b = l.onEvaluate(blocked(BLOCK_FIX_AGE), t0 + 20_000L)
        assertTrue("被吸收的帧不得刷新基准时刻，否则'保持 30s'会变成'只要不停灰就永远可点'", b.latchRemainMillis < a.latchRemainMillis)
    }

    // ---- T5：没有定位不能保持 ----

    @Test
    fun `T5 无定位立刻不可点且清空保持`() {
        val l = latch()
        val t0 = 7_000_000L
        l.onEvaluate(pass(), t0)
        val noFix = l.onEvaluate(blocked(BLOCK_NO_FIX, "还没定位"), t0 + 500L)
        assertFalse("没有定位就没有「位置」，保持期无从谈起", noFix.allowed)
        // 清空后，即便下一帧回到 FIX_AGE 也不能靠老基准续命
        val after = l.onEvaluate(blocked(BLOCK_FIX_AGE), t0 + 1_000L)
        assertFalse("NO_FIX 必须把基准一起清掉，不能只这一帧不给、下一帧又续上", after.allowed)
    }

    // ---- T6：可恢复，不是一次死 ----

    @Test
    fun `T6 撤销后再次全过_可重新进入保持`() {
        val l = latch()
        val t0 = 8_000_000L
        l.onEvaluate(pass(), t0)
        val revokedOnce = l.onEvaluate(blocked(BLOCK_ACCURACY), t0 + 1_000L)
        assertFalse(revokedOnce.allowed)
        l.onEvaluate(pass(), t0 + 2_000L)
        val again = l.onEvaluate(blocked(BLOCK_FIX_AGE), t0 + 3_000L)
        assertTrue("撤销是一次性的，不是永久拉黑——现场会反复进出窗口", again.allowed)
        assertTrue(again.latched)
    }

    @Test
    fun `T6b 从未全过时不会凭空放行`() {
        val l = latch()
        val out = l.onEvaluate(blocked(BLOCK_FIX_AGE), 9_000_000L)
        assertFalse("开局就灰的，保持期不能变魔术", out.allowed)
        assertFalse(out.latched)
    }

    // ---- T7：取证可读 ----

    @Test
    fun `T7 日志能分辨真通过_保持中_已撤销`() {
        val l = latch()
        val t0 = 10_000_000L
        val plain = l.onEvaluate(pass(), t0).logText()
        assertTrue("真通过不应带保持标记：$plain", plain.startsWith("原点质量门=通过 ") || plain == "原点质量门=通过")

        val latched = l.onEvaluate(blocked(BLOCK_FIX_AGE), t0 + 1_000L).logText()
        assertTrue("保持中必须写清吸的是哪条门：$latched", latched.contains("通过(保持中:FIX_AGE)"))
        assertTrue("剩余秒数要能看出来：$latched", latched.contains("保持剩="))

        val revoked = l.onEvaluate(blocked(BLOCK_ACCURACY), t0 + 2_000L).logText()
        assertTrue("撤销要留痕：$revoked", revoked.contains("置灰:ACC(已撤销)"))
        assertNotEquals("三种形态不能撞成同一句话", latched, revoked)
    }

    @Test
    fun `T7b 保持中不得再写原因`() {
        val l = latch()
        val t0 = 11_000_000L
        l.onEvaluate(pass(), t0)
        val text = l.onEvaluate(blocked(BLOCK_FIX_AGE, "解龄 4s，等新解"), t0 + 1_000L).logText()
        assertFalse("按钮是亮的，日志却写「等新解」= R10 的提示与写入不一致：$text", text.contains("等新解"))
    }

    // ---- T8：防后人手改集合 ----

    @Test
    fun `T8 可吸收集合只含更新率两条_且与撤销集合互斥`() {
        assertEquals(
            "保持期只允许吸收 FIX_AGE / COUNT；把 ACC 或 SPREAD 加进来 = 安全边界消失",
            setOf(BLOCK_FIX_AGE, BLOCK_COUNT),
            GateLatchConfig.ABSORB_BLOCK_KINDS
        )
        assertEquals(
            "三条必须撤销的判据缺一不可",
            setOf(BLOCK_ACCURACY, BLOCK_SPREAD, BLOCK_NO_FIX),
            GateLatchConfig.REVOKE_BLOCK_KINDS
        )
        assertTrue(
            "两个集合相交 = 同一条判据既吸收又撤销，行为随机",
            GateLatchConfig.ABSORB_BLOCK_KINDS.intersect(GateLatchConfig.REVOKE_BLOCK_KINDS).isEmpty()
        )
        assertFalse(GateLatchConfig.isAbsorbable(BLOCK_ACCURACY))
        assertFalse(GateLatchConfig.isAbsorbable(BLOCK_SPREAD))
        assertFalse(GateLatchConfig.isAbsorbable(BLOCK_NO_FIX))
        assertTrue(GateLatchConfig.isAbsorbable(BLOCK_FIX_AGE))
        assertTrue(GateLatchConfig.isAbsorbable(BLOCK_COUNT))
    }

    @Test
    fun `T8b 未知的拦截类别默认不吸收`() {
        assertFalse(
            "白名单必须是默认安全：将来新增 blockKind 时默认不被吸收，而不是被静默放行",
            GateLatchConfig.isAbsorbable("SOME_FUTURE_KIND")
        )
    }
}
