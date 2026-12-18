package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 「现在能不能设原点」的唯一结论（v0.3.6）。
 *
 * ## 这组用例要钉死的那件事
 *
 * 12-07 傍晚现场：进度条卡在 13%~63%，按「原点」却**设定成功**。
 * 也就是说界面上同时给出了两个矛盾判断（进度条说没好、门判据说好了）。
 * 根治办法是把"能不能设"收敛成 [ArOriginReadiness] 一个值，
 * 而进度条退回纯展示。所以这里的断言不是"文案好看"，是：
 *
 * 1. `ready` 与 [ArOriginGate.evaluate] **逐组同结论**（同一份入参不可能分歧）；
 * 2. 可设时不显示任何百分比（否则现场又会去等一个永远不会到 100% 的数字）；
 * 3. 四条回归锚点的拒/放与 v0.3.5 完全一致（修 bug 不许改变判据本身）。
 *
 * 夹具数值全部取自 12-07 的真实 CSV（acc / speed 逐位照抄），
 * 合成数据只能证明代码自洽，证明不了现场还会不会穿。
 */
class ArOriginReadinessTest {

    private val lon = 114.4852654
    private val lat = 29.6053591

    private fun readiness(
        lonDeg: Double = lon,
        latDeg: Double = lat,
        accuracyM: Double = 4.9,
        speedMps: Double? = 0.0,
        previousAccepted: ArOrigin? = null,
        positionHold: Boolean = false,
        holdFrames: Int = if (positionHold) PositionHoldTracker.REQUIRED_FRAMES else 1,
        hasFix: Boolean = true,
        fixAgeMillis: Long = ColdStartGate.UNKNOWN_AGE,
        originRestored: Boolean = false,
        originAgeMillis: Long = ArOriginReadiness.ORIGIN_AGE_UNKNOWN,
        fingerprint: FixFingerprintGate = FixFingerprintGate.NONE,
        thaw: ThawCheck = ThawCheck.NONE
    ) = ArOriginReadiness.evaluate(
        hasFix = hasFix,
        lonDeg = lonDeg,
        latDeg = latDeg,
        accuracyM = accuracyM,
        speedMps = speedMps,
        previousAccepted = previousAccepted,
        positionHold = positionHold,
        holdFrames = holdFrames,
        // v0.4.1（P3）：解龄从 ColdStartGate 进来（唯一来源），窗口外 processAlive=-1
        coldStart = ColdStartGate.NONE.copy(fixAgeMillis = fixAgeMillis),
        originRestored = originRestored,
        originAgeMillis = originAgeMillis,
        fingerprint = fingerprint,
        thaw = thaw
    )

    // ---- ① ready 与 gate 同结论（同结论是硬约束，不是"大致一致"）----

