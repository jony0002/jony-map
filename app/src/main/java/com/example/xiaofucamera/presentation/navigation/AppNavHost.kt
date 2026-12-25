package com.example.xiaofucamera.presentation.navigation

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.example.xiaofucamera.R
import com.example.xiaofucamera.core.PointInPolygon
import com.example.xiaofucamera.core.ar.ArSpotShape
import com.example.xiaofucamera.domain.model.FlashMode
import com.example.xiaofucamera.presentation.screen.AboutScreen
import com.example.xiaofucamera.presentation.screen.CameraScreen
import com.example.xiaofucamera.presentation.screen.FolderSelectionDrawer
import com.example.xiaofucamera.presentation.screen.GalleryScreen
import com.example.xiaofucamera.presentation.screen.MapScreen
import com.example.xiaofucamera.presentation.screen.PermissionDescriptionScreen
import com.example.xiaofucamera.presentation.screen.PhotoViewerScreen
import com.example.xiaofucamera.presentation.screen.PrivacyPolicyScreen
import com.example.xiaofucamera.presentation.screen.SettingsScreen
import com.example.xiaofucamera.presentation.screen.SplashScreen
import com.example.xiaofucamera.presentation.screen.SpotAttributeScreen
import com.example.xiaofucamera.presentation.screen.UserAgreementScreen
import com.example.xiaofucamera.presentation.screen.WatermarkSettingsPanel
import com.example.xiaofucamera.presentation.viewmodel.AppViewModel
import com.example.xiaofucamera.presentation.viewmodel.CameraViewModel
import com.example.xiaofucamera.presentation.viewmodel.MapViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AppNavHost(
    navController: NavHostController,
    appViewModel: AppViewModel,
    modifier: Modifier = Modifier
) {
    val settings by appViewModel.settings.collectAsStateWithLifecycle()
    val galleryViewMode by appViewModel.galleryViewMode.collectAsStateWithLifecycle()
    val gallerySortOrder by appViewModel.gallerySortOrder.collectAsStateWithLifecycle()
    val selectedFolderPath by appViewModel.selectedFolderPath.collectAsStateWithLifecycle()
    val photos by appViewModel.photos.collectAsStateWithLifecycle()
    val latestPhotoUri by appViewModel.latestPhotoUri.collectAsStateWithLifecycle()
    val currentPhotoExif by appViewModel.currentPhotoExif.collectAsStateWithLifecycle()
    val mapLayers by appViewModel.mapLayers.collectAsStateWithLifecycle()
    // r56b：图层文件格式回退开关（设置页可见可切）
    val mapLayerWriteFormatV1 by appViewModel.mapLayerWriteFormatV1.collectAsStateWithLifecycle()
    // r56c：分桶渲染开关（关 = 逐要素绘制，r55 行为）
    val mapRenderBuckets by appViewModel.mapRenderBuckets.collectAsStateWithLifecycle()
    val folderTree by appViewModel.folders.collectAsStateWithLifecycle()
    val pendingSelectFolderId by
        appViewModel.pendingSelectFolderId.collectAsStateWithLifecycle()
    val spotPacks by appViewModel.spotPacks.collectAsStateWithLifecycle()
    val vectorLayers by appViewModel.vectorLayers.collectAsStateWithLifecycle()
    val selectedSpot by appViewModel.selectedSpot.collectAsStateWithLifecycle()
    // AR 现场微调偏移（朝向持久化 + 场地作用域恢复；高度仍会话态）：与相机页角标步进器同源
    val arCalibration by appViewModel.arCalibration.collectAsStateWithLifecycle()
    // 任务 7：世界原点 / 锚点 / 锁线
    val arOrigin by appViewModel.arOrigin.collectAsStateWithLifecycle()
    val arOriginProgress by appViewModel.arOriginProgress.collectAsStateWithLifecycle()
    val arOriginRestored by appViewModel.arOriginRestored.collectAsStateWithLifecycle()
    // v0.3.6：「能不能设原点」的唯一来源（与按钮同一判据）。进度条从此只做展示。
    val arOriginReadiness by appViewModel.arOriginReadiness.collectAsStateWithLifecycle()
    // ---- V1.5-004（12-15 R30）：会话门 / 三档阈值 / 站定采集 / 低精度确认 ----
    val displayThresholds by appViewModel.displayThresholds.collectAsStateWithLifecycle()
    val originStationaryHint by appViewModel.originStationaryHint.collectAsStateWithLifecycle()
    val pendingLowPrecisionOrigin by appViewModel.pendingLowPrecisionOrigin.collectAsStateWithLifecycle()
    val arAnchorFreshness by appViewModel.arAnchorFreshness.collectAsStateWithLifecycle()
    val arAnchor by appViewModel.arAnchor.collectAsStateWithLifecycle()
    val arLockMode by appViewModel.positionLockMode.collectAsStateWithLifecycle()
    val headingMode by appViewModel.headingMode.collectAsStateWithLifecycle()
    val gyroAligned by appViewModel.gyroAligned.collectAsStateWithLifecycle()
    val pendingRestoreDeg by appViewModel.pendingRestoreDeg.collectAsStateWithLifecycle()
    // 3D 桥面基准（v0.2.6 / P0-2）：null = 未标定，3D 线跟随相机高程
    val bridgeDatum by appViewModel.bridgeDatum.collectAsStateWithLifecycle()
    val vectorWorkBusy by appViewModel.vectorWorkBusy.collectAsStateWithLifecycle()
    val vectorLayerFlags by appViewModel.vectorLayerFlags.collectAsStateWithLifecycle()
    val idFieldRebuildDone by appViewModel.idFieldRebuildDone.collectAsStateWithLifecycle()
    // 修 R17-1：字段重建失败信号（与 done 对称，避免进度框永久停留）
    val idFieldRebuildError by appViewModel.idFieldRebuildError.collectAsStateWithLifecycle()
    // v0.2.1 第 10 件：地图页「拍照」→ 相机页预览确认的图斑上下文
    val pendingSpotCapture by appViewModel.pendingSpotCapture.collectAsStateWithLifecycle()
    // v0.2.1 第 12 件：照片标记层（磁盘扫描 + EXIF 索引缓存 + 分组）
    val photoMarkGroups by appViewModel.photoMarkGroups.collectAsStateWithLifecycle()
    val photoMarkBusy by appViewModel.photoMarkBusy.collectAsStateWithLifecycle()
    // v0.2.2 子项②：照片标记层按图层两开关（加载照片 / 地图显示）
    val photoMarkLayerFlags by appViewModel.photoMarkLayerFlags.collectAsStateWithLifecycle()
    // v0.2.2 追加批次第 5 件：照片归档页「选择图层」（null = 全部；直接拍照常驻由页面兜底）
    var galleryArchiveLayer by remember { mutableStateOf<String?>(null) }
    val archiveLayerNames = remember(photoMarkGroups, vectorLayers, spotPacks) {
        (photoMarkGroups.map { it.name }.filter {
            it != com.example.xiaofucamera.data.photomark.PhotoMarkScanner.GROUP_UNLOCATED
        } + vectorLayers.map { it.layerName } + spotPacks.map { it.packName })
            .distinct()
            .sorted()
    }
    val currentLocation by appViewModel.locationRepository.location.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // 第二轮质检 EXC-1：错误消息 → Snackbar（AppViewModel.reportFailure 的可见出口）
    val errorMessage by appViewModel.errorMessage.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    // v0.2.3（hwbk 方案 B）：设置页「原图备份清理」的数据源
    val hwbkBackups by appViewModel.hwbkBackups.collectAsStateWithLifecycle()
    val hwbkBusy by appViewModel.hwbkBusy.collectAsStateWithLifecycle()
    // r36：SAF 目录授权（系统限制——EMUI 按包归属拦第三方 unlink，只能走授权通道）
    val hwbkSafAuthorized by appViewModel.hwbkSafAuthorized.collectAsStateWithLifecycle()
    val hwbkContext = LocalContext.current
    val hwbkTreeLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                hwbkContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }.onFailure { Log.e("XC_App", "hwbk SAF 持久化授权失败 uri=$uri", it) }
            appViewModel.setHwbkTreeUri(uri.toString())
        }
    }
    LaunchedEffect(errorMessage) {
        val message = errorMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(
            message = message,
            withDismissAction = true,
            duration = SnackbarDuration.Long
        )
        appViewModel.clearError()
    }

    // 抽屉改为自绘 overlay：只能通过汉堡按钮打开，无侧滑手势。
    // 打开时以磁盘为准同步一次文件夹树，清掉外部删除留下的幽灵节点（如 001 已删但下拉还在）。
    var drawerOpen by remember { mutableStateOf(false) }
    val openDrawer: () -> Unit = {
        drawerOpen = true
        appViewModel.syncFoldersFromDisk()
    }
    // 水印设置浮窗：相机页长按水印按钮、设置页「水印设置」都可以打开
    var watermarkPanelOpen by remember { mutableStateOf(false) }
    val openWatermarkSettings: () -> Unit = { watermarkPanelOpen = true }
    val navigateAndClose: (String) -> Unit = { route ->
        drawerOpen = false
        if (route == NavRoutes.Gallery.route || route == NavRoutes.MapView.route) {
            appViewModel.loadPhotos()
        }
        navController.navigate(route)
    }

    // 抽屉打开时，返回键只关闭抽屉，不退出应用
    BackHandler(enabled = drawerOpen) { drawerOpen = false }

    // 块1（R1 补）：地图首屏（栈底）系统返回键 = 双击退出确认，不误退。
    // 只在 MapView 是栈底（previousBackStackEntry == null）时拦截；其它页面/栈中返回仍走系统默认回退。
    val mapBackEntry by navController.currentBackStackEntryAsState()
    val mapAtRoot = mapBackEntry?.destination?.route == NavRoutes.MapView.route &&
        navController.previousBackStackEntry == null
    var lastMapBackAt by remember { mutableStateOf(0L) }
    BackHandler(enabled = mapAtRoot) {
        val now = System.currentTimeMillis()
        if (com.example.xiaofucamera.core.MapExitRules.shouldExit(lastMapBackAt, now)) {
            (context as? Activity)?.finish()
        } else {
            lastMapBackAt = now
            Toast.makeText(
                context,
                com.example.xiaofucamera.core.MapExitRules.EXIT_HINT,
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    // ---- v0.2.3 r35：状态栏图标集中决策（全应用唯一设值点）----
    // 原实现是「各页面进页设值 + 离页还原 previous」，在 Compose 导航下必然竞争：
    // 切页时新页先组合、旧页后 dispose，旧页保存的 previous 会把新页刚设的值踩回，
    // 实测表现为地图页强制浅色被相机页的还原动作覆盖成深色（图标发黑）。
    // 改为只在这里按当前路由设值、任何页面都不还原。
    StatusBarAppearance(
        route = navController.currentBackStackEntryAsState().value?.destination?.route,
        drawerOpen = drawerOpen
    )

    Box(modifier.fillMaxSize()) {
    NavHost(
        navController = navController,
        startDestination = NavRoutes.Splash.route,
        modifier = modifier
    ) {
        // 启动引导页：显示图标与应用名，1.5s 后进入相机页
        composable(NavRoutes.Splash.route) {
            SplashScreen(
                onFinished = {
                    // 块1（R1）：首屏 = 地图页（栈底 MapView）
                    navController.navigate(NavRoutes.MapView.route) {
                        popUpTo(NavRoutes.Splash.route) { inclusive = true }
                    }
                }
            )
        }

        composable(NavRoutes.Camera.route) {
            val cameraViewModel: CameraViewModel = hiltViewModel()
            val cameraState by cameraViewModel.uiState.collectAsStateWithLifecycle()
            val lastCapturedUri by cameraViewModel.lastCapturedUri.collectAsStateWithLifecycle()
            // AR 叠加：相机物理档案（随绑定刷新）+ 选中图斑外环（磁盘读取，必须离主线程）
            val arCameraProfile by cameraViewModel.cameraProfile.collectAsStateWithLifecycle()
            var arSpotShape by remember { mutableStateOf<ArSpotShape?>(null) }
            // r55c：AR 环色跟图层符号走（null = 老图层，沿用旧品红）
            var arSpotRingColors by remember {
                mutableStateOf<com.example.xiaofucamera.core.symbol.ArRingColors?>(null)
            }
            // 0.6.3（⑨）：贴边提示的图斑编号（显示口径 = spotId，与地图页高亮/属性页同源）。
            // 赋值与 shape 同一个 LaunchedEffect、同分支——label 变化必然伴随 shape 变化。
            var arSpotLabel by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(selectedSpot) {
                // 选中图斑变化才重算一次；不能放在组合期——originalRing() 会读 .shp 文件
                val selection = selectedSpot
                if (selection == null) {
                    arSpotShape = null
                    arSpotRingColors = null
                    arSpotLabel = null
                    com.example.xiaofucamera.core.log.RenderKeyLog.i("AR 环：无选中图斑（不绘制）")
                } else {
                    // r52：点/线也要出 AR（选中闭环）。selectedSpotArShape 会把点展开成
                    // 小方环；线保持折线（不展开成细带），面仍走既有外环链路。
                    val shape = withContext(Dispatchers.IO) { appViewModel.selectedSpotArShape() }
                    arSpotShape = shape
                    // 环色与地图同源（同一份 SymbolSet）；纯内存查表，不需要 IO
                    arSpotRingColors = appViewModel.selectedSpotRingColors()
                    // 0.6.3（⑨）：编号取显示口径 spotId（非 rawSpotId——与属性页显示同源）
                    arSpotLabel = selection.spotId
                    // 现场排查唯一信号：环为什么没出来（无几何 / 下标对不上 / 正常）。
                    // 形态也打出来：现场"线变成两条边"和"线画成闭合框"光看屏幕分不清，
                    // 一条日志就能确认走的是折线还是环。
                    com.example.xiaofucamera.core.log.RenderKeyLog.i(
                        if (shape == null) {
                            "AR 环解析失败：layer=${selection.packName} " +
                                "spot=${selection.spotId} idx=${selection.featureIndex ?: "-"}" +
                                "（几何不存在或要素下标对不上）"
                        } else {
                            "AR 环：layer=${selection.packName} spot=${selection.spotId} " +
                                "形态=${if (shape.closed) "闭合环" else "折线"} " +
                                "顶点=${shape.points.size}"
                        }
                    )
                }
            }

            LaunchedEffect(Unit) { appViewModel.loadPhotos() }
            LaunchedEffect(lastCapturedUri) {
                if (lastCapturedUri != null) {
                    appViewModel.loadLatestPhoto()
                    appViewModel.loadPhotos()
                    // 收尾批次第 2 件：拍照落盘事件 → 整盘增量扫描（磁盘列举 ms 级、
                    // EXIF 只读新/变更文件）——新照片落在两层深图斑目录也必须出现
                    appViewModel.refreshPhotoMarks()
                }
            }
            // 闪光灯：每次进入相机页（含冷启）一律回 OFF，**不记忆上次状态**
            // （12-05 用户真机批复）。原先这里按 `settings.defaultFlashMode` 恢复，
            // 设备上只要残留过 FLASH/TORCH，一进页面就亮灯且关不掉观感——
            // 默认值必须是 OFF，而不是"上次用的那个"。
            // 注意：`settings.defaultFlashMode` 已彻底退役——设置页入口、VM 与仓储写入
            // 方法一并删除（12-05 批复），键保留不清理（无消费点，已失效无害）。
            LaunchedEffect(Unit) {
                cameraViewModel.setFlashMode(FlashMode.OFF)
            }
            // 块1（R1 拍板 UQ-12）：普通拍照进相机默认 AR 关；未授权不初始化 AR 数据流（FeatureGate 占位）
            LaunchedEffect(Unit) {
                if (!com.example.xiaofucamera.core.FeatureGate.isProUnlocked() &&
                    settings.arLayerSettings.enabled
                ) {
                    appViewModel.setARLayerSettings(settings.arLayerSettings.copy(enabled = false))
                }
            }

            // ---- v0.2.1 第 10 件：地图页跳来的图斑拍摄确认 ----
            // 有上下文且拍成 → 短暂停留让反馈可见后自动返回地图（返回后
            // MapScreen 重建，照片计数经 loadPhotos 刷新，视野由 r5 机制恢复）；
            // 未拍直接离开（返回键/切页）→ 兜底清空上下文，防残留横幅。
            // ⚠️ 时序：consume 必须放在 popBackStack 之后——若先 consume 置空
            // StateFlow，pendingSpotCapture 作 key 的 effect 会当场自我取消
            // （v0.2 验收期同款坑），协程死在 delay 上，返回永远不发生。
            var spotCaptureHandled by remember { mutableStateOf(false) }
            LaunchedEffect(lastCapturedUri) {
                val spotId = appViewModel.pendingSpotCapture.value ?: return@LaunchedEffect
                if (spotCaptureHandled || lastCapturedUri == null) return@LaunchedEffect
                spotCaptureHandled = true
                kotlinx.coroutines.delay(800)
                navController.popBackStack()
                appViewModel.consumePendingSpotCapture()
            }
            DisposableEffect(Unit) {
                onDispose {
                    if (!spotCaptureHandled) appViewModel.consumePendingSpotCapture()
                }
            }

            CameraScreen(
                state = cameraState,
                settings = settings,
                selectedFolderPath = selectedFolderPath,
                latestPhotoUri = latestPhotoUri,
                spotCaptureBanner = pendingSpotCapture?.let { "图斑 $it · 确认拍摄" },
                arSpotShape = arSpotShape,
                arSpotRingColors = arSpotRingColors,
                arSpotLabel = arSpotLabel,
                cameraProfile = arCameraProfile,
                // v0.2.4 断线修复：相机页小地图与地图页**同源**（同一批 StateFlow，
                // 不复制状态）；点选命中也在 AppViewModel 里按同一份数据算。
                vectorLayers = vectorLayers,
                mapLayers = mapLayers,
                vectorLayerFlags = vectorLayerFlags,
                selectedSpot = selectedSpot,
                onHitSpots = appViewModel::hitSpotCandidates,
                onSelectSpotHit = appViewModel::selectSpotFromHit,
                // 12-05 批复：相机页再次点中已选图斑 = 取消（AR 环随 selectedSpot 一起收回，
                // 由 arSpotShape 的 LaunchedEffect 负责，这里不需要额外动作）
                onClearSelectedSpot = appViewModel::clearSpotSelection,
                // AR 叠加总开关：与设置页「AR 实景叠加」写同一份 StateFlow（arLayerSettings.enabled），
                // 所以两处状态天然一致，不需要任何同步逻辑。
                // 块1（R1）：AR 入口（相机内开关）——标准版点击提示购买专业版且不初始化；
                // 已授权时仍需先选图斑（UQ-14）
                onToggleArOverlay = {
                    if (!com.example.xiaofucamera.core.FeatureGate.isProUnlocked()) {
                        Toast.makeText(
                            context,
                            com.example.xiaofucamera.core.FeatureGate.PRO_ONLY_HINT,
                            Toast.LENGTH_SHORT
                        ).show()
                    } else if (selectedSpot == null) {
                        Toast.makeText(
                            context,
                            com.example.xiaofucamera.core.FeatureGate.SELECT_SPOT_FIRST_HINT,
                            Toast.LENGTH_SHORT
                        ).show()
                    } else {
                        appViewModel.setARLayerSettings(
                            settings.arLayerSettings.copy(
                                enabled = com.example.xiaofucamera.core.ar.ArOverlaySwitch
                                    .toggled(settings.arLayerSettings.enabled)
                            )
                        )
                    }
                },
                onOpenDrawer = openDrawer,
                arCalibration = arCalibration,
                onArCalibrationStep = appViewModel::stepArCalibration,
                onArCalibrationReset = appViewModel::resetArCalibration,
                onArShift = appViewModel::shiftArHorizontal,
                arOrigin = arOrigin,
                arOriginProgress = arOriginProgress,
                arOriginRestored = arOriginRestored,
                arOriginReadiness = arOriginReadiness,
                // V1.5-004（12-15 R30）：会话门 / 三档阈值 / 站定采集 / 低精度确认
                gateSession = appViewModel.gateSession,
                displayThresholds = displayThresholds,
                originStationaryHint = originStationaryHint,
                pendingLowPrecisionOrigin = pendingLowPrecisionOrigin,
                onConfirmLowPrecision = appViewModel::confirmLowPrecisionOrigin,
                onCancelLowPrecision = appViewModel::cancelLowPrecisionOrigin,
                arLockMode = arLockMode,
                arAnchorFreshness = arAnchorFreshness,
                arAnchor = arAnchor,
                onArSetOrigin = appViewModel::setArOriginHere,
                onArSaveAnchor = appViewModel::saveArAnchor,
                onArCycleLockMode = appViewModel::cyclePositionLockMode,
                onArFeedOrigin = appViewModel::feedArOriginCapture,
                onArRefreshAnchor = appViewModel::refreshArAnchorFreshness,
                onApplyWalkCalibration = appViewModel::applyWalkCalibration,
                headingMode = headingMode,
                gyroAligned = gyroAligned,
                gyroSupported = appViewModel.gyroSupported,
                onOneTapAlign = appViewModel::commitOneTapAlign,
                onToggleHeadingMode = {
                    // 调试开关：在磁力计 / 无磁陀螺之间切换（状态互不污染，见 VM 注释）
                    appViewModel.setHeadingMode(
                        if (headingMode ==
                            com.example.xiaofucamera.core.ar.HeadingMode.GYRO
                        ) {
                            com.example.xiaofucamera.core.ar.HeadingMode.MAGNETIC
                        } else {
                            com.example.xiaofucamera.core.ar.HeadingMode.GYRO
                        }
                    )
                },
                onDriftCorrection = appViewModel::applyDriftCorrection,
                onWalkAligned = appViewModel::commitWalkAlign,
                pendingRestoreDeg = pendingRestoreDeg,
                onConfirmRestore = appViewModel::confirmPendingRestore,
                bridgeDatum = bridgeDatum,
                onCalibrateDatum = appViewModel::calibrateBridgeDatumHere,
                onClearDatum = appViewModel::clearBridgeDatum,
                onCapture = {
                    // 点在图斑内提示（契约 §7）：只在有几何且拿到定位时判，不在则 toast，不阻断拍摄
                    val spot = appViewModel.selectedSpot.value
                    val ring = appViewModel.selectedSpotRing()
                    val fix = appViewModel.locationRepository.location.value
                    if (spot != null && ring != null && fix != null &&
                        !PointInPolygon.isInside(ring, fix.latitude, fix.longitude)
                    ) {
                        Toast.makeText(
                            context,
                            "当前不在图斑 ${spot.spotId} 范围内",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                    // v0.2.2 子项①：归档路径二分支收紧单一来源——
                    // 有图斑上下文 → {layerBase}/{spotId}/（由 spot 推导，不读文件夹状态流，
                    // 消灭失步窗口）；无上下文 → 一律「直接拍照/」（手选目录分支已退役，
                    // 原 v1 §95「自选文件夹逻辑不变」条款作废）。
                    // v0.2.2 子项③：上报「最近拍照的层」（无图斑 = 直接拍照，不上报）
                    appViewModel.noteCaptureArchiveLayer(spot?.packName)
                    cameraViewModel.capturePhoto(
                        settings = settings,
                        folderPath = com.example.xiaofucamera.core.ArchivePathResolver.resolve(spot),
                        spotId = spot?.spotId
                    )
                },
                onGallery = {
                    appViewModel.loadPhotos()
                    navController.navigate(NavRoutes.Gallery.route)
                },
                onMap = {
                    appViewModel.loadPhotos()
                    // 块1：相机页保留返回地图——回到栈里同一个地图页（不叠第二层 MapView）
                    navController.popBackStack(NavRoutes.MapView.route, false)
                },
                onSettings = { navController.navigate(NavRoutes.Settings.route) },
                onSwitchCamera = cameraViewModel::switchCamera,
                onToggleFlash = cameraViewModel::toggleFlashMode,
                onToggleWatermark = appViewModel::toggleWatermark,
                onOpenWatermarkSettings = openWatermarkSettings,
                onResolveAddress = { lat, lon -> appViewModel.resolveAddress(lat, lon) },
                onWatermarkPositionChange = appViewModel::updateWatermarkPosition,
                onZoomChange = cameraViewModel::setZoomRatio,
                onFocus = cameraViewModel::startFocusAndMetering,
                onCameraReady = { camera ->
                    cameraViewModel.updateCamera(camera)
                    cameraViewModel.onCameraReady()
                },
                onPreviewResolution = { w, h ->
                    cameraViewModel.updatePreviewResolution(w, h)
                },
                onImageCaptureReady = cameraViewModel::updateImageCapture,
                locationRepository = cameraViewModel.locationRepository,
                permissionManager = appViewModel.permissionManager
            )
        }

        composable(NavRoutes.Gallery.route) {
            GalleryScreen(
                photos = photos,
                viewMode = galleryViewMode,
                sortOrder = gallerySortOrder,
                onBack = navController::popBackStack,
                onPhotoClick = { photo ->
                    val index = photos.indexOf(photo)
                    if (index >= 0) {
                        appViewModel.setCurrentPhotoIndex(index)
                        appViewModel.loadExif(photo.path)
                        navController.navigate(NavRoutes.PhotoViewer.createRoute(index))
                    }
                },
                onRefresh = appViewModel::loadPhotos,
                onDeletePhotos = appViewModel::deletePhotos,
                onViewModeChange = appViewModel::setGalleryViewMode,
                onSortOrderChange = appViewModel::setGallerySortOrder,
                // v0.2.2 追加批次第 5 件：选中图层 → 触发该层照片加载 → 列表按层过滤
                archiveLayerNames = archiveLayerNames,
                selectedArchiveLayer = galleryArchiveLayer,
                // v0.2.3 第 2 件：照片标记管理入口迁到归档页（数据链路未改）
                photoMarkGroups = photoMarkGroups,
                photoMarkBusy = photoMarkBusy,
                photoMarkLayerFlags = photoMarkLayerFlags,
                onPhotoMarkLoadChange = appViewModel::setPhotoMarkLoadPhotos,
                onPhotoMarkMapVisibleChange = appViewModel::setPhotoMarkMapVisible,
                onPhotoMarkPhotoClick = { item ->
                    appViewModel.setCurrentPhotoIndex(
                        photos.indexOfFirst { it.path == item.path }.takeIf { it >= 0 } ?: 0
                    )
                    appViewModel.loadExif(item.path)
                    navController.navigate(NavRoutes.PhotoViewer.createRoute(0))
                },
                onPhotoMarkRefresh = { appViewModel.refreshPhotoMarks() },
                onArchiveLayerSelected = { name ->
                    galleryArchiveLayer = name
                    if (name != null &&
                        name != com.example.xiaofucamera.core.ArchiveLayerPath.DIRECT_LAYER
                    ) {
                        appViewModel.setPhotoMarkLoadPhotos(name, true)
                        // D3：入口合并——展开/选层与「刷新」共用 refreshPhotoMarks（整盘）
                        appViewModel.refreshPhotoMarks()
                    }
                }
            )
        }

        composable(
            route = NavRoutes.PhotoViewer.route,
            arguments = listOf(navArgument("photoIndex") { type = NavType.IntType })
        ) { backStackEntry ->
            val photoIndex = backStackEntry.arguments?.getInt("photoIndex") ?: 0
            // 这里**不要**做「photoIndex in photos.indices」守卫：删除最后一张后列表收缩，
            // photoIndex 越界会让本路由什么都不渲染（整页黑屏且不返回）。
            // 越界 / 空列表统一交给 PhotoViewerScreen 内部钳制 + photo==null 时 onBack。
            PhotoViewerScreen(
                photos = photos,
                initialIndex = photoIndex,
                exif = currentPhotoExif,
                onBack = navController::popBackStack,
                onDelete = appViewModel::deletePhoto,
                onRename = appViewModel::renamePhoto,
                onPhotoChanged = { photo -> appViewModel.loadExif(photo.path) }
            )
        }

        composable(NavRoutes.Settings.route) {
            val benchContext = LocalContext.current
            SettingsScreen(
                settings = settings,
                onBack = navController::popBackStack,
                onWatermarkToggle = { enabled ->
                    if (enabled != settings.watermarkSettings.enabled) {
                        appViewModel.toggleWatermark()
                    }
                },
                onOpenWatermarkSettings = openWatermarkSettings,
                onWriteGpsCoordinatesChange = appViewModel::setWriteGpsCoordinates,
                onWriteOrientationChange = appViewModel::setWriteOrientation,
                onShowCompassChange = appViewModel::setShowCompass,
                onShowLocationInfoChange = appViewModel::setShowLocationInfo,
                onOriginModeEnabledChange = appViewModel::setOriginModeEnabled,   // 0.6.2（R4）
                onShowGridLinesChange = appViewModel::setShowGridLines,
                onShowCrosshairChange = appViewModel::setShowCrosshair,
                onShowMiniMapChange = appViewModel::setShowMiniMap,
                onArLayerEnabledChange = { enabled ->
                    appViewModel.setARLayerSettings(settings.arLayerSettings.copy(enabled = enabled))
                },
                onTiandituApiKeyChange = appViewModel::setTiandituApiKey,
                onAmapApiKeyChange = appViewModel::setAmapApiKey,
                onGeocodeProviderChange = appViewModel::setGeocodeProvider,
                onPhotoNamingRuleChange = appViewModel::setPhotoNamingRule,
                onSpotFolderNamingChange = appViewModel::setSpotFolderNaming,
                onSpotPhotoNamingChange = appViewModel::setSpotPhotoNaming,
                onRememberFolderSelectionChange = appViewModel::setRememberFolderSelection,
                hwbkBackups = hwbkBackups,
                hwbkBusy = hwbkBusy,
                hwbkSafAuthorized = hwbkSafAuthorized,
                onHwbkAuthorize = { hwbkTreeLauncher.launch(hwbkTreeInitialUri()) },
                onHwbkRefresh = appViewModel::refreshHwbkBackups,
                onHwbkDelete = appViewModel::deleteHwbkBackups,
                onAutoSubfolderEnabledChange = { enabled ->
                    appViewModel.setAutoSubfolderSettings(
                        settings.autoSubfolderSettings.copy(enabled = enabled)
                    )
                },
                // r56a 搜索代理基线：取要素最多的图层，全字段前缀扫一遍。
                // 结果同时进 Toast（现场肉眼）与 XC_Bench 日志（脚本采集），两边数字必须一致。
                onRunBench = {
                    val layer = mapLayers.maxByOrNull { it.features.size }
                    if (layer == null || layer.features.isEmpty()) {
                        Toast.makeText(benchContext, "当前没有已加载的图层", Toast.LENGTH_SHORT).show()
                    } else {
                        val fields = com.example.xiaofucamera.core.KmlSpotIdResolver
                            .fieldNames(layer.features)
                        val r = com.example.xiaofucamera.core.bench.BenchProbe
                            .measureSearchProxy(layer.features, fields, "A0")
                        Toast.makeText(
                            benchContext,
                            "搜索代理基线：${r.features} 要素 / ${r.fields} 字段 / " +
                                "命中 ${r.hits} / ${r.elapsedMs}ms",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                },
                // r56b 图层文件格式回退开关（默认 v2；打开即回到 r55d 裸数组，下次保存生效）
                mapLayerWriteFormatV1 = mapLayerWriteFormatV1,
                onToggleMapLayerWriteFormat = appViewModel::setMapLayerWriteFormatV1,
                // r56c 分桶渲染回退开关（关 = 逐要素绘制，立即生效）
                mapRenderBuckets = mapRenderBuckets,
                onToggleMapRenderBuckets = appViewModel::setMapRenderBuckets,
                // V1.5-004 / P0-3（Q5）：三档阈值现场可调（AR 分组）
                displayThresholds = displayThresholds,
                onDisplayThresholdsChange = appViewModel::setDisplayThresholds,
                onDisplayThresholdsReset = appViewModel::resetDisplayThresholds,
                onAbout = { navController.navigate(NavRoutes.About.route) },
                onPrivacyPolicy = { navController.navigate(NavRoutes.PrivacyPolicy.route) },
                onUserAgreement = { navController.navigate(NavRoutes.UserAgreement.route) },
                onPermissionDescription = {
                    navController.navigate(NavRoutes.PermissionDesc.route)
                },
                // v0.5.0（TestMode，临时脚手架）：入口只在这里开一个，别处不出现
                onOpenTestMode = { navController.navigate(NavRoutes.TestMode.route) },
                // 块1（R1）：RTK 入口占位——标准版点击提示购买专业版，不初始化 RTK 链路（无 XC_Rtk）
                onRtkEntryClick = {
                    Toast.makeText(
                        context,
                        com.example.xiaofucamera.core.FeatureGate.PRO_ONLY_HINT,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            )
        }

        // 外业自检面板（v0.5.0，临时脚手架）。选中一项后回相机页，顶部出现引导条。
        composable(NavRoutes.TestMode.route) {
            com.example.xiaofucamera.presentation.screen.TestModeScreen(
                onBack = navController::popBackStack,
                onGoCamera = {
                    navController.navigate(NavRoutes.Camera.route) {
                        popUpTo(NavRoutes.Camera.route) { inclusive = false }
                        launchSingleTop = true
                    }
                }
            )
        }

        composable(NavRoutes.About.route) {
            AboutScreen(onBack = navController::popBackStack)
        }

        composable(NavRoutes.PrivacyPolicy.route) {
            PrivacyPolicyScreen(onBack = navController::popBackStack)
        }

        composable(NavRoutes.UserAgreement.route) {
            UserAgreementScreen(onBack = navController::popBackStack)
        }

        composable(NavRoutes.PermissionDesc.route) {
            val context = LocalContext.current
            PermissionDescriptionScreen(
                onBack = navController::popBackStack,
                onGrant = {
                    context.startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:${context.packageName}")
                        )
                    )
                }
            )
        }

        composable(NavRoutes.MapView.route) {
            val mapViewModel: MapViewModel = hiltViewModel()
            val pendingMapFocus by mapViewModel.pendingFocus.collectAsStateWithLifecycle()
            MapScreen(
                selectedFolderPath = selectedFolderPath,
                layers = mapLayers,
                baseLayer = settings.mapBaseLayer,
                tiandituApiKey = settings.tiandituApiKey,
                onBack = {
                    if (!navController.popBackStack()) {
                        (context as? Activity)?.finish()
                    }
                },
                onLayersChanged = appViewModel::updateMapLayers,
                // r54：移除图层走 ViewModel（配置 + 归档目录一起收，目录只在空时删）
                onLayerRemove = appViewModel::removeMapLayer,
                // 块3：手绘追加写回（IO/重建/缓存/选层同步在 AppViewModel）
                onAppendFeature = appViewModel::appendFeatureToShp,
                // 12-22 晚拍板：删除选中要素（IO/重建/缓存/featureCount 在 AppViewModel）
                onDeleteFeature = appViewModel::deleteFeatureFromShp,
                onBaseLayerChange = appViewModel::setMapBaseLayer,
                onPhotoClick = { photoPath ->
                    val index = photos.indexOfFirst { it.path == photoPath }
                    if (index >= 0) {
                        appViewModel.setCurrentPhotoIndex(index)
                        appViewModel.loadExif(photoPath)
                        navController.navigate(NavRoutes.PhotoViewer.createRoute(index))
                    }
                },
                settings = settings,
                // r56c：分桶渲染开关（关 = 逐要素绘制，立即生效）
                mapRenderBuckets = mapRenderBuckets,
                // 阶段 3 R1（Q-FD-04）：导入唯一进主库（flag 已退役，无去向问询）
                onMainDbImport = { shpFile, displayName, idField, onDone, onError ->
                    appViewModel.importShpFileToMainDb(shpFile, displayName, idField, { onDone() }, onError)
                },
                // 阶段 3 R1（Q-FD-01）：新建 = 主库空层；旧 SHP 逐层手迁（Q-FD-10）
                onCreateMainDbLayer = { draft, onDone, onError ->
                    appViewModel.createMainDbLayer(draft, onDone, onError)
                },
                onMigrateShpLayer = { layer, onDone ->
                    appViewModel.migrateShpLayerToMainDb(layer, onDone)
                },
                // 1.1.0 主库导出（12-23 拍板 MapZone 式：多选层+格式+文件名+附件）→ AppViewModel
                onExportMainDbLayers = { layerNames, format, fileName, attachPhotos, onDone, onError ->
                    appViewModel.exportMainDbLayers(layerNames, format, fileName, attachPhotos, onDone, onError)
                },
                onPhotoCaptured = { appViewModel.loadPhotos() },
                locationRepository = mapViewModel.locationRepository,
                permissionManager = appViewModel.permissionManager,
                // v0.2.1 第 12 件：照片标记层（扫描分组数据源 + 可见开关）
                photoMarkGroups = photoMarkGroups,
                photoMarkBusy = photoMarkBusy,
                photoMarkLayerFlags = photoMarkLayerFlags,
                onPhotoMarkLoadChange = appViewModel::setPhotoMarkLoadPhotos,
                onPhotoMarkMapVisibleChange = appViewModel::setPhotoMarkMapVisible,
                // v0.2.3 第 3 件：地图面板「加载图层」下拉 → 单选加载该层并上地图
                onPhotoMarkLayerSelect = appViewModel::selectPhotoMarkLayer,
                // D3：展开组不再有独立扫描入口，统一走 onPhotoMarkRefresh（整盘重扫）
                onPhotoMarkRefresh = { appViewModel.refreshPhotoMarks() },
                pendingFocus = pendingMapFocus,
                onRecordFocus = mapViewModel::recordFocus,
                onFocusConsumed = mapViewModel::consumeFocus,
                onSpotPackImported = appViewModel::importSpotPack,
                vectorLayers = vectorLayers,
                onVectorLayerImported = appViewModel::importVectorLayer,
                selectedSpot = selectedSpot,
                onSelectVectorSpot = appViewModel::selectVectorSpot,
                // v0.2.4 现场阻塞修复：地图页点选命中 KML/KMZ 渲染层图斑
                // （贴面导出 KMZ 无 DBF 字段表，不在 vectorLayers 里）。
                // 地图页是用户显式挑的层与图斑 → persist=true，与 selectVectorSpot 同口径。
                onSelectMapSpot = { candidate ->
                    appViewModel.selectSpotFromHit(
                        candidate, persist = true, source = "地图页"
                    )
                },
                onClearSelectedSpot = appViewModel::clearSpotSelection,
                onOpenSpotAttributes = { layerName, spotId, featureIndex ->
                    navController.navigate(
                        NavRoutes.SpotAttribute.createRoute(layerName, spotId, featureIndex)
                    )
                },
                // v0.2.1 第 10 件：地图页「拍照」→ 跳相机页预览确认；
                // spotId 经 pendingSpotCapture 下传（有图斑=横幅+拍完自动返回）
                onCaptureWithPreview = { spotId ->
                    appViewModel.setPendingSpotCapture(spotId)
                    navController.navigate(NavRoutes.Camera.route)
                },
                vectorLayerBusy = vectorWorkBusy,
                vectorLayerPrefs = vectorLayerFlags,
                onVectorLayerVisibleChange = appViewModel::setVectorLayerVisible,
                onVectorLayerSelectableChange = appViewModel::setVectorLayerSelectable,
                onVectorLayerIdFieldChange = appViewModel::setVectorLayerIdField,
                idFieldRebuildDone = idFieldRebuildDone,
                onIdFieldRebuildConsumed = appViewModel::consumeIdFieldRebuildDone,
                idFieldRebuildError = idFieldRebuildError,
                onIdFieldRebuildErrorConsumed = appViewModel::consumeIdFieldRebuildError,
                onVectorLayerRemove = appViewModel::removeVectorLayer,
                // 批复三：KML/KMZ 图层补齐 SHP 的能力（ID 字段 / 重命名），
                // SHP 重命名的清单与偏好迁移在 ViewModel 里做
                onMapLayerIdFieldChange = appViewModel::setMapLayerIdField,
                onMapLayerRename = appViewModel::renameMapLayer,
                onVectorLayerRename = appViewModel::renameVectorLayer,
                // 块1：工具面板 设置 / 关于（复用现有页面）
                onOpenSettings = { navController.navigate(NavRoutes.Settings.route) },
                onOpenAbout = { navController.navigate(NavRoutes.About.route) }
            )
        }

        // 图斑属性页（v0.2 R2）：全字段表格 + 拍照/浏览照片。
        // 拍照沿用「点在图斑内」判定 + 归档到当前选定小班（链路零改动）。
        composable(
            route = NavRoutes.SpotAttribute.route,
            arguments = listOf(
                navArgument("layerName") { type = NavType.StringType },
                navArgument("spotId") { type = NavType.StringType },
                navArgument("featureIndex") { type = NavType.IntType },
            )
        ) { backStackEntry ->
            val layerName = backStackEntry.arguments?.getString("layerName").orEmpty()
            val spotId = backStackEntry.arguments?.getString("spotId").orEmpty()
            val featureIndex = backStackEntry.arguments?.getInt("featureIndex") ?: -1
            // 阶段 2（P2-04）：主库层照片键 = JONYID，旧 F 号目录只读合并（不迁移不双写）
            val attrLayer = mapLayers.firstOrNull { it.name == layerName }
            val attrAllowLegacy = attrLayer?.type ==
                com.example.xiaofucamera.domain.model.LayerType.MAIN_DB
            val attrRawSpotId = selectedSpot
                ?.takeIf { it.packName == layerName && it.spotId == spotId }
                ?.rawSpotId
                ?: attrLayer?.let { layer ->
                    val idx = com.example.xiaofucamera.core.MapSpotKey.featureIndexBySpotId(layer, spotId)
                    if (idx >= 0) {
                        com.example.xiaofucamera.core.MapSpotKey.displayNameOf(layer, layer.features[idx])
                    } else null
                }
            SpotAttributeScreen(
                layerName = layerName,
                spotId = spotId,
                featureIndex = featureIndex,
                rawSpotId = attrRawSpotId,
                allowLegacyPhotoKeys = attrAllowLegacy,
                photos = photos,
                onBack = navController::popBackStack,
                onLoadAttributes = appViewModel::readVectorAttributes,
                onOpenPhoto = { photo ->
                    val index = photos.indexOfFirst { it.path == photo.path }
                    if (index >= 0) {
                        appViewModel.setCurrentPhotoIndex(index)
                        appViewModel.loadExif(photo.path)
                        navController.navigate(NavRoutes.PhotoViewer.createRoute(index))
                    } else {
                        // v0.2.1 第 8 件：照片栏是目录直读，新照片可能尚未进全局
                        // 索引（MediaStore/扫描延迟）——刷新索引并明确提示，不静默
                        appViewModel.loadPhotos()
                        Toast.makeText(
                            context, "照片索引刷新中，请稍后重试", Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                appViewModel = appViewModel,
                // v0.2.1 第 10 件批复（更正版）：属性页「拍照」→ 跳相机页预览确认，
                // 图斑上下文（本页 spotId）经 pendingSpotCapture 下传
                onCaptureWithPreview = {
                    appViewModel.setPendingSpotCapture(spotId)
                    navController.navigate(NavRoutes.Camera.route)
                },
                // 阶段 3 G1：主库层属性编辑（只读/混合/Z·M/非 4490 由 ViewModel 判只读并给原因）
                isMainDbLayer = attrLayer?.type ==
                    com.example.xiaofucamera.domain.model.LayerType.MAIN_DB,
                onLoadMainDbAttr = appViewModel::loadMainDbAttrModel,
                onSaveMainDbAttr = appViewModel::saveMainDbAttrField,
            )
        }
        }

        // 遮罩：点击关闭抽屉
        AnimatedVisibility(
            visible = drawerOpen,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x99000000))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) { drawerOpen = false }
            )
        }

        // 抽屉面板：从左侧滑入
        AnimatedVisibility(
            visible = drawerOpen,
            enter = slideInHorizontally(initialOffsetX = { -it }),
            exit = slideOutHorizontally(targetOffsetX = { -it })
        ) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(0.82f)) {
                FolderSelectionDrawer(
                    folders = folderTree,
                    selectedFolderPath = selectedFolderPath,
                    pendingSelectFolderId = pendingSelectFolderId,
                    spotPacks = spotPacks,
                    vectorLayers = vectorLayers,
                    selectedSpot = selectedSpot,
                    currentLocation = currentLocation,
                    onSelectSpot = appViewModel::selectSpot,
                    onSelectVectorSpot = appViewModel::selectVectorSpot,
                    onClearSpot = appViewModel::clearSpotSelection,
                    onSpotPhotoCount = appViewModel::getSpotPhotoCount,
                    onCreateFolder = appViewModel::createFolder,
                    onRenameFolder = appViewModel::renameFolder,
                    onDeleteFolder = appViewModel::deleteFolder,
                    onPendingSelectConsumed = appViewModel::clearPendingSelectFolderId,
                    vectorWorkBusy = vectorWorkBusy,
                    onClose = { drawerOpen = false }
                )
            }
        }

        // 水印设置浮窗：挂在导航容器最外层，相机页与设置页都能打开
        if (watermarkPanelOpen) {
            WatermarkSettingsPanel(
                settings = settings.watermarkSettings,
                onDismiss = { watermarkPanelOpen = false },
                onSave = {
                    appViewModel.setWatermarkSettings(it)
                    watermarkPanelOpen = false
                },
                modifier = Modifier.fillMaxSize()
            )
        }

        // 第二轮质检 EXC-1：错误可见性的唯一出口。
        // 此前 AppViewModel.errorMessage 全库零消费者——SHP 导入失败、照片扫描失败、
        // 设置保存失败全部静默。挂在这里（导航容器最上层），所有页面都能看到。
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 80.dp)
        )
    }
}

/**
 * 状态栏图标明暗的唯一设值点（v0.2.3 r35 集中化）。
 *
 * 规则：深色背景页（相机取景 / 影像底图 / 黑底照片查看）用浅色（白）图标；
 * 浅蓝启动页用深色图标；其余主题表面色页面跟随系统深浅色。
 * 文件夹抽屉是通栏浅色面板、会盖住状态栏，打开期间按面板明暗走（否则白图标压在白面板上看不见）。
 *
 * **不还原**：离开页面不写回旧值——写回正是原实现的竞态来源（切换页面时新页先组合
 * 设好值、旧页后 dispose 又用 previous 踩回，导致地图页图标变黑）。
 * key 含 darkTheme：系统深浅色切换时 enableEdgeToEdge 会重设外观，这里随 uiMode 变化重新落值。
 */
@Composable
private fun StatusBarAppearance(route: String?, drawerOpen: Boolean) {
    val activity = LocalContext.current as? Activity
    val darkTheme = isSystemInDarkTheme()
    LaunchedEffect(route, drawerOpen, darkTheme) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = when {
            // 抽屉浮层：跟面板明暗，不跟页面
            drawerOpen -> !darkTheme
            // 深底页面 → 白色图标
            route == NavRoutes.Camera.route ||
                route == NavRoutes.MapView.route ||
                route == NavRoutes.PhotoViewer.route -> false
            // 浅底启动页 → 深色图标
            route == NavRoutes.Splash.route -> true
            // 其余主题表面色页面 → 跟随系统
            else -> !darkTheme
        }
    }
}

/**
 * SAF 目录选择器打开时的初始位置：`{SpotPhotoDirectory.ACTIVE_RELATIVE_ROOT}`
 * （ExternalStorageProvider 的 `primary:<ACTIVE_RELATIVE_ROOT>` 编码；单点开关随
 *  [SpotPhotoDirectory.ACTIVE_RELATIVE_ROOT] 派生，2026-12-21 回退后为 `DCIM/JonyMap`）。
 *
 * r36：EMUI 的 sdcardfs 按「包归属」拦第三方 unlink（真机 errno=13 EACCES），
 * `.hwbk` 归图库所有，只能经用户一次性授权的目录走 DocumentsProvider 删除。
 * 授权树取归档根就够——`.hwbk` 与照片同目录。
 */
private fun hwbkTreeInitialUri(): Uri =
    Uri.parse(
        "content://com.android.externalstorage.documents/document/primary%3A" +
            com.example.xiaofucamera.core.SpotPhotoDirectory.ACTIVE_RELATIVE_ROOT.replace("/", "%2F")
    )
