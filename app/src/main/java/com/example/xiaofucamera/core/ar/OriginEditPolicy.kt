package com.example.xiaofucamera.core.ar

/**
 * 「设原点 / 重设原点」这一格按钮的**唯一策略**（v0.6.0 / R9）。
 *
 * ## 为什么要单独抽一个对象
 *
 * R9 的第一条要求是「重设不降标准，与首次同门」。这句话在代码里只有两种写法：
 *
 * - 在 `ArSpotOverlay` 里写 `if (hasOrigin || quality.allowed) …` —— 那就等于
 *   "已经有原点时不再过质量门"，**正好是要求禁止的那件事**；
 * - 把"能不能点"收敛成一个函数、**签名里没有 `hasOrigin`** —— 重设与首次走的是同一行代码，
 *   想让它降标准就必须改这个函数（改不动就说明它没降）。
 *
 * 这里选后者。函数的入参只有"质量门结论"与"自检豁免"，⛔ 没有"有没有原点"这一项：
 * **原点存不存在不参与"这一格能不能点"的判定**，它只影响按钮上的字（[label]）。
 *
 * ## 重设与首次的差别只有一处
 *
 * | | 首次设定 | 重设 |
 * |---|---|---|
 * | 可点条件 | 质量门四条全满足 | **同左（一模一样）** |
 * | 覆盖确认 | 不弹（无损失） | 弹「重设世界原点？」 |
 * | 证据字段 | `originReset=false` | `originReset=true` + `originResetReason` |
 * | 成功提示 | 「原点已设（精度 x.xm）」 | 「原点已重设（精度 x.xm）」 |
 *
 * 差别全在"提示与留痕"，**不在门槛**——门槛一动，重设就成了绕过 R7 的后门。
 */
object OriginEditPolicy {

    /** 重设由头：人主动点「重设原点」（v0.6.0 唯一会真的出现的取值）。 */
    const val RESET_REASON_MANUAL: String = "manual"

    /**
     * 重设由头：沿用过久、界面提示后才重设（R7b 观察项的落点，**尚未上线**）。
     *
     * 字段先留好：等"沿用 >10 分钟提示重设"上线时，历史数据里"为什么换基准"
     * 不会和老数据混成同一种。⛔ 现在不要产出这个值。
     */
    const val RESET_REASON_AGE_HINT: String = "ageHint"

    /** 「原点 / 重设原点」这一格上的字。 */
    fun label(hasOrigin: Boolean): String = if (hasOrigin) "重设原点" else "原点"

    /**
     * 这一格能不能点。
     *
     * **0.8.5 记录制（R40，12-17 拍板）：恒可点。** 质量门停止拦截（参数迭代到头，
     * 见 [ArOriginGate.recordRejection] 的裁定说明）；无定位/定位源关闭/解龄超过 30s
     * 的陈旧解（0.8.11 / R47 补齐缓存解红线）与精度超 5m 由**点击路径**给出明确拒因并
     * 弹提示，按钮不再替用户预判。
     * `quality`/`bypassed` 参数保留只为不破调用点与日志观察（质量门结论继续作为
     * 观察数据写入日志），⛔ 不再参与"能不能点"。
     */
    fun chipEnabled(quality: OriginQuality, bypassed: Boolean = false): Boolean = true

    /** 置灰时写在按钮旁的原因；记录制下恒为空串（按钮不再置灰）。 */
    fun blockReason(quality: OriginQuality, bypassed: Boolean): String = ""
}
