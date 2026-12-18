package com.example.xiaofucamera.core.ar

/**
 * 甲（12-14 拍板 / R12）：**质量门的保持期**（latch）。
 *
 * ## 它解决的那件事
 *
 * 12-13 / 12-14 两趟逐帧重放（`tem/d77/门判据数据核算.md`）：
 * 四条判据**联合**成立的时间只占 **1.9% / 0.0%**，平均 4.5~23 分钟才亮一次、每次 2~4 秒。
 * 现场的说法是"重设原点一闪就灰，根本不适合常规使用"。
 *
 * 病因不是某条判据写错，而是**四条在等同一个物理瞬间**：精度好 + 新解刚落地 + 离散小，
 * 本来就是同一个事件的不同侧面。所以单条放宽救不回来（精度是双峰，放宽等于没放）。
 * 唯一线性的杠杆是**把那个瞬间延长**——满足一次，就让它保持 N 秒。
 *
 * ## 安全边界（这条挂了 = 整个修法作废）
 *
 * 保持期**只吸收两条判据**：`FIX_AGE`（解龄）与 `COUNT`（合格解数）。
 * 它们是**更新率的代理变量**（`解龄≤3s` 隐含"2 秒一个解"、`COUNT≥3` 隐含"10 秒能凑 3 个"），
 * 与"这个位置准不准"**不同源**：
 *
 * | 判据 | 12-13 拦截率 | 回答的问题 | 保持期 |
 * |---|---|---|---|
 * | `ACC` 精度 | 49.7% | 位置**此刻**准不准 | ⛔ 一破即撤 |
 * | `SPREAD` 离散 | 14.7% | 位置**最近**稳不稳 | ⛔ 一破即撤 |
 * | `FIX_AGE` 解龄 | 27.7% | 有没有新解（更新率） | ✅ 吸收 |
 * | `COUNT` 合格解 | 5.3% | 10s 能否凑 3 个（更新率） | ✅ 吸收 |
 *
 * ⚠️ 这是**安全边界，不是方便**。若让 `ACC`/`SPREAD` 也被吸收，等同 R7 防线（19.8m 教训）作废——
 * 12-10 15:04 那个原点就是设在"正在走"的窗口里：单帧精度 4.7m 看着合格，
 * 前后十秒坐标散了 19.8m，之后走一整圈都不可能闭合。**§7-5 撤销专项验的就是这一条。**
 *
 * ## 记录口径（⛔ 与写入侧的关系，别读错）
 *
 * 保持期内点下去，写入的坐标**仍是当前帧**（`LATEST_FIX` 口径，与改动前一致）——
 * 本类**不改写入路径**。"落保持开始帧"（`LATCHED_FRAME`）需要改
 * `setArOriginHere` 的入参，属 §7-8 的 A/B 题目（必须先有 §7-5 撤销数据，
 * 否则分不清"基准旧了"与"基准根本没验过"）。⛔ 在那之前不留空枚举冒充"已支持"。
 */
class OriginQualityLatch(
    /** 保持时长（毫秒）。10 / 30 / 60 三档由 §7-4 真机定档，⛔ 不许现场随手改。 */
    private val holdMillis: Long = GateLatchConfig.HOLD_MILLIS_DEFAULT
) {

    /** 最近一次"四条全过"的墙钟时刻；`null` = 当前没有可保持的基准。 */
    private var latchedAtMillis: Long? = null

    /** 正被保持时返回剩余毫秒，否则 0（供 UI 显示"保持中剩 Ns"）。 */
    fun remainMillis(nowMillis: Long): Long {
        val since = latchedAtMillis ?: return 0L
        val elapsed = nowMillis - since
        if (elapsed < 0L || elapsed > holdMillis) return 0L
        return holdMillis - elapsed
    }

    /** 清空保持（自检段切换、原点被重设、时基跳变时调用）。 */
    fun reset() {
        latchedAtMillis = null
    }

    /**
     * 在原始质量门结论外面套一层保持。
     *
     * @param quality 原始判定（`OriginQualityGate.evaluate` 的输出，语义不动）
     * @param nowMillis 墙钟时刻（⛔ 单测注入，不读系统时钟）
     */
    fun onEvaluate(quality: OriginQuality, nowMillis: Long): OriginQuality {
        // ⓪ 红态 / 黄态**不参与保持**：它们本身就是兜底，再被保持一层就等于
        // "红灯自动续命成绿灯"。类型上挡掉，而不是靠调用方记得别传（§3.5）。
        if (quality.tier != GateTier.NONE) return quality

        // ① 这一帧真的全过：刷新基准时刻，原样放行
        if (quality.allowed) {
            latchedAtMillis = nowMillis
            return quality.copy(latched = false, latchRemainMillis = 0L, revoked = false)
        }

        // ② 从没全过 → 没什么可保持的
        val since = latchedAtMillis ?: return quality

        // ③ 超时（含时钟倒流：elapsed<0 时不能"保持到未来"）→ 正常置灰
        val elapsed = nowMillis - since
        if (elapsed < 0L || elapsed > holdMillis) {
            latchedAtMillis = null
            return quality
        }

        // ④ 保持期内，但破坏的是"位置准不准"那一类 → 当场撤销（安全边界）
        if (!GateLatchConfig.isAbsorbable(quality.blockKind)) {
            latchedAtMillis = null
            return quality.copy(revoked = true)
        }

        // ⑤ 保持期内，破坏的只是"更新率" → 放行，但如实标注是保持给的
        return quality.copy(
            allowed = true,
            blockReason = "",
            latched = true,
            latchRemainMillis = holdMillis - elapsed,
            revoked = false
        )
    }
}

/**
 * 保持期的参数与分类（**常量集中一处**，⛔ 不许散落——同源常量纪律 §3.4）。
 *
 * ⛔ 这里**不得**再出现第二个精度常量：红灯（乙′）要 15m 必须走分级判定，
 * 不能复制 `OriginQualityGate.MAX_ACCURACY_M`（5.0）另写一份。
 */
object GateLatchConfig {

    /** 默认保持时长：30s（三档 10/30/60，§7-4 定档后改这一个数）。 */
    const val HOLD_MILLIS_DEFAULT: Long = 30_000L

    /** 三档候选（§7-4 同趟各测 3 次）。 */
    val HOLD_PRESETS_MILLIS: LongArray = longArrayOf(10_000L, 30_000L, 60_000L)

    /** 可以被保持期吸收的判据：**只有**更新率的两个代理变量。 */
    val ABSORB_BLOCK_KINDS: Set<String> = setOf(BLOCK_FIX_AGE, BLOCK_COUNT)

    /** 一破即撤的判据：位置准不准（`NO_FIX` = 没有定位，当然不能保持）。 */
    val REVOKE_BLOCK_KINDS: Set<String> = setOf(BLOCK_ACCURACY, BLOCK_SPREAD, BLOCK_NO_FIX)

    /**
     * 这一类拦截能不能被保持期吸收。
     *
     * 用**白名单**而不是黑名单：将来新增一种 `blockKind` 时，
     * 默认结果是"不被吸收"（安全侧），而不是"被静默吸收"。
     */
    fun isAbsorbable(blockKind: String): Boolean = blockKind in ABSORB_BLOCK_KINDS
}
