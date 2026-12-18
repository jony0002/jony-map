package com.example.xiaofucamera.presentation.screen

import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrandingWatermark
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FlashAuto
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import coil.compose.AsyncImage
import com.example.xiaofucamera.R
import com.example.xiaofucamera.core.test.TestFrame
import com.example.xiaofucamera.domain.model.AppSettings
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import com.example.xiaofucamera.domain.model.CameraFacing
import com.example.xiaofucamera.domain.model.CameraState
import com.example.xiaofucamera.domain.model.DeviceOrientation
import com.example.xiaofucamera.domain.model.FlashMode
import com.example.xiaofucamera.domain.model.GeoFix
import com.example.xiaofucamera.domain.model.SelectedFolderPath
import com.example.xiaofucamera.domain.model.SelectedSpot
import com.example.xiaofucamera.domain.model.SpotHitCandidate
import com.example.xiaofucamera.domain.repository.LocationRepository
import com.example.xiaofucamera.core.PermissionManager
import com.example.xiaofucamera.core.SelectedFeatureResolver
import com.example.xiaofucamera.core.ar.ArCalibrationAxis
import com.example.xiaofucamera.core.ar.ArCalibrationOffset
import com.example.xiaofucamera.core.ar.CalibrationSolution
import com.example.xiaofucamera.core.ar.ArOverlaySwitch
import com.example.xiaofucamera.core.ar.CameraProfile
import com.example.xiaofucamera.core.geomag.WatermarkAzimuth
import com.example.xiaofucamera.data.map.MapViewFactory
import com.example.xiaofucamera.data.spot.MapLayerDisplayRules
import com.example.xiaofucamera.data.spot.VectorLayerOverlay
import com.example.xiaofucamera.data.spot.VectorLayerPrefs
import com.example.xiaofucamera.presentation.permission.rememberPermissionRequester
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import java.util.concurrent.Executor
import kotlin.math.roundToInt

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CameraScreen(
    state: CameraState,
    settings: AppSettings,
    selectedFolderPath: SelectedFolderPath,
    latestPhotoUri: Uri?,
    onOpenDrawer: () -> Unit,
    onCapture: () -> Unit,
    onGallery: () -> Unit,
    onMap: () -> Unit,
    onSettings: () -> Unit,
    onSwitchCamera: () -> Unit,
    onToggleFlash: () -> Unit,
    onToggleWatermark: () -> Unit,
    onOpenWatermarkSettings: () -> Unit,
    onResolveAddress: suspend (Double, Double) -> String?,
    onWatermarkPositionChange: (Float, Float) -> Unit,
    onZoomChange: (Float) -> Unit,
    onFocus: (Float, Float, Int, Int) -> Boolean,
    onCameraReady: (Camera) -> Unit,
    /** 预览流实际分辨率（FOV 校验）：CameraX 1.3.1 只能从 Preview 用例取，由绑定处回报。 */
    onPreviewResolution: (Int, Int) -> Unit = { _, _ -> },
    onImageCaptureReady: (ImageCapture) -> Unit,
    /** 实时定位的唯一来源；预览读数与地图页共用同一个单例（引用计数订阅） */
    locationRepository: LocationRepository,
    /** 权限判定与清单的唯一来源；申请动作走 rememberPermissionRequester */
    permissionManager: PermissionManager,
    /**
     * v0.2.1 第 10 件：图斑拍摄确认横幅文案（如「图斑 192 · 确认拍摄」）。
     * 地图页跳转进来时非空；拍完自动返回（返回逻辑在 AppNavHost 接线层）。
     */
    spotCaptureBanner: String? = null,
    /**
     * 当前选中要素的 AR 形态（面/点=闭合环，线=开放折线）。null = 没有选中图斑，
     * 叠加层不绘制。由接线层异步解析后传入——本页不碰仓储，也不在组合期做磁盘 I/O。
     */
    arSpotShape: com.example.xiaofucamera.core.ar.ArSpotShape? = null,
    /**
     * AR 环颜色（r55c）：选中图斑所属图层的符号色；null = 老图层，沿用旧品红。
     */
    arSpotRingColors: com.example.xiaofucamera.core.symbol.ArRingColors? = null,
    /**
     * 0.6.3（⑨）：选中图斑编号（显示口径，= spotId）；`null` = 没选中/取不到
     * → 贴边提示走旧格式。本页只透传，不碰仓储。
     */
    arSpotLabel: String? = null,
    /** 相机物理档案（焦距 / 传感器尺寸 / 安装角）；读不到时叠加层不绘制 */
    cameraProfile: CameraProfile? = null,
    /**
     * 已加载的矢量图层（SHP 直读）——与地图页**同一个** StateFlow 下发，
     * 相机页只读渲染，不持副本、不改状态。
     */
    vectorLayers: List<com.example.xiaofucamera.domain.model.VectorSpotLayer> = emptyList(),
    /** 已加载的 KML/KMZ/任务包渲染层——同上，与地图页同源。 */
    mapLayers: List<com.example.xiaofucamera.domain.model.MapLayer> = emptyList(),
    /** 图层显示/可选开关（与地图页同一份，key = layerName）。 */
    vectorLayerFlags: Map<String, VectorLayerPrefs.Flags> = emptyMap(),
    /** 当前选中图斑（会话态）；用于小地图高亮与 AR 环判定。 */
    selectedSpot: SelectedSpot? = null,
    /**
     * 相机页点选：屏幕点击 → 经纬度 → 已加载图层多边形命中（主线程同步、JTS）。
     * 返回空列表 = 未命中。实现方是 AppViewModel（与地图页同源数据）。
     * 第三个参数是**点/线吸附容差（米）**：由被点击的 MapView 按 24dp×zoom 换算，
     * 与地图页同一口径（v0.2.4 r56c 连带缺陷修复：不传就恒为 0，点/线永远点不中）。
     */
    onHitSpots: (latitude: Double, longitude: Double, snapToleranceMeters: Double) -> List<SpotHitCandidate> =
        { _, _, _ -> emptyList() },
    /** 选中命中候选（会话内存态，不落库）。 */
    onSelectSpotHit: (SpotHitCandidate) -> Unit = {},
    /**
     * 取消选中（12-05 批复：再次点中已选图斑 = 取消）。
     *
     * 相机页的选择是会话态，但取消动作与地图页共用同一个出口
     * （`AppViewModel.clearSpotSelection`）——选中是**全局唯一**的一份状态，
     * 取消必须同时收回 AR 环与归档目录，不能只清本页的局部变量。
     */
    onClearSelectedSpot: () -> Unit = {},
    /**
     * 顶栏 AR 开关点击（v0.2.4 用户批复）。
     *
     * 状态本身**不在这里存**：开/关就是 `settings.arLayerSettings.enabled`，
     * 与设置页「AR 实景叠加」是同一个 StateFlow，两处永远一致。
     */
    onToggleArOverlay: () -> Unit = {},
    /**
     * AR 现场微调偏移（v0.2.4 批复三）。
     *
     * 会话态，由 `AppViewModel` 持有（**不写任何持久化配置**）——进程结束即归零。
     * 放 ViewModel 而不是 `remember` 的原因：切到地图页再回来不该把好不容易拧出来的
     * 偏移清掉，而"每次启动默认 0"的要求又只到进程级为止。
     */
    arCalibration: ArCalibrationOffset = ArCalibrationOffset(),
    /** 步进回调（轴 + 步数）：点按 ±1，长按 ±10。 */
    onArCalibrationStep: (ArCalibrationAxis, Int) -> Unit = { _, _ -> },
    /** 归零回调（面板「归零」文字按钮；所有轴一起回 0）。 */
    onArCalibrationReset: () -> Unit = {},
    /**
     * 水平平移回调（v0.2.8）：参数是**世界坐标**位移 `(东, 北)`，单位米。
     *
     * 界面上的"线左移/右移"在 AR 层按当前渲染航向换算成这个向量后传出来
     * （换算必须用渲染航向，见 [ArCalibrationOffset.cameraShiftForLateral]）。
     */
    onArShift: (eastM: Double, northM: Double) -> Unit = { _, _ -> },
    /**
     * 世界原点（任务 7.1）；`null` = 未设定 → 位置估计器旁路，行为等同 v0.2.8。
     */
    arOrigin: com.example.xiaofucamera.core.ar.ArOrigin? = null,
    /** 原点自动采集进度 0~1。 */
    arOriginProgress: Double = 0.0,
    /** 原点是否沿用上次持久化值（任务 1.2）。 */
    arOriginRestored: Boolean = false,
    /**
     * 「现在能不能设原点」的唯一结论（v0.3.6）。
     *
     * 与 `AppViewModel.setArOriginHere` 共用同一个判定函数，所以界面显示与点击结果
     * 不可能不一致——这正是"进度条卡 63% 但点下去成功"那个 bug 的根治点。
     */
    arOriginReadiness: com.example.xiaofucamera.core.ar.ArOriginReadiness =
        com.example.xiaofucamera.core.ar.ArOriginReadiness(),
    /** 位置锁定模式（7.4「锁线」）。 */
    arLockMode: com.example.xiaofucamera.core.ar.PositionLockMode =
        com.example.xiaofucamera.core.ar.PositionLockMode.HYBRID,
    /** 锚点新鲜度（7.3）。 */
    arAnchorFreshness: com.example.xiaofucamera.core.ar.AnchorFreshness =
        com.example.xiaofucamera.core.ar.AnchorFreshness.NONE,
    /** 手动锚点本体（v0.3.4 渲染批）：实景圆点要拿坐标才能画。 */
    arAnchor: com.example.xiaofucamera.core.ar.ArAnchor? = null,
    /** 以当前位置为世界原点。 */
    onArSetOrigin: () -> Unit = {},
    // ---- V1.5-004（12-15 R30）：会话门 + 三档阈值 + 站定采集 ----
    /** 原点门单一会话（新解史/保持期/渲染守卫，ViewModel 持有，切页不丢）。 */
    gateSession: com.example.xiaofucamera.core.ar.OriginGateSession? = null,
    /** 屏上三档阈值（与角标、±N m 标注同源）。 */
    displayThresholds: com.example.xiaofucamera.core.ar.DisplayThresholds =
        com.example.xiaofucamera.core.ar.DisplayThresholds.DEFAULT,
    /** 站定采集进度提示（null = 不在采集中）。 */
    originStationaryHint: String? = null,
    /** 低精度原点待确认（非 null 时 ArSpotOverlay 弹确认框）。 */
    pendingLowPrecisionOrigin: com.example.xiaofucamera.core.ar.StationaryOriginSampler.Result.ConfirmLowPrecision? = null,
    onConfirmLowPrecision: () -> Unit = {},
    onCancelLowPrecision: () -> Unit = {},
    /** 保存手动锚点。 */
    onArSaveAnchor: () -> Unit = {},
    /** 切换位置锁定模式。 */
    onArCycleLockMode: () -> Unit = {},
    /** 每帧喂原点采集器（只在未设原点时生效）。 */
    onArFeedOrigin: (com.example.xiaofucamera.domain.model.GeoFix?) -> Unit = {},
    /** 刷新锚点新鲜度（每帧调，内部只在状态变化时写日志）。 */
    onArRefreshAnchor: () -> Unit = {},
    /**
     * 行走方向校准（D2）应用回调：解 + 解出的朝向偏移。
     *
     * 只写朝向轴；高度轴留给人工步进器（行走解对地面高差一无所知）。
     */
    onApplyWalkCalibration: (CalibrationSolution, Double) -> Unit = { _, _ -> },
    /** 朝向来源模式（D2.5）：磁力计 / 无磁陀螺。 */
    headingMode: com.example.xiaofucamera.core.ar.HeadingMode =
        com.example.xiaofucamera.core.ar.HeadingMode.MAGNETIC,
    /** 无磁模式是否已完成初始对齐。 */
    gyroAligned: Boolean = false,
    /** 本机是否支持无磁模式（无 GAME_ROTATION_VECTOR 时强制留在磁力计路径）。 */
    gyroSupported: Boolean = true,
    /** 一键「对齐桥边」：把当前手工补偿并入无磁对齐基准。 */
    onOneTapAlign: () -> Unit = {},
    /** 切换朝向来源（调试开关）。 */
    onToggleHeadingMode: () -> Unit = {},
    /** 陀螺在线漂移校偏：参数是渲染朝向需要减掉的角度（度）。 */
    onDriftCorrection: (Double) -> Unit = {},
    /** 0.7.0（V1.5-001）：行走对齐写回（返回是否已建立首次对齐）。 */
    onWalkAligned: (Double, Double) -> Boolean = { _, _ -> false },
    /**
     * 启动恢复时"待确认"的持久化朝向偏移（度）；`0.0` = 没有待确认项。
     *
     * 场地作用域四道门槛（时长/位置/磁档位/有无定位）没过时，持久化值**不进管线**，
     * 只在角标上露一行「沿用上次 +X.X°」让用户一键确认。
     */
    pendingRestoreDeg: Double = 0.0,
    /** 点「沿用上次」→ 写进管线并刷新持久化时间戳/位置。 */
    onConfirmRestore: () -> Unit = {},
    /**
     * 3D 桥面基准（v0.2.6 / P0-2）；`null` = 未标定（3D 线跟随相机高程）。
     */
    bridgeDatum: com.example.xiaofucamera.core.ar.BridgeDatum? = null,
    /** 用当前定位标定 3D 桥面基准；返回是否成功。 */
    onCalibrateDatum: () -> Boolean = { false },
    /** 清除 3D 桥面基准。 */
    onClearDatum: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // ---- 同步日志导出（D2.5）：SAF 建文件，用户自选落点，不需要存储权限 ----
    val syncExportLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        val text = com.example.xiaofucamera.core.ar.ArSyncLogger.latest()?.latestText()
        if (uri == null || text == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use {
                it.write(text.toByteArray(Charsets.UTF_8))
            }
        }.onSuccess {
            Toast.makeText(context, "同步日志已导出", Toast.LENGTH_SHORT).show()
            android.util.Log.i("XC_Sync", "同步日志导出成功：$uri")
        }.onFailure {
            Toast.makeText(context, "导出失败：${it.message}", Toast.LENGTH_LONG).show()
        }
    }

    // ---- 权限：必需 vs 可选 ----
    // 必需 = 相机（+ API28- 的写存储）。定位是**可选**的：拒绝定位只让水印的经纬度/海拔行消失，
    // 相机页照常可用。此前定位被误列进必需集合，拒绝一次就整页不可用（阶段 2 T6 报告）。
    val requiredPermissions = remember { permissionManager.requiredCameraPermissions() }
    val locationPermissions = remember { permissionManager.locationPermissions() }

    var cameraGranted by remember {
        mutableStateOf(permissionManager.allGranted(requiredPermissions))
    }
    var locationGranted by remember {
        mutableStateOf(permissionManager.isLocationAvailable())
    }

    val permissionRequester = rememberPermissionRequester {
        // 重新问系统而不是读 result map：用户可能只授予 COARSE（FINE=false/COARSE=true），
        // 按 values.all 判会把「已可用」误判成「不可用」。
        cameraGranted = permissionManager.allGranted(requiredPermissions)
        locationGranted = permissionManager.isLocationAvailable()
    }
    LaunchedEffect(Unit) {
        // 只在**相机**缺失时申请，并且一次把定位也带上：外业拍照的核心价值就是坐标，
        // 分两次弹窗等于连打两次断点。相机已授予时不主动弹定位——
        // 用户拒绝过定位后每次进页面都弹一次是骚扰，补授入口在地图页（定位是那里的主功能）。
        if (!cameraGranted) {
            permissionRequester.launch(requiredPermissions + locationPermissions)
        }
    }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }

    // 绑定相机（预览 + 拍照用例）
    LaunchedEffect(previewView, state.cameraFacing, cameraGranted) {
        val view = previewView ?: return@LaunchedEffect
        if (!cameraGranted) return@LaunchedEffect
        bindCamera(
            context = context,
            executor = ContextCompat.getMainExecutor(context),
            lifecycleOwner = lifecycleOwner,
            previewView = view,
            facing = state.cameraFacing,
            onCameraReady = onCameraReady,
            onPreviewResolution = onPreviewResolution,
            onImageCaptureReady = onImageCaptureReady
        )
    }

    // 相机预览：同一份实现，既能作为相机大画面，也能作为"地图大画面"时左上角的预览小窗
    val cameraPreviewSlot: @Composable (Modifier) -> Unit = { slotModifier ->
        AndroidView(
            factory = { viewContext ->
                PreviewView(viewContext).also { view ->
                    view.scaleType = PreviewView.ScaleType.FILL_CENTER
                    previewView = view
                }
            },
            modifier = slotModifier
        )
    }

    // 拍照失败提示：原实现errorMessage仅写入状态未展示，用户感知为“点了没反应”
    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let { error ->
            Toast.makeText(
                context,
                context.getString(R.string.camera_capture_failed) + ": $error",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // 实时姿态（方位角 + 俯仰角）
    val orientation = rememberDeviceOrientation()
    // ⚠️ 两个方位角口径，别互换（见 TrueNorth 的说明）：
    // - orientation.azimuth = 磁北，**存储口径**——只允许进 EXIF/XMP（ExifGpsDirection），
    //   界面上不要再直接用它；
    // - trueAzimuth = 真北，**显示口径**——十字标、底部方位读数、视锥、AR 叠加都用它。
    //   两者相差当地磁偏角（北京约 7.5°），混用会让"界面方位"系统性偏。
    // 水印也是"给人看的"，但它有自己的取数函数：走 WatermarkAzimuth（按坐标算 D），
    // 与成片渲染同一个函数，保证预览与成片逐位一致。计算放在 currentLocation 之后。
    val trueAzimuth = orientation.trueAzimuth

    // 实时定位（顶栏坐标读数 + 迷你地图跟随）：唯一来源是 LocationRepository——
    // 地图页订阅的是同一个单例，不再各自向 LocationManager 注册一套监听。
    // DisposableEffect 的 key 用 cameraGranted：权限「拒绝 → 授予」后必须重新 acquire，
    // 否则仓储会停在「无权限时干脆没注册」的状态（见 LocationRepositoryImpl.startListening）。
    // 关键：这里按**定位权限**屏蔽，而不是直接用仓储的值。
    // 仓储是单例、不在 release 时清零，权限被撤销后它仍握着最后一次读数——
    // 不屏蔽的话水印会继续写着「已经没有权限获取」的坐标。
    val rawLocation by locationRepository.location.collectAsStateWithLifecycle()
    val currentLocation = if (locationGranted) rawLocation else null

    // 任务 7.1：每来一个定位点就喂一次原点采集器（未设原点时才真正采集）。
    // 放在这一层而不是 AR 叠加层：AR 叠加层在"无姿态/未对齐/无选中要素"时会提前 return，
    // 把采集挂在那儿会导致"没选图斑就永远采不到原点"。
    LaunchedEffect(currentLocation) {
        onArFeedOrigin(currentLocation)
        onArRefreshAnchor()
    }
    // 水印方位（真北）：与成片渲染共用 WatermarkAzimuth，坐标取当前定位——
    // 无定位时退回磁北原值（无从算 D），与成片同一套回退规则。
    val watermarkAzimuth = WatermarkAzimuth.resolve(
        magneticAzimuthDeg = orientation.azimuth,
        latitude = currentLocation?.latitude,
        longitude = currentLocation?.longitude,
        altitudeM = currentLocation?.altitudeMeters
    )
    DisposableEffect(locationGranted) {
        if (locationGranted) locationRepository.acquire()
        onDispose { if (locationGranted) locationRepository.release() }
    }

    // 缩略图面板开关（初始值跟随设置里的"小地图"开关）
    var showThumbnail by remember { mutableStateOf(settings.showMiniMap) }
    // 主画面：false = 相机大画面（缩略图为地图）；true = 地图大画面（缩略图为相机预览小窗）
    var mainShowsMap by rememberSaveable { mutableStateOf(false) }

    // ---- 相机页几何点选图斑（v0.2.4）----
    // 会话内存态：命中结果只在本次点击里活，选中写回 AppViewModel 的 selectedSpot，
    // 不落 DataStore、不依赖 ID 字段唯一性（字段只决定归档目录名）。
    var spotCandidates by remember { mutableStateOf<List<SpotHitCandidate>?>(null) }
    // 容差第三个参数来自 InlineMapView（它才知道点击当时的 zoom）：相机页点选发生在大地图上，
    // 与地图页同一只手、同一块屏幕 → 点/线吸附必须同口径，否则「地图页能点中、相机页点不中」。
    val handleSpotTap: (Double, Double, Double) -> Unit = { lat, lon, snapToleranceMeters ->
        val hits = onHitSpots(lat, lon, snapToleranceMeters)
        // 12-05 批复：先判"命中已选要素 → 取消"，再判其他要素 → 切换，最后才是空白/多候选。
        // 身份判定与地图页同一份 [SpotReselectPolicy]，不在这里另写一套比法。
        val reselectIndex = com.example.xiaofucamera.core.SpotReselectPolicy
            .indexOfSelected(selectedSpot, hits)
        when {
            reselectIndex >= 0 -> {
                val hit = hits[reselectIndex]
                android.util.Log.i(
                    "XC_SpotTap",
                    "相机页 再次点击已选图斑 → 取消选择 layer=${hit.layerName} spot=${hit.spotId}"
                )
                onClearSelectedSpot()
                Toast.makeText(context, "已取消选择", Toast.LENGTH_SHORT).show()
            }
            hits.isEmpty() ->
                Toast.makeText(context, "该位置未命中图斑", Toast.LENGTH_SHORT).show()
            hits.size == 1 -> onSelectSpotHit(hits.first())
            else -> spotCandidates = hits
        }
    }

    // 地址水印：定位变化后异步逆地理编码（高德/天地图），结果供预览与拍照共用
    var resolvedAddress by remember { mutableStateOf<String?>(null) }
    val showAddress = settings.watermarkSettings.showAddress && settings.watermarkSettings.enabled
    LaunchedEffect(
        currentLocation,
        showAddress,
        locationGranted,
        settings.amapApiKey,
        settings.tiandituApiKey,
        settings.geocodeProvider
    ) {
        val loc = currentLocation
        // currentLocation 已被 locationGranted 屏蔽，这里再显式带上权限条件：
        // 无定位时不该向逆地理编码服务发请求（省流量、也不留「查了但没显示」的日志噪音）
        resolvedAddress = if (showAddress && locationGranted && loc != null) {
            onResolveAddress(loc.latitude, loc.longitude)
        } else {
            null
        }
    }

    // ---- v0.2.3 顶栏全屏化（相机页）----
    // 取景画面铺到状态栏下方：Scaffold 的窗口 inset 置 0，顶栏不再占位，
    // 改为浮在预览上的一块半透明底板（见下面 Box 末尾的 CameraTopBackdrop）。
    // 状态栏图标：取景画面整体偏暗，需要浅色（白）图标。
    // v0.2.3 r35 起本页不再自行设置（原「设值 + onDispose 还原」会与其它页竞争），
    // 统一由 AppNavHost 按路由设值且不还原。

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { _ ->
        if (!cameraGranted) {
            PermissionRequired(
                onGrant = {
                    // 用户点「授予」时同样一次带上定位：这是重新申请的窗口，不必再弹一次
                    permissionRequester.launch(requiredPermissions + locationPermissions)
                },
                modifier = Modifier
                    .statusBarsPadding()
                    .navigationBarsPadding()
            )
            return@Scaffold
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            if (mainShowsMap) {
                // 地图大画面（切换后）：相机预览缩到左上小窗
                InlineMapView(
                    settings = settings,
                    location = currentLocation,
                    orientation = orientation,
                    vectorLayers = vectorLayers,
                    mapLayers = mapLayers,
                    vectorLayerFlags = vectorLayerFlags,
                    selectedSpot = selectedSpot,
                    onTap = handleSpotTap,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                cameraPreviewSlot(
                    Modifier
                        .fillMaxSize()
                        .pointerInput(state.cameraFacing) {
                            detectTapGestures { point ->
                                onFocus(point.x, point.y, size.width, size.height)
                            }
                        }
                )
            }

            // 相机专属叠加层（网格 / 十字标 / 水印预览）只在大画面是相机时显示
            if (!mainShowsMap) {
                // AR 图斑叠加（MVP：只画选中图斑外环，无交互）。
                //
                // 总开关关掉时**整块不进入组合**——投影循环（SideEffect/remember 链）
                // 与右上角浮窗（方位角/俯仰角读数）一起消失，这才是真正省电：
                // 只把 Canvas 画成透明的话，投影与传感器采样仍在跑。
                // 判据统一走 [ArOverlaySwitch]，不要在 UI 里再写一份 `enabled &&`。
                //
                // 前置镜头不画：PreviewView 对前置画面做镜像，投影是按后置光学算的，
                // 叠加到镜像画面上会左右反——宁可没有，也不给反的。
                val arEnabled = settings.arLayerSettings.enabled
                val backCamera = state.cameraFacing == CameraFacing.BACK
                // 顶点下限跟着形态走：闭合环 3、开放折线 2（选中线要素时两个点就该画）
                val vertexCount = arSpotShape?.points?.size ?: 0
                val closed = arSpotShape?.closed ?: true
                // 0.6.2（R4）：原点模式显隐 = 设置开关 ‖ 自检段运行中。
                // ⛔ 只控显隐：精度门（MAX_ACCURACY_M=5.0）/确认弹窗/R9 计数/测试段写锚旁路全部不动；
                // 测试段强制可见（否则 ⑥ 没法做——与质量门旁路同一取舍）。
                val originModeUiEnabled = settings.originModeEnabled ||
                    com.example.xiaofucamera.core.test.TestModeRecorder.state
                        .collectAsStateWithLifecycle().value.running != null
                if (ArOverlaySwitch.shouldRender(arEnabled, backCamera, vertexCount, closed)) {
                    ArSpotOverlay(
                        originModeUiEnabled = originModeUiEnabled,
                        shape = arSpotShape,
                        ringColors = arSpotRingColors,
                        spotLabel = arSpotLabel,
                        location = currentLocation,
                        cameraProfile = cameraProfile,
                        zoomRatio = state.zoomRatio,
                        calibration = arCalibration,
                        onCalibrationStep = onArCalibrationStep,
                        onCalibrationReset = onArCalibrationReset,
                        onShiftAr = onArShift,
                        origin = arOrigin,
                        originProgress = arOriginProgress,
                        originReadiness = arOriginReadiness,
                        gateSession = gateSession
                            ?: com.example.xiaofucamera.core.ar.OriginGateSession(),
                        displayThresholds = displayThresholds,
                        originStationaryHint = originStationaryHint,
                        pendingLowPrecision = pendingLowPrecisionOrigin,
                        onConfirmLowPrecision = onConfirmLowPrecision,
                        onCancelLowPrecision = onCancelLowPrecision,
                        lockMode = arLockMode,
                        anchorFreshness = arAnchorFreshness,
                        anchor = arAnchor,
                        onSetOrigin = onArSetOrigin,
                        onSaveAnchor = onArSaveAnchor,
                        onCycleLockMode = onArCycleLockMode,
                        onApplyWalkCalibration = onApplyWalkCalibration,
                        pendingRestoreDeg = pendingRestoreDeg,
                        onConfirmRestore = onConfirmRestore,
                        headingMode = headingMode,
                        gyroAligned = gyroAligned,
                        gyroSupported = gyroSupported,
                        onOneTapAlign = onOneTapAlign,
                        onToggleHeadingMode = onToggleHeadingMode,
                        onDriftCorrection = onDriftCorrection,
                        onWalkAligned = onWalkAligned,
                        bridgeDatum = bridgeDatum,
                        onCalibrateDatum = onCalibrateDatum,
                        onClearDatum = onClearDatum,
                        onExportSyncLog = {
                            // SAF 建文件：不需要存储权限，用户自选落点（D2.5 CSV 导出）
                            runCatching {
                                syncExportLauncher.launch(
                                    "ar_sync_${System.currentTimeMillis()}.csv"
                                )
                            }
                        },
                        modifier = Modifier.matchParentSize()
                    )
                } else if (!arEnabled) {
                    // 现场判据：开不了/关掉了要能一眼从日志看出来（与「AR 环未绘制」区分）
                    LaunchedEffect(Unit) {
                        com.example.xiaofucamera.core.log.RenderKeyLog.i("AR 开关关闭：不绘制、不跑投影循环")
                    }
                }

                if (settings.showGridLines) {
                    GridLines(Modifier.matchParentSize())
                }

                // 十字标（中心位置与方向指示）
                if (settings.showCrosshair) {
                    CrosshairMarker(
                        directionDegrees = trueAzimuth,
                        modifier = Modifier.matchParentSize()
                    )
                }

                // 可拖动水印预览（与成片同一套文本 / 样式 / 位置语义）
                WatermarkPreview(
                    settings = settings.watermarkSettings,
                    location = currentLocation,
                    azimuth = watermarkAzimuth,
                    pitch = orientation.pitchFromVertical,
                    roll = orientation.roll,
                    address = resolvedAddress,
                    onPositionChange = onWatermarkPositionChange,
                    onOpenSettings = onOpenWatermarkSettings,
                    modifier = Modifier.matchParentSize()
                )
            }

            // 缩略图浮层（相机模式：地图缩略图；地图模式：相机预览小窗）
            if (showThumbnail) {
                ThumbnailPanel(
                    settings = settings,
                    location = currentLocation,
                    orientation = orientation,
                    mainShowsMap = mainShowsMap,
                    vectorLayers = vectorLayers,
                    mapLayers = mapLayers,
                    vectorLayerFlags = vectorLayerFlags,
                    selectedSpot = selectedSpot,
                    onOpenMap = onMap,
                    onToggleMainView = { mainShowsMap = !mainShowsMap },
                    cameraPreview = cameraPreviewSlot,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        // v0.2.3 顶栏全屏化：顶栏不再占位，改由这里自己让开状态栏 + 顶栏高度。
                        // 落点与旧版完全一致 = 状态栏下 64（按钮行）+ 12（原 12dp 边距），
                        // 即顶栏底板（64+8）下方再留 4dp；左边框 12dp 与水印默认 positionX 对齐
                        .statusBarsPadding()
                        .padding(start = 12.dp, top = 76.dp)
                )
            }

            // v0.2.1 第 10 件：图斑拍摄确认横幅（地图页跳转进来时显示，拍完自动返回地图）
            spotCaptureBanner?.let { banner ->
                Text(
                    text = banner,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        // 同样让开状态栏 + 顶栏高度（旧版靠 Scaffold 的 topBar padding）
                        .statusBarsPadding()
                        .padding(top = 76.dp)
                        .background(Color(0xCC1E88E5), RoundedCornerShape(16.dp))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    color = Color.White,
                    fontSize = 14.sp,
                    maxLines = 1
                )
            }

            // 右侧变焦条：屏幕高度有限，用自定义控件把"等效轨道"加倍——
            // 拖动灵敏度 0.5（手指移动 2px 只改变 1px 对应的变焦量），手感等同于轨道加长一倍
            if (state.maxZoomRatio > state.minZoomRatio + 0.01f) {
                val minZoom = state.minZoomRatio
                val maxZoom = state.maxZoomRatio
                val span = (maxZoom - minZoom).coerceAtLeast(0.01f)
                var zoomDragging by remember { mutableStateOf(false) }
                var dragZoomValue by remember { mutableFloatStateOf(state.zoomRatio) }
                val displayZoom = if (zoomDragging) dragZoomValue else state.zoomRatio
                val fraction = ((displayZoom - minZoom) / span).coerceIn(0f, 1f)

                Column(
                    modifier = Modifier
                        // 0.6.2（R2）：右→左。历史：角标面板（TopEnd）曾压住右侧变焦条
                        // （badge 面板注释有记载），0.6.1 后引导条/结果卡又都右对齐——
                        // 右侧已是三户共用，左侧 CenterStart 只有顶部小地图（TopStart），
                        // 垂直居中位置与其无纵向交集；与原点按钮（TopEnd）、引导条（顶部）
                        // 隔半屏，误触面不增。
                        .align(Alignment.CenterStart)
                        .padding(start = 4.dp)
                        .width(52.dp)
                        .height(100.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = String.format(Locale.CHINA, "%.1fx", displayZoom),
                        color = Color.White,
                        fontSize = 11.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    BoxWithConstraints(
                        modifier = Modifier
                            .width(52.dp)
                            .weight(1f)
                            .pointerInput(minZoom, maxZoom) {
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        zoomDragging = true
                                        dragZoomValue = state.zoomRatio
                                    },
                                    onDragEnd = { zoomDragging = false },
                                    onDragCancel = { zoomDragging = false }
                                ) { change, dragAmount ->
                                    change.consume()
                                    // 灵敏度 0.5：同样手指行程 → 一半变焦变化（等效轨道 ×2）
                                    val step = -dragAmount / (size.height * 2f) * span
                                    val next = (dragZoomValue + step).coerceIn(minZoom, maxZoom)
                                    dragZoomValue = next
                                    onZoomChange(next)
                                }
                            }
                    ) {
                        val barHeight = maxHeight
                        // 轨道
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .width(3.dp)
                                .fillMaxHeight()
                                .background(Color.White.copy(alpha = 0.4f), CircleShape)
                        )
                        // 已选区间（底部 → 当前）
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .width(3.dp)
                                .fillMaxHeight(fraction)
                                .background(Color.White, CircleShape)
                        )
                        // 滑块
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .offset(y = -(barHeight - 22.dp) * fraction)
                                .size(22.dp)
                                .background(Color.White, CircleShape)
                        )
                    }
                }
            }

            // 右下角迷你地图已移除：改为快门右侧的正方形地图缩略图按钮（点击进入地图）

            // 底部：快门按钮行 + 最下方居中的经纬度(DMS)/方位角读数（与原版图3一致）
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    // v0.2.3 顶栏全屏化：Scaffold 不再提供系统栏 padding，
                    // 底部快门行自己让开导航栏（位置与旧版一致）。
                    .navigationBarsPadding()
                    .padding(bottom = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                // 水印左对齐后贴着画面左下角，相册缩略图若留在快门左侧会压在水印上，
                // 因此改成「左侧占位 + 快门居中 + 相册在右」的对称布局
                Spacer(Modifier.size(56.dp))
                Button(
                    onClick = onCapture,
                    enabled = state.isReady && !state.isTakingPhoto,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White),
                    modifier = Modifier.size(76.dp)
                ) {
                    if (state.isTakingPhoto) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    } else {
                        Icon(
                            Icons.Default.CameraAlt,
                            stringResource(R.string.camera_capture_success),
                            tint = Color.Black
                        )
                    }
                }
                // 相册：正方形缩略图（原圆角/多边形改为直角方形）
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(RectangleShape)
                        .border(1.dp, Color.White, RectangleShape)
                        .clickable(onClick = onGallery),
                    contentAlignment = Alignment.Center
                ) {
                    if (latestPhotoUri == null) {
                        Icon(
                            Icons.Default.PhotoLibrary,
                            stringResource(R.string.gallery_title),
                            tint = Color.White
                        )
                    } else {
                        AsyncImage(
                            model = latestPhotoUri,
                            contentDescription = stringResource(R.string.gallery_title),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
                }

                // 底部居中：DMS 经纬度 + 方位角
                // 方位角只看传感器有没有数据，不再受「显示指南针」开关控制——那个开关只管
                // 顶栏罗盘指示，之前把它关掉后底部连方位角一起消失，看起来像功能坏了。
                val coordinateText = if (!settings.showLocationInfo) {
                    ""
                } else {
                    currentLocation?.let { loc ->
                        val direction = if (orientation.valid) {
                            "  " + directionName(trueAzimuth) + " " + (Math.round(trueAzimuth) % 360) + "°"
                        } else {
                            ""
                        }
                        // 顺序：经度在前、纬度在后、方位在最后
                        formatDms(loc.longitude, 'E', 'W') + " " +
                            formatDms(loc.latitude, 'N', 'S') + direction
                    } ?: "定位：无解"   // 0.6.2（R1）：无解占位——12-11 定因报告
                    // （tem/d68/状态栏消失定因_1211.md）：室内无定位解时整行渲染空串，
                    // 现场看起来像"栏坏了"；占位让"没解"成为可见信息。有解时逻辑不变。
                }
                Text(
                    text = coordinateText ?: "",
                    color = Color.White,
                    style = MaterialTheme.typography.bodySmall.copy(
                        shadow = Shadow(
                            color = Color.Black.copy(alpha = 0.8f),
                            offset = Offset(1f, 1f),
                            blurRadius = 4f
                        )
                    ),
                    maxLines = 1,
                    softWrap = false
                )
            }

            // ---- v0.2.3 顶栏全屏化（硬约束：5 个按钮的位置 / 间距 / 功能完全不动）----
            // 与旧 TopAppBar 的布局逐项对齐，只是换了"背景"：
            //   · 行高 64dp（M3 TopAppBar 内容区高度）、左右各 4dp 内边距（TopAppBar 的水平 padding）
            //   · 左侧菜单 48dp 触控区；右侧 闪光 40 / 水印 48 / 缩略图 40 / 设置 40，顺序与尺寸不变
            //   · 背景由「通栏不透明 Surface」换成「高度=按钮行+8dp 的半透明灰底板」，
            //     底板从状态栏下沿开始，故状态栏区域呈现纯取景画面
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
            ) {
                // 状态栏压暗条：取景可能是白墙/天空/白纸，纯白图标压上去会整体消失
                // （Android 11 实测：白色取景 + 白色时钟 = 时间看不见）。这里只在状态栏
                // 那一条加一层很淡的上深下浅渐变，任何场景下图标都可读；不影响按钮区。
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .windowInsetsTopHeight(WindowInsets.statusBars)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Black.copy(alpha = STATUS_BAR_SCRIM_ALPHA),
                                    Color.Transparent
                                )
                            )
                        )
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(TOP_BUTTON_ROW_HEIGHT + TOP_BACKDROP_BOTTOM_GAP)
                            .background(TOP_BACKDROP_COLOR)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(TOP_BUTTON_ROW_HEIGHT)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onOpenDrawer, modifier = Modifier.size(48.dp)) {
                            Icon(
                                Icons.Default.Menu,
                                stringResource(R.string.app_name),
                                tint = Color.White
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        // 闪光：4 种模式，图标随模式切换 + 激活态仅颜色高亮（不加晕圈背景，避免图标间互相压盖）
                        val flash = flashVisual(state.flashMode)
                        IconButton(
                            onClick = onToggleFlash,
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                flash.icon,
                                flashDescription(state),
                                tint = if (flash.active) FLASH_ACTIVE_TINT else Color.White
                            )
                        }
                        // 方位角读数已移至底部居中（与原版一致）
                        // 水印：单击直接进入水印设置浮窗（主入口），长按快速开关水印。
                        // 之所以把「设置」提到单击：长按是隐藏手势，真机上手按 40dp 的小图标
                        // 只要有几像素位移就会超出 touch slop，被判成单击（表现为「怎么长按都进不去」）。
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .combinedClickable(
                                    onClick = onOpenWatermarkSettings,
                                    onLongClick = onToggleWatermark
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Default.BrandingWatermark,
                                contentDescription = "水印设置（单击进入，长按开关水印）",
                                tint = if (settings.watermarkSettings.enabled) {
                                    WATERMARK_ON_TINT
                                } else {
                                    Color.White
                                }
                            )
                        }
                        // 九宫格按钮已按要求移除（网格跟随设置项）
                        // 缩略图面板开关（点击打开/再次点击关闭）
                        IconButton(
                            onClick = {
                                showThumbnail = !showThumbnail
                                // 关闭面板时若主画面是地图，相机预览就无处显示，顺带切回相机
                                if (!showThumbnail && mainShowsMap) mainShowsMap = false
                            },
                            modifier = Modifier.size(40.dp)
                        ) {
                            Icon(
                                Icons.Default.Map,
                                contentDescription = "缩略图",
                                tint = if (showThumbnail) WATERMARK_ON_TINT else Color.White
                            )
                        }
                        // AR 图斑叠加总开关（v0.2.4 用户批复：夹在「地图(缩略图)」与「设置」中间）
                        // 开 = 启用叠加与右上角浮窗；关 = 都不出现（含投影循环，省电）。
                        // 状态与设置页「AR 实景叠加」同一个 StateFlow，两处必然一致。
                        IconButton(onClick = onToggleArOverlay, modifier = Modifier.size(40.dp)) {
                            Icon(
                                Icons.Default.ViewInAr,
                                contentDescription = if (settings.arLayerSettings.enabled) {
                                    "关闭 AR 图斑叠加"
                                } else {
                                    "开启 AR 图斑叠加"
                                },
                                tint = if (ArOverlaySwitch.highlighted(settings.arLayerSettings.enabled)) {
                                    WATERMARK_ON_TINT
                                } else {
                                    Color.White
                                }
                            )
                        }
                        // 设置
                        IconButton(onClick = onSettings, modifier = Modifier.size(40.dp)) {
                            Icon(
                                Icons.Default.Settings,
                                stringResource(R.string.settings_title),
                                tint = Color.White
                            )
                        }
                    }
                }
            }

            // ---- v0.5.0（外业自检，临时脚手架）：步进引导条 ----
            // 盖在最上层，只占顶部一条：⑧ 要**看画面有没有动**、⑦ 要**看环出没出锥**，
            // 全屏引导页会把要观察的东西盖住。没选中测试项时它整块不进入组合，
            // 普通拍照路径一个像素都不受影响。
            //
            // 这里给的帧只用于**开始前的门槛检查**（精度/解龄/环在不在）；
            // 真正参与判定的帧由 `ArSpotOverlay` 上报（那里才有 final 与守卫状态）。
            TestGuideOverlay(
                frameProvider = {
                    val fix = currentLocation
                    if (fix == null) {
                        null
                    } else {
                        TestFrame(
                            wallMillis = System.currentTimeMillis(),
                            fixTimeMillis = fix.timeMillis,
                            rawLonDeg = fix.longitude,
                            rawLatDeg = fix.latitude,
                            finalLonDeg = fix.longitude,
                            finalLatDeg = fix.latitude,
                            accuracyM = fix.accuracyMeters.toDouble(),
                            speedMps = fix.speedMps ?: Double.NaN,
                            fixAgeMillis = arOriginReadiness.fixAgeMillis,
                            locStatus = arOriginReadiness.locationStatusText(),
                            originStatus = arOriginReadiness.originStatusText(arOriginProgress),
                            ringVisible = arSpotShape != null &&
                                settings.arLayerSettings.enabled &&
                                state.cameraFacing == CameraFacing.BACK
                        )
                    }
                }
            )
        }
    }

    // 多命中候选列表（叠在相机页之上，不占取景布局）
    spotCandidates?.let { candidates ->
        SpotCandidateDialog(
            candidates = candidates,
            onPick = { picked ->
                spotCandidates = null
                onSelectSpotHit(picked)
            },
            onDismiss = { spotCandidates = null }
        )
    }
}

