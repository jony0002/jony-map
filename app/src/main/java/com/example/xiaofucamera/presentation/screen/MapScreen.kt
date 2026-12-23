package com.example.xiaofucamera.presentation.screen

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.net.Uri
import android.provider.OpenableColumns
import android.provider.DocumentsContract
import android.widget.Toast
import com.example.xiaofucamera.data.parser.shp.SafShpCopier
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.xiaofucamera.R
import com.example.xiaofucamera.core.SpotFeatureMapper
import com.example.xiaofucamera.core.LayerPanelRules
import com.example.xiaofucamera.core.FeatureGate
import com.example.xiaofucamera.core.GeoJsonLayerExporter
import com.example.xiaofucamera.core.GeoJsonExportNaming
import com.example.xiaofucamera.core.LayerManagerBarRules
import com.example.xiaofucamera.core.layer.LayerDirectory
import com.example.xiaofucamera.data.layer.ShpLayerStore
import com.example.xiaofucamera.data.layer.ShpLayerImporter
import com.example.xiaofucamera.core.CollectAppendFlowRules
import com.example.xiaofucamera.core.CollectMenuRules
import com.example.xiaofucamera.core.MapBottomBarRules
import com.example.xiaofucamera.core.layer.AppendFeatureResult
import com.example.xiaofucamera.core.layer.DeleteFeatureResult
import com.example.xiaofucamera.core.MapCollectRules
import com.example.xiaofucamera.core.SelectedFeatureResolver
import com.example.xiaofucamera.core.symbol.SymbolLegend
import com.example.xiaofucamera.core.geo.RingMetrics
import com.example.xiaofucamera.data.parser.VectorImportParser
import com.example.xiaofucamera.data.parser.VectorImportResult
import com.example.xiaofucamera.domain.model.AppSettings
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.GeoFix
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapBaseLayer
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.SelectedSpot
import com.example.xiaofucamera.domain.model.SelectedFolderPath
import com.example.xiaofucamera.domain.model.Spot
import com.example.xiaofucamera.domain.model.SpotPack
import com.example.xiaofucamera.domain.repository.LocationRepository
import com.example.xiaofucamera.core.PermissionManager
import com.example.xiaofucamera.data.map.MapViewFactory
import com.example.xiaofucamera.presentation.permission.rememberPermissionRequester
import com.example.xiaofucamera.presentation.viewmodel.CameraViewModel
import com.example.xiaofucamera.presentation.viewmodel.MapFocus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import android.os.Build
import com.example.xiaofucamera.BuildConfig
import com.example.xiaofucamera.core.SpotIdSanitizer
import com.example.xiaofucamera.domain.model.VectorSpotLayer
import com.example.xiaofucamera.presentation.screen.SPOT_ID_FIELD_PREFS
import java.io.File
import kotlinx.coroutines.launch
import kotlinx.serialization.json.add
import org.osmdroid.util.BoundingBox
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.FolderOverlay
import org.osmdroid.views.overlay.Marker
import java.util.Locale

