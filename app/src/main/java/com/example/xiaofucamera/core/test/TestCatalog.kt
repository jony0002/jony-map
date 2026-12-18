package com.example.xiaofucamera.core.test

/**
 * 外业自检（TestMode）的**目录与判据常量**（v0.5.0）。
 *
 * ## 为什么要把验收标准搬进 app
 *
 * 12-09 两趟外业暴露的根因不是"某个判据不灵"，而是**人记不住 14 项测试各自的时序与阈值**：
 *
 * | 事故 | 直接原因 |
 * |---|---|
 * | D 回环闭合差 57.2m 不可判 | 起点没做记号，事后无法区分"走偏了"与"GPS 漂了" |
 * | E-1 走了 83m | 协议写"2~3 米小弧线"，现场走成了 45 米 |
 * | ⑥ 没测到 | 点原点发生在解冻后 16 秒，窗口是 3 秒——人不可能掐准 |
 * | ⑧ 站定"看着不动" | 没有任何秒表与路径长度，只能靠目测 |
 *
 * 共同点：**判据只写在纸面协议里，app 不知道自己在被测什么**。于是每趟回来都要重新
 * 对齐口径、重新切段、重新猜时间戳。TestMode 把这些"人记"的部分收进代码：
 * 分段由 app 自己打标、证据由 app 自己累加、结果当场出。
 *
 * ## 判据为什么是常量而不是配置
 *
 * 改版只改本文件的 `TestCriteria`，判定逻辑一行不动。现场发现"5m 太宽"就改一个数字，
 * 不用去翻 `TestSession` 的分支——那条约定写在 §D 里，这里落成代码。
 *
 * ## 阈值口径
 *
 * 所有距离单位是**米**、时间单位是**秒**（除非字段名带 `Millis`）。
 * 阈值来源逐条注明，⛔ 不许"凭手感调"——调阈值必须先在 `docs/decisions.md` 立一条。
 */
object TestCriteria {

    // ---- ⑧ 站定（WORLD_FRAME / STAND_STILL）----
    /** 段内 `final` 坐标唯一值上限：钉住时应当只有 1 个，允许 1 次抖动。 */
    const val STAND_STILL_MAX_UNIQUE_FINAL: Int = 2
    /** 段内累计路径上限（米）：站着不动 30 秒，累计漂移不该超过半米。 */
    const val STAND_STILL_MAX_PATH_M: Double = 0.5
    /** 少于这么多帧判"证据不足"（1Hz 采样，5 帧 = 5 秒，短于此不足以判静止）。 */
    const val MIN_FRAMES: Int = 5

    // ---- ⑨ 走动（WORLD_FRAME / WALK）----
    /**
     * 单步中位数下限（米）。
     *
     * 期望值 = `speed × 定位间隔`。12-09 实测定位间隔 **≈2 秒**（不是 1 秒），
     * 步行 1.4m/s → 期望 **2.8m**。原来按"1.4m/1s"判跟手，把正常值当成了跳变。
     */
    const val WALK_STEP_MEDIAN_MIN_M: Double = 1.5
    /** 单步中位数上限（米）：超过它说明"跟手"变成了"跳着走"。 */
    const val WALK_STEP_MEDIAN_MAX_M: Double = 4.0
    /** 单步上限（米）：一步跨过 10m 一定是坏解，不是走得快。 */
    const val WALK_MAX_STEP_M: Double = 10.0
    /** 少于这么多步判"证据不足"。 */
    const val WALK_MIN_STEPS: Int = 3
    /** 认为"这一步发生了位移"的最小距离（米）；低于它的抖动不计入步长统计。 */
    const val WALK_MIN_STEP_RECORDED_M: Double = 0.05

