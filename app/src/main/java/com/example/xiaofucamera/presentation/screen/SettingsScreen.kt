package com.example.xiaofucamera.presentation.screen

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BrandingWatermark
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.example.xiaofucamera.R
import com.example.xiaofucamera.core.SecureKeys
import com.example.xiaofucamera.domain.model.AppSettings
import com.example.xiaofucamera.domain.model.GeocodeProvider
import com.example.xiaofucamera.domain.model.PhotoNamingRule
import com.example.xiaofucamera.domain.model.SpotFolderNaming
import com.example.xiaofucamera.domain.model.SpotPhotoNaming

/**
 * 设置页（按原版截图还原）。
 * 分组：相机设置 / 界面显示 / 地图服务 / 存储管理 / 关于。
 *
 * 配色全部走 MaterialTheme 语义色，随系统深浅色切换，不再固定深色底。
 */
@Composable
fun SettingsScreen(
    settings: AppSettings,
    onBack: () -> Unit,
    onWatermarkToggle: (Boolean) -> Unit,
    onOpenWatermarkSettings: () -> Unit,
    onWriteGpsCoordinatesChange: (Boolean) -> Unit,
    onWriteOrientationChange: (Boolean) -> Unit,
    onShowCompassChange: (Boolean) -> Unit,
    onShowLocationInfoChange: (Boolean) -> Unit,
    onOriginModeEnabledChange: (Boolean) -> Unit,   // 0.6.2（R4）：原点模式开关
    onShowGridLinesChange: (Boolean) -> Unit,
    onShowCrosshairChange: (Boolean) -> Unit,
    onShowMiniMapChange: (Boolean) -> Unit,
    onArLayerEnabledChange: (Boolean) -> Unit,
    onTiandituApiKeyChange: (String) -> Unit,
    onAmapApiKeyChange: (String) -> Unit,
    onGeocodeProviderChange: (GeocodeProvider) -> Unit,
    onPhotoNamingRuleChange: (PhotoNamingRule) -> Unit,
    onSpotFolderNamingChange: (SpotFolderNaming) -> Unit = {},
    onSpotPhotoNamingChange: (SpotPhotoNaming) -> Unit = {},
    onRememberFolderSelectionChange: (Boolean) -> Unit,
    /** v0.2.3（hwbk 方案 B）：最近删除备份清单与清理（删照片不再自动删备份）。 */
    hwbkBackups: List<com.example.xiaofucamera.domain.model.HwbkBackup> = emptyList(),
    hwbkBusy: Boolean = false,
    onHwbkRefresh: () -> Unit = {},
    onHwbkDelete: (List<String>) -> Unit = {},
    /** r36：SAF 目录授权状态（EMUI 拦截第三方 unlink，真删必须走系统授权通道）。 */
    hwbkSafAuthorized: Boolean = false,
    onHwbkAuthorize: () -> Unit = {},
    onAutoSubfolderEnabledChange: (Boolean) -> Unit,
    /** r56a 性能基准：跑一次「搜索代理基线」（全表全字段线性扫描），结果 Toast + XC_Bench 日志。 */
    onRunBench: () -> Unit = {},
    /** r56b：图层文件格式回退开关（true = 写 v1 裸数组，false = 写 v2 列式）。 */
    mapLayerWriteFormatV1: Boolean = false,
    onToggleMapLayerWriteFormat: (Boolean) -> Unit = {},
    /** r56c：分桶渲染开关（false = 逐要素绘制，r55 行为；用于现场回退与保真对比）。 */
    mapRenderBuckets: Boolean = true,
    onToggleMapRenderBuckets: (Boolean) -> Unit = {},
    // 1.1.0 主库阶段1（拍板 §2.26：默认关，仅实验入口；真机验证通过再议默认开）
    mainDbImportFlag: Boolean = false,
    onToggleMainDbImport: (Boolean) -> Unit = {},
    // ---- V1.5-004 / P0-3（12-15 R30，Q5）：屏上三档阈值（AR 分组，现场可调） ----
    displayThresholds: com.example.xiaofucamera.core.ar.DisplayThresholds =
        com.example.xiaofucamera.core.ar.DisplayThresholds.DEFAULT,
    onDisplayThresholdsChange: (com.example.xiaofucamera.core.ar.DisplayThresholds) -> Unit = {},
    onDisplayThresholdsReset: () -> Unit = {},
    onAbout: () -> Unit,
    onPrivacyPolicy: () -> Unit,
    onUserAgreement: () -> Unit,
    onPermissionDescription: () -> Unit,
    /** v0.5.0（TestMode，临时脚手架）：外业自检面板入口。测过即撤，别处不引用。 */
    onOpenTestMode: () -> Unit = {},
    /** 块1（R1）：RTK 接入入口占位（专业版）——标准版点击提示购买专业版，不初始化 RTK 链路。 */
    onRtkEntryClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var showNamingDialog by remember { mutableStateOf(false) }
    var showSpotNamingDialog by remember { mutableStateOf(false) }
    var showTiandituKeyDialog by remember { mutableStateOf(false) }
    var showAmapKeyDialog by remember { mutableStateOf(false) }
    var showGeocodeDialog by remember { mutableStateOf(false) }
    var showHwbkDialog by remember { mutableStateOf(false) }

    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    androidx.compose.material3.IconButton(onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            stringResource(R.string.settings_title)
                        )
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(modifier = Modifier.padding(padding)) {
            // ===== 相机设置 =====
            item { SectionTitle(R.string.settings_group_camera) }
            // 12-05 用户批复：删除「默认闪光灯模式」入口。
            // 该入口是 DataStore `default_flash_mode` 的唯一写入者，而相机页自 4369da0 起
            // 每次进入一律 OFF、不读该键——留着入口只会让人以为它还有效（写了也不生效）。
            // 残留键不清理：无消费点，已失效无害。
            item {
                SettingRow(
                    icon = Icons.Default.BrandingWatermark,
                    title = stringResource(R.string.settings_watermark),
                    description = stringResource(R.string.settings_watermark_desc),
                    checked = settings.watermarkSettings.enabled,
                    onCheckedChange = onWatermarkToggle
                )
            }
            // 水印设置入口：与相机页「单击水印图标」打开的是同一个浮窗
            item {
                SettingRow(
                    icon = Icons.Default.Tune,
                    title = stringResource(R.string.settings_watermark_config),
                    description = stringResource(R.string.settings_watermark_config_desc),
                    onClick = onOpenWatermarkSettings
                )
            }
            item {
                SettingRow(
                    icon = Icons.Default.LocationOn,
                    title = stringResource(R.string.settings_write_gps),
                    description = stringResource(R.string.settings_write_gps_desc),
                    checked = settings.writeGpsCoordinates,
                    onCheckedChange = onWriteGpsCoordinatesChange
                )
            }
            item {
                SettingRow(
                    icon = Icons.Default.Explore,
                    title = stringResource(R.string.settings_write_orientation),
                    description = stringResource(R.string.settings_write_orientation_desc),
                    checked = settings.writeOrientation,
                    onCheckedChange = onWriteOrientationChange
                )
            }

            // ===== 界面显示 =====
            item { SectionTitle(R.string.settings_group_display) }
            item {
                SettingRow(
                    icon = Icons.Default.Explore,
                    title = stringResource(R.string.settings_show_compass),
                    description = stringResource(R.string.settings_show_compass_desc),
                    checked = settings.showCompass,
                    onCheckedChange = onShowCompassChange
                )
            }
            item {
                SettingRow(
                    icon = Icons.Default.LocationOn,
                    title = stringResource(R.string.settings_show_location),
                    description = stringResource(R.string.settings_show_location_desc),
                    checked = settings.showLocationInfo,
                    onCheckedChange = onShowLocationInfoChange
                )
            }
            item {
                // 0.6.2（R4）：原点模式开关。默认关；打开后行为与 0.6.1 完全一致
                // （精度门 / 确认弹窗 / R9 计数 / 测试段旁路均不动——只控显隐）。
                SettingRow(
                    icon = Icons.Default.Explore,
                    title = stringResource(R.string.settings_origin_mode),
                    description = stringResource(R.string.settings_origin_mode_desc),
                    checked = settings.originModeEnabled,
                    onCheckedChange = onOriginModeEnabledChange
                )
            }
            item {
                SettingRow(
                    icon = Icons.Default.GridOn,
                    title = stringResource(R.string.settings_show_grid),
                    description = stringResource(R.string.settings_show_grid_desc),
                    checked = settings.showGridLines,
                    onCheckedChange = onShowGridLinesChange
                )
            }
            item {
                SettingRow(
                    icon = Icons.Default.Map,
                    title = stringResource(R.string.settings_mini_map),
                    description = stringResource(R.string.settings_mini_map_desc),
                    checked = settings.showMiniMap,
                    onCheckedChange = onShowMiniMapChange
                )
            }
            item {
                SettingRow(
                    icon = Icons.Default.CenterFocusStrong,
                    title = stringResource(R.string.settings_crosshair),
                    description = stringResource(R.string.settings_crosshair_desc),
                    checked = settings.showCrosshair,
                    onCheckedChange = onShowCrosshairChange
                )
            }
            // AR 实景叠加（v0.2.4 批复：与相机页顶栏 AR 图标是**同一个** StateFlow —
            // settings.arLayerSettings.enabled。保留本项而不删除，因为改动更小（零新增代码），
            // 且两处读写同一份设置，不存在"两处状态不一致"的可能。）
            item {
                SettingRow(
                    icon = Icons.Default.ViewInAr,
                    title = stringResource(R.string.settings_ar_overlay),
                    description = stringResource(R.string.settings_ar_overlay_desc),
                    checked = settings.arLayerSettings.enabled,
                    onCheckedChange = onArLayerEnabledChange
                )
            }
            // 块1（R1）：RTK 接入入口占位（专业版）——标准版点击提示购买专业版
            item {
                SettingRow(
                    icon = Icons.Default.VpnKey,
                    title = "RTK 接入（专业版）",
                    description = "标准版点击提示购买专业版",
                    onClick = onRtkEntryClick
                )
            }
            // ===== V1.5-004 / P0-3（Q5）：AR 分组——屏上三档阈值（现场可调，终值等
            // 桥上 RTK 对比数据回来校准后锁定；锁定前允许现场调）。数值范围 1~30m /
            // 5~120s，由 DisplayThresholds.normalized() 兜底规整。⛔ 三档只分级可信度，
            // 不砍可见性（可见性底线是 DisplayQualityGate 30m/30s）。
            item {
                DisplayThresholdsEditor(
                    thresholds = displayThresholds,
                    onChange = onDisplayThresholdsChange,
                    onReset = onDisplayThresholdsReset
                )
            }

            // ===== 地图服务 =====
            item { SectionTitle(R.string.settings_group_map) }
            item {
                SettingRow(
                    icon = Icons.Default.VpnKey,
                    title = stringResource(R.string.settings_tianditu_key),
                    // 副标题只说「用的是什么 Key」，绝不回显 Key 本身
                    description = when {
                        settings.tiandituApiKey.isNotBlank() &&
                            settings.tiandituApiKey == SecureKeys.tiandituDefault ->
                            stringResource(R.string.settings_tianditu_key_builtin_desc)
                        settings.tiandituApiKey.isNotBlank() ->
                            stringResource(R.string.settings_tianditu_key_custom_desc)
                        else -> stringResource(R.string.settings_tianditu_key_desc)
                    },
                    onClick = { showTiandituKeyDialog = true }
                )
            }
            item {
                SettingRow(
                    icon = Icons.Default.VpnKey,
                    title = stringResource(R.string.settings_amap_key),
                    description = if (settings.amapApiKey.isBlank()) {
                        stringResource(R.string.settings_amap_key_desc)
                    } else {
                        stringResource(R.string.settings_amap_key_custom_desc)
                    },
                    onClick = { showAmapKeyDialog = true }
                )
            }
            item {
                SettingRow(
                    icon = Icons.Default.Language,
                    title = stringResource(R.string.settings_geocode_provider),
                    description = geocodeProviderDescription(settings),
                    onClick = { showGeocodeDialog = true }
                )
            }

            // ===== 存储管理 =====
            item { SectionTitle(R.string.settings_group_storage) }
            item {
                SettingRow(
                    icon = Icons.Default.Rule,
                    title = stringResource(R.string.settings_naming_rule),
                    description = settings.photoNamingRule.displayName,
                    onClick = { showNamingDialog = true }
                )
            }
            item {
                // v0.2 R4：图斑归档命名（契约约束说明见对话框）
                SettingRow(
                    icon = Icons.Default.FolderCopy,
                    title = "图斑归档命名",
                    description = "文件夹：${settings.spotFolderNaming.displayName}；" +
                        "照片：${settings.spotPhotoNaming.displayName}",
                    onClick = { showSpotNamingDialog = true }
                )
            }
            item {
                SettingRow(
                    icon = Icons.Default.Folder,
                    title = stringResource(R.string.settings_remember_folder),
                    description = stringResource(R.string.settings_remember_folder_desc),
                    checked = settings.rememberFolderSelection,
                    onCheckedChange = onRememberFolderSelectionChange
                )
            }
            item {
                SettingRow(
                    icon = Icons.Default.FolderCopy,
                    title = stringResource(R.string.settings_auto_subfolder),
                    description = stringResource(R.string.settings_auto_subfolder_desc),
                    checked = settings.autoSubfolderSettings.enabled,
                    onCheckedChange = onAutoSubfolderEnabledChange
                )
            }

            item {
                // v0.2.3（hwbk 方案 B）：最近删除备份（.hwbk）的显式清理入口。
                // 删照片不再连带删 .hwbk（那是该照片「最近删除」里的最后副本），清理只从这里走。
                SettingRow(
                    icon = Icons.Default.DeleteSweep,
                    title = "最近删除备份清理",
                    description = com.example.xiaofucamera.core.HwbkBackupRules.summary(
                        hwbkBackups.size, hwbkBackups.sumOf { it.sizeBytes }
                    ),
                    onClick = {
                        showHwbkDialog = true
                        onHwbkRefresh()
                    }
                )
            }

            // ===== 关于 =====
            item { SectionTitle(R.string.settings_group_other) }
            item {
                // v0.5.0（TestMode，临时脚手架）：外业自检。放在"其他"组最前面，
                // 因为接下来几趟外业全靠它掐时序、判证据。测完就删这一项。
                SettingRow(
                    icon = Icons.Default.Rule,
                    title = "外业自检（TestMode）",
                    description = "四板块 14 项，步进引导 + 当场判定；测完即撤",
                    onClick = onOpenTestMode
                )
            }
            item {
                // r56a：搜索没有 UI（r56d 才做），但基线必须有数字。
                // 这里跑的是「一次全表全字段前缀扫描」——搜索的下限成本，不是真实搜索耗时，
                // 报告里会与 r56d 的真实 UI 两列并列，不混为一谈。
                SettingRow(
                    icon = Icons.Default.Rule,
                    title = "性能基准（r56a）",
                    description = "对当前最大图层跑一次搜索代理基线，结果写 XC_Bench 日志",
                    onClick = onRunBench
                )
            }
            item {
                // r56b 回退开关：默认写 v2（列式属性 + 扁平坐标）。现场若发现 v2 有问题，
                // 打开这个开关，**下一次保存**即回到 r55d 的裸数组格式；读取侧两种都认，
                // 来回切换不丢数据。留在这里而不是藏到调试页，是因为出问题时要能当场切。
                SettingRow(
                    icon = Icons.Default.Save,
                    title = "图层文件用旧格式（v1）",
                    description = if (mapLayerWriteFormatV1) {
                        "当前：v1 裸数组（回退模式，下次保存生效）"
                    } else {
                        "当前：v2 列式（默认，文件更小、加载更省内存）"
                    },
                    checked = mapLayerWriteFormatV1,
                    onCheckedChange = onToggleMapLayerWriteFormat
                )
            }
            item {
                // r56c 回退开关：分桶渲染（同样式要素合并成一条 Path）。
                // 关掉 = 回到 r55 的逐要素绘制——慢，但一定与 r55 逐像素一致。
                // 现场发现"图斑画错/线连错"时先关它，能立刻区分"分桶缺陷"与"数据问题"。
                SettingRow(
                    icon = Icons.Default.Layers,
                    title = "分桶渲染（加速）",
                    description = if (mapRenderBuckets) {
                        "当前：开（合并桶 + 视口裁剪，1 万图斑可交互）"
                    } else {
                        "当前：关（逐要素绘制，与 r55 一致，大图层会卡）"
                    },
                    checked = mapRenderBuckets,
                    onCheckedChange = onToggleMapRenderBuckets
                )
            }
            item {
                // 1.1.0 主库阶段1 实验开关（拍板 §2.26）：开=暴露"导入为工程主库"问询 +
                // 启动加载主库层；关=纯 SHP 双轨，逐位回退。默认关，真机验证通过再议默认开。
                SettingRow(
                    icon = Icons.Default.Storage,
                    title = "实验：工程主库（SQLite）",
                    description = if (mainDbImportFlag) {
                        "当前：开（SHP 导入时可选择写入工程主库；启动加载主库图层）"
                    } else {
                        "当前：关（默认，仅 SHP 图层）"
                    },
                    checked = mainDbImportFlag,
                    onCheckedChange = onToggleMainDbImport
                )
            }
            item {
                SettingRow(
                    icon = Icons.Default.Info,
                    title = stringResource(R.string.settings_about),
                    description = stringResource(R.string.settings_about_desc),
                    onClick = onAbout
                )
            }
            item {
                SettingRow(
                    icon = Icons.Default.Info,
                    title = stringResource(R.string.settings_privacy),
                    description = stringResource(R.string.settings_privacy_desc),
                    onClick = onPrivacyPolicy
                )
            }
            item {
                SettingRow(
                    icon = Icons.Default.Info,
                    title = stringResource(R.string.settings_agreement),
                    description = stringResource(R.string.settings_agreement_desc),
                    onClick = onUserAgreement
                )
            }
            item {
                SettingRow(
                    icon = Icons.Default.Info,
                    title = stringResource(R.string.settings_permission_desc),
                    description = stringResource(R.string.settings_permission_desc_desc),
                    onClick = onPermissionDescription
                )
            }
        }
    }

    if (showNamingDialog) {
        SingleChoiceDialog(
            title = stringResource(R.string.settings_naming_rule),
            options = PhotoNamingRule.entries.map { it.name to it.displayName },
            selected = settings.photoNamingRule.name,
            onSelect = {
                onPhotoNamingRuleChange(PhotoNamingRule.valueOf(it))
                showNamingDialog = false
            },
            onDismiss = { showNamingDialog = false }
        )
    }
    if (showHwbkDialog) {
        HwbkCleanupDialog(
            backups = hwbkBackups,
            busy = hwbkBusy,
            safAuthorized = hwbkSafAuthorized,
            onRefresh = onHwbkRefresh,
            onAuthorize = onHwbkAuthorize,
            onDelete = onHwbkDelete,
            onDismiss = { showHwbkDialog = false }
        )
    }

    if (showSpotNamingDialog) {
        // v0.2 R4：图斑归档命名——契约硬约束说明 + 只读展示当前（唯一）契约值
        AlertDialog(
            onDismissRequest = { showSpotNamingDialog = false },
            title = { Text("图斑归档命名") },
            text = {
                Column {
                    Text(
                        "文件夹：${settings.spotFolderNaming.displayName}",
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        settings.spotFolderNaming.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "照片：${settings.spotPhotoNaming.displayName}",
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        settings.spotPhotoNaming.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "⚠️ 以上命名是桌面端整编/回收链按小班号归组的解析依据，" +
                            "受任务包契约约束暂不可更改；如需扩展须双端联动改造后放开。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpotNamingDialog = false }) { Text("知道了") }
            }
        )
    }
    if (showGeocodeDialog) {
        GeocodeProviderDialog(
            selected = settings.geocodeProvider,
            amapReady = settings.amapApiKey.isNotBlank(),
            onSelect = {
                onGeocodeProviderChange(it)
                showGeocodeDialog = false
            },
            onDismiss = { showGeocodeDialog = false }
        )
    }
    if (showTiandituKeyDialog) {
        ApiKeyDialog(
            title = stringResource(R.string.settings_tianditu_key),
            note = stringResource(R.string.settings_key_builtin_note),
            placeholder = stringResource(R.string.settings_tianditu_key_hint),
            onSave = {
                onTiandituApiKeyChange(it)
                showTiandituKeyDialog = false
            },
            onRestore = {
                onTiandituApiKeyChange("")
                showTiandituKeyDialog = false
            },
            onDismiss = { showTiandituKeyDialog = false }
        )
    }
    if (showAmapKeyDialog) {
        ApiKeyDialog(
            title = stringResource(R.string.settings_amap_key),
            note = stringResource(R.string.settings_amap_key_blank_note),
            placeholder = stringResource(R.string.settings_amap_key_hint),
            onSave = {
                onAmapApiKeyChange(it)
                showAmapKeyDialog = false
            },
            onRestore = {
                onAmapApiKeyChange("")
                showAmapKeyDialog = false
            },
            onDismiss = { showAmapKeyDialog = false }
        )
    }
}

/** 逆地理编码来源 + 该来源的 Key 配置情况，直接写在副标题里，省得点进去才知道缺 Key。 */
@Composable
private fun geocodeProviderDescription(settings: AppSettings): String {
    val amapReady = settings.amapApiKey.isNotBlank()
    val tiandituReady = settings.tiandituApiKey.isNotBlank()
    return when (settings.geocodeProvider) {
        GeocodeProvider.AMAP ->
            if (amapReady) "高德（Web 服务 Key 已配置）" else "高德（请先填写高德 Key）"

        GeocodeProvider.TIANDITU ->
            if (tiandituReady) "天地图（Key 已配置）" else "天地图（未配置 Key）"

        GeocodeProvider.AUTO -> "自动（按已填 Key 选择）"
    }
}

/**
 * 逆地理编码来源选择。
 *
 * 选「高德」时如果没填过高德 Key，只提示不生效——直接生效会让地址水印静默失效，
 * 用户很难联想到是 Key 没填。
 */
@Composable
private fun GeocodeProviderDialog(
    selected: GeocodeProvider,
    amapReady: Boolean,
    onSelect: (GeocodeProvider) -> Unit,
    onDismiss: () -> Unit
) {
    var warning by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.settings_geocode_provider)) },
        text = {
            Column {
                GeocodeProvider.uiEntries.forEach { provider ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                if (provider == GeocodeProvider.AMAP && !amapReady) {
                                    warning = "请先填写高德 Key（返回本页「高德 API Key」中填写）"
                                } else {
                                    onSelect(provider)
                                }
                            }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = provider == selected,
                            onClick = {
                                if (provider == GeocodeProvider.AMAP && !amapReady) {
                                    warning = "请先填写高德 Key（返回本页「高德 API Key」中填写）"
                                } else {
                                    onSelect(provider)
                                }
                            }
                        )
                        Text(provider.displayName)
                    }
                }
                warning?.let { text ->
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = text,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) }
        }
    )
}

