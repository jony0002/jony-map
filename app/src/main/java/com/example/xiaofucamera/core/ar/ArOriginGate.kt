package com.example.xiaofucamera.core.ar

import com.example.xiaofucamera.domain.location.FixSourcePolicy
import kotlin.math.abs

/**
 * 原点写入门控（任务 1.1，2026-12-07 桥上实测后新增）。
 *
 * ## 为什么必须单独一层
 *
 * 文档写的采样门限（精度 5m、速度 0.1m/s、不达标作废）**只存在于自动采集器
 * [ArOriginCapture] 里**，手动入口 `AppViewModel.setArOriginHere` 一个门都没有——
 * 12-07 桥上实测两次误采（acc=30.0 与 acc=18.3）全部从手动路径穿透，
 * 而这两次恰好都是"重启后芯片从系统缓存恢复的粘滞旧解"：坐标与 28 分钟前一模一样，
 * 精度恒 30，肉眼完全分辨不出来。
 *
 * 所以门控从采集器里提出来，做成**任何写原点的路径都必须过**的纯函数，
 * 这样"设计文档里写的门限"与"运行时真正生效的门限"才是同一份代码。
 *
 * ## 三判据（任一不满足即拒绝，不覆盖已有原点）
 *
 * | 判据 | 阈值 | 拦的是什么 |
 * |---|---|---|
 * | 精度 | `0 < accuracy ≤ [MAX_ACCURACY_M]`（15m） | 未收敛解 / 遮挡下的差解；精度未知（0/NaN）同样拒 |
 * | 速度 | `speed < [MAX_SPEED_MPS]`（0.5m/s，0.8.4）；**位置保持时跳过** | 走动中按原点（均值横跨一段路径，误差几十米） |
 * | 粘滞 | 与上一个已接受解**坐标完全相同且精度一帧不变** | 芯片位置保持/缓存恢复的陈旧解 |
 * | 解龄 | `fixAge ≤ [MAX_FIX_AGE_MILLIS]`（30s，v0.4.1） | 芯片停摆期手里的旧坐标（09:15:51 用 57.8 秒前的解设原点） |
 *
 * ## 速度门为什么可以被"位置保持"跳过（v0.3.5）
 *
 * 12-07 下午现场连续 16 次设原点被拒，日志全是「设备在移动（速度=0.44）」，而那段时间
 * **坐标逐位不变**（16:32:23~16:33:43，81 秒 1 个坐标）——芯片位置保持时多普勒跟着冻住，
 * 冻住的还是最后一次真实运动的值。这类帧上的 speed **物理上不可信**，因此不是放宽阈值，
 * 而是让判据失效（见 [PositionHoldTracker] 类注释里的完整实证）。
 *
 * 跳过只影响速度这一条：精度门、粘滞门照常生效——"站着不动"不代表"这个解是准的"。
 *
 * ## 位置保持门槛为什么**维持 3 帧**（2026-12-07 裁定，别再往 5 秒捞）
 *
 * 位置保持的判定门槛在 [PositionHoldTracker.REQUIRED_FRAMES]，语义是"坐标连续不变 ≥3 秒"。
 * 已知有一条**放行**的边界案例，是**有意接受**的，不是遗漏：
 *
 * | 案例 | 实测 | 3 帧门槛 | 若改 5 秒 | 若改 10 秒 |
 * |---|---|---|---|---|
 * | 16:31:35~16:31:42 冻 8 帧但人在走（16:31:43 一步 1.22m） | 跨度约 7 秒 | 放行 | **仍放行**（7s > 5s，挡不住） | 挡得住 |
 * | 16:32:23~16:33:43 站着不动 81 秒 | 1 个坐标 | 放行（正确） | 放行 | 要等 10 秒才放行 |
 *
 * 两行合起来的结论就是**没有"只挡前者、不挡后者"的阈值**：5 秒挡不住那个案例，
 * 10 秒才挡得住，但 10 秒会把"真静止但芯片只憋了 6~9 秒"的常见情形也判成"不是在保持"，
 * 于是站着按不动又回来了（12-07 下午 16 次误拒那种）。
 *
 * **取舍**：放行的代价 = 原点落在用户当时实际所在的位置（精度仍受精度门约束、日志写明
 * `positionHold=true` 与 `holdFrames`），比"站着按不动"轻得多。
 *
 * **升到 10 秒的唯一触发条件**：现场出现**真实误设**（原点落在走了几步之后的位置，
 * 且事后能用日志+CSV 证明那几帧确实在走动）。仅仅是"看到 16:31 这个案例"不算——
 * 这个案例已经被分析过并接受，别再拿它当"该收紧"的理由。
 *
 * ## 为什么精度门是 15 而不是自动采集的 5
 *
 * 自动采集是"平均 10~20 秒"，单帧 5m 的噪声能被 √n 压下去；手动是**单帧直接当原点**，
 * 5m 门在桥上几乎永远按不下去（实测开阔处 acc 3~5m，钢构旁 6~13m）。
 * 15m 是"宁可让用户按下去、也要在日志里写清精度"的口径——精度值本身进
 * [ArOrigin.logText]，事后判读"这 18m 回环偏差里有多少是原点错"要靠它。
 *
 * ## 冷启动窗口为什么要另加两条判据（v0.3.8，12-08 裁定 1）
 *
 * 上面三条判据在**进程启动头一分钟**会组合出一个错的原点：09:37:19.700（进程起来
 * 34.6 秒）`holdFrames=4` → 跳过速度门、`speed=0.00` → 速度门本来也过、
 * 坐标 ≠ 上一原点 → 粘滞门也过，于是**距上一原点 4.43m** 的解被接受。
 * 三条判据各自都对，错在"旁路"这个前提在冷启动期不成立。
 *
 * 所以窗口内（`coldStart.inWindow`）改两条、且**只改这两条**：
 * 旁路禁用 + 速度必须 `0.000` 连续 2 帧；再加一条解龄检查（挡"零速两帧的缓存解"）。
 * 完整论证、窗口边界、解龄门槛的取法见 [ColdStartGate]；窗口外一切判据与 v0.3.7 逐位相同。
 */
