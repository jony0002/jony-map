package com.example.xiaofucamera.core.ar

import kotlin.math.abs

/**
 * 冷启动窗口（进程启动后 60 秒内）的**额外判据**（v0.3.8，12-08 外业裁定 1）。
 *
 * ## 为什么需要它：一个"合法"的判据组合会放出一个错的原点
 *
 * 12-08 上午 09:36:45 重启进程，09:37:19.700（进程起来 **34.6 秒**）点「原点」**设定成功**，
 * 而那正是芯片刚从缓存解重收敛的过程中：
 *
 * | 时刻 | 门控看到的 | 说明 |
 * |---|---|---|
 * | 09:36:47.119 | acc=4.9 speed=0.243 | 重启后**第一帧**，坐标与上一进程 09:35:26 逐位相同（系统把旧解原样还回） |
 * | 09:36:48.504 | speed=0.24 → **拒 MOVING** | 正确：`holdFrames=2`，旁路没生效，速度门拦住了 |
 * | 09:36:56.402 | speed=0.54 → **拒 MOVING** | 正确：同上 |
 * | 09:37:19.700 | speed=0.00 **holdFrames=4** → **接受** | `holdFrames ≥ 3` → [ArOriginGate] 跳过速度门；粘滞门要求"与上次已接受解全同"，而这一帧坐标 ≠ 09:33:11 的原点 → 也放行 |
 *
 * 三条判据各自都对，组合起来却放行了一个 **距上一原点 4.43m** 的解（芯片此时每秒还在
 * 跳 1~3m，acc 报 4.9 是"解已收敛"的假象）。根因不是某条阈值定错了，而是
 * **速度门旁路没有冷启动意识**：旁路的前提是"芯片位置保持 ⇒ speed 是冻结的历史值"，
 * 而冷启动头一分钟里 speed 恰恰处在"重收敛的过渡值/残留值"上，前提不成立。
 *
 * ## 窗口内改两条（窗口外一条都不动）
 *
 * | 判据 | 窗口外（v0.3.7 及以前） | 窗口内（v0.3.8） |
 * |---|---|---|
 * | 位置保持旁路 | `holdFrames ≥ 3` 即跳过速度门 | **禁用**（`holdFrames` 照常记录，但不参与放行） |
 * | 速度门 | `speed < 0.1` | **必须 `speed == 0.000` 且连续 2 帧**（[ArOriginGate.ZERO_SPEED_EPS_MPS]） |
 * | 解龄 | 无 | 进程还没收到过"新鲜解"时，解龄 > 门槛 → 拒（[ColdStartGate.staleFixThresholdMillis]） |
 *
 * 精度门（15m）与粘滞门**两个窗口完全一致**——这次不改它们，也不该改：
 * 09:37:19 那帧 acc=4.9 是真的过了精度门，问题不在精度。
 *
 * ## 为什么"零速两帧"能挡住 09:37:19，而单纯禁旁路挡不住
 *
 * 禁旁路之后速度门重新生效，但那帧 `speed=0.00`（门控读的是 `fix.speedMps`，与 CSV
 * 的 `speed_mps` 是两个口径，见 `docs/field-samples.md` 口径禁令第 4 条）——
 * 单帧 0.00 依然会放行。要求**连续 2 帧**才是"确实停住了"：09:37:15~18 那四帧
 * speed 还在 0.199 上，按 1 秒定时器计数，按下那一刻计数是 0~1，因此被拒。
 *
 * ## 解龄检查为什么也要有（第二道）
 *
 * 若某一帧缓存解的 speed 恰好是 0.000 并维持了两帧（09:38:16 那种形态：
 * 坐标冻结 + speed 恒 0.000），零速两帧**会放行**——它和"人真的站着"在数据上无法区分。
 * 唯一还能区分的是**解的时间戳**：`Location.time` 是这份解被算出来的时刻，
 * 重启后系统还回的缓存解带着上一进程的时间。所以窗口内再加一条：
 * 进程还没见过新鲜解时，解龄超过门槛就拒（[OriginRejection.STALE_FIX]）。
 *
 * ⚠️ **这条防线的有效性取决于系统是否保留原始 `time`**：若框架给缓存解重打了时间戳，
 * `fixAgeMs` 会接近 0，这条检查就成了空转。日志里已经把这个值打出来了
 * （`fixAgeMs=`），下一趟外业只需看 09:36:47 那一帧的 `fixAgeMs` 是不是几千毫秒以上，
 * 就能判定它到底有没有用。**在拿到那个数之前，不许把它当成"已经防住了"。**
 *
 * ## 门槛为什么是 `max(5s, 进程存活 + 5s)`
 *
 * 一个解如果比"本进程活到现在的时间"还老，它**必然**是上一进程算的——这条判据不依赖
 * 绝对时钟，也不受系统时钟被改的影响（`processAliveMillis` 是单调时钟）。5 秒是给
 * 2 秒定位间隔 + 回调抖动留的余量。两项取大，是为了让窗口前几秒（进程才活 3 秒）
 * 不至于把"上一进程 4 秒前的解"当成新鲜解。
 *
 * 设备时钟未同步时 `fixAgeMs` 会是个巨大值 → 窗口内一律 `STALE_FIX`。这是**有意的失败方向**
 * （宁可让用户等 60 秒），而且日志能一眼看出来：`fixAgeMs` 远大于门槛且不随时间下降。
 *
 * @property processAliveMillis 距 [com.example.xiaofucamera.core.bench.BenchProbe.onAppStart]
 *   的毫秒数；[UNKNOWN_ALIVE] = 未打点 → **不启用**窗口判据（不能凭一个不知道的数字改判据）
 * @property zeroSpeedFrames 连续 `speed == 0.000` 的帧数（1 秒定时器口径，见 [ColdStartGuard]）
 * @property fixAgeMillis 该帧解的年龄；[UNKNOWN_AGE] = 设备没给 `time`
 * @property noFreshFixYet 本进程**还没收到过**新鲜解（= 手上这份可能是上一进程的缓存解）
 */