@Composable
private fun SectionTitle(@StringRes title: Int) {
    Text(
        text = stringResource(title),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
    )
}

@Composable
private fun SettingRow(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean? = null,
    onCheckedChange: ((Boolean) -> Unit)? = null,
    onClick: (() -> Unit)? = null
) {
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = onClick != null || onCheckedChange != null) {
                when {
                    onClick != null -> onClick()
                    onCheckedChange != null -> onCheckedChange(!(checked ?: false))
                }
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = secondary,
            modifier = Modifier.size(24.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = secondary
            )
        }
        when {
            checked != null && onCheckedChange != null ->
                Switch(checked = checked, onCheckedChange = onCheckedChange)

            onClick != null ->
                Text("›", color = secondary, style = MaterialTheme.typography.titleLarge)
        }
    }
}

@Composable
private fun SingleChoiceDialog(
    title: String,
    options: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(value) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = value == selected, onClick = { onSelect(value) })
                        Text(label)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.dialog_cancel)) }
        }
    )
}

/**
 * Key 输入弹窗：输入框永远从空开始，不回显已保存的 Key（界面上不露 Key 明文）。
 *
 * 不用 AlertDialog 的按钮槽位——那里是 FlowRow，窄屏上三个按钮会换行挤成两排；
 * 这里自绘一行「恢复内置 / 取消 / 保存」，保证始终一行、间距均匀。
 */
