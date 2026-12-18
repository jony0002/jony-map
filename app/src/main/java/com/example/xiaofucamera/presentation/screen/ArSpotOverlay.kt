package com.example.xiaofucamera.presentation.screen

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
// Canvas 里画标记文字：DrawScope 的扩展，必须 import 才能调用（全限定名不行）
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.dp
import com.example.xiaofucamera.core.test.TestFrame
import com.example.xiaofucamera.core.test.TestMark
import com.example.xiaofucamera.core.test.TestModeRecorder
import com.example.xiaofucamera.presentation.signal.ThawSignalPlayer
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.example.xiaofucamera.core.DeviceOrientationSource
import com.example.xiaofucamera.core.GameRotationSource
import com.example.xiaofucamera.core.ar.ArBadgeText
import com.example.xiaofucamera.core.ar.ArGroundResolver
import com.example.xiaofucamera.core.ar.AccuracyAngleWarning
import com.example.xiaofucamera.core.ar.BridgeDatum
import com.example.xiaofucamera.core.ar.OneTapAlign
import com.example.xiaofucamera.core.ar.ArSpotShape
import com.example.xiaofucamera.core.ar.ArSyncCsv
import com.example.xiaofucamera.core.ar.ArSyncLogger
import com.example.xiaofucamera.core.ar.ArCalibrationAxis
import com.example.xiaofucamera.core.ar.ArCalibrationOffset
import com.example.xiaofucamera.core.ar.CalibrationSolution
import com.example.xiaofucamera.core.ar.CalibrationHintCatalog
import com.example.xiaofucamera.core.ar.CameraPose
import com.example.xiaofucamera.core.ar.HeadingMode
import com.example.xiaofucamera.core.ar.VanishingPoint
import com.example.xiaofucamera.core.ar.CameraProfile
import com.example.xiaofucamera.core.ar.ConfidenceLevel
import com.example.xiaofucamera.core.ar.GeoPoint
import com.example.xiaofucamera.core.ar.GeoMath
import com.example.xiaofucamera.core.ar.StabilizedPosition
import com.example.xiaofucamera.core.symbol.SelectionColors
import com.example.xiaofucamera.core.ar.GameRotationMath
import com.example.xiaofucamera.core.ar.GroundHeightUpdater
import com.example.xiaofucamera.core.ar.GroundPlane
import com.example.xiaofucamera.core.ar.GyroDriftTracker
import com.example.xiaofucamera.core.ar.WalkAlignmentDetector
import com.example.xiaofucamera.core.ar.OverlayConfidenceEvaluator
import com.example.xiaofucamera.core.ar.PinholeProjector
import com.example.xiaofucamera.core.ar.PoseSmoother
import com.example.xiaofucamera.core.ar.PositionStabilizer
import com.example.xiaofucamera.core.ar.ArPositionEstimator
import com.example.xiaofucamera.core.ar.ArPositionOutput
import com.example.xiaofucamera.core.ar.ThawRenderGuard
import com.example.xiaofucamera.core.ar.GateState
import com.example.xiaofucamera.core.ar.PositionLockMode
import com.example.xiaofucamera.core.ar.AnchorFreshness
import com.example.xiaofucamera.core.ar.ArOrigin
import com.example.xiaofucamera.core.ar.ArMarkerKind
import com.example.xiaofucamera.core.ar.ArMarkerProjection
import com.example.xiaofucamera.core.ar.ProjectionAverager
import com.example.xiaofucamera.core.ar.SmoothedPose
import com.example.xiaofucamera.core.ar.SpotOverlayFrame
import com.example.xiaofucamera.core.ar.SpotOverlayProjection
import com.example.xiaofucamera.core.ar.ViewMapping
import com.example.xiaofucamera.domain.location.FixSourcePolicy
import com.example.xiaofucamera.domain.model.GeoFix
import java.util.Locale

/**
 * 图斑 AR 叠加层（**MVP：只画当前选中图斑的外环，无交互**）。
 *
 * ## 绘制条件（任一不满足就不画，且不提示）
 *
 * 1. 有选中要素，且形态顶点够（面/点闭合环 ≥ 3 点、线折线 ≥ 2 点）；
 * 2. 有实时定位（叠加必须知道相机在哪）；
 * 3. 相机档案可读（焦距 / 传感器尺寸 / 安装角）。
 *
 * 三条缺任何一条，画出来的线都是**错的**而不是"不精确"——外业场景里一条错 50m 的
 * 红线会把人带到别的地块上，所以宁可整层消失。
 *
 * ## 为什么状态提示只放在右上角
 *
 * 左下角是水印预览（可拖动），顶部中间是图斑拍摄横幅，右下是变焦条；
 * 右上角在顶栏按钮下方，是唯一不与既有元素抢位置的空白区。
 *
 * ## 坐标链路
 *
 * 姿态（[DeviceOrientationSource]，平滑后）→ [CameraPose]（俯角口径）
 * → [SpotOverlayProjection]（落到地面平面 + 6 面视锥裁剪）→ 图像像素
 * → [ViewMapping]（竖屏旋转 + FILL_CENTER 裁剪）→ 画布像素。
 *
 * 俯角符号换算**只发生在** [CameraPose.fromDeviceOrientation] 内部：平滑器收到的是
 * 原始仰角（线性量，插值与符号无关），出平滑器后立刻按同一入口换算。
 *
 * ## 现场微调（v0.2.4 批复三）
 *
 * 角标里带两个步进器：朝向 ±0.1°、高度 ±0.1m。偏移是**会话态**（由
 * `AppViewModel` 持有，进程结束即归零，不写 DataStore），两处都只在管线入口
 * 各减一次：朝向进 [CameraPose.fromDeviceOrientation]、高度进
 * `SpotOverlayProjection` 的机高。语意见 [ArCalibrationOffset]。
 */
