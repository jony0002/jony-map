package com.example.xiaofucamera.core.ar

import java.util.Locale

/**
 * 「现在这一帧能不能当世界原点」的**唯一结论**（v0.3.6）。
 *
 * ## 为什么必须把结论统一成一个值
 *
 * 12-07 傍晚现场：站定不动，进度条卡在 13%~63% 再也不涨，但同一时刻按「原点」按钮
 * **设定成功**。也就是说界面上同时存在两个互相矛盾的判断：
 *
 * | 判断 | 谁在做 | 依据 |
 * |---|---|---|
 * | 进度条 "才 63%，还没好" | [ArOriginCapture.progress] | 样本数 / 时间（事件计数） |
 * | 按钮 "可以设" | [ArOriginGate.evaluate] | 精度 / 速度 / 粘滞（当前帧） |
 *
 * 两者是**两套独立逻辑**，天然会打架：进度条数的是"攒了几个样本"，
 * 按钮判的是"这一帧能不能用"。凡是"芯片不再产出新解"的场合（位置保持），
 * 事件不再到达 → 样本不涨 → 进度永远到不了 100%；而当前这一帧的坐标、
 * 精度完全达标 → 门判据通过。用户看到的就是"能点成功但条卡住"。
 *
 * 本类把**可设性**收敛为一份：只由 [ArOriginGate] 决定。
 * 进度条退回它本来的身份——"自动平均攒到哪了"，纯展示，不再参与决定"能不能设"。
 *
 * ## 为什么"把冻结重复帧计入采样"是错的（否掉方案 a）
 *
 * 位置保持期芯片不再产出新解，重复到达的是**同一份解**。把它计成新样本，
 * 会让 `sampleCount` 从 1 变成 8 而**坐标一个字节没变**——写进 [ArOrigin.logText]
 * 的"样本=8"就是伪精度：它冒充了"√8 降噪"，实际上是同一个解投了 8 票。
 * 手动设定的"样本=1 精度=4.9m"至少是诚实的，伪样本连诚实都没有。
 *
 * 所以自动采集的样本规则**不动**：一个**新解**一个样本，没新解就没新样本。
 *
 * ## 两种状态各自的文案
 *
 * v0.4.1（P2）起状态行**拆成两段**，各有前缀，不再把两件事拼成一句话：
 *
 * | 段 | 回答 | 例 |
 * |---|---|---|
 * | `原点:` | 世界基准有没有、活了多久、还能不能换 | 原点:沿用 16分钟前 · 可重设 · 低精度 / 原点:未设 · 可设(±4.9m) |
 * | `定位:` | 这一帧定位本身是什么状态、为什么 | 定位:在移动(0.53m/s) / 定位:超过30秒未更新 · 稍候或移至开阔处 |
 *
 * 12-09 外业现场把这两段读成了一行（"沿用上次原点" + "设备在移动" 连读），
 * 误以为"原点丢了、界面在翻牌"——两段文字挨着排、又都没有标签，读错是必然的。
 * 拆段之后：**"原点"说结论，"定位"说原因**，同一个原因不会在两张嘴里各说一遍。
 *
 * 被拒时弹的 Snackbar 走 [rejectText]，与 `定位:` 段**同一套词、同一个数字**
 * （v0.3.7：原来只有"定位精度不达标"，没有数值，事后无法区分精度门与无定位）。
 * v0.4.1 起三套门（指纹门/粘滞门/移动门）的"位置没更新"统一成同一句话，
 * 差别只留在日志 `rejectedBy=` 里——现场看到的永远是同一件事，不该有三种说法。
 *
 * @property hasFix 当前是否有定位（无定位时任何判据都无从谈起）
 * @property hasOrigin 是否已有原点（有 → 不存在"可设"问题，只有"重设"）
 * @property originRestored 原点是**沿用上次持久化值**（v0.4.1；0.8.6 起状态行统一写「沿用」，此标志只进日志）
 * @property rejection 当前帧被哪条判据拒绝；`null` = 通过
 * @property accuracyM 当前帧水平精度（米），`NaN` = 未知
 * @property speedMps 平台速度（米/秒），`null` = 设备未提供
 * @property positionHold 当前是否处于位置保持（此时速度门被跳过）
 * @property holdFrames 已连续相同的帧数（日志判读用）
 * @property coldStart 冷启动窗口判据输入（v0.3.8）；默认 [ColdStartGate.NONE] = 窗口外。
 *   v0.4.1 起它的 `fixAgeMillis` 同时是 P3 解龄门的输入与提示文案的依据
 * @property thawJumpM 解冻首解距冻结解的水平距离（米，v0.3.9）；`NaN` = 未做该项校验。
 *   **只用于 Snackbar 文案**（"距解冻前 26.6m"比"定位刚跳变"更能解释现场看到的现象）
 */