    // ---- D 回环（ROUND_LOOP / LOOP）----
    /** 首尾各取这么长一段做"站定中位数"（秒）。 */
    const val LOOP_ANCHOR_WINDOW_SEC: Double = 10.0
    /**
     * 首尾站定中位数的差上限（米）。超过它 = 没回到记号上，闭合失败。
     *
     * 口径（12-10 裁定，v0.5.3）：**1.5m**，原 1.0 已作废。
     *
     * 依据 = 12-10 六次真机回环（110~113s / 143~152m / 精度中位 3.6~4.6m / 解数 49~54），
     * 闭合差 12.99 / 1.73 / **1.15** / 4.71 / 6.30 / 2.82m，数据侧干净
     * （`final = raw` 差 ≤0.011m、全程无冻结解冻、speed 最大 1.73）。
     * 最准的那次 1.154m，其**起点站定期 9 帧内就有 3 个不同解、彼此散 1.18m**，
     * 即闭合差 ≈ 起点自身的 GPS 重复性 → **≤1.0 比硬件重复性还紧 0.18m，结构性不可达**。
     * 1.5 = 重复性 1.18 + 0.3 余量。
     *
     * ⛔ 校准后"没踩回同一点"仍会不过（12-10 段 1 停偏 13m），那是操作项不是判据项。
     * ⚠️ 定位间隔将来若改 1s，须回评。
     */
    const val LOOP_MEDIAN_DIFF_MAX_M: Double = 1.5
    /** 段时长下限（秒）：短于它连"走一圈"都算不上。 */
    const val LOOP_MIN_DURATION_SEC: Double = 20.0
    /** 回环途中允许的最大单步跳变（米）：超过它说明途中吃到坏解，闭合差不可信。 */
    const val LOOP_MAX_STEP_M: Double = 15.0
    /**
     * 段内累计路径下限（米）。**没有位移就没有闭合差可言**。
     *
     * 口径（12-10 裁定 R5，v0.5.4）：**20m**。
     *
     * 依据 = 12-10 16:34:39 那次**异常 PASS**：23 帧 / 22.8s，但 `final` 唯一坐标只有 **3 个**
     * （前 19 秒坐标逐位不变 = 芯片位置保持），`pathM=3.72m`，闭合差 **0.000m** → 判过。
     * 数学上没错（没动当然闭合），但测试目的是"走一圈回到记号"，**不走路也能过 = 判据可被欺骗**。
     * 三个假设逐一排除：① 日志 `at=` 与行时间戳差 1ms（非 UI 滞后）；
     * ② `final−raw=0.010m`（判定用的就是真实输出，非数据源错）；③ **缺最小位移前置 = 成立**。
     *
     * ⛔ 不足时判**证据不足**而不是不过 —— "没走成圈"与"走了但没闭合"是两件事。
     * ⛔ 不许用 `frames` 代替它：停摆时帧照来、坐标不动的段，帧数很好看。
     */
    const val LOOP_MIN_PATH_M: Double = 20.0

    // ---- E-1 弧线（ROUND_LOOP / ARC）----
    /**
     * 弧线路径上限（米）。
     *
     * 口径（12-10 裁定 R4，v0.5.4）：**15m**，原 5m 已作废。
     * 依据：`解 x/10` 的 **10 个解实测要 11.2~11.3m**（解间隔中位 2.04s，走 36~37s），
     * 而原判据同时要求"路径 ≤5m 且解数 ≥10"——**结构性不可达**（多跑一趟全是 FAIL 的原因）。
     * 15m = 实测 11.3m + 3.7m 余量；仍能把"走成大回环"（12-09 那次 83m）挡在外面。
     */
    const val ARC_MAX_PATH_M: Double = 15.0
    /**
     * 弧线时长下限（秒）。取 10 个解要 36~37s（≈2s/解），**40s** 留一次掉解余量。
     * 短于它 = 没照脚本走完，判**证据不足**（不是不过）。
     */
    const val ARC_MIN_DURATION_SEC: Double = 40.0
    /**
     * 解数下限：至少这么多个**新解**才算"走过一段弧"。
     *
     * 口径（12-09 裁定，v0.5.1）：**10 个**，原有 15 已作废。
     * 依据：实测定位间隔 ≈2s/解（`2000ms / 0.5m` 注册参数 + 芯片实际出解节奏），
     * 指令"走够 40 秒"（v0.5.4）的物理上限约 20 个解，10 是"掉一半也能成"的底线。
     *
     * ⚠️ 这个数**可以靠停摆凑**：`fixCount` 按 `Location.time` 去重，不看坐标，
     * 芯片冻住时 time 照变 → 原地不动也能进 10 个。所以必须配 [ARC_MIN_UNIQUE_FINAL]。
     */
    const val ARC_MIN_FIXES: Int = 10
    /**
     * `final` 唯一坐标数下限。**防"停摆凑数"**（12-10 裁定 R4）。
     *
     * 12-10 实测：23 个解只对应 **3 个坐标**（前 19 秒逐位不变）。解数够了但轨迹零信息量。
     * 40s / ≤15m 的脚本下正常应产生 15~20 个不同坐标，8 是"走得慢但确实在挪"的下限。
     * 不足判**证据不足**（重跑），不判不过。
     */
    const val ARC_MIN_UNIQUE_FINAL: Int = 8
    /** 冻结帧上限：弧线段内任何一帧被冻结，方位序列就断了，判不过。 */
    const val ARC_MAX_FROZEN_FRAMES: Int = 0

