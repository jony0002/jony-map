package com.example.xiaofucamera.core.ar

/**
 * 解冻首解校验（v0.3.9，12-08 晚裁定）。
 *
 * ## 要拦的是哪一次
 *
 * 12-08 下午 15:19:13：坐标+方位冻结了 22 秒后"解冻"，**第一帧直接跳到 26.59m 之外、
 * `acc=30.00`** 的垃圾解。那次 `acc=30` 被精度门挡住了，但这是**运气**——
 * 如果芯片报的是 `acc=8.0` 而实际跳了 26m，精度门会原样放行，
 * 原点就落在 26 米开外，整场作业的坐标全错。
 *
 * 冻结期结束的第一帧是整条定位链**最不可信的帧**：芯片刚从上一次的固定解里放开，
 * 输出的是重收敛的中间值（多普勒还停在 0、坐标是外推的）。判据就针对这一帧：
 *
 * | 条件 | 阈值 | 依据 |
 * |---|---|---|
 * | 精度 | `acc ≤ 15m` | 与 [ArOriginGate.MAX_ACCURACY_M] 同源，不另立一套 |
 * | 距冻结解 | `≤ 5m` | 解冻瞬间的合理位移量；步行 1 秒最多 1.5m，5m 已留 3 倍余量 |
 *
 * 任一条不满足 → [OriginRejection.THAW_JUMP]。**只校验首解**，不追着后续帧查。
 *
 * ## 为什么只校验首解（而不是"一直查到合格为止"）
 *
 * 因为人真的会走开：解冻后走 50 米，所有帧距冻结解都 > 5m——若一直查，
 * 就把"正常走动"永久判成"跳变"，用户再也设不上原点。
 * 判据只在"刚解冻、人还站在原地"这个前提成立时才有意义。
 *
 * ## 为什么窗口是 1 跳而不是"一直查到合格为止"
 *
 * 严格意义的"首解"只活 1 个定时器跳（1 秒）。用户按下按钮的时刻是随机的，
 * 命中的概率约 1/3 都不到，等于这条判据在实机上几乎不存在。所以要放宽；
 * 但**放宽到多少不是本类自己说了算**——见下。
 *
 * ## ⛔ 窗口宽度必须**覆盖**判定窗口（12-10 R1 的教训，v0.5.8 修）
 *
 * 12-10 把 ⑥ 的判定窗口从 3s 放宽到 5s（[TestCriteria.THAW_TAP_WITHIN_SEC]），
 * 但本类的窗口当时还是 **3 跳 ≈3 秒**——于是 3~5 秒那一段成了**死区**：
 * 判定器觉得"点在窗口内"，可 `check()` 已经返回 [ThawCheck.NONE]，
 * 记下来的 `thawJumpM` 是 `none` → 判**证据不足**。
 *
 * 症状比"不过"更坏：界面上大字还在数「还剩 4s」，门却已经撤了。
 * 12-10 五个真样本里 3s → 0/5、5s → 1/5、6s → 3/5——样本**大多落在 3 秒以外**，
 * 也就是说只改判定窗口、不改本类，真实通过率仍是 **0/5**（全部转成"证据不足"）。
 *
 * 所以：`PENDING_FRAMES` 的取值由 [THAW_GUARD_MIN_FRAMES] 从判定窗口反推，
 * 并**多留 1 跳**。多留的那一跳是给"定时器跳与点击时刻不对齐"的：
 * 判定用 `dt = 按下 − 解除` 到毫秒，而本类按整跳递减，dt 恰好落在 5.00s 时
 * 第 5 跳已经把窗口收掉了——差一个 tick 就会把边界上的合格点击判成"证据缺失"。
 *
 * ⚠️ 已知边界：窗口内用户**恰好点了一下**才生效；窗外点则不校验。
 * 宁可漏拦一次，也不能把正常走动永久判成跳变（走 6 秒 ≈ 8.4m > 5m 就会被误拒），
 * 所以窗宽**只跟着判定窗口走，不独立放大**。现场判读靠日志里的 `thawJumpM` 字段。
 */
data class ThawCheck(
    /** 冻结期最后一帧（校验基准）；`null` = 当前不在解冻后的校验窗口内。 */
    val frozen: FrozenFix? = null
) {

    /** 这次点击要不要做解冻校验。 */
    val active: Boolean get() = frozen != null

    /**
     * 校验这一帧。
     *
     * @return `null` = 通过（或本来就不在校验窗口内）；否则为拒绝原因
     */
    fun rejectionFor(lonDeg: Double, latDeg: Double, accuracyM: Double): OriginRejection? {
        val base = frozen ?: return null
        if (!accuracyM.isFinite() || accuracyM <= 0.0 || accuracyM > ArOriginGate.MAX_ACCURACY_M) {
            return OriginRejection.THAW_JUMP
        }
        val jump = GeoMath.horizontalDistanceMeters(
            lon1Deg = base.lonDeg,
            lat1Deg = base.latDeg,
            lon2Deg = lonDeg,
            lat2Deg = latDeg
        )
        if (!jump.isFinite() || jump > MAX_JUMP_M) {
            return OriginRejection.THAW_JUMP
        }
        return null
    }

    /** 与冻结解的水平距离（米）；用于日志与提示文案。`NaN` = 无基准。 */
    fun jumpDistanceM(lonDeg: Double, latDeg: Double): Double {
        val base = frozen ?: return Double.NaN
        return GeoMath.horizontalDistanceMeters(
            lon1Deg = base.lonDeg,
            lat1Deg = base.latDeg,
            lon2Deg = lonDeg,
            lat2Deg = latDeg
        )
    }

    companion object {

        /** 允许的最大跳变量（米）：步行 1 秒 ≤ 1.5m，5m 留 3 倍余量。 */
        const val MAX_JUMP_M: Double = 5.0

        /** 未启用（显示路径 / 无冻结历史）。 */
        val NONE: ThawCheck = ThawCheck()
    }
}