data class ArOriginReadiness(
    val hasFix: Boolean = false,
    val hasOrigin: Boolean = false,
    val originRestored: Boolean = false,
    /**
     * 现原点**存活时长**（毫秒，v0.6.0 / R9）；[ORIGIN_AGE_UNKNOWN] = 未知（没有建立时刻）。
     *
     * 12-10 现场：七段 D 回环全部沿用一个 15:02:36 设的原点，最老 **955 秒**（≈16 分钟），
     * 而界面上只有"沿用上次"四个字——**955 秒这件事当场看不见**，事后只能翻日志算。
     * 把年龄写进状态行，是"沿用多久"从日志事实变成界面事实的唯一办法。
     */
    val originAgeMillis: Long = -1L,
    /**
     * 现原点是否为**低精度记录**（0.8.5 记录制 / R40：所有手动记录都是单点/短窗中位数，
     * `lowPrecision=true`）。屏显与日志同源（§3.6）：状态行「原点:」段显式标出，
     * 不许只存在于日志里。
     */
    val originLowPrecision: Boolean = false,
    val rejection: OriginRejection? = null,
    /**
     * 当前定位是否为降级解（0.8.7 / R44 G2：NETWORK 兜底，`GeoFix.degraded=true`）。
     *
     * 屏显、CSV `loc_status` 与 AR 位姿冻结**同源取本字段**（用户确认 B）：
     * `true` 时 `定位:` 段显式写「网络降级 … · AR 线已冻结」，原点判定同步受阻；
     * AR 层按 [com.example.xiaofucamera.domain.location.FixSourcePolicy.qualifiesForGate]
     * 冻结最后合格帧。⛔ 不允许只存在于日志。
     */
    val locationDegraded: Boolean = false,
    val accuracyM: Double = Double.NaN,
    val speedMps: Double? = null,
    val positionHold: Boolean = false,
    val holdFrames: Int = 0,
    val coldStart: ColdStartGate = ColdStartGate.NONE,
    val thawJumpM: Double = Double.NaN
) {

    /**
     * 冷启动窗口内**旁路被禁用**（v0.3.8 验收字段）。
     *
     * 定义为"处于窗口 **且** 位置保持"：这正是 v0.3.7 会跳过速度门的那一类帧，
     * 也是 09:37:19.700 那次误设的入口。日志里看到 `coldStartBypassDisabled=true`
     * 就说明这一次的放行**不是**靠旁路，而是真的满足"零速两帧"。
     *
     * 窗口外恒为 `false`——不是"没打出来"，是"没有旁路可禁"。
     */
    val coldStartBypassDisabled: Boolean get() = coldStart.inWindow && positionHold

    /** 连续零速帧数（日志字段 `zeroSpeedFrames`）。 */
    val zeroSpeedFrames: Int get() = coldStart.zeroSpeedFrames

    /** 该帧解龄（毫秒；-1 = 未知）。日志字段 `fixAgeMs`；v0.4.1 起同时是 P3 解龄门的输入。 */
    val fixAgeMillis: Long get() = coldStart.fixAgeMillis

    /** 解龄是否已超过 [ArOriginGate.MAX_FIX_AGE_MILLIS]（30 秒）。提示文案据此换口径。 */
    val fixTooOld: Boolean
        get() = fixAgeMillis != ColdStartGate.UNKNOWN_AGE &&
            fixAgeMillis > ArOriginGate.MAX_FIX_AGE_MILLIS

    /**
     * 现在点「原点」会不会成功。
     *
     * 这就是界面必须显示的那一件事：它由 [ArOriginGate] 算出，与
     * `AppViewModel.setArOriginHere` 走**同一个函数、同一份入参**，
     * 所以"界面说能设"与"点了真的设上"不可能不一致。
     */
    val ready: Boolean get() = hasFix && !hasOrigin && rejection == null

    /**
     * 状态行**左段**：`原点:`——世界基准有没有、还能不能换（v0.4.1 / P2）。
     *
     * 只回答"结论"，**不带原因**：原因是右段（[locationStatusText]）的事。
     * 两段各说一件事，才不会出现"沿用上次"与"设备在移动"连读成一个句子的误读。
     *
     * @param progress 自动平均进度 0~1；只在"未设 + 不可设"时作为补充（"采集 63%"）。
     *   可设时不显示——那会诱导现场等一个**永远不会到 100%** 的数字（v0.3.6 的病根）。
     */
    fun originStatusText(progress: Double = 0.0): String = when {
        hasOrigin -> buildString {
            append("原点:沿用")
            // 0.8.6（R40 修正口径，用户拍板 12-17 09:35）："已设置了就是沿用"——
            // 不再区分"本次已设/跨场沿用自"，新旧一律「沿用」+ 年龄；"基准新不新"
            // 的线索由年龄数值承担。年龄未知（旧持久化数据没有建立时刻）时不编，
            // ⛔ 不许写「0秒前」。
            if (originAgeMillis >= 0L) {
                append(originAgeText(originAgeMillis))
            }
            append(if (rejection == null) " · 可重设" else " · 重设受阻")
            // 0.8.5 记录制（R40）：低精度标识屏显与日志同源——绝对精度等 RTK，
            // 单点记录的基准必须当场看得见"它不承担绝对精度"。
            if (originLowPrecision) append(" · 低精度")
        }
        !hasFix -> "原点:未设"
        ready -> String.format(Locale.ROOT, "原点:未设 · 可设(%s)", accuracyText())
        else -> {
            val suffix = if (progress > 0.0 && progress < 1.0) {
                String.format(Locale.ROOT, " · 采集%.0f%%", progress * 100)
            } else {
                ""
            }
            "原点:未设 · 受阻$suffix"
        }
    }

    /**
     * 状态行**右段**：`定位:`——这一帧定位本身是什么状态，以及为什么（v0.4.1 / P2）。
     *
     * 取值规则与 `原点:` 段互补：这里永远是"原因/现状"，不重复"能不能设"这个结论。
     * ⛔ 三套门对同一种情况必须用同一句话（P2②）：`STALE_CACHE` 与 `FINGERPRINT_HOLD`
     * 在物理上是同一件事（位置没更新），现场文案不区分，只留日志 `rejectedBy=` 区分。
     */
    fun locationStatusText(): String = when {
        // 0.8.11（R47）：定位源关闭时直接说关闭，不装成"尚无定位/正常"。
        rejection == OriginRejection.LOCATION_DISABLED ->
            "定位:已关闭 · 打开系统定位后等新解再设原点"
        !hasFix -> "定位:尚无定位"
        // 0.8.12（拍板甲）：降级帧独立成条后仍与状态行同源；优先于"超过30秒未更新"
        // （降级期间该看的是"当前是网络兜底 + AR 线已冻结"）。
        locationDegraded || rejection == OriginRejection.LOCATION_DEGRADED -> String.format(
            Locale.ROOT,
            "定位:网络降级(network %.1fm) · AR 线已冻结",
            accuracyM
        )
        // 停摆优先：解龄 > 30 秒时，下面所有"走动"类的建议都是错的（走动不能让芯片出解）
        fixTooOld -> String.format(
            Locale.ROOT,
            "定位:超过%d秒未更新 · 稍候或移至开阔处",
            ArOriginGate.MAX_FIX_AGE_MILLIS / 1000
        )
        rejection == null -> String.format(Locale.ROOT, "定位:正常(%s)", accuracyText())
        rejection == OriginRejection.ACCURACY ->
            String.format(
                Locale.ROOT,
                "定位:精度差(%s)",
                if (accuracyM.isFinite() && accuracyM > 0.0) {
                    String.format(Locale.ROOT, "%.0fm", accuracyM)
                } else {
                    "未知"
                }
            )
        rejection == OriginRejection.MOVING ->
            if (speedMps != null && speedMps.isFinite()) {
                String.format(Locale.ROOT, "定位:在移动(%.2fm/s)", speedMps)
            } else {
                "定位:在移动"
            }
        rejection == OriginRejection.STALE_CACHE ||
            rejection == OriginRejection.FINGERPRINT_HOLD ->
            // v0.5.9（R10）：有原点时**只报现状，不给行动指令**。
            // `STALE_CACHE` 的物理含义就是"这一帧与原点逐位相同"——刚设完原点、人还站在原地，
            // 它必然命中。原来这里写「走动1~2米重试」，等于刚写完基准就让人走开
            // （走开就偏离了刚设的那一点），而且人会以为"没设上"。
            if (hasOrigin && rejection == OriginRejection.STALE_CACHE) {
                String.format(Locale.ROOT, "定位:与原点同位置(%s)", accuracyText())
            } else {
                "定位:位置未更新 · 走动1~2米重试"
            }
        rejection == OriginRejection.COLD_START_UNSTILL ->
            if (zeroSpeedFrames > 0) {
                String.format(
                    Locale.ROOT,
                    "定位:静止确认中(%d/%d帧)",
                    zeroSpeedFrames,
                    ArOriginGate.REQUIRED_ZERO_SPEED_FRAMES
                )
            } else {
                "定位:刚启动 · 请站定2秒"
            }
        rejection == OriginRejection.STALE_FIX -> "定位:等新解(解早于本次启动)"
        rejection == OriginRejection.THAW_JUMP ->
            if (thawJumpM.isFinite()) {
                String.format(Locale.ROOT, "定位:刚跳变(距解冻前%.1fm) · 稍等2秒", thawJumpM)
            } else {
                "定位:刚跳变 · 稍等2秒"
            }
        else -> "定位:未就绪"
    }

    /** 界面该用哪种颜色（绿=可设 / 琥珀=有阻碍 / 中性=状态说明）。 */
    enum class Tone { READY, BLOCKED, INFO }

    val tone: Tone
        get() = when {
            hasOrigin -> Tone.INFO
            ready -> Tone.READY
            else -> Tone.BLOCKED
        }

    private fun accuracyText(): String =
        if (accuracyM.isFinite() && accuracyM > 0.0) {
            String.format(Locale.ROOT, "%.1fm", accuracyM)
        } else {
            "未知"
        }

    /**
     * 点「原点」被拒时那条 Snackbar 的文案（v0.3.7）。
     *
     * ## 为什么要从 data class 里出，而不是在 ViewModel 里拼字符串
     *
     * 现场验收的一条硬标准是"**被拒的提示里要有具体精度值**"——否则事后无法区分
     * "因为精度 30m 被拒"与"因为没定位被拒"。原来 ViewModel 里只有
     * `"原点未设定：" + rejection.label`（"定位精度不达标"），**没有数字**，
     * 数值只出现在面板状态行与 `XC_Render` 日志里，Snackbar 一闪就没了。
     *
     * 这里复用面板同一个 [reasonText]/[accuracyText]，保证"面板说因为什么"
     * 与"弹出来说因为什么"用的是同一套词与同一个数字，不会出现两处各说一半。
     */
    fun rejectText(): String = when {
        !hasFix -> if (hasOrigin) "原点仍是上一次那个（这次没换）：还没有定位" else "原点未设定：还没有定位"
        rejection == null -> ""
        // v0.5.9（R10 证据）：有原点时**不许**再说"原点未设定"——原点明明设着（旧的那个在用）。
        // 12-10 现场 7 次"写入成功时上一条被拒提示仍在屏上"，人看到的是「原点未设定」，
        // 而状态行同时写着「原点:已设」，两条提示互相打架。
        hasOrigin -> String.format(
            Locale.ROOT,
            "原点仍是上一次那个（这次没换）：%s · 精度 %s",
            reasonText(),
            accuracyText()
        )
        else -> String.format(Locale.ROOT, "原点未设定：%s · 精度 %s", reasonText(), accuracyText())
    }

    /** 拒绝原因（给现场看的人话，不是日志里的 `rejection.label`）。 */
    private fun reasonText(): String = when (rejection) {
        // 0.8.12（拍板甲）：优先级与 ArOriginGate.recordRejection 一致——
        // 定位源关闭 → 降级帧（网络降级/AR 线已冻结）→ 解龄过旧 → 精度。
        OriginRejection.LOCATION_DISABLED ->
            "定位已关闭，不能设原点 · 请先打开系统定位并等新解"
        OriginRejection.LOCATION_DEGRADED ->
            "定位网络降级（网络解只供显示，AR 线已冻结，不参与原点判定），不能设原点 · 等 GPS 新解再点"
        OriginRejection.FIX_TOO_OLD -> String.format(
            Locale.ROOT,
            "定位过旧（已 %d 秒未更新，超过30秒无新解，不能设原点）· 请稍候或移至开阔处；急用可开关一次飞行模式 10~15 秒",
            fixAgeMillis / 1000L
        )
        OriginRejection.ACCURACY ->
            if (locationDegraded) {
                "定位网络降级（网络解只供显示，AR 线已冻结，不参与原点判定），不能设原点 · 等 GPS 新解再点"
            } else {
                String.format(Locale.ROOT, "定位精度超出 %.0fm", ArOriginGate.MAX_ACCURACY_M)
            }
        OriginRejection.MOVING ->
            if (speedMps != null && speedMps.isFinite()) {
                String.format(Locale.ROOT, "设备在移动 %.2fm/s", speedMps)
            } else {
                "设备在移动"
            }
        // v0.4.1（P2②）：粘滞门与指纹门是**同一件事**（位置没更新），现场文案统一。
        // 差别只留在日志 `rejectedBy=` 里；同一件事在界面上有三种说法只会制造"界面在翻牌"的错觉。
        //
        // v0.5.9（R10）：`STALE_CACHE` 的判据是"与**现原点**逐位相同"（`previousAccepted`
        // 就是原点），所以有原点时它的物理事由**不是缓存**，而是"你还站在原点旁"。
        // 原来那句"（与上次原点同一份解）"配着 `label` 里的"疑似缓存陈旧解"，把现场引到了
        // "是不是用了缓存旧解"的方向上——12-10 16:27:08 距写入仅 1.8 秒就被判"缓存"，
        // 物理上不可能是跨进程缓存。现在按"有没有原点"分成两句，⛔ 不再出现"缓存"字样。
        OriginRejection.STALE_CACHE -> if (hasOrigin) {
            "与原点同一坐标（同一份解，位置没变）· 想换位置就走动 1~2 米再点"
        } else {
            "位置未更新（与上次已定解同一份）· " + staleHint()
        }
        OriginRejection.COLD_START_UNSTILL ->
            if (zeroSpeedFrames > 0) {
                String.format(
                    Locale.ROOT,
                    "刚启动，静止确认中（%d/%d 帧）",
                    zeroSpeedFrames,
                    ArOriginGate.REQUIRED_ZERO_SPEED_FRAMES
                )
            } else {
                "刚启动，需站定 2 秒再设原点"
            }
        OriginRejection.STALE_FIX -> "定位解早于本次启动（疑似缓存），等新解"
        OriginRejection.FINGERPRINT_HOLD -> "位置未更新 · " + staleHint()
        OriginRejection.THAW_JUMP ->
            if (thawJumpM.isFinite()) {
                String.format(Locale.ROOT, "定位刚跳变（距解冻前 %.1fm），请稍等 2 秒再设", thawJumpM)
            } else {
                "定位刚跳变（刚解冻的解不可信），请稍等 2 秒再设"
            }
        null -> "尚未判定"
    }

    /**
     * "位置没更新"该怎么办（v0.4.1 / P2③）。
     *
     * 走动**只在一个前提下有效**：芯片还在出解，只是出的是一样的解。若芯片已经停摆
     * （解龄 > 30 秒），走动不会产生任何新解，让用户"走两步"是把人支去白跑——
     * 12-09 现场"停摆时提示走动 1~2 米"就是这个坑。
     */
    private fun staleHint(): String =
        if (fixTooOld) "请稍候或移至开阔处" else "请走动 1~2 米后重试"

    companion object {

        /** 原点年龄未知（没有建立时刻 / 旧持久化数据）。⛔ 不许把它写成 0 秒。 */
        const val ORIGIN_AGE_UNKNOWN: Long = -1L

        /**
         * 原点年龄的人话（v0.6.0 / R9）：`" 12秒前"` / `" 16分钟前"` / `" 3小时前"`。
         *
         * 为什么按"秒 / 分钟 / 小时"三档而不是固定格式：现场要的是一眼判断
         * "这还是刚才那个基准吗"。`0.26小时前` 需要心算，`16分钟前` 不需要。
         *
         * 取**下取整**：955 秒显示"15分钟前"（不是"16"）。少报一点比多报好——
         * R7b 那个"沿用 >10 分钟提示重设"的阈值，宁可晚一分钟提示，也不要在 9 分 40 秒就喊。
         */
        fun originAgeText(ageMillis: Long): String {
            if (ageMillis < 0L) return ""
            val sec = ageMillis / 1000L
            return when {
                sec < 60L -> " ${sec}秒前"
                sec < 3600L -> " ${sec / 60L}分钟前"
                else -> " ${sec / 3600L}小时前"
            }
        }

        /**
         * 写入**成功**后给现场看的确认语（v0.5.9 / R10）。
         *
         * ## 为什么要专门有一句"成功"的话
         *
         * 12-10 现场：写入成功的路径**一句话都不说**，而 10 秒前那次"被拒"的 Snackbar 还挂在屏上
         * （`SnackbarDuration.Long`）。人看到的是「原点未设定：位置未更新…」，
         * 而状态行同时写着「原点:已设」——**两条提示互相矛盾，且错的那条更显眼**。
         *
         * 取证：7 次"写入成功时旧提示仍在屏上"，其中 **5 次写入坐标与该次被拒坐标逐位相同**
         * （同一份解先被拒、再点一次被接受，因为指纹门是"只拒首帧"的一次性门）。
         *
         * 所以成功必须**显式说一句**，并且走同一条 Snackbar 通道——新消息会让
         * `showSnackbar` 的协程重启，上一条被拒提示随之取消。这就是"清残留"的实现方式：
         * 不是去猜哪条该撤，而是让最新的事实覆盖它。
         *
         * @param reset v0.6.0（R9）：这一次是**重设**（覆盖旧原点）而不是首次设定。
         *   `true` 时说"已重设"——现场要能一眼区分"新建了基准"与"换掉了旧基准"，
         *   后者会让全场已拍的 AR 位置整体偏移（⑩ 重设那条用例的就是这件事）。
         *
         * ⛔ 本函数只产文案，不参与任何判定，也不触发任何写入。
         */
        fun acceptedText(accuracyM: Double, reset: Boolean = false): String {
            val what = if (reset) "原点已重设" else "原点已设"
            return if (accuracyM.isFinite() && accuracyM > 0.0) {
                String.format(Locale.ROOT, "%s（精度 %.1fm）", what, accuracyM)
            } else {
                "$what（精度未知）"
            }
        }

        /**
         * 判定一帧（**唯一入口**：按钮点击与界面显示都调它）。
         *
         * @param previousAccepted 现原点（粘滞判据只与它比）
         * @param coldStart 冷启动窗口判据输入（v0.3.8）；默认窗口外 = v0.3.7 行为。
         *   v0.4.1 起它的 `fixAgeMillis` 同时喂 P3 解龄门
         * @param originRestored 原点是**沿用上次持久化值**（v0.4.1，只影响 `原点:` 段的措辞）
         * @param fingerprint 四元组指纹（v0.3.9）。**显示路径必须传 [FixFingerprintGate.NONE]**：
         *   该判据是一次性的（只拒首帧），被 1 秒定时器每秒重算会把额度吃掉
         * @param thaw 解冻首解校验（v0.3.9）。显示路径同样传 [ThawCheck.NONE]
         */
        fun evaluate(
            hasFix: Boolean,
            lonDeg: Double,
            latDeg: Double,
            accuracyM: Double,
            speedMps: Double?,
            previousAccepted: ArOrigin?,
            positionHold: Boolean,
            holdFrames: Int,
            coldStart: ColdStartGate = ColdStartGate.NONE,
            originRestored: Boolean = false,
            /** v0.6.0（R9）：现原点存活时长；[ORIGIN_AGE_UNKNOWN] = 未知。只影响状态行措辞。 */
            originAgeMillis: Long = ORIGIN_AGE_UNKNOWN,
            fingerprint: FixFingerprintGate = FixFingerprintGate.NONE,
            thaw: ThawCheck = ThawCheck.NONE,
            locationDegraded: Boolean = false
        ): ArOriginReadiness {
            if (!hasFix) {
                return ArOriginReadiness(
                    hasFix = false,
                    hasOrigin = previousAccepted != null,
                    originRestored = originRestored,
                    originAgeMillis = originAgeMillis,
                    locationDegraded = locationDegraded,
                    accuracyM = accuracyM,
                    speedMps = speedMps,
                    positionHold = positionHold,
                    holdFrames = holdFrames,
                    coldStart = coldStart
                )
            }
            val rejection = ArOriginGate.evaluate(
                lonDeg = lonDeg,
                latDeg = latDeg,
                accuracyM = accuracyM,
                speedMps = speedMps,
                previousAccepted = previousAccepted,
                positionHold = positionHold,
                coldStart = coldStart,
                // v0.4.1（P3）：解龄只有一个来源——[ColdStartGate.fixAgeMillis]，
                // 由 `coldStartGateFor(fix)` 从 `Location.time` 算出。⛔ 不许在这里另算一遍。
                fixAgeMillis = coldStart.fixAgeMillis,
                fingerprint = fingerprint,
                thaw = thaw
            )
            return ArOriginReadiness(
                hasFix = true,
                // 有原点时 gate 仍会回一个"通过"，但语义上不存在"可设"——那是"重设"，不是就绪
                hasOrigin = previousAccepted != null,
                originRestored = originRestored,
                originAgeMillis = originAgeMillis,
                rejection = rejection,
                locationDegraded = locationDegraded,
                accuracyM = accuracyM,
                speedMps = speedMps,
                positionHold = positionHold,
                holdFrames = holdFrames,
                coldStart = coldStart,
                // v0.5.3：**无条件**输出"该帧距冻结解的距离"，不再只在 `THAW_JUMP` 时才有值。
                // 理由：⑥ 要判"解冻窗口内点的这一次，首解跳了多少"，而成功点击
                // （`accepted=true`）以前恒拿不到这个数（写死 NaN），导致"有值"与"成功"
                // 结构性互斥、⑥ 永远过不了。
                // 语义不变：`ThawCheck.jumpDistanceM` 在校验窗口外（frozen=null）返回 NaN，
                // 即 "NaN = 当时不在解冻窗口"，与 [ArOriginGateLog] 的 `thawJumpM=none` 一致。
                // ⛔ 展示层只在 `rejection == THAW_JUMP` 分支里读它，故不会出现
                // "正常解冻也提示刚跳变"的回归。
                thawJumpM = thaw.jumpDistanceM(lonDeg, latDeg)
            )
        }
    }
}