    @Test
    fun `ready与门判据逐组同结论`() {
        data class Case(
            val name: String,
            val acc: Double,
            val speed: Double?,
            val hold: Boolean,
            val prev: ArOrigin?
        )
        val prevSame = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 4.9, sampleCount = 1)
        val prevOther = ArOrigin(lonDeg = 114.4900000, latDeg = 29.6000000, accuracyM = 4.9)
        val cases = listOf(
            Case("普通达标", 4.9, 0.0, false, null),
            Case("12:35 acc30", 30.0, null, false, null),
            Case("12:36 acc18.3", 18.3, 0.567, false, null),
            Case("16:31 真挪动 0.80", 3.5, 0.80, false, null),
            Case("16:32 位置保持+冻结0.44", 3.2, 0.44, true, null),
            Case("16:47 位置保持但 acc30", 30.0, 0.44, true, null),
            Case("恰 0.1 速度（严格小于才放行）", 4.0, 0.100, false, null),
            Case("与上次原点完全同解", 4.9, 0.0, false, prevSame),
            Case("上次原点在别处", 4.9, 0.0, false, prevOther)
        )
        for (c in cases) {
            val gate = ArOriginGate.evaluate(
                lonDeg = lon,
                latDeg = lat,
                accuracyM = c.acc,
                speedMps = c.speed,
                previousAccepted = c.prev,
                positionHold = c.hold
            )
            val r = readiness(
                accuracyM = c.acc,
                speedMps = c.speed,
                previousAccepted = c.prev,
                positionHold = c.hold
            )
            assertEquals("${c.name}：rejection 必须与 gate 同值", gate, r.rejection)
            // 已有原点时 ready 一律 false（那是"重设"场景，不存在"就绪"）
            assertEquals(
                "${c.name}：ready 必须等于 无原点且判据通过",
                c.prev == null && gate == null,
                r.ready
            )
        }
    }

    @Test
    fun `同帧同参数调用两次结论一致`() {
        val a = readiness(accuracyM = 12.0, speedMps = 0.05)
        val b = readiness(accuracyM = 12.0, speedMps = 0.05)
        assertEquals(a, b)
    }

    // ---- ② 四条回归锚点（修 bug 不许动判据）----

    @Test
    fun `回归锚点_16点32冻结加假速度必须放行`() {
        // 16:32:23~16:33:43：81 秒 1 个坐标，speed 恒 0.438（冻住的历史值）
        val r = readiness(accuracyM = 3.2, speedMps = 0.438, positionHold = true, holdFrames = 60)
        assertNull(r.rejection)
        assertTrue(r.ready)
    }

    @Test
    fun `回归锚点_16点47位置保持但精度30仍须拒`() {
        // 站着不动 ≠ 这个解是准的：位置保持只让速度门失效，精度门照拦
        val r = readiness(accuracyM = 30.0, speedMps = 0.44, positionHold = true, holdFrames = 30)
        assertEquals(OriginRejection.ACCURACY, r.rejection)
        assertFalse(r.ready)
    }

    @Test
    fun `回归锚点_16点31真挪动0点80仍须拒`() {
        val r = readiness(accuracyM = 3.5, speedMps = 0.80, positionHold = false)
        assertEquals(OriginRejection.MOVING, r.rejection)
        assertFalse(r.ready)
    }

    @Test
    fun `回归锚点_桥上两次误采仍须拒`() {
        assertEquals(OriginRejection.ACCURACY, readiness(accuracyM = 30.0, speedMps = null).rejection)
        assertEquals(OriginRejection.ACCURACY, readiness(accuracyM = 18.3, speedMps = 0.567).rejection)
    }

    @Test
    fun `回归锚点_12点44分36秒的acc4点07必须通过`() {
        val r = readiness(accuracyM = 4.07, speedMps = 0.0)
        assertTrue(r.ready)
    }

    // ---- ③ 文案：两段各说一件事（v0.4.1 / P2 重写）----
    //
    // ⛔ 这一节的断言在 v0.4.1 被**反转并重写**：v0.3.6~v0.3.9 的 `statusText()` 是一行
    // 混排（"未就绪 · 设备在移动 0.80m/s（精度 3.5m）"），12-09 现场把它与上一行
    // 「沿用上次原点」连读成一句，误判成"原点丢了、界面在翻牌"。
    // 现在拆成 `原点:`（结论）+ `定位:`（原因）两段，断言也按两段写：
    // 结论段不许出现原因，原因段不许重复结论——**两段各说一件事**才是这次要钉的东西。

    @Test
    fun `可设时左段说明可设且不含百分比`() {
        val text = readiness(accuracyM = 4.9).originStatusText(progress = 0.63)
        assertTrue("应为「原点:未设 · 可设(4.9m)」但实际：$text", text.startsWith("原点:未设 · 可设"))
        assertTrue("可设时不得出现百分比（那会诱导等一个到不了的 100%）：$text", !text.contains("%"))
        assertTrue(text.contains("4.9m"))
    }

    @Test
    fun `不可设时左段只说结论_原因在右段`() {
        val r = readiness(accuracyM = 30.0, speedMps = null)
        val origin = r.originStatusText()
        val loc = r.locationStatusText()
        assertEquals("原点:未设 · 受阻", origin)
        // 精度门的数值只出现在右段（原因段），左段不许再抄一遍
        assertTrue("右段要写明实测精度：$loc", loc.contains("精度差") && loc.contains("30m"))
        assertFalse("左段不许出现原因（两段各说一件事）：$origin", origin.contains("30"))

        val moving = readiness(accuracyM = 3.5, speedMps = 0.80).locationStatusText()
        assertTrue("要写明速度与数值：$moving", moving.contains("在移动") && moving.contains("0.80"))
    }

    @Test
    fun `有原点时左段说明可重设且统一写沿用`() {
        val prev = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 4.9)
        val set = readiness(accuracyM = 4.9, previousAccepted = prev).originStatusText()
        // ⛔ 这条断言在 v0.3.9 被**反转**（12-08 晚裁定 ④ 选方案①）：
        // 原来要求"有原点时这一行为空"，导致设过原点后面板恒为空白。
        assertTrue("有原点时要说清能重设：$set", set.contains("重设"))

        // 0.8.6（用户拍板 12-17）："已设置了就是沿用"——不再区分已设/沿用上次。
        assertTrue("已设也写沿用：$set", set.contains("原点:沿用"))
        val restored = readiness(
            accuracyM = 4.9,
            previousAccepted = prev,
            originRestored = true
        ).originStatusText()
        assertTrue("沿用（跨场/重启）同样写沿用：$restored", restored.contains("原点:沿用"))
    }

    @Test
    fun `不可设时进度作为括注出现_可设时不出现`() {
        val blockedText = readiness(accuracyM = 20.0, speedMps = 0.0)
            .originStatusText(progress = 0.63)
        assertTrue("不可设时应补充自动采集进度：$blockedText", blockedText.contains("采集63%"))
        val doneText = readiness(accuracyM = 4.9).originStatusText(progress = 1.0)
        assertFalse(doneText.contains("采集"))
    }

    @Test
    fun `无定位时两段各自说清`() {
        val r = readiness(hasFix = false)
        assertFalse(r.ready)
        assertEquals("原点:未设", r.originStatusText())
        assertEquals("定位:尚无定位", r.locationStatusText())
        assertEquals(ArOriginReadiness.Tone.BLOCKED, r.tone)
    }

    @Test
    fun `色调用三档区分`() {
        assertEquals(ArOriginReadiness.Tone.READY, readiness().tone)
        assertEquals(
            ArOriginReadiness.Tone.BLOCKED,
            readiness(accuracyM = 30.0).tone
        )
        assertEquals(
            ArOriginReadiness.Tone.INFO,
            readiness(previousAccepted = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 4.9)).tone
        )
    }

    // ---- ④ 锚点文案契约（Q2）----

    @Test
    fun `锚点零偏移文案说的是校准偏移而不是故障`() {
        val text = ArAnchorHint.NEEDS_CALIBRATION
        assertTrue("必须说明锚点存什么：$text", text.contains("校准偏移"))
        assertTrue("必须给出下一步：$text", text.contains("请先校准图斑"))
        assertTrue("不得再出现'还没有任何偏移'这种像故障的措辞：$text", !text.contains("还没有任何偏移"))
    }

    // ---- ⑤ 被拒 Snackbar 必须带数值（v0.3.7 现场验收硬标准）----

    @Test
    fun `精度被拒的提示带具体精度值`() {
        val r = readiness(accuracyM = 30.0)
        val text = r.rejectText()
        assertTrue("要能看出拦在哪：$text", text.contains("定位精度超出"))
        assertTrue("必须带具体精度值，否则事后分不清精度门与无定位：$text", text.contains("30.0m"))
        assertEquals("口径与面板状态行同词", "原点未设定：定位精度超出 15m · 精度 30.0m", text)
    }

    @Test
    fun `速度被拒的提示带速度值且不出现双括号`() {
        // 0.8.4 起速度门 0.5：0.44 属城市多径报速常态（12-16 判读），须放行——用 0.62 钉"在走"文案
        val r = readiness(accuracyM = 6.4, speedMps = 0.62)
        val text = r.rejectText()
        assertTrue(text.contains("设备在移动 0.62m/s"))
        assertTrue(text.contains("精度 6.4m"))
        assertFalse("双括号读起来像嵌套报错：$text", text.contains("）（"))
    }

    @Test
    fun `粘滞被拒的提示说清是同一份解`() {
        // 精度必须达标（≤15m），否则先被精度门拦下，测不到粘滞门
        val r = readiness(
            accuracyM = 4.9,
            previousAccepted = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 4.9)
        )
        assertEquals(OriginRejection.STALE_CACHE, r.rejection)
        val text = r.rejectText()
        assertTrue(text.contains("同一份解"))
        assertTrue(text.contains("精度 4.9m"))
    }

    @Test
    fun `无定位时不报精度_说没定位就够`() {
        assertEquals("原点未设定：还没有定位", readiness(hasFix = false).rejectText())
    }

    // ---- v0.3.9：两条新判据的现场提示必须"告诉用户怎么办" ----

    /**
     * 指纹被拒的提示必须含"走动"。
     *
     * 现场最容易卡死的就是这一条：用户看到"点不动"，不知道是设备坏了还是自己该做什么。
     * 裁定给的原话是"疑似位置未更新，请走动 1~2 米后重试"，这里钉住"走动"两个字——
     * 文案可以被改写，但**不能丢掉那个动作指引**。
     */
    @Test
    fun `指纹被拒的提示必须告诉用户走动`() {
        val r = readiness(
            accuracyM = 4.9,
            speedMps = 0.0,
            positionHold = true,
            fingerprint = FixFingerprintGate(sameFrames = 3, alreadyRejected = false)
        )
        assertEquals(OriginRejection.FINGERPRINT_HOLD, r.rejection)
        val text = r.rejectText()
        assertTrue("必须说明疑似位置未更新：$text", text.contains("位置未更新"))
        assertTrue("必须给出动作指引：$text", text.contains("走动"))
    }

    /** 解冻跳变的提示要带上真实跳变距离（"距解冻前 26.6m"比"定位刚跳变"更能解释现场）。 */
    @Test
    fun `解冻跳变的提示带出距离`() {
        val r = readiness(
            latDeg = lat + 0.00024,
            accuracyM = 8.0,
            speedMps = 0.0,
            thaw = ThawCheck(FrozenFix(lonDeg = lon, latDeg = lat, accuracyM = 4.9))
        )
        assertEquals(OriginRejection.THAW_JUMP, r.rejection)
        val text = r.rejectText()
        assertTrue("要有跳变距离：$text", text.contains("26."))
    }

    // ---- v0.3.9 方案①：有原点时状态行不许留空 ----

    /**
     * 有原点时状态行必须说明"能不能重设"。
     *
     * 12-08 用户报「界面没有已就绪 · 可设原点」的直接原因就是这一行返回了空串，
     * 再被 `!originSet` 前置挡掉，面板在设过原点之后**恒为空白**。
     * 空白与"状态没刷新"在屏幕上无法区分，所以这里钉住非空 + 含"重设"。
     */
    @Test
    fun `有原点时状态行说明可重设而不是空串`() {
        val r = readiness(
            accuracyM = 4.9,
            previousAccepted = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 4.9)
        )
        val text = r.originStatusText()
        assertFalse("有原点时不许留空", text.isBlank())
        assertTrue("要说清能重设：$text", text.contains("重设"))
    }

    /** 有原点但当前帧判据不过：说"可重设"却点不动更糟，必须把阻碍摆出来。 */
    @Test
    fun `有原点但当前帧不达标时说明重设受阻`() {
        val r = readiness(
            accuracyM = 30.0,
            previousAccepted = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 4.9)
        )
        val origin = r.originStatusText()
        assertTrue("要点出受阻：$origin", origin.contains("受阻"))
        // v0.4.1（P2）：原因只在右段出现，左段不再重复一遍
        assertTrue("原因在右段：${r.locationStatusText()}", r.locationStatusText().contains("精度差"))
    }

    // ---- v0.4.1：三套门统一口径 + 停摆换出口（P2②③）----

    /**
     * 粘滞门与指纹门在界面上必须是**同一句话**。
     *
     * 12-09 的判读事故里，"与上次原点同一份解（疑似缓存）"和"疑似位置未更新，请走动"
     * 说的其实是同一件事，却给了现场两种措辞——于是被读成"两个不同的故障在轮流出现"。
     * 差别只该留在日志 `rejectedBy=` 里（给分析用），界面上是同一件事。
     */
    @Test
    fun `与原点同位置单独成句_不再与指纹门混为一谈`() {
        // ⛔ v0.5.9（R10）**修订了 P2②** 在这里的口径。
        //
        // P2② 的原意是"同一件事不许有三种说法"：粘滞门与指纹门在**无原点**时
        // 共用 `staleHint()`（"位置未更新 · 走动1~2米重试"），这点没变。
        //
        // 但 `STALE_CACHE` 的判据是"与**现原点**逐位相同"（`previousAccepted` 就是原点），
        // 所以它**必然**发生在"已有原点"时，物理事由是"你还站在原点旁"，不是"位置没更新"。
        // 12-10 取证：写入成功后 0~2 秒内，状态行立刻改口喊"走动1~2米重试"（12 次里 8 次）——
        // 刚设完基准就让人走开，等于把人从基准上支走。所以这一条单独成句、**不给行动指令**。
        val prev = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 4.9)
        val stale = readiness(accuracyM = 4.9, previousAccepted = prev)
        val fingerprint = readiness(
            accuracyM = 4.9,
            speedMps = 0.0,
            positionHold = true,
            fingerprint = FixFingerprintGate(sameFrames = 3, alreadyRejected = false)
        )
        assertEquals(OriginRejection.STALE_CACHE, stale.rejection)
        assertEquals(OriginRejection.FINGERPRINT_HOLD, fingerprint.rejection)
        assertFalse(
            "同位置只是现状，不许给行动指令：${stale.locationStatusText()}",
            stale.locationStatusText().contains("走动")
        )
        assertTrue(
            "要报出「与原点同位置」这个事实：${stale.locationStatusText()}",
            stale.locationStatusText().contains("与原点同位置")
        )
        assertTrue(
            "指纹门（无原点）仍要给动作指引：${fingerprint.locationStatusText()}",
            fingerprint.locationStatusText().contains("走动")
        )
    }

    /**
     * 芯片停摆时**不许再让用户走动**（P2③）。
     *
     * 解龄 57.8 秒（12-09 09:15:51 实测）时芯片根本没在出解，走动不会产生任何新解，
     * 让人"走两步"是把人支去白跑。提示必须换成"稍候或移至开阔处"。
     */
    @Test
    fun `停摆时的提示是稍候而不是走动`() {
        val r = readiness(
            accuracyM = 4.9,
            speedMps = 0.0,
            positionHold = true,
            fixAgeMillis = 57_800L,
            fingerprint = FixFingerprintGate(sameFrames = 9, alreadyRejected = false)
        )
        val loc = r.locationStatusText()
        assertTrue("停摆要先说清「多久没更新」：$loc", loc.contains("超过30秒未更新"))
        assertTrue("要给出正确出口：$loc", loc.contains("稍候") || loc.contains("开阔"))
        val snack = r.rejectText()
        assertTrue("Snackbar 同样不许让人走动：$snack", !snack.contains("走动"))
        assertTrue("Snackbar 要给出稍候/开阔处：$snack", snack.contains("稍候"))
    }

    // ---- v0.4.1（P3）：定位过旧不许设原点 ----

    /**
     * 解龄 > 30 秒 → `FIX_TOO_OLD`，提示"定位过旧"。
     *
     * 回放 12-09 09:15:51：`acc=4.9 speed=0.01 holdFrames=58 fixAgeMs=57800`，
     * 三条老判据全部放行，原点落在一个 57.8 秒前的坐标上。
     */
    @Test
    fun `解龄超过30秒的解必须拒设原点`() {
        val r = readiness(accuracyM = 4.9, speedMps = 0.01, positionHold = true, fixAgeMillis = 57_800L)
        assertEquals(OriginRejection.FIX_TOO_OLD, r.rejection)
        assertFalse(r.ready)
        val text = r.rejectText()
        assertTrue("提示必须说「定位过旧」：$text", text.contains("定位过旧"))
        assertTrue("要带出多久没更新：$text", text.contains("57"))
        assertTrue("要给出现场出口（飞行模式重置）：$text", text.contains("飞行模式"))
    }

    /** 30 秒整**不算**过旧（边界严格大于），29.9 秒同样放行。 */
    @Test
    fun `解龄边界三十秒整仍放行`() {
        assertNull(
            "恰 30.000 秒不属于「过旧」",
            readiness(accuracyM = 4.9, speedMps = 0.0, fixAgeMillis = 30_000L).rejection
        )
        assertNull(readiness(accuracyM = 4.9, speedMps = 0.0, fixAgeMillis = 29_900L).rejection)
        assertEquals(
            OriginRejection.FIX_TOO_OLD,
            readiness(accuracyM = 4.9, speedMps = 0.0, fixAgeMillis = 30_001L).rejection
        )
    }

    /** 解龄未知（设备没给 time）不参与判定——不能凭一个不知道的数字拒绝现场。 */
    @Test
    fun `解龄未知时不拒`() {
        assertNull(
            readiness(accuracyM = 4.9, speedMps = 0.0, fixAgeMillis = ColdStartGate.UNKNOWN_AGE).rejection
        )
    }

    // ---- v0.5.9（R10）：提示必须与**实际写入行为**一致 ----

    /**
     * 有原点时点「原点」被拒：不许再说"原点未设定"。
     *
     * 12-10 现场取证：7 次"写入成功时上一条被拒提示仍在屏上"（`SnackbarDuration.Long` = 10s），
     * 其中 5 次写入坐标与该次被拒坐标**逐位相同**——同一份解先被拒、再点一次被接受。
     * 人看到的是「原点未设定」，状态行同时写着「原点:已设」，两条提示互相打架。
     */
    @Test
    fun `有原点被拒时提示不说原点未设定`() {
        val r = readiness(
            accuracyM = 30.0,
            previousAccepted = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 4.9)
        )
        val text = r.rejectText()
        assertFalse("原点明明设着（旧的那个在用），不许说未设定：$text", text.contains("原点未设定"))
        assertTrue("要说清这次没换：$text", text.contains("仍是上一次那个"))
        assertTrue("原因与数值仍要带：$text", text.contains("定位精度超出") && text.contains("30.0m"))
    }

    /** 无原点时保持原口径（回归，别把"未设定"三个字一起删了）。 */
    @Test
    fun `无原点被拒时仍说原点未设定`() {
        val text = readiness(accuracyM = 30.0).rejectText()
        assertTrue("无原点时口径不变：$text", text.startsWith("原点未设定："))
    }

    /**
     * 与原点同坐标：文案不许出现"缓存"，状态行不许再喊"走动"。
     *
     * `STALE_CACHE` 的判据是"与**现原点**逐位相同"（`previousAccepted` 就是原点），
     * 有原点时它的物理事由是"你还站在原点旁"，不是跨进程缓存旧解。
     * 12-10 16:27:08 那次距写入仅 **1.8 秒**被判"疑似缓存陈旧解"，物理上不可能。
     */
    @Test
    fun `与原点同坐标时不提缓存也不喊走动`() {
        val r = readiness(
            accuracyM = 4.9,
            speedMps = 0.0,
            previousAccepted = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 4.9)
        )
        assertEquals(OriginRejection.STALE_CACHE, r.rejection)
        val snack = r.rejectText()
        assertFalse("有原点时不许出现「缓存」归因：$snack", snack.contains("缓存"))
        assertTrue("要说清是同一坐标：$snack", snack.contains("同一坐标"))
        assertTrue("要给出真出路（换位置才走动）：$snack", snack.contains("走动 1~2 米"))

        val loc = r.locationStatusText()
        assertFalse("刚设完原点就让人走动 = 把人从基准上支走：$loc", loc.contains("走动"))
        assertTrue("只报现状：$loc", loc.contains("与原点同位置") && loc.contains("4.9m"))
    }

    /**
     * 没有原点时「位置未更新」仍要给动作指引（12-09 裁定：告诉用户怎么办）。
     * 这里钉住"另一条分支没被上一处改动误伤"。
     */
    @Test
    fun `无原点时位置未更新仍给走动指引`() {
        val r = readiness(
            accuracyM = 4.9,
            speedMps = 0.0,
            positionHold = true,
            fingerprint = FixFingerprintGate(sameFrames = 3, alreadyRejected = false)
        )
        assertEquals(OriginRejection.FINGERPRINT_HOLD, r.rejection)
        val loc = r.locationStatusText()
        assertTrue("没有原点时走动能拿到新解：$loc", loc.contains("走动"))
    }

    /**
     * 成功语必须与"同一帧的被拒语"**不同**——这是"顶掉旧提示"的机制前提。
     *
     * `_errorMessage` 是 `StateFlow`：值相同就不会发射，`LaunchedEffect(errorMessage)`
     * 也不会重启，屏上那条旧的"被拒"提示就会一直挂到 10 秒自然到期。
     * 所以"写入成功→发确认语"能清残留，靠的就是这两句话不可能是同一个字符串。
     */
    @Test
    fun `成功语与同一帧的被拒语不同`() {
        val r = readiness(
            accuracyM = 4.9,
            speedMps = 0.0,
            previousAccepted = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 4.9)
        )
        val reject = r.rejectText()
        val accept = ArOriginReadiness.acceptedText(4.9)
        assertTrue("两句必须不同，否则 StateFlow 不发射、旧提示顶不掉：$reject / $accept", reject != accept)
        assertFalse("成功语不许带被拒口径：$accept", accept.contains("仍是上一次"))
    }

    /** 写入成功后的确认语：必须有"已设"，不许出现"未设定"。 */
    @Test
    fun `写入成功的确认语说明已设且带精度`() {
        val text = ArOriginReadiness.acceptedText(4.9)
        assertTrue("要明确成功：$text", text.contains("原点已设"))
        assertTrue("要带精度：$text", text.contains("4.9m"))
        assertFalse("成功语里不许出现被拒口径：$text", text.contains("未设定"))
        assertTrue("精度未知时也要能看：${ArOriginReadiness.acceptedText(Double.NaN)}",
            ArOriginReadiness.acceptedText(Double.NaN).contains("未知"))
    }

    // ---- v0.6.0（R9）：原点存活状态必须当场看得见 ----

    /**
     * 12-10 七段 D 全部沿用 15:02:36 设的那个原点，最老 **955 秒**，
     * 而界面上只有"沿用上次"四个字——这件事必须变成界面事实。
     */
    @Test
    fun `有原点时状态行写出沿用多少秒前`() {
        val r = readiness(
            // 精度刻意取 3.1m：与当前帧 4.9m 不同，避开 STALE_CACHE（那一条会写"重设受阻"）
            previousAccepted = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 3.1),
            originAgeMillis = 12_000L
        )
        val text = r.originStatusText()
        assertTrue("要带年龄：$text", text.contains("沿用 12秒前"))
        assertTrue("结论不变：$text", text.contains("可重设"))
    }

    @Test
    fun `沿用跨场原点时状态行同样写沿用多少分钟前`() {
        val r = readiness(
            previousAccepted = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 4.9),
            originRestored = true,
            originAgeMillis = 955_000L
        )
        val text = r.originStatusText()
        assertTrue("955 秒要读成 15 分钟（下取整，宁可晚喊）：$text", text.contains("沿用 15分钟前"))
        assertFalse("0.8.6 起不再有「沿用自」措辞：$text", text.contains("沿用自"))
    }

    /** 年龄未知（旧持久化数据没有建立时刻）：只写沿用，⛔ 不许写「0秒前」。 */
    @Test
    fun `年龄未知时不许编一个零秒`() {
        val r = readiness(previousAccepted = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 3.1))
        val text = r.originStatusText()
        assertEquals("原点:沿用 · 可重设", text)
        assertFalse("不许出现 0秒：$text", text.contains("0秒"))
    }

    @Test
    fun `年龄文本三档边界`() {
        assertEquals(" 59秒前", ArOriginReadiness.originAgeText(59_000L))
        assertEquals(" 1分钟前", ArOriginReadiness.originAgeText(60_000L))
        assertEquals(" 59分钟前", ArOriginReadiness.originAgeText(3_599_000L))
        assertEquals(" 1小时前", ArOriginReadiness.originAgeText(3_600_000L))
        assertEquals("未知就不写", "", ArOriginReadiness.originAgeText(-1L))
    }

    /** 重设后的确认语要与首次不同——现场要能区分"换掉了旧基准"与"新建了基准"。 */
    @Test
    fun `重设成功语与首次不同`() {
        val first = ArOriginReadiness.acceptedText(4.9)
        val reset = ArOriginReadiness.acceptedText(4.9, reset = true)
        assertTrue("首次：$first", first.contains("原点已设"))
        assertTrue("重设：$reset", reset.contains("原点已重设"))
        assertFalse("重设不能说成「已设」：$reset", reset.contains("原点已设"))
        assertTrue("精度照样要带：$reset", reset.contains("4.9m"))
    }
}