object ArOriginGate {

    /** 手动设定的精度门槛（米）。比自动采集的 5m 宽，理由见类注释。 */
    const val MAX_ACCURACY_M: Double = 15.0

    /**
     * 速度门槛（米/秒，0.8.4 起 0.5）：与采集段作废门
     * `AppViewModel.ORIGIN_SAMPLER_ABORT_SPEED_MPS`（0.5）同口径——原点链路统一 0.5。
     *
     * 0.8.3 首趟（12-16，`tem/d91/field3_1216/判读记录.md`）实测：城市多径下站立者
     * GPS doppler 报速常态 0.15~0.31 m/s，0.1 门使放行全靠报速偶尔 <0.1 的运气窗口
     * （全片只成功 1 次）；放宽后报速 0.1~0.5 的站立者仍被离散门/粘滞/作废门/真走动
     * 1.4 m/s 兜底。语义边界：位置保持/步行对齐侧的 `PositionStabilizer.STATIC_SPEED_MPS`
     * 仍是 0.1，**不联动**（原点侧 ≥ 位置保持侧，单测钉该不等式）。
     */
    const val MAX_SPEED_MPS: Double = 0.5

    /**
     * 解龄上限（毫秒，v0.4.1 / P3）：超过它就是"**定位过旧**"，一律不写原点。
     *
     * ## 堵的是哪个实测缺口
     *
     * 12-09 09:15:51 用一帧 **57.8 秒**前的解设了原点（日志
     * `event=accept ... fixAgeMs=57800 holdFrames=58`）。那一刻芯片已经整整一分钟
     * 没有产出新解（GPS 停摆/位置保持），手里的坐标是走到半路时的旧位置——
     * 精度 4.9m、速度 0.01 都"合格"，三条判据全部放行，唯独没人问"这个数是什么时候的"。
     *
     * ## 为什么是 30 秒
     *
     * 正常出解节奏是 1~2 秒；冷启动窗口外的位置保持允许芯片憋住不动（12-07 那 81 秒），
     * 但"憋住的坐标"只对**站着不动的人**有效。30 秒覆盖了"停下来等收敛"的常见耐心上限，
     * 又短到能在人真正开始走动之前拦住它（步行 30 秒 ≈ 40m，原点错 40m 是灾难）。
     *
     * ⚠️ 代价（有意接受）：站着不动、芯片又恰好憋住超过 30 秒时，**也设不上原点**。
     * 出口写在提示里（稍候/移至开阔处/开关一次飞行模式强制 GNSS 重置），
     * 与"用 57.8 秒前的坐标当世界基准"相比，前者是麻烦，后者是错误。
     */
    // 0.8.7（R44 / 用户确认 A）：30s 单一来源在 FixSourcePolicy，这里引用不另写数值。
    const val MAX_FIX_AGE_MILLIS: Long = FixSourcePolicy.MAX_FIX_AGE_MILLIS