// ---- v0.2.3 相机顶栏（全屏化后）的视觉常量 ----
/** 按钮行高：与原 M3 TopAppBar 内容区同高，改它等于改变 5 个按钮的垂直位置（硬约束，勿动）。 */
private val TOP_BUTTON_ROW_HEIGHT = 64.dp
/** 底板比按钮行多出的下边距（口径：刚好包住按钮下底边并留少量边距）。 */
private val TOP_BACKDROP_BOTTOM_GAP = 8.dp
/** 底板 alpha：与地图页悬浮按钮底衬保持一致（MapScreen 的 FloatingCircleButton / 左侧工具组均 0.92f）。 */
private const val TOP_BACKDROP_ALPHA = 0.92f
/** 底板颜色：半透明深灰——取景画面深浅都有，灰底压住才保证白图标恒可读。 */
private val TOP_BACKDROP_COLOR = Color(0xFF2B2B2B).copy(alpha = TOP_BACKDROP_ALPHA)
/** 状态栏压暗条顶部 alpha：白色取景下白图标/白时钟会整体消失，压一层淡黑保证可读。 */
private const val STATUS_BAR_SCRIM_ALPHA = 0.45f
/** 闪光激活态（原 0xFFF57C00 在深灰底上偏暗，提亮一档，色相不变）。 */
private val FLASH_ACTIVE_TINT = Color(0xFFFFB74D)
/** 水印开启 / 缩略图打开态（原 0xFF1976D2 同上，提亮一档）。 */
private val WATERMARK_ON_TINT = Color(0xFF64B5F6)

