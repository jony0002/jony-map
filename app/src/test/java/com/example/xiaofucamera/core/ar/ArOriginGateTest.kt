package com.example.xiaofucamera.core.ar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 原点写入门控（任务 1.1）。
 *
 * ## 为什么这组用例的数字都来自真实 CSV
 *
 * 12-07 桥上实测两次误采的现场值是：acc=30.0（12:35:57，重启后粘滞旧解）、
 * acc=18.3（12:36:01，首次未收敛解），而正确的那个是 acc=4.07（12:44:36）。
 * 拿真值当夹具，回归时才能回答"今天那两次还会不会穿过去"——
 * 合成数据只能证明代码自洽，证明不了现场。
 */
class ArOriginGateTest {

    private val lon = 114.4849070
    private val lat = 29.6052520

    /** 12:35:57：重启后系统缓存恢复的粘滞旧解（acc 30.0，与 28 分钟前坐标一模一样）。 */
    @Test
    fun `回放桥上误采一_acc30必须被拒`() {
        val rejection = ArOriginGate.evaluate(
            lonDeg = lon,
            latDeg = lat,
            accuracyM = 30.0,
            speedMps = null, // 该帧 CSV speed 列为空（设备未提供）
            previousAccepted = null
        )
        assertEquals(OriginRejection.ACCURACY, rejection)
    }

    /** 12:36:01：芯片首次真解但未收敛（acc 18.3，speed 0.567）。 */
    @Test
    fun `回放桥上误采二_acc18点3必须被拒`() {
        val rejection = ArOriginGate.evaluate(
            lonDeg = 114.4965823,
            latDeg = 29.6057101,
            accuracyM = 18.3,
            speedMps = 0.567,
            previousAccepted = null
        )
        assertEquals(OriginRejection.ACCURACY, rejection)
    }

    /** 12:44:36：最终采用的原点（acc 4.07，speed 0.001）——必须通过。 */
    @Test
    fun `回放桥上正确原点_acc4点07必须通过`() {
        val rejection = ArOriginGate.evaluate(
            lonDeg = 114.4973868,
            latDeg = 29.6074961,
            accuracyM = 4.07,
            speedMps = 0.001,
            previousAccepted = null
        )
        assertNull("acc 4.07 / speed 0.001 应通过门控", rejection)
    }

    /** 速度门：精度达标但在走动（1.4m/s）→ 拒（均值会横跨一段路径）。 */
    @Test
    fun `走动中精度再好也拒`() {
        val rejection = ArOriginGate.evaluate(
            lonDeg = lon,
            latDeg = lat,
            accuracyM = 3.0,
            speedMps = 1.4,
            previousAccepted = null
        )
        assertEquals(OriginRejection.MOVING, rejection)
    }

    /**
     * 速度门是严格小于：恰 MAX_SPEED_MPS（0.8.4 起 0.5m/s）视为在动。
     * 0.1~0.5 区间城市多径报速（12-16 实测站立 0.15~0.31 常态）必须放行。
     */
    @Test
    fun `速度恰0点5视为在动_城市报速区间放行`() {
        assertEquals(
            OriginRejection.MOVING,
            ArOriginGate.evaluate(lon, lat, 3.0, ArOriginGate.MAX_SPEED_MPS, null)
        )
        assertNull(
            "0.243（12-16 判读站立报速典型值）应通过",
            ArOriginGate.evaluate(lon, lat, 3.0, 0.243, null)
        )
        assertNull(
            "0.499 应通过",
            ArOriginGate.evaluate(lon, lat, 3.0, 0.499, null)
        )
    }

    /** 速度缺失不参与判定（单帧手动没有距离可退，只能靠精度门兜底）。 */
    @Test
    fun `速度缺失不参与判定`() {
        assertNull(ArOriginGate.evaluate(lon, lat, 4.0, null, null))
        assertNull(ArOriginGate.evaluate(lon, lat, 4.0, Double.NaN, null))
    }

