package com.example.xiaofucamera.core.ar

import java.util.Locale

/**
 * 原点门控的**结构化日志**（v0.3.7，外业"C 冷启动即点"用例的取证面）。
 *
 * ## 为什么要另起一行，而不是把信息塞进现有 [com.example.xiaofucamera.core.log.FieldLog] 文本
 *
 * 现有 `XC_Render` 那几行是**给人读的**（"世界原点设定被拒：定位精度不达标（精度=30.0m 速度=未知）"），
 * 句子结构随文案调整而变，`grep` 得到的是"句子"不是"字段"。而冷启动测试要回答的是一个**机器可判**
 * 的问题：**被拒那一刻，进程起来多久了、用的是哪一帧解、被哪条门拦的。**
 *
 * 所以这里固定成 `key=value` 单行，字段名当契约：
 *
 * ```
 * event=reject rejectedBy=ACCURACY lon=114.4849070 lat=29.6052520 acc=30.0 speed=none \
 *   positionHold=false holdFrames=1 coldStartElapsedMs=18344
 * ```
 *
 * ## 字段口径
 *
 * | 字段 | 含义 | 为什么必要 |
 * |---|---|---|
 * | `event` | `reject` / `accept` / `rejectNoFix` | 成功与被拒用同一前缀，一条 grep 就把一对拉平 |
 * | `rejectedBy` | `ACCURACY` / `MOVING` / `STALE_CACHE` / `COLD_START_UNSTILL` / `STALE_FIX`（= [OriginRejection] 的枚举名，依次对应精度门/速度门/粘滞门/冷启动未静止/解龄） | 现场最常误判的是"到底哪条门" —— 文案只说"不达标"，不说"三条里哪一条" |
 * | `coldStartElapsedMs` | 距 `Application.onCreate` 首行（[com.example.xiaofucamera.core.bench.BenchProbe.onAppStart]）的毫秒数 | 冷启动测试的核心变量：前 30 秒 vs 1~3 分钟后 |
 * | `acc` | 该帧水平精度（米，1 位小数） | 与 Snackbar 口径一致；`NaN` 原样写出，不美化 |
 * | `speed` | 平台速度（米/秒，2 位小数） | `none` = 设备未提供（不是 0，不能混淆） |
 * | `lon`/`lat` | 该帧坐标（7 位小数） | **唯一能把日志行钉到 CSV 某一行的东西**——事后对时刻靠它 |
 * | `positionHold`/`holdFrames` | 当时是否位置保持、已连续相同几帧 | 回答"速度门被跳过没有、凭几帧跳的" |
 * | `coldStartBypassDisabled` | 冷启动窗口内旁路被禁用（v0.3.8） | **验收字段**：`true` 说明这次放行不是靠旁路，而是真满足"零速两帧" |
 * | `zeroSpeedFrames` | 连续 `speed == 0.000` 的帧数（v0.3.8） | 回答"被拒是因为没停住，还是因为别的原因" |
 * | `fixAgeMs` | 该帧解的年龄（毫秒，v0.3.8） | 判定"解龄检查到底有没有用"的唯一依据：缓存首帧若只有几百毫秒，说明系统重打了时间戳，这条防线是空转 |
 * | `fingerprintFrames` | 四元组指纹已连续全同的帧数（v0.3.9） | 回答"这次是被指纹拦的，还是被别的门拦的"；配合 `rejectedBy=FINGERPRINT_HOLD` 判读 |
 * | `fingerprintBreak` | 上一次计数复位被哪一项打破：`none`/`coord`/`acc`/`speed`/`unknown`（v0.3.9） | 12-08 裁定 ⑥：把"冻着却没被指纹拦"变成可观测项。`fingerprintFrames=1 fingerprintBreak=acc` 就是"精度档位抖动把计数打断了"，不是判据漏了 |
 * | `fingerprintBreakAgo` | 距上一次真断点过了几帧（v0.4.1 / P4） | 断因自 v0.4.1 起保留到下一个真断点，可能已经很旧。**两个字段必须一起看**：`break=acc ago=412` 是"412 帧前被打断过"，不是"这一轮被 acc 打断" |
 * | `thawJumpM` | 该帧距冻结解的水平距离（米，v0.3.9） | `none` = 当时不在解冻校验窗口；有值且 >5 则说明"解冻跳变"确实发生过 |
 *
 * ## 时钟纪律
 *
 * `coldStartElapsedMs` **必须**来自既有 `BenchProbe` 的启动时刻，⛔ 不许在门控里另起
 * `System.currentTimeMillis()` 基准——那样"启动耗时"与首屏口径会变成两个时钟，
 * 现场两个数对不上时没人能判定哪个是对的。
 *
 * ## 与判据的关系
 *
 * 本对象**只格式化，不判定**。入参原样来自 [ArOriginGate.evaluate] 的输入与输出，
 * 所以日志里出现 `rejectedBy=ACCURACY` 与按钮真的被拒是同一件事，不可能出现
 * "日志说拒了、按钮却成功"这种自相矛盾的记录（v0.3.6 的两个裁判教训）。
 */