@Composable
fun ArSpotOverlay(
    /**
     * 0.6.2（R4）：原点模式显隐（设置开关 ‖ 自检段运行中）。`false` 时**只隐藏原点格**——
     * 精度门（`OriginQualityGate.MAX_ACCURACY_M=5.0` 勿动）/确认弹窗/R9 计数/判定逻辑零改动。
     * 由外层计算传入（外层才有 settings 与 TestModeRecorder 状态）。
     */
    originModeUiEnabled: Boolean = true,
    /**
     * 当前选中要素的 AR 形态（WGS84）：面/点 = 闭合环，线 = 开放折线。
     *
     * 线要素**不再展开成 0.7m 细带**（r52 做法）——只描边不填充后那会变成两条平行边的
     * 空心走廊。形态口径见 [ArSpotShape] 与 `SpotArGeometry.shapeFor`。
     */
    shape: ArSpotShape?,
    /**
     * 环颜色（r55c）：读选中图斑所属图层的符号。null = 图层没设过符号 → 旧品红。
     *
     * 这一版**只接颜色**：环的线宽仍是 3dp、形态（球体/圆柱/竖墙）留 r57。
     * 地图上蓝色、实景里还是品红，是现场最容易误判"AR 没跟上图层"的那种不一致。
     */
    ringColors: com.example.xiaofucamera.core.symbol.ArRingColors? = null,
    /**
     * 0.6.3（⑨）：选中图斑的编号（显示口径，= `SelectedSpot.spotId`，与地图页高亮/
     * 属性页同源）。`null` = 未取到 → 贴边提示走旧格式兜底（不显示"编号缺失"占位）。
     * **纯显示量，走 UI 参数层不进 [ArSpotShape]**（否则投影 remember key 多一个无关项、
     * 且触碰 core/——0.6.x 封版纪律：core 零改动）。
     */
    spotLabel: String? = null,
    /** 实时定位（含精度与海拔）；null 时不绘制 */
    location: GeoFix?,
    /** 相机物理档案；null 时不绘制 */
    cameraProfile: CameraProfile?,
    /** 当前变焦比（数字裁切，等价于焦距放大） */
    zoomRatio: Float,
    /** 现场微调偏移（仅会话内；默认全 0 = 不修正） */
    calibration: ArCalibrationOffset = ArCalibrationOffset(),
    /** 步进回调：轴 + 步数（点按 ±1，长按 ±10） */
    onCalibrationStep: (ArCalibrationAxis, Int) -> Unit = { _, _ -> },
    /** 归零回调：所有轴一起回到 0（面板只在有偏移时露出「归零」） */
    onCalibrationReset: () -> Unit = {},
    /**
     * 水平平移回调（v0.2.8 / P1-3）：参数是**世界坐标**位移 `(东, 北)`，单位米。
     *
     * 界面上的"线左移/右移"必须按**当前渲染航向**换算成世界坐标，而航向只有这一层知道，
     * 所以换算在这里做（[ArCalibrationOffset.cameraShiftForLateral]），
     * 消费端只负责把世界向量加进偏移。
     */
    onShiftAr: (eastM: Double, northM: Double) -> Unit = { _, _ -> },
    /**
     * 世界原点（任务 7.1）；`null` = 未设定 → 位置估计器**整体旁路**，
     * 行为与 v0.2.8 逐位一致（原始 GPS + 平移）。这是本批的零回归开关。
     */
    origin: com.example.xiaofucamera.core.ar.ArOrigin? = null,
    /** 原点自动采集进度 0~1（未在采集时为 0）。 */
    originProgress: Double = 0.0,
    /**
     * 「现在能不能设原点」的唯一结论（v0.3.6）。
     *
     * 与 `AppViewModel.setArOriginHere` 共用同一个判定函数：界面说"已就绪"时点下去一定成功，
     * 界面说"未就绪"时点下去一定被拒——不再出现"条卡住但按钮成功"。
     */
    originReadiness: com.example.xiaofucamera.core.ar.ArOriginReadiness =
        com.example.xiaofucamera.core.ar.ArOriginReadiness(),
    /** 位置锁定模式（7.4「锁线」开关）。 */
    lockMode: com.example.xiaofucamera.core.ar.PositionLockMode =
        com.example.xiaofucamera.core.ar.PositionLockMode.HYBRID,
    /** 锚点新鲜度（7.3：> 100m 或 > 30min → 提示重新对齐）。 */
    anchorFreshness: com.example.xiaofucamera.core.ar.AnchorFreshness =
        com.example.xiaofucamera.core.ar.AnchorFreshness.NONE,
    /**
     * 手动锚点（v0.3.4 渲染批）：**要在实景里画出圆点就必须拿到它的坐标**。
     *
     * 此前只传了 [anchorFreshness]（一个状态枚举），面板能显示"锚点✓"，
     * 但画布拿不到位置——这就是"按钮勾绿、相机里看不到点"的直接原因之一。
     */
    anchor: com.example.xiaofucamera.core.ar.ArAnchor? = null,
    /** 以当前位置为世界原点（没有原点时创建，已有则覆盖——换场地就是这个动作）。 */
    onSetOrigin: () -> Unit = {},
    /** 保存手动锚点（记录 GPS 偏差向量 + 朝向偏置）。 */
    onSaveAnchor: () -> Unit = {},
    /** 切换锁定模式（跟随 → 锁线 → 原始）。 */
    onCycleLockMode: () -> Unit = {},
    /**
     * 行走方向校准（D2）的解算结果 → 应用回调。
     *
     * 参数是「解」与「解出的朝向偏移」两项：前者带来源/σ/可信度（日志与界面追溯用），
     * 后者才是真正写进 [ArCalibrationOffset.headingDeg] 的量。分开传是为了让
     * 消费端不必自己从 solution 里再抠一次字段（抠错就是静默的错值）。
     */
    onApplyWalkCalibration: (CalibrationSolution, Double) -> Unit = { _, _ -> },
    /**
     * 启动恢复时"待确认"的持久化偏移（度）；`0.0` = 没有待确认项。
     *
     * 非 0 时角标会多出一行「沿用上次 +X.X°」：这是"预填需确认"的唯一落地点。
     * 判定逻辑在 `CalibrationRestorePolicy`（时长/位置/磁档位/有无定位四道门槛）。
     */
    pendingRestoreDeg: Double = 0.0,
    /** 点「沿用上次」→ 把待确认值写进管线（并刷新持久化的时间戳与位置）。 */
    onConfirmRestore: () -> Unit = {},
    /** 朝向来源模式（D2.5 任务 2 调试开关）：磁力计 / 无磁陀螺。 */
    headingMode: HeadingMode = HeadingMode.MAGNETIC,
    /** 无磁模式是否已完成初始对齐；未对齐时不画环（相对零点的角度无意义）。 */
    gyroAligned: Boolean = false,
    /** 本机是否支持无磁模式；`false` 时角标显式提示降级，且不允许切过去。 */
    gyroSupported: Boolean = true,
    /** 一键「对齐桥边」：把当前手工补偿并入无磁对齐基准。 */
    onOneTapAlign: () -> Unit = {},
    /** 切换磁 / 无磁路径（调试开关）。 */
    onToggleHeadingMode: () -> Unit = {},
    /**
     * 陀螺在线漂移校偏：回调参数是"渲染朝向需要减掉多少度"。
     *
     * 只在无磁模式、已对齐、且 [GyroDriftTracker] 攒够 2 段合格行走后触发。
     * 消费端负责写回对齐基准并把跟踪器清零（否则同一段漂移会被反复施加）。
     */
    onDriftCorrection: (Double) -> Unit = {},
    /**
     * 0.7.0（V1.5-001）：行走对齐 —— 直走一段后由 GNSS 轨迹航向自动建立**首次**对齐。
     *
     * 回调参数 `(offsetDeg, gnssHeadingDeg)`；返回 `true` = 已写回基准（本层据此发成功信号）。
     * 消费端负责：模式校验（只认无磁）、已对齐则忽略、写 `GameRotationSource` 并对齐日志。
     */
    onWalkAligned: (Double, Double) -> Boolean = { _, _ -> false },
    /** 导出同步 CSV（SAF）。 */
    onExportSyncLog: () -> Unit = {},
    /**
     * 3D 桥面基准点（v0.2.6 / P0-2）；`null` = 未标定。
     *
     * 只对**带顶点 z** 的要素生效：绝对高程 = `基准 + z`。未标定时 z 按"离地高度"解释
     * （见 [ArGroundResolver]），此时相对几何与 GPS 高程无关（最稳）。
     */
    bridgeDatum: BridgeDatum? = null,
    /** 用当前定位标定 3D 桥面基准（站到桥面上点）。返回是否成功。 */
    onCalibrateDatum: () -> Boolean = { false },
    /** 清除 3D 桥面基准（回到跟随相机高程）。 */
    onClearDatum: () -> Unit = {},
    /** 相机相对地面的物理机高（米）。显式参数化，现场可调（默认 1.5m）。 */
    cameraHeightM: Double = 1.5,
    /**
     * 原点门单一会话（V1.5-004 / P0-2 §4.3）：新解史 + 保持期 + 渲染守卫由 ViewModel
     * 唯一持有。⛔ 本组合内**不再** `remember` 这三样——remember 在切页时清零，
     * 正是 R24"切回地图再回来首帧跳 9.9m"的根源。
     */
    gateSession: com.example.xiaofucamera.core.ar.OriginGateSession,
    /** 屏上三档阈值（P0-3；与角标、±N m 标注同一份配置）。 */
    displayThresholds: com.example.xiaofucamera.core.ar.DisplayThresholds =
        com.example.xiaofucamera.core.ar.DisplayThresholds.DEFAULT,
    /** 站定采集进度提示（P0-2；null = 不在采集中）。 */
    originStationaryHint: String? = null,
    /** 低精度原点待确认（P0-2 Q4；非 null 时弹确认框，不确认不写）。 */
    pendingLowPrecision: com.example.xiaofucamera.core.ar.StationaryOriginSampler.Result.ConfirmLowPrecision? = null,
    onConfirmLowPrecision: () -> Unit = {},
    onCancelLowPrecision: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    if (shape == null || !shape.isRenderable) {
        ArRingSkipLog(
            if (shape == null) {
                "无选中图斑"
            } else {
                "几何顶点不足（${if (shape.closed) "闭合环" else "折线"}" +
                    " 顶点=${shape.points.size} 下限=${shape.minVertices}）"
            }
        )
        return
    }
    if (location == null) {
        ArRingSkipLog("无定位（location = null）")
        return
    }
    val profile = cameraProfile?.takeIf { it.isUsable }
    if (profile == null) {
        ArRingSkipLog("相机档案不可用")
        return
    }

    // ⚠️ 姿态订阅必须**无条件、最前面**建立（原实现在 location == null 的 return 之后，
    // 一旦定位抖动为 null，rememberSmoothedPose 里的 LaunchedEffect 就被移出组合 →
    // 传感器 collect 被取消 → pose 停在最后一帧，环"消失且再也不回来"；
    // 定位恢复后 pose 又从 null 重新开始，首帧到达前同样不画。
    // 现场"AR 环约 10 秒后消失"的首要不变量就是：任何 return 都不许打断订阅。
    val smoothedState = rememberSmoothedPose(headingMode)
    val driftTracker = remember { GyroDriftTracker() }
    val smoothed = smoothedState?.pose

    // ---- 磁/陀螺两路读数（v0.2.6 / P0-1、P0-3）----
    // 磁力计源在相机页始终是活的（引用计数由相机页/小地图持有），这里只是**读**它的
    // 最新值，不额外订阅传感器；陀螺源由 rememberSmoothedPose 恒订阅（见其注释）。
    //
    // 为什么要两路一起读：
    // 1. 一键对齐在**未对齐**时要用磁力计真北定基准（旧实现只是把随机零点当基准）；
    // 2. 角标要显示"磁 vs 陀螺差多少"——这是磁环境好坏唯一的现场判据；
    // 3. CSV 的 `gyro_raw_azimuth_deg` 不分模式恒记。
    val compassState by DeviceOrientationSource.orientation.collectAsState()
    val gyroRawDeg by GameRotationSource.rawAzimuthDeg.collectAsState()
    val gyroOffsetDeg by GameRotationSource.headingOffsetDeg.collectAsState()
    val compassAzimuthDeg = if (compassState.valid) {
        compassState.trueAzimuth.toDouble()
    } else {
        Double.NaN
    }
    // 陀螺绝对航向（对齐后才有意义）。CSV 与角标的「磁 vs 陀螺」都用这一个值，
    // 避免两处各算一遍算出不同的数。
    val gyroAbsoluteDeg = if (gyroRawDeg.isFinite() && gyroOffsetDeg != null) {
        GameRotationMath.absoluteAzimuth(gyroRawDeg, gyroOffsetDeg ?: 0.0)
    } else {
        Double.NaN
    }
    // 一键对齐按钮的可点性：与 OneTapAlign.decide 同源（未对齐且无磁罗盘 → 禁用）
    val oneTapEnabled = OneTapAlign.canAlign(
        isGyroMode = headingMode == HeadingMode.GYRO,
        gyroRawDeg = gyroRawDeg,
        compassValid = compassAzimuthDeg.isFinite(),
        currentOffsetDeg = gyroOffsetDeg
    )

    // ---- R7 原点质量门（v0.5.4，12-10 裁定）----
    // 解冻信号要用 Context（振动/提示音），这里取一次，不持有
    val appContext = androidx.compose.ui.platform.LocalContext.current.applicationContext
    // `ArOriginGate` 判的是"这一帧能不能用"；这里判"这个位置站不站得住"：
    // 12-10 两段 D 回环 FAIL 的原点，单帧精度 4.7/4.3m（合格），但前后 10 秒坐标
    // 已经散了 19.8m / 10.1m（人正走着）。判据再宽也救不回一个错的基准。
    //
    // ⛔ 样本按**新解**收（`GeoFix.timeMillis` 去重）：位置保持期同一份解重复到达，
    // 重复计票会让"3 个合格解"变成同一帧投 3 票。
    // V1.5-004（P0-2 §4.3）：历史/保持期/渲染守卫都来自**会话级** [gateSession]
    // （ViewModel 持有，切页不丢）；本地 remember 版本已删（R24 收口）。
    val fixHistory = gateSession.fixHistory
    LaunchedEffect(location?.timeMillis) {
        location?.let { fix ->
            fixHistory.add(
                com.example.xiaofucamera.core.ar.FixSample(
                    wallMillis = fix.timeMillis,
                    lonDeg = fix.longitude,
                    latDeg = fix.latitude,
                    accuracyM = fix.accuracyMeters.toDouble()
                )
            )
        }
    }
    // 甲（12-14 / R12）：质量门外面套一层**保持期**。
    // 12-13/12-14 两趟逐帧重放：四门**联合**成立只占 1.9% / 0.0% 的时间，平均 4.5~23 分钟才亮一次、
    // 每次 2~4 秒——"盯着屏幕等 20 分钟换 3 秒"不是交互问题，是人做不到。
    // ⛔ 保持期只吸收"更新率"两条（解龄 / 合格解数）；精度与离散一破即撤（安全边界，见 OriginQualityLatch）。
    val originQualityLatch = gateSession.latch
    val originQuality = remember(location, originReadiness.fixAgeMillis) {
        val samples = fixHistory.snapshot()
        val age = originReadiness.fixAgeMillis
        val raw = com.example.xiaofucamera.core.ar.OriginQualityGate.evaluate(samples, age)
        val held = originQualityLatch.onEvaluate(raw, System.currentTimeMillis())
        // 乙′（12-14 二次拍板）：绿门与保持期都不成立时，才走兜底（黄 / 红）。
        // ⛔ 顺序固定 —— 红黄**永不写进保持基准**（latch 里也会按 tier 拒收，双保险）。
        if (held.allowed) held
        else com.example.xiaofucamera.core.ar.OriginQualityGate.evaluateFallback(samples, age) ?: held
    }
    // 自检跑到 P3/⑥ 时豁免（那两项验的就是"坏解下点原点"），别的一律照门走。
    // ⛔ 必须**观察** state 再传 running：直接读 `state.value` 不会触发重组，
    // 会出现"测试已经开始了、按钮却还是灰的"。
    val testModeState by TestModeRecorder.state.collectAsState()
    val originGateBypassed = TestModeRecorder.originGateBypassedFor(testModeState.running)
    // v0.6.0（R9）：能不能点收敛到 [OriginEditPolicy]——它的签名里**没有"有没有原点"**，
    // 所以"重设"与"首次设定"必然是同一扇门（R9 第一条：重设不降标准）。
    val originChipEnabled = com.example.xiaofucamera.core.ar.OriginEditPolicy
        .chipEnabled(originQuality, originGateBypassed)
    // 只在**类别**变化时写日志：`blockReason` 里带数值，按它去重会每 0.1m 刷一行。
    val lastGateLogKey = remember { arrayOfNulls<String>(1) }
    LaunchedEffect(
        originQuality.allowed, originQuality.blockKind, originGateBypassed,
        originQuality.latched, originQuality.revoked
    ) {
        // 保持中 / 已撤销**也要进 key**：否则"靠保持放行"这一次状态变化不会写日志，
        // 事后只看到"通过 → 通过"，分不清是真过还是吸了 FIX_AGE（§3.1 判定器也要被测）。
        val key = "${originQuality.allowed}/${originQuality.blockKind}/$originGateBypassed/" +
            "${originQuality.latched}/${originQuality.revoked}"
        if (lastGateLogKey[0] != key) {
            lastGateLogKey[0] = key
            com.example.xiaofucamera.core.log.FieldLog.write(
                "XC_Render", originQuality.logText(originGateBypassed)
            )
        }
    }

    if (smoothed == null) {
        ArRingSkipLog("姿态首帧未到（传感器无有效数据）")
        return
    }

    // 无磁模式未对齐：**不画环**。相对零点的角度画出来会指向随机方向，
    // 比不画更容易误判（现场会以为"线怎么歪成这样"）。角标仍要出来——
    // 用户得能点「对齐桥边」把基准定下来。
    val canRender = headingMode != HeadingMode.GYRO || gyroAligned
    if (!canRender) {
        ArRingSkipLog("无磁模式未对齐（请先做初始对齐：走直线校准或一键对齐桥边）")
    }

    // 行走校准对话框的开关。状态放在这里而不是 ViewModel：采集会话的生命周期
    // 就等于对话框本身，关掉即丢弃（跨页面保留的只有解出来的偏移量）。
    var showWalkCalibration by remember { mutableStateOf(false) }
    // 现场日志面板（12-06 补充包）：会话标记 + 导出。挂在「导出」那一格上，
    // 不再往角标里加按钮——110dp 宽已经挤满。
    var showLogPanel by remember { mutableStateOf(false) }
    // 覆盖原点的二次确认（v0.3.9 方案②配套，12-08 晚裁定）。
    // 为什么只在"已有原点"时弹：首次设原点是**无损失的**（本来就没有基准可破坏），
    // 弹确认只会让第一次作业多一跳；而覆盖是破坏性的（全场坐标基准立刻换掉，
    // 已拍的 AR 位置整体偏移），且现场戴手套误触的概率不低——摩擦要加在破坏性的那一侧。
    var showOriginOverwriteConfirm by remember { mutableStateOf(false) }
    // 乙′（12-14 / R12）：**红态设原点的二次确认**。
    //
    // 与"覆盖原点"是两件不同的事，⛔ 不能共用一个弹窗：
    // 覆盖确认问的是"要不要换掉旧基准"（新旧取舍）；
    // 红态确认问的是"这一帧质量本来不够，你确定要用它当基准吗"（质量取舍）。
    // 合成一个弹窗，现场只看得到"重设原点？"，看不到"精度 12m"这件事。
    var showRedLightConfirm by remember { mutableStateOf(false) }
    /** 红态确认的计时起点（§7.5 乙′-1「确认出现过」那一刻；也用来量 lagMs）。 */
    var redLightShownAtMillis by remember { mutableStateOf(0L) }
    // v0.5.2：弹窗"出现 → 用户选按钮"之间的耗时（dialogLagMs）。
    // 为什么单独记：这个数是将来看"覆盖确认弹窗要不要简化/去掉"的唯一依据，
    // 而它只在 TestMode 的 ⑥ 段里被算过一次（一趟一个样本，太少）。
    // 现场正常使用路径每次弹窗都记一行，样本才攒得起来。
    var originOverwriteShownAtMillis by remember { mutableStateOf(0L) }

    BoxWithConstraints(modifier) {
        val viewWidth = constraints.maxWidth
        val viewHeight = constraints.maxHeight
        if (viewWidth <= 0 || viewHeight <= 0) return@BoxWithConstraints

        val intrinsics = remember(profile, zoomRatio) {
            profile.intrinsicsForPreview(zoomRatio.toDouble())
        } ?: return@BoxWithConstraints

        // 0.8.7（R44 G2）：降级帧（NETWORK 兜底）只供显示——不喂 AR 估计器/解冻守卫，
        // 位姿冻结最后合格帧（屏显「AR 线已冻结」由同源状态行给出）。
        val gateQualifying = FixSourcePolicy.qualifiesForGate(location)
        val lastQualifiedAlt = remember { arrayOfNulls<Double>(1) }
        if (gateQualifying) lastQualifiedAlt[0] = location.altitudeMeters
        // 海拔缺失时用 0 作基准：只有「相机 − 地面」的相对量参与计算，绝对基准无意义；
        // 降级期间沿用最后合格帧的海拔，避免垂直分量跟着网络帧（无海拔）跳动。
        val rawAltM = if (gateQualifying) location.altitudeMeters else lastQualifiedAlt[0]

        // ---- 任务 5②：定位静止冻结 + 修正量插值 ----
        // 近距（0~4m）下位置误差按 atan(Δpos/d) 放大：2s 跳 2m、距离 4m → 方位摆 27°。
        // 参考项目（Trimble SmoothedAlignment / vSite PositionCorrectionMode.Stay）在**对齐层**
        // 做同一件事，我们只能做在定位进渲染这一层。详见 PositionStabilizer 类注释。
        val stabilizer = remember { PositionStabilizer() }

        // ---- 任务 7：世界原点 + 位置估计（7.2 / 7.4）----
        // 分层：原始 GPS →【估计器：偏差向量 + 门控 + 死区 + 慢修正 + 锁线】→【稳定器：静止冻结 + 跳变插值】→ 位姿
        // 估计器**不替代**稳定器：前者治"漂移与偏差"，后者治"抖动与跳变"，两层各有单测。
        // 原点为 null 时估计器整体旁路（`GateState.BYPASS`），位置逐位等于原始 GPS。
        val estimator = remember { ArPositionEstimator() }
        // ---- v0.4.1 / P1：渲染侧解冻守卫 ----
        // 设原点那条路有 ThawCheck 把关（v0.3.9），渲染这条路一直没有：芯片停摆几分钟后
        // 解冻的第一帧直接跳 67m，图斑一步平移出去，D/E 的验收数据就是被这一帧污染的。
        // 守卫的判定在**喂估计器之前**：冻结时这一帧根本不进位置链路，画面自然钉住，
        // 且 CSV 的 `final_lon/lat`、地面高度、投影三者仍然同源。
        // V1.5-004 / P0-1（Q7）：守卫实例 = 会话级 [gateSession.renderGuard]（ViewModel 持有），
        // 缓存跨切页不丢；回页首帧按缓存判跳变，不再一次性放行残差。
        val thawRenderGuard = gateSession.renderGuard
        val thawDecision = remember(
            location.timeMillis,
            location.longitude,
            location.latitude,
            location.accuracyMeters,
            gateQualifying
        ) {
            if (origin == null || !gateQualifying) {
                // 未设原点 = v0.2.8 纯 GPS 直通路径，一个字节都不动；
                // 降级帧不参与解冻/冻结判据（不喂守卫，也不触发冻结/解冻）。
                ThawRenderGuard.Decision()
            } else {
                thawRenderGuard.onFrame(
                    lonDeg = location.longitude,
                    latDeg = location.latitude,
                    accuracyM = location.accuracyMeters.toDouble(),
                    nowElapsedMillis = android.os.SystemClock.elapsedRealtime()
                )
            }
        }
        val lastEstimateRef = remember { arrayOfNulls<ArPositionOutput>(1) }
        // 原点变了 = 世界系换了，旧 ENU 估计值必须作废重来。
        // 这个判断放在 remember 块内**同步**执行，不能用 LaunchedEffect：
        // 后者在本帧组合之后才跑，第一帧会拿旧 ENU 去比新原点的测量值 → 白跳一次。
        val lastOriginRef = remember { arrayOfNulls<com.example.xiaofucamera.core.ar.ArOrigin>(1) }
        val lastEstimateMillis = remember { longArrayOf(0L) }
        /** 稳定器的"输入指纹"（平移东/北 + 原点经度）：变了就重置，见 [stableFix]。 */
        val lastStabilizerKey = remember {
            // ⚠️ 第三位用 -998.0 而不是 NaN 做"未初始化"哨兵：
            // `Double.NaN != Double.NaN` 恒为 true，用 NaN 会让**每帧都重置**，
            // 稳定器的静止冻结与跳变插值会全部失效（比不接估计器还糟）。
            doubleArrayOf(Double.NaN, Double.NaN, -998.0)
        }
        val estimate = remember(
            location,
            origin,
            calibration.shiftEastM,
            calibration.shiftNorthM,
            lockMode,
            thawDecision.hold
        ) {
            if (lastOriginRef[0] !== origin) {
                lastOriginRef[0] = origin
                estimator.reset()
                // V1.5-004 / P0-1（§3.4 自查表）：换原点**不再 reset 守卫**——
                // 守卫缓存存的是绝对经纬度，不依赖世界系；保留它，换原点后首帧
                // 仍按"跳变阈值"判定，残差不会被一次性放行。（旧注释认为"冻结基准
                // 属于旧世界系"，那是把缓存当成了 ENU——实际是经纬度，不成立。）
                lastEstimateRef[0] = null
                lastEstimateMillis[0] = 0L
            }
            // 0.8.7（R44 G2）：降级帧**绝不**喂估计器——冻结最后合格帧（含 CSV final_*）；
            // 从无合格帧（进页即降级）时给 NaN 位姿 → 不画线，而不是拿 30m 网络解顶上去。
            if (!gateQualifying) {
                lastEstimateRef[0]?.let { return@remember it }
                return@remember ArPositionOutput(
                    lonDeg = Double.NaN,
                    latDeg = Double.NaN,
                    correctedLonDeg = Double.NaN,
                    correctedLatDeg = Double.NaN,
                    gate = GateState.FROZEN,
                    snap = com.example.xiaofucamera.core.ar.PositionSnap.NONE,
                    residualM = Double.NaN,
                    stepM = 0.0,
                    moving = false,
                    mode = lockMode
                )
            }
            // P1：冻结期间**不喂**估计器——它停在上一帧，稳定器看到同一份 ENU 会判静止，
            // 画面、CSV、地面高度三处同时钉住。跳变的坐标要等守卫解除后才进来。
            //
            // v0.5.0（数据卫生⑪）：原来是 `lastEstimateRef[0]?.let { return it }`。
            // ref 为 null 时那个 `?.let` 会**静默跳过**，本帧继续往下走、把跳变放进来——
            // 洞有多大取决于调用方什么时候清空 ref，读代码看不出来。现在三路显式：
            // ① 有历史估计 → 用历史（绝大多数帧）；
            // ② 没历史但有冻结基准 → 用冻结坐标喂一帧（= 用旧值）；
            // ③ 连基准都没有 → 放行并留证（不该发生；发生了必须能在日志里看到）。
            val now = android.os.SystemClock.elapsedRealtime()
            val dtSec = if (lastEstimateMillis[0] == 0L) {
                0.0
            } else {
                (now - lastEstimateMillis[0]) / 1000.0
            }
            lastEstimateMillis[0] = now
            fun runEstimator(
                lonDeg: Double,
                latDeg: Double,
                accuracyM: Double,
                speedMps: Double?
            ): ArPositionOutput {
                val out = estimator.update(
                    rawLonDeg = lonDeg,
                    rawLatDeg = latDeg,
                    accuracyM = accuracyM,
                    speedMps = speedMps,
                    dtSec = dtSec,
                    origin = origin,
                    shiftEastM = calibration.shiftEastM,
                    shiftNorthM = calibration.shiftNorthM,
                    mode = lockMode
                )
                lastEstimateRef[0] = out
                return out
            }
            if (thawDecision.hold) {
                lastEstimateRef[0]?.let { return@remember it }
                if (thawRenderGuard.hasFrozenFix) {
                    val text = String.format(
                        java.util.Locale.ROOT,
                        "解冻守卫冻结但无历史估计：改用冻结坐标 %.7f,%.7f 喂一帧",
                        thawRenderGuard.frozenLonDeg,
                        thawRenderGuard.frozenLatDeg
                    )
                    android.util.Log.w("XC_Render", text)
                    com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
                    return@remember runEstimator(
                        thawRenderGuard.frozenLonDeg,
                        thawRenderGuard.frozenLatDeg,
                        thawRenderGuard.frozenAccuracyM,
                        location.speedMps
                    )
                }
                val text = "解冻守卫冻结却无冻结基准：本帧放行（异常路径，请报障）"
                android.util.Log.w("XC_Render", text)
                com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
            }
            runEstimator(
                location.longitude,
                location.latitude,
                location.accuracyMeters.toDouble(),
                location.speedMps
            )
        }
        // 0.8.7（R44 G2）：降级进入/恢复各写一行 FieldLog（状态变化才写）——与屏显/CSV 同源。
        var wasDegraded by remember { mutableStateOf(false) }
        LaunchedEffect(location.degraded) {
            if (location.degraded) {
                wasDegraded = true
                val text = "AR 位姿冻结：网络降级帧只供显示（provider=${location.provider ?: "network"} " +
                    "acc=${String.format(java.util.Locale.ROOT, "%.1f", location.accuracyMeters.toDouble())}m）" +
                    " → 保留最后合格帧，不喂估计器/解冻守卫"
                android.util.Log.w("XC_Render", text)
                com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
            } else if (wasDegraded) {
                wasDegraded = false
                val text = "GPS 主解恢复：退出降级冻结（provider=${location.provider ?: "gps"}）→ " +
                    "恢复帧照常过解冻守卫（跳变>5m 且满足解冻证据则冻结，不豁免）"
                android.util.Log.i("XC_Render", text)
                com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
            }
        }
        // 冻结进入/解除各打一条（不刷屏）：P1 的验收就是靠这两行 + 画面。
        // 进入时把跳变量写清楚——"为什么这一步没上屏"必须能从日志回答。
        LaunchedEffect(thawDecision.entered, thawDecision.released, thawDecision.releaseReason) {
            when {
                thawDecision.entered -> {
                    // v0.5.0（数据卫生⑫）：**补 acc 与触发原因**。
                    // 12-09 的日志只写距离，10 次进入里有 5 次其实是精度触发
                    // （acc>15m），现场照着"距冻结解 1.2m"读成了"守卫坏了"——
                    // 判据有两条，日志只报了一条，这是取证面缺口。
                    val acc = location.accuracyMeters.toDouble()
                    val jumpTripped = thawDecision.jumpM > ThawRenderGuard.DEFAULT_MAX_JUMP_M
                    val accTripped = !acc.isFinite() || acc <= 0.0 ||
                        acc > com.example.xiaofucamera.core.ar.ArOriginGate.MAX_ACCURACY_M
                    val trigger = when {
                        jumpTripped && accTripped -> "跳变+精度"
                        accTripped -> "精度"
                        else -> "跳变"
                    }
                    val text = String.format(
                        java.util.Locale.ROOT,
                        "解冻跳变：距冻结解 %.1fm（阈值 %.0fm）acc=%.1fm（阈值 %.0fm）触发=%s → 渲染冻结，本帧不上屏",
                        thawDecision.jumpM,
                        ThawRenderGuard.DEFAULT_MAX_JUMP_M,
                        acc,
                        com.example.xiaofucamera.core.ar.ArOriginGate.MAX_ACCURACY_M,
                        trigger
                    )
                    android.util.Log.w("XC_Render", text)
                    com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
                    TestModeRecorder.onMark(
                        TestMark.ThawEntered(thawDecision.jumpM, System.currentTimeMillis())
                    )
                }
                thawDecision.released -> {
                    val text = String.format(
                        java.util.Locale.ROOT,
                        "解冻跳变解除：冻结 %.1fs，出口=%s",
                        thawDecision.heldForMillis / 1000.0,
                        thawDecision.releaseReason
                    )
                    android.util.Log.i("XC_Render", text)
                    com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
                    TestModeRecorder.onMark(
                        TestMark.ThawReleased(
                            jumpM = thawDecision.jumpM,
                            heldMillis = thawDecision.heldForMillis,
                            reason = thawDecision.releaseReason,
                            wallMillis = System.currentTimeMillis()
                        )
                    )
                    // ---- R1（v0.5.7）：解冻信号 = 大字（引导条）+ 振动 + 短提示音 ----
                    // 只在自检段响；正常外业每 2 秒一次解冻会变成噪音。
                    if (TestModeRecorder.shouldSignalThaw()) {
                        ThawSignalPlayer.fire(appContext)
                        val sig = "解冻信号：大字+振动+提示音（窗口 " +
                            "${com.example.xiaofucamera.core.test.TestCriteria.THAW_TAP_WITHIN_SEC.toInt()}s 从此刻起算）"
                        android.util.Log.i("XC_Signal", sig)
                        com.example.xiaofucamera.core.log.FieldLog.write("XC_Signal", sig)
                    }
                }
            }
        }
        // ---- v0.4.0：世界系位置（仅原点已设时）----
        // 估计器内部本来就是 ENU 运算（`estE/estN`），旧链路把它反算成经纬度、
        // 投影时再正算回 ENU —— 两次换算把"世界系"这个概念彻底抹掉了：
        // 基准回到相机，几何每帧重算，所谓"世界原点"只剩一个经纬度字符串。
        // 这里直接取 ENU，交给稳定器在**米**上做冻结/插值，相机成了被投影的对象。
        val estimateEnu: DoubleArray? = remember(estimate, origin) {
            if (origin == null) null else estimator.currentEnu()
        }
        /** 原点高程（缺值按 0，与估计器 `toEnu` 同口径）。 */
        val originAltM = remember(origin) {
            (origin?.altM ?: Double.NaN).takeIf { it.isFinite() } ?: 0.0
        }

        val stable = remember(location, estimate, estimateEnu, origin) {
            // ⚠️ 手动平移 / 原点变更必须让稳定器**重来一帧**，否则会被"跳变插值"摊成 1.2 秒：
            // 稳定器的 dt 是"两次 push 的间隔"，而平移变化会在同一帧里触发第二次 push
            // （dt≈1ms），插值步长 = 1.2m × 1/1200 ≈ 0.001m —— 现场表现为"按了没反应"。
            // 重置后首帧直接采纳，手感与 v0.2.8 一致。
            val originKey = origin?.lonDeg ?: -999.0
            if (lastStabilizerKey[0] != calibration.shiftEastM ||
                lastStabilizerKey[1] != calibration.shiftNorthM ||
                lastStabilizerKey[2] != originKey
            ) {
                lastStabilizerKey[0] = calibration.shiftEastM
                lastStabilizerKey[1] = calibration.shiftNorthM
                lastStabilizerKey[2] = originKey
                stabilizer.reset()
            }
            val now = android.os.SystemClock.elapsedRealtime()
            val rawAlt = rawAltM ?: Double.NaN
            if (origin != null && estimateEnu != null && estimateEnu[0].isFinite()) {
                // 世界系：冻结的是**相机平移量**，几何在世界里一动不动
                val se = stabilizer.pushEnu(
                    eastM = estimateEnu[0],
                    northM = estimateEnu[1],
                    upM = rawAlt,
                    speedMps = location.speedMps,
                    nowMillis = now
                )
                // 反算经纬度只为下游（地面高度、CSV、提示文案）继续可用；
                // 投影用的是上面的 ENU 原值，不走这条往返。
                val ll = GeoMath.offsetMeters(origin.lonDeg, origin.latDeg, se.eastM, se.northM)
                Pair(
                    StabilizedPosition(
                        latDeg = ll[1],
                        lonDeg = ll[0],
                        altM = se.upM,
                        frozen = se.frozen,
                        valid = se.valid
                    ),
                    se
                )
            } else {
                // 未设原点：与 v0.3.9 逐位相同（不看 estimateEnu，字段也原样）
                Pair(
                    stabilizer.push(
                        latDeg = estimate.latDeg,
                        lonDeg = estimate.lonDeg,
                        altM = rawAlt,
                        speedMps = location.speedMps,
                        nowMillis = now
                    ),
                    null
                )
            }
        }
        val stableFix = stable.first
        /** 世界系下的相机平移量；未设原点时为 `null`（投影退回相机基准）。 */
        val stableEnu = stable.second
        /** 交给投影的相机 ENU：天向用"稳定海拔 − 原点海拔"，原点缺高程时按 0。 */
        val cameraEnuM: DoubleArray? = remember(stableEnu, originAltM) {
            stableEnu?.let {
                doubleArrayOf(
                    it.eastM,
                    it.northM,
                    if (it.upM.isFinite()) it.upM - originAltM else 0.0
                )
            }
        }

        // ---- 任务 4 方案A：地面高度 2m 死区 + 走动才更新（vSite GnssHeightCorrector 口径）----
        // 民用 GPS 垂直误差 3~10m 且是跳变式的；每帧跟着走 = 环整体上下跳 3m。
        // 死区挡住"每帧跳"，限频挡住"一步一抖"；站着不动（Stay）完全不更新。
        val heightUpdater = remember { GroundHeightUpdater() }
        // 速度未知（`null`）时按"在走动"处理：死区 + 3s 限频已经挡住了抖动，
        // 反过来把"未知"当"站着"会让没有速度回报的机型永远更新不了地面高度。
        val walking = location.speedMps?.let {
            it >= GroundHeightUpdater.WALKING_SPEED_MPS
        } ?: true

        // 现场微调②：高度偏移在**地面假设**处消化（等价于地面平面整体下移/上移 offset 米）。
        val adjustedHandheldM = calibration.adjustedHandheldHeightM(cameraHeightM)

        // ---- 顶点高程判定（D2.5 第二包）----
        // 带顶点 z 的要素（design/survey）**跳过** GroundHeightUpdater：桥面高于地面，
        // 自动贴地会把 3D 线的 z 改写成地面，等于"导入成功但画成平的"。
        val hasVertexZ = shape.points.any { it.altitude != null }
        val rawCameraAltM = if (stableFix.hasAltitude) stableFix.altM else 0.0
        val groundAltMRaw = GroundPlane.groundElevationForArM(rawCameraAltM, adjustedHandheldM)
        val bridgeDatumAltM = bridgeDatum?.altitudeM?.takeIf { it.isFinite() }
        // 高度偏移必须显式传进去：标定过 bridgeDatumAltM 时基准是个常数，
        // 不带偏移的话高度旋钮对 3D 线**完全无效**（界面照常动、画面一动不动）。
        val groundDecision = remember(hasVertexZ, bridgeDatumAltM, groundAltMRaw, calibration.heightM) {
            ArGroundResolver.resolve(
                hasVertexZ = hasVertexZ,
                explicitDatumAltM = bridgeDatumAltM,
                groundAltM = groundAltMRaw,
                heightOffsetM = calibration.heightM
            )
        }
        val cameraAltM = if (groundDecision.useHeightUpdater && stableFix.hasAltitude) {
            heightUpdater.update(
                cameraAltM = stableFix.altM,
                walking = walking,
                nowMillis = android.os.SystemClock.elapsedRealtime()
            )
        } else {
            rawCameraAltM
        }

        // 冻结/跟随只在切换时打一条（不刷屏），现场据此判断"站着看读数"是否真的锁定
        LaunchedEffect(stableFix.frozen) {
            // v0.4.0：世界系那条必须单独打。它才是**投影真正用的**相机位置；
            // 上面那串经纬度是反算给下游（CSV / 地面高度）看的。
            // 两者若对不上，说明反算链路断了——现场靠这一行当场看出来。
            val enuText = stableEnu?.let {
                " 世界系=" + it.logText(stabilizer.enuLastRawJumpM) +
                    " 相机ENU=" + cameraEnuM?.joinToString(",") {
                        String.format(java.util.Locale.ROOT, "%.1f", it)
                    }
            } ?: " 世界系=未启用（无原点）"
            android.util.Log.i(
                "XC_Render",
                "定位稳定器：${stableFix.logText(stabilizer.lastRawJumpM)}$enuText" +
                    " 冻结=${stableFix.frozen} 走动=$walking" +
                    " 地面基准=${String.format(java.util.Locale.ROOT, "%.1f", cameraAltM)}m"
            )
        }

        // 现场微调①：朝向偏移在**构建位姿**这一处减掉。位姿是投影、视锥裁剪、
        // 角标读数的共同上游，改这里 = 三处同时一致，不会出现"环移走了但按原位剔除"。
        // ⚠️ 只减这一次（与磁偏角"只修正一次"同纪律），消费端不得再减。
        val adjustedAzimuthDeg = calibration.adjustedAzimuthDeg(smoothed.azimuthDeg)
        // 水平平移（v0.2.8 / P1-3）：在**构位姿**这一处把相机挪开，与朝向偏移同层。
        // 平移量是世界坐标（东/北），所以与手机怎么转无关——现场"把线推回去"之后掉头，
        // 线仍然贴在原来的位置上。
        val shiftedLonLat = remember(
            stableFix.lonDeg,
            stableFix.latDeg,
            calibration.shiftEastM,
            calibration.shiftNorthM,
            origin
        ) {
            // ⚠️ 原点已设定时**绝不能再加一次平移**：估计器内部已经用
            // `校正后测量 = 原始 + 平移` 算过，这里再加就是 2 倍（现场表现为
            // "推 1.5m 线走了 3m"，比不推更糟）。
            if (origin != null) {
                doubleArrayOf(stableFix.lonDeg, stableFix.latDeg)
            } else {
                calibration.shiftedLonLat(stableFix.lonDeg, stableFix.latDeg)
            }
        }
        val pose = remember(
            smoothed,
            shiftedLonLat,
            cameraAltM,
            calibration.headingDeg
        ) {
            CameraPose.fromDeviceOrientation(
                azimuthDeg = adjustedAzimuthDeg.toFloat(),
                pitchFromVerticalDeg = smoothed.pitchDeg.toFloat(),
                rollDeg = smoothed.rollDeg.toFloat(),
                lonDeg = shiftedLonLat[0],
                latDeg = shiftedLonLat[1],
                altM = cameraAltM
            )
        }

        // ---- 陀螺在线漂移校偏（D2.5 任务 2）----
        // 陀螺无磁，短时稳、长时漂（0.5~3°/min）。唯一外部绝对参考是行走时的 GNSS 轨迹航向。
        // 切段/闸门/中位数全在 GyroDriftTracker 里；这里只负责"每个定位点喂一次"和"够了就交出去"。
        // ⚠️ 喂样必须**按定位点**而不是按传感器帧：30Hz 喂进去等于把同一位置数成 30 倍距离。
        LaunchedEffect(stableFix, headingMode, gyroAligned) {
            if (headingMode != HeadingMode.GYRO || !gyroAligned) {
                driftTracker.reset()
                return@LaunchedEffect
            }
            val report = driftTracker.onSample(
                GyroDriftTracker.Sample(
                    latDeg = location.latitude,
                    lonDeg = location.longitude,
                    timeMillis = if (location.timeMillis > 0L) {
                        location.timeMillis
                    } else {
                        android.os.SystemClock.elapsedRealtime()
                    },
                    speedMps = location.speedMps ?: 0.0,
                    cameraHeadingDeg = adjustedAzimuthDeg.toDouble()
                )
            )
            if (report != null) {
                android.util.Log.i(
                    "XC_Render",
                    String.format(
                        java.util.Locale.ROOT,
                        "陀螺漂移段：解=%+.1f° 行走=%s 朝向=%.1f° 长=%.0fm 用时=%ds " +
                            "闸门=%s 累计合格段=%d",
                        report.driftDeg,
                        String.format(java.util.Locale.ROOT, "%.1f°", report.walkBearingDeg),
                        report.cameraHeadingDeg,
                        report.lengthM,
                        report.durationMillis / 1000,
                        report.rejectReason?.name ?: "通过",
                        driftTracker.acceptedSegments
                    )
                )
            }
            val correction = driftTracker.correctionDeg()
            if (correction != null && kotlin.math.abs(correction) >= GyroDriftTracker.MIN_APPLY_DEG) {
                android.util.Log.i(
                    "XC_Render",
                    String.format(
                        java.util.Locale.ROOT,
                        "陀螺漂移校偏：施加 %+.1f°（中位 %s°，合格段=%d）→ 基准修正后清零重算",
                        correction,
                        driftTracker.rawCorrectionDeg()?.let {
                            String.format(java.util.Locale.ROOT, "%+.1f", it)
                        } ?: "—",
                        driftTracker.acceptedSegments
                    )
                )
                onDriftCorrection(correction)
                // 必须清零：段里的 drift 是相对**旧基准**的，不清零会反复施加同一修正
                driftTracker.reset()
            }
        }

        // ---- 行走对齐（0.7.0 / V1.5-001）----
        // R5 根因的正面修复：此前**只有**「一键对齐（磁罗盘定基准）」和「已对齐后的漂移校偏」
        // 两条路会写 headingOffsetDeg——"走一段自动定基准"从来没接线，所以 GYRO 模式现场
        // 永远等不到对齐、gnss_heading_deg 永远空。
        // 分工与漂移校偏一致：检测器只算，写回由 ViewModel 决定（它才知道模式/是否已对齐）。
        val walkAligner = remember { WalkAlignmentDetector() }
        // 步行进度（米）：喂解时更新，供未对齐提示条显示"已走多少/还差多少"
        var walkProgressM by remember { mutableStateOf(0.0) }
        LaunchedEffect(stableFix, headingMode, gyroAligned) {
            if (headingMode != HeadingMode.GYRO || gyroAligned) {
                walkAligner.reset()
                return@LaunchedEffect
            }
            val gyroRaw = gyroRawDeg
            // 只有新的定位点才喂（30Hz 姿态帧会把同一位置数成 30 倍路程）
            val decision = walkAligner.onFix(
                WalkAlignmentDetector.Fix(
                    latDeg = location.latitude,
                    lonDeg = location.longitude,
                    timeMillis = if (location.timeMillis > 0L) {
                        location.timeMillis
                    } else {
                        android.os.SystemClock.elapsedRealtime()
                    },
                    speedMps = location.speedMps ?: 0.0,
                    courseDeg = location.bearingDegrees ?: Double.NaN,
                    accuracyM = location.accuracyMeters.toDouble()
                ),
                gyroRawDeg = gyroRaw
            )
            walkProgressM = walkAligner.currentPathM
            if (decision != null) {
                val committed = onWalkAligned(decision.offsetDeg, decision.gnssHeadingDeg)
                val text = String.format(
                    java.util.Locale.ROOT,
                    "对齐事件：来源=行走%s 偏移=%+.1f° GNSS轨迹航向=%.1f° 路程=%.1fm 解=%d 用时=%.0fs",
                    if (committed) "" else "（拒绝）",
                    decision.offsetDeg,
                    decision.gnssHeadingDeg,
                    decision.pathM,
                    decision.samples,
                    decision.durationMillis / 1000.0
                )
                android.util.Log.i("XC_Render", text)
                com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
                if (committed) {
                    // 成功信号复用 ⑥ 通道（大字在角标 + 振动 + 短提示音）：
                    // 现场戴手套看不到小字，"对齐成没成"必须听得到/摸得到
                    if (appContext != null) {
                        ThawSignalPlayer.fire(appContext)
                    }
                }
            }
        }

        val geoPoints = remember(shape, canRender) {
            if (!canRender) {
                emptyList()
            } else {
                shape.points.map {
                    GeoPoint(lonDeg = it.longitude, latDeg = it.latitude, altM = null)
                }
            }
        }

        // 带顶点 z 的要素：绝对高程 = 基准 + z（基准来自用户标定，未标定时是地面平面）
        val geoPoints3d = remember(shape, canRender, hasVertexZ, groundDecision) {
            if (!canRender || !hasVertexZ) {
                emptyList()
            } else {
                shape.points.map {
                    GeoPoint(
                        lonDeg = it.longitude,
                        latDeg = it.latitude,
                        altM = groundDecision.datumAltM + (it.altitude ?: 0.0)
                    )
                }
            }
        }

        // 传进 project 的是"有效机高"，所以 frame.handheldHeightM / groundAltM 都是
        // 调整后的真实生效值，日志不需要另算一遍。
        // v0.4.0：`origin` 与 `cameraEnuM` 进 key——换原点或相机平移量变化必须重投，
        // 否则画面会停在上一帧的世界系里（看着像"投影不跟手"）。
        val frame = remember(
            pose,
            intrinsics,
            geoPoints,
            geoPoints3d,
            shape.closed,
            adjustedHandheldM,
            groundDecision,
            origin,
            cameraEnuM
        ) {
            if (hasVertexZ) {
                SpotOverlayProjection.projectAbsolute(
                    ring = geoPoints3d,
                    pose = pose,
                    intrinsics = intrinsics,
                    groundAltM = groundDecision.datumAltM,
                    closed = shape.closed,
                    worldOrigin = origin,
                    cameraEnuM = cameraEnuM
                )
            } else {
                SpotOverlayProjection.project(
                    ring = geoPoints,
                    pose = pose,
                    intrinsics = intrinsics,
                    handheldHeightM = adjustedHandheldM,
                    closed = shape.closed,
                    worldOrigin = origin,
                    cameraEnuM = cameraEnuM
                )
            }
        }

        // ---- 投影多帧平均（D5）----
        // 只对**投影结果**做平均，投影数学一个字没动：静止时边界不抖，真转动/走动时
        // 由散布闸门立刻退化为直通（防拖影）。窗口随组合存活，换图斑由拓扑检查清窗。
        val averager = remember { ProjectionAverager() }
        val averaged = remember(frame, pose) {
            averager.push(frame, pose, location.accuracyMeters)
        }
        // 下游绘制与角标一律用平均后的帧；`frame` 只留给"投影本身是否裁空"的诊断。
        val drawFrame = averaged.frame

        val mapping = remember(viewWidth, viewHeight, intrinsics) {
            ViewMapping(
                viewWidth = viewWidth,
                viewHeight = viewHeight,
                imageWidth = intrinsics.imageWidth,
                imageHeight = intrinsics.imageHeight,
                // ⚠️ 必须是 0：内参已经是**竖直（屏幕）朝向**（见 CameraProfile），
                // 传感器安装角的 90° 在"选哪条边当宽"那一步就消化掉了。
                // 这里若再传 sensorOrientation，画面会整体错 90°（图斑变成一条竖线）。
                rotationDegrees = 0
            )
        }

        // 每条路径单独映射：线要素可能被视锥切成多段，合成一条会把段间断开处连起来
        // （表现为画面里凭空多出一条横穿视口的斜线）。
        val viewPaths = remember(drawFrame, mapping) {
            drawFrame.paths.map { strip -> strip.map { mapping.toView(it) } }
        }
        // 诊断用扁平顶点表：只服务包围盒与「视锥内顶点数」，顺序无语义
        val viewPoints = remember(viewPaths) { viewPaths.flatten() }

        // ---- 世界原点 / 锚点标记（v0.3.4 渲染批）----
        // 为什么必须单独投影：`drawFrame.paths` 是**选中图斑**的路径，与原点/锚点无关。
        // 此前这两者只进面板（「原点✓」「锚点✓」），画布上一个像素都没画——
        // 花坛与桥上两次"打了原点看不到"都是这个原因，不是投影算错、也不是被遮挡。
        //
        // 投影口径与图斑一致（落地面平面），但**不裁剪**：视锥外要给出边缘指示，
        // 否则"看不到"依旧无解（用户不知道该往哪转）。
        val markers = remember(origin, anchor, pose, intrinsics, adjustedHandheldM, cameraEnuM) {
            // 组装走 ArMarkerProjection.buildMarkers（纯函数）：这样「持久化恢复的原点
            // 能不能进到投影」这条链在 JVM 单测里就钉住了，不用等到现场才发现断链。
            val list = ArMarkerProjection.buildMarkers(origin, anchor)
            if (list.isEmpty()) {
                emptyList()
            } else {
                ArMarkerProjection.project(
                    markers = list,
                    pose = pose,
                    intrinsics = intrinsics,
                    handheldHeightM = adjustedHandheldM,
                    // v0.4.0：标记与图斑必须同一个世界系，否则"原点✓ 画在圈外 3m"
                    worldOrigin = origin,
                    cameraEnuM = cameraEnuM
                )
            }
        }

        // ---- 标记渲染自证日志（v0.3.4，外业验收用）----
        // 现场"看不到圆点"至少有三种完全不同的原因，必须能分开，否则每次外业只能靠猜：
        //   ① 没有标记 —— 原点/锚点都为 null（日志里根本不出现这一行）
        //   ② 在视锥外 —— 只画了贴边三角（inView=false + 方位「正后/左35°」）
        //   ③ 画了但被面板/手势区盖住（inView=true + 屏幕坐标落在 UI 覆盖区）
        // 去重口径：距离取整到 2m、偏角取整到 5°——静止时不刷屏，走动时也远低于 1Hz。
        val lastMarkerKey = remember { arrayOfNulls<String>(1) }
        LaunchedEffect(markers) {
            if (markers.isEmpty()) return@LaunchedEffect
            val key = markers.joinToString("|") {
                "${it.kind}:${it.inView}:${(it.distanceM / 2).toInt()}:${(it.relativeDeg / 5).toInt()}"
            }
            if (lastMarkerKey[0] == key) return@LaunchedEffect
            lastMarkerKey[0] = key
            val line = markers.joinToString("  ") { m ->
                val name = if (m.kind == ArMarkerKind.ORIGIN) "原点" else "锚点"
                "$name=${if (m.inView) "视锥内" else "视锥外"}" +
                    " 距离=${ArMarkerProjection.distanceText(m.distanceM)}" +
                    " 方位=${ArMarkerProjection.directionText(m.relativeDeg, m.distanceM)}" +
                    " 屏幕=(${m.u.toInt()},${m.v.toInt()})"
            }
            com.example.xiaofucamera.core.log.RenderKeyLog.i("标记渲染：$line")
        }

        // 每次拧动立即回一条日志（不等 2s 周期日志）：现场"按了没反应"和"按了但几何没动"
        // 是两种完全不同的故障，必须能分开。首次组合也会打一条（全 0），
        // 正好是「重启后偏移归零」的日志证据 —— 不需要人再去看界面。
        //
        // 「落位航向基准：引用/未引用」**按值变化打，不是只打一次**（12-05 任务 1 修正）。
        // 原实现用一次性布尔置位，一旦首帧偏移还是 0（启动恢复晚于首帧）就先打了
        // 「未引用 0.0°」并永久沉默；之后恢复生效了也不再打，现场据此会误判成
        // "管线没吃到修正"。改成"记上次打过的值，变了就再打一条"，
        // 恢复 / 应用 / 归零三种时刻都能看到真实基准。
        val lastBasisDeg = remember { doubleArrayOf(Double.NaN) }
        LaunchedEffect(calibration.headingDeg, cameraAltM, calibration.shiftEastM, calibration.shiftNorthM) {
            android.util.Log.i(
                "XC_Render",
                "校准偏移：${calibration.headingLog(smoothed.azimuthDeg)} " +
                    calibration.heightLog(cameraAltM) + " " + calibration.shiftLog()
            )
            if (lastBasisDeg[0] != calibration.headingDeg) {
                lastBasisDeg[0] = calibration.headingDeg
                val rawAzi = String.format(java.util.Locale.ROOT, "%.1f", smoothed.azimuthDeg)
                val effAzi = String.format(java.util.Locale.ROOT, "%.1f", adjustedAzimuthDeg)
                android.util.Log.i(
                    "XC_Render",
                    if (calibration.headingDeg == 0.0) {
                        "落位航向基准：未引用修正（0.0°，按原始 $rawAzi° 投影）"
                    } else {
                        "落位航向基准：引用修正 ${calibration.headingDisplay()}" +
                            "（原始 $rawAzi° → 生效 $effAzi°）"
                    }
                )
            }
        }

        // ---- 调试叠加层开关（任务 5.5）：地平线 + 线方向消失点 ----
        // 现场一键分辨"水平方向失配（朝向）"与"垂直方向失配（俯仰/高度）"：
        // 线指向消失点但消失点高度不对 → 俯仰/高度；线不指向消失点 → 朝向。
        var showDiagnostics by remember { mutableStateOf(false) }

        // ---- CSV 同步日志（任务 2 调试要求：四路朝向 + 姿态 + 补偿值）----
        val syncLogger = remember { ArSyncLogger(context) }
        // v0.5.0：TestMode 的 `test_event` 打标走 CSV 的 note/session 两列——
        // ⛔ 不给 CSV 加列：33 列是既有脚本的契约，为脚手架破契约不划算。
        // 注册在组合期、离开时注销：否则退出 AR 页后回调还指向已销毁的 logger。
        androidx.compose.runtime.DisposableEffect(Unit) {
            TestModeRecorder.attachCsvMarker { note, session ->
                syncLogger.log(
                    ArSyncCsv.Sample(
                        timeIso = ArSyncLogger.isoTime(System.currentTimeMillis()),
                        note = note,
                        session = session
                    ),
                    nowMillis = System.currentTimeMillis(),
                    force = true
                )
            }
            onDispose { TestModeRecorder.attachCsvMarker(null) }
        }
        // v0.4.1（P2）：状态栏两段的文案**只在这里算一次**，显示与 CSV 用同一份字符串。
        // ⛔ 不许在角标里再算一遍：那会变成"界面写了什么"与"CSV 记了什么"两个来源，
        // 一旦其中一处改了措辞，验收时又只能靠截图对账。
        val originStatusText = originReadiness.originStatusText(originProgress)
        val locationStatusText = originReadiness.locationStatusText()
        // ---- v0.5.5（⑦ 出锥 / R6）：可见性**逐帧**观察，不再用 LaunchedEffect(isVisible) ----
        //
        // 旧写法两个坑（12-10 16:58 段实测 toggles=2 但两条都是"出现"）：
        // ① 首次观察被当成一次切换（`lastRingVisible` 初值 null，段一开头就垫一条假的）；
        // ② 以 isVisible 为 key，同一帧内的「出现→出锥→出现」被合成只剩最后那个值。
        // 现在：切帧观察 + 首次只建基线 + 每个变化都发（见 RingVisibilityTrace）。
        // ⛔ 日志要用的两个值走 rememberUpdatedState：`remember` 只建一次，
        // 直接捕获 drawFrame 会永远打印创建那一刻的"最近距离/段数"。
        val ringLogCtx by androidx.compose.runtime.rememberUpdatedState(
            (drawFrame.nearestDistanceM?.toInt()?.toString() ?: "-") to viewPoints.size
        )
        val ringTrace = remember {
            com.example.xiaofucamera.core.test.RingVisibilityTrace { visible, az, at ->
                TestModeRecorder.onMark(TestMark.RingToggle(visible, az, at))
                val text = String.format(
                    java.util.Locale.ROOT,
                    "环可见性=%s 方位=%.0f° 最近=%s米 段数=%d",
                    if (visible) "出现" else "出锥",
                    az,
                    ringLogCtx.first,
                    ringLogCtx.second
                )
                android.util.Log.i("XC_Render", text)
                com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
            }
        }
        LaunchedEffect(smoothed, calibration.headingDeg, headingMode, gyroAligned, originStatusText, locationStatusText, drawFrame.isVisible) {
            val nowMs = System.currentTimeMillis()
            // 磁力计：不分模式恒记（它在相机页始终是活的）
            val mag = compassAzimuthDeg
            // 陀螺绝对航向：**不分模式恒记**（v0.2.6 / P0-3）。旧实现只在"陀螺模式且已对齐"
            // 时写，磁模式下那一列 100% 为空，等于把"两路对照"这条设计意图作废。
            // 0.6.2（R5 根因注）：本列**有值的条件 = 陀螺已对齐**（gyroOffsetDeg 非 null，
            // ArSpotOverlay:~310）；未对齐时 gyroAbsoluteDeg=NaN → CSV 空格。12-10/12-11 两趟
            // 全天 mode=MAGNETIC、对齐事件零次 → 0/8681 全空 = **预留未接通（对齐事件未发生）**，
            // 不是写入 bug——写入链由 gyro_raw_azimuth_deg（8505/8681 有值）证明是通的。
            val gyroAbs = gyroAbsoluteDeg
            // 同上（R5 根因注）：gnss_heading_deg 有值 = 发生过**行走对齐**（或其恢复）——
            // 只有 GameRotationSource 对齐路径赋值（GameRotationSource:119），其余恒 NaN → 空格。
            // 两趟外业没做过行走对齐 → 0 填充。**非 bug；未接通的是"对齐事件"这个数据源。**
            val gnssHeading = GameRotationSource.lastGnssHeadingDeg
            // v0.5.0（数据卫生⑫）：速度 >50m/s 是物理不可能值（坏解才会报 392.854）。
            // **不篡改数值**——分析侧要看到原始值才能判断"这是坏解"；
            // 用 note 列打一个标记，让脚本能一行过滤掉，同时不破 33 列的契约。
            val speedForCsv = estimate.gpsSpeedMps
            val speedNote = if (speedForCsv.isFinite() && speedForCsv > 50.0) "speed>50" else ""
            // 0.8.7（R44 G2）：降级帧在既有 note 列打标记（33 列契约不破；note 与
            // SESSION_START/END、TEST_* 无冲突），provider 一并写明；loc_status 原文同源。
            val degradedNote = if (location.degraded) {
                "degraded:${location.provider ?: FixSourcePolicy.PROVIDER_NETWORK}"
            } else {
                ""
            }
            val rowNote = listOf(speedNote, degradedNote)
                .filter { it.isNotEmpty() }
                .joinToString(" ")
            syncLogger.log(
                ArSyncCsv.Sample(
                    timeIso = ArSyncLogger.isoTime(nowMs),
                    note = rowNote,
                    magneticAzimuthDeg = mag,
                    gyroAzimuthDeg = gyroAbs,
                    gnssHeadingDeg = gnssHeading,
                    renderedHeadingDeg = pose.yawDeg,
                    pitchDeg = pose.pitchDeg,
                    rollDeg = pose.rollDeg,
                    headingOffsetDeg = calibration.headingDeg,
                    mode = headingMode.name,
                    // 陀螺**原始**值（相对零点）：与磁力计相减就是"要对齐需要多少偏移"，
                    // 磁环境好不好的判据，任何模式下都算得出来
                    gyroRawAzimuthDeg = gyroRawDeg,
                    // 实时定位航向（不是"上次行走校准用的那个"）
                    gnssCourseDeg = location.bearingDegrees ?: Double.NaN,
                    heightOffsetM = calibration.heightM,
                    distanceM = drawFrame.nearestDistanceM ?: Double.NaN,
                    gnssAccuracyM = location.accuracyMeters.toDouble(),
                    // v0.2.7 / P0-2：坐标必须进 CSV。第 2 次上桥的核心争议
                    // "线左偏 1.5m 是 GPS 平移还是要素画歪"无法事后复核，
                    // 就是因为整份文件一列坐标都没有（只能靠截图底部的度分秒反推，
                    // 而那个字符串在两张截图里能差出 60m）。
                    lonDeg = location.longitude,
                    latDeg = location.latitude,
                    // v0.2.8 / P1-3：平移量留痕。坐标列是**原始 GPS**，这里才是实际
                    // 生效的相机位移——否则"这次线贴住了"是投影准还是人推的，分不清。
                    shiftEastM = calibration.shiftEastM,
                    shiftNorthM = calibration.shiftNorthM,
                    // v0.2.9 / 任务 7.5：把"GPS 说在哪 → 校正后在哪 → 最终画在哪"三档拆开
                    originLonDeg = origin?.lonDeg ?: Double.NaN,
                    originLatDeg = origin?.latDeg ?: Double.NaN,
                    correctedLonDeg = estimate.correctedLonDeg,
                    correctedLatDeg = estimate.correctedLatDeg,
                    finalLonDeg = estimate.lonDeg,
                    finalLatDeg = estimate.latDeg,
                    gateState = estimate.gate.display(),
                    positionSource = if (origin == null) "原始GPS" else {
                        if (lockMode == PositionLockMode.STAY) "锁线" else "原点估计"
                    },
                    residualM = estimate.residualM,
                    lockMode = lockMode.display(),
                    // v0.3.0 / 任务 7.5 裁决②：静止判定的**输入速度**（原始 GPS 差分）。
                    // 不是 location.speedMps（那是平台 doppler 速度，只喂 snap/EMA）。
                    // 两者故意分开记：现场"平台说 0.05、位置差分说 0.4"正是要看的证据。
                    speedMps = estimate.gpsSpeedMps,
                    // v0.4.1（P2）：状态栏两段原文——CSV 必须能逐秒回放"现场那一刻看到什么"。
                    originStatus = originStatusText,
                    locStatus = locationStatusText
                ),
                nowMillis = nowMs
            )
            // ---- v0.5.0：TestMode 取证（临时脚手架）----
            // 喂的是**判据需要的那一帧**：final（画面实际用的）、raw（芯片说的）、
            // 守卫状态与状态栏原文。⛔ 不在引导层里算这些——它拿不到 final。
            //
            // 限频在 `TestModeRecorder` 内部（墙钟 1Hz）：这里每帧都喂，
            // ⛔ 不要在这里按 `Location.time` 去重——芯片停摆时那个值不变，
            // 会把"停摆段"整段吃掉，而停摆恰恰是 P3 / P1 要测的场景。
            TestModeRecorder.onFrame(
                TestFrame(
                    wallMillis = nowMs,
                    fixTimeMillis = location.timeMillis,
                    rawLonDeg = location.longitude,
                    rawLatDeg = location.latitude,
                    finalLonDeg = estimate.lonDeg,
                    finalLatDeg = estimate.latDeg,
                    accuracyM = location.accuracyMeters.toDouble(),
                    speedMps = location.speedMps ?: Double.NaN,
                    gateState = estimate.gate.display(),
                    frozen = stableFix.frozen,
                    thawHold = thawDecision.hold,
                    thawJumpM = thawDecision.jumpM,
                    fixAgeMillis = originReadiness.fixAgeMillis,
                    locStatus = locationStatusText,
                    originStatus = originStatusText,
                    ringVisible = drawFrame.isVisible,
                    azimuthDeg = pose.yawDeg
                )
            )
            // ---- v0.5.5（⑦ 出锥 / R6）：可见性**逐帧**观察（在给出 TestFrame 的同一循环里）----
            // 旧写法是 `LaunchedEffect(isVisible)`，两个坑（12-10 16:58 段：
            // toggles=2 但两条都是"出现"）：① 首次观察被当成一次切换（初值 null → 段一开头
            // 先垫一条假的）；② 以 isVisible 为 key，同一帧内「出现→出锥→出现」被合成只剩
            // 最后那个值。现在与帧同一路采样、首次只建基线、每个变化都发。
            ringTrace.observe(drawFrame.isVisible, pose.yawDeg, nowMs)
        }

        // ---- 位置来源诊断（7.0 日志要求：每帧位置来源 + 使用的偏移量）----
        // 只在**状态变化**时打一条：1Hz 每帧刷屏会把真正有用的对齐/校准日志冲掉。
        // 逐帧的完整数据在 CSV 里（`position_source` / `gate_state` / `residual_m`）。
        val lastPositionKey = remember { arrayOfNulls<String>(1) }
        LaunchedEffect(estimate.gate, estimate.snap, lockMode, origin) {
            val key = "${estimate.gate}/${lockMode}/${origin != null}/${estimate.snap}"
            if (lastPositionKey[0] != key) {
                lastPositionKey[0] = key
                android.util.Log.i(
                    "XC_Render",
                    "位置来源：${if (origin == null) "原始GPS（未设原点）" else "原点估计"}" +
                        " ${ArPositionEstimator.logLine(estimate)}" +
                        " 平移=${calibration.shiftLog()}" +
                        (if (origin != null) " ${origin.logText()}" else "")
                )
            }
        }

        // 模式/对齐变化是"事件行"，必须立刻落盘（不等 1Hz 节流）
        LaunchedEffect(headingMode, gyroAligned) {
            val nowMs = System.currentTimeMillis()
            syncLogger.log(
                ArSyncCsv.Sample(
                    timeIso = ArSyncLogger.isoTime(nowMs),
                    renderedHeadingDeg = pose.yawDeg,
                    mode = headingMode.name,
                    note = "模式=$headingMode 已对齐=$gyroAligned",
                    // v0.4.1（P5）：事件行也带原点和状态栏两段。
                    //
                    // 原来这里**只有**角度与 note，origin/final 全空。事后扫 CSV 时，
                    // 每次进 AR 页的第一行都是一条"origin 为空"的记录，看起来像"进页瞬间
                    // 原点丢了"——12-09 的判读在这一点上花了整整一轮（10 次命中、
                    // 0 次用户可见）。它不是状态缺失，是**这一行本来就不写**。
                    // 现在如实写：这一行也是界面当时的真实状态。
                    originLonDeg = origin?.lonDeg ?: Double.NaN,
                    originLatDeg = origin?.latDeg ?: Double.NaN,
                    finalLonDeg = estimate.lonDeg,
                    finalLatDeg = estimate.latDeg,
                    positionSource = if (origin == null) "原始GPS" else {
                        if (lockMode == PositionLockMode.STAY) "锁线" else "原点估计"
                    },
                    originStatus = originStatusText,
                    locStatus = locationStatusText
                ),
                nowMillis = nowMs,
                force = true
            )
            android.util.Log.i(
                "XC_Render",
                "朝向模式：$headingMode 已对齐=$gyroAligned 日志=${syncLogger.currentPath()}"
            )
            // 运行日志里也留一条"AR 页进过"：CSV 是空的时，这是唯一能解释
            // "他到底开没开 AR 页"的证据（CSV 只在叠加层组合后才写）。
            com.example.xiaofucamera.core.log.FieldLog.write(
                "XC_Render",
                "AR 页进入：模式=$headingMode 已对齐=$gyroAligned " +
                    "图斑=${shape.points.size}点 顶点z=${shape.points.any { it.altitude != null }}"
            )
        }

        // ---- 现场诊断：环到底画在画面哪一块（2s 采样一次，避免每帧刷屏）----
        // 「看不到环」有四种截然不同的原因（环被视锥裁空 / 环在画面外 / 内参不可用 /
        // 无定位），只看屏幕只能猜到"没有"。这里把**投影结果**打出来，
        // 现场用 `adb logcat -s XC_Render` 一条就能定位是哪一种。
        // 裁空时额外算一次首个顶点的相机系坐标：z<0 = 在相机背后，
        // |y/z| 超 cy/fy = 越过上下锥面，|x/z| 超 cx/fx = 越过左右锥面。
        val frustumHint = remember(frame, viewPoints.size, origin, cameraEnuM) {
            if (frame.isVisible) {
                ""
            } else {
                runCatching {
                    val first = geoPoints.firstOrNull() ?: return@runCatching ""
                    // ⚠️ 必须与 frame 用**同一套世界系**：这里若还用相机基准，
                    // 诊断会说"在视锥内/外"，而画面是另一个结果——两条自证互相打脸
                    val projector = PinholeProjector(
                        pose = pose,
                        intrinsics = intrinsics,
                        groundAltM = frame.groundAltM,
                        worldOrigin = origin,
                        cameraEnuOverride = cameraEnuM
                    )
                    val cam = projector.toCameraSpace(
                        first.copy(altM = frame.groundAltM)
                    )
                    val z = cam[2]
                    "首点相机系 x=%.1f y=%.1f z=%.1f 横比=%.2f(限%.2f) 纵比=%.2f(限%.2f)"
                        .format(
                            cam[0], cam[1], z,
                            if (z != 0.0) cam[0] / z else Double.NaN,
                            intrinsics.cx / intrinsics.fx,
                            if (z != 0.0) cam[1] / z else Double.NaN,
                            intrinsics.cy / intrinsics.fy
                        )
                }.getOrNull().orEmpty()
            }
        }
        val lastArLogAt = remember { longArrayOf(0L) }
        SideEffect {
            val nowMs = SystemClock.elapsedRealtime()
            if (nowMs - lastArLogAt[0] < 2_000L) return@SideEffect
            lastArLogAt[0] = nowMs
            // 偏移非 0 时把「原始 vs 调整后」贴到周期日志尾部：现场判读"环偏了没有"
            // 时，一条 logcat 就能对上当时的角度，不用同时截屏 + 记时间。
            val calText = if (calibration.isZero) {
                ""
            } else {
                " | " + calibration.headingLog(smoothed.azimuthDeg) + " " +
                    calibration.heightLog(cameraAltM) + " " + calibration.shiftLog()
            }
            // 平均器状态：现场"边界为什么还在抖"与"为什么有点拖"都靠这一项区分——
            // WARMING = 还没攒够帧；AVERAGED = 正在平均；BYPASS_* = 已退化为直通。
            val avgText = " | 平均=${averaged.status.name} n=${averaged.frameCount}" +
                " 散布=%.1f°/%.0fcm".format(averaged.spreadDeg, averaged.spreadCm)
            if (!drawFrame.isVisible) {
                // v0.3.9：出锥必须留下"段数=0"这一条（12-08 晚裁定给定格式）。
                // 与下面那条的区别：这条说"切完一段都没有"，下面那条说"投影为什么是空的"
                // （视锥内顶点数 / 位姿 / 高程 / 平均器状态），两条一起才能判读
                // "是几何不在视野"还是"在视野但被裁光"。同样 2s 节流，不会淹掉日志。
                //
                // 相对角在这里现算而不复用 spotEdgeHint：那个值定义在 Canvas 之前、
                // 本 SideEffect 之后，跨位置引用会变成"用到下一段才初始化的变量"。
                val relText = drawFrame.nearestBearingDeg?.let { bearing ->
                    String.format(
                        java.util.Locale.ROOT,
                        "%+d",
                        normalizeSignedDeg(bearing - pose.yawDeg).toInt()
                    )
                } ?: "-"
                com.example.xiaofucamera.core.log.RenderKeyLog.i(
                    "图斑渲染：段数=0 最近=${drawFrame.nearestDistanceM?.toInt() ?: "-"}米" +
                        " 方位=${drawFrame.nearestBearingDeg?.toInt() ?: "-"} 相对=$relText"
                )
                com.example.xiaofucamera.core.log.RenderKeyLog.i(
                    "AR 环投影：视锥内顶点=${viewPoints.size}（环被裁空或全在相机背后）" +
                        " nearest=${drawFrame.nearestDistanceM?.toInt() ?: "-"}m" +
                        " 方=${pose.yawDeg.toInt()}° 俯=${pose.pitchDeg.toInt()}°" +
                        " 滚=${pose.rollDeg.toInt()}° $frustumHint$avgText$calText"
                )
                return@SideEffect
            }
            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxX = -Float.MAX_VALUE
            var maxY = -Float.MAX_VALUE
            var inView = 0
            viewPoints.forEach { (x, y) ->
                if (x < minX) minX = x
                if (y < minY) minY = y
                if (x > maxX) maxX = x
                if (y > maxY) maxY = y
                if (x >= 0f && y >= 0f && x <= viewWidth && y <= viewHeight) inView++
            }
            // 现象③（现场：环高度略高）：贴面导出（clampToGround，无顶点海拔）时，
            // 环画在「相机海拔 −1.5m」的水平面上——手持高度比 1.5m 高、地面有起伏时
            // 就会整体偏高。这里把三个量打出来供现场记录，**不做行为改动**：
            //   C 组判据 = 环相对高度偏差，决定 HUD 是否要降级/加提示。
            val ringAlts = shape.points.mapNotNull { it.altitude }
            val altText = if (ringAlts.isEmpty()) {
                "无顶点海拔（贴面/平面假设）"
            } else {
                "顶点海拔 %.1f~%.1fm".format(ringAlts.min(), ringAlts.max())
            }
            com.example.xiaofucamera.core.log.RenderKeyLog.i(
                "AR 环投影：视锥内顶点=${viewPoints.size} 画面内=$inView" +
                    " 包围盒=(${minX.toInt()},${minY.toInt()})-(${maxX.toInt()},${maxY.toInt()})" +
                    " 画布=${viewWidth}x${viewHeight}" +
                    " nearest=${drawFrame.nearestDistanceM?.toInt() ?: "-"}m" +
                    " 方=${pose.yawDeg.toInt()}° 俯=${pose.pitchDeg.toInt()}°" +
                    " 滚=${pose.rollDeg.toInt()}°" +
                    " | 相机海拔=%.1fm 地面假设=%.1fm 环相对高度=%.1fm $altText".format(
                        cameraAltM, drawFrame.groundAltM, cameraAltM - drawFrame.groundAltM
                    ) + " 远裁剪=${PinholeProjector.DEFAULT_FAR_METERS.toInt()}m" +
                        " 高程=${groundDecision.source}" + avgText + calText
            )
        }

        // ---- 消失点诊断（任务 5.5）----
        // 线要素取首末两端定方向；面要素取首末顶点（外环的最后一点通常等于首点，
        // 会退化 → 那时 bearing 为 null，只画地平线）。
        val diagnostics = remember(showDiagnostics, pose, intrinsics, shape) {
            if (!showDiagnostics) {
                null
            } else {
                val horizon = VanishingPoint.horizonV(pose.pitchDeg, intrinsics)
                val bearing = if (shape.points.size >= 2) {
                    VanishingPoint.bearingOfSegment(
                        shape.points.first().longitude,
                        shape.points.first().latitude,
                        shape.points.last().longitude,
                        shape.points.last().latitude
                    )
                } else {
                    null
                }
                val vp = bearing?.let {
                    VanishingPoint.ofBearing(
                        VanishingPoint.nearestDirection(it, pose),
                        pose,
                        intrinsics
                    )
                }
                ArDiagnostics(horizonV = horizon, lineBearingDeg = bearing, vanishingPoint = vp)
            }
        }

        // 标记文字（原点/锚点 + 距离）用的测量器：Canvas 里没有 Text 组件，
        // 只能走 drawText。测量器随组合存活，不每帧新建。
        val markerTextMeasurer = androidx.compose.ui.text.rememberTextMeasurer()

        // ---- 图斑出锥贴边指示（v0.3.9，12-08 晚裁定）----
        //
        // 段数=0 时画布上**一个像素都不画**，现场只能看到"线没了"，无法区分三种情况：
        // 没选中图斑 / 线在自己身后 / 线被近平面裁掉（背对时全部顶点 z<0.2）。
        // 12-08 已核实这不是渲染缺陷（6 面裁剪 + Canvas 无 z-buffer，出锥即全裁），
        // 但"看不见又不知道为什么"本身是缺陷，所以补这一层：
        // 用 already 算好的 `nearestBearingDeg` 把"不知道往哪转"变成"往右 41°"。
        val spotEdgeHint = remember(drawFrame, viewPaths, pose) {
            if (viewPaths.isNotEmpty()) {
                null
            } else {
                val bearing = drawFrame.nearestBearingDeg
                if (bearing == null || !bearing.isFinite()) {
                    null
                } else {
                    SpotEdgeHint(
                        bearingDeg = bearing,
                        relDeg = normalizeSignedDeg(bearing - pose.yawDeg),
                        distanceM = drawFrame.nearestDistanceM ?: Double.NaN,
                        label = spotLabel
                    )
                }
            }
        }

        Canvas(Modifier.fillMaxSize()) {
            // 诊断层先画（不依赖环是否可见）：地平线 + 线方向消失点
            diagnostics?.let { d ->
                if (d.horizonV.isFinite()) {
                    val left = mapping.toView(0.0, d.horizonV)
                    val right = mapping.toView(intrinsics.imageWidth.toDouble(), d.horizonV)
                    drawLine(
                        color = DIAG_COLOR,
                        start = Offset(left.first, left.second),
                        end = Offset(right.first, right.second),
                        strokeWidth = 2f
                    )
                }
                d.vanishingPoint?.let { vp ->
                    val p = mapping.toView(vp.u, vp.v)
                    val center = Offset(p.first, p.second)
                    drawCircle(color = DIAG_COLOR, radius = 9f, center = center, style = Stroke(2f))
                    drawCircle(color = Color.White, radius = 2f, center = center)
                }
            }
            // 颜色：**与地图页选中态同源**（v0.2.7 修正）。
            // 原来这里取图层符号色，造成"同一根 KML 线在 2D 是品红、在实景里是咖啡色"。
            // AR 只画当前选中的要素，对应 2D 的选中态，所以描边恒为选中色；
            // 取色由 ViewModel 统一给出（SymbolResolver.arRingColors），此处只兜底。
            val strokeColor = ringColors?.let { Color(it.strokeArgb) } ?: AR_RING_COLOR
            // ---- 段数=0：画贴边指示，而不是静默 return（v0.3.9）----
            // 这里原来只有一句 `return@Canvas`：现场看到的是"线突然没了"，
            // 而"没了"有三种原因（没选中/在身后/被近平面裁掉），肉眼无法区分。
            if (!drawFrame.isVisible) {
                spotEdgeHint?.let { hint ->
                    val halfFov = intrinsics.horizontalFovDeg / 2.0
                    val cx = size.width / 2f
                    // ⛔ 原来是 `size.height - 64f`：底部快门栏约 138dp，指示被**完全盖住**
                    // （12-10 第二趟取证：功能一直在跑、全天 870 次切换，人却一次没看见）。
                    // 现在抬到快门栏上方 16dp；文字改画在三角**上面**——
                    // 三角下沿本来就贴着栏顶，再往下写就又钻回去了。
                    val bottomBarPx = 138.dp.toPx()
                    val cy = (size.height - bottomBarPx - 16.dp.toPx())
                        .coerceAtLeast(24.dp.toPx())
                    val towardRight = hint.relDeg >= 0.0
                    val triR = 13f
                    val back = if (towardRight) -triR * 0.5f else triR * 0.5f
                    val tip = if (towardRight) triR else -triR
                    // 底衬：强光下白色文字会糊在天空/地面上，先压一层黑
                    drawCircle(color = Color(0xCC000000), radius = 17f, center = Offset(cx, cy))
                    val tri = Path().apply {
                        moveTo(cx + tip, cy)
                        lineTo(cx + back, cy - triR * 0.9f)
                        lineTo(cx + back, cy + triR * 0.9f)
                        close()
                    }
                    drawPath(tri, strokeColor)
                    drawPath(tri, Color.White, style = Stroke(width = 1.2f))

                    val distText = if (hint.distanceM.isFinite()) {
                        String.format(java.util.Locale.ROOT, "%.0fm", hint.distanceM)
                    } else {
                        "距离未知"
                    }
                    val relAbs = kotlin.math.abs(hint.relDeg)
                    val dirText = when {
                        relAbs <= halfFov -> "正前方"
                        relAbs > 150.0 -> if (towardRight) "身后偏右" else "身后偏左"
                        towardRight -> String.format(java.util.Locale.ROOT, "往右转 %.0f°", relAbs)
                        else -> String.format(java.util.Locale.ROOT, "往左转 %.0f°", relAbs)
                    }
                    // 0.6.3（⑨）：格式化抽到 [SpotEdgeHintFormatter]（纯函数 + 单测）。
                    // 旧模板 `图斑 %d° · %s · %s` 的第一个槽位自 v0.3.9 起就是方位角——
                    // 编号从未接线（⑧）。label == null 时 Formatter 逐位回退旧格式。
                    val label = SpotEdgeHintFormatter.format(
                        label = hint.label,
                        bearingDeg = hint.bearingDeg.toInt(),
                        distText = distText,
                        dirText = dirText
                    )
                    val layout = markerTextMeasurer.measure(
                        text = androidx.compose.ui.text.AnnotatedString(label),
                        style = androidx.compose.ui.text.TextStyle(
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                        )
                    )
                    val labelX = (size.width - layout.size.width) / 2f
                    // 文字放在三角上方：三角贴着快门栏顶，往下写必然被栏压住。
                    val labelY = (cy - 26.dp.toPx() - layout.size.height).coerceAtLeast(0f)
                    drawRect(
                        color = Color(0x99000000),
                        topLeft = Offset(labelX - 4f, labelY - 2f),
                        size = androidx.compose.ui.geometry.Size(
                            layout.size.width + 8f,
                            layout.size.height + 4f
                        )
                    )
                    drawText(layout, topLeft = Offset(labelX, labelY))
                }
                return@Canvas
            }
            // ⛔ 只描边、不填充（AR 线形态修正，2026-12-04 批复）。
            // 原实现是「半透明填充 + 描边」，实地看是一块色面糊在地面上：大图斑在
            // 低视角下几乎盖满画面，地块里的树/垄/界桩全被压暗，反而看不清边界在哪。
            // AR 的职责是"指边界"不是"涂地块"——所以面也只画轮廓，与地图页图斑边框
            // 同一口径（地图上是线，实景里也是线）。
            // 描边压到不透明：AR 是安全相关提示，半透明线在强光下几乎看不见。
            val stroke = Stroke(width = AR_RING_STROKE_DP.dp.toPx())
            viewPaths.forEach { strip ->
                if (strip.size < 2) return@forEach
                val path = Path().apply {
                    moveTo(strip[0].first, strip[0].second)
                    for (i in 1 until strip.size) {
                        lineTo(strip[i].first, strip[i].second)
                    }
                    // 只有闭合形态才收口。线要素（closed=false）收口会凭空多出一条
                    // 从末点直连首点的假边——横穿画面，比不画更容易误导现场。
                    if (shape.closed) close()
                }
                drawPath(path, strokeColor.copy(alpha = 1f), style = stroke)
            }

            // ---- V1.5-004 / P0-1 + P0-3：冻结虚线记号 + ±N m 不确定度标注 ----
            // P0-3：三档（≤3m 绿 / 3~8m 黄 / >8m 灰，解龄超限降一档，冻结直接灰）+
            // 数字 `±N m` 同时上屏——"这根线现在可信到什么程度"必须是**当场可读**的，
            // 不能靠事后翻 CSV。颜色与角标同一份 [displayThresholds]（Q8：三档只分级
            // 可信度，不砍可见性——可见性底线由 DisplayQualityGate 单独兜底）。
            // P0-1：冻结态与"精度差"同为灰色系 → 描边改**虚线**（12-15 评审补充：
            // 远距/弱光下"冻结"与"精度差"必须可分辨）。
            val fixAgeMs = originReadiness.fixAgeMillis
            val frozenNow = thawDecision.hold
            val confLevel = displayThresholds.levelFor(
                accuracyM = location.accuracyMeters.toDouble(),
                fixAgeMillis = fixAgeMs,
                frozen = frozenNow
            )
            val confColor = when (confLevel) {
                ConfidenceLevel.GOOD -> Color(0xFF7CFFB2)
                ConfidenceLevel.FAIR -> Color(0xFFFFD54F)
                ConfidenceLevel.POOR -> Color(0xFFB0B0B0)
            }
            if (frozenNow) {
                val dash = androidx.compose.ui.graphics.PathEffect.dashPathEffect(
                    floatArrayOf(14f, 10f)
                )
                viewPaths.forEach { strip ->
                    if (strip.size < 2) return@forEach
                    val path = Path().apply {
                        moveTo(strip[0].first, strip[0].second)
                        for (i in 1 until strip.size) lineTo(strip[i].first, strip[i].second)
                        if (shape.closed) close()
                    }
                    drawPath(path, Color(0xFFB0B0B0), style = Stroke(width = AR_RING_STROKE_DP.dp.toPx(), pathEffect = dash))
                }
            }
            // ±N m 标注：画在图斑包围盒上方（黑底 + 档位色文字；位置避让顶部角标）
            if (viewPaths.isNotEmpty()) {
                val accText = if (location.accuracyMeters > 0f) {
                    String.format(java.util.Locale.ROOT, "±%.0fm", location.accuracyMeters)
                } else {
                    "精度未知"
                }
                val suffix = when {
                    frozenNow -> " · 冻结中"
                    displayThresholds.ageExceeded(fixAgeMs) -> " · 解龄超限"
                    else -> ""
                }
                val accLabel = accText + suffix
                val bboxLeft = viewPaths.minOf { s -> s.minOf { it.first } }
                val bboxTop = viewPaths.minOf { s -> s.minOf { it.second } }
                val accLayout = markerTextMeasurer.measure(
                    text = androidx.compose.ui.text.AnnotatedString(accLabel),
                    style = androidx.compose.ui.text.TextStyle(
                        color = confColor,
                        fontSize = 10.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                    )
                )
                val accX = (bboxLeft.toFloat() - accLayout.size.width / 2f)
                    .coerceIn(4f, size.width - accLayout.size.width - 4f)
                val accY = (bboxTop.toFloat() - accLayout.size.height - 6f)
                    .coerceAtLeast(60.dp.toPx())   // 让开顶部角标行
                drawRect(
                    color = Color(0x99000000),
                    topLeft = Offset(accX - 4f, accY - 2f),
                    size = androidx.compose.ui.geometry.Size(
                        accLayout.size.width + 8f,
                        accLayout.size.height + 4f
                    )
                )
                drawText(accLayout, topLeft = Offset(accX, accY))
            }

            // ---- 世界原点 / 锚点标记（v0.3.4 渲染批）----
            // 画在环之后：标记是"我自己打的点"，被几何盖住就失去意义。
            // 远的先画、近的压上（原点与锚点常常重合，顺序不定会闪）。
            ArMarkerProjection.drawOrder(markers).forEach { m ->
                val mapped = mapping.toView(m.u.toDouble(), m.v.toDouble())
                val cx = mapped.first
                val cy = mapped.second
                // 留 80px 余量：标签在点上方，完全出界的就没必要画
                if (cx < -80f || cy < -80f ||
                    cx > size.width + 80f || cy > size.height + 80f
                ) {
                    return@forEach
                }
                val isOrigin = m.kind == ArMarkerKind.ORIGIN
                val tint = if (isOrigin) MARKER_ORIGIN_COLOR else MARKER_ANCHOR_COLOR
                val center = Offset(cx, cy)
                if (m.inView) {
                    // 地面落点：淡光晕（大范围一眼看到）+ 深色底 + 实心圆 + 白描边
                    // （浅色地面上白描边定形、深色地面上深底衬反差，两种地面都可见）
                    drawCircle(color = tint.copy(alpha = 0.22f), radius = 14f, center = center)
                    drawCircle(color = Color(0xCC000000), radius = 8f, center = center)
                    drawCircle(color = tint, radius = 6f, center = center)
                    drawCircle(
                        color = Color.White,
                        radius = 6f,
                        center = center,
                        style = Stroke(width = 1.5f)
                    )
                    // 十字准线：圆点中心常被指尖/阴影挡住，4 根短线把"精确落点"钉出来
                    val tick = 13f
                    drawLine(Color.White, Offset(cx - tick, cy), Offset(cx - 9f, cy), 1.5f)
                    drawLine(Color.White, Offset(cx + 9f, cy), Offset(cx + tick, cy), 1.5f)
                    drawLine(Color.White, Offset(cx, cy - tick), Offset(cx, cy - 9f), 1.5f)
                    drawLine(Color.White, Offset(cx, cy + 9f), Offset(cx, cy + tick), 1.5f)
                } else {
                    // 视锥外：贴边三角指向目标方位（尖端朝画面外）
                    // 没有这一层，用户只知道"看不到"，不知道"往哪转"。
                    val dx = cx - size.width / 2f
                    val dy = cy - size.height / 2f
                    val len = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
                    val ux = dx / len
                    val uy = dy / len
                    val tip = Offset(cx + ux * 11f, cy + uy * 11f)
                    val left = Offset(cx - uy * 8f - ux * 5f, cy + ux * 8f - uy * 5f)
                    val right = Offset(cx + uy * 8f - ux * 5f, cy - ux * 8f - uy * 5f)
                    val tri = Path().apply {
                        moveTo(tip.x, tip.y)
                        lineTo(left.x, left.y)
                        lineTo(right.x, right.y)
                        close()
                    }
                    drawPath(tri, tint.copy(alpha = 0.9f))
                    drawPath(tri, Color.White, style = Stroke(width = 1.2f))
                    drawCircle(color = Color(0xCC000000), radius = 4f, center = center)
                    drawCircle(color = tint, radius = 2.5f, center = center)
                }
                // 标签：名称 + 距离（视锥外再加"往哪转"）
                val name = if (isOrigin) "原点" else "锚点"
                val dist = ArMarkerProjection.distanceText(m.distanceM)
                val label = if (m.inView) {
                    "$name $dist"
                } else {
                    "$name ${ArMarkerProjection.directionText(m.relativeDeg, m.distanceM)} $dist"
                }
                val layout = markerTextMeasurer.measure(
                    text = androidx.compose.ui.text.AnnotatedString(label),
                    style = androidx.compose.ui.text.TextStyle(
                        color = Color.White,
                        fontSize = 9.sp,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium
                    )
                )
                val labelX = (cx - layout.size.width / 2f)
                    .coerceIn(2f, (size.width - layout.size.width - 2f).coerceAtLeast(2f))
                // 视锥内的点标签放上方；边缘点标签朝画面内侧推，避免贴边被裁
                val labelY = if (m.inView) {
                    cy - layout.size.height - 16f
                } else if (cy > size.height / 2f) {
                    cy - layout.size.height - 16f
                } else {
                    cy + 16f
                }
                drawRect(
                    color = Color(0x99000000),
                    topLeft = Offset(labelX - 3f, labelY - 1f),
                    size = androidx.compose.ui.geometry.Size(
                        layout.size.width + 6f,
                        layout.size.height + 2f
                    )
                )
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(labelX, labelY)
                )            }
        }

        // 乙′（12-14 / R12）：把"真的去设原点"抽成一处。
        //
        // 红态多一层质量确认，但**确认之后必须与普通路径走完全同一段代码**
        // （覆盖确认 / 日志 / TestMark 一字不差）——否则红态就成了"另一条设原点的路"，
        // R9 的"重设不降标准"当场失效（判定链没变，但入口分叉了）。
        val commitSetOrigin: () -> Unit = {
            if (origin != null) {
                showOriginOverwriteConfirm = true
                // v0.5.0（TestMode ②）：弹窗出现本身要留痕——否则"弹没弹过"只能靠人回忆
                // v0.5.2：这条同时是 dialogLagMs 的计时起点，所以必须是**按下那一刻**
                originOverwriteShownAtMillis = System.currentTimeMillis()
                TestModeRecorder.onMark(TestMark.DialogShown(originOverwriteShownAtMillis))
                val text = "重设原点弹窗：出现（已有原点，等选「重设」/「取消」）"
                android.util.Log.i("XC_Render", text)
                com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
            } else {
                onSetOrigin()
            }
        }

        ArStatusBadge(
            frame = drawFrame,
            accuracyMeters = location.accuracyMeters,
            // V1.5-004 / P0-3：三档阈值与 ±N m 标注同一份配置、同一结论（⛔ 角标不得
            // 自带一份数值——否则会出现"角标说可靠、标注是灰"）
            displayThresholds = displayThresholds,
            fixAgeMillis = originReadiness.fixAgeMillis,
            // 航向不确定度来自磁力计精度档位（D3）。此前恒传 null → 评估器按 ±12° 折算
            // → 12° > GOOD 的 8° 上限 → GOOD 档永远不可达，角标最多"仅供参考"。
            headingAccuracyDeg = smoothedState.headingAccuracyDeg,
            // 这里刻意给**原始**方位角：角标是"传感器说了什么"的读数，
            // 调整后的值由偏移步进器自己显示，两者并列才看得出拧了多少。
            rawAzimuthDeg = smoothed.azimuthDeg,
            pitchDownDeg = pose.pitchDeg,
            calibration = calibration,
            onCalibrationStep = onCalibrationStep,
            onCalibrationReset = onCalibrationReset,
            // 左右 → 世界向量的换算在这里做：只有这一层拿得到**渲染**航向
            onShiftStep = { steps ->
                val vec = ArCalibrationOffset.cameraShiftForLateral(pose.yawDeg, steps)
                onShiftAr(vec[0], vec[1])
            },
            onWalkCalibration = { showWalkCalibration = true },
            pendingRestoreDeg = pendingRestoreDeg,
            onConfirmRestore = onConfirmRestore,
            headingMode = headingMode,
            gyroAligned = gyroAligned,
            gyroSupported = gyroSupported,
            onOneTapAlign = onOneTapAlign,
            oneTapEnabled = oneTapEnabled,
            compassAzimuthDeg = compassAzimuthDeg,
            gyroAbsoluteDeg = gyroAbsoluteDeg,
            onToggleHeadingMode = onToggleHeadingMode,
            // 「导出」这一格改成**入口**：点开是日志面板（会话标记 + 导出 zip / 只导 CSV）
            onExportSyncLog = { showLogPanel = true },
            diagnosticsOn = showDiagnostics,
            onToggleDiagnostics = { showDiagnostics = !showDiagnostics },
            originSet = origin != null,
            originProgress = originProgress,
            // v0.4.1（P2）：两段文案由外层算好（与 CSV 同一份字符串）
            originStatusText = originStatusText,
            locationStatusText = locationStatusText,
            originReadiness = originReadiness,
            // R7（v0.5.4）：质量门结论由外层算（外层才有定位样本史），角标只负责画
            originGateBlocked = !originChipEnabled,
            originModeUiEnabled = originModeUiEnabled,   // 0.6.2（R4）：透传显隐开关
            originGateReason = originQuality.blockReason,
            // 甲（R12）：保持中给剩余秒数；非保持期为 0，界面不显示这一段
            originLatchRemainMs = if (originQuality.latched) originQuality.latchRemainMillis else 0L,
            // 乙′（R12）：红态可点但要二次确认；黄态只是提示，不拦
            originTier = originQuality.tier,
            lockMode = lockMode,
            anchorFreshness = anchorFreshness,
            // v0.3.9：已有原点时先弹确认（首次设原点不弹，理由见 showOriginOverwriteConfirm 声明处）
            // 乙′（12-14 / R12）：红态先进质量确认——"这一帧本来不够格，你确定要用吗"；
            // 与"覆盖旧基准"是两件事，所以是两道确认、两个弹窗，⛔ 不合并。
            onSetOrigin = {
                if (originQuality.tier == com.example.xiaofucamera.core.ar.GateTier.RED) {
                    showRedLightConfirm = true
                    // 落档的计时起点：这是 §7.5 乙′-1 要的"二次确认出现过"的那一刻
                    redLightShownAtMillis = System.currentTimeMillis()
                    val text = "红态设原点：弹二次确认（精度 ${originQuality.accuracyM} 解龄 ${originQuality.fixAgeMillis}ms 离散 ${originQuality.spreadM}m）"
                    android.util.Log.i("XC_Render", text)
                    com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
                } else {
                    commitSetOrigin()
                }
            },
            onSaveAnchor = onSaveAnchor,
            onCycleLockMode = onCycleLockMode,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                // 与顶栏按钮行同高让位（同 spotCaptureBanner 的 76dp 口径）
                .padding(top = 76.dp, end = 12.dp)
        )

        // ---- V1.5-004 / P0-2：站定采集进度提示（常显小条，语汇与无磁对齐提示同源）----
        if (originStationaryHint != null) {
            Text(
                text = originStationaryHint,
                color = Color.White,
                fontSize = 13.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 210.dp)
                    .background(Color(0xCC000000), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }

        // ---- 无磁未对齐入口提示（0.7.0 / V1.5-001）----
        // 此前未对齐只写一条跳过日志（ArRingSkipLog），屏上什么都不说——现场以为"线坏了"，
        // 实际是在等一次对齐。做成常显小条：语汇与贴边提示同源（"直走多远"），
        // 对齐成功时 ⑥ 通道发大字+振动+提示音（见上方行走对齐 effect），条自动消失。
        if (headingMode == HeadingMode.GYRO && !gyroAligned) {
            val hintText = if (walkProgressM > 0.5) {
                String.format(
                    java.util.Locale.ROOT,
                    "正在对齐：已走 %.0f / 8m（保持直线）",
                    walkProgressM
                )
            } else {
                "无磁未对齐：直走约 8 米自动对齐，或点「对齐」"
            }
            Text(
                text = hintText,
                color = Color.White,
                fontSize = 13.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    // 让开底部快门栏（138dp）与贴边提示（~154dp），提示条落在 176dp
                    .padding(bottom = 176.dp)
                    .background(Color(0xCC000000), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }

        // ---- 红态（乙′）的二次确认（12-14 / R12 · §7.5 条件②）----
        //
        // 为什么必须单独一道：红态是"这一帧本来不够格（精度/解龄放宽），但离散仍达标"。
        // 让它静默写进基准，事后就分不清"哪些原点是带着 12m 精度设下去的"——
        // 而走一圈不闭合作业时，第一要查的就是这个。
        if (showRedLightConfirm) {
            val ageText = if (originQuality.fixAgeMillis < 0L) "未知"
            else "${originQuality.fixAgeMillis / 1000}s"
            AlertDialog(
                onDismissRequest = {
                    showRedLightConfirm = false
                    val lagMs = if (redLightShownAtMillis > 0L)
                        System.currentTimeMillis() - redLightShownAtMillis else -1L
                    val text = "红态确认：关闭（未选按钮） lagMs=$lagMs"
                    android.util.Log.i("XC_Render", text)
                    com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
                },
                title = { Text("质量不佳，仍要设原点？") },
                text = {
                    Text(
                        buildString {
                            append("这一帧没有通过绿门，是靠红态放宽放行的：\n\n")
                            append("　精度 ")
                            append(String.format(java.util.Locale.ROOT, "%.1f", originQuality.accuracyM))
                            append("m　（绿门 ≤5m）\n")
                            append("　解龄 ").append(ageText).append("　（绿门 ≤3s）\n")
                            append("　离散 ")
                            append(String.format(java.util.Locale.ROOT, "%.2f", originQuality.spreadM))
                            append("m　（红态必须 ≤2.0m）\n\n")
                            append("离散仍达标，所以放行；但精度与解龄已放宽，")
                            append("用它当基准，后面走一圈有可能不闭合。")
                        }
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showRedLightConfirm = false
                            val nowMillis = System.currentTimeMillis()
                            val lagMs = if (redLightShownAtMillis > 0L)
                                nowMillis - redLightShownAtMillis else -1L
                            // §7.5 条件②：落档**必须含本次所用解龄值**（只写精度不够——
                            // 12-13 那趟精度 91% 达标、真正拦人的是解龄）
                            val text = String.format(
                                java.util.Locale.ROOT,
                                "红态设原点：选「仍要设」 lagMs=%d 质量落档 精度=%.1fm 解龄=%dms 离散=%.2fm 合格解=%d",
                                lagMs,
                                originQuality.accuracyM,
                                originQuality.fixAgeMillis,
                                originQuality.spreadM,
                                originQuality.qualifiedFixes
                            )
                            android.util.Log.i("XC_Render", text)
                            com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
                            commitSetOrigin()
                        }
                    ) {
                        Text("仍要设")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            showRedLightConfirm = false
                            val lagMs = if (redLightShownAtMillis > 0L)
                                System.currentTimeMillis() - redLightShownAtMillis else -1L
                            val text = "红态设原点：选「取消」 lagMs=$lagMs"
                            android.util.Log.i("XC_Render", text)
                            com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
                        }
                    ) {
                        Text("取消")
                    }
                }
            )
        }

        // ---- 覆盖原点的二次确认（v0.3.9）----
        // 正文必须写清"会发生什么"，而不只是"确定吗"：
        // 覆盖的后果是**全场坐标基准立刻换成当前位置**，已经摆好的图斑位置会整体偏移。
        // 现场判断"要不要换"的依据是旧原点是什么时候、什么精度订的，所以把 logText 摆进来。
        // ---- V1.5-004 / P0-2（Q4）：低精度原点二次确认 ----
        // 60s 最长等待到点、acc ≤15m、样本 ≥3 时弹出。⛔ 用户不点「仍要设」就**绝不写入**
        // （禁止静默放行）；取消 = 丢弃本次采集、旧原点沿用。低精度原点本来就带着
        // 系统偏差（中位数/均值压不掉），写入后状态行会提示「建议用 7.3 平移锚点微调」。
        pendingLowPrecision?.let { offer ->
            AlertDialog(
                onDismissRequest = onCancelLowPrecision,
                title = { Text("仍要设低精度原点吗？") },
                text = {
                    Text(
                        "等了 ${offer.elapsedMillis / 1000} 秒仍未达到稳定标准。\n\n" +
                            "精度 ${String.format(java.util.Locale.ROOT, "%.1fm", offer.accuracyM)}（需 ≤5m）\n" +
                            "离散 ${String.format(java.util.Locale.ROOT, "%.2fm", offer.spreadM)}（需 ≤2.0m）\n" +
                            "样本 ${offer.sampleCount} 个\n\n" +
                            "设了之后角标会一直标「低精度原点」，建议再用「平移锚点」微调。",
                        fontSize = 13.sp
                    )
                },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = onConfirmLowPrecision) {
                        Text("仍要设", color = Color(0xFFFF8A80))
                    }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = onCancelLowPrecision) {
                        Text("取消", color = Color.White)
                    }
                },
                containerColor = Color(0xFF20242B)
            )
        }

        if (showOriginOverwriteConfirm) {
            val current = origin
            AlertDialog(
                onDismissRequest = {
                    showOriginOverwriteConfirm = false
                    // v0.5.0（数据卫生⑫）：点外部/返回键关掉也要留一行——
                    // 这条路径以前完全静默，"点了取消但没点按钮"事后不可区分。
                    // lagMs=-1 = 计时起点丢失（异常路径），别当成"0ms 秒关"
                    val lagMs = if (originOverwriteShownAtMillis > 0L)
                        System.currentTimeMillis() - originOverwriteShownAtMillis else -1L
                    val text = "重设原点弹窗关闭（未选按钮） lagMs=$lagMs"
                    android.util.Log.i("XC_Render", text)
                    com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
                },
                title = { Text("重设世界原点？") },
                text = {
                    Text(
                        buildString {
                            append("当前原点：")
                            append(current?.logText() ?: "（未知）")
                            // v0.6.0（R9）：把"这个基准活了多久"摆在决策处。
                            // 12-10 七段 D 全部沿用 15:02:36 那个原点、最老 955 秒，
                            // 而弹窗只给出一个 epoch 毫秒——现场没人会去换算。
                            current?.establishedAtMillis?.let { established ->
                                if (established > 0L) {
                                    append("\n建立了多久：")
                                    append(
                                        com.example.xiaofucamera.core.ar.ArOriginReadiness
                                            .originAgeText(System.currentTimeMillis() - established)
                                            .trim()
                                    )
                                }
                            }
                            append("\n\n重设后整场作业的坐标基准会换成当前位置，")
                            append("已经摆好的图斑与标记会整体偏移。")
                        }
                    )
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showOriginOverwriteConfirm = false
                            val nowMillis = System.currentTimeMillis()
                            TestModeRecorder.onMark(TestMark.DialogAction(true, nowMillis))
                            val lagMs = if (originOverwriteShownAtMillis > 0L)
                                nowMillis - originOverwriteShownAtMillis else -1L
                            val text = "重设原点弹窗：选「重设」 lagMs=$lagMs"
                            android.util.Log.i("XC_Render", text)
                            com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
                            onSetOrigin()
                        }
                    ) {
                        Text("重设")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            showOriginOverwriteConfirm = false
                            val nowMillis = System.currentTimeMillis()
                            TestModeRecorder.onMark(TestMark.DialogAction(false, nowMillis))
                            val lagMs = if (originOverwriteShownAtMillis > 0L)
                                nowMillis - originOverwriteShownAtMillis else -1L
                            val text = "重设原点弹窗：选「取消」 lagMs=$lagMs"
                            android.util.Log.i("XC_Render", text)
                            com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
                        }
                    ) {
                        Text("取消")
                    }
                }
            )
        }

        // 行走校准对话框：只在点开时进入组合，关掉即丢弃采集会话（见其类注释）
        if (showWalkCalibration) {
            WalkCalibrationDialog(
                location = location,
                onApply = onApplyWalkCalibration,
                onDismiss = { showWalkCalibration = false },
                headingMode = headingMode
            )
        }

        // 现场日志面板：会话标记（A向/B向）+ 导出（zip→下载 / 只导 CSV）+ 3D 桥面基准
        if (showLogPanel) {
            LogPanelDialog(
                onDismiss = { showLogPanel = false },
                onExportCsv = onExportSyncLog,
                bridgeDatum = bridgeDatum,
                currentLatDeg = location.latitude,
                currentLonDeg = location.longitude,
                onCalibrateDatum = onCalibrateDatum,
                onClearDatum = onClearDatum
            )
        }
    }
}

