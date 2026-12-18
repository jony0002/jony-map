package com.example.xiaofucamera.core.ar

import java.util.Locale

/**
 * AR 现场同步日志（CSV）的唯一格式定义（D2.5 任务 2 调试要求）。
 *
 * ## 为什么必须是 CSV
 *
 * 现场要回答的问题全是**跨来源对照**：
 * - 同一时刻，磁力计说 289°、陀螺说 273°、GNSS 轨迹说 271°——差多少、差在谁身上；
 * - 掉头前后渲染实际用的朝向变了多少，与"看起来上扬"是否同步；
 * - 标量补偿值是多少时，线才贴住桥边。
 *
 * 这些只能靠"同一时间戳的几列并排"看出来，日志文本里逐行 grep 无法对齐时间。
 *
 * | `speed_mps` | 静止判定输入速度（v0.3.0） |
 * | `origin_status` | 底部状态栏**左段原文**（`原点:` 那一段，v0.4.1） |
 * | `loc_status` | 底部状态栏**右段原文**（`定位:` 那一段，v0.4.1） |
 *
 * ## v0.4.1 追加的两列（P2 配套）：状态栏必须能逐秒回放
 *
 * 12-09 外业最大的判读事故不是数据错，而是**人把界面读错了**：把"沿用上次原点"
 * 与"设备在移动"两行连读成一句，误以为原点丢了、界面在翻牌，整段结论建立在误读上。
 * 事后只有截图，没有任何文本能证明"那一刻界面到底写了什么"。
 *
 * 所以两列记的是**状态栏实际渲染的字符串**（含 `原点:` / `定位:` 前缀），不是内部枚举：
 *
 * - 审计口径一致：CSV 里那行字 = 现场看到的那行字，不需要在脑子里做一次翻译；
 * - 文案回归可查：下一版改了措辞，旧数据仍然读得懂（枚举名会变，句子不会）；
 * - 与 `rejectedBy` 互补：枚举回答"哪条门"，这两列回答"现场看到的是什么"。
 *
 * ⚠️ 取值口径：每秒一行，秒内有变化取**该秒最后显示的值**（与 `ArSyncLogger` 的
 * 1Hz 节流天然一致）；进入 AR 页的那一行（`note=模式=…`）同样带值——它就是界面
 * 当时的样子，如实录。
 *
 * ⛔ 追加只能往后加：前 31 列的顺序是既有脚本（`tem/d26/check_csv.py` 等）的契约。
 *
 * ## 列定义（顺序即契约，追加只能往后加）
 *
 * | 列 | 含义 |
 * |---|---|
 * | `time_iso` | 本地时间 `yyyy-MM-dd HH:mm:ss.SSS` |
 * | `magnetic_azimuth_deg` | 磁力计航向（真北，已加磁偏角） |
 * | `gyro_azimuth_deg` | 无磁陀螺航向（真北，已加对齐偏移）；未对齐时为空 |
 * | `gnss_heading_deg` | 最近一次行走对齐用的 GNSS 轨迹航向；没有则为空 |
 * | `rendered_heading_deg` | **实际喂给投影**的朝向（已减标量补偿） |
 * | `pitch_deg` | 相机俯角（下正，与 `CameraPose.pitchDeg` 同口径） |
 * | `roll_deg` | 横滚 |
 * | `heading_offset_deg` | 当前标量朝向补偿 |
 * | `mode` | `MAGNETIC` / `GYRO` |
 * | `note` | 事件标记（`SESSION_START` / `SESSION_END` / 对齐/归零/切模式等），可空 |
 * | `session` | 会话标签（`A向` / `B向` / 自定义），只在标记行上有值 |
 * | `gyro_raw_azimuth_deg` | 陀螺**原始**航向（相对零点，**不可用于渲染**）；见下节 |
 * | `gnss_course_deg` | 定位实时航向（`Location.getBearing`），不是"对齐时用的那次" |
 * | `height_offset_m` | 高度旋钮偏移（米），**正 = 线在画面里上升**（v0.2.7 翻转，见下） |
 * | `distance_m` | 相机到选中要素的最近水平距离（米） |
 * | `gnss_accuracy_m` | 定位水平精度（米），角度告警的原料 |
 * | `lon_deg` | 相机经度（度，7 位小数 ≈ 1cm）；无定位为空 |
 * | `lat_deg` | 相机纬度（度，7 位小数）；无定位为空 |
 * | `shift_east_m` | 手动水平平移的东向分量（米，v0.2.8）；无平移为 0 |
 * | `shift_north_m` | 手动水平平移的北向分量（米，v0.2.8）；无平移为 0 |
 * | `origin_lon_deg` | 世界原点经度（度，v0.2.9）；未设定原点为空 |
 * | `origin_lat_deg` | 世界原点纬度（度，v0.2.9）；未设定原点为空 |
 * | `corrected_lon_deg` | **校正后 GPS** 经度（= 原始 + 平移，v0.2.9） |
 * | `corrected_lat_deg` | **校正后 GPS** 纬度（v0.2.9） |
 * | `final_lon_deg` | **最终位置**经度（= 实际喂给投影的估计值，v0.2.9） |
 * | `final_lat_deg` | **最终位置**纬度（v0.2.9） |
 * | `gate_state` | 精度门控：`正常`/`降权`/`冻结`/`精度未知`/`未启用` |
 * | `position_source` | 位置来源：`原点估计`/`原始GPS`/`锁线` |
 * | `residual_m` | 创新量（校正后测量与估计值的距离，米） |
 * | `lock_mode` | 锁定模式：`跟随`/`锁线`/`原始` |
 *
 * ## v0.2.9 追加的十列（任务 7 / 7.5）：为什么非加不可
 *
 * 任务 7 要回答的是"**GPS 说在哪**、**我们画在哪**、**差多少**、**为什么差**"四件事。
 * 旧 20 列只有"GPS 说在哪"（`lon_deg`/`lat_deg`）与"偏移量"（`shift_*`），
 * 缺了中间三件——事后无法区分"是门控在冻结"、"是死区没让动"、还是"根本在跟随"。
 *
 * 四组新列各自的作用：
 *
 * | 组 | 列 | 能回答什么 |
 * |---|---|---|
 * | 原点 | `origin_lon/lat` | 这一场世界系的基准在哪（换场必须能看出来） |
 * | 校正后 | `corrected_lon/lat` | 去掉偏差向量之后，GPS 认为你在哪 |
 * | 最终 | `final_lon/lat` | 实际画在哪；与上一组的差 = 估计器做了什么 |
 * | 状态 | `gate_state`/`position_source`/`residual_m`/`lock_mode` | 为什么是现在这个位置 |
 *
 * ⚠️ 与旧列的对照口径：`lon_deg`/`lat_deg` 仍是**原始 GPS**（v0.2.7 起就是），
 * 不要拿它们当"相机位置"用；相机位置自 v0.2.9 起看 `final_lon_deg`/`final_lat_deg`。
 *
 * ## 12-06 第 3 次上桥后补的两列（v0.2.8 / P1-3）：平移必须留痕
 *
 * 平移旋钮一旦能推线，**事后分析就必须知道当时推了多少**——否则"这次线贴住了"
 * 到底是投影准还是人推的，永远分不清；而 A/B 对照（推 vs 不推）正是要判这件事。
 *
 * 存**东西分量**而不是"左右几米"：左右依赖当时的朝向，事后无法还原；东西分量是世界坐标，
 * 与 `lon_deg`/`lat_deg` 同一坐标系，可以直接算"平移后相机离要素多远"。
 * 注意这两个分量是**已生效**的值，`lon_deg`/`lat_deg` 仍是**原始 GPS**——
 * 平移后的实际相机位置 = `offsetMeters(lon, lat, shift_east_m, shift_north_m)`。
 *
 * ## 12-06 第 3 次上桥补的两列（v0.2.7 / P0-2）：为什么非补不可
 *
 * 第 2 次上桥的核心争议是"线整体左偏 1.5m 是 GPS 平移还是要素画歪"，而 CSV 里
 * **一列坐标都没有**——事后只能靠截图底部的度分秒字符串反推，同一位置在两张截图里
 * 报出相差 60m 的坐标（度分秒截断 + 四舍五入），根本无法做定量复核。
 *
 * 所以补 `lon_deg` / `lat_deg`：有了它就能算"每次贴边时相机离要素多远、朝哪边偏"，
 * 把"GPS 位置误差"与"要素绘制误差"这两个来源**分开**（现场偏移 = 两者叠加）。
 *
 * 精度必须 7 位小数：3 位小数 ≈ 111m、5 位 ≈ 1.1m，都验不了 ±3m 级的 GPS 误差。
 *
 * ## `height_offset_m` 的符号在 v0.2.7 翻转
 *
 * 现场反馈「`+` 是降、`-` 是升，与直觉相反」（12-06 第 3 次上桥 UX 问题①）。
 * 翻转后本列与界面**同口径**：`+1.6` = 界面上的 +1.6 = 线上升 1.6m。
 * 历史数据（≤ v0.2.6）是反的，跨版本对照时必须先取负号。
 *
 * ## 12-06 补的五列（v0.2.6 / P0-3）：为什么非补不可
 *
 * 第 2 次上桥的数据里，`gyro_azimuth` / `gnss_heading` / `session` **三列全空**
 * （2094 行，0% 填充）：陀螺列只在"陀螺模式且已对齐"时写、GNSS 列只在行走校准那一瞬间
 * 有值、标记没落进 CSV。结果是任务书要的"磁 / 陀螺 / GNSS 三路对照"**一路都没有**，
 * A/B 只能靠时间戳猜。
 *
 * 本批的处置：
 * - `gyro_azimuth_deg` **不分模式恒记**（陀螺源在 AR 页始终订阅），未对齐时为空；
 * - 新增 `gyro_raw_azimuth_deg`：陀螺原始值。它和磁力计的**差值**就是"要让两者对齐
 *   需要多少偏移"——磁环境好不好的判据，任何模式下都算得出来；
 * - `gnss_course_deg` 改成实时定位航向：原来那列记的是"最近一次行走校准用的航向"，
 *   只在那一瞬间有值，等于没有；
 * - `height_offset_m` / `distance_m`：高度耦合与近距放大的复盘原料（现场"调高度像调俯仰"
 *   就是在 20m 内发生的，没有距离列就无法量化）；
 * - `gnss_accuracy_m`：角度告警（`atan(±精度/距离)`）的原料，事后能复核告警是否该亮。
 *
 * ## 为什么 `session` 要单独一列（12-06 补充）
 *
 * 现场验收要"**A 向对齐 3 次、B 向 3 次，各取中位数**"。这 6 次的切分如果靠时间戳猜，
 * 一旦中间停下来喝水、或者多按了一次对齐，切段就错了，而错的中位数**看不出来**——
 * 它会安静地把结果拉偏几度。
 *
 * 所以标记必须**显式**：点一次「开始标记」写一行 `SESSION_START` + 标签，点「结束」写
 * `SESSION_END`。标签独立成列而不是塞进 `note`，是为了让 Excel 里直接按列筛选/透视，
 * 不用再对字符串做二次解析。
 *
 * 纯 JVM：格式化与转义都能单测，不依赖 Android 文件系统。
 */
