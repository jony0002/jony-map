package com.example.xiaofucamera.core.test

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.PI

/**
 * TestMode 判据引擎的单测（v0.5.0）。
 *
 * ## 为什么这些用例盯的是"边界"而不是"典型值"
 *
 * 这一层只做初筛，判错的代价是**现场把一项合格的验收划掉**（漏掉真缺陷）。
 * 所以每条判据都要钉住三件事：
 * 1. 典型合格样本 → 过（不能把合格判成不过，否则整趟白跑）；
 * 2. 阈值外侧一点点 → 不过（判据真的在判，不是恒真）；
 * 3. 数据不够 → 证据不足（不能把"没测"说成"不过"）。
 *
 * 第 3 条尤其重要：12-09 的 `FIX_TOO_OLD=0` 就被读成了"P3 坏了"，
 * 实际是那次根本没等到停摆——**"没测到"与"不达标"必须分开**。
 */
class TestJudgeTest {

    private val lat0 = 29.6051258
    private val lon0 = 114.4849716
    private val metersPerDegLat = 111_320.0

    /** 米 → 经度度数（该纬度下）。 */
    private fun dLon(eastM: Double): Double =
        eastM / (metersPerDegLat * cos(lat0 * PI / 180.0))

    private fun dLat(northM: Double): Double = northM / metersPerDegLat

    /**
     * 造一帧。
     *
     * `raw*` 与 `fin*` 分开给：⑧ 的正确证据正是"raw 在抖、final 钉住"，
     * 如果两者绑在一起，就永远测不出这条设计意图有没有被实现。
     */
    private fun frame(
        t: Long,
        finEast: Double = 0.0,
        finNorth: Double = 0.0,
        rawEast: Double = finEast,
        rawNorth: Double = finNorth,
        fixTime: Long = t,
        frozen: Boolean = false,
        thawHold: Boolean = false,
        acc: Double = 4.0,
        fixAge: Long = 500L,
        loc: String = "定位:正常(4m)",
        origin: String = "原点:已设 · 可重设",
        visible: Boolean = true,
        azimuth: Double = 0.0
    ) = TestFrame(
        wallMillis = t,
        fixTimeMillis = fixTime,
        rawLonDeg = lon0 + dLon(rawEast),
        rawLatDeg = lat0 + dLat(rawNorth),
        finalLonDeg = lon0 + dLon(finEast),
        finalLatDeg = lat0 + dLat(finNorth),
        accuracyM = acc,
        speedMps = 0.0,
        gateState = "正常",
        frozen = frozen,
        thawHold = thawHold,
        thawJumpM = Double.NaN,
        fixAgeMillis = fixAge,
        locStatus = loc,
        originStatus = origin,
        ringVisible = visible,
        azimuthDeg = azimuth
    )

    // ---------------------------------------------------------------- ⑧ 站定

    @Test
    fun `站定_final钉住而raw在抖_必须判过`() {
        // 30 秒站定：final 一个字节不动，raw 每帧抖 8cm（位置保持期的真实形态）
        val frames = (0 until 30).map { i ->
            frame(
                t = i * 1000L,
                finEast = 0.0, finNorth = 0.0,
                rawEast = if (i % 2 == 0) 0.0 else 0.08,
                rawNorth = if (i % 3 == 0) 0.05 else 0.0,
                frozen = true,
                fixTime = (i / 2) * 2000L
            )
        }
        val v = TestJudge.evaluate(TestId.STAND_STILL, frames, emptyList(), 0L)
        assertEquals("raw 抖而 final 钉 = 守卫在工作，必须判过：${v.headline}", TestStatus.PASS, v.status)
        assertEquals("final 唯一值", "1", v.evidence.first { it.first == "uniqueFinal" }.second)
    }

    @Test
    fun `站定_路径超过半米_必须判不过`() {
        // 每帧漂 3cm，30 帧 = 0.87m > 0.5m
        val frames = (0 until 30).map { i -> frame(t = i * 1000L, finEast = i * 0.03) }
        val v = TestJudge.evaluate(TestId.STAND_STILL, frames, emptyList(), 0L)
        assertEquals(TestStatus.FAIL, v.status)
    }

    @Test
    fun `站定_帧太少_是证据不足而不是不过`() {
        val frames = (0 until 3).map { i -> frame(t = i * 1000L) }
        val v = TestJudge.evaluate(TestId.STAND_STILL, frames, emptyList(), 0L)
        assertEquals(TestStatus.INSUFFICIENT, v.status)
    }

    // ---------------------------------------------------------------- ⑨ 走动

    @Test
    fun `走动_中位接近两秒步行距离_判过`() {
        // 2 秒一帧、每帧走 2.8m（= 1.4m/s × 2s），12 步
        val frames = (0 until 13).map { i -> frame(t = i * 2000L, finEast = i * 2.8) }
        val v = TestJudge.evaluate(TestId.WALK, frames, emptyList(), 0L)
        assertEquals(TestStatus.PASS, v.status)
        assertEquals("2.80", v.evidence.first { it.first == "stepMedianM" }.second)
    }

    @Test
    fun `走动_出现十米以上单步_判不过`() {
        val frames = mutableListOf<TestFrame>()
        var east = 0.0
        (0 until 10).forEach { i ->
            if (i == 5) east += 12.0 else if (i > 0) east += 2.8
            frames += frame(t = i * 2000L, finEast = east)
        }
        val v = TestJudge.evaluate(TestId.WALK, frames, emptyList(), 0L)
        assertEquals(TestStatus.FAIL, v.status)
    }

    // ---------------------------------------------------------------- E-1 弧线