    /**
     * 冷启动窗口内"零速"的判定容差（米/秒）：`speed` 四舍五入到 **3 位小数**为 `0.000`。
     *
     * 为什么不写 `speed == 0.0`：CSV 的 `speed_mps` 与现场日志都是 3 位小数，
     * `0.0004` 与 `0.000` 在记录里无法区分。若判据用精确 0，就会出现
     * "日志写着 speed=0.000 却被拒"这种现场无法解释的矛盾。判零按**导出精度**，
     * 判据与记录才是同一件事。
     *
     * 边界取**严格小于**：`0.0005` 用 `%.3f` 格式化出来是 `0.001`，不属于"零"。
     */
    const val ZERO_SPEED_EPS_MPS: Double = 5e-4

    /**
     * 冷启动窗口内要求"零速"连续成立的帧数。
     *
     * 单帧 `0.000` 不足以证明停住：09:37:19 那帧就是 `speed=0.00` 而芯片每秒还在跳 1~3m。
     * 2 帧 = 1 秒定时器的连续 2 次读数（≈2 秒），见 [ColdStartGuard] 类注释。
     */
    const val REQUIRED_ZERO_SPEED_FRAMES: Int = 2

    /**
     * **0.8.5 记录制（R40 + 12-17 修正口径）唯一底线：自报精度 ≤5m。**
     *
     * ## 裁定口径（用户原话，12-17 09:14）
     *
     * "保留自报 acc≤5m 作为单点可设硬上限，窗口中位数≤5m；离散/解龄/速度不再阻断；
     * 跳变剔除保留；屏显与日志同源低精度标识；绝对精度等 RTK。"
     *
     * 即：手机单点 GPS 不承担绝对精度（RTK 兜底，V2），原点门停止参数迭代。
     * 离散/解龄/速度对**能否记录**不再表态；写入值与标识见 [OriginRecordWindow]。
     *
     * ⚠️ 已通报的取舍：解龄 30s 曾是 0.8.2-① 缓存解防线的最后屏障（12-16 缓存解
     * 焊原点事故）。按口径撤出阻断后，防缓存职责由两处承接：①点击路径用
     * `displayFix()`（新解优先，缓存重投递帧进不来）；②记录窗口只收新解 + 跳变剔除；
     * ③提示与日志带解龄值（知情但不断然拦）。
     *
     * 0.8.7（R44 / G2）：**降级帧**（NETWORK 兜底，`degraded=true`）即使自报 acc≤5m
     * 也一律拒收——网络帧只供显示，不参与原点合格判定；⛔ 不增删 5m 参数本身。
     *
     * 0.8.11（R47，用户拍板 A）：补齐 R40「缓存解不入样」红线在记录制下的缺口——
     * **定位源关闭 / 无新解（解龄 >30s）属陈旧解，按缓存解红线拒写**（不是新增门，
     * 也不回退记录制其他部分）：短间隔波动（解龄 ≤30s 内的速度/离散/指纹）仍不阻断；
     * 精度硬上限仍为 acc≤5m。解龄未知（`AGE_UNKNOWN`）按既有纪律不拒。
     *
     * 0.8.12（拍板甲）：拒因优先级收敛为
     * **定位源关闭 → 降级帧（网络降级/AR 线已冻结）→ 解龄 >30s → 精度 >5m**。
     * 解龄先于精度：解龄 >30s 且精度 >5m 时按陈旧解提示，与状态行「超过30秒未更新」
     * 同源；降级帧独立为 [OriginRejection.LOCATION_DEGRADED]，⛔ 不再落成 ACCURACY。
     *
     * @param degraded 该帧是否降级解（来自 `GeoFix.degraded` / [FixSourcePolicy.isDegraded]）
     * @param fixAgeMillis 该帧解龄（毫秒）；[FixSourcePolicy.AGE_UNKNOWN] = 未知（不参与判定）
     * @param locationSourceEnabled 系统定位总开关是否打开；`false` = 定位源已关闭（直接拒写）
     * @return null = 可记录；[OriginRejection.LOCATION_DISABLED] = 定位源已关闭；
     *   [OriginRejection.LOCATION_DEGRADED] = 降级帧（只供显示）；
     *   [OriginRejection.FIX_TOO_OLD] = 解龄超过 [MAX_FIX_AGE_MILLIS]（30s）的陈旧解；
     *   [OriginRejection.ACCURACY] = 精度未知（0/NaN）/ >5m
     */
    fun recordRejection(
        accuracyM: Double,
        degraded: Boolean = false,
        fixAgeMillis: Long = FixSourcePolicy.AGE_UNKNOWN,
        locationSourceEnabled: Boolean = true
    ): OriginRejection? {
        if (!locationSourceEnabled) return OriginRejection.LOCATION_DISABLED
        if (degraded) return OriginRejection.LOCATION_DEGRADED
        if (fixAgeMillis != FixSourcePolicy.AGE_UNKNOWN && fixAgeMillis > MAX_FIX_AGE_MILLIS) {
            return OriginRejection.FIX_TOO_OLD
        }
        if (!accuracyM.isFinite() || accuracyM <= 0.0 || accuracyM > RECORD_MAX_ACCURACY_M) {
            return OriginRejection.ACCURACY
        }
        return null
    }