@Composable
private fun ApiKeyDialog(
    title: String,
    note: String,
    placeholder: String,
    onSave: (String) -> Unit,
    onRestore: () -> Unit,
    onDismiss: () -> Unit
) {
    var key by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 22.dp)) {
                Text(title, style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = key,
                    onValueChange = { key = it },
                    placeholder = { Text(placeholder) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onRestore) {
                        Text(stringResource(R.string.settings_key_restore_builtin))
                    }
                    Row {
                        TextButton(onClick = onDismiss) {
                            Text(stringResource(R.string.dialog_cancel))
                        }
                        TextButton(onClick = { onSave(key.trim()) }) {
                            Text(stringResource(R.string.dialog_save))
                        }
                    }
                }
            }
        }
    }
}

/**
 * 屏上三档阈值编辑器（V1.5-004 / P0-3，12-15 R30 拍板 Q5：放设置页「AR」分组）。
 *
 * 三个数值各配 −/+ 步进（精度 0.5m、解龄 5s）；规整（green<yellow、越界收敛）
 * 由 [com.example.xiaofucamera.core.ar.DisplayThresholds.normalized] 兜底，这里只管加减。
 * 初值 3/8/30s；**终值等桥上 RTK + 手机 GNSS 对比数据回来校准后锁定**（锁定前允许现场调）。
 */