    // ---- ⑥ 解冻窗口（ORIGIN_GATE / THAW_WINDOW）----
    /**
     * 点原点距"解冻解除"的秒数上限。
     *
     * 口径（12-10 裁定 R1，v0.5.7）：**5 秒**，原 3 秒已作废（过渡值）。
     *
     * 依据 = 12-10 五个真样本的三段耗时：A 开始→跳变中位 33s ｜ B 跳变→解除 **4.0s**
     * ｜ C 解除→按原点 **5.5s**（剔假 PASS 后 5.8）。判定用的是 `dt = 按下 − 解除`，
     * B 在窗口外；所以"来不及"全在 C，而 C 慢是**系统性**的（当时没有任何解冻信号）。
     *
     * 窗口放宽到 5s 后按同一批样本：3s → 0/5、5s → 1/5、6s → 3/5、8s → 4/5。
     * ⛔ 所以**只改 5s 过不了**，必须同时补信号（振动 + 大字 + 短提示音 + 事件驱动倒计时）。
     * 这一条的验收含义是"看到提示后 5 秒内点一下"，不是"盲猜 5 秒内"。
     */
    const val THAW_TAP_WITHIN_SEC: Double = 5.0
    /** 解冻首解距冻结解的距离上限（米），与 [com.example.xiaofucamera.core.ar.ThawCheck.MAX_JUMP_M] 同源。 */
    const val THAW_JUMP_MAX_M: Double = 5.0

    // ---- 前置检查（§E⑩：从源头杜绝脏数据）----
    /** 允许开始测试段的精度上限（米）：状态行必须是「定位:正常(≤5m)」。 */
    const val PRECONDITION_MAX_ACC_M: Double = 5.0

    // ---- ④ / P4 / 指纹（ORIGIN_GATE / FINGERPRINT）----
    /** ④ 期望的点击次数：第一次被拒、第二次成功。 */
    const val FINGERPRINT_EXPECTED_TAPS: Int = 2

    // ---- P3 解龄（ORIGIN_GATE / FIX_AGE）----
    /** 解龄超过它才算"真的停摆了"（毫秒）；与 `ArOriginReadiness` 的 `fixAge>30s` 同源。 */
    const val FIX_AGE_MIN_MS: Long = 30_000L
}

/**
 * 四个测试板块（对应现场"程序式调试"的分组）。
 *
 * 一趟只激活一个板块：板块内的项共享同一套前置条件（定位正常、图斑已选、AR 已开），
 * 换来的是"这一趟的数据要么全可用、要么全弃"，不会出现半场有效。
 */
enum class TestSection(val title: String, val summary: String) {
    ORIGIN_GATE("① 原点与门控", "④指纹首拒 / P3解龄 / ⑥解冻窗口"),
    WORLD_FRAME("② 世界系", "⑧站定 / ⑨走动 / ⑩重设 / ⑪整行"),
    ROUND_LOOP("③ 回环与环顾", "D回环 / E-1弧线 / E-2环顾"),
    PROCESS("④ 流程与证据", "②覆盖弹窗 / ⑦出锥 / P1取证")
}

/** 单项测试的验收状态。 */
enum class TestStatus(val label: String) {
    /** 还没跑过（本机从未记录，或换了新版本）。 */
    NOT_RUN("未测"),

    /** 正在跑（引导层已开始，段没结束）。 */
    RUNNING("进行中"),

    /** 判据全部满足 —— 手机上当场可划掉。 */
    PASS("过"),

    /** 判据不满足 —— 需要回传 CSV 由人复核是"真缺陷"还是"操作没到位"。 */
    FAIL("不过"),