    /** 记录制单点可设硬上限（米，12-17 修正口径）：自报 acc ≤5m。与质量门 `MAX_ACCURACY_M`(5) 同值但独立声明，单测钉同值。 */
    const val RECORD_MAX_ACCURACY_M: Double = 5.0

    /**
     * 判定一帧定位能否作为原点写入。
     *
     * @param accuracyM 该帧水平精度（米）；`0`/`NaN`/非有限值按"精度未知"拒收
     * @param speedMps 平台速度（米/秒）；`null`/非有限值 = 设备未提供 → 不参与判定
     *   （单帧手动设定没有"离首样本距离"可退，只能放行并靠日志里的精度值兜底）
     * @param previousAccepted 上一个**已接受**的原点；`null` = 本次是首次设定。
     *   粘滞判据只与它比：与它完全相同说明拿到的还是上次那一个缓存解
     * @param positionHold 该帧是否处于**位置保持**（连续多帧坐标不变，见
     *   [PositionHoldTracker]）。为 `true` 时**跳过速度门**：位置保持期的 speed 是
     *   冻结的历史值，用它判"在走"会把人站着不动判成走动（12-07 现场 16 次误拒）。
     *   **冷启动窗口内这条旁路失效**（见 [ColdStartGate]）
     * @param coldStart 冷启动窗口的判据输入；默认 [ColdStartGate.NONE] = 窗口外，
     *   行为与 v0.3.7 逐位相同
     * @param fixAgeMillis 该帧解的年龄（毫秒，v0.4.1）；[ColdStartGate.UNKNOWN_AGE] = 未知
     *   → 不参与判定（不能凭一个不知道的数字拒绝现场）
     * @param fingerprint 四元组指纹（v0.3.9）；**只在点击路径传真实值**，
     *   显示路径必须传 [FixFingerprintGate.NONE]——理由见该类的"为什么只在设原点动作上启用"
     * @param thaw 解冻首解校验（v0.3.9）；同样只在点击路径传真实值
     * @return `null` = 通过；否则为拒绝原因
     */
    fun evaluate(
        lonDeg: Double,
        latDeg: Double,
        accuracyM: Double,
        speedMps: Double?,
        previousAccepted: ArOrigin?,
        positionHold: Boolean = false,
        coldStart: ColdStartGate = ColdStartGate.NONE,
        fixAgeMillis: Long = ColdStartGate.UNKNOWN_AGE,
        fingerprint: FixFingerprintGate = FixFingerprintGate.NONE,
        thaw: ThawCheck = ThawCheck.NONE
    ): OriginRejection? {
        // 解龄只有一个来源：[ColdStartGate] 已经把 `Location.time` 换算好了（`coldStartGateFor`）。
        // 独立形参只是给"没有冷启动输入"的调用方（单测/新链路）留的口子；
        // 显式传了就用显式值，否则回落 `coldStart.fixAgeMillis`——⛔ 不许两处各算一遍。
        val fixAge = if (fixAgeMillis == ColdStartGate.UNKNOWN_AGE) {
            coldStart.fixAgeMillis
        } else {
            fixAgeMillis
        }
        // ① 精度门：未知也拒（宁可让用户等一秒，也不把"不知道多准"的点当世界基准）
        if (!accuracyM.isFinite() || accuracyM <= 0.0 || accuracyM > MAX_ACCURACY_M) {
            return OriginRejection.ACCURACY
        }
        if (coldStart.inWindow) {
            // ②' 冷启动窗口：旁路禁用，速度门变成"必须证明静止"
            //
            // 明确在走（≥MAX_SPEED_MPS=0.5，0.8.4）先报 MOVING——这条理由与窗口外同义，日志口径可比；
            // 其余（未提供 / 0.000 但不足 2 帧 / 低于 0.5 但未达零速证明）一律按
            // "未确认静止"拒，因为窗口内不再接受"速度不可信"这个借口。
            if (speedMps != null && speedMps.isFinite() && speedMps >= MAX_SPEED_MPS) {
                return OriginRejection.MOVING
            }
            val zeroProven = speedMps != null &&
                speedMps.isFinite() &&
                abs(speedMps) < ZERO_SPEED_EPS_MPS &&
                coldStart.zeroSpeedFrames >= REQUIRED_ZERO_SPEED_FRAMES
            if (!zeroProven) {
                return OriginRejection.COLD_START_UNSTILL
            }
            // ③' 解龄门：只挡"本进程还没见过新鲜解"时手上的旧解（上一进程遗留的缓存解）
            if (coldStart.staleFix) {
                return OriginRejection.STALE_FIX
            }
            // ④' 解龄硬上限（v0.4.1 / P3）：窗口内同样生效，但排在 STALE_FIX 之后，
            // 保证"缓存解"仍归因到 STALE_FIX（v0.3.8 验收口径不变），
            // 只有"见过新鲜解、但芯片又停摆了很久"的情形才落到 FIX_TOO_OLD。
            if (isTooOld(fixAge)) {
                return OriginRejection.FIX_TOO_OLD
            }
        } else {
            // ④ 解龄硬上限（v0.4.1 / P3）：窗口外先问一句"这个数是什么时候的"。
            //
            // 放在速度门**之前**：解停摆 60 秒时 speed 也是 60 秒前的值，
            // 报"设备在移动"是把一个不存在的运动归给了旧数据；报"定位过旧"才是真因。
            if (isTooOld(fixAge)) {
                return OriginRejection.FIX_TOO_OLD
            }
            // ② 速度门：位置保持时整条失效（speed 不可信）；其余情况只有明确"在动"才拒
            if (!positionHold &&
                speedMps != null &&
                speedMps.isFinite() &&
                speedMps >= MAX_SPEED_MPS
            ) {
                return OriginRejection.MOVING
            }
        }
        // ---- 以下两条只对**窗口外**生效（v0.3.9）----
        // 窗口内已有"零速两帧 + 解龄"两道，再加会改掉 v0.3.8 的验收口径
        // （日志 `rejectedBy=` 的归因会变），而窗口只有 60 秒，不值得动它。
        if (!coldStart.inWindow) {
            // ⑤ 解冻首解：冻结刚结束的第一帧是整条链最不可信的一帧（15:19:13 跳 26.59m）
            if (thaw.active) {
                thaw.rejectionFor(lonDeg, latDeg, accuracyM)?.let { return it }
            }
            // ⑥ 四元组指纹：连续 3 帧 (lon,lat,acc,speed) 逐位全同 = 这份解被反复端上来
            if (fingerprint.shouldReject) {
                return OriginRejection.FINGERPRINT_HOLD
            }
        }
        // ④ 粘滞门：坐标与精度都与上一个已接受解完全相同 = 缓存陈旧解
        if (previousAccepted != null &&
            previousAccepted.lonDeg == lonDeg &&
            previousAccepted.latDeg == latDeg &&
            previousAccepted.accuracyM == accuracyM
        ) {
            return OriginRejection.STALE_CACHE
        }
        return null
    }
    /**
     * 该帧解是否**过旧**（v0.4.1 / P3）。
     *
     * `UNKNOWN_AGE`（设备没给 `time`）返回 `false`：不能凭一个不知道的数字拒绝现场，
     * 这条与冷启动的 `staleFix` 同一纪律。
     */
    private fun isTooOld(fixAgeMillis: Long): Boolean =
        fixAgeMillis != ColdStartGate.UNKNOWN_AGE && fixAgeMillis > MAX_FIX_AGE_MILLIS