data class ColdStartGate(
    val processAliveMillis: Long = UNKNOWN_ALIVE,
    val zeroSpeedFrames: Int = 0,
    val fixAgeMillis: Long = UNKNOWN_AGE,
    val noFreshFixYet: Boolean = false
) {

    /** 是否处于冷启动窗口。`processAliveMillis` 未知 → `false`（判据保持 v0.3.7 行为）。 */
    val inWindow: Boolean
        get() = processAliveMillis in 0..WINDOW_MILLIS

    /**
     * 解龄门槛（毫秒）：取 `max(5s, 进程存活 + 5s)`，理由见类注释。
     */
    val staleFixThresholdMillis: Long
        get() = maxOf(MAX_FIX_AGE_MILLIS, processAliveMillis + MAX_FIX_AGE_MILLIS)

    /** 该帧是否**已被判定**为上一进程遗留的缓存解（解龄超过门槛且本进程还没见过新鲜解）。 */
    val staleFix: Boolean
        get() = noFreshFixYet &&
            fixAgeMillis != UNKNOWN_AGE &&
            fixAgeMillis > staleFixThresholdMillis

    companion object {

        /** 冷启动窗口长度：进程启动后 60 秒（12-08 裁定 1 给定的边界，不做微调）。 */
        const val WINDOW_MILLIS: Long = 60_000L

        /** 单帧解龄的基本余量（毫秒）：定位间隔 2 秒 + 回调抖动。 */
        const val MAX_FIX_AGE_MILLIS: Long = 5_000L

        /** 进程存活时长未知（`BenchProbe` 尚未打点）。 */
        const val UNKNOWN_ALIVE: Long = -1L

        /** 解龄未知（`GeoFix.timeMillis <= 0`）。 */
        const val UNKNOWN_AGE: Long = -1L

        /** 窗口外/无冷启动要求的默认值：`inWindow = false`，等价于 v0.3.7 的判据。 */
        val NONE: ColdStartGate = ColdStartGate()
    }
}