    /**
     * 造一段 E-1 弧线：1Hz 采帧，每 [framesPerFix] 帧一个新解，每个解向东挪 [stepM] 米。
     *
     * 为什么要 `framesPerFix`：解与帧是两个概念（2s/解、1Hz 采样），解与帧 1:1 会让
     * "解数"与"帧数"永远相等，测不出 [TestJudge.fixCount] 有没有真的按 `fixTime` 去重。
     *
     * @param stillAfterFix 从这个解起坐标不再变（造"停摆凑数"：解在来、位置不动）
     * @param frozenFrameIndex 让这一帧标记为冻结（-1 = 不冻）
     */
    private fun arcFrames(
        fixCount: Int,
        stepM: Double = 0.5,
        framesPerFix: Int = 2,
        stillAfterFix: Int = Int.MAX_VALUE,
        frozenFrameIndex: Int = -1
    ): List<TestFrame> {
        val frames = mutableListOf<TestFrame>()
        var t = 0L
        for (f in 0 until fixCount) {
            val east = (if (f < stillAfterFix) f else stillAfterFix) * stepM
            repeat(framesPerFix) {
                frames += frame(
                    t = t,
                    finEast = east,
                    // fixTime 必须 >0：0 在 fixCount 里被当成"没有时间戳"排除
                    fixTime = (f + 1) * 2000L,
                    frozen = frames.size == frozenFrameIndex
                )
                t += 1000L
            }
        }
        return frames
    }

    @Test
    fun `E1_四十秒十米二十一个解_判过`() {
        // 典型合格样本：42 帧 / 41s / 每解 0.5m / 21 个解 → 路径 10m、坐标 21 个
        val v = TestJudge.evaluate(TestId.ARC, arcFrames(fixCount = 21), emptyList(), 0L)
        assertEquals("应判过：${v.headline}", TestStatus.PASS, v.status)
        assertEquals("21", v.evidence.first { it.first == "fixes" }.second)
        assertEquals("21", v.evidence.first { it.first == "uniqueFinal" }.second)
    }

    @Test
    fun `E1_时长不到四十秒_是证据不足不是不过`() {
        // 21 个解但只走了 19 秒（每帧一个解）——没照脚本走完
        val v = TestJudge.evaluate(
            TestId.ARC, arcFrames(fixCount = 21, framesPerFix = 1), emptyList(), 0L
        )
        assertEquals("没走够时长应判证据不足：${v.headline}", TestStatus.INSUFFICIENT, v.status)
        assertTrue("应当点名时长不足：${v.headline}", v.headline.contains("没走完脚本"))
    }

    @Test
    fun `E1_十个解刚好达标_判过`() {
        // 门槛 12-09 由 15 下调到 10。这条专钉门槛本身 —— 谁把常量改回去，这里第一个红。
        val v = TestJudge.evaluate(
            TestId.ARC, arcFrames(fixCount = 10, stepM = 1.0, framesPerFix = 5), emptyList(), 0L
        )
        assertEquals("10", v.evidence.first { it.first == "fixes" }.second)
        assertEquals("应判过：${v.headline}", TestStatus.PASS, v.status)
    }

    @Test
    fun `E1_九个解差一个_判不过`() {
        val v = TestJudge.evaluate(
            TestId.ARC, arcFrames(fixCount = 9, stepM = 1.0, framesPerFix = 5), emptyList(), 0L
        )
        assertEquals("9", v.evidence.first { it.first == "fixes" }.second)
        assertEquals(TestStatus.FAIL, v.status)
        assertTrue("应当点名解数不足：${v.headline}", v.headline.contains("少于"))
    }

    @Test
    fun `E1_路径超过十五米_判不过`() {
        // 21 个解 × 0.8m = 16m > 15m
        val v = TestJudge.evaluate(TestId.ARC, arcFrames(fixCount = 21, stepM = 0.8), emptyList(), 0L)
        assertEquals(TestStatus.FAIL, v.status)
        assertTrue("应当点名路径超限：${v.headline}", v.headline.contains("超 15m"))
    }

    @Test
    fun `E1_停摆凑数_二十三个解只三个坐标_判证据不足`() {
        // 12-10 真实形态：解数够（23）、时长够（45s），但坐标只有 3 个（芯片位置保持）。
        // 解数这道门单独用会被骗 —— fixCount 按 Location.time 去重，芯片冻住时 time 照变。
        val frames = arcFrames(fixCount = 23, stepM = 1.2, stillAfterFix = 2)
        val v = TestJudge.evaluate(TestId.ARC, frames, emptyList(), 0L)
        assertEquals("23", v.evidence.first { it.first == "fixes" }.second)
        assertEquals("3", v.evidence.first { it.first == "uniqueFinal" }.second)
        assertEquals("停摆凑数应判证据不足：${v.headline}", TestStatus.INSUFFICIENT, v.status)
        assertTrue("应当点名坐标不足：${v.headline}", v.headline.contains("停摆凑数"))
    }

    @Test
    fun `E1_冻结一帧就判不过_因为那一秒的方位不可用`() {
        val v = TestJudge.evaluate(
            TestId.ARC, arcFrames(fixCount = 21, frozenFrameIndex = 7), emptyList(), 0L
        )
        assertEquals(TestStatus.FAIL, v.status)
    }

    @Test
    fun `E1_同一份解采到多帧只算一个解`() {
        // 60 帧但只有 5 个不同的 Location.time —— 1Hz 采样、多秒一解
        val v = TestJudge.evaluate(
            TestId.ARC, arcFrames(fixCount = 5, stepM = 1.0, framesPerFix = 12), emptyList(), 0L
        )
        assertEquals("按 fixTime 去重", "5", v.evidence.first { it.first == "fixes" }.second)
        assertEquals(TestStatus.FAIL, v.status)
    }

    // ---------------------------------------------------------------- D 回环