/** 右上角状态角标：精度档位 + 最近距离 + 原始姿态 + 现场微调步进器 + 归零。 */
@Composable
private fun ArStatusBadge(
    frame: SpotOverlayFrame,
    accuracyMeters: Float,
    /** 三档阈值（V1.5-004 / P0-3；与图斑 ±N m 标注同源，⛔ 不许另立数值）。 */
    displayThresholds: com.example.xiaofucamera.core.ar.DisplayThresholds =
        com.example.xiaofucamera.core.ar.DisplayThresholds.DEFAULT,
    /** 当前解龄（毫秒；-1 = 未知）。超阈值降一档。 */
    fixAgeMillis: Long = -1L,
    /** 航向不确定度（度）；null = 传感器未报档位，评估器按 ±12° 保守处理。 */
    headingAccuracyDeg: Float?,
    rawAzimuthDeg: Double,
    pitchDownDeg: Double,
    calibration: ArCalibrationOffset,
    onCalibrationStep: (ArCalibrationAxis, Int) -> Unit,
    onCalibrationReset: () -> Unit,
    /** 水平平移步进（步数）；换算成世界向量的事由调用方做（它才知道航向）。 */
    onShiftStep: (Int) -> Unit,
    onWalkCalibration: () -> Unit,
    pendingRestoreDeg: Double,
    onConfirmRestore: () -> Unit,
    headingMode: HeadingMode,
    gyroAligned: Boolean,
    /** 本机是否支持无磁模式（无 `GAME_ROTATION_VECTOR` 则必须留在磁力计路径）。 */
    gyroSupported: Boolean,
    onOneTapAlign: () -> Unit,
    /** 一键对齐当前是否可点（未对齐且无磁罗盘时禁用，见 [OneTapAlign.canAlign]）。 */
    oneTapEnabled: Boolean,
    /** 磁力计真北航向（度）；不可用时 NaN。角标用它显示「磁 vs 陀螺」差。 */
    compassAzimuthDeg: Double,
    /** 陀螺绝对航向（度）；未对齐时 NaN。 */
    gyroAbsoluteDeg: Double,
    onToggleHeadingMode: () -> Unit,
    onExportSyncLog: () -> Unit,
    diagnosticsOn: Boolean,
    onToggleDiagnostics: () -> Unit,
    /** 世界原点是否已设定（角标据此显示「原点✓」/「原点」）。 */
    originSet: Boolean = false,
    /** 原点自动采集进度 0~1；> 0 时角标显示进度，现场知道"还要站多久"。 */
    originProgress: Double = 0.0,
    /**
     * 状态栏左段原文（`原点:` 那一段，v0.4.1 / P2）。
     *
     * 由外层 [ArSpotOverlay] 计算后传入，**与 CSV 的 `origin_status` 是同一个字符串**：
     * 若这里自己再算一遍，界面与 CSV 就成了两个来源，验收时又只能靠截图对账。
     */
    originStatusText: String,
    /** 状态栏右段原文（`定位:` 那一段，v0.4.1 / P2）；同上。 */
    locationStatusText: String,
    /**
     * 「能不能设」的唯一结论（v0.3.6）：文案与颜色只由它决定，进度条只做补充展示。
     */
    originReadiness: com.example.xiaofucamera.core.ar.ArOriginReadiness =
        com.example.xiaofucamera.core.ar.ArOriginReadiness(),
    /**
     * R7（v0.5.4）：原点质量门是否拦住（`true` = 角标置灰、点不动）。
     *
     * 由外层算：它才有最近 10 秒的**解样本史**（[com.example.xiaofucamera.core.ar.FixSampleHistory]）。
     * 四条判据与取值依据见 [com.example.xiaofucamera.core.ar.OriginQualityGate]。
     */
    originGateBlocked: Boolean = false,
    /** 0.6.2（R4）：原点模式显隐（设置开关 ‖ 自检段运行中）；`false` 只隐藏原点格，门控零改动。 */
    originModeUiEnabled: Boolean = true,
    /** 置灰时写在按钮旁的人话原因（"精度 8.2m，等稳定"）；放行时为空串。 */
    originGateReason: String = "",
    /**
     * 甲（12-14 / R12）：保持期剩余毫秒。
     *
     * `> 0` 表示这一格是**靠保持期亮着的**（原始判定其实是灰的）。必须让人看到"还剩几秒"：
     * 12-13 现场的抱怨正是"亮一下又马上灰"——不说剩多久，人就会慢慢走过去，走到跟前又灰了。
     */
    originLatchRemainMs: Long = 0L,
    /**
     * 乙′（12-14 / R12）：分级态。`RED` = 精度/解龄放宽后放行，**点下去要先二次确认**。
     *
     * ⛔ 红态不是"绿态的一个变种"：它是"绿灯不成立、但离散仍然 ≤2.0m"时的兜底。
     * 把红态当绿态用（不弹确认）= 把 R7 防线降级，§7.5 的乙′-1 会直接判 FAIL。
     */
    originTier: com.example.xiaofucamera.core.ar.GateTier = com.example.xiaofucamera.core.ar.GateTier.NONE,
    /** 位置锁定模式（「锁线」开关当前态）。 */
    lockMode: PositionLockMode = PositionLockMode.HYBRID,
    /** 锚点新鲜度：`TOO_FAR`/`EXPIRED` 时「锚点」变琥珀色提醒重新对齐。 */
    anchorFreshness: AnchorFreshness = AnchorFreshness.NONE,
    onSetOrigin: () -> Unit = {},
    onSaveAnchor: () -> Unit = {},
    onCycleLockMode: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    // v0.3.4 渲染批：面板折叠。
    //
    // 现场问题：角标（136dp 宽、十几行高）压住右侧相机变焦条，调焦时手指够不到；
    // 而且"诊断/工具/原点/锚点/锁线/一键对齐/步进器"这些是**低频**项，
    // 却和"档位/距离"这种一眼必读的读数占同样的视觉权重。
    //
    // 折叠后只留三行：把手 + 档位 + 距离/精度。要点开就点把手。
    // 用 rememberSaveable：转屏/切后台回来不该自动弹回展开态。
    var collapsed by rememberSaveable { mutableStateOf(false) }
    val confidence = remember(
        frame.nearestDistanceM, accuracyMeters, headingAccuracyDeg,
        displayThresholds, fixAgeMillis
    ) {
        OverlayConfidenceEvaluator.evaluate(
            gpsAccuracyM = accuracyMeters,
            headingAccuracyDeg = headingAccuracyDeg,
            nearestTargetMeters = frame.nearestDistanceM,
            thresholds = displayThresholds,
            fixAgeMillis = fixAgeMillis
        )
    }
    // 首行文案的唯一来源（无标点、无中间点）。档位词见 [ArBadgeText]：
    // GOOD=可靠 / FAIR=仅供参考 / POOR=仅供参照（原「不可信」，用户批复改口径）。
    val levelTitle = ArBadgeText.title(confidence.level)
    val levelColor = when (confidence.level) {
        ConfidenceLevel.GOOD -> Color(0xFF7CFFB2)
        ConfidenceLevel.FAIR -> Color(0xFFFFD54F)
        ConfidenceLevel.POOR -> Color(0xFFFF8A80)
    }
    val gpsText = if (accuracyMeters > 0f) {
        String.format(Locale.CHINA, "±%.0fm", accuracyMeters)
    } else {
        "精度未知"
    }
    val distanceText = frame.nearestDistanceM?.let {
        String.format(Locale.CHINA, "%.0fm", it)
    } ?: "--"

    Column(
        modifier = modifier
            // ⚠️ 宽度必须是**固定 dp**，不能用 `IntrinsicSize.Max`（v0.2.8 修正）。
            //
            // 历史：r47 真机反馈"角标被撑到整屏宽、把小地图都压住了"，当时的修法是
            // `.width(IntrinsicSize.Max)`，注释写着"锁成所有子项里最宽的那个"——
            // 但 `IntrinsicSize.Max` 的语义恰恰是**取子项最大固有宽度**，也就是说
            // **内容一变宽，面板就跟着变宽**。它没有锁住任何东西，只是把"屏幕宽"
            // 换成了"最宽那行文本的宽"。
            //
            // v0.2.6 新加的告警文案「位置误差 ≈31°（5m 处 ±3m）」是全角标最长的一行，
            // 它一出现面板就被撑开、消失就回缩——第 3 次上桥看到的"面板反复跳动"
            // 就是这个；撑开的瞬间还会向左压到小地图（小地图在 TopStart、本角标在 TopEnd，
            // 且小地图在本层之后绘制，所以被压住的是角标而不是小地图）。
            //
            // 现在钉死 [BADGE_WIDTH_DP]：长文案靠 `maxLines` 换行消化，面板宽度永不参与
            // 内容协商。数值的来历：步进器一行约 106dp（18 标签 + 24 + 40 + 24）+ 左右
            // 8dp 内边距 ≈ 122dp；小地图 148dp 起于左 12dp，360dp 屏上角标左边界
            // = 360 − 12 − 136 = 212 > 160，留 52dp 余量（320dp 窄屏上仍有 12dp）。
            // 0.6.2（R3）：宽度 = 基准值与小地图固定间距的收敛值（窄屏自动收缩，见
            // badgePanelWidthFor）。本机 393dp 宽屏取基准值，行为与"钉死 dp"一致。
            .width(badgePanelWidthFor(androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp.dp))
            .background(Color(0xB3000000), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        // 前两行（档位 / 距离）居中排：它们是"读数"，居中比贴右更容易一眼扫到；
        // 下面的步进器是最宽的一行，居中后整块面板仍有明确的视觉轴线。
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        // ---- 折叠把手（v0.3.4）：整行可点，命中区比三角本身大一圈 ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .semantics {
                    contentDescription = if (collapsed) "展开AR面板" else "收起AR面板"
                }
                .clickable { collapsed = !collapsed }
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (collapsed) "▾ AR" else "▴ 收起",
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 8.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                style = androidx.compose.material3.LocalTextStyle.current.copy(
                    shadow = BADGE_TEXT_SHADOW
                )
            )
        }
        Text(
            text = levelTitle,
            color = levelColor,
            fontSize = 11.sp,
            textAlign = TextAlign.Center,
            style = androidx.compose.material3.LocalTextStyle.current.copy(
                shadow = BADGE_TEXT_SHADOW
            ),
            maxLines = 1
        )
        Text(
            text = "$distanceText · $gpsText",
            color = Color.White,
            fontSize = 10.sp,
            textAlign = TextAlign.Center,
            style = androidx.compose.material3.LocalTextStyle.current.copy(
                shadow = BADGE_TEXT_SHADOW
            ),
            maxLines = 1
        )
        // ---- 以下为「展开区」：低频诊断与操作项，折叠后整段不进入组合 ----
        // 只包 if 不包动画：这层面板每帧都在重组，AnimatedVisibility 会额外带一帧
        // 布局动画，在相机预览上表现为角标"抖一下"。
        if (!collapsed) {
        // 「平坦地形假设」这一行在 r47 按批复删除（面板要显示的东西太多，它是唯一的
        // 纯解释性文字）；口径本身没丢——仍写在 GroundPlane 的类注释、校准方案 §2.3
        // 与周期性 XC_Render 日志的 `地面假设=…m 环相对高度=…m` 里，排障时照样能查到。
        // 校准用的原始姿态读数：截图即证据，便于把"看到偏多少"和"当时角度多少"对上
        Text(
            text = String.format(Locale.CHINA, "原始 方%.0f° 俯%.0f°", rawAzimuthDeg, pitchDownDeg),
            color = Color.White.copy(alpha = 0.6f),
            fontSize = 9.sp,
            textAlign = TextAlign.Center,
            style = androidx.compose.material3.LocalTextStyle.current.copy(
                shadow = BADGE_TEXT_SHADOW
            ),
            maxLines = 1
        )
        // ---- 行走方向校准入口（D2）----
        // 放在步进器**上面**而不是塞进末行：末行已经有「长按 ×10」与「归零」，
        // 角标只有约 110dp 宽，再加一个可点项会挤到点不中（r47 的老问题）。
        // 这里整行可点，命中区比文字本身大一圈，戴手套也能按。
        Text(
            text = "行走校准",
            color = Color.White.copy(alpha = 0.95f),
            fontSize = 10.sp,
            textAlign = TextAlign.Center,
            maxLines = 1,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(4.dp))
                .background(Color.White.copy(alpha = 0.16f))
                .semantics { contentDescription = "行走方向校准" }
                .clickable(onClick = onWalkCalibration)
                .padding(vertical = 4.dp)
        )
        // ---- 朝向来源 / 诊断 / 导出（D2.5 调试三件，一行三格）----
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BadgeChip(
                text = headingMode.badgeLabel,
                description = "切换朝向来源（当前${headingMode.label}）",
                highlight = headingMode == HeadingMode.GYRO,
                onClick = onToggleHeadingMode
            )
            BadgeChip(
                text = "诊断",
                description = "消失点诊断叠加层开关",
                highlight = diagnosticsOn,
                onClick = onToggleDiagnostics
            )
            BadgeChip(
                text = "工具",
                description = "现场工具（会话标记 / 3D 基准 / 导出日志）",
                highlight = false,
                onClick = onExportSyncLog
            )
        }
        // ---- 任务 7：世界原点 / 锚点 / 锁线（v0.2.9，一行三格）----
        // 为什么放在角标而不是「工具」面板：这三个是**贴线时的高频动作**
        // （站定 → 锁线 → 推平移 → 存锚点），藏在面板里等于每次都要多点两下。
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 0.6.2（R4）：原点格受「原点模式」开关控制（默认关）——开关关闭时整格隐藏；
            // 自检段运行中强制可见（外层已并入 originModeUiEnabled）。门/弹窗/计数零改动。
            if (originModeUiEnabled) {
                BadgeChip(
                    // v0.6.0（R9）：已设原点时这一格直接写「重设原点」。
                    // 原来写「原点✓」——"勾"只告诉人"设过了"，没告诉人"还能换"，
                    // 于是要重设的人会去翻面板找入口（现场反馈的原话是"找不到重设的地方"）。
                    text = com.example.xiaofucamera.core.ar.OriginEditPolicy.label(originSet),
                    description = when {
                        // 乙′（12-14 / R12）：红态可点但必须二次确认——文案先把它说清，
                        // 别让人以为"按钮亮=质量没问题"。
                        originTier == com.example.xiaofucamera.core.ar.GateTier.RED ->
                            "可点，但质量不佳（精度/解龄放宽）：点后需二次确认"
                        originTier == com.example.xiaofucamera.core.ar.GateTier.YELLOW ->
                            "可点（质量一般：精度 8m 内、离散 3m 内）"
                        // 甲（12-14 / R12）：保持期亮着的必须说清"还能点几秒"。
                        // 不说的话，人看到亮就慢慢走过去，到跟前刚好又灰——正是 12-13 "一闪就灰"的体感来源。
                        originLatchRemainMs > 0L ->
                            "可点（保持中剩 ${originLatchRemainMs / 1000}s）：新解还差一点，趁亮着点"
                        // R7：灰着就把原因说清楚——"点不动"本身是信息，不能让人去猜
                        originGateBlocked -> "原点按钮灰着：$originGateReason（就是在等好解）"
                        originSet -> "重设世界原点（换场地时点；与首次同门：精度/解龄/合格解/离散都要过）"
                        // 判据通过时角标直接变绿：点下去一定成功，不需要现场去猜
                        originReadiness.ready -> "已就绪，点一下即设世界原点"
                        else -> "以当前位置为世界原点（当前判据未通过，点按会提示原因）"
                    },
                    highlight = originSet || originReadiness.ready,
                    enabled = !originGateBlocked,
                    onClick = onSetOrigin
                )
            }
            BadgeChip(
                text = when (anchorFreshness) {
                    AnchorFreshness.OK -> "锚点✓"
                    AnchorFreshness.TOO_FAR, AnchorFreshness.EXPIRED -> "锚点!"
                    else -> "锚点"
                },
                description = "保存手动锚点（记录 GPS 偏差向量与朝向偏置）",
                highlight = anchorFreshness == AnchorFreshness.OK,
                onClick = onSaveAnchor
            )
            BadgeChip(
                text = lockMode.display(),
                description = "切换位置锁定模式（当前${lockMode.display()}）",
                highlight = lockMode == PositionLockMode.STAY,
                onClick = onCycleLockMode
            )
        }
        // ---- R7：质量门置灰时把原因摆在按钮旁（v0.5.4）----
        //
        // "灰着"必须带一句人话：现场看到点不动的按钮，第一反应是"坏了"。
        // 原因只写**现状**（精度/解龄/解数/离散），不给建议、不报数字以外的判断。
        //
        // 甲 / 乙′（12-14 / R12）：除了"灰着"，还有三种"亮着但各有讲究"的状态，
        // ⛔ 不能合并成一句"可点"——保持期会到点消失、红态要二次确认、黄态精度只是勉强。
        val originHintText = when {
            originGateBlocked -> "原点灰着：$originGateReason · 站着别动等好解"
            originTier == com.example.xiaofucamera.core.ar.GateTier.RED ->
                "原点可点 · 质量不佳（精度/解龄已放宽），点后需确认"
            originTier == com.example.xiaofucamera.core.ar.GateTier.YELLOW ->
                "原点可点 · 质量一般（精度 8m 内、离散 3m 内）"
            originLatchRemainMs > 0L ->
                "原点可点 · 保持剩 ${originLatchRemainMs / 1000}s（趁亮着点）"
            else -> null
        }
        if (originModeUiEnabled && originHintText != null) {
            Text(
                // 甲（12-14 / R12）：保持期亮着时改口径——说"可点、还剩几秒"，
                // ⛔ 不许在这里喊"站着别动等好解"：按钮已经亮了，再喊等好解就是自相矛盾（R10）。
                text = originHintText,
                // 灰=琥珀（等），红/黄=暖橙（能点但要留神），保持中=绿（趁现在）
                color = when {
                    originGateBlocked -> Color(0xFFFFC04D)
                    originTier != com.example.xiaofucamera.core.ar.GateTier.NONE -> Color(0xFFFF9A6C)
                    else -> Color(0xFF7BD88F)
                },
                fontSize = 9.sp,
                maxLines = 1,
                style = androidx.compose.material3.LocalTextStyle.current.copy(
                    shadow = BADGE_TEXT_SHADOW
                ),
                modifier = Modifier.padding(top = 1.dp)
            )
        }
        // ---- 可设状态（v0.3.6；v0.4.1 / P2 拆成两段）----
        //
        // 原来这里只有一行「采原点 63%（保持静止）」，而它数的是**自动采集样本数**；
        // 能不能设却是 `ArOriginGate` 的另一套判据。芯片位置保持时不再产出新解 →
        // 样本不涨 → 百分比永远停在 63%，可按钮此时按下去**成功**。
        // 现场看到的就是"说没好、点了却好"，两个裁判互相拆台。
        //
        // v0.4.1（P2）：拆成**两段、各带前缀**。12-09 现场把「沿用上次原点」与
        // 「设备在移动」两行连读成一句，误以为原点丢了、界面在翻牌——两段文字挨着排
        // 又没有标签，读错是必然的。现在：`原点:` 只说结论（有没有 / 能不能换），
        // `定位:` 只说现状与原因；原因不再在两张嘴里各说一遍。
        // ⚠️ 两段文案**由外层算好传进来**（与 CSV 同一份字符串），这里不再自己拼。
        BadgeStatusLine(
            text = originStatusText,
            color = when (originReadiness.tone) {
                com.example.xiaofucamera.core.ar.ArOriginReadiness.Tone.READY ->
                    Color(0xFF7CFFB2)
                com.example.xiaofucamera.core.ar.ArOriginReadiness.Tone.BLOCKED ->
                    Color(0xFFFFD54F)
                else -> Color(0xFFBFD8C9)
            }
        )
        BadgeStatusLine(
            text = locationStatusText,
            color = when {
                !originReadiness.hasFix -> Color(0xFFFF8A80)
                originReadiness.rejection == null -> Color(0xFFBFD8C9)
                else -> Color(0xFFFFD54F)
            }
        )
        // 锚点失效提示：只在需要重新对齐时出现，平时不占行高
        if (anchorFreshness.needsRealign) {
            Text(
                text = "锚点失效（${anchorFreshness.display()}）· 请重新对齐",
                color = Color(0xFFFFD54F),
                fontSize = 8.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                style = androidx.compose.material3.LocalTextStyle.current.copy(
                    shadow = BADGE_TEXT_SHADOW
                )
            )
        }
        // ---- 一键对齐桥边（D2.5 任务 3；v0.2.6 / P0-1 重写）----
        // 三种状态各有独立文案，不再只有一句"对齐桥边"：
        // - 未对齐 + 有磁罗盘 → 点一下用磁罗盘定基准（本批新增的真信息）；
        // - 未对齐 + 无磁罗盘 → **禁用**（点了只会把陀螺随机零点当真北，旧实现的病根）；
        // - 已对齐 → 把手工微调并入基准（老语义）。
        if (headingMode == HeadingMode.GYRO) {
            Text(
                text = when {
                    !oneTapEnabled -> "对齐桥边（无磁罗盘读数·已禁用）"
                    !gyroAligned -> "对齐桥边（用磁罗盘定基准）"
                    else -> "对齐桥边（并入微调）"
                },
                color = when {
                    !oneTapEnabled -> Color.White.copy(alpha = 0.38f)
                    !gyroAligned -> Color(0xFFFFD54F)
                    else -> Color.White.copy(alpha = 0.95f)
                },
                fontSize = 10.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.White.copy(alpha = if (oneTapEnabled) 0.16f else 0.06f))
                    .semantics { contentDescription = "一键对齐桥边" }
                    .clickable(enabled = oneTapEnabled, onClick = onOneTapAlign)
                    .padding(vertical = 4.dp)
            )
            // 磁 vs 陀螺：**未对齐时它就是"一键对齐会写进去的那个偏移"**，
            // 已对齐时是两路残差（磁畸变的量化读数）。同一公式 `磁 − 陀螺`，不分支。
            if (compassAzimuthDeg.isFinite() && gyroAbsoluteDeg.isFinite()) {
                val diff = GameRotationMath.normalizeSigned(compassAzimuthDeg - gyroAbsoluteDeg)
                Text(
                    text = String.format(
                        Locale.ROOT,
                        "磁%.0f 陀%.0f 差%+.0f",
                        compassAzimuthDeg,
                        gyroAbsoluteDeg,
                        diff
                    ),
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 8.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    style = androidx.compose.material3.LocalTextStyle.current.copy(
                        shadow = BADGE_TEXT_SHADOW
                    )
                )
            }
        } else {
            Text(
                // 12-06 第 2 次上桥实测：磁模式 A/B 残差 1.0~3.0°（+2.2 vs +3.2；−3.8 vs −6.8），
                // 属常数偏置而非方向型畸变。所以旧文案"掉头需重新对齐"过于悲观——
                // 改成给出实测残差量级 + 一个可操作的重对齐门槛，现场才不会做无用功。
                text = if (gyroSupported) {
                    "磁模式：掉头残差实测 1~3°，>5° 再重新对齐"
                } else {
                    "该设备不支持无磁模式，精度受限（磁模式：掉头残差 1~3°）"
                },
                color = if (gyroSupported) {
                    Color.White.copy(alpha = 0.55f)
                } else {
                    Color(0xFFFFD54F)
                },
                fontSize = 8.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                style = androidx.compose.material3.LocalTextStyle.current.copy(
                    shadow = BADGE_TEXT_SHADOW
                )
            )
        }
        // ---- 启动恢复的"预填待确认"（12-05 任务 1）----
        // 场地作用域门槛没过时，持久化值**不进管线**，只在这里露一行让用户一键沿用。
        // 不做成自动生效：桥上的 +13.5° 被带到别处会让整层偏十几度，比不存更糟。
        if (pendingRestoreDeg != 0.0) {
            Text(
                text = String.format(
                    Locale.CHINA,
                    "沿用上次 %+.1f°",
                    pendingRestoreDeg
                ),
                color = Color(0xFFFFD54F),
                fontSize = 9.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = "沿用上次校准偏移" }
                    .clickable(onClick = onConfirmRestore)
                    .padding(vertical = 4.dp)
            )
        }
        // ---- 定位精度告警（v0.2.6 / P0-4：**角度**判据，不是米）----
        // 同一个 ±3m 在 5m 处是 31°、50m 处是 3.4°：用"精度 > 3m 就报警"会在远处误报，
        // 而告警一旦被无视就等于没有。判据见 AccuracyAngleWarning（θ = atan(±精度/距离) > 5°）。
        //
        // v0.2.8：与"近距提示"的关系从「两边各自排除」改成**分区**。
        // 旧实现本行排除 `< 5m`、近距提示排除 `精度 ≤ 3m`，b2（4m / ±3m = 37°）
        // 正好落在两条排除条件的交集里 → **两行都没出现**，现场拍到的是一张"没有告警"的图。
        // 现在先判"角度够不够大"，再判"该由谁说"，覆盖是完备的。
        val angleWarn = remember(frame.nearestDistanceM, accuracyMeters) {
            val d = frame.nearestDistanceM
            d != null && AccuracyAngleWarning.shouldWarn(accuracyMeters.toDouble(), d)
        }
        val positionErrorText = remember(angleWarn, frame.nearestDistanceM, accuracyMeters) {
            val d = frame.nearestDistanceM
            if (angleWarn && d != null && !AccuracyAngleWarning.isNearField(d)) {
                AccuracyAngleWarning.text(accuracyMeters.toDouble(), d)
            } else {
                null
            }
        }
        if (positionErrorText != null) {
            Text(
                text = positionErrorText,
                color = Color(0xFFFF8A80),
                fontSize = 9.sp,
                textAlign = TextAlign.Center,
                maxLines = 2,
                style = androidx.compose.material3.LocalTextStyle.current.copy(
                    shadow = BADGE_TEXT_SHADOW
                )
            )
        }
        // ---- 近距精度提示（任务 5③）----
        // 只在"确实会被近距离放大"时才出现：nearest < 5m 且角度超阈值。
        // 角度判据与上面同源（`angleWarn`），只是措辞换成"摆动是几何必然"——两行互斥。
        val nearFieldHint = remember(angleWarn, frame.nearestDistanceM, accuracyMeters) {
            val d = frame.nearestDistanceM
            if (angleWarn && d != null && d > 0.0 && AccuracyAngleWarning.isNearField(d)) {
                CalibrationHintCatalog.nearFieldAccuracyHint(d, accuracyMeters.toDouble())
            } else {
                null
            }
        }
        if (nearFieldHint != null) {
            Text(
                text = nearFieldHint,
                color = Color.White.copy(alpha = 0.6f),
                fontSize = 8.sp,
                textAlign = TextAlign.Center,
                maxLines = 3,
                style = androidx.compose.material3.LocalTextStyle.current.copy(
                    shadow = BADGE_TEXT_SHADOW
                )
            )
        }
        // ---- 现场微调（v0.2.4 批复三，仅会话内，不落任何配置）----
        // 点按 = 1 步（0.1° / 0.1m），长按 = 10 步。做成步进而不是滑块：
        // 滑块在 3 英寸的预览画面上根本对不准 0.1，而外业常常只差一两度。
        CalibrationStepper(
            label = "朝向",
            valueText = calibration.headingDisplay(),
            stepDescription = "朝向偏移",
            onStep = { onCalibrationStep(ArCalibrationAxis.HEADING, it) }
        )
        CalibrationStepper(
            label = "高度",
            valueText = calibration.heightDisplay(),
            stepDescription = "高度偏移",
            onStep = { onCalibrationStep(ArCalibrationAxis.HEIGHT, it) }
        )
        // ---- 水平平移（v0.2.8 / P1-3）----
        // 第 3 次上桥的核心症状是"线与花坛边平行但不居中、整体左偏约 1.5m"，
        // 而照片放大后量到的是 0~0.2m——说明偏的是**位置**（GPS 平移 + 要素绘制误差），
        // 不是朝向。朝向旋钮解决不了它：那是绕相机转，越远偏得越多，会破坏"平行"。
        CalibrationStepper(
            label = "平移",
            valueText = calibration.shiftDisplay(),
            stepDescription = "水平平移",
            onStep = onShiftStep
        )
        // ---- 方向提示（12-06 第 3 次上桥后按现场要求翻转）----
        // 原语义是"**机位**高度"（`地面 = 相机高程 − (基准机高 + 偏移)`），所以 `+`
        // 让世界整体下移 = 线在画面里往下走。物理上没错，但现场每次都要先想一下
        // "我要线往哪走、该按加还是减"，第 3 次上桥明确要求改成直觉方向。
        //
        // v0.2.7 起 `heightM` 的语义就是"线升"（内部机高 = 基准 − 偏移），
        // 三条投影路径（地面平面 / 3D 未标定 / 3D 已标定）符号已同步，
        // 所以这里只需如实写方向，不需要在 UI 层做取反。
        //
        // 12-15 拍板（decisions R34）：「＋线升　－线降」「＋线右移　－线左移」
        // 两条提示文案隐藏——按钮保留、功能不变，只删提示文字缩短面板；
        // 方向语义注释保留在此（＋= 线升 / 线右移，与线走向同口径，不是机位方向）。
        // 平移方向口径：写的是"线往哪走"而不是"相机往哪走"——相机往反方向动（视差）。
        // 末行：左边是长按提示，右边是「归零」（**只在有偏移时出现**——
        // 全 0 时它点了也没有效果，露在那儿只会让人怀疑自己漏了什么）。
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "长按 ×10",
                color = Color.White.copy(alpha = 0.45f),
                fontSize = 8.sp,
                style = androidx.compose.material3.LocalTextStyle.current.copy(
                    shadow = BADGE_TEXT_SHADOW
                ),
                maxLines = 1
            )
            if (!calibration.isZero) {
                Text(
                    text = "归零",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 9.sp,
                    maxLines = 1,
                    modifier = Modifier
                        // 8sp 的字太小，四周补 6dp 内边距把命中区撑到约 32dp
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .semantics { contentDescription = "校准偏移归零" }
                        .clickable(onClick = onCalibrationReset)
                )
            }
        }
        } // ← if (!collapsed) 结束（v0.3.4 折叠）
    }
}