    /**
     * 本次判定是否**跳过了速度门**（位置保持 + 速度本来会被拒）。
     *
     * 只用于日志：让"这次原点是在速度不可信的情况下写的"留在记录里，
     * 事后判读"这 2m 偏差是不是走动中按的"有据可查。
     * 返回 `false` 的两种情形都无需记录——没被跳过，或速度本来就达标。
     *
     * v0.3.8：冷启动窗口内旁路被禁用，因此**永远**返回 `false`
     * （那时不存在"跳过"，只存在"拒绝"）。
     */
    fun speedGateBypassed(
        speedMps: Double?,
        positionHold: Boolean,
        coldStart: ColdStartGate = ColdStartGate.NONE
    ): Boolean = !coldStart.inWindow &&
        positionHold && speedMps != null && speedMps.isFinite() && speedMps >= MAX_SPEED_MPS
}

/** 原点写入被拒的原因（界面/日志用）。 */
enum class OriginRejection(val label: String) {
    /** 精度超限或未知。 */
    ACCURACY("定位精度不达标"),

    /** 速度超过静止门槛（在走动）。 */
    MOVING("设备在移动"),

    /** 与上一个已接受解完全相同 = 缓存陈旧解。 */
    STALE_CACHE("与上次已接受解完全相同（疑似缓存陈旧解）"),