object ArOriginGateLog {

    /** logcat tag（项目约定 `XC_*`，这个是门控专用，便于 `logcat -s ArOriginGate`）。 */
    const val TAG = "ArOriginGate"

    /** 未知启动耗时（`BenchProbe` 尚未打点）。原样写出，便于识别"这条日志不可用于计时判读"。 */
    const val UNKNOWN_ELAPSED: Long = -1L

    /** 解龄未知（`GeoFix.timeMillis <= 0`）。原样写出，不美化。 */
    const val UNKNOWN_AGE: Long = ColdStartGate.UNKNOWN_AGE

    /**
     * 被拒（判据之一）。
     *
     * @param rejection 拦下来的那条门
     * @param lonDeg 该帧经度
     * @param latDeg 该帧纬度
     * @param accuracyM 该帧精度（米）；`NaN` = 未知
     * @param speedMps 平台速度；`null` = 设备未提供
     * @param positionHold 该帧是否位置保持（决定速度门是否被跳过）
     * @param holdFrames 已连续相同的帧数
     * @param coldStartElapsedMs 距进程启动毫秒数；[UNKNOWN_ELAPSED] = 未知
     * @param coldStartBypassDisabled 冷启动窗口内旁路被禁用（v0.3.8）
     * @param zeroSpeedFrames 连续零速帧数（v0.3.8）
     * @param fixAgeMs 该帧解龄（毫秒；[UNKNOWN_AGE] = 未知，v0.3.8）
     * @param fingerprintFrames 四元组指纹已连续全同帧数（v0.3.9）
     * @param fingerprintBreakAgo 距上一次真断点过了几帧（v0.4.1）
     * @param thawJumpM 该帧距冻结解的水平距离（米，v0.3.9）；`NaN` = 不在解冻校验窗口
     */
    fun reject(
        rejection: OriginRejection,
        lonDeg: Double,
        latDeg: Double,
        accuracyM: Double,
        speedMps: Double?,
        positionHold: Boolean,
        holdFrames: Int,
        coldStartElapsedMs: Long,
        coldStartBypassDisabled: Boolean = false,
        zeroSpeedFrames: Int = 0,
        fixAgeMs: Long = UNKNOWN_AGE,
        fingerprintFrames: Int = 0,
        fingerprintBreak: FingerprintBreak = FingerprintBreak.NONE,
        fingerprintBreakAgo: Int = 0,
        thawJumpM: Double = Double.NaN
    ): String = buildString {
        append("event=reject")
        append(" rejectedBy=").append(rejection.name)
        appendCoord(lonDeg, latDeg)
        append(" acc=").append(accuracy(accuracyM))
        append(" speed=").append(speed(speedMps))
        append(" positionHold=").append(positionHold)
        append(" holdFrames=").append(holdFrames)
        append(" coldStartBypassDisabled=").append(coldStartBypassDisabled)
        append(" zeroSpeedFrames=").append(zeroSpeedFrames)
        append(" fixAgeMs=").append(fixAgeMs)
        append(" fingerprintFrames=").append(fingerprintFrames)
        append(" fingerprintBreak=").append(fingerprintBreak.label)
        append(" fingerprintBreakAgo=").append(fingerprintBreakAgo)
        append(" thawJumpM=").append(optionalMeters(thawJumpM))
        append(" coldStartElapsedMs=").append(coldStartElapsedMs)
    }