/**
 * 单行步进器：`朝向 [-] +2.3° [+]`。
 *
 * 点击层必须自己吃掉触摸事件（角标浮在预览上，漏下去就会触发对焦/点选），
 * 用 `pointerInput + detectTapGestures` 而不是 `clickable`：后者没有长按分支，
 * 而 3° 的修正在 0.1 步进下要点 30 次，现场不可能接受。
 */
@Composable
private fun CalibrationStepper(
    label: String,
    valueText: String,
    stepDescription: String,
    onStep: (Int) -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 9.sp,
            style = androidx.compose.material3.LocalTextStyle.current.copy(
                shadow = BADGE_TEXT_SHADOW
            ),
            maxLines = 1
        )
        StepButton(
            symbol = "−",
            description = "$stepDescription 减",
            onStep = { onStep(-1) }
        )
        Text(
            text = valueText,
            color = Color.White,
            fontSize = 10.sp,
            textAlign = TextAlign.Center,
            // 固定最小宽度：数值宽度随符号变化，不加约束时按一下按钮整行就跟着抖
            modifier = Modifier.widthIn(min = 40.dp),
            style = androidx.compose.material3.LocalTextStyle.current.copy(
                shadow = BADGE_TEXT_SHADOW
            ),
            maxLines = 1
        )
        StepButton(
            symbol = "+",
            description = "$stepDescription 加",
            onStep = { onStep(1) }
        )
    }
}