    /** 数据量不够判（帧太少 / 需要的动作没发生）—— 不是"不过"，是"白跑了一趟"。 */
    INSUFFICIENT("证据不足")
}

/**
 * 单项测试（14 项）。
 *
 * `@property code` 是写进日志/CSV 的稳定标识（`testId=FINGERPRINT`），
 * ⛔ 不随界面文案改名——它是取证契约，改了历史日志就对不上。
 * `@property title` 是给现场看的人话，可以随时改。
 */
enum class TestId(
    val section: TestSection,
    val code: String,
    val title: String,
    /** 一句话目标（面板卡片副标题）。 */
    val goal: String
) {
    // ---- 板块一：原点与门控 ----
    FINGERPRINT(
        TestSection.ORIGIN_GATE, "FINGERPRINT", "④ 指纹首拒",
        "站定别动，连点两次「原点」：第一次该被拒，第二个应当成功"
    ),
    FIX_AGE(
        TestSection.ORIGIN_GATE, "FIX_AGE", "P3 解龄硬门",
        "等到状态行出现「定位过旧」再点「原点」，该被 FIX_TOO_OLD 拒"
    ),
    THAW_WINDOW(
        TestSection.ORIGIN_GATE, "THAW_WINDOW", "⑥ 解冻窗口",
        // ⛔ 不许写阈值字面量：12-10 改窗口时这里还留着"3 秒"，界面与判据当场打架（v0.5.8 修）。
        "重新出解后 ${TestCriteria.THAW_TAP_WITHIN_SEC.toInt()} 秒内点「原点」，看解冻首解有没有被拦"
    ),

    // ---- 板块二：世界系 ----
    STAND_STILL(
        TestSection.WORLD_FRAME, "STAND_STILL", "⑧ 站定纹丝不动",
        "站定 30 秒，final 坐标唯一值 ≤2、累计路径 <0.5m"
    ),
    WALK(
        TestSection.WORLD_FRAME, "WALK", "⑨ 走动跟手",
        "朝图斑走 10m 以上，单步中位应在 1.5~4m（2 秒 × 步行速度）"
    ),
    RESET_ORIGIN(
        TestSection.WORLD_FRAME, "RESET_ORIGIN", "⑩ 重设整体重排",
        "确认弹窗后重设原点，图斑应整体平移，final 当帧等于 raw"
    ),
    LOG_ROW(
        TestSection.WORLD_FRAME, "LOG_ROW", "⑪ 世界系整行",
        "任一段落内 CSV 末两列有值、无空洞（初筛，复核看 CSV）"
    ),

    // ---- 板块三：回环与环顾 ----
    LOOP(
        TestSection.ROUND_LOOP, "LOOP", "D 回环",
        "站定 10 秒 → 走一圈（20~40 秒 / 30~50m）→ 踩回同一记号 1m 内站定 10 秒"
    ),
    ARC(
        TestSection.ROUND_LOOP, "ARC", "E-1 小弧线",
        "沿弧线慢慢挪 40 秒、只走 10~15 米：解数 ≥10、唯一坐标 ≥8"
    ),
    LOOK_AROUND(
        TestSection.ROUND_LOOP, "LOOK_AROUND", "E-2 原地环顾",
        "原地转一整圈站定：方位唯一值 ≥30、final 钉住"
    ),

    // ---- 板块四：流程与证据 ----
    OVERWRITE_DIALOG(
        TestSection.PROCESS, "OVERWRITE_DIALOG", "② 覆盖弹窗",
        "点「原点」→ 弹窗「取消」一次，再点 →「重设」一次"
    ),
        CONE_EXIT(
            TestSection.PROCESS, "CONE_EXIT", "⑦ 出锥",
            "面向图斑有环 → 转开直到环消失 → 再转回来：两次切换、方位差 ≥30°"
        ),
    P1_CAPTURE(
        TestSection.PROCESS, "P1_CAPTURE", "P1 解冻取证",
        "等芯片停摆后重新出解，看守卫有没有拦住那一帧"
    );

    val inOriginSection: Boolean get() = section == TestSection.ORIGIN_GATE
}

