package com.example.xiaofucamera.core.ar

import kotlin.math.abs

/**
 * 静止判定器（任务 7.5 裁决①：0.3 m/s **单帧** → 0.1 m/s **连续两帧**）。
 *
 * ## 为什么要从"单帧"改成"两帧"
 *
 * 单帧阈值对**单次噪声**完全无免疫力：GPS 静止时相邻帧仍会跳 0.2~0.5m，
 * 1Hz 下折成 0.2~0.5 m/s。0.3 m/s 单帧阈值意味着"一次抖动就判运动"，
 * 于是位置被那一帧的噪声拽走，下一帧又判静止冻住——现场看到的是
 * "站着不动线每隔几秒抽一下"。
 *
 * 两帧确认把"单次尖峰"过滤掉：要进入静止态，必须**连续两帧**都低于阈值。
 * 代价是进入静止态晚一帧（1Hz 下 1 秒），这个代价远小于抽动。
 *
 * ## 为什么阈值同时从 0.3 降到 0.1
 *
 * 两个方向的改动是**配对**的，不能只改一个：
 *
 * - 只降阈值不加两帧 → 0.1 单帧更容易被噪声穿透（0.09 抖动就判静止），
 *   而真实慢走 0.2m/s 反而判静止（0.2 > 0.1 判运动，这里是对的）；
 * - 只加两帧不降阈值 → 慢走 0.2~0.3m/s 仍被判静止，位置被冻住，
 *   现场表现为"线跟丢了"（这正是 7.5-补 里我提的隐患）。
 *
 * 合起来的净效果：**0.1~0.3 m/s 这一段从"静止"翻成"运动"**（慢走不再冻住），
 * 而 **<0.1 m/s 这一段多要一帧确认**（静止不再被单次尖峰打断）。
 * 这是一次"两头都收紧"的改动，不是单向放松——合成样本回归（A/B/C 三组）
 * 就是为了把这条变化量化，见 `tem/d26/gen_speed_samples.py`。
 *
 * ## 判定表（`confirmFrames = 2`，严格 `<`）
 *
 * | 速度序列 | 输出（moving） | 说明 |
 * |---|---|---|
 * | 0.09, 0.09 | true → **false** | 第 2 帧才确认静止（晚一帧是有意的） |
 * | 0.09, 0.15 | true, true | 任一帧 ≥0.1 即脱离静止 |
 * | 0.05, 0.05, 0.20, 0.05, 0.05 | t, **f**, **t**, t, **f** | 静止-运动-静止两次切换 |
 *
 * ## 速度从哪来（自证禁止）
 *
 * 本类**只接收**已经算好的速度，不自己取位置——这是刻意的边界：
 * 速度由 [ArPositionEstimator] 提供，且不能用估计器输出的位置反算
 * （那会被慢修正/EMA 改过，把判定结果喂回判定输入，
 * 形成"自己证明自己静止"的循环）。
 *
 * 任务 7.6：输入从"原始 GPS 差分"换成"doppler 为主、差分旁路"
 * （见 ArPositionEstimator.resolveJudgeSpeed）——7.5b 真机实测证明
 * 差分在爬行时被芯片位置保持清零（恒 0）、多径时爆表（单帧 13.6 m/s），
 * doppler 与位置解算独立、两条都不沾。阈值 0.1 与两帧确认不变。
 *
 * 纯 JVM，无 Android 依赖，可直接单测。
 */
internal class StaticDetector(
    /** 静止速度阈值（米/秒）。低于它算"这一帧静止"。 */
    val thresholdMps: Double = DEFAULT_THRESHOLD_MPS,
    /** 确认静止需要的连续帧数。 */
    val confirmFrames: Int = DEFAULT_CONFIRM_FRAMES
) {

    /** 连续低于阈值的帧数（达到 [confirmFrames] 即判静止）。 */
    private var belowStreak: Int = 0

    /**
     * 上一次的判定结果。
     *
     * 初值 `true`（运动）：冷启动时宁可让位置跟着 GPS 走，也不要一上来就冻住——
     * 冻住的表现是"线钉在原地不动"，比"线有点抖"更难解释。
     */
    var lastMoving: Boolean = true
        private set

    /** 当前连续静止帧数（诊断/日志用）。 */
    val staticStreak: Int
        get() = belowStreak

    fun reset() {
        belowStreak = 0
        lastMoving = true
    }

    /**
     * 喂一帧速度，返回本帧是否判为"在移动"。
     *
     * @param speedMps 原始 GPS 相邻两点距离 ÷ 时间差（米/秒）。
     *   `NaN` / 非有限 = 本帧不可判（首帧、时间差 ≤0、坐标缺失）——
     *   **不推进窗口、不改状态**，直接沿用上一帧结论。理由：一帧算不出速度
     *   不代表人停下来了，凭空切换状态会让位置在异常帧上跳一下。
     */
    fun update(speedMps: Double): Boolean {
        if (!speedMps.isFinite()) {
            return lastMoving
        }
        val v = abs(speedMps)
        belowStreak = if (v < thresholdMps) belowStreak + 1 else 0
        lastMoving = belowStreak < confirmFrames
        return lastMoving
    }

    companion object {
        /**
         * 静止阈值 0.1 m/s。
         *
         * 出处：任务 7.4 批复原文「静止时冻结（沿用 速度<0.1m/s 两帧）」。
         * v0.2.9 实现成了 `movingSpeedMps = 0.3` 单帧（与批复不符），本批修正。
         */
        const val DEFAULT_THRESHOLD_MPS: Double = 0.1

        /** 确认帧数 2：同上批复原文的"两帧"。 */
        const val DEFAULT_CONFIRM_FRAMES: Int = 2
    }
}