/**
 * 步进按钮（24dp 命中区）。
 *
 * 24dp 小于 Material 的 48dp 建议值，但角标本身只有约 110dp 宽、且要压在实时预览上；
 * 再大就会盖住半个画面。实际手指能点中的前提是它比视觉方块大一圈——
 * 这里视觉与命中区同为 24dp，现场戴手套可能偏难点，属已知取舍。
 */
@Composable
private fun StepButton(
    symbol: String,
    description: String,
    onStep: () -> Unit
) {
    // 用 rememberUpdatedState 把最新回调喂给长手势循环：pointerInput 的 key 必须稳定，
    // 否则每帧重组都会重启手势检测，长按会被打断成"一下一下点"。
    val currentStep by rememberUpdatedState(onStep)
    Box(
        modifier = Modifier
            .size(24.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Color.White.copy(alpha = 0.14f))
            .semantics { contentDescription = description }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { currentStep() },
                    // 长按一次走 10 步（1.0° / 1.0m），松手即停
                    onLongPress = { repeat(10) { currentStep() } }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = symbol,
            color = Color.White,
            fontSize = 13.sp,
            maxLines = 1
        )
    }
}

/**
 * 平滑后的姿态 + 该帧的航向不确定度。
 *
 * 把两者捆在一起返回，是因为它们**必须同帧**：精度档位单独订阅会与姿态错帧，
 * 出现"角标已经升到可靠、环还在按旧姿态画"的一瞬。
 */