/** 十进制度 → 度分秒（DMS），如 29.6075 → 29°36'27"N。 */
private fun formatDms(value: Double, positiveHemisphere: Char, negativeHemisphere: Char): String {
    val hemisphere = if (value >= 0) positiveHemisphere else negativeHemisphere
    val abs = kotlin.math.abs(value)
    var degrees = abs.toInt()
    var minutes = ((abs - degrees) * 60).toInt()
    var seconds = Math.round(((abs - degrees) * 60 - minutes) * 60)
    if (seconds == 60L) { seconds = 0; minutes += 1 }
    if (minutes == 60) { minutes = 0; degrees += 1 }
    return "%d°%02d'%02d\"%c".format(Locale.CHINA, degrees, minutes, seconds, hemisphere)
}

/**
 * KML/KMZ/任务包图层里「当前选中图斑」的要素下标（-1 = 无）。
 *
 * 这类图层没有要素下标直传的语义（导入时要素名被清洗成 spotId 落进任务包），
 * 所以高亮按 spotId 反查：选中状态里存的 packName + spotId 正好是导入时的同一对值。
 */
internal fun kmlHighlightIndex(
    layer: com.example.xiaofucamera.domain.model.MapLayer,
    selection: SelectedSpot?
): Int = com.example.xiaofucamera.core.MapLayerHighlightIndex.indexOf(layer, selection)