@Composable
fun MapScreen(
    selectedFolderPath: SelectedFolderPath,
    layers: List<MapLayer>,
    baseLayer: MapBaseLayer,
    tiandituApiKey: String,
    onBack: () -> Unit,
    onLayersChanged: (List<MapLayer>) -> Unit,
    /**
     * r54：移除图层（配置 + 归档目录一起收，目录只在空时删）。
     *
     * 默认退回"只改配置"，保证老的调用点（若有）行为不变。
     */
    onLayerRemove: (MapLayer) -> Unit = { layer ->
        onLayersChanged(layers.filterNot { it.id == layer.id })
    },
    onBaseLayerChange: (MapBaseLayer) -> Unit,
    onPhotoClick: (String) -> Unit,
    settings: AppSettings,
    /**
     * r56c：分桶渲染开关（设置页「分桶渲染（加速）」，默认 true）。
     *
     * false = 逐要素绘制（r55 行为）：慢，但一定与 r55 逐像素一致。
     * 现场回退与保真 A/B 对比都靠它，所以必须是**运行时参数**而不是编译期常量。
     */
    mapRenderBuckets: Boolean = true,
    /**
     * 1.1.0 主库阶段1（拍板 §2.26：flag 默认关，仅实验入口）：true = SHP 导入时问询
     * 「导入为工程主库还是 SHP 图层」，主库层由 AppViewModel 的 loadMapLayers 挂接渲染。
     */
    mainDbImportFlag: Boolean = false,
    /** 主库导入入口（SAF 暂存副本直入；暂存目录由调用方在回调里清理）。 */
    onMainDbImport: (shpFile: File, displayName: String, idField: String?, onDone: () -> Unit, onError: (String) -> Unit) -> Unit =
        { _, _, _, _, _ -> },
    /** 主库导出（12-23 拍板 MapZone 式：多选层+格式+文件名+附件 → export/；AppViewModel.exportMainDbLayers）。 */
    onExportMainDbLayers: (layerNames: List<String>?, format: String, fileName: String, attachPhotos: Boolean, onDone: (com.example.xiaofucamera.data.store.MainDbBridge.ExportResult) -> Unit, onError: (String) -> Unit) -> Unit =
        { _, _, _, _, _, _ -> },
    onPhotoCaptured: () -> Unit,
    /** 实时定位的唯一来源；相机页订阅的是同一个单例（引用计数订阅） */
    locationRepository: LocationRepository,
    /** 权限判定与清单的唯一来源；申请动作走 rememberPermissionRequester */
    permissionManager: PermissionManager,
    /**
     * v0.2.1 第 12 件：照片标记层分组（磁盘扫描 + EXIF 定位 + DataStore 索引缓存，
     * AppViewModel 持有；空列表 = 尚未扫描或无照片）。
     */
    photoMarkGroups: List<com.example.xiaofucamera.domain.model.PhotoMarkGroup> = emptyList(),
    /** 照片标记层扫描进行中（图层面板显示进度）。 */
    photoMarkBusy: Boolean = false,
    /**
     * v0.2.2 子项②：照片标记层按图层偏好（key = PhotoMarkGroup.name）。
     * 地图箭头由「加载照片 + 地图显示」两开关逐组决定，全局开关已退役。
     */
    photoMarkLayerFlags: Map<String, com.example.xiaofucamera.data.photomark.PhotoMarkLayerKeys.Flags> =
        emptyMap(),
    /** 「加载照片」开关（关 = 该层照片不加载/不显示）。 */
    onPhotoMarkLoadChange: (String, Boolean) -> Unit = { _, _ -> },
    /** 「地图显示」开关（关 = 已加载也不画箭头）。 */
    onPhotoMarkMapVisibleChange: (String, Boolean) -> Unit = { _, _ -> },
    /**
     * v0.2.3 第 3 件：照片标记层「加载图层」下拉 → 单选加载该层到地图
     * （其余图斑层关闭，直接拍照 / 未定位常驻）。
     */
    onPhotoMarkLayerSelect: (String) -> Unit = { },
    /** 面板打开 / 展开组 → 整盘重扫（D3 起唯一扫描入口，不再区分单层/整盘）。 */
    onPhotoMarkRefresh: () -> Unit = { },
    /**
     * 从照片详情返回时希望恢复的视角（点开箭头瞬间的中心点 + 缩放）；null 表示无。
     * 由 MapViewModel 持有——Composable 出入 PhotoViewer 会销毁重建，ViewModel 不会。
     */
    pendingFocus: MapFocus?,
    /** 点击照片箭头时记录当时视角，供返回后恢复（避免「返回后跳回定位点」） */
    onRecordFocus: (latitude: Double, longitude: Double, zoomLevel: Double) -> Unit,
    /** 视角恢复完成后清除待恢复项 */
    onFocusConsumed: () -> Unit,
    /** 导入 .spotpack 任务包成功（进图斑仓储 + 图斑渲染），契约见 docs/spotpack_contract_v1.md */
    onSpotPackImported: (SpotPack) -> Unit,
    /** 已导入的 SHP 直读图层（v0.2：选择器 + 视口渲染） */
    vectorLayers: List<VectorSpotLayer>,
    /** 导入 SHP 直读图层成功（进图斑仓储） */
    onVectorLayerImported: (VectorSpotLayer) -> Unit,
    /** 当前选定图斑（地图点选与抽屉选择双向同步的单一来源，归档共用） */
    selectedSpot: SelectedSpot?,
    /** 地图点选命中 → 选定 SHP 直读图斑（与抽屉「选图斑」同一归档接线） */
    onSelectVectorSpot: (VectorSpotLayer, Int) -> Unit,
    /**
     * v0.2.4 现场阻塞修复：地图点选命中 **KML/KMZ 渲染层**图斑。
     * 现场用的是 ArcGIS 贴面导出（clampToGround、无海拔）的 KMZ，没有 DBF 字段表，
     * 也不在 `vectorLayers` 里，此前地图页点它只会静默清空选中。
     */
    onSelectMapSpot: (com.example.xiaofucamera.domain.model.SpotHitCandidate) -> Unit = { },
    /** v0.2.1 第 6 件：地图空白处点选 → 清除当前图斑选择（与抽屉取消选择同一接线） */
    onClearSelectedSpot: () -> Unit = { },
    /** 打开图斑属性页（R2：全字段表格 + 拍照/浏览照片） */
    onOpenSpotAttributes: (layerName: String, spotId: String, featureIndex: Int) -> Unit,
    /**
     * v0.2.1 第 10 件：地图页「拍照」→ 跳相机页预览确认（记录图斑上下文，
     * spotId 可空 = 无图斑普通拍摄）。地图页不再直接 takePicture——
     * 无预览盲拍已按批复废弃。
     */
    onCaptureWithPreview: (spotId: String?) -> Unit = { },
    /** 图层重建/恢复进行中（R3 并发护栏）：点选命中判定暂停 + 禁止新导入 */
    vectorLayerBusy: Boolean = false,
    /** v0.2 R5：矢量图层显示/可选偏好（key = layerName） */
    vectorLayerPrefs: Map<String, com.example.xiaofucamera.data.spot.VectorLayerPrefs.Flags> = emptyMap(),
    /** v0.2 R5：矢量图层开关回调 */
    onVectorLayerVisibleChange: (layerName: String, visible: Boolean) -> Unit = { _, _ -> },
    onVectorLayerSelectableChange: (layerName: String, selectable: Boolean) -> Unit = { _, _ -> },
    /** v0.2 R3：换图斑 ID 字段（几何复用重建，busy 护栏在 AppViewModel） */
    onVectorLayerIdFieldChange: (layer: VectorSpotLayer, field: String) -> Unit = { _, _ -> },
    /** v0.2.1 修 3：字段重建完成信号（层名 to 可选图斑数），Toast 后消费置空 */
    idFieldRebuildDone: Pair<String, Int>? = null,
    onIdFieldRebuildConsumed: () -> Unit = { },
    /** 修 R17-1：字段重建失败信号（层名 to 原因），与 done 对称，同样 Toast 后消费置空 */
    idFieldRebuildError: Pair<String, String>? = null,
    onIdFieldRebuildErrorConsumed: () -> Unit = { },
    /** v0.2 R5：删除矢量图层 */
    onVectorLayerRemove: (layer: VectorSpotLayer) -> Unit = { },
    /**
     * 批复三：KML/KMZ 图层的 ID 字段设置（与 SHP 同一套对话框/唯一值规则/锁定判据）。
     * 落盘在 AppViewModel（记忆 + map_layers.json 一次写完），本页只负责弹窗。
     */
    onMapLayerIdFieldChange: (layer: MapLayer, field: String) -> Unit = { _, _ -> },
    /** 批复三：KML/KMZ 图层重命名（图层名 = 归档目录名）。 */
    onMapLayerRename: (layer: MapLayer, newName: String) -> Unit = { _, _ -> },
    /** 批复三：SHP 图层重命名（清单/偏好/字段记忆一并迁移）。 */
    onVectorLayerRename: (layer: VectorSpotLayer, newName: String) -> Unit = { _, _ -> },
    /** 块1（R1）：工具面板「设置」复用现有设置页。 */
    onOpenSettings: () -> Unit = {},
    /** 块1（R1）：工具面板「关于」复用现有关于页。 */
    onOpenAbout: () -> Unit = {},
    /**
     * 块3：手绘追加写回（IO/重建/缓存由 AppViewModel 承担；结果在主线程回调）。
     * 默认 no-op 保旧调用点：回调 Rejected 提示写回不可用，草稿保留。
     */
    onAppendFeature: (
        layer: MapLayer,
        type: FeatureType,
        points: List<GeoCoordinate>,
        onResult: (AppendFeatureResult) -> Unit
    ) -> Unit = { _, _, _, onResult ->
        onResult(AppendFeatureResult.Rejected("NOT_AVAILABLE", "写回不可用"))
    },
    /**
     * 12-22 晚拍板：删除选中要素（SHP 直读层，1 条；IO/重建/缓存/featureCount 由
     * AppViewModel 承担）。默认 no-op 保旧调用点：回调 Rejected 提示删除不可用。
     */
    onDeleteFeature: (
        layer: MapLayer,
        featureIndex: Int,
        selection: SelectedSpot,
        onResult: (DeleteFeatureResult) -> Unit
    ) -> Unit = { _, _, _, onResult ->
        onResult(DeleteFeatureResult.Rejected("NOT_AVAILABLE", "删除不可用"))
    },
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    // MapView 的创建与标准配置收在 data 层（MapViewFactory）：缩略图与大地图共用同一套规则，
    // 不再各写一遍 multiTouch / 隐藏缩放按钮 / 初始 17 级 / 初始中心
    val mapView = remember { MapViewFactory.create(context, baseLayer, tiandituApiKey) }

    // 视野框到指定要素（导入 KML/SHP/任务包后调用）
    fun frameTo(features: List<com.example.xiaofucamera.domain.model.MapFeature>) {
        val pts = features.flatMap { it.coordinates }
            .filter { it.longitude in -180.0..180.0 && it.latitude in -90.0..90.0 }
            .map { GeoPoint(it.latitude, it.longitude) }
        when {
            pts.size == 1 -> {
                mapView.controller.setZoom(17.0)
                mapView.controller.animateTo(pts.first())
            }
            pts.size > 1 -> mapView.zoomToBoundingBox(
                BoundingBox.fromGeoPoints(pts).increaseByScale(1.4f),
                false
            )
        }
    }

    // v0.2.1 第 10 件：地图页 ImageCapture 直拍绑定已移除——地图页无预览，
    // 直接 takePicture 是盲拍；「拍照」两入口（右下快门 + 底部操作栏）改为
    // 跳相机页预览确认（onCaptureWithPreview），快门/归档由相机页既有链路承担。
    // 相机页/属性页各自绑定自己的 ImageCapture（跨页身份比对机制不受影响）。

    // 图层管理面板 + 矢量导入（KML/KMZ/SHP/ZIP；.spotpack 仅 debug 保留）
    var showLayerPanel by remember { mutableStateOf(false) }
    // 块1（R1，UQ-04/UQ-10）：工具 BottomSheet（图例 / 设置 / 关于 / 授权说明）
    var showToolSheet by remember { mutableStateOf(false) }
    // 块1（R1，B1-6/B1-7）：采集态 —— 选层栏 + 目标层（null = 常态）
    var collectTargetId by remember { mutableStateOf<String?>(null) }
    val collecting = collectTargetId != null
    val collectTargetLayer = collectTargetId?.let { id -> layers.firstOrNull { it.id == id } }
    // 12-22 拍板修订：编辑入口 = MapZone 式两层工具面板，点「采集」钮直接弹面板；
    // 上层行选编辑图层（下拉=图层管理器里眼睛打开的可采 SHP 层），未选层显示「未设置当前编辑图层」。
    // collectUiOpen = 面板已打开（可能还没选层）；collectTargetId != null 才算进入采集逻辑。
    val collectableShpOptions = MapCollectRules
        .editDropdownLayers(layers) { layer ->
            layer.isVisible && (vectorLayerPrefs[layer.name]?.visible ?: true)
        }
        .map { CollectLayerOption(it.id, it.name, com.example.xiaofucamera.core.MapCollectRules.geometryTypeOf(it)) }
    var collectUiOpen by remember { mutableStateOf(false) }
    // 采集态换层且草稿非空 → 先确认放弃（MapZone 原文案），确认后才切目标
    var pendingCollectSwitchId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(collectTargetId, layers) {
        val id = collectTargetId ?: return@LaunchedEffect
        if (layers.none { it.id == id }) {
            collectTargetId = null
            collectUiOpen = false
        }
    }
    // 块3：手绘草稿（绘制态 + 已落顶点）；切换/退出目标层即清空，避免串层
    var drawMode by remember { mutableStateOf(false) }
    var draftPoints by remember { mutableStateOf<List<GeoCoordinate>>(emptyList()) }
    var appendBusy by remember { mutableStateOf(false) }
    // 12-22 晚拍板：选层后手绘**默认选中**（不用每次去点；换方式用户自己点）。
    // 同时记住最近目标层——退出采集后再开面板自动恢复，不重复选层。
    var lastCollectTargetId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(collectTargetId) {
        drawMode = collectTargetId != null && CollectAppendFlowRules.DEFAULT_DRAW_ON_LAYER_SELECT
        draftPoints = emptyList()
        if (collectTargetId != null) lastCollectTargetId = collectTargetId
    }
    // 点层落点即写回（12-22 晚拍板）：写回成功后待选中的新要素（图层名 to 要素下标）——
    // 等内存层重建完成后执行选中（「当前点是被选中状态」，无成功提示）。
    var pendingAutoSelect by remember { mutableStateOf<Pair<String, Int>?>(null) }
    LaunchedEffect(pendingAutoSelect, vectorLayers) {
        val pending = pendingAutoSelect ?: return@LaunchedEffect
        val rebuilt = vectorLayers.firstOrNull { it.layerName == pending.first }
        if (rebuilt != null && pending.second >= 0 && pending.second < rebuilt.store.featureCount) {
            pendingAutoSelect = null
            onSelectVectorSpot(rebuilt, pending.second)
        }
    }
    // 块2a-3：采集态只读展示目标 SHP 层（被隐藏时强制可见，退出恢复原显隐）
    var preCollectHiddenLayer by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(collecting, collectTargetLayer, vectorLayers) {
        val target = collectTargetLayer
        if (collecting && target != null && target.type == LayerType.SHP) {
            val rt = vectorLayers.firstOrNull {
                it.layerName == target.name ||
                    (it.store.shpPath != null && it.store.shpPath == target.filePath)
            }
            if (rt != null) {
                val flags = vectorLayerPrefs[rt.layerName]
                    ?: com.example.xiaofucamera.data.spot.VectorLayerPrefs.Flags()
                if (CollectMenuRules.forceVisibleOnEnter(flags.visible) != null) {
                    preCollectHiddenLayer = rt.layerName
                    onVectorLayerVisibleChange(rt.layerName, true)
                }
            }
        } else if (!collecting) {
            val name = preCollectHiddenLayer
            if (name != null) {
                preCollectHiddenLayer = null
                onVectorLayerVisibleChange(name, false)
            }
        }
    }
    // 块1（R1，B1-8；R2 拍板 1）：导出 GeoJSON —— 先生成文本，SAF 选落点后写入；
    // MIME 用 application/geo+json + 建议名 <图层名>.geojson；若系统仍追加 .json，保存后改名去重。
    var pendingExportText by remember { mutableStateOf<String?>(null) }
    var pendingExportRequestedName by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(GeoJsonExportNaming.MIME_TYPE)
    ) { uri ->
        val text = pendingExportText
        val requestedName = pendingExportRequestedName
        pendingExportText = null
        pendingExportRequestedName = null
        if (uri == null || text == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use {
                it.write(text.toByteArray(Charsets.UTF_8))
            } ?: error("无法打开输出流")
            // R2：系统追加 .json 时改名去重（失败不影响已写入的内容）
            val actualName = queryDisplayName(context.contentResolver, uri)
            if (actualName != null && requestedName != null &&
                GeoJsonExportNaming.isDuplicateJsonSuffix(actualName, requestedName)
            ) {
                runCatching {
                    DocumentsContract.renameDocument(
                        context.contentResolver, uri, GeoJsonExportNaming.dedupedName(actualName)
                    )
                }
            }
        }.onSuccess {
            Toast.makeText(context, "已导出 GeoJSON", Toast.LENGTH_SHORT).show()
        }.onFailure { e ->
            Toast.makeText(context, "导出失败：${e.message}", Toast.LENGTH_LONG).show()
        }
    }
    // r29：各图层已有照片数（复用 r28 整盘重扫结果，不另建缓存）→ ID 字段锁定依据
    val photoCountsByLayer = remember(photoMarkGroups) {
        photoMarkGroups.associate { it.name to it.totalCount }
    }
    var importing by remember { mutableStateOf(false) }
    /**
     * 最近一次导入的**具体失败原因**（D2.5 第二包：3D GeoJSON 校验失败必须说清是哪条规则）。
     *
     * 旧实现只打 logcat，界面统一回「无法识别的文件」——现场拿不到 adb 时
     * 完全不知道是缺 `vertical_datum` 还是某个要素缺 z。
     */
    var importFailure by remember { mutableStateOf<String?>(null) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    val importPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) pendingImportUri = uri }
    // ---- v0.2 R3：SHP 导入不再打断问询字段——记忆字段自动建层，
    //      无记忆时建纯渲染层，字段在图层管理「字段」按钮里设置 ----
    var shpScanning by remember { mutableStateOf<String?>(null) }
    var shpBuilding by remember { mutableStateOf<Pair<String, Float>?>(null) }
    // R3 字段选择对话框（图层管理入口）：层 + 头部字段清单 + 唯一值预检状态
    class FieldDialogData(
        val layer: VectorSpotLayer,
        val fields: List<Pair<String, Char>>,
        val recordCount: Int,
    )
    /** 唯一值字段预检拒绝（v0.2.2 追加批次第 2 件）。 */
    class FieldReject(val field: String, val duplicates: Int, val allBlank: Boolean)

    /**
     * KML/KMZ 的 ID 字段选择（v0.2.4 批复二：**与 SHP 同一套对话框与规则**）。
     *
     * 差别只有数据来源：SHP 靠 .dbf 流扫（[DbfUniqueStats]），KML 的字段值就在
     * `MapFeature.extendedData` 里，直接在内存里统计（[KmlSpotIdResolver]）。
     * 唯一性的判定与拒绝文案完全相同——这才是"同一套规则"的意思。
     */
    class MapFieldDialogData(
        val layerName: String,
        val type: LayerType,
        val features: List<MapFeature>,
        val fields: List<Pair<String, Char>>,
        val recordCount: Int,
        /** true = 导入流程（确认后建层）；false = 已有图层换字段。 */
        val isImport: Boolean,
    )

    var mapFieldDialog by remember { mutableStateOf<MapFieldDialogData?>(null) }

    /** r54：正在编辑标注设置的图层（null = 弹层关闭）。 */
    var labelEditLayer by remember { mutableStateOf<com.example.xiaofucamera.domain.model.MapLayer?>(null) }

    /** r55b：正在编辑符号设置的图层（null = 弹层关闭）。 */
    var symbolEditLayer by remember { mutableStateOf<com.example.xiaofucamera.domain.model.MapLayer?>(null) }

    var fieldDialogData by remember { mutableStateOf<FieldDialogData?>(null) }
    var fieldSwitching by remember { mutableStateOf(false) }
    /** 字段唯一值预览（字段名 → min(唯一值, 500)），打开对话框时现扫。 */
    var fieldUniquePreview by remember { mutableStateOf<Map<String, Int>>(emptyMap()) }
    /** 精确校验进行中（1GB dbf 单字段流扫，显示进度框）。 */
    var fieldCheckBusy by remember { mutableStateOf(false) }
    /** 重复值拒绝弹窗。 */
    var fieldReject by remember { mutableStateOf<FieldReject?>(null) }
    /** 替换旧字段且已有归档照片时的确认弹窗（字段 to 照片数）。 */
    var fieldReplaceConfirm by remember { mutableStateOf<Pair<String, Int>?>(null) }
    /** 精确唯一值缓存（key = 层名|字段名），避免反复流扫同一字段。 */
    val fieldUniqueCache = remember {
        androidx.compose.runtime.mutableStateMapOf<String, com.example.xiaofucamera.data.parser.dbf.DbfUniqueStats.Exact>()
    }
    val importScope = rememberCoroutineScope()

    // ---- v0.2.1：scoped-storage 机型（API 29+）SHP 直读走 SAF 目录树拷贝 ----
    // Mate 20 Pro（鸿蒙4.0 / API 29）实证：File 直路径必 EACCES（scoped storage
    // FUSE；MANAGE_EXTERNAL_STORAGE 是 API 30 权限，「所有文件访问」解不了），
    // 唯一可靠通道 = SAF 流（zip 链路已实证）。拷贝源禁 _data 物理路径。
    var shpCopying by remember { mutableStateOf<Pair<String, Float>?>(null) }
    /** zip 内无 .shp 时的包内件名（诊断文案用；null = 本次不是「zip 无 shp」）。 */
    var zipEntryNames by remember { mutableStateOf<List<String>?>(null) }
    /** 等待目录授权的 shp 显示名（OpenDocumentTree 回调消费）。 */
    var treeLauncherRequest by remember { mutableStateOf<String?>(null) }
    /** 目录授权完成 → 交 LaunchedEffect 触发拷贝（避免 local fun 互相前向引用）。 */
    var treeGrantedFor by remember { mutableStateOf<Pair<String, Uri>?>(null) }
    val treePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        val target = treeLauncherRequest
        treeLauncherRequest = null
        if (uri != null && target != null) {
            SafShpCopier.saveTree(context, uri)
            treeGrantedFor = target to uri
        }
    }

    // 块2a-3：同名冲突弹窗状态（覆盖 / 另存为 / 取消）
    class ShpConflict(
        val stagedShp: File,
        val displayName: String?,
        val existingBase: String,
        val idField: String?,
        val note: String?,
        val stagingDir: File?,
    )
    var pendingShpConflict by remember { mutableStateOf<ShpConflict?>(null) }

    // 1.1.0 主库阶段1：SHP 导入去向问询状态（flag 开时 SAF 拷贝完成先问、再分流）
    class ShpDestinationChoice(
        val stagedShp: File,
        val displayName: String,
        val idField: String?,
        val stagingDir: File?,
    )
    var pendingShpDestination by remember { mutableStateOf<ShpDestinationChoice?>(null) }
    // 12-23 拍板（MapZone 式）：底部「导出」→ 主库多选导出对话框（图层多选 + db/SHP/KML + 文件名）
    var showMainDbExportDialog by remember { mutableStateOf(false) }

    fun finishShpImport(
        imported: ShpLayerImporter.Outcome.Imported,
        idField: String?,
        note: String?,
    ) {
        val layerName = imported.sidecar.name
        importScope.launch {
            shpBuilding = layerName to 0f
            var fallback: Pair<String, String>? = null
            runCatching {
                withContext(Dispatchers.IO) {
                    val built = com.example.xiaofucamera.data.parser.shp.ShapefileImporter.build(
                        shpFile = imported.shpFile,
                        idField = idField ?: imported.sidecar.nameField,
                        onProgress = { done, total ->
                            shpBuilding = layerName to (if (total > 0) done.toFloat() / total else 0f)
                        },
                        onIdFieldFallback = { requested, used -> fallback = requested to used },
                    )
                    if (built.layerName == layerName) built else VectorSpotLayer(
                        layerName = layerName,
                        sourceName = built.sourceName,
                        idField = built.idField,
                        spotIds = built.spotIds,
                        rawSpotIds = built.rawSpotIds,
                        store = built.store,
                        dbfEncoding = built.dbfEncoding,
                    )
                }
            }.onSuccess { layer ->
                shpBuilding = null
                val shpPath = imported.shpFile.absolutePath
                val existing = layers.firstOrNull {
                    it.type == LayerType.SHP && (it.filePath == shpPath || it.name == layerName)
                }
                val newLayer = MapLayer(
                    id = existing?.id ?: java.util.UUID.randomUUID().toString(),
                    name = layerName,
                    type = LayerType.SHP,
                    filePath = shpPath,
                    isVisible = existing?.isVisible ?: true,
                    color = existing?.color ?: -43230,
                    features = emptyList(),
                    shpMeta = imported.meta,
                )
                onLayersChanged(
                    layers.filterNot {
                        it.id == newLayer.id ||
                            (it.type == LayerType.SHP && (it.filePath == shpPath || it.name == layerName))
                    } + newLayer
                )
                onVectorLayerImported(layer)
                val b = layer.store.bbox
                if (b.size == 4) {
                    mapView.zoomToBoundingBox(
                        BoundingBox(b[3].toDouble(), b[2].toDouble(), b[1].toDouble(), b[0].toDouble()),
                        false, 64
                    )
                }
                val selectable = layer.selectableIndices.size
                val usedField = layer.idField.takeIf { it.isNotBlank() }
                val degraded = fallback
                val readOnlyNote = imported.meta.blockReason
                    ?.takeIf { !imported.meta.collectable }
                    ?.let { "（只读：$it）" } ?: ""
                val baseMsg = when {
                    degraded != null ->
                        "已导入「$layerName」：${imported.meta.featureCount} 要素$readOnlyNote，" +
                            "$selectable 个可选图斑。" +
                            com.example.xiaofucamera.data.parser.ImportSniffDiagnostics
                                .idFieldFallbackNote(degraded.first, degraded.second)
                    usedField == null ->
                        "已导入「$layerName」：${imported.meta.featureCount} 要素$readOnlyNote。" +
                            "请到图层管理 →「字段」设置图斑 ID 字段后即可点选拍摄"
                    else ->
                        "已导入图层「$layerName」：${imported.meta.featureCount} 要素$readOnlyNote，" +
                            "$selectable 个可选图斑（ID 字段：$usedField）"
                }
                Toast.makeText(
                    context,
                    if (note.isNullOrBlank()) baseMsg else "$baseMsg\n$note",
                    Toast.LENGTH_LONG
                ).show()
            }.onFailure {
                shpBuilding = null
                android.util.Log.e("XC_Import", "SHP 建层失败", it)
                Toast.makeText(context, "SHP 建层失败：${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    fun startShpBuild(
        shpFile: File,
        idField: String?,
        note: String? = null,
        displayName: String? = null,
        stagingDir: File? = null,
    ) {
        val dataRoot = com.example.xiaofucamera.core.layer.ShpDataRoot.from(context)
        val importer = ShpLayerImporter(dataRoot)
        importScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { importer.import(shpFile, displayName, null) }
                    .getOrElse { ShpLayerImporter.Outcome.Rejected(it.message ?: "导入失败") }
            }
            when (outcome) {
                is ShpLayerImporter.Outcome.Imported -> {
                    importer.cleanupStaging(stagingDir)
                    finishShpImport(outcome, idField, note)
                }
                is ShpLayerImporter.Outcome.NeedsDecision -> {
                    pendingShpConflict = ShpConflict(
                        shpFile, displayName, outcome.existingBase, idField, note, stagingDir
                    )
                }
                is ShpLayerImporter.Outcome.Rejected -> {
                    importer.cleanupStaging(stagingDir)
                    android.util.Log.e("XC_Import", "SHP 导入被拒：${outcome.reason}")
                    Toast.makeText(context, "SHP 导入失败：${outcome.reason}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun resolveShpConflict(conflict: ShpConflict, policy: ShpLayerImporter.Policy) {
        pendingShpConflict = null
        val dataRoot = com.example.xiaofucamera.core.layer.ShpDataRoot.from(context)
        val importer = ShpLayerImporter(dataRoot)
        importScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching { importer.import(conflict.stagedShp, conflict.existingBase, policy) }
                    .getOrElse { ShpLayerImporter.Outcome.Rejected(it.message ?: "导入失败") }
            }
            importer.cleanupStaging(conflict.stagingDir)
            when (outcome) {
                is ShpLayerImporter.Outcome.Imported -> finishShpImport(outcome, conflict.idField, conflict.note)
                is ShpLayerImporter.Outcome.NeedsDecision ->
                    Toast.makeText(context, "图层「${outcome.existingBase}」已存在", Toast.LENGTH_LONG).show()
                is ShpLayerImporter.Outcome.Rejected -> {
                    android.util.Log.e("XC_Import", "SHP 导入被拒：${outcome.reason}")
                    Toast.makeText(context, "SHP 导入失败：${outcome.reason}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** SAF 目录树拷贝 shp/shx/dbf/prj/cpg → dataRoot 下暂存目录 → 导入器落 data/<层>/。 */
    suspend fun runSafCopy(displayName: String, tree: Uri) {
        shpCopying = "正在拷贝 SHP 文件…" to 0f
        val base = displayName.substringBeforeLast('.')
        // d012 C1-C3：staging 迁应用私有根（A11+ 无 MANAGE 恒可写）；落层根走 ShpDataRoot
        val dataRoot = com.example.xiaofucamera.core.layer.ShpDataRoot.from(context)
        val importer = ShpLayerImporter(dataRoot)
        val staging = withContext(Dispatchers.IO) {
            runCatching { importer.stagingRoot(context)?.let { importer.newStagingDir(it) } }.getOrNull()
        }
        if (staging == null) {
            shpCopying = null
            Toast.makeText(context, "SHP 拷贝失败：无法创建暂存目录", Toast.LENGTH_LONG).show()
            return
        }
        val set = withContext(Dispatchers.IO) {
            runCatching {
                SafShpCopier.copyShpSet(
                    context, tree, displayName, staging
                ) { copied, total ->
                    if (total > 0) shpCopying = "正在拷贝 SHP 文件…" to (copied.toFloat() / total)
                }
            }
        }
        shpCopying = null
        set.onSuccess { result ->
            val layerBase = result.shpFile.nameWithoutExtension
            val remembered = context.getSharedPreferences(
                SPOT_ID_FIELD_PREFS, android.content.Context.MODE_PRIVATE
            ).getString(layerBase, null)
            // 1.1.0 主库阶段1（flag 默认关）：flag 开时先问去向——主库 or SHP 图层；
            // flag 关走原路径逐位不变。暂存目录两种去向都要留到导入完成后清。
            if (mainDbImportFlag) {
                pendingShpDestination = ShpDestinationChoice(
                    stagedShp = result.shpFile,
                    displayName = base,
                    idField = remembered,
                    stagingDir = staging,
                )
            } else {
                startShpBuild(result.shpFile, remembered, displayName = base, stagingDir = staging)
            }
        }.onFailure {
            staging.deleteRecursively()
            if (it is SafShpCopier.ShpFileNotFoundException) {
                // 缓存目录里没有这个 shp（换文件夹导入）→ 重弹目录选框
                treeLauncherRequest = displayName
                treePicker.launch(null)
            } else {
                android.util.Log.e("XC_Import", "SHP 拷贝失败", it)
                Toast.makeText(context, "SHP 拷贝失败：${it.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
    // ⚠️ key 自我取消陷阱（v0.2 验收期踩过同型坑）：key 必须在 runSafCopy 完成
    // 之后才能清——工作途中改 key 会取消本 effect 协程，拷贝虽落盘但挂起后的
    // 状态回写（shpCopying=null→对话框、startShpBuild→解析）全部被丢弃。
    LaunchedEffect(treeGrantedFor) {
        val pair = treeGrantedFor ?: return@LaunchedEffect
        try {
            runSafCopy(pair.first, pair.second)
        } finally {
            treeGrantedFor = null
        }
    }

    /**
     * SAF uri → 主存储物理路径（siblings dbf/prj 需要；无则报错）。
     * 三层降级：_data 列 → 文档 ID 自解析（raw:/primary: 前缀）→ 均失败返回 null。
     * API 33+ 部分 provider 不再返回 _data（scoped storage 收紧），故必须有降级链。
     */
    fun resolveDataPath(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf("_data"), null, null, null)?.use { c ->
            val idx = c.getColumnIndex("_data")
            if (idx >= 0 && c.moveToFirst()) {
                val p = c.getString(idx)
                if (!p.isNullOrBlank() && File(p).isFile) return@runCatching p
            }
        }
        // 降级：从 SAF 文档 ID 解析物理路径（Uri.getLastPathSegment 已做百分号解码）
        val seg = uri.lastPathSegment ?: return@runCatching null
        val candidate = when {
            seg.startsWith("raw:") -> seg.removePrefix("raw:")
            seg.startsWith("primary:") -> "/storage/emulated/0/" + seg.removePrefix("primary:")
            else -> null
        }?.takeIf { !it.contains("..") }
        candidate?.takeIf { File(it).isFile }
    }.getOrNull()

    /**
     * KML/KMZ 要素 → 图斑任务包（v0.2 验收6）：
     * spotId = 选定 ID 字段值（**v0.2.4 批复二**：没设字段时退回要素名清洗，契约 §4），
     * 几何转 GeoJSON Polygon 外环（4326），centroid 用顶点均值（缺省兜底语义与 spotpack 一致）。
     * 非面要素（POINT/LINE）跳过——图斑归档语义只对面状图斑成立。
     * 字段值为空的要素**不再跳过**（v0.2.4 真机反馈）：ID 字段空时回退要素名，
     * 与 [com.example.xiaofucamera.core.KmlSpotIdResolver.spotIdOf] 同源；
     * 只有名字也空的要素才跳过（那时确实定不出归档目录名）。
     */
    fun featuresToSpotPack(
        packName: String,
        features: List<MapFeature>,
        idField: String? = null,
    ): SpotPack = com.example.xiaofucamera.core.SpotPackBuilder
        .fromFeatures(packName, features, idField)

    /**
     * KML/KMZ 建层（导入与改字段共用一条路径，避免两处各拼一遍图层参数）。
     *
     * 与 SHP 的分工完全一致：
     * - `idField != null` → 选中图斑拍照落到 `{图层名}/{字段值}/`（归档管线未改）；
     * - `idField == null` → spotId 退回要素名，行为与升级前逐位相同。
     */
    fun buildKmlLayer(
        layerName: String,
        type: LayerType,
        features: List<MapFeature>,
        idField: String?,
    ) {
        // r56b：建层这一段是 1 万图斑导入的第二段内存高峰（任务包 + 图层 + 落盘）。
        // 单独计时/记堆，出问题时能一眼看出是解析、建层还是落盘。
        val buildStart = com.example.xiaofucamera.core.bench.BenchProbe.nowMs()
        com.example.xiaofucamera.core.bench.BenchProbe.markHeap("import_build_begin")
        if (type == LayerType.KML || type == LayerType.KMZ || type == LayerType.GEOJSON) {
            onSpotPackImported(featuresToSpotPack(layerName, features, idField))
        }
        // 同名替换（同上：防重复导入累积渲染层）
        onLayersChanged(
            layers.filterNot { it.name == layerName } + MapLayer(
                name = layerName,
                type = type,
                features = features,
                idField = idField,
            )
        )
        frameTo(features)
        com.example.xiaofucamera.core.bench.BenchProbe.markSince("import_build", buildStart)
        com.example.xiaofucamera.core.bench.BenchProbe.markHeap("import_build_end")
        val fieldNote = idField?.let { "，图斑 ID 字段：$it" }
            ?: "（未设 ID 字段，点选按要素名归档）"
        Toast.makeText(
            context,
            "已导入 ${features.size} 个要素$fieldNote",
            Toast.LENGTH_SHORT
        ).show()
    }

    /** 记住 KML 图层的 ID 字段（与 SHP 同一份记忆，key = 图层名）。 */
    fun rememberMapIdField(layerName: String, field: String) {
        context.getSharedPreferences(
            SPOT_ID_FIELD_PREFS, android.content.Context.MODE_PRIVATE
        ).edit().putString(layerName, field).apply()
    }

    /** 已有 KML/KMZ 图层换 ID 字段（批复三：图层管理「字段」入口）。
     *  只改渲染层元数据，几何/要素完全不动；记忆与落盘由 AppViewModel 统一负责。 */
    fun applyMapLayerIdField(layer: MapLayer, field: String) {
        mapFieldDialog = null
        onMapLayerIdFieldChange(layer, field)
        val stat = com.example.xiaofucamera.core.KmlSpotIdResolver.uniqueStats(layer.features, field)
        android.util.Log.i(
            "XC_Import",
            "KML 图层「${layer.name}」ID 字段 → $field（${layer.features.size} 要素，" +
                "${stat.nonBlankCount} 个非空，${stat.uniqueCount} 个唯一值）"
        )
    }

    LaunchedEffect(pendingImportUri) {
        val uri = pendingImportUri ?: return@LaunchedEffect
        importFailure = null
        val displayName = runCatching {
            context.contentResolver.query(uri, null, null, null, null)
                ?.use { cursor ->
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
                } ?: "导入图层"
        }.getOrDefault("导入图层")

        // ---- 修复项 2（r22）：嗅探阶段就分诊，别等到解析完再统一报「无法识别」----
        val importExt = com.example.xiaofucamera.data.parser.ImportSniffDiagnostics
            .extensionOf(displayName)
        // ① 选中了 .dbf/.shx/.prj 这类附属文件：单独导入永远建不了层，点名指路
        if (importExt in com.example.xiaofucamera.data.parser.ImportSniffDiagnostics
                .SIDECAR_EXTENSIONS
        ) {
            pendingImportUri = null
            val msg = com.example.xiaofucamera.data.parser.ImportSniffDiagnostics
                .sidecarMessage(importExt)
            // 现场支持靠这行日志回溯（Toast 一闪而过，用户复述容易失真）
            android.util.Log.w("XC_Import", "导入分诊(附属文件)：$msg")
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            return@LaunchedEffect
        }
        // ② 扩展名不在白名单：立刻回报实际后缀，连文件都不读
        //   （旧实现会整文件 readBytes 再判 null——几 MB 的 .dat 白等一轮）
        if (importExt !in com.example.xiaofucamera.data.parser.ImportSniffDiagnostics
                .DIRECT_EXTENSIONS
        ) {
            pendingImportUri = null
            val msg = com.example.xiaofucamera.data.parser.ImportSniffDiagnostics
                .unsupportedMessage(displayName)
            android.util.Log.w("XC_Import", "导入分诊(不支持的类型)：$msg")
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            return@LaunchedEffect
        }

        // v0.2：.shp 走直读三件套（shp+dbf+prj 兄弟文件），不再整文件读入
        // ⚠️ pendingImportUri 是本 LaunchedEffect 的 key：重活结束前不得改写它，
        // 否则 key 变化会取消本 effect 协程——withContext(IO) 的长扫描结果被丢弃、
        // shpScanning 永远无法清除（进度框永久卡死）。必须在扫描完成后再清。
        if (importExt == "shp") {
            // v0.2.1：API 29+（scoped storage 制式）一律 SAF 目录树拷贝——
            // File 直路径在 Mate 20 Pro（API 29）实证必 EACCES，禁 _data；
            // API ≤28（传统存储）保留直读（Mate 9 实证可用且免大文件拷贝）。
            // 915a2f1 的 isExternalStorageManager 引导随本改造退役（SAF 流不需要它）。
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val tree = SafShpCopier.cachedTree(context)
                if (tree == null) {
                    pendingImportUri = null // 纯同步路径，无挂起点，立即清 key 安全
                    treeLauncherRequest = displayName
                    treePicker.launch(null)
                    return@LaunchedEffect
                }
                runSafCopy(displayName, tree)
                pendingImportUri = null
                return@LaunchedEffect
            }
            shpScanning = "正在读取 SHP 结构…"
            val prepared = withContext(Dispatchers.IO) {
                runCatching {
                    val path = resolveDataPath(uri)
                        ?: error("无法定位文件物理路径（请把 .shp/.dbf/.prj 放在手机存储后从「文件」选择）")
                    val shpFile = File(path)
                    shpFile to com.example.xiaofucamera.data.parser.shp.ShapefileImporter.probe(shpFile)
                }
            }
            shpScanning = null
            pendingImportUri = null
            prepared.onSuccess { (shpFile, probe) ->
                val layerName = SpotIdSanitizer.sanitizeSegment(shpFile.nameWithoutExtension)
                val remembered = context.getSharedPreferences(
                    SPOT_ID_FIELD_PREFS, android.content.Context.MODE_PRIVATE
                ).getString(layerName, null)
                // R3：不再弹字段问询——记忆字段自动建层；无记忆建纯渲染层
                startShpBuild(shpFile, remembered)
            }.onFailure {
                android.util.Log.e("XC_Import", "SHP 读取失败", it)
                if (it.message?.contains("EACCES") == true) {
                    // v0.2.1 引导文案定稿（诊断结论 2026-11-10）：
                    // 假设 1「授权后重启生效」未坐实（Mate 20 Pro API29 实证重启无效，
                    // 根因 = scoped storage FUSE 制式）→ 措辞取非肯定句（"部分机型"），
                    // 且 API29+ 的制式性 EACCES 已由 SAF 拷贝通道绕开，本分支仅剩
                    // API≤28 传统制式的机型差异场景；兜底指引 = zip 导入（SAF 流）。
                    Toast.makeText(
                        context,
                        "SHP 读取失败（权限被拒）。部分机型需重启 app 后权限生效，请重启再试；" +
                            "若仍失败，可将 .shp/.dbf/.prj 打包成 zip 后导入",
                        Toast.LENGTH_LONG
                    ).show()
                } else {
                    Toast.makeText(context, "SHP 读取失败：${it.message}", Toast.LENGTH_LONG).show()
                }
            }
            return@LaunchedEffect
        }

        // v0.2.1：zip 内含 .shp → 解压进私有目录重建 VectorSpotLayer
        // （字段元数据 + spotIds + 点选/属性/拍照全链，与直读层同一待遇；
        // 分诊 B①批复：zip-SHP 纯渲染是 v0.2 范围缺口，本版补齐）
        if (importExt == "zip") {
            shpCopying = "正在解压 SHP 压缩包…" to 0f
            // d012 C1-C3：staging 迁应用私有根（A11+ 无 MANAGE 恒可写）；落层根走 ShpDataRoot
            val zipDataRoot = com.example.xiaofucamera.core.layer.ShpDataRoot.from(context)
            val zipImporter = ShpLayerImporter(zipDataRoot)
            val zipStaging = withContext(Dispatchers.IO) {
                runCatching {
                    zipImporter.stagingRoot(context)?.let { zipImporter.newStagingDir(it) }
                }.getOrNull()
            }
            if (zipStaging == null) {
                shpCopying = null
                pendingImportUri = null
                Toast.makeText(context, "SHP 解压失败：无法创建暂存目录", Toast.LENGTH_LONG).show()
                return@LaunchedEffect
            }
            val outcome = withContext(Dispatchers.IO) {
                SafShpCopier.extractFromZip(
                    context, uri, displayName.substringBeforeLast('.'), destDirOverride = zipStaging
                ) { copied, total ->
                    if (total > 0) {
                        shpCopying = "正在解压 SHP 压缩包…" to (copied.toFloat() / total)
                    }
                }
            }
            shpCopying = null
            when (outcome) {
                is SafShpCopier.ZipImport.Unreadable -> {
                    zipImporter.cleanupStaging(zipStaging)
                    val msg = com.example.xiaofucamera.data.parser.ImportSniffDiagnostics
                        .zipUnreadableMessage(outcome.reason)
                    android.util.Log.e("XC_Import", "导入分诊(zip 不可读)：$msg")
                    pendingImportUri = null
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    return@LaunchedEffect
                }
                is SafShpCopier.ZipImport.NoShp -> {
                    zipImporter.cleanupStaging(zipStaging)
                    // ⚠️ 这里**不能**先清 pendingImportUri：它是本 LaunchedEffect 的 key，
                    // 改 key 会取消本协程，下方 KML 解析链（zip 内是 KML 的常见场景）直接丢掉。
                    android.util.Log.w(
                        "XC_Import",
                        "导入分诊(zip 内无 shp)：${outcome.entryNames}"
                    )
                    // 回落 KML/KMZ 解析链；若最终仍无结果，null 分支用件名给出精确原因
                    zipEntryNames = outcome.entryNames
                }
                is SafShpCopier.ZipImport.Success -> {
                    pendingImportUri = null
                    val set = outcome.set
                    if (set.dbfFile != null) {
                        val remembered = context.getSharedPreferences(
                            SPOT_ID_FIELD_PREFS, android.content.Context.MODE_PRIVATE
                        ).getString(set.shpFile.nameWithoutExtension, null)
                        // 缺 .shx 由 ShxBuilder 按 .shp 重建；缺件提示仍附在导入成功文案后
                        startShpBuild(
                            set.shpFile, remembered,
                            com.example.xiaofucamera.data.parser.ImportSniffDiagnostics
                                .zipMissingPartsNote(outcome.entryNames),
                            displayName = displayName.substringBeforeLast('.'),
                            stagingDir = zipStaging
                        )
                    } else {
                        zipImporter.cleanupStaging(zipStaging)
                        Toast.makeText(
                            context,
                            com.example.xiaofucamera.data.parser.ImportSniffDiagnostics
                                .zipNoDbfMessage(outcome.entryNames),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                    return@LaunchedEffect
                }
            }
        }

        // v0.2 降级（任务令 E）：.spotpack 仅 debug 构建可导入
        if (importExt == "spotpack" && !BuildConfig.DEBUG) {
            pendingImportUri = null
            Toast.makeText(context, "任务包导入已停用，请直接导入 SHP/KML", Toast.LENGTH_LONG).show()
            return@LaunchedEffect
        }

        importing = true
        val parsed = withContext(Dispatchers.IO) {
            com.example.xiaofucamera.core.bench.BenchProbe.markHeap("import_parse_begin")
            val result = runCatching {
                com.example.xiaofucamera.core.bench.BenchProbe.measure("import_parse") {
                    context.contentResolver.openInputStream(uri)!!.use { input ->
                        VectorImportParser.parse(displayName, input)
                    }
                }
            }.onFailure {
                importFailure = it.message ?: it.javaClass.simpleName
                android.util.Log.e("XC_Import", "导入解析失败: ${it.javaClass.simpleName}: ${it.message}", it)
            }.getOrNull()
            // r56b：解析完成后立刻打一次堆——这是「对象树稳态」的起点，
            // 后面的建层/落盘都是在这之上加量（OOM 归因就靠这几条）。
            com.example.xiaofucamera.core.bench.BenchProbe.markHeap("import_parse_end")
            result
        }
        importing = false
        pendingImportUri = null
        val zipNames = zipEntryNames
        zipEntryNames = null
        when (parsed) {
            null -> {
                // 修复项 2（r22）：按「已知的具体原因」回报，不再一句话打回
                val msg = if (zipNames != null) {
                    com.example.xiaofucamera.data.parser.ImportSniffDiagnostics
                        .zipNoShpMessage(zipNames)
                } else if (importFailure != null) {
                    // 解析器给出的具体原因（3D GeoJSON 的字段校验就走这条）
                    "导入失败：$importFailure"
                } else {
                    com.example.xiaofucamera.data.parser.ImportSniffDiagnostics
                        .parseFailureMessage(displayName)
                }
                importFailure = null
                android.util.Log.w("XC_Import", "导入分诊(解析无结果)：$msg")
                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            }
            is VectorImportResult.SpotPackData -> {
                // 图斑任务包：进图斑仓储（选择器用）+ 以独立样式渲染成图层
                val pack = parsed.pack
                if (pack.spots.isEmpty()) {
                    Toast.makeText(context, "任务包中没有图斑", Toast.LENGTH_SHORT).show()
                } else {
                    onSpotPackImported(pack)
                    val features = pack.spots.mapNotNull { SpotFeatureMapper.toMapFeature(it) }
                    // 同名替换（与仓储 importPack 语义对齐）：重复导入同一任务包时
                    // 渲染层不能累积旧条目，否则 map_layers.json 持久化后每次重启都显示多层
                    onLayersChanged(
                        layers.filterNot { it.name == pack.packName } + MapLayer(
                            name = pack.packName,
                            type = LayerType.SPOT_PACK,
                            features = features,
                            color = SpotFeatureMapper.SPOT_STROKE_COLOR
                        )
                    )
                    frameTo(features)
                    Toast.makeText(
                        context,
                        "已导入任务包「${pack.packName}」（${pack.spots.size} 个图斑）",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            is VectorImportResult.Features -> {
                if (parsed.features.isEmpty()) {
                    Toast.makeText(context, "文件中没有可用要素", Toast.LENGTH_SHORT).show()
                } else {
                    val layerName = parsed.features.firstOrNull { it.name.contains('-') }
                        ?.name?.substringBeforeLast('-')?.ifBlank { null }
                        ?: SpotIdSanitizer.sanitizePackName(
                            displayName.substringBeforeLast('.')
                        )
                    // v0.2 验收6：KML/KMZ 要素同时进图斑仓储——图斑选择/拍摄归档
                    // 复用 spotpack 同一条链路（{packName}/{spotId}/），渲染不变。
                    //
                    // v0.2.4 批复二：KML/KMZ 的图斑 ID 字段与 SHP 同一套规则。
                    // 有属性字段就先把字段选出来（同一份记忆 v11_spot_id_fields：
                    // 记忆命中即静默采用，与 SHP「R3 不再弹问询」口径一致；
                    // 没记忆才弹「选择图斑 ID 字段」，取消 = 不设字段 = 退回要素名）。
                    if (parsed.type == LayerType.KML || parsed.type == LayerType.KMZ ||
                        parsed.type == LayerType.GEOJSON
                    ) {
                        // r52：**先**兜底合成唯一值字段，**再**做字段决策（顺序不可反）。
                        // 反过来的话会先算出"没有可用字段 → NoFields"，兜底白做；
                        // 而且合成是"没有可用唯一值"才触发，不能用合成结果去判断要不要合成。
                        val guarded = com.example.xiaofucamera.core.KmlUniqueIdGuard
                            .ensureUniqueIdField(parsed.features, parsed.attributeFields)
                        val features = guarded.features
                        val synthesized = guarded.synthesizedField
                        if (synthesized != null) {
                            android.util.Log.i(
                                "XC_Import",
                                "图层${layerName}缺少唯一值字段，已自动合成${synthesized}" +
                                    "（${features.size} 个要素，值 0…${features.size - 1}）"
                            )
                        }
                        val fields = com.example.xiaofucamera.core.KmlSpotIdResolver
                            .fieldNames(features, parsed.attributeFields)
                        val remembered = context.getSharedPreferences(
                            SPOT_ID_FIELD_PREFS, android.content.Context.MODE_PRIVATE
                        ).getString(layerName, null)
                        if (synthesized != null) {
                            // 自己按加载顺序合成的列天然唯一，直接采用，不再弹问询——
                            // 用户要的是"导入就能点选/归档"，不是再选一次刚生成的字段。
                            rememberMapIdField(layerName, synthesized)
                            buildKmlLayer(layerName, parsed.type, features, synthesized)
                        } else {
                            when (val decision = com.example.xiaofucamera.core.KmlIdFieldRules
                                .decideImport(fields, remembered)) {
                                // 没有属性字段（纯几何 KML）→ 与升级前完全一致
                                com.example.xiaofucamera.core.KmlIdFieldRules.ImportDecision.NoFields ->
                                    buildKmlLayer(layerName, parsed.type, features, null)

                                is com.example.xiaofucamera.core.KmlIdFieldRules.ImportDecision.UseRemembered ->
                                    buildKmlLayer(
                                        layerName, parsed.type, features, decision.field
                                    )

                                com.example.xiaofucamera.core.KmlIdFieldRules.ImportDecision.AskUser ->
                                    mapFieldDialog = MapFieldDialogData(
                                        layerName = layerName,
                                        type = parsed.type,
                                        features = features,
                                        // KML 属性值都是文本，类型位统一给 'C'（与 DBF 文本同码）
                                        fields = fields.map { it to 'C' },
                                        recordCount = features.size,
                                        isImport = true,
                                    )
                            }
                        }
                    } else {
                        buildKmlLayer(layerName, parsed.type, parsed.features, null)
                    }
                }
            }
        }
    }

    // ---- v0.2 R3 字段选择对话框（图层管理「字段」入口）----
    // v0.2.2 追加批次第 2 件：字段按原始顺序、无星标；「确定」先做唯一值硬校验
    fun dbfOf(layer: VectorSpotLayer): java.io.File? = layer.store.shpPath?.let { p ->
        java.io.File(p).parentFile?.let { parent ->
            java.io.File(parent, java.io.File(p).nameWithoutExtension + ".dbf")
        }
    }?.takeIf { it.exists() }

    fun cpgTextOf(layer: VectorSpotLayer): String? = layer.store.shpPath?.let { p ->
        java.io.File(p).parentFile?.let { parent ->
            java.io.File(parent, java.io.File(p).nameWithoutExtension + ".cpg")
        }
    }?.takeIf { it.exists() }?.let { runCatching { it.readText().trim() }.getOrNull() }
        ?.takeIf { it.isNotBlank() }

    fun applyIdField(layer: VectorSpotLayer, field: String) {
        context.getSharedPreferences(
            SPOT_ID_FIELD_PREFS, android.content.Context.MODE_PRIVATE
        ).edit().putString(layer.layerName, field).apply()
        fieldDialogData = null
        // 几何复用重建（只重扫 dbf）；进度框持续到 vectorWorkBusy 落下
        fieldSwitching = true
        shpBuilding = layer.layerName to 0f
        onVectorLayerIdFieldChange(layer, field)
    }

    fieldDialogData?.let { data ->
        FieldSelectorDialog(
            layerName = data.layer.layerName,
            fields = data.fields,
            uniqueCounts = fieldUniquePreview,
            recordCount = data.recordCount,
            rememberedField = context.getSharedPreferences(
                SPOT_ID_FIELD_PREFS, android.content.Context.MODE_PRIVATE
            ).getString(data.layer.layerName, null),
            onDismiss = { fieldDialogData = null },
            onConfirm = { field ->
                val layer = data.layer
                val dbf = dbfOf(layer)
                val cacheKey = "${layer.layerName}|$field"
                val cached = fieldUniqueCache[cacheKey]
                if (dbf == null) {
                    Toast.makeText(context, "找不到 .dbf，无法校验字段唯一性", Toast.LENGTH_LONG).show()
                } else if (cached != null) {
                    // 已校验过：直接按缓存决策（避免重复流扫 1GB）
                    if (!cached.isUnique) {
                        fieldReject = FieldReject(
                            field, cached.duplicateCount, cached.nonBlankCount == 0
                        )
                    } else {
                        val photos = photoMarkGroups.firstOrNull { it.name == layer.layerName }
                            ?.totalCount ?: 0
                        if (layer.idField.isNotBlank() && layer.idField != field && photos > 0) {
                            fieldReplaceConfirm = field to photos
                        } else {
                            applyIdField(layer, field)
                        }
                    }
                } else {
                    fieldCheckBusy = true
                    importScope.launch {
                        val exact = withContext(Dispatchers.IO) {
                            runCatching {
                                com.example.xiaofucamera.data.parser.dbf.DbfUniqueStats
                                    .exact(dbf, field, cpgTextOf(layer))
                            }
                        }
                        fieldCheckBusy = false
                        exact.onSuccess { r ->
                            fieldUniqueCache[cacheKey] = r
                            when {
                                r.nonBlankCount == 0 ->
                                    fieldReject = FieldReject(field, 0, allBlank = true)
                                !r.isUnique ->
                                    fieldReject = FieldReject(field, r.duplicateCount, allBlank = false)
                                layer.idField.isNotBlank() && layer.idField != field -> {
                                    val photos = photoMarkGroups
                                        .firstOrNull { it.name == layer.layerName }?.totalCount ?: 0
                                    if (photos > 0) {
                                        fieldReplaceConfirm = field to photos
                                    } else {
                                        applyIdField(layer, field)
                                    }
                                }
                                else -> applyIdField(layer, field)
                            }
                        }.onFailure {
                            Toast.makeText(
                                context, "字段唯一性校验失败：${it.message}", Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }
        )
    }

    // r54：标注设置弹层。取内存里的最新图层（弹层打开期间图层可能被重建）。
    // 弹层内自带「显示图层标注」开关，这里不再擅自把 enabled 改成 true。
    labelEditLayer?.let { editing ->
        val current = layers.firstOrNull { it.id == editing.id } ?: editing
        LabelSettingsSheet(
            layerName = current.name,
            fields = com.example.xiaofucamera.core.label.LabelSpecEditor
                .fieldsOf(current.features),
            initial = current.label
                ?: com.example.xiaofucamera.domain.model.LabelSpec.defaultFor(current.idField),
            // 比例尺换算用当前视口纬度；取不到就按 0（只影响显示的数字，不影响渲染）
            latitude = mapView.mapCenter.latitude,
            onDismiss = { labelEditLayer = null },
            onConfirm = { spec ->
                onLayersChanged(
                    layers.map { if (it.id == current.id) it.copy(label = spec) else it }
                )
                labelEditLayer = null
            },
        )
    }

    // KML/KMZ 图斑 ID 字段（v0.2.4 批复二）——与 SHP 同一个对话框组件、同一套拒绝文案，
    // 差别只在唯一性统计在内存里做（字段值已在 features.extendedData 中）。
    mapFieldDialog?.let { data ->
        FieldSelectorDialog(
            layerName = data.layerName,
            fields = data.fields,
            uniqueCounts = remember(data) {
                com.example.xiaofucamera.core.KmlSpotIdResolver
                    .previewCounts(data.features, data.fields.map { it.first })
            },
            recordCount = data.recordCount,
            rememberedField = context.getSharedPreferences(
                SPOT_ID_FIELD_PREFS, android.content.Context.MODE_PRIVATE
            ).getString(data.layerName, null),
            onDismiss = {
                val pending = data
                mapFieldDialog = null
                // 取消 = 不设字段：导入场景仍要建层（退回要素名归档，行为同升级前），
                // 已有图层换字段场景则什么都不改。
                if (pending.isImport) {
                    buildKmlLayer(pending.layerName, pending.type, pending.features, null)
                }
            },
            onConfirm = { field ->
                // 与 SHP 完全相同的硬校验：全空 / 有重复一律拒绝，不可绕过
                val problem = com.example.xiaofucamera.core.KmlIdFieldRules
                    .validate(data.features, field)
                when {
                    problem != null ->
                        fieldReject = FieldReject(field, problem.duplicates, problem.allBlank)

                    data.isImport -> {
                        mapFieldDialog = null
                        rememberMapIdField(data.layerName, field)
                        buildKmlLayer(data.layerName, data.type, data.features, field)
                    }

                    else -> {
                        val layer = layers.firstOrNull { it.name == data.layerName }
                        if (layer == null) {
                            mapFieldDialog = null
                        } else {
                            applyMapLayerIdField(layer, field)
                        }
                    }
                }
            }
        )
    }

    // 12-22 拍板修订：采集态换层且草稿非空 → 先确认放弃（MapZone CreateToolFragment.k0 原文案）
    pendingCollectSwitchId?.let { targetId ->
        AlertDialog(
            onDismissRequest = { pendingCollectSwitchId = null },
            title = { Text("切换编辑图层") },
            text = { Text("图形采编中，是否放弃本次正在编辑的图形？") },
            confirmButton = {
                TextButton(onClick = {
                    pendingCollectSwitchId = null
                    collectTargetId = targetId
                }) { Text("放弃并切换") }
            },
            dismissButton = {
                TextButton(onClick = { pendingCollectSwitchId = null }) { Text("继续编辑") }
            }
        )
    }

    // 12-22 晚拍板：底栏「删除」钮 → 先确认再删（删除不可恢复，误触保护）。
    // Triple = (目标层 MapLayer, 要素下标, 要素名)
    var pendingDelete by remember {
        mutableStateOf<PendingDelete?>(null)
    }
    pendingDelete?.let { pending ->
        val delLayer = pending.layer
        val delIndex = pending.index
        val delName = com.example.xiaofucamera.core.MapSpotKey.displaySpotId(layers, pending.selection)
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除要素") },
            text = { Text("删除「$delName」？删除后不可恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    if (!vectorLayerBusy) {
                        android.util.Log.i(
                            "XC_Append", "ui_delete layer=${delLayer.name} index=$delIndex"
                        )
                        onDeleteFeature(delLayer, delIndex, pending.selection) { result ->
                            when (result) {
                                is DeleteFeatureResult.Deleted -> {
                                    // 要素已从磁盘删除：清选中（底栏收起），地图随内存层重建消失
                                    onClearSelectedSpot()
                                    android.util.Log.i(
                                        "XC_Append",
                                        "ui_delete_ok layer=${delLayer.name} remaining=${result.featureCount}"
                                    )
                                }
                                is DeleteFeatureResult.Rejected -> {
                                    android.util.Log.w(
                                        "XC_Append",
                                        "ui_delete_rejected layer=${delLayer.name} code=${result.code} reason=${result.message}"
                                    )
                                    Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }

    // 唯一值预检：重复值拒绝（不可绕过——ID 重复会让归档/高亮/属性全部错位）
    fieldReject?.let { reject ->
        AlertDialog(
            onDismissRequest = { fieldReject = null },
            title = { Text("无法设置为 ID 字段") },
            text = {
                Text(
                    if (reject.allBlank) {
                        "「${reject.field}」全部为空值，无法作为唯一值字段。"
                    } else {
                        "该字段有 ${reject.duplicates} 个重复值，无法作为唯一值字段。"
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = { fieldReject = null }) { Text("知道了") }
            }
        )
    }

    // 替换旧字段确认（已有归档照片：归档目录将按新字段重新对账）
    fieldReplaceConfirm?.let { (field, photos) ->
        AlertDialog(
            onDismissRequest = { fieldReplaceConfirm = null },
            title = { Text("更换 ID 字段") },
            text = {
                Text(
                    "该图层已有 $photos 张归档照片。更换为「$field」后，归档将按新字段" +
                        "重新对账；旧目录里的照片不会自动迁移。确定更换？"
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    fieldReplaceConfirm = null
                    fieldDialogData?.let { applyIdField(it.layer, field) }
                }) { Text("确定更换") }
            },
            dismissButton = {
                TextButton(onClick = { fieldReplaceConfirm = null }) { Text("取消") }
            }
        )
    }

    // 唯一值精确校验中
    if (fieldCheckBusy) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("校验字段唯一性") },
            text = { Text("正在统计该字段的唯一值数（大文件约需数秒）…") },
            confirmButton = { }
        )
    }
    // 修 R17-1：busy 兜底。`_vectorWorkBusy` 在小图层上是 true→false 瞬时翻转，
    // Compose 同帧合并后 key 从 false 到 false 不会重启本 effect，**不能作为唯一收尾**；
    // 真正的收尾由下面的 done / error 信号负责，这里只兜住「busy 确实走过一轮」的大图层场景。
    LaunchedEffect(vectorLayerBusy) {
        if (!vectorLayerBusy && fieldSwitching) {
            fieldSwitching = false
            shpBuilding = null
            // Toast 由 idFieldRebuildDone 信号驱动（修 3：带可选图斑数，此处不再重复报）
        }
    }
    // 修 3：字段重建完成反馈——N 个可选图斑；N=0 明示字段全空值防误选
    LaunchedEffect(idFieldRebuildDone) {
        val done = idFieldRebuildDone ?: return@LaunchedEffect
        val (name, selectable) = done
        // 修 R17-1：以完成信号收尾（不再依赖 busy 翻转）
        fieldSwitching = false
        shpBuilding = null
        Toast.makeText(
            context,
            if (selectable > 0) {
                "ID 字段已切换：「$name」共 $selectable 个可选图斑"
            } else {
                "ID 字段已切换，但「$name」所选字段全为空值，点选拍摄不可用，请更换 ID 字段"
            },
            if (selectable > 0) Toast.LENGTH_SHORT else Toast.LENGTH_LONG
        ).show()
        onIdFieldRebuildConsumed()
    }
    // 修 R17-1：字段重建失败也要收尾，否则进度框永久停留（失败路径原先没有任何信号）
    LaunchedEffect(idFieldRebuildError) {
        val err = idFieldRebuildError ?: return@LaunchedEffect
        val (name, reason) = err
        fieldSwitching = false
        shpBuilding = null
        Toast.makeText(
            context,
            "ID 字段切换失败（$name）：$reason",
            Toast.LENGTH_LONG
        ).show()
        onIdFieldRebuildErrorConsumed()
    }
    if (shpScanning != null || shpBuilding != null || shpCopying != null) {
        AlertDialog(
            onDismissRequest = {},
            title = {
                Text(
                    when {
                        shpScanning != null -> "正在读取 SHP"
                        shpCopying != null -> "正在拷贝 SHP"
                        else -> "正在解析图层"
                    }
                )
            },
            text = {
                Column {
                    Text(shpScanning ?: shpCopying?.first ?: shpBuilding?.first.orEmpty())
                    if (shpBuilding != null || shpCopying != null) {
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(
                            progress = { shpBuilding?.second ?: shpCopying?.second ?: 0f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Spacer(Modifier.height(10.dp))
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {}
        )
    }

    // 定位权限（我的位置蓝点 / 定位按钮 / 地面视野视锥需要）
    // 判定用 **any**（FINE 或 COARSE 任一）：只给「大致位置」的用户也该看到蓝点。
    // 地图页会主动申请——定位就是这一页的主功能，与相机页「定位可选、不主动弹」不同。
    var locationGranted by remember {
        mutableStateOf(permissionManager.isLocationAvailable())
    }
    val permissionRequester = rememberPermissionRequester {
        // 重新问系统而不是读 result map：只授 COARSE 时 values.any 虽然是 true，
        // 但用 PermissionManager 统一判定能保证「同一问题只有一份答案」。
        locationGranted = permissionManager.isLocationAvailable()
    }
    LaunchedEffect(Unit) {
        if (!locationGranted) {
            permissionRequester.launch(permissionManager.locationPermissions())
        }
    }

    // 定位点 + 地面视野虚线多边形（替代 osmdroid 小人图标）
    val orientation = rememberDeviceOrientation()
    val dotDrawable = remember {
        LocationConeDrawable(context.resources.displayMetrics.density, drawCone = false)
    }
    val locationMarker = remember {
        Marker(mapView).apply {
            icon = dotDrawable
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            setInfoWindow(null)
            setOnMarkerClickListener { _, _ -> true }
        }
    }
    val frustumOverlay = remember {
        FrustumOverlay(context)
    }
    DisposableEffect(locationGranted) {
        if (locationGranted) {
            if (locationMarker !in mapView.overlays) mapView.overlays.add(locationMarker)
            if (frustumOverlay !in mapView.overlays) mapView.overlays.add(frustumOverlay)
        } else {
            mapView.overlays.remove(locationMarker)
            mapView.overlays.remove(frustumOverlay)
        }
        onDispose { }
    }

    // MapView 回收：osmdroid 要求离开页面 detach，否则 tile provider 与其缓存跟着实例悬着等 GC
    DisposableEffect(mapView) {
        onDispose { MapViewFactory.release(mapView) }
    }

    // 实时位置（底部坐标面板）：唯一来源是 LocationRepository——
    // 相机页订阅的是同一个单例，两页同时活着也只向系统注册一份监听。
    // key 用 locationGranted：权限「拒绝 → 授予」后要重新 acquire，
    // 否则仓储会停在「无权限时干脆没注册」的状态。
    val currentLocation by locationRepository.location.collectAsStateWithLifecycle()
    DisposableEffect(locationGranted) {
        if (locationGranted) locationRepository.acquire()
        onDispose { if (locationGranted) locationRepository.release() }
    }

    LaunchedEffect(currentLocation, orientation, locationGranted) {
        val location = currentLocation ?: return@LaunchedEffect
        frustumOverlay.update(
            GeoPoint(location.latitude, location.longitude),
            // 地图朝向是真北，视锥也必须真北（磁北会让锥体整体偏一个磁偏角）
            orientation.trueAzimuth,
            orientation.pitchFromVertical
        )
        mapView.invalidate()
    }

    // 首次拿到定位时：以当前位置居中、17 级缩放（与相机页缩略图相同比例尺）。
    // 不能用 zoomToBoundingBox 做首次自动框选——MapView 尚未 layout（宽高为 0）时
    // 会被压到最小缩放级，表现为"打开地图是全世界全览"
    // 例外：从照片详情返回（pendingFocus 非空）时让位——Composable 重建后这个 effect
    // 必然重跑，若不跳过会把视图从箭头拽回定位点；恢复由下面的 focus effect 负责。
    var hasCenteredOnLocation by remember { mutableStateOf(false) }
    LaunchedEffect(currentLocation) {
        val location = currentLocation ?: return@LaunchedEffect
        locationMarker.position = GeoPoint(location.latitude, location.longitude)
        if (!hasCenteredOnLocation) {
            if (pendingFocus == null) {
                mapView.controller.setZoom(17.0)
                mapView.controller.animateTo(GeoPoint(location.latitude, location.longitude))
            }
            // 即使让位也算「已做过首次居中」：pendingFocus 消费完后不能再补一次定位居中
            hasCenteredOnLocation = true
        }
        mapView.invalidate()
    }

    // 从照片详情返回：把视角恢复到点开的那个箭头（含缩放级）。
    // setZoom/setCenter 立即生效、不依赖 layout，避免 animateTo 在首帧尺寸为 0 时的怪异动画；
    // 恢复完立刻消费，保证下次正常进地图页不受影响。
    LaunchedEffect(pendingFocus) {
        val focus = pendingFocus ?: return@LaunchedEffect
        mapView.controller.setZoom(focus.zoomLevel)
        mapView.controller.setCenter(GeoPoint(focus.latitude, focus.longitude))
        mapView.invalidate()
        onFocusConsumed()
    }

    DisposableEffect(mapView) {
        mapView.onResume()
        onDispose { mapView.onPause() }
    }

    // ---- v0.2.1 第 11+12 件：照片标记箭头层（磁盘扫描索引驱动） ----
    // 数据源从「MediaStore photos + 每次全量读 EXIF」改为 photoMarkGroups
    // （DataStore 索引缓存 + 增量失效，批复 12-2）；渲染从逐张 osmdroid Marker
    // 改为单一 PhotoMarkArrowOverlay（品红边框/缩略图填充双态，批复 11-1）。
    // 「当前查看照片」填充态：rememberSaveable 跨 PhotoViewer 导航存活，
    // 从照片详情返回后该箭头保持缩略图填充（批复 11-3）
    var viewingPhotoPath by rememberSaveable { mutableStateOf<String?>(null) }
    var photoMarkDetail by remember { mutableStateOf<com.example.xiaofucamera.domain.model.PhotoMarkItem?>(null) }
    val arrowScope = rememberCoroutineScope()
    val photoMarkOverlay = remember(mapView) {
        PhotoMarkArrowOverlay(
            context, arrowScope,
            onArrowClick = { item ->
                // 点箭头 = 查看照片：记视角（返回地图恢复）+ 标记填充态 +
                // 走既有 PhotoViewer 链路（onPhotoClick 内部处理未索引刷新）
                viewingPhotoPath = item.path
                onRecordFocus(item.latitude!!, item.longitude!!, mapView.zoomLevelDouble)
                onPhotoClick(item.path)
            }
        )
    }

    // 照片标记层显示（v0.2.2 子项②）：逐组按「加载照片 + 地图显示」两开关过滤，
    // 全局「相片标记」开关退役（直接拍照组常驻，无开关）。
    val displayMarkItems = com.example.xiaofucamera.data.photomark.PhotoMarkLayerRules.mapItems(
        photoMarkGroups, photoMarkLayerFlags
    )

    LaunchedEffect(displayMarkItems, viewingPhotoPath) {
        if (displayMarkItems.isEmpty()) {
            mapView.overlays.remove(photoMarkOverlay)
            mapView.invalidate()
            return@LaunchedEffect
        }
        photoMarkOverlay.submit(displayMarkItems, viewingPhotoPath)
        if (photoMarkOverlay !in mapView.overlays) mapView.overlays.add(photoMarkOverlay)
        mapView.invalidate()
    }

    // v0.2.3 第 2 件：天地图注记叠加开关（影像「+」弹窗已按三轮批复删除）
    var annotationOverlayEnabled by rememberSaveable { mutableStateOf(false) }

    // 底图或天地图 key 变化时切换瓦片源
    DisposableEffect(baseLayer, tiandituApiKey) {
        MapViewFactory.applyTileSource(mapView, baseLayer, tiandituApiKey)
        onDispose { }
    }

    // v0.2.3 第 2 件：天地图影像注记叠加层（「天地图影像标注」条目）。
    // 只在天地图底图 + 开关打开 + tk 可用时创建；透明 PNG 叠在影像之上，
    // 不替换底图源。与底图瓦片共用同一 tk 与瓦片矩阵。
    val annotationTilesOverlay: org.osmdroid.views.overlay.TilesOverlay? = remember(
        baseLayer, annotationOverlayEnabled, tiandituApiKey
    ) {
        if (annotationOverlayEnabled &&
            baseLayer == MapBaseLayer.TIANDITU_IMAGERY &&
            tiandituApiKey.isNotBlank()
        ) {
            org.osmdroid.views.overlay.TilesOverlay(
                org.osmdroid.tileprovider.MapTileProviderBasic(
                    context,
                    com.example.xiaofucamera.data.map.MapTileSources
                        .tiandituAnnotation(tiandituApiKey)
                ),
                context
            ).apply {
                loadingBackgroundColor = android.graphics.Color.TRANSPARENT
                loadingLineColor = android.graphics.Color.TRANSPARENT
            }
        } else {
            null
        }
    }
    DisposableEffect(annotationTilesOverlay) {
        onDispose {
            // osmdroid Overlay.onDetach 需要 MapView 参数（6.1.x 签名）
            runCatching { annotationTilesOverlay?.onDetach(mapView) }
        }
    }

    // ---- r56c 三级渲染管线：分桶 + 视口裁剪 + 后台构建 ----
    // 为什么放在 Composable 层而不是 FeatureOverlay 内部：构建要读 mapView 视口、
    // 要跨图层共享一个后台线程与一个请求号（否则 5 个图层各自排队，互相踩视口）。
    val renderPipeline = remember(mapView) {
        com.example.xiaofucamera.presentation.screen.render.LayerRenderPipeline(
            mapView = mapView,
            density = context.resources.displayMetrics.density,
            onInvalidate = { mapView.invalidate() },
        )
    }
    // 离开页面必须停掉后台线程与待执行任务：它持有 mapView，不停就是稳定泄漏。
    DisposableEffect(renderPipeline) {
        onDispose { renderPipeline.shutdown() }
    }
    // 视口变化（拖动/缩放）只重置 250ms 防抖窗口，不立即重建。
    DisposableEffect(mapView) {
        val listener = object : org.osmdroid.events.MapListener {
            override fun onScroll(event: org.osmdroid.events.ScrollEvent?): Boolean {
                renderPipeline.onViewportChanged()
                return false
            }

            override fun onZoom(event: org.osmdroid.events.ZoomEvent?): Boolean {
                renderPipeline.onViewportChanged()
                return false
            }
        }
        mapView.addMapListener(listener)
        onDispose { mapView.removeMapListener(listener) }
    }

    // 导入矢量图层渲染（KML/KMZ/SHP）：每个可见图层一个 FeatureOverlay
    // v0.2.4：可见性判定统一走 MapLayerDisplayRules（相机页小地图用同一份，
    // 两处各写一套 filter 就是"地图有、相机页没有"的根源）
    // v0.2.4 现场阻塞修复：key 补 `selectedSpot` —— 原先只在导入时建一次 overlay，
    // 选中 KML 图斑后 highlightIndex 永远不会更新，"选中了却看不见高亮"。
    // r56b 夜 §6.7：**选中变化不再重建 overlay**。
    //
    // 原来 key 是 `(layers, selectedSpot)`，每次点选都 removeAll + 全量重建：
    // 现在只是几十个对象，代价还不显眼；但 r56c 要把要素批处理进快照缓存后，
    // 每次点选都会清空缓存并重建整层（1 万要素）—— 帧率会当场崩。
    // 拆成两个：结构变化（layers）才重建，选中变化只改 highlightIndex。
    // 判据：连续点选 20 次，XC_Bench `snapshot_build` 计数不变。
    DisposableEffect(layers, mapRenderBuckets) {
        mapView.overlays.removeAll { it is FeatureOverlay }
        val visible = com.example.xiaofucamera.data.spot.MapLayerDisplayRules.visibleMapLayers(layers)
        val targets = ArrayList<com.example.xiaofucamera.presentation.screen.render.RenderTarget>(visible.size)
        visible.forEach { layer ->
            val overlay = FeatureOverlay(context, layer.color).apply {
                layerName = layer.name
                features = layer.features
                label = layer.label
                symbol = layer.symbol
                // r56c：由管线接管绘制；快照没建好时大图层先空着（见 awaitsSnapshot）。
                // 开关关掉时不接管 —— 直接走 r55 逐要素路径（回退与保真对比）。
                awaitsSnapshot = mapRenderBuckets
                highlightIndex =
                    com.example.xiaofucamera.core.MapLayerHighlightIndex.indexOf(
                        layer, selectedSpot
                    )
            }
            mapView.overlays.add(overlay)
            if (mapRenderBuckets) {
                targets.add(
                    com.example.xiaofucamera.presentation.screen.render.RenderTarget(
                        layerName = layer.name,
                        features = layer.features,
                        symbol = layer.symbol,
                        label = layer.label,
                        defaultColor = layer.color,
                        symbolHash = (layer.symbol?.hashCode() ?: 0) * 31 + (layer.label?.hashCode() ?: 0),
                        apply = { snapshot -> overlay.snapshot = snapshot },
                    )
                )
            }
        }
        // 交给管线：后台建快照 → 逐块回主线程塞进 overlay（关掉分桶时清空目标，不再构建）
        renderPipeline.setTargets(targets)
        // 首次建（或图层增删/样式变化）才 +1；选中变化走下面的 LaunchedEffect
        OverlaySnapshotCounter.onBuilt(visible.size)
        mapView.invalidate()
        onDispose { }
    }

    // 布局完成前 mapView 宽高可能还是 0（此时管线拍不出视口，会静默跳过）。
    // 补一次延迟重试，保证"进页面就有快照"这条路径不依赖时序巧合。
    LaunchedEffect(layers, mapRenderBuckets) {
        if (!mapRenderBuckets) return@LaunchedEffect
        kotlinx.coroutines.delay(600)
        renderPipeline.requestNow()
    }

    // 选中高亮：只改字段 + 重绘，不重建实例、不碰快照
    LaunchedEffect(layers, selectedSpot) {
        mapView.overlays.filterIsInstance<FeatureOverlay>().forEach { overlay ->
            val name = overlay.layerName ?: return@forEach
            val layer = layers.firstOrNull { it.name == name } ?: return@forEach
            overlay.highlightIndex =
                com.example.xiaofucamera.core.MapLayerHighlightIndex.indexOf(layer, selectedSpot)
        }
        mapView.invalidate()
    }

    // ---- v0.2 R1 地图点选图斑：命中判定 + 选中量测 ----
    val tapScope = rememberCoroutineScope()
    val tapDensity = LocalDensity.current.density
    var tapBusy by remember { mutableStateOf(false) }
    // r56a：点选计时起点。onMapTap 里记，LaunchedEffect（选中态生效）里收尾打点。
    // 用 remember 而不是局部变量：命中判定与"卡片可见"发生在两个作用域。
    var tapStartMs by remember { mutableLongStateOf(0L) }
    // v0.2.4：KML/KMZ 多命中候选列表（null = 不显示；与相机页共用 SpotCandidateDialog）
    var pendingKmlCandidates by remember {
        mutableStateOf<List<com.example.xiaofucamera.domain.model.SpotHitCandidate>?>(null)
    }
    // 选中图斑量测（面积亩 / 长度米）：原始环现读（IO），选中变化即重算
    var spotMetrics by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    // r29：选中要素的几何类型（点/线/面决定状态栏口径与「更多」有无）
    var spotKind by remember {
        mutableStateOf(com.example.xiaofucamera.core.LayerPanelRules.ShapeKind.UNKNOWN)
    }
    // v0.2.3 第 1 件：「更多」弹窗的坐标来源——点要素取该点，面要素取环首顶点（锚点）
    var spotAnchor by remember { mutableStateOf<Pair<Double, Double>?>(null) }
    // v0.2.3 第 1 件：「更多」弹窗开关（替代原「属性」跳页）
    var showMoreInfo by remember { mutableStateOf(false) }
    // 修 1/修 2：静默场景 Toast 节流（3s 内同一提示只报一次）
    var lastSilentTapToastAt by remember { mutableLongStateOf(0L) }

    fun onMapTap(latitude: Double, longitude: Double) {
        // 块3：手绘落点优先消费点击（不触发点选/清选）；点/线/面规则见 CollectAppendFlowRules
        if (collecting && drawMode) {
            val target = collectTargetLayer
            if (target != null && com.example.xiaofucamera.core.MapCollectRules.isDrawableTarget(target)) {
                if (appendBusy) {
                    Toast.makeText(context, CollectAppendFlowRules.HINT_WRITING, Toast.LENGTH_SHORT).show()
                    return
                }
                val type = com.example.xiaofucamera.core.MapCollectRules.geometryTypeOf(target) ?: FeatureType.POINT
                // 12-22 晚拍板：点层**落点即写回**——不进草稿、不等「完成」，无成功提示
                //（地图上已经有点了）；写入成功退出采集态并选中新点（底栏出「属性/删除」）；
                // 线/面仍走草稿（>1 个点需要「完成」收尾）。
                if (CollectAppendFlowRules.autoSubmitOnTap(true, type)) {
                    appendBusy = true
                    android.util.Log.i(
                        "XC_Append",
                        "ui_point_tap_submit layer=${target.name} lon=$longitude lat=$latitude"
                    )
                    onAppendFeature(target, FeatureType.POINT, listOf(GeoCoordinate(latitude, longitude))) { result ->
                        appendBusy = false
                        when (result) {
                            is AppendFeatureResult.Appended -> {
                                drawMode = false
                                draftPoints = emptyList()
                                collectTargetId = null
                                collectUiOpen = false
                                // 主库层由 ViewModel 写后自动选中（JONY<n>）；SHP 仍走原待选中流程
                                if (target.type == LayerType.SHP) {
                                    pendingAutoSelect = target.name to (result.featureCount - 1)
                                }
                                android.util.Log.i(
                                    "XC_Append",
                                    "ui_point_append_ok layer=${target.name} feature=${result.featureCount} name=${result.nameValue}"
                                )
                            }
                            is AppendFeatureResult.Rejected -> {
                                android.util.Log.w(
                                    "XC_Append",
                                    "ui_point_append_rejected layer=${target.name} code=${result.code} reason=${result.message}"
                                )
                                Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                    return
                }
                draftPoints = CollectAppendFlowRules.onTap(
                    true, draftPoints, type, GeoCoordinate(latitude, longitude)
                )
                mapView.invalidate()
                return
            }
        }
        if (tapBusy) return
        if (vectorLayerBusy) {
            // 修 2：恢复/重建窗口点选不再静默丢弃，节流提示
            val now = android.os.SystemClock.elapsedRealtime()
            if (now - lastSilentTapToastAt > 3000) {
                lastSilentTapToastAt = now
                Toast.makeText(
                    context, "图层恢复/重建进行中，点选暂不可用", Toast.LENGTH_SHORT
                ).show()
            }
            return
        }
        tapBusy = true
        val t0 = android.os.SystemClock.elapsedRealtime()
        tapStartMs = t0
        tapScope.launch {
            try {
                // v0.2.1 第 4 件 + 面容差批复：点 24dp / 面 12dp 屏幕容差，zoom<10 守卫
                // （低 zoom 换算失真禁用容差拾取，只留精确 PIP——修 zoom3 误命中隐患）
                val zoomNow = mapView.zoomLevelDouble
                val pointToleranceMeters = com.example.xiaofucamera.data.spot.TapTolerance
                    .pointToleranceMeters(latitude, zoomNow, tapDensity)
                val polygonToleranceMeters = com.example.xiaofucamera.data.spot.TapTolerance
                    .polygonToleranceMeters(latitude, zoomNow, tapDensity)
                val hit = hitTestSpot(
                    vectorLayers, vectorLayerPrefs, latitude, longitude,
                    pointToleranceMeters, polygonToleranceMeters
                )
                // v0.2.4 现场阻塞修复：SHP 未命中时**必须**补查 KML/KMZ 渲染层。
                // 现场用的是 ArcGIS 贴面导出的 KMZ（clampToGround、无海拔），
                // 它只存在于 map_layers.json → `layers`，从来不在 `vectorLayers` 里；
                // 修复前这里直接落到 ClearSelection，表现就是"点图斑没反应"，
                // 且快路径一条日志都不打，现场无从归因。
                val kmlCandidates = if (hit.selected == null) {
                    withContext(Dispatchers.Default) {
                        com.example.xiaofucamera.data.spot.SpotHitTester.hit(
                            // 不重复查 SHP：上面已经查过且未命中
                            vectorLayers = emptyList(),
                            isLayerActive = { true },
                            // 批复三：勾选关闭的 KML 图层不参与点选（眼睛由 isVisible 拦），
                            // 判据唯一来源 MapLayerDisplayRules，不在这里再写一份 filter。
                            mapLayers = com.example.xiaofucamera.data.spot.MapLayerDisplayRules
                                .selectableMapLayers(layers, vectorLayerPrefs),
                            latitude = latitude,
                            longitude = longitude,
                            // r51：点/线要素靠屏幕容差命中（24dp），与 SHP 点要素同一口径。
                            // 复用上面按 zoom 换算好的值，不在命中器里再算一遍 metersPerPixel。
                            snapToleranceMeters = pointToleranceMeters,
                        )
                    }
                } else {
                    emptyList()
                }
                val t2 = android.os.SystemClock.elapsedRealtime()
                // 每次点选都留一条可追踪日志（现场判据：有输出=手势已接、命中层已查；
                // 无输出=手势被拦。此前只有 >100ms 才打，快路径完全静默）
                android.util.Log.i(
                    "XC_SpotTap",
                    "地图页点选 lat=%.6f lon=%.6f SHP=%s KML命中=%d 耗时=%dms".format(
                        latitude, longitude,
                        hit.selected?.let { "${it.first.layerName}#${it.second}" }
                            ?: (hit.geoHitNoId?.let { "${it.first.layerName}#${it.second}(无ID)" } ?: "无"),
                        kmlCandidates.size, t2 - t0,
                    )
                )
                if (t2 - t0 > 100) {
                    val hitDesc = when {
                        hit.selected != null ->
                            "${hit.selected.first.layerName}#${hit.selected.second}"
                        hit.geoHitNoId != null -> {
                            val (gl, gi) = hit.geoHitNoId
                            "${gl.layerName}#$gi 几何命中但 spotId 空" +
                                if (gl.idField.isEmpty()) "（未设 ID 字段）" else "（字段=${gl.idField}）"
                        }
                        else -> "无"
                    }
                    android.util.Log.w(
                        "XC_SpotTap", "点选耗时 ${t2 - t0}ms 超 100ms 阈值（$hitDesc）"
                    )
                }
                when (val decision = decideMapTap(hit, kmlCandidates, selectedSpot)) {
                    is MapTapDecision.SelectVector -> {
                        onSelectVectorSpot(decision.layer, decision.index)
                    }
                    is MapTapDecision.SelectKml -> {
                        onSelectMapSpot(decision.candidate)
                    }
                    is MapTapDecision.AskKml -> {
                        pendingKmlCandidates = decision.candidates
                    }
                    is MapTapDecision.Deselect -> {
                        // 12-05 批复：再次点中已选要素 = 取消。与 ClearSelection 动作相同，
                        // 但日志分开打——现场"点空了"和"主动取消"是两种意图，不能混。
                        android.util.Log.i(
                            "XC_SpotTap",
                            "再次点击已选图斑 → 取消选择 layer=${decision.layerName} " +
                                "spot=${decision.spotId}"
                        )
                        onClearSelectedSpot()
                    }
                    MapTapDecision.KeepSelection -> {
                        // 修 1：几何命中但不可选 → 保持原选中（不清除）+ 节流 Toast（按是否已设字段分两支）
                        hit.geoHitNoId?.let { (gl, _) ->
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (now - lastSilentTapToastAt > 3000) {
                                lastSilentTapToastAt = now
                                val msg = if (gl.idField.isEmpty()) {
                                    "图层「${gl.layerName}」未设 ID 字段，点选拍摄不可用（图层管理 → 字段）"
                                } else {
                                    "该要素 ID 字段值为空，点选拍摄不可用（图层管理可更换字段）"
                                }
                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    MapTapDecision.ClearSelection -> {
                        // 第 6 件：空白处点选 = 取消选择（卡片/属性拍照/状态栏三方一致，高亮同步清空）
                        onClearSelectedSpot()
                    }
                }
            } finally {
                tapBusy = false
                // r56a：命中判定耗时（含 SHP + KML 双路查询与容差换算）。
                com.example.xiaofucamera.core.bench.BenchProbe.markSince("tap_hit", t0)
            }
        }
    }

    LaunchedEffect(selectedSpot, vectorLayers, layers) {
        // r56a：手指抬起 → 选中态生效（进入重组）的端到端耗时。
        // 注意这里不含量测结果（面积/周长要读 IO），所以它比用户最终看到数字的时间短——
        // 基线就按这个口径记，量测单独由 spotMetrics 的日志体现。
        tapStartMs.let { start ->
            if (start > 0L) {
                com.example.xiaofucamera.core.bench.BenchProbe.markSince("tap_full", start)
                tapStartMs = 0L
            }
        }
        spotMetrics = null
        spotAnchor = null
        // r30：几何类型必须**先定**。原来 kind 在「原始环读到」之后才赋值，读不到就
        // 停在初值 UNKNOWN → 点图层被套上面模板（面积/周长/更多）+ 永远「量测中…」。
        val sel = selectedSpot
        if (sel == null) {
            spotKind = com.example.xiaofucamera.core.LayerPanelRules.ShapeKind.UNKNOWN
            return@LaunchedEffect
        }
        val layer = vectorLayers.firstOrNull { it.layerName == sel.packName }
        if (layer == null) {
            // v0.2.4 现场阻塞修复：KML/KMZ 渲染层的选中（贴面导出 KMZ 只有渲染要素，
            // 没有 SHP 字段表）。不补这一支，选中图斑后底部状态栏恒为「未知」。
            val info = resolveMapLayerSpotInfo(layers, sel)
            spotKind = info?.kind
                ?: com.example.xiaofucamera.core.LayerPanelRules.ShapeKind.UNKNOWN
            spotAnchor = info?.anchor
            spotMetrics = info?.metrics
            return@LaunchedEffect
        }
        val idx = SelectedFeatureResolver.indexOf(sel, layer)
        val ringArray = if (idx >= 0) layer.store.ringArray(idx) else null
        // header 优先；header 未知（老数据）时按真实几何（单点环 → 点）
        val kind = com.example.xiaofucamera.core.LayerPanelRules.shapeKindOrGeometry(
            layer.store.shapeType, ringArray?.size
        )
        spotKind = kind
        if (idx < 0) return@LaunchedEffect

        // r30：点要素——坐标直接取内存单点环（同步、零 IO、不经 GPS、不进量测分支）。
        // 点几何没有面积/长度概念，「量测中…」这种中间态不该出现在点模板里。
        if (kind == com.example.xiaofucamera.core.LayerPanelRules.ShapeKind.POINT) {
            spotAnchor = com.example.xiaofucamera.core.SpotGeometryReadRules
                .pointOf(ringArray)
                ?: withContext(Dispatchers.IO) {
                    // 内存环缺失（极旧数据）才回读 .shp 原始点记录
                    layer.store.originalRing(idx)?.firstOrNull()
                        ?.let { it.latitude to it.longitude }
                }
            return@LaunchedEffect
        }

        val ring = withContext(Dispatchers.IO) {
            layer.store.originalRing(idx) ?: layer.store.simplifiedRing(idx)
        } ?: return@LaunchedEffect
        // 线/面：锚点取环首顶点（首顶点必在几何上，不取质心避免凹多边形质心落在外）
        spotAnchor = ring.firstOrNull()?.let { it.latitude to it.longitude }
        val length = if (kind == com.example.xiaofucamera.core.LayerPanelRules.ShapeKind.LINE) {
            // 线长**不能**用周长（会把首尾连起来：2 点直线长度翻倍）
            RingMetrics.lineLengthMeters(ring)
        } else {
            RingMetrics.perimeterMeters(ring)
        }
        spotMetrics = RingMetrics.areaMu(ring) to length
    }

    // r29：状态栏文案（点=经纬度 / 线=长度 / 面=亩，米；「更多」只有面/未知保留）
    val spotBarContent = com.example.xiaofucamera.core.SpotInfoBarRules.content(
        shapeKind = spotKind,
        measure = spotMetrics?.let {
            com.example.xiaofucamera.core.SpotInfoBarRules.Measure(it.first, it.second)
        },
        longitude = spotAnchor?.second,
        latitude = spotAnchor?.first
    )

    // 块3修复：SpotTapOverlay 挂在下方 DisposableEffect（key 只含图层/选中态，不含采集态），
    // 闭包捕获的是挂载那次组合的 onMapTap 实例；collecting/collectTargetLayer 是组合期 val
    // （快照值），进采集态后 effect 不重跑 → 手绘分支读到旧值恒不消费（B3-01 阻塞根因）。
    // rememberUpdatedState：每次重组刷新引用，tap 回调始终调用最新组合的 onMapTap。
    val currentOnMapTap by rememberUpdatedState { lat: Double, lon: Double -> onMapTap(lat, lon) }

    // v0.2 SHP 直读图层：视口驱动渲染（大文件不建要素级 overlay）
    // + R1 选中高亮（selectedSpot 变化即重建 overlay，选中要素青色压顶）
    // + R1 点选手势 overlay（插到列表最前 = 事件派发最后：照片标记优先消费）
    // + v0.2.3 注记叠加层：追加到列表末尾（osmdroid 末尾先绘制 = 在矢量层之下、底图之上）
    DisposableEffect(
        vectorLayers, selectedSpot, vectorLayerBusy, vectorLayerPrefs, annotationTilesOverlay
    ) {
        mapView.overlays.removeAll {
            it is com.example.xiaofucamera.data.spot.VectorLayerOverlay ||
                it is SpotTapOverlay
        }
        // R5 显示开关：关 = 不渲染。v0.2.4 起可见性统一走 MapLayerDisplayRules，
        // 与相机页小地图共用同一判定（两处各写一套 filter 就是"地图有、相机页没有"的根源）
        com.example.xiaofucamera.data.spot.MapLayerDisplayRules
            .visibleVectorLayers(vectorLayers, vectorLayerPrefs)
            .forEach { layer ->
                val selIdx = selectedSpot
                    ?.takeIf { it.packName == layer.layerName }
                    ?.let { sel -> SelectedFeatureResolver.indexOf(sel, layer) } ?: -1
                mapView.overlays.add(
                    com.example.xiaofucamera.data.spot.VectorLayerOverlay(context, layer, selIdx)
                )
            }
        // 注记层放在矢量之后 add：索引更大 → 先绘制 → 位于矢量之下
        annotationTilesOverlay?.let { ov ->
            if (ov !in mapView.overlays) mapView.overlays.add(ov)
        }
        mapView.overlays.add(0, SpotTapOverlay { lat, lon -> currentOnMapTap(lat, lon) })
        android.util.Log.i(
            "XC_SpotTap", "地图页 overlay 挂载：总数=${mapView.overlays.size}"
        )
        mapView.invalidate()
        onDispose { }
    }

    // 块3：手绘草稿预览层（只画不拦手势；绘制态才显示）
    val draftOverlay = remember { CollectDraftOverlay(context) }
    DisposableEffect(collecting, drawMode, draftPoints, collectTargetLayer) {
        draftOverlay.points = if (collecting && drawMode) draftPoints else emptyList()
        draftOverlay.geometryType = collectTargetLayer
            ?.let { com.example.xiaofucamera.core.MapCollectRules.geometryTypeOf(it) } ?: FeatureType.POINT
        if (draftOverlay !in mapView.overlays) {
            mapView.overlays.add(0, draftOverlay)
        }
        mapView.invalidate()
        onDispose { }
    }

    // 定位按钮：回到我的位置
    fun locateToMyPosition() {
        val location = currentLocation ?: return
        mapView.controller.animateTo(GeoPoint(location.latitude, location.longitude))
    }

    // ---- v0.2.3 顶栏全屏化（批复：地图延伸到状态栏下方，不是仅换背景色）----
    // 做法：去掉 TopAppBar，Scaffold 的 contentWindowInsets 置 0（默认的 systemBars inset
    // 会把地图压到状态栏下面）；返回 / 图层管理改成两个悬浮圆形按钮，
    // 各自 statusBarsPadding() + 12dp，压在地图之上。
    // 「外业地图」标题删除（批复）。
    //
    // 状态栏图标：底图恒为深色 → 地图页需要浅色（白）图标。
    // v0.2.3 r35 起本页不再自行设置（原「设值 + onDispose 还原」会与其它页竞争，
    // 旧页还原把本页设置踩回深色），统一由 AppNavHost 按路由设值且不还原。

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0)
    ) { _ ->
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            AndroidView(
                // 标准配置（底图源 / 多点触控 / 隐藏内置缩放按钮 / 初始缩放与中心）
                // 已在 MapViewFactory.create 里套好，这里只把实例挂上去
                // （打磨批次第 3 件：view.tag 快照已随旧照片标记链删除——
                //   箭头层由 displayMarkItems LaunchedEffect 直驱，tag 无读者）
                factory = { mapView },
                update = { },
                modifier = Modifier.fillMaxSize()
            )

            // 修 2：图层恢复/重建窗口的静态徽标（无进度条——恢复时长分钟级，条形易误导），
            // 配合点选节流 Toast 让「点选暂不可用」有常驻可见信号
            if (vectorLayerBusy) {
                Text(
                    "图层处理中，点选暂不可用",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 12.dp)
                        .background(
                            MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                            RoundedCornerShape(16.dp)
                        )
                        .border(
                            1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp)
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }

            // ---- 块1（R1，UQ-07/UQ-10）：常驻入口收口为 定位 / 图层管理 / 拍照 / 工具 ----
            // 返回（左上）/ 照片范围 / 刷新 / 放大 / 缩小已删；图例进工具 BottomSheet。
            // 采集态（B1-10）隐藏全部常驻按钮，只留采集工具栏（底部）+ 完成退出。
            // r55c：图例数据源不变（可见 + 分类模式 + 分类表非空），只是展示位置改到工具面板内。
            val legendGroups = remember(layers) {
                layers
                    .filter { it.isVisible }
                    .mapNotNull { l ->
                        val set = l.symbol ?: return@mapNotNull null
                        if (set.renderType != com.example.xiaofucamera.domain.model.SymbolRenderType.UNIQUE) {
                            return@mapNotNull null
                        }
                        if (set.uniqueField.isNullOrBlank() || set.valueStyles.isEmpty()) {
                            return@mapNotNull null
                        }
                        LegendGroup(
                            layerName = l.name,
                            kind = LayerPanelRules.shapeKindOfFeatures(l.features.map { it.type }),
                            items = SymbolLegend.items(set),
                        )
                    }
            }
            if (!collectUiOpen) {
                FloatingCircleButton(
                    icon = Icons.Default.Layers,
                    contentDescription = "图层管理",
                    onClick = {
                        showLayerPanel = true
                        // r28 批复②：面板打开 → 整盘重扫（全部图层目录，不做缓存），
                        // 外业新拍的照片/新加的图层打开即可见
                        onPhotoMarkRefresh()
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .statusBarsPadding()
                        .padding(end = 12.dp, top = 12.dp)
                )

                // 左上工具组：定位 / 工具（竖排紧凑、无间隔；返回已删，回到状态栏下方 12dp）
                Column(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(start = 12.dp, top = 12.dp)
                        .background(Color.White.copy(alpha = 0.92f), RoundedCornerShape(20.dp))
                        .padding(4.dp)
                ) {
                    MapToolButton(Icons.Default.MyLocation, "定位") { locateToMyPosition() }
                    MapToolButton(Icons.Default.Build, "工具") { showToolSheet = true }
                }

                // 右下工具组：普通拍照（放大 / 缩小已删；快门返回相机页拍照）
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 12.dp, bottom = 72.dp)
                        .background(Color.White.copy(alpha = 0.92f), RoundedCornerShape(20.dp))
                        .padding(4.dp)
                ) {
                    MapToolButton(
                        Icons.Default.PhotoCamera,
                        "拍照",
                        tint = Color(0xFF1E88E5)
                    ) {
                        // v0.2.1 第 10 件：跳相机页瞄准确认（原无预览盲拍废弃）。
                        // 先记视角：返回地图视野保持（r5 同机制）；spotId 经
                        // pendingSpotCapture 下传，归档目录/契约命名由选图斑接线保证
                        onRecordFocus(
                            mapView.mapCenter.latitude,
                            mapView.mapCenter.longitude,
                            mapView.zoomLevelDouble
                        )
                        onCaptureWithPreview(selectedSpot?.spotId)
                    }
                }

                // 块2a-3（拍板 F）/ 12-22 拍板：左下悬浮「采集」单钮——深色半透明底
                // （与「属性」底栏同款口径，见 CollectPanelBg），不再用白底
                if (CollectMenuRules.collectButtonVisible(collectUiOpen)) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(
                                start = CollectMenuRules.COLLECT_BUTTON_START_DP.dp,
                                bottom = CollectMenuRules.COLLECT_BUTTON_BOTTOM_DP.dp
                            )
                            .background(CollectPanelBg, RoundedCornerShape(20.dp))
                            .padding(4.dp)
                    ) {
                        MapToolButton(
                            Icons.Default.Edit,
                            CollectMenuRules.LABEL_COLLECT,
                            tint = Color.White.copy(alpha = 0.92f)
                        ) {
                            // 12-22 拍板修订：点「采集」直接弹两层工具面板（不再有独立选层下拉）；
                            // 可采可见 SHP 层为空（眼睛全关/无可采层）→ 只提示，不弹面板。
                            // 12-22 晚拍板：上次选过的层仍在可采清单 → 自动恢复，不重复选层
                            if (collectableShpOptions.isEmpty()) {
                                Toast.makeText(
                                    context, MapCollectRules.NO_EDITABLE_LAYER_HINT, Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                lastCollectTargetId
                                    ?.takeIf { id -> collectableShpOptions.any { it.id == id } }
                                    ?.let { collectTargetId = it }
                                collectUiOpen = true
                            }
                        }
                    }
                }
            }

            // v0.2.3 第 1 件：底部「经纬度 + 照片张数」状态栏整条删除
            // （信息已由顶部「更多」弹窗与照片归档页承接）

            // ---- v0.2.3 第 4 件：底部半透明按钮栏（本轮只有「属性」） ----
            // 属性 = 图斑属性页（属性表 + 拍照 + 浏览照片），即 v0.2.3 第 1 件删掉的入口；
            // 顶部信息卡保持原样（选中即显示概览），二者分工：概览看卡片，细表点「属性」。
            // 第 4 轮追加批复：**不常驻**——点了图斑才出现，取消选中即收起，不挡地图。
            val attrLayer = selectedSpot?.let { sel ->
                vectorLayers.firstOrNull { it.layerName == sel.packName }
            }
            // r52：KML/KMZ/任务包渲染层同样有属性（extendedData）。旧实现只查 vectorLayers，
            // 于是这类图层「属性」按钮永远灰着 —— 真机表现是"点了没反应"。
            val attrMapLayer = selectedSpot?.let { sel ->
                layers.firstOrNull { it.name == sel.packName }
            }
            // 12-22 晚拍板：「删除」只对 SHP 直读层开放（KML/KMZ 不做编辑，§2.14 边界）——
            // 选中要素所属图层能解析出 SHP 直读层 + 对应 MapLayer（带 filePath）才可删。
            val deletableTarget = selectedSpot?.let { sel ->
                if (attrLayer != null) {
                    layers.firstOrNull {
                        it.type == LayerType.SHP && (it.name == sel.packName || it.filePath == attrLayer.store.shpPath)
                    }
                } else {
                    // 阶段 2（①④）：主库层也可删（按 JONYID 事务删；SHP 仍走字节写回链）
                    attrMapLayer?.takeIf { it.type == LayerType.MAIN_DB && it.mainDbMeta != null }
                }
            }
            // 12-22 拍板：「完成」钮与面板右上角 ✕ 统一入口——草稿非空（点数 > 0）→
            // 先提交写回，成功后退出采集态；写回失败保草稿、保持采集态不退出；
            // 空草稿/未绘制直接退出。写回入口唯一在此（CollectAppendFlowRules A-5c 钉死）。
            val finishCollect: () -> Unit = {
                if (appendBusy) {
                    Toast.makeText(
                        context, CollectAppendFlowRules.HINT_WRITING, Toast.LENGTH_SHORT
                    ).show()
                } else {
                    val target = collectTargetLayer
                    when (CollectAppendFlowRules.onDoneClick(drawMode, draftPoints.size)) {
                        CollectAppendFlowRules.DoneAction.EXIT -> {
                            collectTargetId = null
                            collectUiOpen = false
                        }
                        CollectAppendFlowRules.DoneAction.STOP_DRAWING_AND_EXIT -> {
                            drawMode = false
                            draftPoints = emptyList()
                            mapView.invalidate()
                            collectTargetId = null
                            collectUiOpen = false
                        }
                        CollectAppendFlowRules.DoneAction.SUBMIT_AND_EXIT -> {
                            if (target == null || !com.example.xiaofucamera.core.MapCollectRules.isDrawableTarget(target)) {
                                // 无可写目标：按空草稿退出，不写文件
                                collectTargetId = null
                                collectUiOpen = false
                            } else {
                                val type = com.example.xiaofucamera.core.MapCollectRules.geometryTypeOf(target) ?: FeatureType.POINT
                                val submitting = draftPoints
                                appendBusy = true
                                android.util.Log.i(
                                    "XC_Append",
                                    "ui_submit layer=${target.name} type=$type points=${submitting.size}"
                                )
                                Toast.makeText(
                                    context, CollectAppendFlowRules.HINT_WRITING, Toast.LENGTH_SHORT
                                ).show()
                                onAppendFeature(target, type, submitting) { result ->
                                    appendBusy = false
                                    when (result) {
                                        is AppendFeatureResult.Appended -> {
                                            drawMode = false
                                            draftPoints = emptyList()
                                            mapView.invalidate()
                                            collectTargetId = null
                                            collectUiOpen = false
                                            android.util.Log.i(
                                                "XC_Append",
                                                "ui_append_ok layer=${target.name} feature=${result.featureCount} name=${result.nameValue}"
                                            )
                                            Toast.makeText(
                                                context,
                                                CollectAppendFlowRules.submitHint(result.featureCount),
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                        is AppendFeatureResult.Rejected -> {
                                            // 写回失败：保留草稿、保持采集态（不退出）
                                            android.util.Log.w(
                                                "XC_Append",
                                                "ui_append_rejected layer=${target.name} code=${result.code} reason=${result.message}"
                                            )
                                            Toast.makeText(
                                                context, result.message, Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (!collectUiOpen) {
                MapBottomBar(
                    actions = MapBottomBarRules.actions(
                        hasSelectedSpot = selectedSpot != null,
                        hasAttributeLayer = attrLayer != null ||
                            (attrMapLayer?.features?.isNotEmpty() == true),
                        hasDeletableLayer = deletableTarget != null
                    ),
                    onAction = { actionId ->
                        if (actionId == MapBottomBarRules.ACTION_COLLECT) {
                            // 12-22 拍板修订：底栏「采集」同采集钮——直接弹两层工具面板；
                            // 可采可见 SHP 层为空 → 只提示，不弹面板；上次选层自动恢复
                            if (collectableShpOptions.isEmpty()) {
                                Toast.makeText(
                                    context, MapCollectRules.NO_EDITABLE_LAYER_HINT, Toast.LENGTH_SHORT
                                ).show()
                            } else {
                                lastCollectTargetId
                                    ?.takeIf { id -> collectableShpOptions.any { it.id == id } }
                                    ?.let { collectTargetId = it }
                                collectUiOpen = true
                            }
                        }
                        if (actionId == MapBottomBarRules.ACTION_ATTRIBUTE) {
                            val sel = selectedSpot
                            if (sel != null) {
                                // 两个来源同一套"层名 + 要素下标"口径，只是取下标的方式不同：
                                // SHP 由 SelectedFeatureResolver 校验 ID 自洽；
                                // KML 渲染层直接信点选直传的下标，缺失才按 spotId 回查。
                                val vectorLayer = attrLayer
                                val idx = if (vectorLayer != null) {
                                    SelectedFeatureResolver.indexOf(sel, vectorLayer)
                                } else {
                                    val mapLayer = attrMapLayer
                                    if (mapLayer == null) {
                                        -1
                                    } else {
                                        sel.featureIndex
                                            ?.takeIf { mapLayer.features.getOrNull(it) != null }
                                            ?: mapLayer.features.indexOfFirst {
                                                com.example.xiaofucamera.core.MapSpotKey
                                                    .spotIdOf(mapLayer, it) == sel.spotId
                                            }
                                    }
                                }
                                if (idx >= 0) {
                                    // 同旧版入口：进属性页前记视角，返回后不被拽回定位点
                                    onRecordFocus(
                                        mapView.mapCenter.latitude,
                                        mapView.mapCenter.longitude,
                                        mapView.zoomLevelDouble
                                    )
                                    onOpenSpotAttributes(sel.packName, sel.spotId, idx)
                                }
                            }
                        }
                        if (actionId == MapBottomBarRules.ACTION_DELETE) {
                            // 12-22 晚拍板：删除选中图斑/点——先确认再删（不可恢复）。
                            // 下标口径与「属性」同一套：SHP 由 SelectedFeatureResolver 校验 ID 自洽。
                            val target = deletableTarget
                            val sel = selectedSpot
                            if (target != null && sel != null && !vectorLayerBusy) {
                                if (target.type == LayerType.MAIN_DB) {
                                    // 主库层：SelectedSpot 带 JONYID（layerId 取 layer.mainDbMeta），不按 featureIndex 删
                                    pendingDelete = PendingDelete(target, sel.featureIndex ?: -1, sel)
                                } else {
                                    val vectorLayer = attrLayer
                                    if (vectorLayer != null) {
                                        val idx = SelectedFeatureResolver.indexOf(sel, vectorLayer)
                                        if (idx >= 0) pendingDelete = PendingDelete(target, idx, sel)
                                    }
                                }
                            }
                        }
                    },
                    modifier = Modifier.align(Alignment.BottomCenter)
                )
            } else {
                // 12-22 拍板：采集态底部通栏工具面板（MapZone fragment_create_tools 结构）
                // 上层行=图层选择（几何图标+层名+下拉，点击弹选层栏换层；右上角 ✕ 关闭），
                // 下层行=工具横排；「完成」与 ✕ 同走 finishCollect（草稿非空先提交写回再退出）
                CollectPanel(
                    targetLayerName = collectTargetLayer?.name
                        ?: CollectMenuRules.LABEL_NO_TARGET,
                    geometryType = collectTargetLayer?.let { com.example.xiaofucamera.core.MapCollectRules.geometryTypeOf(it) },
                    layerOptions = collectableShpOptions,
                    tools = CollectMenuRules.menu(
                        hasUndoableDraft = CollectAppendFlowRules.hasUndoableDraft(drawMode, draftPoints),
                        drawSelected = drawMode
                    ),
                    onTool = { toolId ->
                        val target = collectTargetLayer
                        when (toolId) {
                            MapCollectRules.CollectToolId.DRAW -> {
                                if (target == null) {
                                    Toast.makeText(
                                        context, CollectAppendFlowRules.HINT_NO_TARGET, Toast.LENGTH_SHORT
                                    ).show()
                                } else if (target.type != LayerType.SHP) {
                                    Toast.makeText(
                                        context, CollectAppendFlowRules.HINT_ONLY_SHP, Toast.LENGTH_SHORT
                                    ).show()
                                } else if (appendBusy) {
                                    Toast.makeText(
                                        context, CollectAppendFlowRules.HINT_WRITING, Toast.LENGTH_SHORT
                                    ).show()
                                } else {
                                    // 手绘钮 = 绘制开关（12-22 拍板）：进入保留草稿继续追加；
                                    // 暂停保留草稿不写回——写回入口唯一在「完成」/✕（finishCollect）
                                    when (CollectAppendFlowRules.onDrawToolClick(drawMode)) {
                                        CollectAppendFlowRules.DrawAction.Start -> {
                                            drawMode = true
                                            mapView.invalidate()
                                            android.util.Log.i(
                                                "XC_Append",
                                                "ui_draw_start layer=${target.name} type=${com.example.xiaofucamera.core.MapCollectRules.geometryTypeOf(target)} draft=${draftPoints.size}"
                                            )
                                            Toast.makeText(
                                                context, CollectAppendFlowRules.HINT_START_DRAW, Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                        CollectAppendFlowRules.DrawAction.Pause -> {
                                            drawMode = false
                                            mapView.invalidate()
                                            android.util.Log.i(
                                                "XC_Append",
                                                "ui_draw_pause layer=${target.name} draft=${draftPoints.size}"
                                            )
                                        }
                                    }
                                }
                            }
                            MapCollectRules.CollectToolId.TRACK ->
                                Toast.makeText(
                                    context,
                                    MapCollectRules.HINT_TRACK_PLACEHOLDER,
                                    Toast.LENGTH_SHORT
                                ).show()
                            MapCollectRules.CollectToolId.CENTER -> locateToMyPosition()
                            MapCollectRules.CollectToolId.BACK -> {
                                if (!appendBusy) {
                                    draftPoints = CollectAppendFlowRules.onBack(drawMode, draftPoints)
                                    mapView.invalidate()
                                }
                            }
                            MapCollectRules.CollectToolId.DONE -> finishCollect()
                        }
                    },
                    // 12-22 拍板修订：图层行 ▼ = MapZone 式下拉选层（可采 SHP 层）；
                    // 草稿非空先确认放弃（MapZone「图形采编中，是否放弃本次正在编辑的图形？」），
                    // 确认后才切目标（草稿由 LaunchedEffect(collectTargetId) 清空）
                    onSelectLayer = { option ->
                        if (CollectAppendFlowRules.hasUndoableDraft(drawMode, draftPoints)) {
                            pendingCollectSwitchId = option.id
                        } else {
                            collectTargetId = option.id
                        }
                    },
                    onClose = finishCollect,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                )
            }

            // R1 顶部信息卡（v0.2.3 第 1 件改造 + r29 分几何口径）：
            // 点「图层名 / id / 经纬度」、线「图层名 / id / 长度」、面「图层名 / id / 亩，米 + 更多」
            selectedSpot?.let { sel ->
                SpotInfoCard(
                    layerName = sel.packName,
                    spotId = com.example.xiaofucamera.core.MapSpotKey.displaySpotId(layers, sel),
                    secondary = spotBarContent.secondary,
                    showMore = spotBarContent.showMore,
                    onMoreClick = { showMoreInfo = true },
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        // 顶栏全屏化后没有 TopAppBar 兜住状态栏，信息卡必须自己避让，
                        // 否则卡片会压到系统状态栏（时间/电量）上。
                        .statusBarsPadding()
                        .fillMaxWidth()
                        .padding(start = 64.dp, end = 64.dp, top = 8.dp)
                )
            }

            // v0.2.3 第 1 件：「更多」弹窗（面积/周长/坐标），替代原「属性」跳页入口
            // r29：只剩面图层保留（点/线的纯展示项随按钮一起删，弹窗里没有操作性功能）
            // 条件里带上 showMore：切换选中到点/线时，残留的弹窗标记不会把弹窗又弹出来
            if (showMoreInfo && spotBarContent.showMore) {
                selectedSpot?.let { sel ->
                    SpotMoreDialog(
                        layerName = sel.packName,
                        spotId = com.example.xiaofucamera.core.MapSpotKey.displaySpotId(layers, sel),
                        metrics = spotMetrics,
                        anchor = spotAnchor,
                        onDismiss = { showMoreInfo = false }
                    )
                }
            }

            // v0.2.4：KML/KMZ 多命中 → 候选列表（与相机页同一弹窗组件，
            // 多层叠置时不替用户猜；按加载顺序排，与图层管理里看到的顺序一致）
            pendingKmlCandidates?.let { candidates ->
                SpotCandidateDialog(
                    candidates = candidates,
                    onPick = { picked ->
                        pendingKmlCandidates = null
                        onSelectMapSpot(picked)
                    },
                    onDismiss = { pendingKmlCandidates = null }
                )
            }

            // v0.2.3 第 1 件：原「属性」按钮已由顶部卡片「更多」弹窗取代
            // （属性页入口保留在照片归档页，地图页不再重复占位）

            // 块1（R1，UQ-04/UQ-10）：工具 BottomSheet（图例 / 设置 / 关于 / 授权说明）
            if (showToolSheet) {
                MapToolSheet(
                    legendGroups = legendGroups,
                    onDismiss = { showToolSheet = false },
                    onOpenSettings = onOpenSettings,
                    onOpenAbout = onOpenAbout,
                    onShowLicense = {
                        Toast.makeText(
                            context,
                            "标准版：地图 / 拍照 / 采点采集；专业版：AR 叠加与 RTK 接入（授权管理后续开放）",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                )
            }
            // 12-22 拍板：独立「选择采集图层」弹窗已删——采集目标层直接从图层管理面板
            // 现有层里选（可采层行菜单首位「采集」）；「采集」钮/面板图层行 ▼ 都打开图层管理面板
            // 块2a-3：同名导入冲突 → 覆盖 / 另存为 / 取消（默认另存语义由按钮文案体现）
            pendingShpConflict?.let { conflict ->
                AlertDialog(
                    onDismissRequest = {
                        pendingShpConflict = null
                        conflict.stagingDir?.deleteRecursively()
                    },
                    title = { Text("图层「${conflict.existingBase}」已存在") },
                    text = {
                        Text("覆盖：原子替换该图层数据目录（保留图层配置与照片目录，字段变化可能让照片对不上）；另存为：新建「_2」目录，不影响原图层。")
                    },
                    confirmButton = {
                        Row {
                            TextButton(onClick = {
                                resolveShpConflict(conflict, ShpLayerImporter.Policy.SAVE_AS)
                            }) { Text("另存为") }
                            TextButton(onClick = {
                                resolveShpConflict(conflict, ShpLayerImporter.Policy.OVERWRITE)
                            }) { Text("覆盖") }
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            pendingShpConflict = null
                            conflict.stagingDir?.deleteRecursively()
                        }) { Text("取消") }
                    }
                )
            }
            // 1.1.0 主库阶段1：SHP 导入去向问询（仅实验 flag 开时出现，见 runSafCopy 分流）
            pendingShpDestination?.let { choice ->
                AlertDialog(
                    onDismissRequest = {
                        pendingShpDestination = null
                        choice.stagingDir?.deleteRecursively()
                    },
                    title = { Text("导入「${choice.displayName}」到哪里？") },
                    text = {
                        Text(
                            "工程主库（实验）：写入统一 SQLite 主库，图层由库管理，支持导出 SHP/KML。\n" +
                                "SHP 图层：按现有方式建直读图层（行为与关闭实验开关时完全一致）。"
                        )
                    },
                    confirmButton = {
                        Row {
                            TextButton(onClick = {
                                pendingShpDestination = null
                                val staging = choice.stagingDir
                                onMainDbImport(
                                    choice.stagedShp, choice.displayName, choice.idField,
                                    {
                                        staging?.deleteRecursively()
                                        // d012 C4：未授权完整存储时主库暂落 Download 兜底，提示授权后自动迁移
                                        val migrationHint = runCatching {
                                            com.example.xiaofucamera.data.store.MainDbBridge
                                                .resolveLocation(context)
                                                .takeIf { it.migrationPending }
                                                ?.let { "\n主库暂存于 Download（未授权完整存储），授权后自动迁移" }
                                        }.getOrNull().orEmpty()
                                        Toast.makeText(
                                            context,
                                            "已导入工程主库「${choice.displayName}」$migrationHint",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    },
                                    { message ->
                                        staging?.deleteRecursively()
                                        android.util.Log.e("XC_MainDb", "主库导入失败：$message")
                                        Toast.makeText(
                                            context, "主库导入失败：$message", Toast.LENGTH_LONG
                                        ).show()
                                    },
                                )
                            }) { Text("导入为主库") }
                            TextButton(onClick = {
                                pendingShpDestination = null
                                startShpBuild(
                                    choice.stagedShp, choice.idField,
                                    displayName = choice.displayName, stagingDir = choice.stagingDir
                                )
                            }) { Text("导入为 SHP 图层") }
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            pendingShpDestination = null
                            choice.stagingDir?.deleteRecursively()
                        }) { Text("取消") }
                    }
                )
            }
            // 12-23 拍板（MapZone 式）：主库多选导出对话框（图层多选 + db/SHP/KML + 文件名）
            if (showMainDbExportDialog) {
                MainDbExportDialog(
                    layers = layers.filter {
                        it.type == com.example.xiaofucamera.domain.model.LayerType.MAIN_DB
                    },
                    defaultFileName = com.example.xiaofucamera.data.store.MainDbBridge
                        .suggestedExportFileName(),
                    onDismiss = { showMainDbExportDialog = false },
                    onExport = { layerNames, format, fileName, attachPhotos ->
                        showMainDbExportDialog = false
                        onExportMainDbLayers(
                            if (layerNames.isEmpty()) null else layerNames,
                            format, fileName, attachPhotos,
                            { result ->
                                // 摘要（拍板 4）：文件数 + 每层 照片数/孤儿目录数
                                val attachLines = result.summaries.joinToString("\n") { s ->
                                    "附件·${s.layerName}：照片 ${s.photoCount}，孤儿目录 ${s.orphanDirCount}"
                                }
                                Toast.makeText(
                                    context,
                                    "已导出 ${result.files.size} 个文件 → JonyMap/export/\n" +
                                        result.files.joinToString("\n") { f -> f.name } +
                                        (if (attachLines.isNotEmpty()) "\n" + attachLines else ""),
                                    Toast.LENGTH_LONG
                                ).show()
                            },
                            { message ->
                                android.util.Log.e("XC_MainDb", "主库导出失败：$message")
                                Toast.makeText(
                                    context, "导出失败：$message", Toast.LENGTH_LONG
                                ).show()
                            },
                        )
                    },
                )
            }
            // 图层管理浮层（v0.2.3 第 2 件重构：矢量/影像两组 + 双「+」入口；12-22 起兼采集选层）
            if (showLayerPanel) {
                LayerManagerPanel(
                    layers = layers,
                    baseLayer = baseLayer,
                    importing = importing,
                    vectorLayers = vectorLayers,
                    vectorLayerPrefs = vectorLayerPrefs,
                    vectorWorkBusy = vectorLayerBusy,
                    annotationOverlayEnabled = annotationOverlayEnabled,
                    onDismiss = { showLayerPanel = false },
                    // 块1（R1，B1-8）/ 块2a-1（R3 拍板）：新建 = 空 SHP 文件组（JonyMap/data/<图层>/ 六件）
                    // + 立即加入内存注册表；不生成 GeoJSON / SQLite（2a-2 才做缓存）。
                    onNewLayer = { draft ->
                        runCatching {
                            // d012 C5：SHP 双轨数据根走 ShpDataRoot（无 MANAGE 时落私有 layers/）
                            val dataRoot = com.example.xiaofucamera.core.layer.ShpDataRoot.from(context)
                            val publicRoot = android.os.Environment.getExternalStorageDirectory()
                            LayerDirectory.ensureDir(LayerDirectory.exportRoot(publicRoot))
                            ShpLayerStore(dataRoot).create(draft)
                        }.onSuccess { created ->
                            onLayersChanged(
                                layers.filterNot { it.type == LayerType.SHP && it.filePath == created.shpFile.absolutePath } +
                                    MapLayer(
                                        name = created.sidecar.name,
                                        type = LayerType.SHP,
                                        filePath = created.shpFile.absolutePath,
                                        features = emptyList(),
                                        shpMeta = created.meta,
                                    )
                            )
                            Toast.makeText(
                                context,
                                "已新建图层「${created.sidecar.name}」（空层，块3手绘开放）",
                                Toast.LENGTH_SHORT
                            ).show()
                        }.onFailure { e ->
                            Toast.makeText(
                                context,
                                "新建图层失败：${e.message}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    },
                    onExportLayer = { layer ->
                        val text = runCatching { GeoJsonLayerExporter.export(layer) }
                            .getOrElse { e ->
                                Toast.makeText(
                                    context, e.message ?: "导出失败", Toast.LENGTH_LONG
                                ).show()
                                null
                            }
                        if (text != null) {
                            val suggested = GeoJsonExportNaming.suggestedName(layer.name)
                            pendingExportText = text
                            pendingExportRequestedName = suggested
                            exportLauncher.launch(suggested)
                        }
                    },
                    // 主库可导出（flag 开且有主库层）→ 底部「导出」点击弹 MapZone 式对话框（12-23 拍板）
                    mainDbExportable = mainDbImportFlag &&
                        layers.any { it.type == com.example.xiaofucamera.domain.model.LayerType.MAIN_DB },
                    onExportMainDbClick = { showMainDbExportDialog = true },
                    onAddFromLibrary = {
                        Toast.makeText(
                            context,
                            LayerManagerBarRules.HINT_ADD_UNAVAILABLE,
                            Toast.LENGTH_SHORT
                        ).show()
                    },
                    onVectorImportClick = {
                        if (vectorLayerBusy) {
                            Toast.makeText(
                                context, "图层恢复/重建中，请稍候再导入", Toast.LENGTH_SHORT
                            ).show()
                        } else {
                            importPicker.launch("*/*")
                        }
                    },
                    onAnnotationOverlayChange = { annotationOverlayEnabled = it },
                    onBaseLayerChange = onBaseLayerChange,
                    onLayerVisibleChange = { layer, visible ->
                        onLayersChanged(
                            layers.map { if (it.id == layer.id) it.copy(isVisible = visible) else it }
                        )
                    },
                    onLayerRemove = { layer -> onLayerRemove(layer) },
                    onVectorLayerVisibleChange = onVectorLayerVisibleChange,
                    onVectorLayerSelectableChange = onVectorLayerSelectableChange,
                    // 批复三：KML/KMZ 补齐 SHP 的能力（ID 字段 / 重命名），
                    // 勾选复用 onVectorLayerSelectableChange（同一份按图层名的偏好表）
                    onLayerIdFieldClick = { layer ->
                        val fields = com.example.xiaofucamera.core.KmlSpotIdResolver
                            .fieldNames(layer.features)
                        if (fields.isEmpty()) {
                            Toast.makeText(
                                context,
                                "图层「${layer.name}」没有属性字段，只能按要素名归档",
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            mapFieldDialog = MapFieldDialogData(
                                layerName = layer.name,
                                type = layer.type,
                                features = layer.features,
                                fields = fields.map { it to 'C' },
                                recordCount = layer.features.size,
                                isImport = false,
                            )
                        }
                    },
                    onLayerRename = onMapLayerRename,
                    onVectorLayerRename = onVectorLayerRename,
                    // r54b：标注唯一入口。开关与段数/样式/比例全在弹层内，
                    // 菜单不再放「标注：开/关」，避免两处开关互相覆盖。
                    onLayerLabelEdit = { layer -> labelEditLayer = layer },
                    // r55b：符号设置入口（KML/KMZ 走 FeatureOverlay，SHP 等 r56）
                    onLayerSymbolEdit = { layer -> symbolEditLayer = layer },
                    // v0.2.3 三轮批复：面板下线「所有」行，只保留单图层开关
                    photoMarkGroups = photoMarkGroups,
                    photoMarkBusy = photoMarkBusy,
                    photoMarkLayerFlags = photoMarkLayerFlags,
                    onPhotoMarkLoadChange = onPhotoMarkLoadChange,
                    onPhotoMarkMapVisibleChange = onPhotoMarkMapVisibleChange,
                    onPhotoMarkLayerSelect = onPhotoMarkLayerSelect,
                    // 第 4 轮批复：层级树末级照片 → 详情弹窗 / 直达拍摄点
                    onPhotoMarkItemClick = { item -> photoMarkDetail = item },
                    onPhotoMarkItemLocate = { item ->
                        val lat = item.latitude
                        val lon = item.longitude
                        if (lat != null && lon != null) {
                            viewingPhotoPath = item.path
                            photoMarkOverlay.setViewing(item.path)
                            mapView.controller.setZoom(18.0)
                            mapView.controller.animateTo(GeoPoint(lat, lon))
                            // 定位后收起面板，让用户直接看到箭头落点
                            showLayerPanel = false
                        }
                    },
                    // r28 批复②：展开「照片标记层」组 → 整盘重扫（不缓存）
                    // D3：与下方 onPhotoMarkRescan 同一入口，双扫路径已合并
                    onPhotoMarkRescan = onPhotoMarkRefresh,
                    // r29：ID 字段三态锁定——照片数取整盘重扫结果
                    photoCountOf = { name -> photoCountsByLayer[name] ?: 0 },
                    onFlyToLayer = { layer ->
                        val b = layer.store.bbox
                        if (b.size == 4) {
                            mapView.zoomToBoundingBox(
                                BoundingBox(
                                    b[3].toDouble(), b[2].toDouble(),
                                    b[1].toDouble(), b[0].toDouble()
                                ),
                                false, 64
                            )
                            showLayerPanel = false
                        } else {
                            Toast.makeText(context, "该图层没有有效的坐标范围", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onFlyToLegacyLayer = { layer ->
                        val pts = layer.features.flatMap { it.coordinates }
                        if (pts.isEmpty()) {
                            Toast.makeText(context, "该图层没有可定位的坐标", Toast.LENGTH_SHORT).show()
                        } else {
                            val box = BoundingBox(
                                pts.maxOf { it.latitude }, pts.maxOf { it.longitude },
                                pts.minOf { it.latitude }, pts.minOf { it.longitude }
                            )
                            mapView.zoomToBoundingBox(box, false, 64)
                            showLayerPanel = false
                        }
                    },
                    onVectorLayerFieldClick = { layer ->
                        // r29 兜底（第二道锁）：面板已置灰并给提示，这里再拦一次——
                        // 面板打开瞬间扫描尚未回填时，避免绕过锁定进字段选择。
                        val photos = photoCountsByLayer[layer.layerName] ?: 0
                        if (com.example.xiaofucamera.core.IdFieldLockRules.isLocked(photos)) {
                            Toast.makeText(
                                context,
                                com.example.xiaofucamera.core.IdFieldLockRules
                                    .lockedMessage(photos),
                                Toast.LENGTH_LONG
                            ).show()
                        } else {
                            // 头部字段清单（只读 dbf 头，211 字段毫秒级；不重扫唯一值）
                            val dbf = layer.store.shpPath?.let { p ->
                                File(p).parentFile?.let { parent ->
                                    File(parent, File(p).nameWithoutExtension + ".dbf")
                                }
                            }?.takeIf { it.exists() }
                            if (dbf == null) {
                                Toast.makeText(
                                    context, "该图层没有 .dbf，无法设置图斑字段", Toast.LENGTH_LONG
                                ).show()
                            } else {
                                runCatching {
                                    com.example.xiaofucamera.data.parser.dbf.DbfAttributeReader
                                        .open(dbf).fields.map { it.name to it.type }
                                }.onSuccess { fields ->
                                    fieldUniquePreview = emptyMap()
                                    fieldDialogData = FieldDialogData(
                                        layer, fields, layer.store.featureCount
                                    )
                                    // 唯一值预览：raw 哈希 + 500 上限，只处理前几百条记录，秒回
                                    importScope.launch {
                                        val preview = withContext(Dispatchers.IO) {
                                            runCatching {
                                                com.example.xiaofucamera.data.parser.dbf
                                                    .DbfUniqueStats.preview(dbf)
                                            }.getOrDefault(emptyMap())
                                        }
                                        if (fieldDialogData?.layer === layer) {
                                            fieldUniquePreview = preview
                                        }
                                    }
                                }.onFailure {
                                    Toast.makeText(
                                        context, "读取字段清单失败：${it.message}", Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                    },
                    onVectorLayerRemove = onVectorLayerRemove
                )
            }

            // v0.2.3 三轮批复：「添加影像」弹窗整体删除——在线影像不需要添加，
            // 面板里点影像行的眼睛即切换底图/注记。

            // v0.2.1 第 12 件：照片详情对话框（列表点照片 → 看 EXIF + 定位拍摄点）
            photoMarkDetail?.let { item ->
                PhotoMarkDetailDialog(
                    item = item,
                    onDismiss = { photoMarkDetail = null },
                    onViewPhoto = {
                        photoMarkDetail = null
                        viewingPhotoPath = item.path
                        onRecordFocus(
                            item.latitude ?: mapView.mapCenter.latitude,
                            item.longitude ?: mapView.mapCenter.longitude,
                            mapView.zoomLevelDouble
                        )
                        onPhotoClick(item.path)
                    },
                    onLocate = {
                        // 批复 12-3：平移地图至 EXIF GPS 坐标 + 该箭头进填充态
                        val lat = item.latitude
                        val lon = item.longitude
                        if (lat != null && lon != null) {
                            viewingPhotoPath = item.path
                            photoMarkOverlay.setViewing(item.path)
                            mapView.controller.setZoom(18.0)
                            mapView.controller.animateTo(GeoPoint(lat, lon))
                        }
                        photoMarkDetail = null
                    }
                )
            }

            // r55c：符号设置**整页**（唯一入口）。两个要点：
            // 1. **必须放在 Box 最末**——它是覆盖全屏的页面，排在前面会被图层面板盖住
            //    （r55c 首次真机验证踩到：点了「符号设置」看似没反应，其实整页在面板底下）；
            // 2. 页内改动都在 draft，点「应用」才回写**整个 SymbolSet**（默认符号 +
            //    渲染方式 + 分类字段 + 唯一值表一次提交），不像 r55b 那样只换 defaultStyle。
            symbolEditLayer?.let { editing ->
                val current = layers.firstOrNull { it.id == editing.id } ?: editing
                SymbolClassScreen(
                    layer = current,
                    kinds = current.features
                        .map { LayerPanelRules.shapeKindOf(it.type) }
                        .toSet(),
                    onDismiss = { symbolEditLayer = null },
                    onApply = { set ->
                        onLayersChanged(
                            layers.map { layer ->
                                if (layer.id == current.id) layer.copy(symbol = set) else layer
                            }
                        )
                        symbolEditLayer = null
                    },
                )
            }
        }
    }
}

/**
 * R1 顶部信息卡（v0.2.3 第 1 件改造，r29 按几何类型分口径）：
 *
 * 布局：`[图层名]  id` / `第二行` /（面：「更多 ›」）
 * - 左侧边框标签直接显示**图层名**（不再写「图层名称」四个字）；
 * - 上行是图斑 id，下行由 [SpotInfoBarRules.content] 决定：
 *   **点** = 经纬度值（无「经度/纬度」字样，空格分隔）、**线** = 长度、
 *   **面** = 「亩，米」；
 * - 点/线的「更多」已删（其弹窗只有纯展示项）；面保留。
 */
@Composable
private fun SpotInfoCard(
    layerName: String,
    spotId: String,
    secondary: String,
    showMore: Boolean,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .background(
                MaterialTheme.colorScheme.surface.copy(alpha = 0.95f),
                RoundedCornerShape(10.dp)
            )
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .border(
                    1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(6.dp)
                )
                .padding(horizontal = 6.dp, vertical = 1.dp)
        ) {
            Text(
                layerName,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                spotId,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                secondary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (showMore) {
            Spacer(Modifier.width(8.dp))
            Text(
                "更多 ›",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clickable(onClick = onMoreClick)
                    .padding(vertical = 4.dp, horizontal = 2.dp)
            )
        }
    }
}

/**
 * 「更多」弹窗（v0.2.3 第 1 件）：面积 / 周长 / 坐标。
 *
 * 数值格式与属性页同源（[RingMetrics.formatMu] / [RingMetrics.formatPerimeter]）；
 * 坐标 6 位小数，与改造前底部状态栏口径一致。点要素取自身坐标，
 * 面要素取环首顶点（锚点）。
 */
@Composable
private fun SpotMoreDialog(
    layerName: String,
    spotId: String,
    metrics: Pair<Double, Double>?,
    anchor: Pair<Double, Double>?,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("更多") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                MoreInfoRow("图层名称", layerName)
                MoreInfoRow("图斑", spotId)
                MoreInfoRow(
                    "面积",
                    metrics?.let { RingMetrics.formatMu(it.first) } ?: "量测中…"
                )
                MoreInfoRow(
                    "周长",
                    metrics?.let { RingMetrics.formatPerimeter(it.second) } ?: "量测中…"
                )
                MoreInfoRow(
                    "坐标",
                    anchor?.let { (lat, lon) ->
                        String.format(Locale.CHINA, "经度 %.6f  纬度 %.6f", lon, lat)
                    } ?: "未定位"
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

/** 「更多」弹窗内的单行（左标签右值，值可换行）。 */
@Composable
private fun MoreInfoRow(label: String, value: String) {
    Row(verticalAlignment = Alignment.Top) {
        Text(
            label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(64.dp)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

/**
 * 点选命中结果（v0.2.1 修 1）：[selected] = 可选命中（spotId 非空）；
 * [geoHitNoId] = 几何命中但 spotId 空（不可选，第一处），供诊断信号与 Toast。
 */
internal class TapHitResult(
    val selected: Pair<VectorSpotLayer, Int>? = null,
    val geoHitNoId: Pair<VectorSpotLayer, Int>? = null,
)

/** 点选动作决策（v0.2.1 第 6 件，三态转移唯一来源）。 */
internal sealed class TapAction {
    /** 命中可选要素：选中/切换（现行为）。 */
    data class Select(val layer: VectorSpotLayer, val featureIndex: Int) : TapAction()
    /** 几何命中但不可选（geoHitNoId）：**保持原选中**——不算 miss，不清除（否则点未设字段图层会把已有选中清掉）。 */
    object KeepSelection : TapAction()
    /** 全 miss（空白处）：清除当前选中（林地通同款：点空白取消选择）。 */
    object ClearSelection : TapAction()
}

internal fun decideTapAction(hit: TapHitResult): TapAction = when {
    hit.selected != null -> TapAction.Select(hit.selected.first, hit.selected.second)
    hit.geoHitNoId != null -> TapAction.KeepSelection
    else -> TapAction.ClearSelection
}

/**
 * 地图页一次点按的完整决策（纯函数，JVM 单测覆盖）。
 *
 * v0.2.4 现场阻塞修复前，地图页点选**只查 `vectorLayers`（SHP 直读）**，
 * 完全不查 `layers`（KML/KMZ 渲染层）——而现场用的就是贴面导出的 KMZ。
 * 于是点在图斑里也走 `ClearSelection`：无 Toast、无日志、无高亮，
 * 用户看到的是"点了没反应"，抓 `logcat -s XC_SpotTap` 也是空
 *（慢点选日志只在 >100ms 时才打，快路径一条都不打）。
 *
 * 优先级（现场口径，逐条对应一次真实选择）：
 * 0. **命中已选要素 → 取消选择**（12-05 批复，见 [SpotReselectPolicy]）
 * 1. SHP 直读层命中可选要素 → 选它（字段层最精确，与既有行为完全一致）
 * 2. KML/KMZ 渲染层命中 1 个 → 直选
 * 3. KML/KMZ 命中多个 → 弹列表让人挑（多层叠置时不替用户猜）
 * 4. SHP 几何命中但 ID 字段为空 → 保持原选中 + 提示设字段（既有口径）
 * 5. 三者都没有 → 清空选中（既有语义：空白处点击取消）
 *
 * 第 0 条为什么排最前：图斑满屏时（现场 KMZ 常见）根本没有空白可点，
 * 旧口径下"想取消"只能靠点空白——取消不掉就只能退出重进。批复给的就是这个顺序。
 */
internal sealed class MapTapDecision {
    data class SelectVector(val layer: VectorSpotLayer, val index: Int) : MapTapDecision()
    data class SelectKml(
        val candidate: com.example.xiaofucamera.domain.model.SpotHitCandidate
    ) : MapTapDecision()

    data class AskKml(
        val candidates: List<com.example.xiaofucamera.domain.model.SpotHitCandidate>
    ) : MapTapDecision()

    object KeepSelection : MapTapDecision()
    object ClearSelection : MapTapDecision()

    /**
     * 再次点中**当前已选**要素 → 取消选择（12-05 批复）。
     *
     * 与 [ClearSelection] 的动作相同（都是清空选中），但语义不同、必须分开：
     * - [ClearSelection] = 点了空白处（什么都没命中）；
     * - [Deselect] = 点中了东西，而那东西正是已选的 → 用户的意图是"关掉它"。
     * 分开才能让日志/埋点区分"点空了"和"取消选中"，也让优先级可测。
     */
    data class Deselect(val layerName: String, val spotId: String) : MapTapDecision()
}

/**
 * 地图页一次点按的最终决策。
 *
 * @param selection 当前选中（null = 未选）。**必须传**：判断"再次点中已选要素"
 *   是批复要求的最高优先级，不传就退化成旧的"点了就选中"，再点也取消不了。
 */
private data class PendingDelete(
    val layer: com.example.xiaofucamera.domain.model.MapLayer,
    val index: Int,
    val selection: SelectedSpot,
)

internal fun decideMapTap(
    hit: TapHitResult,
    kmlCandidates: List<com.example.xiaofucamera.domain.model.SpotHitCandidate>,
    selection: com.example.xiaofucamera.domain.model.SelectedSpot? = null,
): MapTapDecision {
    val policy = com.example.xiaofucamera.core.SpotReselectPolicy
    val shp = hit.selected
    // 优先级 0（12-05 批复）：先判"命中已选要素" → 取消。
    // SHP 命中时 kmlCandidates 恒为空（调用方只在 SHP 未命中时才查 KML），两条不会互相抢；
    // 写成两个分支是为了让"已选要素在哪一路命中"直接体现在返回值里（日志能区分层）。
    if (shp != null) {
        val spotId = shp.first.spotIds.getOrNull(shp.second)
        if (policy.isSelected(selection, shp.first.layerName, shp.second, spotId)) {
            return MapTapDecision.Deselect(shp.first.layerName, spotId ?: "")
        }
    }
    val selectedKmlIndex = policy.indexOfSelected(selection, kmlCandidates)
    if (selectedKmlIndex >= 0) {
        val c = kmlCandidates[selectedKmlIndex]
        return MapTapDecision.Deselect(c.layerName, c.spotId)
    }
    return when {
        // 优先级 1：命中其他要素 → 选中/切换
        shp != null -> MapTapDecision.SelectVector(shp.first, shp.second)
        kmlCandidates.size == 1 -> MapTapDecision.SelectKml(kmlCandidates[0])
        // r51：点/线要素是按"屏幕距离"命中的，多个同时命中说明手指附近有一簇（点阵、路网），
        // 取最近的那个 —— [SpotHitTester.hit] 已按距离升序排好，第一条就是最近的。
        // 面仍走列表（多层叠置时"点中的是哪一块"必须由人判断，这是既有口径）。
        kmlCandidates.size > 1 &&
            kmlCandidates.none { it.type == com.example.xiaofucamera.domain.model.FeatureType.POLYGON } ->
            MapTapDecision.SelectKml(kmlCandidates.first())
        kmlCandidates.size > 1 -> MapTapDecision.AskKml(kmlCandidates)
        hit.geoHitNoId != null -> MapTapDecision.KeepSelection
        // 优先级 2：空白 → 取消（既有语义保留）
        else -> MapTapDecision.ClearSelection
    }
}

/**
 * KML/KMZ 渲染层选中要素的底部状态栏信息（纯函数，JVM 单测覆盖）。
 *
 * 与 SHP 分支的区别：渲染层没有「原始环 / 简化环」两套数据，`feature.coordinates`
 * 就是导入时解析出来的环，直接拿来算面积/周长；点要素取单点坐标、无面积/长度。
 *
 * @return null = 未选中 / 不是本层 / 找不到对应要素（调用方回落 UNKNOWN）
 */
internal class MapLayerSpotInfo(
    val kind: com.example.xiaofucamera.core.LayerPanelRules.ShapeKind,
    /** 锚点（"更多"弹窗坐标来源）：环首顶点 / 点要素坐标 */
    val anchor: Pair<Double, Double>?,
    /** 面积亩 to 长度米；点要素与空几何为 null */
    val metrics: Pair<Double, Double>?,
)

internal fun resolveMapLayerSpotInfo(
    layers: List<com.example.xiaofucamera.domain.model.MapLayer>,
    selection: SelectedSpot,
): MapLayerSpotInfo? {
    val layer = layers.firstOrNull { it.name == selection.packName } ?: return null
    // 不能复用 MapLayerHighlightIndex：那个的职责是"给面要素画高亮描边"，
    // 只认 POLYGON；状态栏要显示点/线/面全部类型，所以这里按下标直取 + 任意类型名字兜底。
    val idx = selection.featureIndex
        ?.takeIf { it in layer.features.indices }
        ?: layer.features.indexOfFirst { feature ->
            // spotId 取法与点选/AR 环/高亮同源（主库层 JONY<n>；其余层设了 ID 字段就是字段值）
            com.example.xiaofucamera.core.MapSpotKey
                .spotIdOf(layer, feature) == selection.spotId
        }
    if (idx < 0) return null
    val feature = layer.features[idx]
    val ring = feature.coordinates
    val kind = when (feature.type) {
        com.example.xiaofucamera.domain.model.FeatureType.POINT ->
            com.example.xiaofucamera.core.LayerPanelRules.ShapeKind.POINT
        com.example.xiaofucamera.domain.model.FeatureType.LINE ->
            com.example.xiaofucamera.core.LayerPanelRules.ShapeKind.LINE
        com.example.xiaofucamera.domain.model.FeatureType.POLYGON ->
            com.example.xiaofucamera.core.LayerPanelRules.ShapeKind.POLYGON
        else -> com.example.xiaofucamera.core.LayerPanelRules.ShapeKind.UNKNOWN
    }
    if (ring.isEmpty()) return MapLayerSpotInfo(kind, null, null)
    val anchor = ring.first().let { it.latitude to it.longitude }
    if (kind == com.example.xiaofucamera.core.LayerPanelRules.ShapeKind.POINT) {
        return MapLayerSpotInfo(kind, anchor, null)
    }
    val length = if (kind == com.example.xiaofucamera.core.LayerPanelRules.ShapeKind.LINE) {
        RingMetrics.lineLengthMeters(ring)
    } else {
        RingMetrics.perimeterMeters(ring)
    }
    return MapLayerSpotInfo(kind, anchor, RingMetrics.areaMu(ring) to length)
}

/**
 * 跨图层点选命中：按导入序逐层 [SpotGeometryStore.hitTest]
 * （层内多命中取最小 MBR；点要素走屏幕容差 [pointToleranceMeters]）；
 * spotId 为空的要素不可选（记入 [TapHitResult.geoHitNoId] 后继续找下层）；
 * R5 可选开关关闭的层跳过（点选歧义治理，抽屉手选不受影响）。
 * 全程 IO 线程（原始环现场读），调用方负责计时观测。
 */
internal suspend fun hitTestSpot(
    vectorLayers: List<VectorSpotLayer>,
    layerPrefs: Map<String, com.example.xiaofucamera.data.spot.VectorLayerPrefs.Flags>,
    latitude: Double,
    longitude: Double,
    pointToleranceMeters: Double = 0.0,
    polygonToleranceMeters: Double = 0.0,
): TapHitResult = withContext(Dispatchers.IO) {
    var selected: Pair<VectorSpotLayer, Int>? = null
    var geoHitNoId: Pair<VectorSpotLayer, Int>? = null
    for (layer in vectorLayers) {
        // Bug B（v0.2.1 复验发现）：visible 关闭的层不参与点选——
        // 此前只挡 selectable，「看不见却能点到」违反地图软件惯例
        // （渲染守卫在 overlay 构建 992 行，点选守卫在此一一对应）
        val prefs = layerPrefs[layer.layerName]
        if (prefs?.selectable == false || prefs?.visible == false) continue
        // v0.2.1 面容差批复：PIP 失败后二级边界距离判定（zoom<10 守卫在 TapTolerance）
        val idx = layer.store.hitTest(
            latitude, longitude, pointToleranceMeters, polygonToleranceMeters
        )
        if (idx != null && layer.spotIds.getOrNull(idx) != null) {
            selected = layer to idx
            break
        }
        if (idx != null && geoHitNoId == null) geoHitNoId = layer to idx
    }
    TapHitResult(selected, geoHitNoId)
}

/**
 * 顶栏悬浮圆形按钮（v0.2.3 顶栏全屏化）：40dp 圆 + 半透明白底 + 深色图标。
 *
 * 视觉与 [MapToolButton] 所在的圆角容器同风格（白 92%），但它是**独立圆形**——
 * 因为地图顶栏透明后，返回 / 图层管理要单独浮在影像上，不能有整条工具栏占位。
 * 底色用 `Color.White` 而非主题 surface：地图页永远压在影像上，深浅主题都该是白色浮层
 * （与左侧定位组、右下相机组一致）。
 */
@Composable
private fun FloatingCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.92f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = Color(0xFF333333),
            modifier = Modifier.size(20.dp)
        )
    }
}

/** 地图工具组里的单个圆形按钮：40dp 触控区 + 20dp 图标，紧凑无间隔。 */@Composable
private fun MapToolButton(
    icon: ImageVector,
    contentDescription: String,
    tint: Color = Color(0xFF333333),
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
    }
}

/**
 * 照片标记详情对话框（v0.2.1 第 12 件批复 12-3）：图层面板点照片 →
 * 大图 + EXIF 信息（时间/经纬度/方位角）+ 两个动作——
 * 「查看照片」走既有 PhotoViewer 链路（箭头随之进填充态）；
 * 「定位拍摄点」平移地图至 EXIF GPS 坐标（zoom 18）并让该箭头填充。
 * 无定位照片「定位拍摄点」禁用（显式提示，不静默）。
 */
@Composable
private fun PhotoMarkDetailDialog(
    item: com.example.xiaofucamera.domain.model.PhotoMarkItem,
    onDismiss: () -> Unit,
    onViewPhoto: () -> Unit,
    onLocate: () -> Unit,
) {
    val located = item.latitude != null && item.longitude != null
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(item.name, style = MaterialTheme.typography.titleSmall, maxLines = 2)
        },
        text = {
            Column {
                coil.compose.AsyncImage(
                    model = java.io.File(item.path),
                    contentDescription = item.name,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .background(Color.Black)
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "拍摄时间：" + java.text.SimpleDateFormat(
                        "yyyy/MM/dd HH:mm:ss", Locale.CHINA
                    ).format(java.util.Date(item.capturedAt)),
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    if (located)
                        String.format(
                            Locale.CHINA, "拍摄点：%.6f, %.6f",
                            item.longitude!!, item.latitude!!
                        )
                    else "拍摄点：未定位（照片无 EXIF GPS）",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    (item.trueAzimuth ?: item.azimuth)?.let {
                        String.format(Locale.CHINA, "方位角：%.1f°（真北）", it)
                    }
                        ?: "方位角：无",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onLocate,
                enabled = located,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary
                )
            ) {
                Text("定位拍摄点")
            }
        },
        dismissButton = {
            TextButton(onClick = onViewPhoto) { Text("查看照片") }
        }
    )
}


/** R2：查询 SAF 文档显示名（导出后判断系统是否追加了 .json）。 */
private fun queryDisplayName(
    resolver: android.content.ContentResolver,
    uri: Uri
): String? = runCatching {
    resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull()