object ArSyncCsv {

    /** 表头（顺序即契约；**只能往后追加**）。 */
    val HEADER: List<String> = listOf(
        "time_iso",
        "magnetic_azimuth_deg",
        "gyro_azimuth_deg",
        "gnss_heading_deg",
        "rendered_heading_deg",
        "pitch_deg",
        "roll_deg",
        "heading_offset_deg",
        "mode",
        "note",
        "session",
        "gyro_raw_azimuth_deg",
        "gnss_course_deg",
        "height_offset_m",
        "distance_m",
        "gnss_accuracy_m",
        "lon_deg",
        "lat_deg",
        "shift_east_m",
        "shift_north_m",
        "origin_lon_deg",
        "origin_lat_deg",
        "corrected_lon_deg",
        "corrected_lat_deg",
        "final_lon_deg",
        "final_lat_deg",
        "gate_state",
        "position_source",
        "residual_m",
        "lock_mode",
        // 静止判定的**输入速度**（31 列）。任务 7.6 换源后 = doppler 为主、
        // 差分旁路后的判定输入（见 ArPositionEstimator.resolveJudgeSpeed），
        // 与 `moving` 判定同源，所以"为什么这帧判静止"可以用本列直接回放。
        // 差分速度不占列：需要时用 lon/lat/time 三列离线复算。
        "speed_mps",
        // v0.4.1 追加（33 列）：状态栏两段的**原文**，见类注释"状态栏必须能逐秒回放"。
        "origin_status",
        "loc_status"
    )