@androidx.compose.runtime.Composable
private fun DisplayThresholdsEditor(
    thresholds: com.example.xiaofucamera.core.ar.DisplayThresholds,
    onChange: (com.example.xiaofucamera.core.ar.DisplayThresholds) -> Unit,
    onReset: () -> Unit
) {
    androidx.compose.material3.Card(
        modifier = Modifier.fillMaxWidth(),
        colors = androidx.compose.material3.CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        androidx.compose.foundation.layout.Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            Text(
                text = "AR 不确定度三档阈值（现场可调）",
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                text = "绿 ≤${thresholds.greenMaxM}m / 黄 ≤${thresholds.yellowMaxM}m / 灰 其余；" +
                    "解龄 >${thresholds.ageLimitMillis / 1000}s 降一档。三档只分级可信度，不影响能不能画。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ThresholdStepperRow(
                label = "绿档上限",
                valueText = "${thresholds.greenMaxM} m",
                onMinus = {
                    onChange(
                        thresholds.copy(greenMaxM = (thresholds.greenMaxM - 0.5).coerceAtLeast(1.0))
                    )
                },
                onPlus = {
                    onChange(
                        thresholds.copy(greenMaxM = (thresholds.greenMaxM + 0.5).coerceAtMost(30.0))
                    )
                }
            )
            ThresholdStepperRow(
                label = "黄档上限",
                valueText = "${thresholds.yellowMaxM} m",
                onMinus = {
                    onChange(
                        thresholds.copy(yellowMaxM = (thresholds.yellowMaxM - 0.5).coerceAtLeast(1.5))
                    )
                },
                onPlus = {
                    onChange(
                        thresholds.copy(yellowMaxM = (thresholds.yellowMaxM + 0.5).coerceAtMost(30.0))
                    )
                }
            )
            ThresholdStepperRow(
                label = "解龄上限",
                valueText = "${thresholds.ageLimitMillis / 1000} s",
                onMinus = {
                    onChange(
                        thresholds.copy(
                            ageLimitMillis = (thresholds.ageLimitMillis - 5_000L).coerceAtLeast(5_000L)
                        )
                    )
                },
                onPlus = {
                    onChange(
                        thresholds.copy(
                            ageLimitMillis = (thresholds.ageLimitMillis + 5_000L).coerceAtMost(120_000L)
                        )
                    )
                }
            )
            androidx.compose.material3.TextButton(onClick = onReset) {
                Text("恢复默认（3 / 8 / 30s）")
            }
        }
    }
}

@androidx.compose.runtime.Composable
private fun ThresholdStepperRow(
    label: String,
    valueText: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit
) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium)
        Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.TextButton(onClick = onMinus) { Text("−") }
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            androidx.compose.material3.TextButton(onClick = onPlus) { Text("+") }
        }
    }
}