/**
 * 步进引导的**唯一文案来源**。
 *
 * ## 每一句都要能被"照做"
 *
 * 上一版的协议是"沿弧线慢慢走 2~3 米"，现场走成 45 米——因为**没人告诉他走够就停**。
 * 所以每条指令都带数量与停止条件，并且引导页会实时显示已走路径，走超当场提醒。
 *
 * `@property countdownFrom` 非空 = 该步需要大字倒计时（3、2、1 后进入下一步）。
 * 倒计时只用在"时间敏感"的动作上（⑥ 的 5 秒窗口、⑧ 的 30 秒站定），
 * 其它步骤用"已走路径 / 已转角度"这类**量**来引导，人对着量做比对着秒表做准。
 */
data class TestStep(
    val instruction: String,
    /** 该步的大字倒计时秒数；`null` = 不倒数。 */
    val countdownFrom: Int? = null,
    /** 该步需要现场截图（引导层会弹提示并把 testId+时间戳写进日志）。 */
    val askScreenshot: Boolean = false
)

/** 每项测试的步进脚本 + 判据文本（面板与引导页共用）。 */
object TestCatalog {

    /**
     * ⑥ 里"点原点"那一步的下标（v0.5.7 / R1）。
     *
     * 解冻解除时引导条要**自动跳到这一步**并开始倒计时——人不用再翻是哪一步。
     * ⛔ 改 [steps] 里 THAW_WINDOW 的顺序必须同步改这里，单测钉着它。
     */
    const val THAW_TAP_STEP_INDEX: Int = 2