    /** 会话开始标记（`note` 列取值）。 */
    const val SESSION_START: String = "SESSION_START"

    /** 会话结束标记（`note` 列取值）。 */
    const val SESSION_END: String = "SESSION_END"

    /** 是否为会话标记行（分析侧按此切段）。 */
    fun isSessionMarker(note: String): Boolean =
        note == SESSION_START || note == SESSION_END

    /**
     * 一行采样。
     *
     * 所有角度用 `Double.NaN` 表示"这一路没有数据"，落盘为空列（**不写 0**——
     * 0 是一个合法方位角，写成 0 会让事后分析把它当成"朝北"）。
     */
    data class Sample(
        val timeIso: String,
        val magneticAzimuthDeg: Double = Double.NaN,
        val gyroAzimuthDeg: Double = Double.NaN,
        val gnssHeadingDeg: Double = Double.NaN,
        val renderedHeadingDeg: Double = Double.NaN,
        val pitchDeg: Double = Double.NaN,
        val rollDeg: Double = Double.NaN,
        val headingOffsetDeg: Double = Double.NaN,
        val mode: String = "",
        val note: String = "",
        val session: String = "",
        val gyroRawAzimuthDeg: Double = Double.NaN,
        val gnssCourseDeg: Double = Double.NaN,
        val heightOffsetM: Double = Double.NaN,
        val distanceM: Double = Double.NaN,
        val gnssAccuracyM: Double = Double.NaN,
        /** 相机经度（度）；无定位时 `NaN` → 空列。 */
        val lonDeg: Double = Double.NaN,
        /** 相机纬度（度）；无定位时 `NaN` → 空列。 */
        val latDeg: Double = Double.NaN,
        /**
         * 手动水平平移的东向分量（米）。
         *
         * 默认 `0.0` 而不是 `NaN`：平移是**离散的界面动作**，"没推过"就是 0，
         * 与"这一路没有传感器数据"不是一类事。写 0 也让分析侧能直接求和。
         */
        val shiftEastM: Double = 0.0,
        /** 手动水平平移的北向分量（米）。 */
        val shiftNorthM: Double = 0.0,
        /** 世界原点经度（度，v0.2.9）；未设定原点 → `NaN` → 空列。 */
        val originLonDeg: Double = Double.NaN,
        /** 世界原点纬度（度，v0.2.9）。 */
        val originLatDeg: Double = Double.NaN,
        /** 校正后 GPS 经度（= 原始 + 平移，v0.2.9）。 */
        val correctedLonDeg: Double = Double.NaN,
        /** 校正后 GPS 纬度（v0.2.9）。 */
        val correctedLatDeg: Double = Double.NaN,
        /** 最终位置经度（实际喂给投影的估计值，v0.2.9）。 */
        val finalLonDeg: Double = Double.NaN,
        /** 最终位置纬度（v0.2.9）。 */
        val finalLatDeg: Double = Double.NaN,
        /** 精度门控状态（v0.2.9）：`正常`/`降权`/`冻结`/`精度未知`/`未启用`。 */
        val gateState: String = "",
        /** 位置来源（v0.2.9）：`原点估计`/`原始GPS`/`锁线`。 */
        val positionSource: String = "",
        /** 创新量（米，v0.2.9）：校正后测量与估计值的距离。 */
        val residualM: Double = Double.NaN,
        /** 锁定模式（v0.2.9）：`跟随`/`锁线`/`原始`。 */
        val lockMode: String = "",
        /**
         * 静止判定输入速度（米/秒，v0.3.0 / 任务 7.5）。
         *
         * **不是**平台 `Location.getSpeed()`，而是原始 GPS 相邻两点距离 ÷ 时间差。
         * 与估计器里 `moving` 的判定同源，所以这一列就是"判定输入"本身，
         * 事后可以用 `lon_deg`/`lat_deg`/`time_iso` 复算并对照。
         *
         * `NaN` = 本帧不可判（首帧 / 时间差 ≤0 / 断档 >5s）→ 空列。
         */
        val speedMps: Double = Double.NaN,
        /**
         * 底部状态栏左段原文（v0.4.1 / P2）：`原点:沿用上次 · 可重设` 这一类。
         *
         * 记的是**界面实际渲染的字符串**（含前缀），不是枚举名——见类注释。
         * 会话标记行（`SESSION_START`）留空：标记行不描述界面。
         */
        val originStatus: String = "",
        /** 底部状态栏右段原文（v0.4.1 / P2）：`定位:在移动(0.53m/s)` 这一类。 */
        val locStatus: String = ""
    )