/** 方位角 → 八方位名（北/东北/东…）。 */
private fun directionName(deg: Float): String {
    val names = listOf("北", "东北", "东", "东南", "南", "西南", "西", "西北")
    val index = (((deg % 360f + 360f) % 360f) / 45f).roundToInt() % 8
    return names[index]
}

@Composable
private fun PermissionRequired(onGrant: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(stringResource(R.string.permission_camera_required))
        Button(onClick = onGrant, modifier = Modifier.padding(top = 16.dp)) {
            Text(stringResource(R.string.permission_grant))
        }
    }
}

@Composable
private fun GridLines(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val color = Color.White.copy(alpha = 0.45f)
        drawLine(color, Offset(size.width / 3f, 0f), Offset(size.width / 3f, size.height))
        drawLine(color, Offset(size.width * 2f / 3f, 0f), Offset(size.width * 2f / 3f, size.height))
        drawLine(color, Offset(0f, size.height / 3f), Offset(size.width, size.height / 3f))
        drawLine(color, Offset(0f, size.height * 2f / 3f), Offset(size.width, size.height * 2f / 3f))
    }
}

/** 十字标：预览中心画白色十字 + 小圆点，上方标注当前方位角。 */
@Composable
private fun CrosshairMarker(directionDegrees: Float, modifier: Modifier = Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(56.dp)) {
            val color = Color.White.copy(alpha = 0.85f)
            val c = Offset(size.width / 2f, size.height / 2f)
            val arm = size.minDimension / 2f - 6.dp.toPx()
            drawLine(color, Offset(c.x - arm, c.y), Offset(c.x - 8.dp.toPx(), c.y), 2f)
            drawLine(color, Offset(c.x + 8.dp.toPx(), c.y), Offset(c.x + arm, c.y), 2f)
            drawLine(color, Offset(c.x, c.y - arm), Offset(c.x, c.y - 8.dp.toPx()), 2f)
            drawLine(color, Offset(c.x, c.y + 8.dp.toPx()), Offset(c.x, c.y + arm), 2f)
            drawCircle(color, radius = 3.dp.toPx(), center = c)
        }
        Text(
            text = (Math.round(directionDegrees) % 360).toString() + "°",
            color = Color.White,
            style = MaterialTheme.typography.labelSmall.copy(
                shadow = Shadow(
                    color = Color.Black.copy(alpha = 0.8f),
                    offset = Offset(1f, 1f),
                    blurRadius = 4f
                )
            ),
            modifier = Modifier.padding(bottom = 40.dp)
        )
    }
}