    /**
     * 造一段**真的走了一圈**的 D 回环：起点站定 10s → 绕一圈（周长 ≈37m）→ 终点站定 10s。
     *
     * ⛔ 12-10 之后不能再拿"只走 1m"的夹具测闭合差了：v0.5.4 起路径 <20m 直接判
     * 证据不足（R5）。原来那几条夹具路径只有 1~3m，走不到判定那一层。
     *
     * @param tailEast 终点相对起点的东向偏移（米）= 闭合差
     * @param jumpAtStep 第几步插入一次大跳变（-1 = 不插）
     */
    private fun loopFrames(
        tailEast: Double = 0.0,
        tailNorth: Double = 0.0,
        jumpAtStep: Int = -1,
        jumpM: Double = 0.0
    ): List<TestFrame> {
        val frames = mutableListOf<TestFrame>()
        // 0~10s：起点站定
        (0..10).forEach { frames += frame(t = it * 1000L) }
        // 11~29s：绕一圈（半径 6m，19 步，步长 ≈1.98m，周长 ≈37.5m）
        (1..19).forEach { i ->
            val ang = i * 2 * PI / 19.0
            var east = 6.0 * kotlin.math.sin(ang)
            if (i == jumpAtStep) east += jumpM
            frames += frame(t = (10 + i) * 1000L, finEast = east, finNorth = 6.0 * (1 - kotlin.math.cos(ang)))
        }
        // 30~40s：踩回记号站定
        (30..40).forEach {
            frames += frame(t = it * 1000L, finEast = tailEast, finNorth = tailNorth)
        }
        return frames
    }

    @Test
    fun `D回环_首尾都在记号上_判过`() {
        // 终点距起点 0.4m，在 1.5m 内；路径 ≈37.9m 远超 20m 前置
        val v = TestJudge.evaluate(TestId.LOOP, loopFrames(tailEast = 0.4), emptyList(), 0L)
        assertEquals("闭合差 0.4m 应判过：${v.headline}", TestStatus.PASS, v.status)
    }

    @Test
    fun `D回环_首尾差三米_判不过`() {
        val v = TestJudge.evaluate(TestId.LOOP, loopFrames(tailEast = 3.0), emptyList(), 0L)
        assertEquals("3m 超 1.5m 应判不过：${v.headline}", TestStatus.FAIL, v.status)
    }

    @Test
    fun `D回环_一比二米在一点五以内_判过`() {
        // 12-10 校准后的新边界：真机最准那次 1.154m 落在新线内
        val v = TestJudge.evaluate(TestId.LOOP, loopFrames(tailEast = 1.2), emptyList(), 0L)
        assertEquals("1.2m 在 1.5 校准线内应判过：${v.headline}", TestStatus.PASS, v.status)
    }

    @Test
    fun `D回环_一比八米_超出一点五判不过`() {
        val v = TestJudge.evaluate(TestId.LOOP, loopFrames(tailEast = 1.8), emptyList(), 0L)
        assertEquals(TestStatus.FAIL, v.status)
        assertTrue("headline 应带上限 1.5：${v.headline}", v.headline.contains("1.5"))
    }

    @Test
    fun `D回环_途中吃到十五米跳变_闭合差再小也不算`() {
        val v = TestJudge.evaluate(
            TestId.LOOP, loopFrames(tailEast = 0.0, jumpAtStep = 10, jumpM = 40.0), emptyList(), 0L
        )
        assertEquals(TestStatus.FAIL, v.status)
        assertTrue("应当点名轨迹含坏解：${v.headline}", v.headline.contains("坏解"))
    }

    @Test
    fun `D回环_十二到异常PASS原始证据回放_必须判证据不足`() {
        // 12-10 16:34:39 现场那次"刚开始走就点结束"却判 PASS 的段，按真实形态重建：
        //   22.8s / 23 帧，前 19 秒 final 坐标**逐位不变**（芯片位置保持），
        //   最后 3 秒才出 2 个新坐标（共挪 2.4m），点结束时路径 3.72m、闭合差 0.000m。
        // 修前：闭合差 0.000 ≤1.5 → PASS（数学没错，但"没走"也能过 = 判据可被欺骗）。
        // 修后：路径 <20m → 证据不足（不是不过）。这条就是 R5 的回归闸门。
        val frames = mutableListOf<TestFrame>()
        (0..18).forEach { frames += frame(t = it * 1000L) }          // 19 秒逐位不变
        // 最后 3 秒出两个新坐标（1.2m / 2.4m）—— 真实那段就是 3 个唯一坐标
        (19..20).forEach { frames += frame(t = it * 1000L, finEast = 1.2) }
        (21..22).forEach { frames += frame(t = it * 1000L, finEast = 2.4) }
        val v = TestJudge.evaluate(TestId.LOOP, frames, emptyList(), 0L)
        assertEquals("23 帧 22.8s 都在下限之上", "23", v.evidence.first { it.first == "frames" }.second)
        assertEquals("不是不过，是没走成圈", TestStatus.INSUFFICIENT, v.status)
        assertTrue("headline 要点名位移不足：${v.headline}", v.headline.contains("位移不足"))
        assertTrue("evidence 要带唯一坐标数：${v.evidence}", v.evidence.any { it.first == "uniqueFinal" })
        assertEquals("真实形态只有 3 个坐标", "3", v.evidence.first { it.first == "uniqueFinal" }.second)
    }

    @Test
    fun `D回环_路径十九米半_差一点也判证据不足`() {
        // 20m 前置的边界：19.5m 仍然算"没走成圈"，不因为"差一点"就放行
        val frames = mutableListOf<TestFrame>()
        (0..10).forEach { frames += frame(t = it * 1000L) }
        // 出去 8m → 回来 8m → 再挪 3.5m，累计 19.5m
        var east = 0.0
        (11..18).forEach { i -> east += 1.0; frames += frame(t = i * 1000L, finEast = east) }
        (19..26).forEach { i -> east -= 1.0; frames += frame(t = i * 1000L, finEast = east) }
        (27..33).forEach { i -> east += 0.5; frames += frame(t = i * 1000L, finEast = east) }
        (34..44).forEach { frames += frame(t = it * 1000L, finEast = east) }
        val v = TestJudge.evaluate(TestId.LOOP, frames, emptyList(), 0L)
        val path = v.evidence.first { it.first == "pathM" }.second.toDouble()
        assertTrue("这条夹具就是 19~20m 之间：$path", path < 20.0)
        assertEquals("差一点也是没走成圈：${v.headline}", TestStatus.INSUFFICIENT, v.status)
    }