    /**
     * 构造一行会话标记。
     *
     * 标记行**不带任何角度**（全部为空）：带上当时的朝向会诱导分析侧把它当成一个采样点
     * 参与统计，而标记行的物理意义只是"从这里开始算另一段"。
     *
     * @param start true = 开始，false = 结束
     * @param label 会话标签（`A向` / `B向` / 空）
     */
    fun sessionRow(
        start: Boolean,
        label: String,
        atIso: String,
        mode: String = ""
    ): Sample = Sample(
        timeIso = atIso,
        mode = mode,
        note = if (start) SESSION_START else SESSION_END,
        session = label.trim()
    )

    fun headerLine(): String = HEADER.joinToString(",")

    fun row(sample: Sample): String = listOf(
        escape(sample.timeIso),
        num(sample.magneticAzimuthDeg),
        num(sample.gyroAzimuthDeg),
        num(sample.gnssHeadingDeg),
        num(sample.renderedHeadingDeg),
        num(sample.pitchDeg),
        num(sample.rollDeg),
        num(sample.headingOffsetDeg),
        escape(sample.mode),
        escape(sample.note),
        escape(sample.session),
        num(sample.gyroRawAzimuthDeg),
        num(sample.gnssCourseDeg),
        num(sample.heightOffsetM),
        num(sample.distanceM),
        num(sample.gnssAccuracyM),
        coord(sample.lonDeg),
        coord(sample.latDeg),
        num(sample.shiftEastM),
        num(sample.shiftNorthM),
        coord(sample.originLonDeg),
        coord(sample.originLatDeg),
        coord(sample.correctedLonDeg),
        coord(sample.correctedLatDeg),
        coord(sample.finalLonDeg),
        coord(sample.finalLatDeg),
        escape(sample.gateState),
        escape(sample.positionSource),
        num(sample.residualM),
        escape(sample.lockMode),
        speed(sample.speedMps),
        escape(sample.originStatus),
        escape(sample.locStatus)
    ).joinToString(",")