/**
 * 冷启动判据的**输入跟踪器**（v0.3.8）。
 *
 * 只负责数两件事，不判定：
 * 1. `speed == 0.000` 连续了几帧；
 * 2. 本进程有没有见过"新鲜解"（决定解龄检查要不要生效）。
 *
 * ## 为什么由 1 秒定时器喂，而不是每个定位回调喂
 *
 * 与 [PositionHoldTracker] 同一条教训（v0.3.6）：定位回调挂在
 * `LaunchedEffect(currentLocation)` 上，而 `StateFlow` 对**同一个解不重复发射**——
 * 芯片位置保持时连续几十帧逐位相同，回调被去重吞掉，计数器就永远停在 1，
 * "连续 2 帧"永远不成立 → 站着按不动（正是 12-07 下午 16 次误拒的形态）。
 * 定时器读"当前定位"是数据流无关的，不受去重影响。
 *
 * 代价是"帧"的含义变成"1 秒定时器的连续 2 次读数 ≈ 2 秒"，而不是"2 个回调"。
 * 这个语义与 [PositionHoldTracker] 的"连续 3 帧 ≈ 3 秒"一致，现场理解也一致。
 *
 * ## 为什么 `noFreshFixYet` 只增不减
 *
 * 它是**进程级事实**（"这个进程见过新鲜解没有"），一旦见过就永久为真：
 * 见过新鲜解之后手上的旧解不可能是"上一进程遗留"，解龄检查也就没有意义了。
 * 位置保持期间解龄会自然增长到几十秒——那时 `noFreshFixYet` 早已为假，
 * 解龄检查**不会**误伤"人真的站着、芯片憋住"的常见情形（12-07 16:32 那 81 秒）。
 */
class ColdStartGuard {

    /** 连续 `speed == 0.000` 的帧数（1 秒定时器口径）。 */
    var zeroSpeedFrames: Int = 0
        private set

    /** 本进程是否见过新鲜解（解龄 ≤ [ColdStartGate.MAX_FIX_AGE_MILLIS]）。 */
    var seenFreshFix: Boolean = false
        private set

    /**
     * 喂一帧（1 秒定时器调用）。
     *
     * @param speedMps 平台速度；`null`/非有限值 = 未提供 → 零速计数**归零**
     *   （"不知道"不能当成"零"，与 [ArOriginGate] 的口径一致）
     * @param fixAgeMillis 该帧解龄；[ColdStartGate.UNKNOWN_AGE] = 未知
     */
    fun onFrame(speedMps: Double?, fixAgeMillis: Long) {
        zeroSpeedFrames = if (
            speedMps != null &&
            speedMps.isFinite() &&
            abs(speedMps) < ArOriginGate.ZERO_SPEED_EPS_MPS
        ) {
            if (zeroSpeedFrames < Int.MAX_VALUE) zeroSpeedFrames + 1 else zeroSpeedFrames
        } else {
            0
        }
        // 解龄未知按"新鲜"处理：不能因为设备没给 time 就把人挡在门外
        // （这条只影响"要不要启用解龄检查"，不影响任何一条速度/精度判据）
        if (fixAgeMillis == ColdStartGate.UNKNOWN_AGE ||
            fixAgeMillis <= ColdStartGate.MAX_FIX_AGE_MILLIS
        ) {
            seenFreshFix = true
        }
    }

    /**
     * 生成当前判据输入。
     *
     * @param processAliveMillis 距进程启动毫秒数
     * @param fixAgeMillis 当前帧解龄
     */
    fun snapshot(processAliveMillis: Long, fixAgeMillis: Long): ColdStartGate =
        ColdStartGate(
            processAliveMillis = processAliveMillis,
            zeroSpeedFrames = zeroSpeedFrames,
            fixAgeMillis = fixAgeMillis,
            noFreshFixYet = !seenFreshFix
        )
}