    /** 精度未知（0 = 设备未提供）必须拒：不能把"不知道多准"的点当世界基准。 */
    @Test
    fun `精度未知拒收`() {
        assertEquals(OriginRejection.ACCURACY, ArOriginGate.evaluate(lon, lat, 0.0, 0.0, null))
        assertEquals(
            OriginRejection.ACCURACY,
            ArOriginGate.evaluate(lon, lat, Double.NaN, 0.0, null)
        )
    }

    /** 粘滞门：与上一个已接受解坐标完全相同且精度一帧不变 → 缓存陈旧解。 */
    @Test
    fun `与上次已接受解完全相同视为陈旧缓存`() {
        // 精度用达标值：粘滞判据是"质量看着没问题、但其实是同一个缓存解"，
        // 精度不达标时会被第一道门先拦（见 `精度不达标时优先报精度`）
        val previous = ArOrigin(
            lonDeg = lon,
            latDeg = lat,
            accuracyM = 4.0,
            sampleCount = 1,
            establishedAtMillis = 1L
        )
        val rejection = ArOriginGate.evaluate(
            lonDeg = lon,
            latDeg = lat,
            accuracyM = 4.0,
            speedMps = 0.0,
            previousAccepted = previous
        )
        assertEquals(OriginRejection.STALE_CACHE, rejection)
    }