    /** 角度统一两位小数；NaN / 非有限 → 空。 */
    private fun num(v: Double): String =
        if (v.isFinite()) String.format(Locale.ROOT, "%.2f", v) else ""

    /**
     * 速度统一 **3 位小数**（≈1mm/s）；NaN / 非有限 → 空。
     *
     * 不能复用 [num] 的两位小数：静止阈值是 **0.1 m/s**，两位小数会把
     * 0.095 与 0.104 都写成 `0.10`，正好落在判据两侧却看不出来——
     * 7.5-补 已经踩过这个坑（经纬度 7 位小数时"恰 0.1"被量化成两档）。
     * 3 位小数让"边界到底在哪一侧"从 CSV 本身就能判，不必回放坐标。
     */
    private fun speed(v: Double): String =
        if (v.isFinite()) String.format(Locale.ROOT, "%.3f", v) else ""

    /**
     * 经纬度统一 **7 位小数**（≈1cm）；NaN / 非有限 → 空。
     *
     * 不能复用 [num] 的两位小数：0.01° 在纬度上约 **1.1km**，补了坐标也等于没补
     * （现场要验的是 ±3m 级 GPS 误差）。7 位是 `double` 在赤道附近能稳定表达的上限，
     * 再多就是浮点噪声，会让同一静止点的两行写出不同尾数。
     */
    private fun coord(v: Double): String =
        if (v.isFinite()) String.format(Locale.ROOT, "%.7f", v) else ""

    /** RFC4180 最小转义：含逗号/引号/换行才加引号，内部引号翻倍。 */
    internal fun escape(raw: String): String {
        if (raw.isEmpty()) return ""
        val needsQuote = raw.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        if (!needsQuote) return raw
        return "\"" + raw.replace("\"", "\"\"") + "\""
    }
}