private class SmoothedOrientation(
    val pose: SmoothedPose,
    /** 航向不确定度（度）；null = 传感器还没报过精度档位（评估器按 ±12° 保守处理）。 */
    val headingAccuracyDeg: Float?
)

/**
 * 平滑后的姿态（俯角口径之外，pitch 这里仍是**仰角**——与传感器同口径）。
 *
 * 每帧更新触发重组；相机页本身已以同样频率重组（十字标 / 方位角读数），
 * 叠加层不额外增加重组次数。
 */
@Composable
private fun rememberSmoothedPose(mode: HeadingMode): SmoothedOrientation? {
    var pose by remember { mutableStateOf<SmoothedOrientation?>(null) }
    // 无磁源自带引用计数（与磁力计源同一套）。
    //
    // ⚠️ **两种模式都持有**（v0.2.6 / P0-3 改）：磁模式下也要拿陀螺**原始**航向写进 CSV
    // （`gyro_raw_azimuth_deg`）——磁力计与它的差值就是"要对齐需要多少偏移"，
    // 是现场判断磁环境好不好的唯一量化依据。旧实现只在无磁模式订阅，于是磁模式下
    // 陀螺列 100% 为空（0.2.5 现场 2094 行实测），三路对照直接作废。
    // 代价是一个 SENSOR_DELAY_UI 监听，AR 页本来就在跑相机与定位，可忽略。
    androidx.compose.runtime.DisposableEffect(Unit) {
        GameRotationSource.acquire()
        onDispose { GameRotationSource.release() }
    }
    LaunchedEffect(mode) {
        // 切模式必须清空：旧源的姿态继续用会让画面在"磁北/陀螺零点"之间跳一次
        pose = null
        val smoother = PoseSmoother()
        var lastMs = 0L
        val source = if (mode == HeadingMode.GYRO) {
            GameRotationSource.orientation
        } else {
            DeviceOrientationSource.orientation
        }
        source.collect { orientation ->
            if (!orientation.valid) return@collect
            val now = SystemClock.elapsedRealtime()
            val dt = if (lastMs == 0L) 0.0 else (now - lastMs) / 1000.0
            lastMs = now
            // 平滑器对 pitch 只做线性插值，正负号不影响结果；符号换算留给 CameraPose 单点处理
            val smoothed = smoother.update(
                // 真北口径：投影的 ENU 以真北为 +Y，喂磁北会整层绕竖直轴偏一个磁偏角
                azimuthDeg = orientation.trueAzimuth.toDouble(),
                pitchDeg = orientation.pitchFromVertical.toDouble(),
                rollDeg = orientation.roll.toDouble(),
                dtSeconds = dt
            )
            // 精度档位 → 航向不确定度。哨兵值（还没收到 onAccuracyChanged）传 null，
            // 让评估器走"未知按 ±12°"那条既有分支，而不是当成 UNRELIABLE(25°) 冤枉它。
            val headingAccuracy = orientation.sensorAccuracy
                .takeIf { it >= 0 }
                ?.let { OverlayConfidenceEvaluator.headingAccuracyFromSensorStatus(it) }
            pose = SmoothedOrientation(smoothed, headingAccuracy)
        }
    }
    return pose
}