    // ---------------------------------------------------------------- ⑥ 解冻窗口

    @Test
    fun `解冻窗口_解冻后两秒点原点_判过`() {
        val marks = listOf(
            TestMark.ThawReleased(jumpM = 3.0, heldMillis = 8000L, reason = "near", wallMillis = 10_000L),
            TestMark.OriginTap(
                accepted = true, rejectedBy = "", thawJumpM = 3.0,
                fixAgeMillis = 800L, wallMillis = 12_000L
            )
        )
        val frames = (0 until 5).map { frame(t = 10_000L + it * 1000L) }
        val v = TestJudge.evaluate(TestId.THAW_WINDOW, frames, marks, 0L)
        assertEquals(TestStatus.PASS, v.status)
        assertEquals("2.0", v.evidence.first { it.first == "tapAfterThawSec" }.second)
    }

    @Test
    fun `解冻窗口_四点五秒才点_五秒窗口内仍判过`() {
        // R1（v0.5.7）：窗口 3s → 5s。4.5s 在旧判据下必不过，新判据下过 ——
        // 这条同时钉住"常量真的改了"与"判定真的按常量走"。
        val marks = listOf(
            TestMark.ThawReleased(jumpM = 3.0, heldMillis = 8000L, reason = "near", wallMillis = 10_000L),
            TestMark.OriginTap(
                accepted = true, rejectedBy = "", thawJumpM = 2.3,
                fixAgeMillis = 800L, wallMillis = 14_500L
            )
        )
        val frames = (0 until 5).map { frame(t = 10_000L + it * 1000L) }
        val v = TestJudge.evaluate(TestId.THAW_WINDOW, frames, marks, 0L)
        assertEquals("4.5s 应在 5s 窗口内：${v.headline}", TestStatus.PASS, v.status)
        assertEquals("4.5", v.evidence.first { it.first == "tapAfterThawSec" }.second)
    }

    @Test
    fun `解冻窗口_沿用_判证据不足不是过`() {
        // R2（v0.5.7）：窗口内点了，但被"位置没移动"拒 → 旧原点沿用（originKept=true）。
        // ⛔ 两种 PASS 必须可区分：沿用不是"设成功"，静默读成过 = 发假通行证。
        val marks = listOf(
            TestMark.ThawReleased(jumpM = 3.0, heldMillis = 8000L, reason = "near", wallMillis = 10_000L),
            TestMark.OriginTap(
                accepted = false, rejectedBy = "STALE_CACHE", thawJumpM = 2.3,
                fixAgeMillis = 800L, wallMillis = 12_000L,
                originKept = true, originKeptReason = "STALE_CACHE"
            )
        )
        val frames = (0 until 5).map { frame(t = 10_000L + it * 1000L) }
        val v = TestJudge.evaluate(TestId.THAW_WINDOW, frames, marks, 0L)
        assertEquals("沿用应判证据不足：${v.headline}", TestStatus.INSUFFICIENT, v.status)
        assertEquals("true", v.evidence.first { it.first == "originKept" }.second)
        assertEquals("false", v.evidence.first { it.first == "tapAccepted" }.second)
        assertEquals("STALE_CACHE", v.evidence.first { it.first == "originKeptReason" }.second)
        assertTrue("要说清是沿用而不是过：${v.headline}", v.headline.contains("沿用"))
    }

    /**
     * ⛔ R10 回归：`accepted=true` 的点击**不许**被"沿用"那一层覆盖掉。
     *
     * R2 的分支条件是 `originKept && !accepted`。如果哪天有人把条件写成只看
     * `originKept`（"有旧原点就算沿用"），那么**每一次重设成功**都会被判成"证据不足"——
     * 因为设过原点之后 `originKept` 恒为 true。这条用例把 OFF/ON 的组合钉死：
     * 只要 accepted=true，就必须走到"过"。
     *
     * 现场对应：12-10 的 7 次"写入成功时旧提示仍在屏上"，人看到的是"没设上"，
     * 而数据里 `accepted=true`、写入坐标是新的——判定层不能被提示层拖下水。
     */
    @Test
    fun `解冻窗口_写入成功即使有旧原点也不判沿用`() {
        val marks = listOf(
            TestMark.ThawReleased(jumpM = 3.0, heldMillis = 8000L, reason = "near", wallMillis = 10_000L),
            TestMark.OriginTap(
                accepted = true, rejectedBy = "", thawJumpM = 2.3,
                fixAgeMillis = 800L, wallMillis = 12_000L,
                // 现场真实形态：这一次确实写成功了，但之前是有原点的（重设）
                originKept = true, originKeptReason = "PREVIOUS_ORIGIN"
            )
        )
        val frames = (0 until 5).map { frame(t = 10_000L + it * 1000L) }
        val v = TestJudge.evaluate(TestId.THAW_WINDOW, frames, marks, 0L)
        assertEquals("accepted=true 必须判过，不能被沿用层吃掉：${v.headline}", TestStatus.PASS, v.status)
        assertFalse("headline 不许提沿用：${v.headline}", v.headline.contains("沿用"))
    }