@Composable
private fun flashDescription(state: CameraState): String = when (state.flashMode) {
    FlashMode.OFF -> stringResource(R.string.camera_flash_off)
    FlashMode.FLASH -> stringResource(R.string.camera_flash_on)
    FlashMode.TORCH -> stringResource(R.string.camera_flash_torch)
    FlashMode.AUTO -> stringResource(R.string.camera_flash_auto)
}

/** 闪光模式对应的图标与激活态（4 种模式各自不同图标 + 高亮）。 */
private data class FlashVisual(val icon: ImageVector, val active: Boolean)

private fun flashVisual(mode: FlashMode): FlashVisual = when (mode) {
    FlashMode.OFF -> FlashVisual(Icons.Default.FlashOff, false)
    FlashMode.FLASH -> FlashVisual(Icons.Default.FlashOn, true)
    FlashMode.TORCH -> FlashVisual(Icons.Default.FlashlightOn, true)
    FlashMode.AUTO -> FlashVisual(Icons.Default.FlashAuto, true)
}

private fun bindCamera(
    context: Context,
    executor: Executor,
    lifecycleOwner: LifecycleOwner,
    previewView: PreviewView,
    facing: CameraFacing,
    onCameraReady: (Camera) -> Unit,
    onPreviewResolution: (Int, Int) -> Unit = { _, _ -> },
    onImageCaptureReady: (ImageCapture) -> Unit
) {
    val providerFuture = ProcessCameraProvider.getInstance(context)
    providerFuture.addListener(
        {
            runCatching {
                val provider = providerFuture.get()
                // 显式锁 4:3，不靠 CameraX 默认（"靠声明，不靠默认"）。
                // AR 叠加的内参按「预览流与传感器同长宽比」换算：传感器是 4:3，
                // 预览若被落到 16:9，垂直视场就与实际不符 → 表现为"水平贴合、垂直整体缩放错"。
                // FALLBACK_AUTO_STRATEGY 仍允许极端机型回退，不会因为强制 4:3 而绑不上流。
                val preview = Preview.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setAspectRatioStrategy(
                                AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
                            )
                            .build()
                    )
                    .build()
                    .also { useCase ->
                        useCase.setSurfaceProvider(previewView.surfaceProvider)
                    }
                val imageCapture = ImageCapture.Builder().build()
                val selector = if (facing == CameraFacing.BACK) {
                    CameraSelector.DEFAULT_BACK_CAMERA
                } else {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                }
                provider.unbindAll()
                val camera = provider.bindToLifecycle(
                    lifecycleOwner,
                    selector,
                    preview,
                    imageCapture
                )
                onImageCaptureReady(imageCapture)
                onCameraReady(camera)
                // 预览流实际分辨率（FOV 校验用）：CameraX 1.3.1 只能从 Preview 用例取
                preview.resolutionInfo?.resolution?.let {
                    onPreviewResolution(it.width, it.height)
                }
            }
        },
        executor
    )
}