    /** 步进脚本（照做即可）。 */
    fun steps(id: TestId): List<TestStep> = when (id) {
        TestId.FINGERPRINT -> listOf(
            TestStep("在原地站定，别走动。等到状态行「定位:」不再是「在移动」。"),
            // R7（v0.5.4）起「原点」角标会灰：灰着就是在等好解，不是坏了。
            TestStep("等角标变绿（灰着 = 还在等好解，别硬点）。然后点一次：没原点时是「原点」，已有原点时是「重设原点」→ 弹「重设世界原点？」→ 点「重设」；预期：被拒（提示会说是哪一条门）。"),
            TestStep("走动 1~2 米，再点一次「重设原点」→ 弹窗点「重设」。预期：成功（提示「原点已重设（精度 x.xm）」）。")
        )
        TestId.FIX_AGE -> listOf(
            TestStep("先走到开阔处，让定位正常（「定位:正常(≤5m)」）。"),
            TestStep("站在原地等，直到状态行出现「定位:超过30秒未更新」。", countdownFrom = 60),
            TestStep("这时点「重设原点」→ 弹窗点「重设」。预期：被拒，提示「定位过旧」。"),
            TestStep("注意：精度还得 ≤15m，否则会先被精度门拦住（那是 ACCURACY 不是 FIX_TOO_OLD）。")
        )
        TestId.THAW_WINDOW -> listOf(
            TestStep("把手机放到遮挡处，让定位停摆 1 分钟以上（状态行会写「超过30秒未更新」）。"),
            // R1（v0.5.7）：解冻那一刻会同时出现三样信号——大字、振动、短提示音。
            // 旧指令写"听到「解冻」提示音"，而全仓**根本没有提示音实现**，
            // 这句话等于在指导一个不存在的功能（12-10 查实）。
            TestStep("拿回开阔处，盯着屏幕等解冻（会同时出现大字、振动、一声短提示）。", countdownFrom = 30),
            TestStep("看到大字「解冻！现在点原点」后，${TestCriteria.THAW_TAP_WITHIN_SEC.toInt()} 秒内点「原点」这一格（已设过原点时它写「重设原点」）；弹窗点「重设」（弹窗耗时不计入窗口）。", countdownFrom = TestCriteria.THAW_TAP_WITHIN_SEC.toInt()),
            // v0.6.0（裁定 ③：批为准兜底，**不作为机制**）：窗口内首个 tap 若只被指纹门拦，
            // 脚手架已豁免一次（裁定 ②）；仍被拒就用这条人工兜底——一次性门第二次放行。
            // ⛔ 它是"人再点一次"，不是"系统替你重试"：重试耗时会计进 C 段，所以不做成机制。
            TestStep("若仍提示被拒（例如「位置没移动」）：在窗口内再点一次，第二次会放行。"),
            // R2：沿用在界面上表现为"位置没移动"，必须说清它是**生效**不是失败。
            TestStep("若提示「位置没移动 · 已沿用上次」：说明旧原点没换掉（不是坏了）。这一趟不算过，重跑一次。")
        )
        TestId.STAND_STILL -> listOf(
            TestStep("选好图斑、确认画面里有环，然后站定别动。", countdownFrom = 3),
            TestStep("保持不动 30 秒（不要碰屏幕、不要转身）。", countdownFrom = 30)
        )
        TestId.WALK -> listOf(
            TestStep("对准图斑方向，站定 2 秒。", countdownFrom = 2),
            TestStep("朝图斑走 10 米以上（约 12 步），匀速，别跑。", countdownFrom = 15)
        )
        TestId.RESET_ORIGIN -> listOf(
            TestStep("先看一眼画面里环的位置（心里记一下）。"),
            TestStep("点「重设原点」→ 弹窗选「重设」（与首次同门：门灰着就先等它绿）。"),
            TestStep("确认环整体平移、没有一步跳出画面。", askScreenshot = true)
        )
        TestId.LOG_ROW -> listOf(
            TestStep("随便走 10 秒，让 CSV 有足够采样行。", countdownFrom = 10)
        )
        TestId.LOOP -> listOf(
            // R7（v0.5.4）：起点这次设得好不好，直接决定这一圈能不能闭合——
            // 12-10 三段 FAIL 的原点都设在"人还在走"的窗口里（离散 3~20m）。
            TestStep("先站定，等「原点」角标变绿再点它（灰着 = 还在等好解）。在脚下放一个实物记号（石头/瓶子），踩住它。", countdownFrom = 3),
            // ⛔ 这一步不能省：判据的起点窗口 = "点开始后 10 秒"。少了它，起点中位数就
            // 落在起步走动里（12-10 六段全中，段 1 点开始后 10 秒内已走出去 19.78m）。
            TestStep("原地站定 10 秒，别动（起点位置就取这 10 秒）。", countdownFrom = 10),
            TestStep("沿小圈走一圈，20~40 秒、一圈约 30~50 米，别绕大圈。", countdownFrom = 40),
            TestStep("踩回记号 1 米内，站定 10 秒。", countdownFrom = 10)
        )
        TestId.ARC -> listOf(
            TestStep("原地站定，确认「定位:正常(≤5m)」。", countdownFrom = 3),
            // 三数是 12-10 实测定的（R4）：10 个解实测要 36~37s / 11.2~11.3m，
            // 原"20 秒 + ≤5m"结构性不可达。这里把三个数一次说清，别让人自己换算。
            TestStep("沿 2~3 米的小弧线慢慢挪（正常步速的一半）。", countdownFrom = 5),
            TestStep("继续慢慢挪，走够 40 秒；全程只走 10~15 米（走超了会提示）。", countdownFrom = 40),
            TestStep("看引导条：解 x/10、坐标 x/8，两个都够了就可以结束。", countdownFrom = 10)
        )
        TestId.LOOK_AROUND -> listOf(
            TestStep("原地站定，双手持机。", countdownFrom = 3),
            TestStep("缓慢转一整圈（约 30 秒），不要走动。", countdownFrom = 30),
            TestStep("转完站定 10 秒，看画面有没有漂。", countdownFrom = 10)
        )
        TestId.OVERWRITE_DIALOG -> listOf(
            TestStep("先等角标变绿（灰着 = 还在等好解），再点「重设原点」→ 弹窗出现时选「取消」。", askScreenshot = true),
            TestStep("再点「重设原点」→ 这次选「重设」。", askScreenshot = true)
        )
        TestId.CONE_EXIT -> listOf(
            // R6（v0.5.5）：原来是"背对 → 转向"只产生**一次**切换，判据却要 ≥2 次，
            // 于是每段都判"证据不足"。现在改成"转出去、再转回来"——两次切换，
            // 才是"出入视野锥双向都验过"。
            TestStep("先面向图斑，确认画面里有环（这是基线，不算切换）。", countdownFrom = 3),
            TestStep("慢慢转开，直到环完全消失（出锥）——记住此刻朝向。", countdownFrom = 15),
            TestStep("再转回来，直到环重新出现。", countdownFrom = 15),
            TestStep("停住，截一张图（要有环）。", askScreenshot = true)
        )
        TestId.P1_CAPTURE -> listOf(
            TestStep("让定位停摆 1 分钟以上（进遮挡处或等状态行写「超过30秒未更新」）。"),
            TestStep("拿回开阔处，等第一次跳变。", countdownFrom = 30),
            TestStep("观察画面：环应当钉住不动，直到合格解出现。", askScreenshot = true)
        )
    }