    /**
     * ⑥ 指纹门豁免（v0.6.0）：豁免撑起来的 PASS 必须**自己说出来**。
     *
     * 12-10 取证：⑥ 的 6 个窗口内样本里 5 个被 MOVING / FINGERPRINT_HOLD 拒，
     * 而 ⑥ 要 PASS 需要一个 `accepted=true` —— "站定等解冻"几乎必然踩指纹门。
     * 裁定 ② 的做法是"窗口内首个 tap 豁免指纹门一次"，但**不许静默**：
     * 证据里要有 `wouldHaveRejectedBy`，否则一次靠豁免拿到的 PASS 与一次本来就能过的
     * PASS 在数据里长得一模一样，通过率会被读高。
     */
    @Test
    fun `解冻窗口_指纹门豁免后判过且证据留痕`() {
        val marks = listOf(
            TestMark.ThawReleased(jumpM = 2.0, heldMillis = 9000L, reason = "settled", wallMillis = 10_000L),
            TestMark.OriginTap(
                accepted = true, rejectedBy = "FINGERPRINT_HOLD", thawJumpM = 2.0,
                fixAgeMillis = 900L, wallMillis = 12_000L,
                wouldHaveRejectedBy = "FINGERPRINT_HOLD"
            )
        )
        val frames = (0 until 5).map { frame(t = 10_000L + it * 1000L) }
        val v = TestJudge.evaluate(TestId.THAW_WINDOW, frames, marks, 0L)
        assertEquals("豁免后应判过：${v.headline}", TestStatus.PASS, v.status)
        assertEquals(
            "证据里必须留 wouldHaveRejectedBy",
            "FINGERPRINT_HOLD",
            v.evidence.first { it.first == "wouldHaveRejectedBy" }.second
        )
        assertTrue("headline 要说清是靠豁免过的：${v.headline}", v.headline.contains("豁免"))
    }

    /** 没被豁免的 PASS 不许凭空长出 `wouldHaveRejectedBy`（防止"所有 PASS 都标豁免"）。 */
    @Test
    fun `解冻窗口_未豁免的PASS不带wouldHaveRejectedBy`() {
        val marks = listOf(
            TestMark.ThawReleased(jumpM = 2.0, heldMillis = 9000L, reason = "settled", wallMillis = 10_000L),
            TestMark.OriginTap(
                accepted = true, rejectedBy = "", thawJumpM = 2.0,
                fixAgeMillis = 900L, wallMillis = 12_000L
            )
        )
        val frames = (0 until 5).map { frame(t = 10_000L + it * 1000L) }
        val v = TestJudge.evaluate(TestId.THAW_WINDOW, frames, marks, 0L)
        assertEquals(TestStatus.PASS, v.status)
        assertTrue(
            "没有豁免就不许出现这个字段：${v.evidence}",
            v.evidence.none { it.first == "wouldHaveRejectedBy" }
        )
        assertFalse("headline 不许提豁免：${v.headline}", v.headline.contains("豁免"))
    }

    /**
     * ⑥ 场景里的"重设"（R9）：`originReset` / `originResetReason` 必须显式落字段。
     *
     * 12-10 七段 D 全部沿用一个 955 秒前设的原点，而数据里没有任何一格说
     * "这一次是重设还是首次"——事后只能靠人回忆。R9 把这一格补上，由头分
     * `manual` / `ageHint` 两种（后者等 R7b 的提示上线才会出现）。
     */
    @Test
    fun `解冻窗口_重设要落originReset与由头`() {
        val marks = listOf(
            TestMark.ThawReleased(jumpM = 2.0, heldMillis = 9000L, reason = "settled", wallMillis = 10_000L),
            TestMark.OriginTap(
                accepted = true, rejectedBy = "", thawJumpM = 2.0,
                fixAgeMillis = 900L, wallMillis = 12_000L,
                originReset = true, originResetReason = "manual"
            )
        )
        val frames = (0 until 5).map { frame(t = 10_000L + it * 1000L) }
        val v = TestJudge.evaluate(TestId.THAW_WINDOW, frames, marks, 0L)
        assertEquals("true", v.evidence.first { it.first == "originReset" }.second)
        assertEquals("manual", v.evidence.first { it.first == "originResetReason" }.second)
    }

    @Test
    fun `解冻窗口_点了十六秒后才点_判不过`() {
        // 12-09 的真实形态：点原点在解冻后 16 秒，窗口是 5 秒
        val marks = listOf(
            TestMark.ThawReleased(jumpM = 3.0, heldMillis = 8000L, reason = "near", wallMillis = 10_000L),
            TestMark.OriginTap(
                accepted = true, rejectedBy = "", thawJumpM = Double.NaN,
                fixAgeMillis = 800L, wallMillis = 26_000L
            )
        )
        val frames = (0 until 5).map { frame(t = 10_000L + it * 1000L) }
        val v = TestJudge.evaluate(TestId.THAW_WINDOW, frames, marks, 0L)
        assertEquals(TestStatus.FAIL, v.status)
        assertTrue(v.headline.contains("16.0s"))
    }

    @Test
    fun `解冻窗口_弹窗又耗三秒才确认_仍判过_按按钮算反应时间`() {
        // 12-09 冒烟发现的真实形态：有原点时点「原点」先弹「重设世界原点？」，
        // 门控要等点「重设」才落。按确认时刻算会是 5 秒 → 误判不过。
        val marks = listOf(
            TestMark.ThawReleased(jumpM = 3.0, heldMillis = 8000L, reason = "near", wallMillis = 10_000L),
            TestMark.DialogShown(wallMillis = 12_000L),          // 解冻后 2 秒按下「原点」
            TestMark.DialogAction(confirmed = true, wallMillis = 15_000L),
            TestMark.OriginTap(
                accepted = true, rejectedBy = "", thawJumpM = 3.0,
                fixAgeMillis = 800L, wallMillis = 15_000L         // 真正落门控已 5 秒
            )
        )
        val frames = (0 until 5).map { frame(t = 10_000L + it * 1000L) }
        val v = TestJudge.evaluate(TestId.THAW_WINDOW, frames, marks, 0L)
        assertEquals(TestStatus.PASS, v.status)
        assertEquals("2.0", v.evidence.first { it.first == "tapAfterThawSec" }.second)
        assertEquals("3000", v.evidence.first { it.first == "dialogLagMs" }.second)
    }