    /**
     * 通过并写入（手动 `MANUAL` / 自动静止均值 `AUTO_STATIC`）。
     *
     * 成功也要留一行：只记拒绝的话，"这次到底成功了没有、成功时用的什么解"没有证据，
     * 冷启动用例里"等 1~3 分钟再点→预期通过"这一步就无从核对。
     */
    fun accept(
        source: ArOriginSource,
        lonDeg: Double,
        latDeg: Double,
        accuracyM: Double,
        speedMps: Double?,
        positionHold: Boolean,
        holdFrames: Int,
        speedGateBypassed: Boolean,
        sampleCount: Int,
        coldStartElapsedMs: Long,
        coldStartBypassDisabled: Boolean = false,
        zeroSpeedFrames: Int = 0,
        fixAgeMs: Long = UNKNOWN_AGE,
        fingerprintFrames: Int = 0,
        fingerprintBreak: FingerprintBreak = FingerprintBreak.NONE,
        fingerprintBreakAgo: Int = 0,
        thawJumpM: Double = Double.NaN,
        /** v0.6.0（R9）：这次写入是**重设**（覆盖已有原点）而不是首次设定。 */
        originReset: Boolean = false,
        /** 重设由头（`manual` / `ageHint`）；非重设时为空串。 */
        originResetReason: String = "",
        /** v0.6.0（⑥ 豁免）：本来会被哪条门拒、但被有意免掉；未豁免时为空串。 */
        wouldHaveRejectedBy: String = ""
    ): String = buildString {
        append("event=accept")
        append(" source=").append(source.name)
        appendCoord(lonDeg, latDeg)
        append(" acc=").append(accuracy(accuracyM))
        append(" speed=").append(speed(speedMps))
        append(" positionHold=").append(positionHold)
        append(" holdFrames=").append(holdFrames)
        append(" coldStartBypassDisabled=").append(coldStartBypassDisabled)
        append(" zeroSpeedFrames=").append(zeroSpeedFrames)
        append(" fixAgeMs=").append(fixAgeMs)
        append(" fingerprintFrames=").append(fingerprintFrames)
        append(" fingerprintBreak=").append(fingerprintBreak.label)
        append(" fingerprintBreakAgo=").append(fingerprintBreakAgo)
        append(" thawJumpM=").append(optionalMeters(thawJumpM))
        append(" speedGateBypassed=").append(speedGateBypassed)
        append(" samples=").append(sampleCount)
        // v0.6.0（R9 / ⑥ 豁免）：这两组字段"没有时也要显式写出来"——
        // 缺省值一旦被省略，事后就分不清"不是重设"与"这条日志是旧版本写的"。
        append(" originReset=").append(originReset)
        append(" originResetReason=").append(originResetReason.ifEmpty { "none" })
        append(" wouldHaveRejectedBy=").append(wouldHaveRejectedBy.ifEmpty { "none" })
        append(" coldStartElapsedMs=").append(coldStartElapsedMs)
    }

    /**
     * 连定位都没有就被拒（点在"还没有第一个定位"的冷启动早期）。
     *
     * 这条独立于三条判据：门控压根没参与判定（见 [ArOriginGate] 的入参前提）。
     * 冷启动用例里前 30 秒**大量**是这一种，如果不单独记，就会被误读成"精度门拦的"。
     */
    fun noFix(coldStartElapsedMs: Long): String =
        "event=rejectNoFix rejectedBy=NO_FIX coldStartElapsedMs=$coldStartElapsedMs"

    private fun StringBuilder.appendCoord(lonDeg: Double, latDeg: Double) {
        append(" lon=").append(decimal(lonDeg, 7))
        append(" lat=").append(decimal(latDeg, 7))
    }

    private fun accuracy(accuracyM: Double): String =
        if (accuracyM.isFinite()) decimal(accuracyM, 1) else "NaN"

    private fun speed(speedMps: Double?): String = when {
        speedMps == null -> "none"
        !speedMps.isFinite() -> "NaN"
        else -> decimal(speedMps, 2)
    }

    /** 可选米数：`NaN` 写 `none`（"不在校验窗口"与"距离 0 米"必须能区分）。 */
    private fun optionalMeters(value: Double): String =
        if (value.isFinite()) decimal(value, 1) else "none"

    private fun decimal(value: Double, digits: Int): String =
        if (value.isFinite()) String.format(Locale.ROOT, "%.${digits}f", value) else "NaN"
}