    /** 判据文本（卡片与引导页展示，与 [TestCriteria] 一一对应）。 */
    fun criteriaText(id: TestId): String = when (id) {
        TestId.FINGERPRINT ->
            "第一次点被拒（任意门）+ 第二次点成功，共 2 次"
        TestId.FIX_AGE ->
            "出现 rejectedBy=FIX_TOO_OLD，且段内解龄曾 >30 秒；⛔ 精度还须 ≤15m，否则先被 ACCURACY 拦住"
        TestId.THAW_WINDOW ->
            "解冻解除→按下「原点」≤${TestCriteria.THAW_TAP_WITHIN_SEC.toInt()} 秒（弹窗耗时另记 dialogLagMs）；" +
                "该帧 thawJumpM 有值且 ≤${TestCriteria.THAW_JUMP_MAX_M.toInt()}、且这次点击被接受" +
                "（thawJumpM 无值 = 没进校验窗口 → 证据不足）。" +
                "本段首个 tap 若只被指纹门拦，豁免一次（evidence 记 wouldHaveRejectedBy）；" +
                "MOVING 照拒、每段仅一次"
        TestId.STAND_STILL ->
            "final 唯一值 ≤${TestCriteria.STAND_STILL_MAX_UNIQUE_FINAL}、路径 <${TestCriteria.STAND_STILL_MAX_PATH_M}m"
        TestId.WALK ->
            "单步中位 ${TestCriteria.WALK_STEP_MEDIAN_MIN_M}~${TestCriteria.WALK_STEP_MEDIAN_MAX_M}m、无 >${TestCriteria.WALK_MAX_STEP_M}m 单步"
        TestId.RESET_ORIGIN ->
            "原点变更 1 次，变更后首帧 final 距 raw <1m；重设与首次同门（R7 四条全满足才可点）"
        TestId.LOG_ROW ->
            "段内 ≥${TestCriteria.MIN_FRAMES} 帧且状态两列无空值（初筛）"
        TestId.LOOP ->
            "首尾站定中位差 ≤${TestCriteria.LOOP_MEDIAN_DIFF_MAX_M}m、途中无 >${TestCriteria.LOOP_MAX_STEP_M}m 单步、" +
                "累计路径 ≥${TestCriteria.LOOP_MIN_PATH_M.toInt()}m（不足 = 没走成圈，判无效）"
        TestId.ARC ->
            "时长 ≥${TestCriteria.ARC_MIN_DURATION_SEC.toInt()}s、路径 ≤${TestCriteria.ARC_MAX_PATH_M.toInt()}m、" +
                "解数 ≥${TestCriteria.ARC_MIN_FIXES}、唯一坐标 ≥${TestCriteria.ARC_MIN_UNIQUE_FINAL}、" +
                "冻结帧 =${TestCriteria.ARC_MAX_FROZEN_FRAMES}"
        TestId.LOOK_AROUND ->
            "方位唯一值 ≥30、final 唯一值 ≤3"
        TestId.OVERWRITE_DIALOG ->
            "弹窗出现 ≥1 次、取消 1 次、重设 1 次"
        TestId.CONE_EXIT ->
            "可见性切换 ≥2 次（转出去 1 次 + 转回来 1 次）、出锥与出现都出现过、" +
                "两次切换的方位差 ≥30°；底部贴边指示应在快门栏上方可见"
        TestId.P1_CAPTURE ->
            "守卫进入 ≥1 次，且每次进入后画面未跟着跳（final 位移 <5m）"
    }

    /** 该项是否需要「图斑已选中且 AR 在画」——全部需要，但 P3/② 可在无环时也做。 */
    fun requiresRing(id: TestId): Boolean = when (id) {
        // 这两项验的是门控与弹窗，环在不在不影响证据
        TestId.FIX_AGE, TestId.OVERWRITE_DIALOG -> false
        else -> true
    }
}