/**
 * 环未绘制的原因日志（2s 节流）。
 *
 * 「AR 环不见了」现场只能看到"没有"，而原因有四种（无选中 / 无定位 / 档案不可用 /
 * 姿态首帧未到）。静默 return 是现象②排查绕弯的根源——按「异常必须可观测」，
 * 每条退出路径都必须留一条能直接归因的日志。
 */
@Composable
private fun ArRingSkipLog(reason: String) {
    val lastAt = remember { longArrayOf(0L) }
    SideEffect {
        val now = SystemClock.elapsedRealtime()
        if (now - lastAt[0] < 2_000L) return@SideEffect
        lastAt[0] = now
        com.example.xiaofucamera.core.log.RenderKeyLog.i("AR 环未绘制：$reason")
    }
}

/**
 * 角标上的小方格按钮（9sp 文字 + 16% 白底）。
 *
 * 角标只有约 110dp 宽，三个调试入口必须挤在一行里；命中区靠 padding 撑到约 24dp 高，
 * 与步进按钮同口径（戴手套偏难点是已知取舍）。
 */
@Composable
private fun BadgeChip(
    text: String,
    description: String,
    highlight: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Text(
        text = text,
        color = when {
            !enabled -> Color.White.copy(alpha = 0.35f)
            highlight -> Color(0xFF7CFFB2)
            else -> Color.White.copy(alpha = 0.85f)
        },
        fontSize = 9.sp,
        textAlign = TextAlign.Center,
        maxLines = 1,
        style = androidx.compose.material3.LocalTextStyle.current.copy(
            shadow = BADGE_TEXT_SHADOW
        ),
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(
                Color.White.copy(
                    alpha = when {
                        !enabled -> 0.04f
                        highlight -> 0.22f
                        else -> 0.10f
                    }
                )
            )
            .semantics { contentDescription = description }
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 3.dp)
    )
}