    /**
     * 冷启动窗口内没能证明"停住了"（v0.3.8）。
     *
     * 三种情形共用这一条：速度未提供、`0.000` 不足连续 2 帧、低于 [MOVING] 阈值但未达零速证明。
     * 语义是"窗口内不接受速度不可信这个借口"，与 [MOVING] 的"明确在走"区分开——
     * 日志里 `rejectedBy=` 能一眼看出是"在走"还是"没证明静止"。
     */
    COLD_START_UNSTILL("冷启动窗口内未确认静止（需速度 0.000 连续 2 帧）"),

    /**
     * 该帧解比本进程还老 = 上一进程遗留的缓存解（v0.3.8）。
     *
     * 与 [STALE_CACHE] 的区别：那条比的是"与上次已接受解全同"，这条比的是**时间**——
     * 缓存解未必等于上次原点（09:37:19 那种就是既不是原点、也拿不到全同判据）。
     */
    STALE_FIX("定位解早于本次启动（疑似上一进程缓存解）"),

    /**
     * 四元组指纹命中：连续 3 帧 `(lon, lat, acc, speed)` 逐位全同（v0.3.9）。
     *
     * 语义是"**这一份解被反复端上来**"，不是"解是旧的"——旧的判断归 [STALE_FIX]，
     * 而两者都已经判明不可靠（见 [FixFingerprintGate] 类注释）。
     *
     * 提示文案必须**告诉用户怎么办**（走动 1~2 米），否则现场只知道"点不动"。
     */
    FINGERPRINT_HOLD("疑似位置未更新"),

    /**
     * 解冻后首解不可信（v0.3.9）：精度超 15m 或距冻结解超 5m。
     *
     * 拦的是"冻结 22 秒后第一帧直接跳到 26.59m 外"那一类（15:19:13 实测）。
     * 见 [ThawCheck]。
     */
    THAW_JUMP("定位刚跳变（刚解冻的解不可信）"),

    /**
     * 该帧解已超过 [ArOriginGate.MAX_FIX_AGE_MILLIS]（30 秒）没更新（v0.4.1 / P3）。
     *
     * 拦的是 12-09 09:15:51 那一类：芯片停摆一分钟，手里的坐标是**走到半路时**的旧位置，
     * 精度/速度都"合格"，唯独没人问它是哪一秒的。见 [ArOriginGate.MAX_FIX_AGE_MILLIS]。
     *
     * 与 [STALE_FIX] 的区别：那条是"比本进程还老"（上一进程遗留），
     * 这条是"本进程的解，但已经 30 秒没有新的"——芯片收不到星，不是系统的旧缓存。
     */
    FIX_TOO_OLD("定位过旧（超过 30 秒未更新）"),

    /**
     * 系统定位总开关已关闭（0.8.11 / R47）。
     *
     * 与 [FIX_TOO_OLD] 同属陈旧解红线：关闭期间最后那份 GPS 解不再更新，不能再设原点；
     * 打开定位并等到新的 GPS 解后可重试。点击路径与状态行共用本条。
     *
     * 拒因优先级最高（先于降级帧/解龄/精度）。
     */
    LOCATION_DISABLED("定位已关闭"),

    /**
     * 降级帧：当前定位是 NETWORK 兜底，只供显示（0.8.12，拍板甲）。
     *
     * 0.8.7（R44 / G2）要求降级帧即使自报 acc≤5m 也拒收；0.8.12 前它在
     * `recordRejection` 里复用 [ACCURACY]，导致点击提示/门控日志把"网络降级"
     * 说成"精度不达标"。现独立成条：提示「网络降级/AR已冻结」，优先级在
     * 定位源关闭之后、解龄/精度之前，⛔ 不再落成 [ACCURACY]。
     */
    LOCATION_DEGRADED("定位网络降级（只供显示，AR 线已冻结）")
}