    @Test
    fun `解冻窗口_段内没发生解冻_是证据不足`() {
        val marks = listOf(
            TestMark.OriginTap(true, "", Double.NaN, 800L, 12_000L)
        )
        val frames = (0 until 5).map { frame(t = 10_000L + it * 1000L) }
        val v = TestJudge.evaluate(TestId.THAW_WINDOW, frames, marks, 0L)
        assertEquals(TestStatus.INSUFFICIENT, v.status)
    }

    // ---- v0.5.3：`none` 不再当合格（12-10 假 PASS 的回放与三条新分支）----

    @Test
    fun `解冻窗口_点了但没拿到跳变量_判证据不足不是过`() {
        // 12-10 10:00:42 真机那次假 PASS 的原始形态：
        // evidence = tapAfterThawSec=1.7 dialogLagMs=639 thawJumpM=none tapAccepted=false
        // 旧判定 `!isFinite() || <= 5` 把"这一帧不在校验窗口"读成了"跳变合格"。
        val marks = listOf(
            TestMark.ThawReleased(jumpM = 4.2, heldMillis = 9000L, reason = "near", wallMillis = 10_000L),
            TestMark.OriginTap(
                accepted = false, rejectedBy = "MOVING", thawJumpM = Double.NaN,
                fixAgeMillis = 900L, wallMillis = 11_700L
            )
        )
        val frames = (0 until 5).map { frame(t = 10_000L + it * 1000L) }
        val v = TestJudge.evaluate(TestId.THAW_WINDOW, frames, marks, 0L)
        assertEquals("thawJumpM=none 不应判过：${v.headline}", TestStatus.INSUFFICIENT, v.status)
        assertTrue("headline 应点名没进校验窗口：${v.headline}", v.headline.contains("none"))
    }

    @Test
    fun `解冻窗口_首解超五米却被接受_判不过_守卫漏拦`() {
        val marks = listOf(
            TestMark.ThawReleased(jumpM = 8.2, heldMillis = 9000L, reason = "near", wallMillis = 10_000L),
            TestMark.OriginTap(
                accepted = true, rejectedBy = "", thawJumpM = 8.2,
                fixAgeMillis = 900L, wallMillis = 11_000L
            )
        )
        val frames = (0 until 5).map { frame(t = 10_000L + it * 1000L) }
        val v = TestJudge.evaluate(TestId.THAW_WINDOW, frames, marks, 0L)
        assertEquals(TestStatus.FAIL, v.status)
        assertTrue("应点名守卫该拦没拦：${v.headline}", v.headline.contains("没拦"))
    }

    @Test
    fun `解冻窗口_首解超五米被拒_是证据不足_这趟首解太坏`() {
        // 首解坏是环境问题（守卫拦没拦归 P1 管），⑥ 不该因此判不过
        val marks = listOf(
            TestMark.ThawReleased(jumpM = 8.2, heldMillis = 9000L, reason = "near", wallMillis = 10_000L),
            TestMark.OriginTap(
                accepted = false, rejectedBy = "THAW_JUMP", thawJumpM = 8.2,
                fixAgeMillis = 900L, wallMillis = 11_000L
            )
        )
        val frames = (0 until 5).map { frame(t = 10_000L + it * 1000L) }
        val v = TestJudge.evaluate(TestId.THAW_WINDOW, frames, marks, 0L)
        assertEquals(TestStatus.INSUFFICIENT, v.status)
    }

    @Test
    fun `解冻窗口_首解合格但被精度门拒了_是证据不足`() {
        // ⑥ 要验的那条门没落下：环境不满足，重跑即可，别记成 ⑥ 坏了
        val marks = listOf(
            TestMark.ThawReleased(jumpM = 0.6, heldMillis = 9000L, reason = "near", wallMillis = 10_000L),
            TestMark.OriginTap(
                accepted = false, rejectedBy = "ACCURACY", thawJumpM = 0.6,
                fixAgeMillis = 900L, wallMillis = 11_000L
            )
        )
        val frames = (0 until 5).map { frame(t = 10_000L + it * 1000L) }
        val v = TestJudge.evaluate(TestId.THAW_WINDOW, frames, marks, 0L)
        assertEquals(TestStatus.INSUFFICIENT, v.status)
        assertTrue("应点名是哪条门拒的：${v.headline}", v.headline.contains("ACCURACY"))
    }

    // ---------------------------------------------------------------- P3 解龄

    @Test
    fun `P3_解龄四十五秒时被FIX_TOO_OLD拒_判过`() {
        val frames = listOf(frame(t = 1000L, fixAge = 45_000L))
        val marks = listOf(
            TestMark.OriginTap(false, "FIX_TOO_OLD", Double.NaN, 45_000L, 1000L)
        )
        val v = TestJudge.evaluate(TestId.FIX_AGE, frames, marks, 0L)
        assertEquals(TestStatus.PASS, v.status)
    }

    @Test
    fun `P3_没等到停摆_是证据不足而不是不过`() {
        val frames = listOf(frame(t = 1000L, fixAge = 2_000L))
        val marks = listOf(TestMark.OriginTap(false, "MOVING", Double.NaN, 2_000L, 1000L))
        val v = TestJudge.evaluate(TestId.FIX_AGE, frames, marks, 0L)
        assertEquals(TestStatus.INSUFFICIENT, v.status)
    }

    @Test
    fun `P3_停摆时点了却没被拒_才是真缺陷`() {
        val frames = listOf(frame(t = 1000L, fixAge = 45_000L))
        val marks = listOf(TestMark.OriginTap(true, "", Double.NaN, 45_000L, 1000L))
        val v = TestJudge.evaluate(TestId.FIX_AGE, frames, marks, 0L)
        assertEquals(TestStatus.FAIL, v.status)
    }

    // ---------------------------------------------------------------- ④ 指纹