/** 冻结期最后一帧（解冻校验的基准）。 */
data class FrozenFix(
    val lonDeg: Double,
    val latDeg: Double,
    val accuracyM: Double
)

/**
 * 冻结/解冻跟踪器（v0.3.9）。
 *
 * 只做一件事：记住"位置保持期最后一帧"，并在**解冻后的校验窗口内**把它挂成待校验基准。
 *
 * ## 为什么基准取"冻结期最后一帧"而不是"冻结期第一帧"
 *
 * 冻结期内坐标逐位不变（这正是位置保持的定义），所以第一帧与最后一帧是同一个坐标。
 * 取最后一帧只是为了让"精度"用冻结末期的值——芯片在冻结末期常把 acc 抬到 30，
 * 用第一帧的 4.9 会让基准看起来比实际准。
 *
 * ## 为什么不复用 [PositionHoldTracker]
 *
 * 那个类有 12-07 的裁定钉子（门槛 3 帧不许改），本类与它正交、可独立演进，
 * 合进去会让"改解冻窗口"变成一个可能碰到裁定的改动。
 */
class FreezeThawGuard {

    private var frozen: FrozenFix? = null
    private var wasHolding = false

    /** 解冻后还剩几跳校验机会。0 = 不在校验窗口内。 */
    private var pendingFrames = 0

    /**
     * 喂一帧（1 秒定时器调用，与 [PositionHoldTracker] 同一份输入）。
     *
     * @param holding 该帧是否处于位置保持（`PositionHoldTracker.isHolding`）
     */
    fun onFrame(lonDeg: Double, latDeg: Double, accuracyM: Double, holding: Boolean) {
        if (holding) {
            if (lonDeg.isFinite() && latDeg.isFinite() && accuracyM.isFinite()) {
                frozen = FrozenFix(lonDeg, latDeg, accuracyM)
                wasHolding = true
            }
            return
        }
        if (wasHolding) {
            // 解冻瞬间：把冻结解挂成待校验，开校验窗口（宽度见 [PENDING_FRAMES]）。
            // ⚠️ 本帧**不递减**：解冻那一帧本身就要能被校验（用户可能正好在那一刻点），
            // 递减会让窗口悄悄缩成 2 跳（历史 bug：先减后判的 off-by-one）。
            wasHolding = false
            pendingFrames = PENDING_FRAMES
            return
        }
        if (pendingFrames > 0) pendingFrames--
    }

    /** 当前待校验状态（纯读，不消费）。 */
    fun check(): ThawCheck =
        if (pendingFrames > 0 && frozen != null) ThawCheck(frozen) else ThawCheck.NONE

    /**
     * 消费掉本次校验机会（点击被拒或点击成功都调）。
     *
     * 与 [FixFingerprintGate] 的"只拒首帧"同一个原则：一次解冻只拦一次，
     * 拦完就放行，避免用户在同一次跳变上被连环拒。
     */
    fun consume() {
        pendingFrames = 0
        frozen = null
    }

    /** 清空（清原点 / 换场地）。 */
    fun reset() {
        frozen = null
        wasHolding = false
        pendingFrames = 0
    }

    companion object {
        /**
         * 判定窗口（秒）+ 1 跳冗余后，本类至少要保持有效的跳数。
         *
         * 与 [com.example.xiaofucamera.core.test.TestCriteria.THAW_TAP_WITHIN_SEC] 同源：
         * 那边是判定用的毫秒级窗口，这边是按整跳递减的校验窗口，**前者必须被后者覆盖**。
         * 单测 `ThawJumpGuardTest` 有一条闸门钉着这个不等式，改任何一边都会红。
         *
         * ⛔ 这里的 `5` 是**镜像值**，不是引用：`core/ar` 不许反向依赖 `core/test`
         * （自检脚手架将来要整块删掉）。两者的一致性由那条单测保证，不由共享常量保证
         * ——这正是 `decisions.md` §3.4「一个判据两个常量」要求的形态：**钉关系，不钉同一个变量**。
         */
        const val THAW_GUARD_MIN_FRAMES: Int = 5 + 1

        /** 解冻后允许校验的跳数（1 跳 ≈ 1 秒，由 1s 定时器递减），理由见 [ThawCheck] 类注释。 */
        const val PENDING_FRAMES: Int = THAW_GUARD_MIN_FRAMES
    }
}