    /** 粘滞门只认"完全相同"：坐标动了 1e-7° 就不算陈旧（真挪了位置必须能重设）。 */
    @Test
    fun `坐标有差异不算陈旧`() {
        val previous = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 4.0, establishedAtMillis = 1L)
        assertNull(
            ArOriginGate.evaluate(lon + 1e-7, lat, 4.0, 0.0, previous)
        )
    }

    /** 精度变了也不算陈旧（同一坐标但精度改善 = 新的解算结果，应当允许重设）。 */
    @Test
    fun `精度变化不算陈旧`() {
        val previous = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 9.0, establishedAtMillis = 1L)
        assertNull(ArOriginGate.evaluate(lon, lat, 4.0, 0.0, previous))
    }

    /** 判据顺序：精度先于速度（日志要写清"到底哪一条拦的"）。 */
    @Test
    fun `精度不达标时优先报精度`() {
        assertEquals(
            OriginRejection.ACCURACY,
            ArOriginGate.evaluate(lon, lat, 30.0, 2.0, null)
        )
    }

    // ─────────────────────────────────────────────────────────────────────
    // v0.3.5：位置保持时跳过速度门（12-07 下午现场 16 次误拒）
    // ─────────────────────────────────────────────────────────────────────

    /**
     * 回放 16:32:23~16:33:43（81 秒，现场点了 6 次全被拒）。
     *
     * 坐标恒为 114.4853067/29.6054420、speed 恒 0.438、acc 3.18——
     * 位置保持时 speed 是冻结的历史值，修后必须**通过**。
     */
    @Test
    fun `回放下午冻结段一_速度0点438必须通过`() {
        assertNull(
            "位置保持 + acc 3.18 应通过",
            ArOriginGate.evaluate(
                lonDeg = 114.4853067,
                latDeg = 29.6054420,
                accuracyM = 3.18,
                speedMps = 0.438,
                previousAccepted = null,
                positionHold = true
            )
        )
    }

    /** 回放 16:31:03~16:31:23（21 秒，点了 4 次全被拒）：speed 恒 0.620、acc 3.76。 */
    @Test
    fun `回放下午冻结段二_速度0点620必须通过`() {
        assertNull(
            ArOriginGate.evaluate(
                lonDeg = 114.4851716,
                latDeg = 29.6053639,
                accuracyM = 3.76,
                speedMps = 0.620,
                previousAccepted = null,
                positionHold = true
            )
        )
    }

    /** 回放 16:28:02~16:28:33（31 秒，点了 4 次全被拒）：speed 恒 0.276、acc 3.33。 */
    @Test
    fun `回放下午冻结段三_速度0点276必须通过`() {
        assertNull(
            ArOriginGate.evaluate(
                lonDeg = 114.4852760,
                latDeg = 29.6054612,
                accuracyM = 3.33,
                speedMps = 0.276,
                previousAccepted = null,
                positionHold = true
            )
        )
    }

    /**
     * 回放 16:31:36（speed=0.80，真挪动）：**仍须拒**。
     *
     * 该帧坐标刚变化过（16:31:35 从 114.4851958→114.4851961），连续相同帧数只有 2，
     * 所以 `positionHold=false` —— 与真实走动的交替节奏一致（见 [PositionHoldTrackerTest]）。
     */
    @Test
    fun `回放16点31分36秒_速度0点80真挪动仍须拒`() {
        assertEquals(
            OriginRejection.MOVING,
            ArOriginGate.evaluate(
                lonDeg = 114.4851961,
                latDeg = 29.6053784,
                accuracyM = 3.50,
                speedMps = 0.797,
                previousAccepted = null,
                positionHold = false
            )
        )
    }

    /**
     * 回放 16:47:08（acc=30.0 粘滞旧解）：**仍须拒**，且拒因必须是精度。
     *
     * 位置保持只让速度门失效，不能让精度门失效——"站着不动"不等于"这个解是准的"。
     */
    @Test
    fun `回放16点47分08秒_acc30粘滞解仍须拒`() {
        assertEquals(
            OriginRejection.ACCURACY,
            ArOriginGate.evaluate(
                lonDeg = 114.4849220,
                latDeg = 29.6052980,
                accuracyM = 30.0,
                speedMps = null,
                previousAccepted = null,
                positionHold = false
            )
        )
        assertEquals(
            "位置保持时精度门也不能失效",
            OriginRejection.ACCURACY,
            ArOriginGate.evaluate(
                lonDeg = 114.4849220,
                latDeg = 29.6052980,
                accuracyM = 30.0,
                speedMps = 0.44,
                previousAccepted = null,
                positionHold = true
            )
        )
    }

    /**
     * 12:35:57 / 12:36:01 两次误采：即使当时处于位置保持，也必须拒。
     *
     * 这两帧是"重启后系统缓存恢复的粘滞旧解"，恰恰**最容易**伴随位置保持出现，
     * 所以"位置保持跳过速度门"绝不能顺带把它们放进来。
     */
    @Test
    fun `回放桥上两次误采_位置保持下也必须拒`() {
        assertEquals(
            "12:35:57 acc=30",
            OriginRejection.ACCURACY,
            ArOriginGate.evaluate(lon, lat, 30.0, null, null, positionHold = true)
        )
        assertEquals(
            "12:36:01 acc=18.3",
            OriginRejection.ACCURACY,
            ArOriginGate.evaluate(114.4965823, 29.6057101, 18.3, 0.567, null, positionHold = true)
        )
    }

    /** 位置保持时粘滞门仍然生效（同一坐标同一精度 = 缓存旧解，与"在不在动"无关）。 */
    @Test
    fun `位置保持时粘滞门仍然生效`() {
        val previous = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 4.0, establishedAtMillis = 1L)
        assertEquals(
            OriginRejection.STALE_CACHE,
            ArOriginGate.evaluate(lon, lat, 4.0, 0.44, previous, positionHold = true)
        )
    }

    /** 位置保持且速度本来就达标：结论不变（通过），跳过与否只是日志上的差别。 */
    @Test
    fun `位置保持且速度达标仍然通过`() {
        assertNull(ArOriginGate.evaluate(lon, lat, 4.0, 0.0, null, positionHold = true))
    }

    /** 速度缺失时"跳过"无从谈起（本来就不参与判定），不能记成"跳过了速度门"。 */
    @Test
    fun `速度缺失不算跳过速度门`() {
        assertFalse(ArOriginGate.speedGateBypassed(null, positionHold = true))
        assertFalse(ArOriginGate.speedGateBypassed(Double.NaN, positionHold = true))
    }

    @Test
    fun `速度达标不算跳过速度门`() {
        assertFalse(ArOriginGate.speedGateBypassed(0.05, positionHold = true))
    }

    @Test
    fun `位置保持且速度超门才算跳过速度门`() {
        // 0.8.4 起门 0.5："超门"用 0.62（0.438 属城市报速常态，已放行，不再构成"超门"）
        assertTrue(ArOriginGate.speedGateBypassed(0.62, positionHold = true))
        assertFalse("不在位置保持时速度门照常生效，不是跳过", ArOriginGate.speedGateBypassed(0.62, false))
    }

    // ─────────────────────────────────────────────────────────────────────
    // v0.3.8：冷启动窗口内禁旁路 + 零速两帧（12-08 裁定 1）
    //
    // 这组用例的每个数字都来自 12-08 上午的 `[ArOriginGate]` 现场日志：
    // 09:36:48.504 拒（speed=0.24）、09:36:56.402 拒（speed=0.54）、
    // 09:37:19.700 **放行**（speed=0.00 holdFrames=4 coldStartElapsedMs=34592）
    // —— 最后一次就是那个"距上一原点 4.43m 的原点"。
    // ─────────────────────────────────────────────────────────────────────

    /** 09:37:19.700 放行那一帧的坐标（12-08 第三个原点）。 */
    private val coldLon = 114.4852074
    private val coldLat = 29.6054544

    /**
     * **钉子一**：冷启动窗口内 `holdFrames ≥ 3` **不得**再跳过速度门。
     *
     * 09:36:48.504 的真实形态（acc=4.9 speed=0.24 coldStart=3396ms），把 `holdFrames`
     * 抬到 4 —— 这正是 v0.3.7 会"位置保持 → 跳过速度门 → 放行"的组合。
     * 窗口内必须拒，窗口外必须照旧放行：这就是"范围严格限制在冷启动窗口"。
     *
     * 0.8.4 口径：MAX_SPEED_MPS=0.5 后，speed=0.243 不再报 MOVING——但窗口内
     * 位置保持仍不能旁路速度检查，改由零速证明兜底（COLD_START_UNSTILL）。
     * "明确在走"分支用 0.55 钉 MOVING。
     */
    @Test
    fun `钉子_冷启动窗口内位置保持不得跳过速度门`() {
        val inWindow = ColdStartGate(
            processAliveMillis = 3_396L,
            zeroSpeedFrames = 0,
            fixAgeMillis = 1_200L,
            noFreshFixYet = false
        )
        assertEquals(
            "窗口内 holdFrames=4 + speed=0.55 必须拒（明确在走）",
            OriginRejection.MOVING,
            ArOriginGate.evaluate(
                lonDeg = 114.4851130,
                latDeg = 29.6054152,
                accuracyM = 4.9,
                speedMps = 0.55,
                previousAccepted = null,
                positionHold = true,
                coldStart = inWindow
            )
        )
        assertEquals(
            "窗口内 holdFrames=4 + speed=0.243（真实历史帧）仍必须拒：位置保持不能旁路，只差零速证明",
            OriginRejection.COLD_START_UNSTILL,
            ArOriginGate.evaluate(
                lonDeg = 114.4851130,
                latDeg = 29.6054152,
                accuracyM = 4.9,
                speedMps = 0.243,
                previousAccepted = null,
                positionHold = true,
                coldStart = inWindow
            )
        )
        // 对照：同一帧放到 60 秒外（窗口边界 60_000 之后），旁路照旧生效 → 通过。
        // 没有这条对照，"禁旁路"就可能被悄悄改成"永久禁旁路"而没人发现。
        assertNull(
            "窗口外同一帧必须照旧通过（旁路只被窗口禁用）",
            ArOriginGate.evaluate(
                lonDeg = 114.4851130,
                latDeg = 29.6054152,
                accuracyM = 4.9,
                speedMps = 0.243,
                previousAccepted = null,
                positionHold = true,
                coldStart = inWindow.copy(processAliveMillis = 60_001L)
            )
        )
    }

    /**
     * 回放 09:37:19.700：`speed=0.00` 但**只零了 1 帧** → 必须拒。
     *
     * 禁旁路之后速度门重新生效，可单帧 `0.00` 仍然会放行（那一帧就是），
     * 所以窗口内要求"零速连续 2 帧"。按下那一刻计数是 1 → 拒。
     */
    @Test
    fun `回放09点37分19秒_零速不足两帧必须拒`() {
        val coldStart = ColdStartGate(
            processAliveMillis = 34_592L,
            zeroSpeedFrames = 1,
            fixAgeMillis = 900L,
            noFreshFixYet = false
        )
        assertEquals(
            OriginRejection.COLD_START_UNSTILL,
            ArOriginGate.evaluate(coldLon, coldLat, 4.9, 0.0, null, positionHold = true, coldStart = coldStart)
        )
        // 同一帧、零速已满 2 帧 → 通过。差别只在"停住了没有"，不在别处。
        assertNull(
            "零速两帧 = 确实站定了，必须放行（否则又变成站着按不动）",
            ArOriginGate.evaluate(
                coldLon, coldLat, 4.9, 0.0, null,
                positionHold = true, coldStart = coldStart.copy(zeroSpeedFrames = 2)
            )
        )
    }

    /**
     * **钉子二**：`speed=0.000` 连续两帧的**缓存解**必须被拒。
     *
     * 09:38:16 那种形态（坐标冻结 30 秒、speed 恒 0.000）在数据上与"人真的站着"
     * 无法区分，零速两帧会放行；唯一还能区分的是**解的时间戳**——
     * 这一帧比进程活得还久，只可能是上一进程算的。断言拒因必须是 STALE_FIX，
     * 而不是"碰巧被别的门拦了"（否则这条防线的失效会被掩盖）。
     */
    @Test
    fun `钉子_零速两帧的缓存解_由解龄拒`() {
        val cached = ColdStartGate(
            processAliveMillis = 4_000L,
            zeroSpeedFrames = 6,
            fixAgeMillis = 90_000L, // 进程才活 4 秒，这份解已经 90 秒
            noFreshFixYet = true
        )
        assertEquals(
            OriginRejection.STALE_FIX,
            ArOriginGate.evaluate(
                114.4851720, 29.6054372, 4.9, 0.0, null,
                positionHold = true, coldStart = cached
            )
        )
        // 对照一：同样零速两帧，但解是新鲜的（本进程刚算出来）→ 必须通过。
        // 没有这条对照，解龄检查会把"重启后站着不动"也拒掉。
        assertNull(
            "新鲜解 + 零速两帧 = 合法原点",
            ArOriginGate.evaluate(
                114.4851720, 29.6054372, 4.9, 0.0, null,
                positionHold = true,
                coldStart = cached.copy(fixAgeMillis = 1_200L, noFreshFixYet = false)
            )
        )
        // 对照二：解龄检查只在"本进程还没见过新鲜解"时生效——
        // 位置保持 30 秒后解龄自然变老，那不能算缓存（12-07 16:32 那 81 秒的教训）。
        assertNull(
            "见过新鲜解之后，解龄变老不再拒（真静止长保持）",
            ArOriginGate.evaluate(
                114.4851720, 29.6054372, 4.9, 0.0, null,
                positionHold = true,
                coldStart = cached.copy(processAliveMillis = 30_000L, fixAgeMillis = 30_000L, noFreshFixYet = false)
            )
        )
    }

    /** 窗口内速度未提供 = 无法证明静止 → 拒（窗口外仍是"不参与判定"）。 */
    @Test
    fun `窗口内速度缺失视为未确认静止`() {
        val inWindow = ColdStartGate(processAliveMillis = 5_000L, zeroSpeedFrames = 3, fixAgeMillis = 800L)
        assertEquals(
            OriginRejection.COLD_START_UNSTILL,
            ArOriginGate.evaluate(lon, lat, 4.0, null, null, coldStart = inWindow)
        )
        assertNull(
            "窗口外口径不变：速度缺失不参与判定",
            ArOriginGate.evaluate(
                lon, lat, 4.0, null, null,
                coldStart = inWindow.copy(processAliveMillis = 90_000L)
            )
        )
    }

    /** 窗口内精度门与粘滞门一条都不放宽：09:37:19 那帧 acc=4.9 是真的过了精度门。 */
    @Test
    fun `窗口内精度门与粘滞门不变`() {
        val inWindow = ColdStartGate(processAliveMillis = 5_000L, zeroSpeedFrames = 5, fixAgeMillis = 900L)
        assertEquals(
            "acc 30 在窗口内同样拒",
            OriginRejection.ACCURACY,
            ArOriginGate.evaluate(lon, lat, 30.0, 0.0, null, positionHold = true, coldStart = inWindow)
        )
        val previous = ArOrigin(lonDeg = lon, latDeg = lat, accuracyM = 4.0, establishedAtMillis = 1L)
        assertEquals(
            "与上次已接受解全同，窗口内同样拒",
            OriginRejection.STALE_CACHE,
            ArOriginGate.evaluate(lon, lat, 4.0, 0.0, previous, positionHold = true, coldStart = inWindow)
        )
    }

    /** 窗口内不存在"跳过速度门"这回事——`speedGateBypassed` 必须恒为 false。 */
    @Test
    fun `窗口内不算跳过速度门`() {
        val inWindow = ColdStartGate(processAliveMillis = 5_000L)
        assertFalse(ArOriginGate.speedGateBypassed(0.62, positionHold = true, coldStart = inWindow))
        assertTrue(
            "窗口外照旧",
            ArOriginGate.speedGateBypassed(0.62, positionHold = true, coldStart = inWindow.copy(processAliveMillis = 61_000L))
        )
    }

    // ---- v0.3.9：四元组指纹 + 解冻首解（12-08 晚裁定）----

    /** 窗口外：指纹命中且未拒过 → 必须拒（替代已判死的解龄检查）。 */
    @Test
    fun `钉子_窗口外指纹命中必须拒`() {
        val outOfWindow = ColdStartGate(processAliveMillis = 120_000L)
        val fired = FixFingerprintGate(sameFrames = 3, alreadyRejected = false)
        assertEquals(
            OriginRejection.FINGERPRINT_HOLD,
            ArOriginGate.evaluate(
                lon, lat, 4.9, 0.0, null,
                positionHold = true,
                coldStart = outOfWindow,
                fingerprint = fired
            )
        )
    }

    /** 只拒首帧：同一轮里已经拒过一次 → 必须放行（真静止场景的唯一出路）。 */
    @Test
    fun `钉子_指纹只拒首帧_已拒过必须放行`() {
        val outOfWindow = ColdStartGate(processAliveMillis = 120_000L)
        val already = FixFingerprintGate(sameFrames = 9, alreadyRejected = true)
        assertNull(
            ArOriginGate.evaluate(
                lon, lat, 4.9, 0.0, null,
                positionHold = true,
                coldStart = outOfWindow,
                fingerprint = already
            )
        )
    }

    /**
     * 窗口内**不启用**指纹门——v0.3.8 的验收口径（`rejectedBy=COLD_START_UNSTILL` 等）
     * 必须逐位保留，加判据不能把上一包的归因改掉。
     */
    @Test
    fun `钉子_窗口内不启用指纹门`() {
        val inWindow = ColdStartGate(
            processAliveMillis = 5_000L,
            zeroSpeedFrames = 5,
            fixAgeMillis = 900L
        )
        val fired = FixFingerprintGate(sameFrames = 9, alreadyRejected = false)
        assertNull(
            "窗口内零速两帧已满足，指纹不该插一脚",
            ArOriginGate.evaluate(
                lon, lat, 4.9, 0.0, null,
                positionHold = true,
                coldStart = inWindow,
                fingerprint = fired
            )
        )
    }

    /** 无指纹 / 无解冻输入时（显示路径）行为与 v0.3.8 完全一致。 */
    @Test
    fun `钉子_未启用新判据时行为不变`() {
        val outOfWindow = ColdStartGate(processAliveMillis = 120_000L)
        assertNull(
            ArOriginGate.evaluate(
                lon, lat, 4.07, 0.001, null,
                positionHold = false,
                coldStart = outOfWindow
            )
        )
    }

    /** 解冻首解跳到 26 米外：必须拒（15:19:13 实测形态）。 */
    @Test
    fun `钉子_解冻首解跳变必须拒`() {
        val outOfWindow = ColdStartGate(processAliveMillis = 120_000L)
        val reference = ThawCheck(FrozenFix(lonDeg = lon, latDeg = lat, accuracyM = 4.9))
        assertEquals(
            OriginRejection.THAW_JUMP,
            ArOriginGate.evaluate(
                lonDeg = lon,
                latDeg = lat + 0.00024,
                accuracyM = 8.0,
                speedMps = 0.0,
                previousAccepted = null,
                positionHold = false,
                coldStart = outOfWindow,
                thaw = reference
            )
        )
    }

    // ─────────────────────────────────────────────────────────────────────
    // v0.4.1（P3）：解龄硬上限 30 秒
    // ─────────────────────────────────────────────────────────────────────

    /**
     * 回放 12-09 09:15:51：`acc=4.9 speed=0.01 holdFrames=58 fixAgeMs=57800`。
     *
     * 三条老判据（精度/速度/粘滞）全部放行——位置保持让速度门失效、坐标又不等于上一个原点。
     * 唯一能拦住的证据是**解的时间戳**：这是一分钟前的坐标。
     */
    @Test
    fun `回放09点15分51秒_解龄57点8秒必须被拒`() {
        assertEquals(
            OriginRejection.FIX_TOO_OLD,
            ArOriginGate.evaluate(
                lonDeg = 114.4848109,
                latDeg = 29.6051228,
                accuracyM = 4.9,
                speedMps = 0.01,
                previousAccepted = null,
                positionHold = true,
                fixAgeMillis = 57_800L
            )
        )
    }

    /**
     * 解龄门排在速度门**之前**：解停摆时 speed 也是旧的，报"设备在移动"是错误归因。
     */
    @Test
    fun `过旧优先于移动_因为速度本身也是旧的`() {
        assertEquals(
            OriginRejection.FIX_TOO_OLD,
            ArOriginGate.evaluate(
                lonDeg = lon,
                latDeg = lat,
                accuracyM = 4.0,
                speedMps = 0.53, // 一帧 60 秒前的解报"在走"
                previousAccepted = null,
                fixAgeMillis = 60_000L
            )
        )
    }

    /** 边界：恰 30 秒放行；30.001 秒拒。解龄未知不参与判定。 */
    @Test
    fun `解龄边界严格大于三十秒`() {
        assertNull(
            ArOriginGate.evaluate(lon, lat, 4.9, 0.0, null, fixAgeMillis = 30_000L)
        )
        assertEquals(
            OriginRejection.FIX_TOO_OLD,
            ArOriginGate.evaluate(lon, lat, 4.9, 0.0, null, fixAgeMillis = 30_001L)
        )
        assertNull(
            "解龄未知 = 不知道，不能凭一个不知道的数字拒绝现场",
            ArOriginGate.evaluate(lon, lat, 4.9, 0.0, null, fixAgeMillis = ColdStartGate.UNKNOWN_AGE)
        )
    }

    /**
     * 冷启动窗口内仍先归因 STALE_FIX（v0.3.8 验收口径不变），
     * 只有"见过新鲜解、但芯片又停摆很久"才落到 FIX_TOO_OLD。
     */
    @Test
    fun `窗口内过旧与缓存解各自归因`() {
        val cached = ColdStartGate(
            processAliveMillis = 4_000L,
            zeroSpeedFrames = 6,
            fixAgeMillis = 90_000L,
            noFreshFixYet = true
        )
        assertEquals(
            "比进程还老的解仍归 STALE_FIX",
            OriginRejection.STALE_FIX,
            ArOriginGate.evaluate(lon, lat, 4.9, 0.0, null, positionHold = true, coldStart = cached)
        )
        assertEquals(
            "见过新鲜解后停摆 45 秒 → FIX_TOO_OLD",
            OriginRejection.FIX_TOO_OLD,
            ArOriginGate.evaluate(
                lon, lat, 4.9, 0.0, null,
                positionHold = true,
                coldStart = cached.copy(fixAgeMillis = 45_000L, noFreshFixYet = false)
            )
        )
    }
}