    @Test
    fun `指纹_先拒后成_判过`() {
        val marks = listOf(
            TestMark.OriginTap(false, "MOVING", Double.NaN, 500L, 1000L),
            TestMark.OriginTap(true, "", Double.NaN, 500L, 8000L)
        )
        val v = TestJudge.evaluate(TestId.FINGERPRINT, emptyList(), marks, 0L)
        assertEquals(TestStatus.PASS, v.status)
        assertEquals("MOVING>OK", v.evidence.first { it.first == "rejectSeq" }.second)
    }

    @Test
    fun `指纹_三次各拒一次才成_仍然判过_因为那是实测形态`() {
        // 12-09 实测：MOVING → FINGERPRINT_HOLD → MOVING → 成功
        val marks = listOf(
            TestMark.OriginTap(false, "MOVING", Double.NaN, 500L, 1000L),
            TestMark.OriginTap(false, "FINGERPRINT_HOLD", Double.NaN, 500L, 3000L),
            TestMark.OriginTap(false, "MOVING", Double.NaN, 500L, 5000L),
            TestMark.OriginTap(true, "", Double.NaN, 500L, 8000L)
        )
        val v = TestJudge.evaluate(TestId.FINGERPRINT, emptyList(), marks, 0L)
        assertEquals(TestStatus.PASS, v.status)
    }

    @Test
    fun `指纹_第一次就成功_判不过_因为没拿到被拒的证据`() {
        val marks = listOf(TestMark.OriginTap(true, "", Double.NaN, 500L, 1000L))
        val v = TestJudge.evaluate(TestId.FINGERPRINT, emptyList(), marks, 0L)
        assertEquals(TestStatus.FAIL, v.status)
    }

    // ---------------------------------------------------------------- ⑩ 重设

    @Test
    fun `重设_首帧final与raw重合_判过`() {
        val marks = listOf(TestMark.OriginChanged(lon0, lat0, 5000L))
        val frames = (0 until 3).map { i ->
            frame(t = 5000L + i * 1000L, finEast = 2.0, finNorth = 1.0, rawEast = 2.0, rawNorth = 1.0)
        }
        val v = TestJudge.evaluate(TestId.RESET_ORIGIN, frames, marks, 0L)
        assertEquals(TestStatus.PASS, v.status)
    }

    @Test
    fun `重设_旧世界偏差被带进新世界_判不过`() {
        val marks = listOf(TestMark.OriginChanged(lon0, lat0, 5000L))
        val frames = (0 until 3).map { i ->
            frame(t = 5000L + i * 1000L, finEast = 6.0, rawEast = 2.0)
        }
        val v = TestJudge.evaluate(TestId.RESET_ORIGIN, frames, marks, 0L)
        assertEquals(TestStatus.FAIL, v.status)
    }

    // ---------------------------------------------------------------- ⑪ 整行

    @Test
    fun `整行_状态列有空值_判不过`() {
        val frames = (0 until 6).map { i -> frame(t = i * 1000L, origin = if (i == 2) "" else "原点:已设") }
        val v = TestJudge.evaluate(TestId.LOG_ROW, frames, emptyList(), 0L)
        assertEquals(TestStatus.FAIL, v.status)
        assertEquals("1", v.evidence.first { it.first == "emptyOriginStatus" }.second)
    }

    @Test
    fun `整行_两列都有值_初筛过`() {
        val frames = (0 until 6).map { i -> frame(t = i * 1000L) }
        val v = TestJudge.evaluate(TestId.LOG_ROW, frames, emptyList(), 0L)
        assertEquals(TestStatus.PASS, v.status)
    }

    // ---------------------------------------------------------------- E-2 环顾

    @Test
    fun `E2_转满一圈且final不动_判过`() {
        val frames = (0 until 40).map { i ->
            frame(t = i * 1000L, azimuth = (i * 9.0) % 360.0, frozen = true)
        }
        val v = TestJudge.evaluate(TestId.LOOK_AROUND, frames, emptyList(), 0L)
        assertEquals(TestStatus.PASS, v.status)
        assertEquals("40", v.evidence.first { it.first == "azimuthBins" }.second)
    }

    @Test
    fun `E2_没转身_判不过`() {
        val frames = (0 until 40).map { i -> frame(t = i * 1000L, azimuth = 90.0) }
        val v = TestJudge.evaluate(TestId.LOOK_AROUND, frames, emptyList(), 0L)
        assertEquals(TestStatus.FAIL, v.status)
    }

    // ---------------------------------------------------------------- ② / ⑦ / P1

    @Test
    fun `覆盖弹窗_取消与重设各一次_判过`() {
        val marks = listOf(
            TestMark.DialogShown(1000L),
            TestMark.DialogAction(false, 2000L),
            TestMark.DialogShown(3000L),
            TestMark.DialogAction(true, 4000L)
        )
        val v = TestJudge.evaluate(TestId.OVERWRITE_DIALOG, emptyList(), marks, 0L)
        assertEquals(TestStatus.PASS, v.status)
    }

    @Test
    fun `覆盖弹窗_只点了重设没点取消_判不过`() {
        val marks = listOf(
            TestMark.DialogShown(1000L),
            TestMark.DialogAction(true, 4000L)
        )
        val v = TestJudge.evaluate(TestId.OVERWRITE_DIALOG, emptyList(), marks, 0L)
        assertEquals(TestStatus.FAIL, v.status)
    }

    @Test
    fun `出锥_方位差四十度且可见性切换_判过`() {
        val marks = listOf(
            TestMark.RingToggle(false, 10.0, 1000L),
            TestMark.RingToggle(true, 50.0, 9000L)
        )
        val v = TestJudge.evaluate(TestId.CONE_EXIT, emptyList(), marks, 0L)
        assertEquals(TestStatus.PASS, v.status)
    }