/**
 * 相机页内嵌地图（切换后的"地图大画面"）：
 * 底图 + 已加载矢量图层 + 当前位置蓝点 + 黄色视锥，支持双指缩放与拖动；
 * 首次定位后以 17 级居中。
 *
 * v0.2.4 断线修复：此前这里只画底图 + 蓝点 + 视锥，**已加载图层完全不画**——
 * 地图页看得到图斑、切到相机页就消失。现按地图页同一份筛选规则
 * （[MapLayerDisplayRules]）与同一批 StateFlow 渲染，不持副本。
 */
@Composable
private fun InlineMapView(
    settings: AppSettings,
    location: GeoFix?,
    orientation: DeviceOrientation,
    vectorLayers: List<com.example.xiaofucamera.domain.model.VectorSpotLayer>,
    mapLayers: List<com.example.xiaofucamera.domain.model.MapLayer>,
    vectorLayerFlags: Map<String, VectorLayerPrefs.Flags>,
    selectedSpot: SelectedSpot?,
    /**
     * 单指点击回调（经纬度 + 点/线吸附容差米）；null = 不接管点击（缩略图用）。
     * 容差在这里换算而不是在调用方：**只有这个 MapView 知道点击当时的 zoom**。
     */
    onTap: ((Double, Double, Double) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    // 与地图页共用同一套 MapView 标准配置（底图源 / 多点触控 / 隐藏缩放按钮 / 初始缩放与中心）
    val mapView = remember {
        MapViewFactory.create(context, settings.mapBaseLayer, settings.tiandituApiKey)
    }
    var marker by remember { mutableStateOf<Marker?>(null) }
    var frustum by remember { mutableStateOf<FrustumOverlay?>(null) }

    AndroidView(
        factory = {
            mapView.apply {
                val dot = LocationConeDrawable(
                    context.resources.displayMetrics.density,
                    drawCone = false
                )
                val locationMarker = Marker(this).apply {
                    icon = dot
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                    setInfoWindow(null)
                }
                val foot = FrustumOverlay(context)
                overlays.add(foot)
                overlays.add(locationMarker)
                marker = locationMarker
                frustum = foot
            }
        },
        modifier = modifier
    )

    // 缩略图跟随设置里的底图切换（原先只在首次配置时设过一次，改底图后缩略图不会变）
    DisposableEffect(settings.mapBaseLayer, settings.tiandituApiKey) {
        MapViewFactory.applyTileSource(mapView, settings.mapBaseLayer, settings.tiandituApiKey)
        onDispose { }
    }

    DisposableEffect(mapView) {
        mapView.onResume()
        onDispose { mapView.onPause() }
    }

    // ---- r56c：这个 MapView 的三级渲染管线（分桶 + 视口裁剪 + 后台构建）----
    // 不接的话 1 万要素仍是逐要素绘制（840ms/帧），触摸事件被吞，
    // 表现就是 r56b 记录的「小地图/相机页大地图点不动」。
    val renderPipeline =
        com.example.xiaofucamera.presentation.screen.render.rememberLayerRenderPipeline(mapView)

    // ---- 已加载图层渲染（与地图页同源、同规则）----
    // 插入索引 0：矢量在下、视锥与定位点在上（osmdroid 列表序 = 绘制序）
    //
    // ⚠️ `onTap` 绝不能进 key：它是 CameraScreen 每次重组都新建的 lambda，
    // 进了 key 就等于"每帧重建一遍 overlay 列表"——真机实测 2 秒重建 248 次
    // （MATE 20 Pro），主线程被 invalidate + removeAll/addAll 占满，触摸事件被吞。
    // 用 rememberUpdatedState 拿稳定引用，lambda 内部读 `.value` 永远是最新回调。
    val tapCallback = rememberUpdatedState(onTap)
    val hasTap = onTap != null
    DisposableEffect(vectorLayers, mapLayers, vectorLayerFlags, selectedSpot, hasTap) {
        mapView.overlays.removeAll {
            it is VectorLayerOverlay || it is FeatureOverlay || it is SpotTapOverlay
        }
        val layerOverlays = ArrayList<org.osmdroid.views.overlay.Overlay>()
        val targets = ArrayList<com.example.xiaofucamera.presentation.screen.render.RenderTarget>()
        // 现场回退开关：关掉后相机页也回到逐要素绘制（与地图页同一口径）
        val bucketsOn =
            com.example.xiaofucamera.data.persistence.MapRenderPrefs.isBucketsEnabled(context)
        MapLayerDisplayRules.visibleMapLayers(mapLayers).forEach { layer ->
            val overlay = FeatureOverlay(context, layer.color).apply {
                features = layer.features
                highlightIndex = kmlHighlightIndex(layer, selectedSpot)
                label = layer.label
                symbol = layer.symbol
            }
            layerOverlays.add(overlay)
            com.example.xiaofucamera.presentation.screen.render
                .renderTargetOf(layer, overlay, bucketsOn)?.let { targets.add(it) }
        }
        MapLayerDisplayRules.visibleVectorLayers(vectorLayers, vectorLayerFlags).forEach { layer ->
            val selIdx = selectedSpot
                ?.takeIf { it.packName == layer.layerName }
                ?.let { SelectedFeatureResolver.indexOf(it, layer) } ?: -1
            layerOverlays.add(VectorLayerOverlay(context, layer, selIdx))
        }
        mapView.overlays.addAll(0, layerOverlays)
        renderPipeline.setTargets(targets)
        if (hasTap) {
            // 索引 0 = 事件派发最后（与地图页 SpotTapOverlay 同口径）：不抢图层自身的点击
            // 点/线吸附容差在**这里**换算：只有 MapView 知道点击当时的 zoom。
            // 与地图页同一口径（24dp × density × metersPerPixel，低 zoom 由 TapTolerance
            // 的守卫归零 → 退回精确 PIP）。相机页此前不传容差（恒 0）→ 点/线永远点不中。
            val tapDensity = context.resources.displayMetrics.density
            mapView.overlays.add(0, SpotTapOverlay { lat, lon ->
                val snapToleranceMeters =
                    com.example.xiaofucamera.data.spot.TapTolerance
                        .pointToleranceMeters(lat, mapView.zoomLevelDouble, tapDensity)
                tapCallback.value?.invoke(lat, lon, snapToleranceMeters)
            })
        }
        android.util.Log.i(
            "XC_SpotTap",
            "相机页大地图 overlay 挂载：总数=${mapView.overlays.size}" +
                " 图层=${layerOverlays.size} 点选=${if (hasTap) "已挂" else "未挂"}"
        )
        mapView.invalidate()
        onDispose { }
    }

    // 方位角每变化 5° 才刷新一次，避免传感器高频回调导致地图重绘
    // 5° 节流也用真北：视锥转角直接来自这个值，用磁北会让锥体整体偏一个磁偏角
    val azimuthStep = (orientation.trueAzimuth / 5f).toInt()
    var centered by remember { mutableStateOf(false) }
    LaunchedEffect(location, azimuthStep) {
        val loc = location ?: return@LaunchedEffect
        marker?.position = GeoPoint(loc.latitude, loc.longitude)
        frustum?.update(
            GeoPoint(loc.latitude, loc.longitude),
            orientation.trueAzimuth,
            orientation.pitchFromVertical
        )
        if (!centered) {
            mapView.controller.setZoom(17.0)
            mapView.controller.animateTo(GeoPoint(loc.latitude, loc.longitude))
            centered = true
        }
        mapView.invalidate()
    }
}