/** 与地图页图斑高亮同一色值（`VectorLayerOverlay` 品红）。 */
private val AR_RING_COLOR = Color(SelectionColors.SELECTED_STROKE_ARGB)

/** 诊断叠加层颜色（青）：与环的品红、图层符号色都不撞，一眼能分开。 */
private val DIAG_COLOR = Color(0xFF00E5FF)

/**
 * 世界原点标记色（绿）。
 *
 * 与 [DIAG_COLOR] 的青、环的品红都拉开：现场同时看到"青线+品红环+绿点"时，
 * 颜色本身就是"这是哪一类东西"的标签，不需要再看文字。
 */
private val MARKER_ORIGIN_COLOR = Color(0xFF4CD964)

/**
 * 锚点标记色（琥珀）。
 *
 * 刻意不用绿：锚点会**过期/走远**，琥珀正好与面板上「锚点!」的告警色同源，
 * 现场看到黄点就知道"这个锚点该重新对齐了"。
 */
private val MARKER_ANCHOR_COLOR = Color(0xFFFFC233)

/**
 * 图斑出锥时的贴边指示数据（v0.3.9）。
 *
 * @property bearingDeg 最近顶点的真方位角（北 0 顺时针，度）——原样从
 *   [com.example.xiaofucamera.core.ar.SpotOverlayFrame.nearestBearingDeg] 取，不再算一遍
 * @property relDeg 相对相机朝向的夹角（-180..180，正 = 目标在画面右侧）
 * @property distanceM 距离（米）；`NaN` = 未知
 */
private data class SpotEdgeHint(
    val bearingDeg: Double,
    val relDeg: Double,
    val distanceM: Double,
    /**
     * 0.6.3（⑨）：图斑编号（显示口径）。`null` = 未取到 → 格式化走旧格式。
     * ⚠️ remember key 注意项（设计文档 §1.3）：本字段变化必然伴随 shape 变化
     * → drawFrame 重建，**无需加进 [remember] key**；若未来出现"label 独立于
     * shape 变化"的路径，必须补 key，否则提示显示旧编号。
     */
    val label: String? = null
)

/**
 * 角度归一到 (-180, 180]。
 *
 * 为什么不用 `%`：Kotlin 的 `%` 对负数返回负余数（`-190 % 360 = -190`），
 * 直接用会让"身后偏左"的目标算成正 170° → 指示画到右边，方向完全相反。
 */
private fun normalizeSignedDeg(deg: Double): Double {
    var d = deg % 360.0
    if (d <= -180.0) d += 360.0
    if (d > 180.0) d -= 360.0
    return d
}

/**
 * 诊断叠加层内容（任务 5.5）。
 *
 * @property horizonV 地平线在图像中的 v（像素，下正）
 * @property lineBearingDeg 线要素方位角（真北）；退化时为 null
 * @property vanishingPoint 线方向的消失点（图像像素）；线背向相机时为 null
 */
private data class ArDiagnostics(
    val horizonV: Double,
    val lineBearingDeg: Double?,
    val vanishingPoint: VanishingPoint.ImagePoint?
)

/** 环描边宽度（dp）：比地图页 6dp 细，避免在近处把地块边界整个盖住。 */
private const val AR_RING_STROKE_DP = 3f

/**
 * 右上角状态角标的固定宽度（dp）。
 *
 * 钉死的理由与取值见 [ArStatusBadge] 里 `.width(BADGE_WIDTH_DP)` 处的注释：
 * 面板宽度**绝不参与内容协商**，否则长文案（角度告警）一出现就撑开、一消失就回缩，
 * 现场看到的是"面板反复跳动"，撑开时还会压到左上角小地图。
 *
 * 0.6.2（R3）：**136dp 为 0.6.1 旧值**，两版比选 vA=160 / vB=184，12-11 用户定稿 **vA=160dp**（vB 截图与构建已删）。
 * 加宽后与小地图的间距见 [PANEL_MINIMAP_MIN_GAP_DP]。
 */
private val BADGE_WIDTH_DP = 160.dp   // R3 定稿 vA（12-11 比选，vB=184 已弃）

/** 小地图横向占用（148dp 面板 + 左贴边 12dp）；面板加宽的**左界**。 */
val MINIMAP_OCCUPIED_DP = 160.dp

/** 面板右贴边（与 [ArStatusBadge] modifier 的 `end = 12.dp` 同源）。 */
val PANEL_RIGHT_MARGIN_DP = 12.dp

/**
 * R3：AR 面板与小地图之间的**固定最小间距**。
 * 面板宽度不许越过这条线——窄屏上自动收缩，永不相压（历史教训：v0.2.8 面板曾压住
 * 小地图，见 [ArStatusBadge] 内注释）。宽屏上实际间距 > 此值（393dp 屏 vA=69dp / vB=45dp）。
 */
val PANEL_MINIMAP_MIN_GAP_DP = 24.dp

/**
 * AR 面板实际宽度：基准 [BADGE_WIDTH_DP] 与"小地图 + 固定间距"的**收敛值**。
 * 宽屏取基准值；窄屏收缩到恰好留出 [PANEL_MINIMAP_MIN_GAP_DP]，永不相压。
 */
fun badgePanelWidthFor(screenWidthDp: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp =
    BADGE_WIDTH_DP.coerceAtMost(
        screenWidthDp - PANEL_RIGHT_MARGIN_DP - MINIMAP_OCCUPIED_DP - PANEL_MINIMAP_MIN_GAP_DP
    )

/**
 * 自检引导条必须避让的右侧宽度（dp，0.6.1 立、0.6.2 改为**同源函数**）。
 *
 * 12-11 房间实测：⑥ 进行态引导条全屏宽、高约 250dp，把 TopEnd 角标面板（含「重设原点」格，
 * 面板顶起 76dp）整个盖住，且格子横向正对引导条的「结束并判定」按钮——点原点实际点到了按钮。
 * 修复：引导条右边界让出 AR 面板实际宽度 + 面板右贴边 12dp + 呼吸缝 12dp。
 * **同源**：由 [badgePanelWidthFor] 派生，面板加宽（R3）后避让自动跟着加宽
 * （§3.4：一个判据不许有两处常量）。0.6.1 的 `val GUIDE_BAR_AVOID_PANEL_DP` 是本函数的静态特例。
 */
fun guideBarAvoidPanelFor(screenWidthDp: androidx.compose.ui.unit.Dp): androidx.compose.ui.unit.Dp =
    badgePanelWidthFor(screenWidthDp) + PANEL_RIGHT_MARGIN_DP + 12.dp

private val BADGE_TEXT_SHADOW = Shadow(
    color = Color.Black.copy(alpha = 0.9f),
    offset = Offset(1f, 1f),
    blurRadius = 3f
)

/**
 * 角标里的**一段**状态行（v0.4.1 / P2）。
 *
 * 两段共用这里，字体/换行/阴影只有一份：`原点:` 与 `定位:` 若各写一遍 Text，
 * 迟早会在字号或 maxLines 上分叉——而它们的视觉权重本来就该一模一样。
 * `maxLines = 2`：停机提示（"定位:超过30秒未更新 · 稍候或移至开阔处"）在 136dp 宽、
 * 8sp 下正好两行；再多一行会把步进器挤出面板。
 */
@Composable
private fun BadgeStatusLine(text: String, color: Color) {
    if (text.isEmpty()) return
    Text(
        text = text,
        color = color,
        fontSize = 8.sp,
        textAlign = TextAlign.Center,
        maxLines = 2,
        style = androidx.compose.material3.LocalTextStyle.current.copy(
            shadow = BADGE_TEXT_SHADOW
        )
    )
}
