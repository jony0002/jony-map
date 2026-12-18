package com.example.xiaofucamera.core.ar

import kotlin.math.abs

/**
 * 位置保持检测（v0.3.5，12-07 下午桥上实测后新增）。
 *
 * ## 要解决的问题：坐标不动，速度却在报"在走"
 *
 * 12-07 下午现场连续 16 次设原点全部被拒，日志全是「设备在移动（速度=0.44）」，而
 * 那段时间 CSV 里**坐标一个字节都没变**：
 *
 * | 时段 | 时长 | 坐标种类 | speed（全程不变） | 现场点了 |
 * |---|---|---|---|---|
 * | 16:28:02~16:28:33 | 31s | 1 | 0.276 | 4 次 |
 * | 16:31:03~16:31:23 | 21s | 1 | 0.620 | 4 次 |
 * | 16:32:23~16:33:43 | 81s | 1 | 0.438 | 6 次 |
 *
 * 机理：芯片进入**位置保持**后不再输出新解，`speed`（多普勒）跟着一起冻住，而冻住的
 * 值是**最后一次真实运动的速度**。于是"人站着没动"与"速度门说在走"同时成立，
 * 速度门在这类帧上**物理上不可信**——它测的不是当前状态，是历史残留。
 *
 * ## 为什么是"跳过"而不是"放宽阈值"
 *
 * 0.276 / 0.438 / 0.620 / 0.797 都出现过，而且与实际是否走动无关；调阈值永远追不上。
 * 正确做法是让判据**在不可信的输入上失效**，而不是给它一个更宽松的常数。
 *
 * ## 为什么门槛是"连续 3 帧"而不是 2 帧
 *
 * 芯片今天的输出节奏是**"新解一帧 + 重复一帧"交替**（16:31:27 新、28 同、29 新、30 同…），
 * 所以**真实走动时**连续相同帧数天然就会到 2。用 2 帧做门槛等于对所有人放行。
 * 3 帧才意味着"出现了超出交替节奏的重复"，即解算真的停了。
 *
 * ⚠️ **已知边界**（现场数据实测，不要当成理论顾虑）：16:31:35~16:31:42 有 **8 帧**坐标
 * 完全相同，而那段时间用户是在走动的（16:31:43 一步走了 1.22m）。也就是说"走动中芯片
 * 偶发憋住几秒"确实存在，3 帧门槛对这类帧会放行。当前取舍是：放行的代价 = 原点落在
 * 用户当时所在位置（精度仍受精度门约束，日志会写清），比"站着按不动"轻。
 *
 * 📌 **2026-12-07 裁定：门槛维持 3 帧，不收紧到 5 秒，也不改成"≥10 秒"。**
 * 那个 8 帧案例的实际跨度约 7 秒——5 秒挡不住它（7s > 5s），10 秒才挡得住，
 * 但 10 秒会把"真静止、芯片只憋了 6~9 秒"的常见情形也判成"没在保持"，
 * 于是站着按不动又回来了。**没有"只挡那个案例、不伤真静止"的阈值**，所以不调。
 * 升到 10 秒的唯一触发条件是现场出现**真实误设**（有日志+CSV 证明那几帧确实在走），
 * 而不是"又看到了 16:31 这个案例"。完整论证见 [ArOriginGate] 类注释同名小节；
 * 钉子测试见 `PositionHoldTrackerTest.门槛维持三帧_该裁定不许被悄悄放宽`。
 * ⛔ 改 [REQUIRED_FRAMES] 会直接让那条测试变红，必须先把裁定推翻再改。
 *
 * ## 与粘滞门的分工
 *
 * 粘滞门比的是"与上一个**已接受原点**完全相同"（防重启后恢复的缓存旧解）；
 * 本类比的是"与**上一帧**完全相同"（防速度门在位置保持期误判）。两者正交，都要过。
 */
class PositionHoldTracker(
    private val requiredFrames: Int = REQUIRED_FRAMES
) {

    private var lastLon = Double.NaN
    private var lastLat = Double.NaN
    private var consecutive = 0

    /** 当前是否判定为位置保持（连续 [requiredFrames] 帧坐标相同）。 */
    var isHolding: Boolean = false
        private set

    /** 当前已连续相同的帧数（含当前帧）；日志判读用。 */
    val consecutiveFrames: Int get() = consecutive

    /**
     * 喂一帧定位坐标。
     *
     * @return 该帧是否处于位置保持（与 [isHolding] 同值）
     */
    fun onFix(lonDeg: Double, latDeg: Double): Boolean {
        if (!lonDeg.isFinite() || !latDeg.isFinite()) {
            reset()
            return false
        }
        val same = lastLon.isFinite() && lastLat.isFinite() &&
            abs(lonDeg - lastLon) <= SAME_POSITION_EPS_DEG &&
            abs(latDeg - lastLat) <= SAME_POSITION_EPS_DEG
        consecutive = if (same) {
            if (consecutive < Int.MAX_VALUE) consecutive + 1 else consecutive
        } else {
            1
        }
        lastLon = lonDeg
        lastLat = latDeg
        isHolding = consecutive >= requiredFrames
        return isHolding
    }

    /** 清空状态（换场地 / 清原点时用，避免拿上一场的冻结状态判定新一场）。 */
    fun reset() {
        lastLon = Double.NaN
        lastLat = Double.NaN
        consecutive = 0
        isHolding = false
    }

    companion object {
        /** 判定位置保持所需的连续相同帧数（理由见类注释）。 */
        const val REQUIRED_FRAMES: Int = 3

        /**
         * "坐标相同"的容差（度）。
         *
         * ## v0.5.0 裁定：`1e-9` → `1e-6`（12-09 实测后改）
         *
         * 旧值 `1e-9° ≈ 0.11mm` 是**判据比观测细 100 倍**的经典坑：
         * CSV 用 `%.7f`（1.06cm）写坐标，现场看到"30 行逐位一样"；
         * 而芯片在位置保持期的坐标在**亚厘米级**抖动，判据里每一帧都算"不同"，
         * 于是 `sameStreak` 永远到不了 3 —— 解冻证据不成立 → 渲染侧守卫不触发 →
         * 12-09 15:56:02 那一帧 40.3m 直接上了屏。
         *
         * `1e-6° ≈ 0.11m` 的口径依据：
         * - 真静止时芯片抖动实测在**亚厘米**量级（远小于 0.11m），能吃掉；
         * - 步行 2 秒走 2.8m = `2.5e-5°`，比容差大 25 倍，**不会**把走动误判成保持；
         * - 与 CSV 的 7 位小数（1.06cm）同量级，取证分辨率与被判对象终于对上了。
         *
         * ⚠️ 同一常量被 [FixFingerprint] 与 [ThawRenderGuard] 共用，改它会同时
         * 影响指纹门与渲染守卫——这是**故意的**：三者判的都是"位置有没有动"。
         * ⛔ 别在这里为了某一处调宽/调窄，先看 `docs/decisions.md` 的 12-09 裁定。
         */
        const val SAME_POSITION_EPS_DEG: Double = 1e-6
    }
}