    @Test
    fun `出锥_只切了一次_是证据不足`() {
        val marks = listOf(TestMark.RingToggle(true, 50.0, 9000L))
        val v = TestJudge.evaluate(TestId.CONE_EXIT, emptyList(), marks, 0L)
        assertEquals(TestStatus.INSUFFICIENT, v.status)
    }

    @Test
    fun `出锥_两条都是出现_判不过_这就是十六点五八段的老症状`() {
        // 12-10 16:58 段：toggles=2 但两条都是"出现"（基线假切换 + 中间态被合帧吞掉）。
        // 判定侧本来就该判不过 —— 修的是采样侧（RingVisibilityTrace），不是把判据放宽。
        val marks = listOf(
            TestMark.RingToggle(true, 50.0, 1000L),
            TestMark.RingToggle(true, 120.0, 9000L)
        )
        val v = TestJudge.evaluate(TestId.CONE_EXIT, emptyList(), marks, 0L)
        assertEquals(TestStatus.FAIL, v.status)
    }

    // ---------------------------------------------------------------- ⑦ 采样器（R6）

    @Test
    fun `出锥采样_十六点五八段回放_逐帧取到出锥与出现两个切换`() {
        // 真实形态：开头几帧环在（基线），随后转开 → 出锥，再转回 → 出现。
        // 逐帧观察必须产出**两条**切换，且方向相反（一个 false、一个 true）。
        val out = mutableListOf<Boolean>()
        val trace = RingVisibilityTrace { visible, _, _ -> out += visible }
        val frames = listOf(
            true to 10.0, true to 12.0, false to 48.0, false to 49.0, true to 95.0, true to 96.0
        )
        frames.forEachIndexed { i, (vis, az) -> trace.observe(vis, az, i * 1000L) }
        assertEquals("首次只建基线，不进切换", listOf(false, true), out)
    }

    @Test
    fun `出锥采样_首次观察不算切换`() {
        val out = mutableListOf<Boolean>()
        val trace = RingVisibilityTrace { visible, _, _ -> out += visible }
        trace.observe(true, 0.0, 1000L)
        assertEquals("段一开头不该垫一条假切换", 0, out.size)
        trace.observe(false, 40.0, 2000L)
        assertEquals(listOf(false), out)
    }

    @Test
    fun `出锥采样_同值连续帧不重复发`() {
        val out = mutableListOf<Boolean>()
        val trace = RingVisibilityTrace { visible, _, _ -> out += visible }
        listOf(true, true, true, false, false, false, true, true).forEachIndexed { i, v ->
            trace.observe(v, i * 10.0, i * 1000L)
        }
        assertEquals("只发真实变化", listOf(false, true), out)
    }

    @Test
    fun `出锥采样_合帧吞掉的中间态_逐帧采样不会合并`() {
        // 旧写法以 isVisible 为 key：true→false→true 挤在一次重组里只剩最后那个 true。
        // 逐帧观察三次都给到，就必须产出 false、true 两条。
        val out = mutableListOf<Pair<Boolean, Double>>()
        val trace = RingVisibilityTrace { visible, az, _ -> out += visible to az }
        trace.observe(true, 0.0, 0L)
        trace.observe(false, 60.0, 1000L)
        trace.observe(true, 5.0, 2000L)
        assertEquals(listOf(false to 60.0, true to 5.0), out)
    }

    @Test
    fun `P1_拦住十七点九米且画面只动两米_判过`() {
        val frames = mutableListOf<TestFrame>()
        // 冻结前在 (0,0)
        (0..3).forEach { frames += frame(t = it * 1000L, finEast = 0.0) }
        // 守卫在 4s 进入；5s 那帧守卫仍握着（画面不动），6s 起解冻后画面走 2m
        (4..5).forEach { frames += frame(t = it * 1000L, finEast = 0.0, thawHold = true) }
        (6..10).forEach { frames += frame(t = it * 1000L, finEast = 2.0) }
        val marks = listOf(TestMark.ThawEntered(17.9, 4000L))
        val v = TestJudge.evaluate(TestId.P1_CAPTURE, frames, marks, 0L)
        assertEquals(TestStatus.PASS, v.status)
        assertEquals("2.00", v.evidence.first { it.first == "maxScreenJumpM" }.second)
    }

    @Test
    fun `P1_拦住了但画面跟着跳到十七米_判不过`() {
        val frames = mutableListOf<TestFrame>()
        // 进入前一帧在原点（t=4000，此时守卫还没拦，画面仍在旧位置）
        (0..4).forEach { frames += frame(t = it * 1000L, finEast = 0.0) }
        // 进入之后画面跟着跳了 17m —— 这正是 12-09 15:56:02 那次 40.3m 的形态
        (5..7).forEach { frames += frame(t = it * 1000L, finEast = 17.0) }
        val marks = listOf(TestMark.ThawEntered(17.9, 4000L))
        val v = TestJudge.evaluate(TestId.P1_CAPTURE, frames, marks, 0L)
        assertEquals(TestStatus.FAIL, v.status)
    }

    @Test
    fun `P1_守卫一次都没进入_是证据不足_等于没测`() {
        val frames = (0 until 6).map { frame(t = it * 1000L) }
        val v = TestJudge.evaluate(TestId.P1_CAPTURE, frames, emptyList(), 0L)
        assertEquals(TestStatus.INSUFFICIENT, v.status)
    }

    // ---------------------------------------------------------------- 判定元信息

    @Test
    fun `结果行必须带 testId 与证据_便于事后复核`() {
        val frames = (0 until 30).map { i -> frame(t = i * 1000L, frozen = true) }
        val v = TestJudge.evaluate(TestId.STAND_STILL, frames, emptyList(), 0L)
        val line = v.logText(TestId.STAND_STILL)
        assertTrue(line, line.startsWith("testId=STAND_STILL result=PASS"))
        assertTrue("必须带 frames", line.contains("frames=30"))
        assertTrue("必须带 headline", line.contains("headline="))
    }
}
