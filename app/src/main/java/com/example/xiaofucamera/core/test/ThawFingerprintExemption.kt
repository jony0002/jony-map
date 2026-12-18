package com.example.xiaofucamera.core.test

import com.example.xiaofucamera.core.ar.OriginRejection

/**
 * ⑥ 窗口内**指纹门一次性豁免**（v0.6.0，12-10 裁定「⑥ 三候选选 ②」）。
 *
 * ## 为什么要有它：同一套件里的两个零件互相拆台（结构性误伤）
 *
 * ⑥ 验的是"解冻后 5 秒内点原点，解冻首解这条门有没有落"。而现场能造出解冻的动作是
 * **站着不动等芯片憋住 → 再解冻**；在这段时间里，四元组指纹几乎必然是"连续 N 帧全同 → 命中"。
 *
 * 于是同一次点击会同时撞上两条门：
 *
 * | 门 | 它想说的事 |
 * |---|---|
 * | `ThawCheck`（解冻首解） | "这是一个新的、刚收敛的解，你可以拿它当基准" |
 * | `FixFingerprintGate`（四元组） | "这份解被反复端上来，位置没更新" |
 *
 * 这两句在 ⑥ 的场景里**互相否定**：守卫解除本身就等于"守卫认证了这一帧是解冻后的第一份新解"，
 * 此时再用"连续几帧全同"去否它，是拿 A 门的结论去否 B 门的前提。
 *
 * 12-10 取证：⑥ 的 6 个窗口内样本里 **5 个被 MOVING / FINGERPRINT_HOLD 拒**，
 * 而 ⑥ 判 PASS 需要一个 `accepted=true` 的点击 → 失败方式虽然变诚实了（R2 之后判"证据不足"），
 * 通过率仍接近 0。这不是现场做得不对，是判据自己打自己（与 R8「校验窗 < 判定窗」同族）。
 *
 * ## 三条约束（裁定原文）
 *
 * 1. **只豁免指纹门**：`rejection` 不是 [OriginRejection.FINGERPRINT_HOLD] 一律不豁免。
 *    `MOVING` 照拒——"在走"与"解冻"无关，走路时点原点本来就不该被免。
 * 2. **每个 ⑥ 段只豁免一次**：额度在段开始时复位（见 [TestModeRecorder.start]）。
 *    一次性是为了不让它变成"⑥ 里什么都放行"。
 *
 *    ⚠️ 已豁免但**其余门仍然拒**（例如人没挪动 → `STALE_CACHE`）时，额度算已用掉：
 *    允许"连点几次把额度烧穿"就等于把 ⑥ 变成免检，而"再点一次"这条人工兜底
 *    （裁定 ③）本来就要求人真的动一下。日志会写「指纹门已豁免，仍被 X 拒」，不许静默。
 * 3. **不许静默**：豁免发生时 `wouldHaveRejectedBy` 必须落到 evidence 与日志里
 *    （见 `TestMark.OriginTap.wouldHaveRejectedBy`），事后能读出"这一次本来会被指纹门拦"。
 *
 * ## 它只存在于自检脚手架里
 *
 * 豁免的前提是"正在跑 ⑥"，也就是只在 TestMode 段内成立。撤掉 TestMode（删 `core/test/`）
 * 时本类随之消失，**正常外业的门链一个字节都没变**——这是选择"改脚手架"而不是
 * "放宽产品判据"的原因。
 */
class ThawFingerprintExemption {

    private var used = false

    /** 本段额度是否已用掉（日志/UI 判读用）。 */
    val consumed: Boolean get() = used

    /** 段开始/结束时复位额度。 */
    fun reset() {
        used = false
    }

    /**
     * 这一次点击要不要豁免指纹门。
     *
     * ⚠️ 只有真正返回 `true` 时才消耗额度：被 `MOVING` 拒的那一次不该把额度烧掉，
     * 否则"走两步 → 停下 → 解冻"的正常流程会先被速度门白烧一次豁免。
     *
     * @param running 正在跑的自检项；只有 [TestId.THAW_WINDOW] 享受豁免
     * @param rejection 主门链给出的拒因（`null` = 没被拒，无需豁免）
     * @param inThawWindow 当前是否处于解冻后的校验窗口（`ThawCheck.active`）
     */
    fun tryExempt(
        running: TestId?,
        rejection: OriginRejection?,
        inThawWindow: Boolean
    ): Boolean {
        if (running != TestId.THAW_WINDOW) return false
        if (rejection != OriginRejection.FINGERPRINT_HOLD) return false
        if (!inThawWindow) return false
        if (used) return false
        used = true
        return true
    }
}
