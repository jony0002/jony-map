package com.example.xiaofucamera.presentation.viewmodel

import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.xiaofucamera.core.MapLayerColumnizer
import com.example.xiaofucamera.core.geometry.EditGeometry
import com.example.xiaofucamera.core.geometry.EditGeometryCode
import com.example.xiaofucamera.core.layer.AppendFeatureResult
import com.example.xiaofucamera.core.layer.MainDbAttrRules
import com.example.xiaofucamera.domain.model.MainDbAttrEditModel
import com.example.xiaofucamera.domain.model.MainDbLayerMeta
import com.example.xiaofucamera.core.MapSpotKey
import com.example.xiaofucamera.data.store.MainDbBridge
import com.example.xiaofucamera.data.store.MainDbFeatureEditor
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.core.layer.LayerDirectory
import com.example.xiaofucamera.core.layer.LayerRegistry
import com.example.xiaofucamera.data.layer.LayerCacheManager
import com.example.xiaofucamera.data.layer.ShpLayerAppender
import com.example.xiaofucamera.data.layer.ShpLayerDeleter
import com.example.xiaofucamera.core.layer.DeleteFeatureResult
import com.example.xiaofucamera.data.layer.ShpLayerStore
import com.example.xiaofucamera.core.MapLayerSpotRing
import com.example.xiaofucamera.core.PermissionManager
import com.example.xiaofucamera.core.LayerRemovalRules
import com.example.xiaofucamera.core.SpotGeometryResolver
import com.example.xiaofucamera.core.SpotPhotoDirectory
import com.example.xiaofucamera.core.ar.ArCalibrationAxis
import com.example.xiaofucamera.core.ar.ArCalibrationOffset
import com.example.xiaofucamera.core.ar.ArAnchor
import com.example.xiaofucamera.core.ar.ArAnchorHint
import com.example.xiaofucamera.core.ar.ArAnchorPolicy
import com.example.xiaofucamera.core.ar.ArOrigin
import com.example.xiaofucamera.core.ar.ArOriginCapture
import com.example.xiaofucamera.core.ar.ArOriginManager
import com.example.xiaofucamera.core.ar.ArOriginReadiness
import com.example.xiaofucamera.core.ar.OriginEditPolicy
import com.example.xiaofucamera.core.ar.ArOriginSource
import com.example.xiaofucamera.core.ar.ArOriginGate
import com.example.xiaofucamera.core.ar.ArOriginGateLog
import com.example.xiaofucamera.core.test.TestMark
import com.example.xiaofucamera.core.test.TestModeRecorder
import com.example.xiaofucamera.core.ar.ColdStartGate
import com.example.xiaofucamera.core.ar.ColdStartGuard
import com.example.xiaofucamera.core.ar.FixFingerprintGate
import com.example.xiaofucamera.core.ar.FixFingerprintTracker
import com.example.xiaofucamera.core.ar.FreezeThawGuard
import com.example.xiaofucamera.core.ar.OriginRejection
import com.example.xiaofucamera.core.ar.ThawCheck
import com.example.xiaofucamera.core.ar.AnchorFreshness
import com.example.xiaofucamera.core.ar.PositionLockMode
import com.example.xiaofucamera.core.ar.PositionLockPrefs
import com.example.xiaofucamera.core.ar.PositionHoldTracker
import com.example.xiaofucamera.core.ar.ArSpotShape
import com.example.xiaofucamera.core.ar.CalibrationSolution
import com.example.xiaofucamera.core.ar.RestoreReason
import com.example.xiaofucamera.core.isRenderableRing
import com.example.xiaofucamera.data.parser.dbf.DbfAttributeReader
import com.example.xiaofucamera.data.spot.SpotHitTester
import com.example.xiaofucamera.domain.model.ARLayerSettings
import com.example.xiaofucamera.domain.model.AppSettings
import com.example.xiaofucamera.domain.model.AutoSubfolderSettings
import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.FolderNode
import com.example.xiaofucamera.domain.model.GalleryViewMode
import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.GeocodeProvider
import com.example.xiaofucamera.domain.model.MapBaseLayer
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.Photo
import com.example.xiaofucamera.domain.model.PhotoExif
import com.example.xiaofucamera.domain.model.PhotoNamingRule
import com.example.xiaofucamera.domain.model.PhotoSortOrder
import com.example.xiaofucamera.domain.model.SelectedFolderPath
import com.example.xiaofucamera.domain.model.SelectedSpot
import com.example.xiaofucamera.domain.model.Spot
import com.example.xiaofucamera.domain.model.SpotFolderNaming
import com.example.xiaofucamera.domain.model.SpotHitCandidate
import com.example.xiaofucamera.domain.model.SpotPack
import com.example.xiaofucamera.domain.model.SpotPhotoNaming
import com.example.xiaofucamera.domain.model.VectorSpotLayer
import com.example.xiaofucamera.domain.model.WatermarkSettings
import com.example.xiaofucamera.domain.repository.GallerySettingsRepository
import com.example.xiaofucamera.domain.repository.GeocodingRepository
import com.example.xiaofucamera.domain.repository.LocationRepository
import com.example.xiaofucamera.domain.repository.MapLayerRepository
import com.example.xiaofucamera.domain.repository.SettingsRepository
import com.example.xiaofucamera.domain.repository.SpotRepository
import com.example.xiaofucamera.domain.usecase.LoadPhotosUseCase
import com.example.xiaofucamera.domain.usecase.ManageFolderUseCase
import com.example.xiaofucamera.domain.usecase.ManagePhotoUseCase
import com.example.xiaofucamera.domain.usecase.ReadExifUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import android.widget.Toast
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@HiltViewModel
class AppViewModel @Inject constructor(
    /** 权限判定与清单的唯一来源；由 AppNavHost 传给相机页 / 地图页 */
    val permissionManager: PermissionManager,
    // v0.2.1 批复工件：归档目录创建失败的节流 Toast 需要应用级 context
    @dagger.hilt.android.qualifiers.ApplicationContext private val appContext: android.content.Context,
    private val loadPhotosUseCase: LoadPhotosUseCase,
    private val manageFolderUseCase: ManageFolderUseCase,
    private val managePhotoUseCase: ManagePhotoUseCase,
    private val readExifUseCase: ReadExifUseCase,
    private val settingsRepository: SettingsRepository,
    private val gallerySettingsRepository: GallerySettingsRepository,
    private val mapLayerRepository: MapLayerRepository,
    private val geocodingRepository: GeocodingRepository,
    private val spotRepository: SpotRepository,
    /** SHP 直读图层导入清单（v0.2 持久化：重启后按清单重解析恢复） */
    private val vectorLayerManifest: com.example.xiaofucamera.data.spot.VectorLayerManifest,
    /** 矢量图层显示/可选偏好（v0.2 R5） */
    private val vectorLayerPrefs: com.example.xiaofucamera.data.spot.VectorLayerPrefs,
    /** 图斑 ID 字段按图层名记忆（v0.2 R3，与导入流程同一份存储） */
    private val spotIdFieldMemory: com.example.xiaofucamera.data.spot.SpotIdFieldMemory,
    /** 图斑列表距离排序用的实时定位（同一单例，引用计数由各页面管理） */
    val locationRepository: LocationRepository,
    /** 照片标记层（v0.2.1 第 12 件）：磁盘扫描 + EXIF 增量索引 + 分组 */
    private val photoMarkRepository: com.example.xiaofucamera.data.photomark.PhotoMarkRepository,
    /** 照片标记层按图层偏好（v0.2.2 子项②：每层「加载照片 / 地图显示」两开关） */
    private val photoMarkLayerPrefs: com.example.xiaofucamera.data.photomark.PhotoMarkLayerPrefs,
    /** v0.2.3 批复（hwbk 方案 B）：华为原图备份的扫描与显式删除（删照片不再连带删备份） */
    private val hwbkBackupStore: com.example.xiaofucamera.data.repository.HwbkBackupStore,
    /**
     * AR 朝向校准偏移的持久化（D2 补全批）。
     *
     * 只存朝向轴——它是设备级系统偏差，跨会话可复用；高度轴是地块高差，仍只在会话内。
     * 见 [com.example.xiaofucamera.core.ar.HeadingCalibrationPrefs]。
     */
    private val headingCalibrationPrefs: com.example.xiaofucamera.core.ar.HeadingCalibrationPrefs,
) : ViewModel() {

    val settings: StateFlow<AppSettings> = settingsRepository.getSettingsFlow()
    val folders: StateFlow<List<FolderNode>> = manageFolderUseCase.getFoldersFlow()
    val gallerySortOrder: StateFlow<PhotoSortOrder> = gallerySettingsRepository.getSortOrderFlow()
    val galleryViewMode: StateFlow<GalleryViewMode> = gallerySettingsRepository.getViewModeFlow()

    private val _photos = MutableStateFlow<List<Photo>>(emptyList())
    val photos: StateFlow<List<Photo>> = _photos.asStateFlow()

    private val _selectedFolderPath = MutableStateFlow(SelectedFolderPath())
    val selectedFolderPath: StateFlow<SelectedFolderPath> = _selectedFolderPath.asStateFlow()

    /**
     * 收尾批次第 3 件：文件夹选择是否来自用户显式手选（抽屉「确定选择」）。
     * 图斑接线（selectSpot/selectVectorSpot）置 false——spot==null 时该标志
     * 是「残留图斑目录」与「合法手选目录」的区分依据（跨会话失步根治）。
     */
    private val _selectedFolderManual = MutableStateFlow(false)

    private val _pendingSelectFolderId = MutableStateFlow<String?>(null)
    val pendingSelectFolderId: StateFlow<String?> = _pendingSelectFolderId.asStateFlow()

    /**
     * v0.2.1 第 10 件：地图页「拍照」→ 相机页预览确认的图斑上下文。
     * 地图页跳相机页前记录 spotId；相机页顶部显示确认横幅，拍完自动返回地图
     * 并消费置空。用户未拍直接返回时由相机页 onDispose 兜底清空（防残留横幅）。
     * null = 普通进相机页，无图斑上下文。
     */
    private val _pendingSpotCapture = MutableStateFlow<String?>(null)
    val pendingSpotCapture: StateFlow<String?> = _pendingSpotCapture.asStateFlow()

    /** 记录待拍摄图斑（地图页跳相机页前调用；null 同清空）。 */
    fun setPendingSpotCapture(spotId: String?) {
        _pendingSpotCapture.value = spotId
    }

    /** 消费待拍摄图斑（拍完自动返回前调用）。 */
    fun consumePendingSpotCapture() {
        _pendingSpotCapture.value = null
    }

    private val _mapLayers = MutableStateFlow<List<MapLayer>>(emptyList())
    val mapLayers: StateFlow<List<MapLayer>> = _mapLayers.asStateFlow()

    /** 块2a-1：SHP 图层文件存储（d012：dataRoot 走 ShpDataRoot 双轨，A11+ 无 MANAGE 落私有 layers/）。 */
    private val shpLayerStore: ShpLayerStore
        get() = ShpLayerStore(com.example.xiaofucamera.core.layer.ShpDataRoot.from(appContext))

    /**
     * 块2a-2：图层缓存编排器（`cacheDir/layers/layers.db` 派生缓存 + 坏库回退 + 纯文件扫描兜底）。
     * 文件是真相；缓存只加速，任何失败都回退 [ShpLayerStore.scan]。
     */
    private fun layerCacheManager(): LayerCacheManager {
        // d012：dataRoot 走 ShpDataRoot 双轨（A11+ 无 MANAGE 落私有 layers/）
        val dataRoot = com.example.xiaofucamera.core.layer.ShpDataRoot.from(appContext)
        val cacheRoot = LayerDirectory.cacheLayersRoot(appContext.cacheDir)
        return LayerCacheManager(dataRoot, cacheRoot, ShpLayerStore(dataRoot))
    }

    /**
     * r56b：图层文件是否回退写 v1（默认 false = 写 v2 列式）。
     *
     * 状态在设置页可见可切，持久化在 [MapLayerFormatPrefs]；仓储每次保存现读，
     * 所以切换后**下一次保存**即生效，不需要重启。
     */
    private val _mapLayerWriteFormatV1 = MutableStateFlow(
        com.example.xiaofucamera.data.persistence.MapLayerFormatPrefs.isV1(appContext)
    )
    val mapLayerWriteFormatV1: StateFlow<Boolean> = _mapLayerWriteFormatV1.asStateFlow()

    fun setMapLayerWriteFormatV1(v1: Boolean) {
        com.example.xiaofucamera.data.persistence.MapLayerFormatPrefs.setV1(appContext, v1)
        _mapLayerWriteFormatV1.value = v1
        android.util.Log.i(
            "XC_MapLayer",
            "图层文件格式开关 → ${if (v1) "v1（回退）" else "v2（默认）"}，下次保存生效"
        )
    }

    /**
     * r56c：分桶渲染开关（默认 true）。
     *
     * 关掉 = 回到 r55 的逐要素绘制：慢（1 万要素 840ms/帧），但一定与 r55 逐像素一致。
     * 现场发现"图斑画错/线连错"时先关它，再报障——这样能立刻区分
     * "分桶引入的缺陷" 与 "数据/符号本身的问题"。
     */
    private val _mapRenderBuckets = MutableStateFlow(
        com.example.xiaofucamera.data.persistence.MapRenderPrefs.isBucketsEnabled(appContext)
    )
    val mapRenderBuckets: StateFlow<Boolean> = _mapRenderBuckets.asStateFlow()

    fun setMapRenderBuckets(enabled: Boolean) {
        com.example.xiaofucamera.data.persistence.MapRenderPrefs.setBucketsEnabled(appContext, enabled)
        _mapRenderBuckets.value = enabled
        android.util.Log.i(
            "XC_Render",
            "分桶渲染开关 → ${if (enabled) "开（合并桶）" else "关（逐要素，r55 行为）"}"
        )
    }

    /**
     * 主库导入 flag（1.1.0 主库阶段 1，拍板 §2.26：**默认关闭**，仅实验入口开启；
     * 关 flag 即回纯 SHP 双轨，真机验证通过再议默认开）。
     */
    private val _mainDbImportFlag = MutableStateFlow(
        com.example.xiaofucamera.data.store.MainDbBridge.flagEnabled(appContext)
    )
    val mainDbImportFlag: StateFlow<Boolean> = _mainDbImportFlag.asStateFlow()

    fun setMainDbImportFlag(enabled: Boolean) {
        com.example.xiaofucamera.data.store.MainDbBridge.setFlag(appContext, enabled)
        _mainDbImportFlag.value = enabled
    }

    /**
     * SHP → 主库导入（实验入口，flag 开时暴露；[ShpImporter] 分批事务/续传/汇总 audit）。
     * 源经 SAF 复制到临时目录（[SafShpCopier] 复用），导入后删除临时副本——
     * "源 SHP 不复制进工程目录"拍板口径：工程目录只见 `<工程名>.db`。
     */
    fun importShpToMainDb(
        treeUri: Uri,
        shpDisplayName: String,
        displayName: String,
        idField: String?,
        onDone: (com.example.xiaofucamera.data.store.MainDbBridge.ImportOutcome) -> Unit,
        onError: (String) -> Unit,
    ) {
        viewModelScope.launch {
            vectorWorkMutex.withLock {
                _vectorWorkBusy.update { true }
                try {
                    val outcome = withContext(Dispatchers.IO) {
                        val tmpDir = File(appContext.cacheDir, "maindb_import_${System.currentTimeMillis()}")
                        runCatching { tmpDir.mkdirs() }
                        try {
                            val copied = com.example.xiaofucamera.data.parser.shp.SafShpCopier.copyShpSet(
                                appContext, treeUri, shpDisplayName, tmpDir
                            ) { _, _ -> }
                            com.example.xiaofucamera.data.store.MainDbBridge.importShpToMainDb(
                                appContext, copied.shpFile, displayName, idField
                            )
                        } finally {
                            tmpDir.deleteRecursively()
                        }
                    }
                    android.util.Log.i(
                        com.example.xiaofucamera.data.store.MainDbBridge.TAG,
                        "主库导入完成「$displayName」：${outcome.importedCount} 要素"
                    )
                    onDone(outcome)
                } catch (failure: Exception) {
                    reportFailure("importShpToMainDb", failure)
                    onError(failure.message ?: "主库导入失败")
                } finally {
                    _vectorWorkBusy.update { false }
                }
            }
        }
    }

    /**
     * SHP 文件（本地路径）→ 主库导入。MapScreen SAF 拷贝链已有暂存副本
     * （SafShpCopier 落 staging，shp/dbf 同目录），直接入桥不二次拷贝；
     * 暂存目录由调用方在 onDone/onError 里清理。成功后重载图层（主库层进渲染链）。
     */
    fun importShpFileToMainDb(
        shpFile: File,
        displayName: String,
        idField: String?,
        onDone: (com.example.xiaofucamera.data.store.MainDbBridge.ImportOutcome) -> Unit,
        onError: (String) -> Unit,
    ) {
        viewModelScope.launch {
            vectorWorkMutex.withLock {
                _vectorWorkBusy.update { true }
                try {
                    val outcome = withContext(Dispatchers.IO) {
                        com.example.xiaofucamera.data.store.MainDbBridge.importShpToMainDb(
                            appContext, shpFile, displayName, idField
                        )
                    }
                    android.util.Log.i(
                        com.example.xiaofucamera.data.store.MainDbBridge.TAG,
                        "主库导入完成「$displayName」：${outcome.importedCount} 要素"
                    )
                    // 主库层只在 loadMapLayers 挂接（库即真相），导入成功后重载进渲染链。
                    loadMapLayers()
                    onDone(outcome)
                } catch (failure: Exception) {
                    reportFailure("importShpFileToMainDb", failure)
                    onError(failure.message ?: "主库导入失败")
                } finally {
                    _vectorWorkBusy.update { false }
                }
            }
        }
    }

    /**
     * 主库导出（12-23 拍板 MapZone 式）：图层多选 + 格式 db/SHP/KML + 文件名 → `JonyMap/export/`。
     * 成功回调带文件清单（文件名拼给现场看）；失败消息可直接 Toast。
     */
    fun exportMainDbLayers(
        layerNames: List<String>?,
        format: String,
        fileName: String,
        attachPhotos: Boolean,
        onDone: (com.example.xiaofucamera.data.store.MainDbBridge.ExportResult) -> Unit,
        onError: (String) -> Unit,
    ) {
        viewModelScope.launch {
            vectorWorkMutex.withLock {
                try {
                    val result = withContext(Dispatchers.IO) {
                        com.example.xiaofucamera.data.store.MainDbBridge.exportLayers(
                            appContext, layerNames, format, fileName, attachPhotos,
                        )
                    }
                    android.util.Log.i(
                        com.example.xiaofucamera.data.store.MainDbBridge.TAG,
                        "主库导出完成 format=$format name=$fileName：${result.files.joinToString { it.name }}"
                    )
                    onDone(result)
                } catch (failure: Exception) {
                    reportFailure("exportMainDbLayers", failure)
                    onError(failure.message ?: "主库导出失败")
                }
            }
        }
    }

    private val _currentPhotoIndex = MutableStateFlow(-1)
    val currentPhotoIndex: StateFlow<Int> = _currentPhotoIndex.asStateFlow()

    private val _currentPhotoExif = MutableStateFlow<PhotoExif?>(null)
    val currentPhotoExif: StateFlow<PhotoExif?> = _currentPhotoExif.asStateFlow()

    private val _latestPhotoUri = MutableStateFlow<Uri?>(null)
    val latestPhotoUri: StateFlow<Uri?> = _latestPhotoUri.asStateFlow()

    /** 已导入的图斑任务包（spotpack，契约见 docs/spotpack_contract_v1.md）。 */
    val spotPacks: StateFlow<List<SpotPack>> = spotRepository.packs

    /** 已导入的 SHP 直读矢量图层（v0.2）。 */
    val vectorLayers: StateFlow<List<VectorSpotLayer>> = spotRepository.vectorLayers

    /** 矢量图层显示/可选偏好（v0.2 R5；key = layerName）。 */
    val vectorLayerFlags: StateFlow<Map<String, com.example.xiaofucamera.data.spot.VectorLayerPrefs.Flags>> =
        vectorLayerPrefs.flags

    /**
     * 图层重活进行中（v0.2 R3 并发护栏）：恢复重解析 / 换字段重建。
     * 期间图斑列表交互被 UI 层冻结、地图点选被跳过——根治
     * 「后台重解析与前台滚动并发挤爆 192M Java 堆」的 OOM（M7 已知问题 1）。
     */
    private val _vectorWorkBusy = MutableStateFlow(false)
    val vectorWorkBusy: StateFlow<Boolean> = _vectorWorkBusy.asStateFlow()

    /** 串行化图层重活（恢复逐层与换字段重建绝不并发）。 */
    private val vectorWorkMutex = kotlinx.coroutines.sync.Mutex()

    private val _selectedSpot = MutableStateFlow<SelectedSpot?>(null)
    val selectedSpot: StateFlow<SelectedSpot?> = _selectedSpot.asStateFlow()

    /**
     * AR 现场微调偏移（v0.2.4 批复三；12-05 D2 补全批改为**朝向持久化**）。
     *
     * 两个轴的生命周期**刻意不同**：
     *
     * | 轴 | 生命周期 | 理由 |
     * |---|---|---|
     * | 朝向 | **持久化**（[headingCalibrationPrefs]） | 里面含设备级系统偏差（罗盘本身偏、安装角标错），同一台机器到哪都偏同样多，重启就丢等于每次开机都要重走 40 秒 |
     * | 高度 | 仅会话内 | 是"地块与站位高差"，换块地必变，存下来只会在下一场变成新的错误 |
     *
     * 朝向值在构造期从 [headingCalibrationPrefs] 读入，因此重启/进程回收后自动带上；
     * 角标上的「归零」会同时清掉持久化值（见 [resetArCalibration]）。
     *
     * ### 12-05 五任务裁定：恢复要过"场地作用域"四道门槛
     *
     * 现场实证同一台设备在原处解出 +1.5°、钢桥上解出 +13.5° —— 说明持久化的这个数
     * **主要是环境属性，不是设备常量**。所以构造期**不再无脑套用**：
     * 先按 [CalibrationRestorePolicy]（时长 ≤12h / 距离 ≤200m / 磁档位 ≥中 / 当前有定位）
     * 判定，通过才写进管线；不通过则**只预填**（[pendingRestoreDeg]），
     * 等首个定位到达后自动复判一次，仍不通过就等用户点「沿用」。
     *
     * 构造期拿不到定位（`locationRepository.location.value` 必为 null），所以这里
     * 初始值一定是 0，判定推迟到 [restoreCalibrationWhenLocated]。
     */
    private val _arCalibration = MutableStateFlow(ArCalibrationOffset())
    val arCalibration: StateFlow<ArCalibrationOffset> =
        _arCalibration.asStateFlow()

    // ---- 任务 7：世界原点 + 锚点 + 位置锁定模式 ----

    /**
     * 世界原点管理器（7.1）。
     *
     * 形状照搬 gisar `IUserLocationManager` 三件套；**`updateOriginLocation` 是唯一写入口**
     * （见 [ArOriginManager] 类注释）。界面只能通过本 VM 的 [setArOriginHere] /
     * [clearArOrigin] 两个动作间接触发，不允许别处直接改原点。
     */
    private val originManager = ArOriginManager()

    /**
     * 世界原点持久化（任务 1.2，12-07 桥上实测后新增）。
     *
     * 之前 `ArOriginManager` 纯内存：进程一死原点就没，重开只能重采，
     * 而桥上重采恰恰会卡 30% 死锁（芯片解算粘滞）。用户裁定"重启默认沿用、手动可重设"。
     */
    private val originPrefs = com.example.xiaofucamera.core.ar.ArOriginPrefs(appContext)

    /** 当前原点；`null` = 未设定 → 新链路不启用（行为等同 v0.2.8）。 */
    val arOrigin: StateFlow<ArOrigin?> = originManager.origin

    /**
     * 本次启动的原点是否**沿用上次持久化值**（不是本次新采）。
     *
     * 界面据此显示「沿用上次原点」——现场必须能分辨"这个基准是刚定的"还是"昨天那个"，
     * 否则跨场地作业时会以为基准是新的。
     */
    private val _arOriginRestored = MutableStateFlow(false)
    val arOriginRestored: StateFlow<Boolean> = _arOriginRestored.asStateFlow()

    /** 静止自动采集原点（10~20 秒均值）。 */
    private val originCapture = ArOriginCapture()

    /**
     * 位置保持检测（v0.3.5）。
     *
     * 芯片进入位置保持后坐标不再更新、多普勒跟着冻住（冻的是最后一次真实运动的值），
     * 于是"人站着没动"与"速度门说在走"同时成立——12-07 下午现场 16 次设原点被拒，
     * 全是因为这个（16:32:23~16:33:43 共 81 秒坐标逐位不变，speed 恒 0.438）。
     *
     * 由 [feedArOriginCapture] 每帧喂一次（**必须在"已有原点就早退"之前**，
     * 否则设过原点之后这个状态永远不更新），[setArOriginHere] 读它决定是否跳过速度门。
     */
    private val positionHoldTracker = PositionHoldTracker()

    /**
     * 冷启动判据的输入跟踪器（v0.3.8，12-08 裁定 1）。
     *
     * 数两件事：`speed == 0.000` 连续了几帧、本进程有没有见过新鲜解。
     * 由 1s 定时器喂（与 [positionHoldTracker] 同一处、同一条理由），
     * 判定本身仍在 [ArOriginGate] 里——本类只提供输入。
     */
    private val coldStartGuard = ColdStartGuard()

    /**
     * 四元组指纹跟踪器（v0.3.9，替代已判死的解龄检查）。
     *
     * 数"连续几帧 `(lon, lat, acc, speed)` 逐位全同"。由 1s 定时器喂，与
     * [positionHoldTracker] / [coldStartGuard] 同一处、同一条理由（回调会被去重吞掉）。
     *
     * ⛔ **只喂、不参与显示判定**：该判据是一次性的（只拒首帧），若进状态行会被
     * 每秒重算把额度吃掉。见 [FixFingerprintGate] 类注释。
     */
    private val fixFingerprintTracker = FixFingerprintTracker()

    /**
     * 冻结/解冻跟踪器（v0.3.9）：记住位置保持期最后一帧，供"解冻首解校验"用。
     *
     * 拦的是"冻结 22 秒后第一帧跳到 26.59m 外"那一类（12-08 15:19:13 实测），
     * 见 [ThawCheck]。同样只喂、只服务点击路径。
     */
    private val freezeThawGuard = FreezeThawGuard()

    /** 采集进度 0~1（界面进度条用）。 */
    private val _arOriginProgress = MutableStateFlow(0.0)
    val arOriginProgress: StateFlow<Double> = _arOriginProgress.asStateFlow()

    // ---- V1.5-004（12-15 R30 拍板）：会话门 + 站定采集 + 屏上三档 ----

    /**
     * 原点门**单一会话**（P0-2 §4.3）：新解史 + 保持期 + 渲染守卫，由本 VM 唯一持有，
     * `ArSpotOverlay` 只读同一份结论（防"两裁判"）。
     * 会话级 = 切页/组合重建不丢（R24 收口）；进程重启即清空。
     */
    val gateSession = com.example.xiaofucamera.core.ar.OriginGateSession()

    /**
     * 站定采集原点采样器（P0-2 子项 B）。
     * 唯一入口 = 点击「原点」过门（红态先二次确认）→ [setArOriginHere] 启动；
     * 新解由 [feedArOriginCapture] 喂入，达标写**分量中位数**（Q2：MANUAL+sampleCount）。
     */
    private val originSampler = com.example.xiaofucamera.core.ar.StationaryOriginSampler()

    /** 站定采集的连续坏精度帧数（ACC>5m 连续 3 帧 → 整段作废，§4.2 ⑥ 不放宽）。 */
    private var samplerBadAccStreak = 0

    /** 站定采集中给屏上的进度提示（null = 不在采集中）。 */
    private val _originStationaryHint = MutableStateFlow<String?>(null)
    val originStationaryHint: StateFlow<String?> = _originStationaryHint.asStateFlow()

    /**
     * 低精度原点**待确认**（P0-2，Q4）：60s 最长等待到点、acc ≤15m、样本 ≥3 时置位，
     * UI 弹确认框；用户点「仍要设」→ [confirmLowPrecisionOrigin] 写入（`lowPrecision=true`）；
     * 点「取消」→ [cancelLowPrecisionOrigin] 丢弃。**⛔ 禁止静默放行**。
     */
    private val _pendingLowPrecisionOrigin =
        MutableStateFlow<com.example.xiaofucamera.core.ar.StationaryOriginSampler.Result.ConfirmLowPrecision?>(
            null
        )
    val pendingLowPrecisionOrigin: StateFlow<com.example.xiaofucamera.core.ar.StationaryOriginSampler.Result.ConfirmLowPrecision?> =
        _pendingLowPrecisionOrigin.asStateFlow()

    /** 屏上不确定度三档阈值（P0-3；初值 3/8/30s，现场可调，终值等桥上 RTK 对比数据校准锁定）。 */
    private val displayThresholdsPrefs =
        com.example.xiaofucamera.core.ar.DisplayThresholdsPrefs(appContext)
    val displayThresholds: StateFlow<com.example.xiaofucamera.core.ar.DisplayThresholds> =
        displayThresholdsPrefs.thresholds

    fun setDisplayThresholds(t: com.example.xiaofucamera.core.ar.DisplayThresholds) =
        displayThresholdsPrefs.set(t)

    fun resetDisplayThresholds() = displayThresholdsPrefs.reset()

    /**
     * 「现在这一帧能不能当原点」的唯一结论（v0.3.6）。
     *
     * 界面只信这一个值：它由 [ArOriginGate] 算出，与 [setArOriginHere] 共用同一个
     * [readinessFor]，所以"界面说能设"和"点了真的设上"不可能不一致。
     * 进度条（[arOriginProgress]）从此**只做展示**，不再参与"能不能设"。
     */
    private val _arOriginReadiness = MutableStateFlow(ArOriginReadiness())
    val arOriginReadiness: StateFlow<ArOriginReadiness> = _arOriginReadiness.asStateFlow()

    /** 手动锚点（7.3）；`null` = 没有。**只能由"对齐"动作创建，不被 GPS 帧改写**。 */
    private val _arAnchor = MutableStateFlow<ArAnchor?>(null)
    val arAnchor: StateFlow<ArAnchor?> = _arAnchor.asStateFlow()

    /** 锚点新鲜度（7.3：> 100m 或 > 30min 提示重新对齐）。 */
    private val _arAnchorFreshness = MutableStateFlow(AnchorFreshness.NONE)
    val arAnchorFreshness: StateFlow<AnchorFreshness> = _arAnchorFreshness.asStateFlow()

    /** 位置锁定模式（7.4「锁线」开关），跨启动保持。 */
    private val positionLockPrefs = PositionLockPrefs(appContext)
    val positionLockMode: StateFlow<PositionLockMode> = positionLockPrefs.mode

    /** 校准偏移的**写入时刻**（7.0 日志要求：偏移何时被写入必须可追）。 */
    private val _arCalibrationStampMillis = MutableStateFlow(0L)
    val arCalibrationStampMillis: StateFlow<Long> = _arCalibrationStampMillis.asStateFlow()

    /** 待确认的恢复值（度）；`0.0` = 没有待确认项（也是默认的"未校准"）。 */
    private val _pendingRestoreDeg = MutableStateFlow(0.0)
    val pendingRestoreDeg: StateFlow<Double> = _pendingRestoreDeg.asStateFlow()

    /** 待确认的理由；`null` = 没有待确认项。 */
    private val _pendingRestoreReason = MutableStateFlow<RestoreReason?>(null)
    val pendingRestoreReason: StateFlow<RestoreReason?> = _pendingRestoreReason.asStateFlow()

    /**
     * 朝向来源模式（D2.5 任务 2）：磁力计 / 无磁陀螺。
     *
     * 持久化在独立 prefs（[com.example.xiaofucamera.core.ar.HeadingModePrefs]），
     * 与"值"分开存——归零不该顺手把模式也清掉。
     */
    private val headingModePrefs =
        com.example.xiaofucamera.core.ar.HeadingModePrefs(appContext)
    val headingMode: StateFlow<com.example.xiaofucamera.core.ar.HeadingMode> =
        headingModePrefs.mode

    /**
     * 无磁模式是否已完成初始对齐（镜像自 `GameRotationSource`，供角标显示）。
     *
     * 无磁模式的补偿**不跨启动恢复**：陀螺零点每次启动都变，上一场的偏移套到
     * 新零点上就是随机偏差（见 [restoreCalibrationWhenLocated]）。
     */
    private val _gyroAligned = MutableStateFlow(
        com.example.xiaofucamera.core.GameRotationSource.aligned
    )
    val gyroAligned: StateFlow<Boolean> = _gyroAligned.asStateFlow()

    /**
     * 本机是否支持无磁模式（是否有 `TYPE_GAME_ROTATION_VECTOR`）。
     *
     * `false` 时 [setHeadingMode] 拒绝切到无磁、角标显式提示"精度受限"——
     * 不做静默降级：现场看到"切了没反应"会怀疑按钮坏了，而不是设备不行。
     */
    val gyroSupported: Boolean = com.example.xiaofucamera.core.GameRotationSource
        .isSupported(appContext)

    /**
     * 3D 桥面基准点（v0.2.6 / P0-2）：`null` = 未标定，3D 线跟随相机高程。
     *
     * 两种口径的取舍见 [com.example.xiaofucamera.core.ar.BridgeDatum] 类注释：
     * - 未标定（默认）：相对高差 = `z − 机高`，**与 GPS 高程无关**，站着看最稳；
     * - 已标定：绝对高程 = `基准 + z`，可跨启动对位，但相机 GPS 高程噪声会进画面。
     *
     * 存下来的意义：不存的话每次启动都要重标一次，而每次重标都吃一次 GPS 高程噪声，
     * 同一个桥每次启动线高都不一样，现场会判成"3D 管线坏了"。
     */
    private val bridgeDatumPrefs =
        com.example.xiaofucamera.core.ar.BridgeDatumPrefs(appContext)
    val bridgeDatum: StateFlow<com.example.xiaofucamera.core.ar.BridgeDatum?> =
        bridgeDatumPrefs.datum

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _isLoadingPhotos = MutableStateFlow(false)
    val isLoadingPhotos: StateFlow<Boolean> = _isLoadingPhotos.asStateFlow()

    private var hasRestoredFolderSelection = false
    private val json = Json { ignoreUnknownKeys = true }

    // ---- v0.2.1 第 12 件：照片标记层（磁盘扫描 + EXIF 定位 + 分组） ----
    // 注意：必须声明在 init 块之前——init 内 refreshPhotoMarks() 构造期即读
    // _photoMarkBusy，Kotlin 属性按声明顺序初始化，放后面会 NPE（真机 Mate 20 Pro 实测）。

    private val _photoMarkGroups = MutableStateFlow<List<com.example.xiaofucamera.domain.model.PhotoMarkGroup>>(emptyList())
    /** 分组列表（图斑组 → 直接拍照 → 未定位）；空列表 = 尚未扫描或无照片。 */
    val photoMarkGroups: StateFlow<List<com.example.xiaofucamera.domain.model.PhotoMarkGroup>> =
        _photoMarkGroups.asStateFlow()

    private val _photoMarkBusy = MutableStateFlow(false)
    /** 扫描进行中（首次全量或增量补 EXIF）；图层面板据此显示进度。 */
    val photoMarkBusy: StateFlow<Boolean> = _photoMarkBusy.asStateFlow()

    /**
     * 照片标记扫描单飞标志（判断与置位同一操作，见 [refreshPhotoMarks]）。
     *
     * ⚠️ 与 [_photoMarkBusy] 同理，**必须声明在 init 块之前**：init 内会调
     * refreshPhotoMarks()，构造期就要读这个字段。r32 把它放在 init 之后 →
     * 属性尚未初始化即为 null → 启动 NPE 闪退（`compareAndSet` on null）。
     */
    private val photoMarkScanning = java.util.concurrent.atomic.AtomicBoolean(false)

    /** 扫描期间又有刷新请求 → 本轮结束后补扫一次（r28「新照片必须出现」的落地）。 */
    private val photoMarkRescanWanted = java.util.concurrent.atomic.AtomicBoolean(false)

    /**
     * 照片标记层按图层偏好（v0.2.2 子项②）：key = PhotoMarkGroup.name（归档一级目录名，
     * 可能含扩展名/点号）；直接拍照组不落键（常驻）。
     */
    val photoMarkLayerFlags:
        StateFlow<Map<String, com.example.xiaofucamera.data.photomark.PhotoMarkLayerKeys.Flags>> =
        photoMarkLayerPrefs.flags

    init {
        syncFolders()
        loadLatestPhoto()
        observeFolderRestoration()
        loadMapLayers()
        restoreSpotSelection()
        restoreVectorLayers()
        refreshPhotoMarks() // v0.2.1 第 12 件：启动即建索引（增量，缓存命中时零 EXIF 读）
        restoreCalibrationWhenLocated()
        restoreArOrigin()
        // 无磁对齐状态镜像：GameRotationSource 是唯一真源，这里只做 UI 订阅
        viewModelScope.launch {
            com.example.xiaofucamera.core.GameRotationSource.headingOffsetDeg.collect {
                _gyroAligned.value = it != null
            }
        }
        // v0.3.4：采集进度改**定时器驱动**。
        // 原实现只在 `feedArOriginCapture`（新定位回调）里求值，芯片进入位置保持后
        // 回调不来 → 进度永远停在最后一次求值（桥上实测卡 30% 五分钟）。
        // 这里 1s 一跳，既推进进度、也负责卡死降级出口。
        viewModelScope.launch {
            while (true) {
                delay(1_000L)
                tickArOriginCapture()
            }
        }
    }

    fun loadPhotos() {
        viewModelScope.launch {
            _isLoadingPhotos.update { true }
            runCatching { loadPhotosUseCase() }
                .onSuccess { loaded -> _photos.update { loaded } }
                .onFailure { failure -> reportFailure("loadPhotos", failure) }
            _isLoadingPhotos.update { false }
        }
        // v0.2.1 第 12 件：照片标记层索引增量刷新（新拍/删除照片走增量失效，
        // 只有新文件或变更文件重读 EXIF，杜绝全量重扫——批复 12-2）
        refreshPhotoMarks()
    }

    /**
     * 增量重扫照片标记索引（并发触发合并为一次，结果共享）。
     *
     * **r28 批复②口径**：**整盘重扫**（枚举归档根下全部图层目录与文件），
     * 且**不按「加载照片」开关跳过任何目录**。被真机证伪的旧优化正好制造了
     * r27 的 bug：
     * 1. 旧默认「浅扫」只列举 0/1 段文件，`{图层}/{图斑}/x.jpg` 这类两层深
     *    照片不进结果，下拉里那些图层没有照片可数；
     * 2. 旧实现把「未加载」的层整棵目录跳过（skipLayers）——单选加载会把其余
     *    层写成未加载，于是它们的目录再也不被列举，**永久从下拉里消失**；
     * 3. 消费侧曾用 `applyLoadFlags` 把未加载层收敛成空壳，照片数归零后被
     *    下拉按「只列有照片的层」过滤掉。
     *
     * 现在：磁盘列举每次全量（面板打开 / 展开组 / 拍照落盘 / 手动刷新都走这里），
     * **不做结果缓存**；`PhotoMarkIndexStore` 仅作逐文件 EXIF 备忘（新增或
     * size/mtime 变化的文件必重读），不会让新目录、新照片看不见。
     * 「加载照片」开关只影响展示与地图箭头（[PhotoMarkLayerRules.isMapVisible]）。
     *
     * 质检 B 批次：扫描范围形参（Shallow/Layer/Full）与 skipLayers 已删除——
     * 唯一调用口径就是整盘，留着只会再次误导。见 [PhotoMarkScanner.collectImageFiles]。
     *
     * 第二轮质检 CONC-1（v0.2.3 批复）：单飞护栏改为**原子量 + 尾随补扫**。
     * 旧实现是 `if (busy) return` + 协程内 `busy = true`，两个毛病：
     * 1. 进行中的请求被**丢弃**（不是合并）——首次全量读 EXIF 十几秒的窗口里新拍的
     *    照片、新加的图层目录，这次刷新看不见，违背 r28「展开即可见」；
     * 2. 检查在 launch 外、置位在内，两次快速调用都能通过检查（靠 Main.immediate
     *    侥幸只跑一个，属未定义行为）。
     * 现在：`compareAndSet` 判断与置位同一操作；进行中再来的请求记一笔
     * （[photoMarkRescanWanted]），本轮结束后在同一个协程里**补扫一次**——
     * 请求不丢，并发请求被合并（不会 N 次排队）。
     */
    fun refreshPhotoMarks() {
        if (!photoMarkScanning.compareAndSet(false, true)) {
            // 正在扫：记一笔待补扫，避免「扫描期间新拍的照片永远不出现」
            photoMarkRescanWanted.set(true)
            return
        }
        _photoMarkBusy.value = true
        viewModelScope.launch {
            try {
                do {
                    photoMarkRescanWanted.set(false)
                    runCatching { photoMarkRepository.refresh() }
                        .onSuccess { groups ->
                            if (groups != null) {
                                // 空壳层过滤：只有真实矢量图层/任务包才有展开入口
                                // （防止用户手选普通文件夹被误当图层组）
                                val known = (spotPacks.value.map { it.packName } +
                                    vectorLayers.value.map { it.layerName }).toSet()
                                // r28：**存原始分组**，不再按加载开关收敛内容——
                                // 收敛会让未加载层照片数变 0，下拉随即把它们过滤掉
                                _photoMarkGroups.value = groups.filter {
                                    it.type != com.example.xiaofucamera.domain.model.PhotoMarkGroupType.SPOT ||
                                        it.spotGroups.isNotEmpty() || it.name in known
                                }
                            }
                        }
                        .onFailure { failure -> reportFailure("refreshPhotoMarks", failure) }
                } while (photoMarkRescanWanted.get())
            } finally {
                photoMarkScanning.set(false)
                _photoMarkBusy.value = false
            }
        }
    }

    /**
     * v0.2.2 子项②：「加载照片」开关。
     *
     * r28：只改偏好，**不再就地清空分组内容**。开关只影响「显示哪些组 / 画不画
     * 箭头」（[PhotoMarkLayerRules.isMapVisible]）；一旦清空内容，该层照片数归零
     * 就会从「加载图层」下拉里消失，用户再也切不回来。
     */
    fun setPhotoMarkLoadPhotos(layerName: String, enabled: Boolean) {
        photoMarkLayerPrefs.setLoadPhotos(layerName, enabled)
    }

    /** v0.2.2 子项②：「地图显示」开关（纯显示态，无需重扫）。 */
    fun setPhotoMarkMapVisible(layerName: String, visible: Boolean) {
        photoMarkLayerPrefs.setMapVisible(layerName, visible)
    }

    /**
     * v0.2.3 第 3 件：照片标记层「加载图层」下拉 —— **单选**加载（对齐
     * SurveyOnUCMap 地理相册「选一层看一层」）。
     *
     * 选中层：loadPhotos + mapVisible 全开 → 整盘重扫 → 箭头进地图；
     * 其余组：loadPhotos 关（面板树里随即消失，符合「选哪层出哪层」）。
     * 直接拍照 / 未定位也进下拉（否则它们的照片没有入口），同样参与单选。
     *
     * r28：单选**只动偏好，不动分组内容、也不改扫描范围**——被关掉的层仍是
     * 下拉里的可选项（否则「切回上一层」就没有入口了）。重扫固定整盘，
     * 不按层扫（单层扫描会把别层的结果挡在门外）。
     */
    fun selectPhotoMarkLayer(layerName: String) {
        if (layerName.isBlank()) return
        val snapshot = _photoMarkGroups.value
        // 单选：除选中项外一律关闭（含直接拍照 / 未定位，避免切层后旧组还挂着）。
        // CONC-2：一次 setMany 写完（逐层 set 会 N 次磁盘写 + N 次流发射，面板会逐层闪）。
        val updates = snapshot
            .filter { it.name != layerName }
            .associate { it.name to photoMarkLayerPrefs.flagsOf(it.name).copy(loadPhotos = false) } +
            (
                layerName to com.example.xiaofucamera.data.photomark.PhotoMarkLayerKeys.Flags(
                    loadPhotos = true,
                    mapVisible = true
                )
                )
        photoMarkLayerPrefs.setMany(updates)
        // 整盘重扫一次：把「刚拍的照片 / 刚建的图层目录」一起刷进来
        refreshPhotoMarks()
    }

    // ---- v0.2.3 批复（hwbk 方案 B）：华为原图备份的显式清理 ----
    // 删照片不再连带删 .hwbk（旧实现见 GalleryRepositoryImpl 注释），清理只从这里走，
    // 且必须由用户在设置页勾选后触发。

    private val _hwbkBackups = MutableStateFlow<List<com.example.xiaofucamera.domain.model.HwbkBackup>>(emptyList())
    /** 归档根下全部 `.hwbk` 备份（按拍摄时间倒序；空 = 未扫描或没有备份）。 */
    val hwbkBackups: StateFlow<List<com.example.xiaofucamera.domain.model.HwbkBackup>> =
        _hwbkBackups.asStateFlow()

    private val _hwbkBusy = MutableStateFlow(false)
    /** 备份清单扫描/删除进行中（设置页按钮据此禁用，防重复点）。 */
    val hwbkBusy: StateFlow<Boolean> = _hwbkBusy.asStateFlow()

    // ---- r36：SAF 目录授权（EMUI sdcardfs 按包归属拦第三方 unlink，需系统授权通道） ----

    private val _hwbkSafAuthorized = MutableStateFlow(hwbkBackupStore.treeUri() != null)

    /** 是否已一次性授权照片目录（授权后删除才可能成功）。 */
    val hwbkSafAuthorized: StateFlow<Boolean> = _hwbkSafAuthorized.asStateFlow()

    /** 记录 SAF 目录授权结果（null = 清除）。 */
    fun setHwbkTreeUri(uri: String?) {
        hwbkBackupStore.saveTreeUri(uri?.let { android.net.Uri.parse(it) })
        _hwbkSafAuthorized.value = hwbkBackupStore.treeUri() != null
        Log.i("XC_App", "hwbk SAF 授权更新 authorized=${_hwbkSafAuthorized.value} uri=$uri")
    }

    /** 重新枚举备份清单（打开清理对话框时调用；整盘递归，不缓存）。 */
    fun refreshHwbkBackups() {
        if (_hwbkBusy.value) return
        viewModelScope.launch {
            _hwbkBusy.value = true
            runCatching { hwbkBackupStore.list() }
                .onSuccess { list -> _hwbkBackups.value = list }
                .onFailure { reportFailure("refreshHwbkBackups", it) }
            _hwbkBusy.value = false
        }
    }

    /**
     * 删除用户勾选的备份（只删传进来的路径，不做按时间/体积的猜测）。
     *
     * 失败**如实告知**：API 29+ 的 scoped storage 可能拒绝删公共目录里的隐藏文件，
     * 这时候说「已清理」就是骗人——走 [reportFailure] 让 Snackbar 显示失败原因。
     */
    fun deleteHwbkBackups(paths: List<String>) {
        if (paths.isEmpty() || _hwbkBusy.value) return
        viewModelScope.launch {
            _hwbkBusy.value = true
            runCatching { hwbkBackupStore.delete(paths) }
                .onSuccess { result ->
                    // 删完立刻重列（清单以磁盘为准，不做本地减法）
                    runCatching { hwbkBackupStore.list() }
                        .onSuccess { _hwbkBackups.value = it }
                    if (!result.ok) {
                        reportFailure("deleteHwbkBackups(${result.deleted}/${paths.size})")
                    }
                }
                .onFailure { reportFailure("deleteHwbkBackups", it) }
            _hwbkBusy.value = false
        }
    }

    /**
     * v0.2.2 子项③输入：最近一次拍照归档到的图层基名（直接拍照 = null）。
     * 由拍照入口在落盘前上报（AppNavHost capturePhoto 回调），供「最近拍照的层」判定。
     */
    fun noteCaptureArchiveLayer(layerBase: String?) {
        lastCaptureLayerBase = layerBase
        layerBase?.let { applyDefaultPhotoMarkFlags(it) }
    }

    private var lastCaptureLayerBase: String? = null

    /**
     * v0.2.2 子项③：新图层默认态——命中「最近拍照的层」或「最近选中的层」→ 两开关
     * 全开并落键；否则**不落键**（读默认 false/false，与落键等价但保留「未登记」，
     * 使该层日后首次成为热点时仍能按规则点亮一次）。
     *
     * 计算时机固定为三个一次性事件：图层导入完成、图斑选中、拍照落盘——
     * **绝不在面板打开/每帧重算**（防开关随视角抖动，批复原文）。
     * 已登记（含被用户改过）的图层一律不覆盖。
     */
    private fun applyDefaultPhotoMarkFlags(layerBase: String) {
        if (layerBase.isBlank()) return
        if (photoMarkLayerPrefs.flags.value.containsKey(layerBase)) return
        val flags = com.example.xiaofucamera.data.photomark.PhotoMarkDefaultRule.defaultFlags(
            layerBase = layerBase,
            lastCaptureLayer = lastCaptureLayerBase,
            selectedLayer = _selectedSpot.value?.packName,
        ) ?: return
        photoMarkLayerPrefs.set(layerBase, flags)
    }

    fun loadLatestPhoto() {
        viewModelScope.launch {
            runCatching { loadPhotosUseCase().maxByOrNull(Photo::timestamp)?.uri }
                .onSuccess { uri -> _latestPhotoUri.update { uri } }
        }
    }

    fun loadExif(filePath: String) {
        viewModelScope.launch {
            val exif = runCatching { readExifUseCase(filePath) }.getOrNull()
            _currentPhotoExif.update { exif }
        }
    }

    fun selectFolder(path: SelectedFolderPath, manual: Boolean = true) {
        _selectedFolderPath.update { path }
        _selectedFolderManual.value = manual
        if (settings.value.rememberFolderSelection) {
            viewModelScope.launch {
                val folderIds = path.folders.map(FolderNode::id)
                // 收尾批次第 3 件：持久化携带 manual 标志（兼容旧纯数组格式）
                settingsRepository.saveLastSelectedFolderPath(
                    json.encodeToString(LastFolderSelection(folderIds, manual))
                )
            }
        }
    }

    /** 持久化选择（收尾批次第 3 件）：ids + 是否显式手选。 */
    @kotlinx.serialization.Serializable
    private data class LastFolderSelection(val ids: List<String>, val manual: Boolean)

    // ---- 图斑任务包与图斑选择（契约见 docs/spotpack_contract_v1.md）----

    /** 导入/替换任务包（同名包替换）。渲染由地图页负责，这里只管仓储。 */
    fun importSpotPack(pack: SpotPack) {
        viewModelScope.launch {
            runCatching { spotRepository.importPack(pack) }
                .onSuccess {
                    // v0.2.2 子项③：导入完成时算一次默认态（任务包名 = 归档一级目录名）
                    applyDefaultPhotoMarkFlags(pack.packName)
                    // 收尾批次第 2 件：导入事件 → 整盘增量扫（该层既有照片必须出现）
                    refreshPhotoMarks()
                }
                .onFailure { failure -> reportFailure("importSpotPack", failure) }
        }
    }

    /**
     * 选定图斑 = 归档接线：确保 DCIM/JONY外业相机/{packName}/{spotId}/ 对应的
     * FolderNode 存在并选中（复用文件夹机制，照片归档路径自动生效），
     * 同时持久化图斑选择（重启后任务包不在内存，但目录选择经由文件夹机制依然生效）。
     */
    fun selectSpot(pack: SpotPack, spot: Spot) {
        viewModelScope.launch {
            applySpotSelection(
                layerName = pack.packName,
                spotId = spot.spotId,
                rawSpotId = spot.rawSpotId,
                featureIndex = null,
                persist = true,
            )
        }
    }

    /**
     * 导入/替换 SHP 直读图层（渲染由地图页负责，这里只管仓储）。
     * 块2a-3：新导入层落 `JonyMap/data/<层>/` 并注册 `MapLayer(SHP)`，启动恢复从
     * `layers` 解析（**不再写私有 `VectorLayerManifest`**；旧清单仅存量 `vector_import` 兼容）。
     */
    fun importVectorLayer(layer: VectorSpotLayer) {
        viewModelScope.launch {
            runCatching {
                spotRepository.importVectorLayer(layer)
            }.onSuccess {
                // v0.2.2 子项③：导入完成时算一次默认态（最近拍照/最近选中图层默认开）
                applyDefaultPhotoMarkFlags(layer.layerName)
                // 收尾批次第 2 件：导入事件 → 整盘增量扫（该层既有照片必须出现）
                refreshPhotoMarks()
            }.onFailure { failure -> reportFailure("importVectorLayer", failure) }
        }
    }

    /** 重启恢复（init 调用）：按导入清单后台重解析，列表/几何完整还原。
     *  全程持 [vectorWorkBusy] 护栏（R3：恢复期间冻结图斑列表交互）。 */
    private fun restoreVectorLayers() {
        viewModelScope.launch {
            vectorWorkMutex.withLock {
                // 恢复耗时基准（186k 层是 v0.2 的性能红线：纯几何约 4min、带字段重建 ≥15min）
                val restoreStart = android.os.SystemClock.elapsedRealtime()
                val timings = StringBuilder()
                vectorLayerManifest.loadAll().forEach { entry ->
                    _vectorWorkBusy.update { true }
                    val layerStart = android.os.SystemClock.elapsedRealtime()
                    try {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                com.example.xiaofucamera.data.parser.shp.ShapefileImporter.build(
                                    File(entry.shpPath), entry.idField.takeIf { it.isNotBlank() },
                                    persistedEncoding = entry.dbfEncoding,
                                )
                            }
                        }.onSuccess { layer ->
                            spotRepository.importVectorLayer(layer)
                            val ms = android.os.SystemClock.elapsedRealtime() - layerStart
                            timings.append("${layer.layerName}=${ms}ms/${layer.store.featureCount}要素; ")
                            android.util.Log.i(
                                "XC_Restore",
                                "恢复「${layer.layerName}」：${ms}ms，${layer.store.featureCount} 要素，" +
                                    "idField=${layer.idField}"
                            )
                            // 修复项 1（r22）：残留 ID 字段配置在 build 里已降级为第一个字段。
                            // 这里把降级结果回写清单——否则每次冷启动都要重做一次降级，
                            // 且图层管理面板会一直显示那个不存在的字段名。
                            if (layer.idField != entry.idField) {
                                vectorLayerManifest.upsert(
                                    com.example.xiaofucamera.data.spot.VectorLayerManifest.Entry(
                                        layerName = layer.layerName,
                                        shpPath = layer.store.shpPath ?: entry.shpPath,
                                        idField = layer.idField,
                                        dbfEncoding = layer.dbfEncoding,
                                    )
                                )
                                android.util.Log.w(
                                    "XC_Import",
                                    "恢复降级 ID 字段：${entry.idField} → ${layer.idField}（原字段不在本图层）"
                                )
                            }
                        }
                            .onFailure { vectorLayerManifest.remove(entry.layerName) }
                    } finally {
                        _vectorWorkBusy.update { false }
                    }
                }
                android.util.Log.i(
                    "XC_Restore",
                    "恢复完成：总耗时 ${android.os.SystemClock.elapsedRealtime() - restoreStart}ms（$timings）"
                )
            }
        }
    }

    /**
     * 选定 SHP 直读图层图斑：与 [selectSpot] 同一套归档接线
     * （DCIM/JONY外业相机/{layerName}/{spotId}/）。
     */
    fun selectVectorSpot(layer: VectorSpotLayer, featureIndex: Int) {
        val spotId = layer.spotIds[featureIndex] ?: return
        val rawSpotId = layer.rawSpotIds[featureIndex]
        viewModelScope.launch {
            applySpotSelection(
                layerName = layer.layerName,
                spotId = spotId,
                rawSpotId = rawSpotId,
                // v0.2.2 追加批次第 1 件：点选命中直传要素下标——
                // ID 字段不唯一时 indexOfFirst 会取到第一个同值要素（Bug A）
                featureIndex = featureIndex,
                // 地图页/抽屉选中维持既有行为：落 DataStore，冷启动可恢复
                persist = true,
            )
        }
    }

    /**
     * 相机页几何点选命中测试：点落在**哪些**已加载图斑里（JTS point-in-polygon）。
     *
     * 同步执行、必须在主线程调用（SHP 分支复用 `SpotGeometryStore` 的单线程 MBR 索引）。
     * 数据源就是两条既有 StateFlow——**不复制、不新建状态**，与地图页同源。
     *
     * @param snapToleranceMeters 点/线要素吸附容差（米）。相机页的点击落在**大地图**
     *   上，与地图页是同一只手、同一块屏幕 → 容差必须同口径（24dp 按 zoom 换算，见
     *   [com.example.xiaofucamera.data.spot.TapTolerance.pointToleranceMeters]；换算点
     *   在被点的那个 MapView 里，因为只有它知道点击当时的 zoom）。
     *   v0.2.4 r56c 连带缺陷修复：此前相机页不传（默认 0.0）→ `withinTolerance(d, 0)`
     *   恒 false，点/线要素在相机页**永远点不中**，而地图页能点中——同一份数据两种行为。
     */
    fun hitSpotCandidates(
        latitude: Double,
        longitude: Double,
        snapToleranceMeters: Double,
    ): List<SpotHitCandidate> =
        SpotHitTester.hit(
            vectorLayers = vectorLayers.value,
            isLayerActive = { name ->
                val f = vectorLayerFlags.value[name]
                f == null || (f.visible && f.selectable)
            },
            // 批复三：KML/KMZ 的「勾选」同样约束点选（眼睛由 isVisible 拦），
            // 判据唯一来源是本规则对象——相机页/地图页/命中测试三处不许各写一份。
            mapLayers = com.example.xiaofucamera.data.spot.MapLayerDisplayRules
                .selectableMapLayers(mapLayers.value, vectorLayerFlags.value),
            latitude = latitude,
            longitude = longitude,
            // 相机页与地图页同口径：24dp 按点击当时的 zoom 换算（换算在 InlineMapView 里做）
            snapToleranceMeters = snapToleranceMeters,
        )

    /**
     * 相机页选中命中候选。
     *
     * **会话内存态**（用户口径）：只更新 `selectedSpot` + 文件夹选择，不写 DataStore。
     * 理由：相机页选择依据是"我站在哪个图斑里"，换个地块就该重选；若持久化，
     * 冷启动会把上次的点选捞回来，而人已经不在现场，AR 环与归档目录都会指错地方。
     * 地图页/抽屉选中仍按既有行为持久化（那是用户显式挑的层与图斑）。
     */
    /**
     * 命中候选 → 选中（相机页 / 地图页共用）。
     *
     * @param persist 相机页 = false（**会话内存态**：相机页选择依据是"我站在哪个图斑里"，
     *   换个地块就该重选；若持久化，冷启动会把上次点选捞回来，人已不在现场，
     *   AR 环与归档目录都会指错地方）。
     *   地图页 = true（用户在地图上显式挑的层与图斑，与 `selectVectorSpot` 行为一致）。
     * @param source 日志里的来源标签，现场靠它区分是哪一页选中的
     */
    fun selectSpotFromHit(
        candidate: SpotHitCandidate,
        persist: Boolean = false,
        source: String = "相机页",
    ) {
        val effectivePersist = persist && hasStableSpotId(candidate.layerName)
        viewModelScope.launch {
            applySpotSelection(
                layerName = candidate.layerName,
                spotId = candidate.spotId,
                rawSpotId = candidate.rawSpotId,
                featureIndex = candidate.featureIndex,
                persist = effectivePersist,
            )
            android.util.Log.i(
                "XC_SpotTap",
                "$source 选中 layer=${candidate.layerName} spot=${candidate.spotId}" +
                    " idx=${candidate.featureIndex ?: "-"}" +
                    if (effectivePersist) {
                        "（落库）"
                    } else if (persist) {
                        "（无 ID 字段，会话态不落库）"
                    } else {
                        "（会话态，不落库）"
                    }
            )
        }
    }

    /**
     * 该图层有没有可用于恢复的稳定标识（批复二·5c）。
     *
     * - SHP 直读层：有 .dbf 与选定 ID 字段，"图层名+字段值"天然稳定 → true；
     * - KML/KMZ 渲染层：只有设了 `idField` 才稳定；没设就靠要素名，
     *   贴面重导出后名字可能变 → false（保持会话内存态）；
     * - 两者都不是（任务包等）：沿用旧行为 → true。
     */
    private fun hasStableSpotId(layerName: String): Boolean {
        if (spotRepository.findVectorLayer(layerName) != null) return true
        val mapLayer = mapLayers.value.firstOrNull { it.name == layerName } ?: return true
        // 阶段 2（P2-01）：主库层身份 = JONYID（库 seq，删除不复用）→ 恒稳定可持久化
        if (mapLayer.type == com.example.xiaofucamera.domain.model.LayerType.MAIN_DB) return true
        return !mapLayer.idField.isNullOrBlank()
    }

    /**
     * 选中图斑的唯一落地处（地图页 / 抽屉 / 相机页几何点选共用）。
     *
     * @param persist true=同步写 DataStore（冷启动恢复）；false=只活在本次会话
     */
    private suspend fun applySpotSelection(
        layerName: String,
        spotId: String,
        rawSpotId: String?,
        featureIndex: Int?,
        persist: Boolean,
    ) {
        val layerNode = ensureFolderNode(layerName, parentId = null)
        val spotNode = layerNode?.let { ensureFolderNode(spotId, parentId = it.id) }
        if (layerNode == null || spotNode == null) {
            reportFailure("applySpotSelection")
            return
        }
        selectFolder(SelectedFolderPath(listOf(layerNode, spotNode)), manual = false)
        val selection = SelectedSpot(
            packName = layerName,
            spotId = spotId,
            rawSpotId = rawSpotId,
            featureIndex = featureIndex,
        )
        _selectedSpot.update { selection }
        if (persist) {
            settingsRepository.saveSelectedSpot(json.encodeToString(selection))
        }
        // v0.2.2 子项③：选中即「最近选中的层」→ 该层未登记时按默认规则点亮一次
        applyDefaultPhotoMarkFlags(layerName)
    }

    /** 字段重建完成信号（层名 to 可选图斑数）：UI 反馈后消费置空（v0.2.1 修 3）。
     *  修 R17-2 后 [com.example.xiaofucamera.domain.model.VectorSpotLayer.equals] 已含 idField，
     *  状态流能正常发出重建后的层；本信号仍保留，专用于一次性 Toast 与进度框收尾（R17-1）。 */
    private val _idFieldRebuildDone = MutableStateFlow<Pair<String, Int>?>(null)
    val idFieldRebuildDone: StateFlow<Pair<String, Int>?> = _idFieldRebuildDone

    /** 消费字段重建完成信号（Toast 展示后调用）。 */
    fun consumeIdFieldRebuildDone() {
        _idFieldRebuildDone.value = null
    }

    /**
     * 修 R17-1：字段重建**失败**信号（层名 to 原因）。
     *
     * 背景：`setVectorLayerIdField` 的 busy 是 true→false 瞬时翻转，小图层十几毫秒，
     * Compose 侧 `LaunchedEffect(vectorLayerBusy)` 的 key 从 false 到 false 不重启，
     * 收尾逻辑永不执行 → 「正在解析图层」进度框永久停留（必现，只能强杀应用）。
     * 失败路径原先完全没有信号，同样会卡，故补此通道与 done 对称。
     */
    private val _idFieldRebuildError = MutableStateFlow<Pair<String, String>?>(null)
    val idFieldRebuildError: StateFlow<Pair<String, String>?> = _idFieldRebuildError

    fun consumeIdFieldRebuildError() {
        _idFieldRebuildError.value = null
    }

    /**
     * 换 ID 字段重建（v0.2 R3：图层管理「字段」按钮入口）。
     * 几何复用（rebuildIdField 只重扫 dbf），全程持 busy 护栏 +
     * [vectorWorkMutex]（与恢复重解析互斥）。
     */
    fun setVectorLayerIdField(layer: VectorSpotLayer, field: String) {
        viewModelScope.launch {
            vectorWorkMutex.withLock {
                _vectorWorkBusy.update { true }
                try {
                    runCatching {
                        withContext(Dispatchers.IO) {
                            com.example.xiaofucamera.data.parser.shp.ShapefileImporter
                                .rebuildIdField(layer, field)
                        }
                    }.onSuccess { rebuilt ->
                        spotRepository.importVectorLayer(rebuilt)
                        // 修 R17-1：shpPath 为空时**不再提前 return**——原写法会连带跳过
                        // 字段记忆与完成信号，UI 侧进度框就再也收不了尾。
                        rebuilt.store.shpPath?.let { shp ->
                            vectorLayerManifest.upsert(
                                com.example.xiaofucamera.data.spot.VectorLayerManifest.Entry(
                                    layerName = rebuilt.layerName,
                                    shpPath = shp,
                                    idField = rebuilt.idField,
                                )
                            )
                        }
                        // 字段记忆与导入流程同一份（同名图层带出）
                        spotIdFieldMemory.put(rebuilt.layerName, field)
                        // 修 3：完成反馈带可选图斑数（N=0 = 所选字段全空值警示）
                        _idFieldRebuildDone.update {
                            rebuilt.layerName to rebuilt.spotIds.count { it != null }
                        }
                    }.onFailure { e ->
                        reportFailure("setVectorLayerIdField", e)
                        // 修 R17-1：失败也必须有完成信号，否则进度框永久停留
                        _idFieldRebuildError.value =
                            layer.layerName to (e.message ?: e.javaClass.simpleName)
                    }
                } finally {
                    _vectorWorkBusy.update { false }
                }
            }
        }
    }

    /** 删除矢量图层（v0.2 R5）：仓储 + 导入清单 + 显示偏好一并清（照片目录不动）。 */
    fun removeVectorLayer(layer: VectorSpotLayer) {
        viewModelScope.launch {
            runCatching {
                spotRepository.removeVectorLayer(layer.layerName)
                vectorLayerManifest.remove(layer.layerName)
                vectorLayerPrefs.remove(layer.layerName)
                // v0.2.2 子项②：照片标记层偏好同源清理（组名口径 = 图层基名）
                photoMarkLayerPrefs.remove(layer.layerName)
            }.onFailure { reportFailure("removeVectorLayer", it) }
        }
    }

    fun setVectorLayerVisible(layerName: String, visible: Boolean) {
        val f = vectorLayerPrefs.flags.value[layerName]
            ?: com.example.xiaofucamera.data.spot.VectorLayerPrefs.Flags()
        vectorLayerPrefs.set(layerName, f.copy(visible = visible))
    }

    fun setVectorLayerSelectable(layerName: String, selectable: Boolean) {
        val f = vectorLayerPrefs.flags.value[layerName]
            ?: com.example.xiaofucamera.data.spot.VectorLayerPrefs.Flags()
        vectorLayerPrefs.set(layerName, f.copy(selectable = selectable))
    }
    /** 清除图斑选择，回未选状态；文件夹选择保持现状（未选图斑时走原有兜底逻辑）。 */
    /**
     * 取消图斑选择（v0.2.1 收尾第 3 件契约锁死）：
     * 必须同步清空文件夹选择——否则 selectedFolderPath 残留上次图斑目录，
     * 未选图斑拍照会误归档进残留目录（「最近选中」fallback，批复点名禁止）。
     * 持久化同步清空，杜绝重启恢复把残留路径再捞回来。
     */
    fun clearSpotSelection() {
        _selectedSpot.update { null }
        _selectedFolderPath.update { SelectedFolderPath() }
        _selectedFolderManual.value = false
        viewModelScope.launch {
            settingsRepository.saveSelectedSpot(null)
            if (settings.value.rememberFolderSelection) {
                settingsRepository.saveLastSelectedFolderPath(
                    json.encodeToString(LastFolderSelection(emptyList(), manual = false))
                )
            }
        }
    }

    /** 某图斑目录已拍照片数（{packName}/{spotId}/ 下图片文件数）。 */
    fun getSpotPhotoCount(packName: String, spotId: String): Int =
        spotRepository.getSpotPhotoCount(packName, spotId)

    /**
     * 读取 SHP 直读要素的全部 DBF 属性（v0.2 R2 属性页）。
     *
     * 硬约束「不缓存全表」：[DbfAttributeReader] 只持字段描述符（数 KB），
     * 属性值按记录定位 + 偏移现场读单条（常态 O(1)，已删记录回退顺序扫），
     * 返回 DBF 原序全字段。层不存在 / 无 dbf / 序号非法时返回 null。
     */
    suspend fun readVectorAttributes(
        layerName: String,
        featureIndex: Int,
    ): List<Pair<String, String?>>? = withContext(Dispatchers.IO) {
        val layer = spotRepository.findVectorLayer(layerName)
        if (layer == null) {
            // v0.2.4 批复二：KML/KMZ 渲染层的属性就在要素上（extendedData），
            // 与 SHP 走同一个属性页出口——否则「选中图斑 → 属性」在这类图层上永远是空表。
            val mapLayer = mapLayers.value.firstOrNull { it.name == layerName }
                ?: return@withContext null
            val feature = mapLayer.features.getOrNull(featureIndex)
                ?: return@withContext null
            val idField = mapLayer.idField
            val rows = feature.extendedData.entries.map { (k, v) -> k to v }
            // 没有属性字段时起码给出「要素名」一行，避免整页空白
            return@withContext if (rows.isEmpty()) {
                listOf("名称" to feature.name)
            } else {
                buildList {
                    add("名称" to feature.name)
                    if (!idField.isNullOrBlank()) {
                        add("图斑 ID 字段" to idField)
                    }
                    addAll(rows)
                }
            }
        }
        if (featureIndex !in 0 until layer.store.featureCount) return@withContext null
        val shpPath = layer.store.shpPath ?: return@withContext null
        val dbf = File(shpPath).parentFile
            ?.let { parent -> File(parent, File(shpPath).nameWithoutExtension + ".dbf") }
            ?.takeIf { it.exists() } ?: return@withContext null
        runCatching {
            // v0.2.1 乱码修复：优先用导入期持久化的编码（一次解析全周期复用）；
            // 旧图层 null 时 reader 内部按 LDID/降级链现场判
            val reader = DbfAttributeReader.open(dbf, layer.dbfEncoding)
            // 期望值校验：文件有已删记录时物理位≠有效序号，快路径错位即回退顺序扫
            val idIdx = if (layer.idField.isBlank()) -1 else reader.fieldIndexByName(layer.idField)
            reader.readRecord(
                featureIndex,
                expectField = idIdx,
                expectValue = layer.rawSpotIds.getOrNull(featureIndex),
            ).mapIndexed { i, v -> reader.fields[i].name to v }
        }.onFailure {
            reportFailure("readVectorAttributes", it)
        }.getOrNull()
    }

    /**
     * 当前选定图斑的可渲染外环（「点在图斑内」提示用）。
     * spotpack：SpotGeometryResolver；SHP 直读：**原始几何**（store.originalRing
     * 按 .shp 记录偏移现取，硬约束：抽稀不进判定），取不到时回退简化环。
     * 任务包未导入 / 图斑无几何时返回 null（跳过判断，不阻断拍摄）。
     *
     * r30：**点要素（单点环）与退化几何一律返回 null**。此前点记录的原始环读不出来，
     * 这条判断天然被跳过；修好点记录读取后，1 个顶点的环会被 PIP 判成「不在图斑内」，
     * 站在点上拍照反而弹误报。点的语义是「阈值内即在」，PIP 不适用，直接不判。
     */
    fun selectedSpotRing(): List<GeoCoordinate>? {
        val selection = _selectedSpot.value ?: return null
        spotRepository.findSpot(selection.packName, selection.spotId)?.let {
            return SpotGeometryResolver.outerRing(it)?.takeIf { r -> r.isRenderableRing() }
        }
        // SHP 直读图层（v0.2.2 追加批次第 1 件：优先点选直传的 featureIndex，
        // ID 不唯一时的唯一正确来源）
        spotRepository.findVectorLayer(selection.packName)?.let { layer ->
            val idx = com.example.xiaofucamera.core.SelectedFeatureResolver
                .indexOf(selection, layer)
            if (idx < 0) return null
            val ring = layer.store.originalRing(idx) ?: layer.store.simplifiedRing(idx)
            return ring?.takeIf { it.isRenderableRing() }
        }
        // KML/KMZ/任务包渲染层兜底（v0.2.4）：任务包是纯内存态、重启即空，而渲染层
        // 由 map_layers.json 持久化——不兜这一层就会出现"能选中、画不出环"。
        // 要素名可能重复（KMZ 全叫 "0"），故带上点选直传的下标，优先按下标取环。
        return MapLayerSpotRing.resolve(
            layers = mapLayers.value,
            layerName = selection.packName,
            spotId = selection.spotId,
            featureIndex = selection.featureIndex,
        )
    }

    /**
     * 相机页 AR 绘制形态（v0.2.4 r52 引入；2026-12-04 起线不再展开成细带）。
     *
     * 与 [selectedSpotRing] 的分工：
     * - [selectedSpotRing] 是「点在图斑内」判定的输入，**必须只认面**（点的语义是
     *   "阈值内即在"，PIP 对它没意义；给它套一个小方框反而会因定位漂移误报）；
     * - 本方法只服务 AR 渲染：点/线也要在相机里看得见，所以交给
     *   [com.example.xiaofucamera.core.ar.SpotArGeometry] 给出**形态**——
     *   面 = 闭合环、点 = 小方框（闭合）、线 = **开放折线**（不再展开成 0.7m 细带，
     *   那在"只描边不填充"下会变成两条平行边的空心走廊）。
     *
     * 面仍然走既有链路（任务包 → SHP → 渲染层外环），只是补上 `closed = true`。
     */
    fun selectedSpotArShape(): ArSpotShape? {
        val selection = _selectedSpot.value ?: return null
        val layer = mapLayers.value.firstOrNull { it.name == selection.packName }
        if (layer != null) {
            val idx = selection.featureIndex
                ?.takeIf { layer.features.getOrNull(it) != null }
                ?: layer.features.indexOfFirst {
                    com.example.xiaofucamera.core.MapSpotKey
                        .spotIdOf(layer, it) == selection.spotId
                }
            val feature = layer.features.getOrNull(idx)
            if (feature != null && feature.type != com.example.xiaofucamera.domain.model.FeatureType.POLYGON) {
                return com.example.xiaofucamera.core.ar.SpotArGeometry
                    .shapeFor(feature.type, feature.coordinates)
            }
        }
        return selectedSpotRing()?.let { ArSpotShape(points = it, closed = true) }
    }

    /**
     * AR 环颜色（v0.2.7 修正）：与 2D 选中态同源的品红，**不再取图层符号色**。
     *
     * AR 只画当前选中的那一个要素，对应 2D 的选中态（符号色之上叠品红描边）；
     * 原来直接取符号色，导致"KML 线在 2D 是紫、在 AR 是咖啡"。详见
     * [com.example.xiaofucamera.core.symbol.SymbolResolver.arRingColors]。
     *
     * @return null 仅当找不到选中要素（此时 AR 不画环，由调用方决定）
     */
    fun selectedSpotRingColors(): com.example.xiaofucamera.core.symbol.ArRingColors? {
        val selection = _selectedSpot.value ?: return null
        val layer = mapLayers.value.firstOrNull { it.name == selection.packName } ?: return null
        val idx = selection.featureIndex
            ?.takeIf { layer.features.getOrNull(it) != null }
            ?: layer.features.indexOfFirst {
                com.example.xiaofucamera.core.MapSpotKey
                    .spotIdOf(layer, it) == selection.spotId
            }
        val feature = layer.features.getOrNull(idx) ?: return null
        return com.example.xiaofucamera.core.symbol.SymbolResolver
            .arRingColors(layer.symbol, feature)
    }

    /**
     * 找同名同父的文件夹节点（复用，保照片归属）；没有则创建并等待树更新后返回新节点。
     * 刻意绕过 [createFolder] 的自动子目录逻辑——图斑目录结构由契约规定，不该被设置项改写。
     */
    private suspend fun ensureFolderNode(name: String, parentId: String?): FolderNode? {
        flattenFolders(folders.value)
            .firstOrNull { it.name == name && it.parentId == parentId }
            ?.let { return it }

        val beforeIds = flattenFolders(folders.value).mapTo(mutableSetOf(), FolderNode::id)
        val created = runCatching {
            manageFolderUseCase.createFolder(name, parentId.orEmpty())
        }.getOrElse { failure ->
            reportFailure("createSpotFolder", failure)
            toastFolderCreateFailed(name, failure)
            return null
        }
        if (!created) {
            // v0.2.1 批复工件：目录创建失败（典型=API 29 无 WRITE 时的 EACCES）不再静默
            toastFolderCreateFailed(name, null)
            return null
        }
        val updated = withTimeoutOrNull(2_000L) {
            folders.first { nodes -> flattenFolders(nodes).any { it.id !in beforeIds } }
        } ?: run {
            toastFolderCreateFailed(name, null)
            return null
        }
        return flattenFolders(updated)
            .firstOrNull { it.id !in beforeIds && it.name == name && it.parentId == parentId }
    }

    /** 归档目录创建失败的节流提示（3s 一次）：消灭「点选/归档静默无反应」盲区（v0.2.1 批复工件）。 */
    private var lastFolderErrToastAt = 0L
    private fun toastFolderCreateFailed(name: String, failure: Throwable?) {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - lastFolderErrToastAt < 3_000L) return
        lastFolderErrToastAt = now
        val detail = failure?.message?.let { "：$it" } ?: ""
        Toast.makeText(
            appContext,
            "归档目录「$name」创建失败$detail（检查存储权限后重试）",
            Toast.LENGTH_LONG
        ).show()
    }

    /** 重启后恢复图斑选择（任务包本体不在内存时仅恢复标识，几何相关能力按需现取）。
     *  v0.2.1 收尾第 3 件失步防御：恢复 spot 的同时现场确保图斑目录 FolderNode
     *  并选中（与 selectSpot 同一接线）——消灭「spot 恢复了而 selectedFolderPath
     *  未恢复/链断」的归档失步窗口（此前仅靠 observeFolderRestoration 独立按
     *  持久化 id 链恢复，两协程竞态时 spot!=null 但归档路径空/残缺）。 */
    private fun restoreSpotSelection() {
        viewModelScope.launch {
            val saved = settingsRepository.getSelectedSpot() ?: return@launch
            val selection = runCatching {
                json.decodeFromString<SelectedSpot>(saved)
            }.getOrNull() ?: return@launch
            // 批复二·5c：KML/KMZ 用「图层名+字段值」恢复。要素顺序变了就按字段值重算下标；
            // 字段值已不存在 → 视为失效（不恢复），否则会把 AR 环/归档指到别的图斑上。
            val restored = reconcileRestoredSelection(selection) ?: return@launch
            val layerNode = ensureFolderNode(restored.packName, parentId = null)
            val spotNode = layerNode?.let { ensureFolderNode(restored.spotId, parentId = it.id) }
            if (layerNode != null && spotNode != null) {
                _selectedFolderPath.update { SelectedFolderPath(listOf(layerNode, spotNode)) }
            }
            _selectedSpot.update { restored }
        }
    }

    /**
     * 冷启动恢复时的对账（只对 KML/KMZ 生效，SHP/任务包原样返回）。
     *
     * 注意 `mapLayers` 由 `loadMapLayers()` 异步装载：本函数跑在 ioDispatcher 之前，
     * 若图层还没到会拿不到 → 那时**原样返回**（不做失效判定），
     * 真正的对齐由 [reconcileMapSelection] 在 `updateMapLayers` 之后再补一次。
     */
    private fun reconcileRestoredSelection(selection: SelectedSpot): SelectedSpot? {
        val layer = mapLayers.value.firstOrNull { it.name == selection.packName } ?: return selection
        if (!com.example.xiaofucamera.core.MapSpotKey.isStableKey(layer)) return selection
        val idx = com.example.xiaofucamera.core.MapSpotKey
            .featureIndexBySpotId(layer, selection.spotId)
        if (idx < 0) {
            android.util.Log.w(
                "XC_Restore",
                "恢复选中失败：图层「${layer.name}」里没有 spot=${selection.spotId}" +
                    "（字段=${layer.idField}）→ 视为失效，不恢复"
            )
            return null
        }
        android.util.Log.i(
            "XC_Restore",
            "恢复选中：${layer.name}/${selection.spotId} 下标 " +
                "${selection.featureIndex ?: "-"} → $idx（按字段值对账）"
        )
        return selection.copy(featureIndex = idx)
    }

    fun createFolder(name: String, parentId: String? = null) {
        viewModelScope.launch {
            val previousIds = flattenFolders(folders.value).mapTo(mutableSetOf(), FolderNode::id)
            val autoSettings = settings.value.autoSubfolderSettings
            val parentLevel = parentId?.let { findFolderById(it)?.level?.plus(2) } ?: 1
            val created = runCatching {
                if (
                    autoSettings.enabled &&
                    autoSettings.triggerLevel == parentLevel &&
                    autoSettings.subfolderNames.isNotEmpty()
                ) {
                    manageFolderUseCase.createFolderWithSubfolders(
                        name,
                        parentId.orEmpty(),
                        autoSettings.subfolderNames
                    )
                } else {
                    manageFolderUseCase.createFolder(name, parentId.orEmpty())
                }
            }.getOrElse { failure ->
                reportFailure("createFolder", failure)
                false
            }
            if (!created) {
                reportFailure("createFolder")
                return@launch
            }

            // 还原推断：当前 use case 返回 Boolean，等待文件夹流后用新增 id 恢复原版行为。
            val updated = withTimeoutOrNull(2_000L) {
                folders.first { nodes ->
                    flattenFolders(nodes).any { folder -> folder.id !in previousIds }
                }
            }
            val newFolder = updated
                ?.let(::flattenFolders)
                ?.firstOrNull { folder -> folder.id !in previousIds }
            _pendingSelectFolderId.update { newFolder?.id }
        }
    }

    fun renameFolder(folderId: String, newName: String) {
        viewModelScope.launch {
            runCatching { manageFolderUseCase.renameFolder(folderId, newName) }
                .onSuccess { renamed ->
                    if (!renamed) {
                        reportFailure("renameFolder")
                    } else {
                        // 当前选中路径里有该文件夹：就地替换名字（id 不变，照片归属不受影响）
                        val current = _selectedFolderPath.value
                        if (current.folders.any { it.id == folderId }) {
                            _selectedFolderPath.update { path ->
                                SelectedFolderPath(
                                    path.folders.map { node ->
                                        if (node.id == folderId) node.copy(name = newName) else node
                                    }
                                )
                            }
                        }
                    }
                }
                .onFailure { failure -> reportFailure("renameFolder", failure) }
        }
    }

    fun deleteFolder(folderId: String) {
        viewModelScope.launch {
            runCatching { manageFolderUseCase.deleteFolder(folderId) }
                .onSuccess { deleted ->
                    if (!deleted) {
                        reportFailure("deleteFolder")
                    } else {
                        // 当前选中路径里有被删文件夹（含其子级）：截断到该层之前并持久化
                        val current = _selectedFolderPath.value
                        val idx = current.folders.indexOfFirst { it.id == folderId }
                        if (idx >= 0) {
                            selectFolder(SelectedFolderPath(current.folders.take(idx)))
                        }
                    }
                }
                .onFailure { failure -> reportFailure("deleteFolder", failure) }
        }
    }

    fun deletePhoto(photo: Photo) {
        viewModelScope.launch {
            runCatching { managePhotoUseCase.deletePhoto(photo) }
                .onSuccess { deleted ->
                    if (deleted) refreshPhotos() else reportFailure("deletePhoto")
                }
                .onFailure { failure -> reportFailure("deletePhoto", failure) }
        }
    }

    /**
     * 打开文件夹抽屉前调用：把磁盘目录同步回文件夹树。
     * 用户在系统文件管理器 / 电脑端删除文件夹时，DataStore 里的节点不会自动消失
     * （幽灵节点），以磁盘为准重建后下拉列表只显示真实存在的目录。
     */
    fun syncFoldersFromDisk() {
        viewModelScope.launch {
            runCatching { manageFolderUseCase.syncFoldersFromFileSystem() }
                .onSuccess { pruneGhostSelection() }
                .onFailure { failure -> reportFailure("syncFolders", failure) }
        }
    }

    /** 选中路径里若含已不在文件夹树上的节点（外部删除的幽灵），从该处截断并持久化。 */
    private suspend fun pruneGhostSelection() {
        val liveIds = flattenFolders(folders.value).mapTo(mutableSetOf(), FolderNode::id)
        val current = _selectedFolderPath.value
        val kept = current.folders.takeWhile { it.id in liveIds }
        if (kept.size == current.folders.size) return
        _selectedFolderPath.update { SelectedFolderPath(kept) }
        if (settings.value.rememberFolderSelection) {
            settingsRepository.saveLastSelectedFolderPath(
                json.encodeToString(kept.map(FolderNode::id))
            )
        }
    }

    fun deletePhotos(photos: List<Photo>) {
        viewModelScope.launch {
            runCatching { managePhotoUseCase.deletePhotos(photos) }
                .onSuccess { deleted ->
                    if (deleted) refreshPhotos() else reportFailure("deletePhotos")
                }
                .onFailure { failure -> reportFailure("deletePhotos", failure) }
        }
    }

    fun renamePhoto(photo: Photo, newName: String) {
        viewModelScope.launch {
            runCatching { managePhotoUseCase.renamePhoto(photo, newName) }
                .onSuccess { renamed ->
                    if (renamed) refreshPhotos() else reportFailure("renamePhoto")
                }
                .onFailure { failure -> reportFailure("renamePhoto", failure) }
        }
    }

    fun setCurrentPhotoIndex(index: Int) {
        _currentPhotoIndex.update { index }
    }

    fun clearPendingSelectFolderId() {
        _pendingSelectFolderId.update { null }
    }

    fun findFolderById(folderId: String, nodes: List<FolderNode> = folders.value): FolderNode? {
        nodes.forEach { node ->
            if (node.id == folderId) return node
            findFolderById(folderId, node.children)?.let { return it }
        }
        return null
    }

    fun getPhotoCount(folderId: String): Int = manageFolderUseCase.getPhotoCount(folderId)

    fun setGallerySortOrder(order: PhotoSortOrder) = persistSetting {
        gallerySettingsRepository.setSortOrder(order)
    }

    fun setGalleryViewMode(mode: GalleryViewMode) = persistSetting {
        gallerySettingsRepository.setViewMode(mode)
    }

    fun setPhotoNamingRule(rule: PhotoNamingRule) = persistSetting {
        settingsRepository.setPhotoNamingRule(rule)
    }

    /** 图斑文件夹命名方式（v0.2 R4；当前仅契约值，扩展前须双端联动）。 */
    fun setSpotFolderNaming(naming: SpotFolderNaming) = persistSetting {
        settingsRepository.setSpotFolderNaming(naming)
    }

    /** 图斑照片命名方式（v0.2 R4；当前仅契约值，扩展前须双端联动）。 */
    fun setSpotPhotoNaming(naming: SpotPhotoNaming) = persistSetting {
        settingsRepository.setSpotPhotoNaming(naming)
    }

    fun setRememberFolderSelection(enabled: Boolean) = persistSetting {
        settingsRepository.setRememberFolderSelection(enabled)
        if (!enabled) settingsRepository.saveLastSelectedFolderPath("")
    }

    fun setARLayerSettings(arLayerSettings: ARLayerSettings) = persistSetting {
        settingsRepository.setARLayerSettings(arLayerSettings)
    }

    /**
     * 启动时恢复持久化偏移（12-05 任务 1 + 场地作用域裁定）。
     *
     * 构造期 `locationRepository.location.value` 必然为 null，所以判定不能放在构造里：
     * 这里等首个定位（最长 [RESTORE_WAIT_MILLIS]），再按四道门槛判一次——
     *
     * - **门槛全过** → 直接写进运行时管线，并打一条 `校准恢复：自动生效`；
     * - **不通过** → 只留在 [pendingRestoreDeg] 里预填，等用户点「沿用」；
     *   同时打一条带理由的日志（过期 / 换了场地 / 磁档位低 / 无当前定位）。
     *
     * 为什么必须打日志：现场"重启后看起来没生效"有三种完全不同的成因
     * （没恢复 / 恢复了但被门槛拦 / 恢复了但环境变了），不记理由就永远分不清。
     */
    private fun restoreCalibrationWhenLocated() {
        viewModelScope.launch {
            // 3D 桥面基准的启动状态必须落一条（v0.2.6 / P0-2）：这是"线为什么高度不对"
            // 的第一个分叉点——未标定 = 跟随相机高程（稳），已标定 = 锚定常数（可对位但吃
            // GPS 高程噪声）。不记的话，事后看到线偏高 4m 根本分不清走的是哪条分支。
            com.example.xiaofucamera.core.log.FieldLog.write(
                "XC_Render",
                bridgeDatum.value?.let {
                    String.format(
                        java.util.Locale.ROOT,
                        "3D 桥面基准：已恢复 %+.2fm（%s 标定）→ 3D 线锚定该常数",
                        it.altitudeM,
                        if (it.calibratedAtMillis > 0L) {
                            java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.ROOT)
                                .format(java.util.Date(it.calibratedAtMillis))
                        } else {
                            "时间未知"
                        }
                    )
                } ?: "3D 桥面基准：未标定 → 3D 线跟随相机高程（相对几何与 GPS 高程无关）"
            )
            // ⚠️ 无磁模式**绝不恢复**跨启动的朝向补偿（D2.5 任务 2 硬约束）：
            // 陀螺零点每次启动都变，旧的磁北基准偏移套上去就是随机偏差。
            // 每次启动必须重新做初始对齐（走线或一键对齐桥边）。
            if (headingModePrefs.mode.value ==
                com.example.xiaofucamera.core.ar.HeadingMode.GYRO
            ) {
                val gyroDecision = com.example.xiaofucamera.core.ar.CalibrationRestorePolicy
                    .forGyroMode()
                _arCalibration.value = _arCalibration.value.copy(headingDeg = 0.0)
                _pendingRestoreDeg.value = 0.0
                _pendingRestoreReason.value = null
                Log.i(
                    "XC_Render",
                    "校准恢复判定：${gyroDecision.logText()} → 已归零，请先对齐"
                )
                return@launch
            }
            val initial = headingCalibrationPrefs.decision()
            if (initial.reason == RestoreReason.NONE) return@launch

            // 等首个定位（没有定位就无法判"是不是同一场地"）
            var waited = 0L
            while (waited < RESTORE_WAIT_MILLIS && locationRepository.location.value == null) {
                delay(500L)
                waited += 500L
            }
            val fix = locationRepository.location.value
            val decision = headingCalibrationPrefs.decision(
                currentLatDeg = fix?.latitude ?: Double.NaN,
                currentLonDeg = fix?.longitude ?: Double.NaN
            )
            Log.i("XC_Render", "校准恢复判定：" + decision.logText())

            if (decision.autoApply) {
                // ⚠️ v0.2.9：这里**不能**写 `ArCalibrationOffset().withHeading(...)`。
                // 那是"造一个新对象再填朝向"，会把高度与平移一起清成 0。
                // 今天这两项启动时本来就是 0，看不出差异；但任务 7 让平移成为
                // 「GPS 偏差向量」的载体之后，"重启把锚点悄悄清掉"就是真事故。
                // 用 `withHeading` 在原对象上改一个轴，其余轴原样保留。
                _arCalibration.value = _arCalibration.value.withHeading(decision.prefillDeg)
                stampCalibration("启动恢复朝向（自动应用）")
                _pendingRestoreDeg.value = 0.0
                _pendingRestoreReason.value = null
                Log.i(
                    "XC_Render",
                    "校准恢复：已写入运行时管线 朝向=${_arCalibration.value.headingDisplay()}" +
                        "（管线与面板同源，落位航向基准随之为「引用修正」）"
                )
            } else {
                _pendingRestoreDeg.value = decision.prefillDeg
                _pendingRestoreReason.value = decision.reason
                Log.i(
                    "XC_Render",
                    "校准恢复：仅预填 ${ArCalibrationOffset.signed(decision.prefillDeg, "°", 1)}" +
                        " 未进管线（理由=${decision.reason.logLabel}），等用户确认"
                )
            }
        }
    }

    /**
     * 用户点「沿用上次」：把待确认的恢复值写进管线（等同一次人工确认）。
     *
     * 写库时**刷新时间戳与实际位置**——用户此刻确认了"这个场地就用这个值"，
     * 从这个时刻起它才是一次有效的场地内校准。
     */
    fun confirmPendingRestore() {
        val value = _pendingRestoreDeg.value
        if (value == 0.0) return
        val after = _arCalibration.value.withHeading(value)
        _arCalibration.value = after
        _pendingRestoreDeg.value = 0.0
        _pendingRestoreReason.value = null
        persistHeading(after.headingDeg)
        Log.i(
            "XC_Render",
            "校准恢复：用户确认沿用 ${after.headingDisplay()}（已刷新时间戳与位置）" +
                " 生效=${after.headingDisplay()}"
        )
    }

    /** 丢弃待确认项（用户选择不沿用）。 */
    fun dismissPendingRestore() {
        if (_pendingRestoreDeg.value == 0.0) return
        Log.i(
            "XC_Render",
            "校准恢复：用户丢弃待确认值 " +
                ArCalibrationOffset.signed(_pendingRestoreDeg.value, "°", 1)
        )
        _pendingRestoreDeg.value = 0.0
        _pendingRestoreReason.value = null
    }

    /**
     * 把朝向偏移落库，**带上当前定位与磁力计档位**（场地作用域判定的原料）。
     *
     * 三个字段缺一不可：时间戳管"多久算过期"、位置管"换没换场地"、
     * 档位管"当时那个数可不可信"。只存角度等于把判定所需的信息全丢了。
     */
    private fun persistHeading(headingDeg: Double) {
        val fix = locationRepository.location.value
        headingCalibrationPrefs.set(
            headingDeg = headingDeg,
            latDeg = fix?.latitude ?: Double.NaN,
            lonDeg = fix?.longitude ?: Double.NaN,
            magneticGrade = com.example.xiaofucamera.core.DeviceOrientationSource
                .orientation.value.sensorAccuracy
        )
    }

    /**
     * 切换朝向来源（D2.5 任务 2 调试开关）。
     *
     * 两条路径的**状态互不污染**：
     * - 切到无磁 → 补偿归零、待确认项清空；**陀螺对齐值保留**（v0.2.8：切模式不动
     *   陀螺零点，清掉只会让现场每次重对齐、A/B 对照的基准不一致）；
     *   磁力计的持久化值同样保留（切回去还在，不因为"临时试一下"就把上一场标定毁掉）；
     * - 切回磁力计 → 恢复持久化补偿（这是磁北基准的绝对值，仍然有效）。
     *
     * ⚠️ 唯一会清陀螺对齐的地方是 [com.example.xiaofucamera.core.GameRotationSource]
     * 的重新注册路径——那时姿态参考系可能已经换了。
     *
     * 切换会打一条 `XC_Render`：现场事后复盘"这组数据是在哪条路径下采的"全靠它。
     */
    fun setHeadingMode(mode: com.example.xiaofucamera.core.ar.HeadingMode) {
        if (headingModePrefs.mode.value == mode) return
        // 设备降级：没有 GAME_ROTATION_VECTOR 就切不过去。**不静默**——
        // 打一条警告并留在磁力计路径，角标同步显示"该设备不支持无磁模式，精度受限"。
        if (mode == com.example.xiaofucamera.core.ar.HeadingMode.GYRO && !gyroSupported) {
            Log.w(
                "XC_Render",
                "朝向模式切换被拒：本机无 GAME_ROTATION_VECTOR，保持磁力计路径（精度受限）"
            )
            return
        }
        headingModePrefs.set(mode)
        // ⚠️ v0.2.8 起**不再**在这里 clearAlignment()。
        //
        // 陀螺零点只在"启动"和"传感器重新注册"两种时刻可能变；切模式这两件事都没发生，
        // 零点还是原来那个，对齐值仍然有效。旧实现无条件清除，代价是：
        // 第 3 次上桥做 A/B 对照时，每次切模式都要重新对齐一次，两组的基准因此不同，
        // 对照本身就不成立（现场表现为"切到陀螺模式线不显示，必须先点对齐"）。
        //
        // 真正该清对齐的地方在 GameRotationSource.registerLocked()：那里能确定
        // "传感器被重新注册了"，也就有可能换了参考系。
        when (mode) {
            com.example.xiaofucamera.core.ar.HeadingMode.GYRO -> {
                _arCalibration.value = _arCalibration.value.copy(headingDeg = 0.0)
                _pendingRestoreDeg.value = 0.0
                _pendingRestoreReason.value = null
                // 对齐值保留（同一次运行内陀螺零点没变）。这里把"保留了什么"打进日志：
                // 现场事后要能区分"本来就没对齐"和"对齐被清掉了"。
                val kept = com.example.xiaofucamera.core.GameRotationSource.headingOffsetDeg.value
                Log.i(
                    "XC_Render",
                    "朝向模式切换：→ 无磁（陀螺） 补偿已归零、" +
                        if (kept != null) {
                            "沿用已有对齐基准 ${ArCalibrationOffset.signed(kept, "°", 1)}" +
                                "（同一次运行内零点未变，切模式不影响基准）"
                        } else {
                            "当前无对齐（需走线校准或一键对齐桥边）"
                        } +
                        "；磁力计持久化值保留但不参与计算"
                )
            }

            com.example.xiaofucamera.core.ar.HeadingMode.MAGNETIC -> {
                val restored = headingCalibrationPrefs.headingDeg.value
                _arCalibration.value = _arCalibration.value.copy(headingDeg = restored)
                Log.i(
                    "XC_Render",
                    "朝向模式切换：→ 磁力计 恢复持久化补偿 " +
                        ArCalibrationOffset.signed(restored, "°", 1)
                )
            }
        }
    }

    /**
     * 0.7.0（V1.5-001）：行走对齐写回（**自动**首次对齐路径）。
     *
     * 与 [commitOneTapAlign] 的分工：
     * - 一键对齐 = 用**磁罗盘真北**定基准（人主动，一次有效）；
     * - 本方法 = 用**行走 GNSS 轨迹航向**定基准（现场"直走约 8 米"即可，不需要找磁北/桥边）。
     *
     * 拒绝条件（返回 `false`，调用方据此不发成功信号）：
     * 1. 非无磁模式——磁力计本身就是绝对基准，不存在"对齐"这件事；
     * 2. 已对齐——首次对齐只做一次；之后的小偏差走 [applyDriftCorrection]（幅度被夹 ±8°）；
     * 3. 偏移非有限值。
     *
     * @return 是否已写回基准
     */
    fun commitWalkAlign(offsetDeg: Double, gnssHeadingDeg: Double): Boolean {
        if (!offsetDeg.isFinite()) return false
        if (headingModePrefs.mode.value != com.example.xiaofucamera.core.ar.HeadingMode.GYRO) {
            return false
        }
        val source = com.example.xiaofucamera.core.GameRotationSource
        if (source.headingOffsetDeg.value != null) return false
        source.setHeadingOffset(offsetDeg, gnssHeadingDeg)
        Log.i(
            "XC_Render",
            "行走对齐：偏移=${ArCalibrationOffset.signed(offsetDeg, "°", 1)}" +
                " GNSS轨迹航向=${fmtDeg(gnssHeadingDeg)}°（首次对齐已建立，此后偏差走漂移校偏）"
        )
        return true
    }

    /**
     * 陀螺在线漂移校偏（D2.5 任务 2）：把行走 GNSS 轨迹算出的漂移量写回对齐基准。
     *
     * @param driftDeg 渲染朝向比真实行进方向多出来的角度（度）；`新基准 = 旧基准 − drift`
     *
     * 与 [commitOneTapAlign] 的区别：
     * - 一键对齐是**人工**找基准（用户拖线贴桥边），幅度可以很大，清补偿；
     * - 本方法是**自动**按 GNSS 纠漂，幅度被 `GyroDriftTracker` 夹在 ±8°，
     *   且**不动补偿**（补偿是用户的手工微调，不该被自动逻辑抹掉）。
     *
     * 只在无磁模式生效：磁力计模式的绝对基准来自磁力计，纠漂会把磁畸变当成漂移改掉。
     * 未对齐时直接忽略——没有基准就没有"漂移"这个概念。
     */
    fun applyDriftCorrection(driftDeg: Double) {
        if (!driftDeg.isFinite()) return
        if (headingModePrefs.mode.value !=
            com.example.xiaofucamera.core.ar.HeadingMode.GYRO
        ) {
            return
        }
        val source = com.example.xiaofucamera.core.GameRotationSource
        val current = source.headingOffsetDeg.value ?: return
        val next = com.example.xiaofucamera.core.ar.GameRotationMath
            .normalizeSigned(current - driftDeg)
        source.setHeadingOffset(next, source.lastGnssHeadingDeg)
        Log.i(
            "XC_Render",
            "陀螺漂移校偏：修正 ${ArCalibrationOffset.signed(driftDeg, "°", 1)}" +
                " 对齐基准 ${ArCalibrationOffset.signed(current, "°", 1)}" +
                " → ${ArCalibrationOffset.signed(next, "°", 1)}" +
                "（补偿保持 ${ArCalibrationOffset.signed(_arCalibration.value.headingDeg, "°", 1)}）"
        )
    }

    /**
     * 一键「对齐桥边」（D2.5 任务 3；v0.2.6 / P0-1 重写）。
     *
     * ## 旧实现为什么必须换掉（0.2.5 现场实测）
     *
     * 旧代码只做 `新基准 = 旧基准 − 补偿`。**未对齐时旧基准是 0**，于是点一下 =
     * `0 − 0 = 0`：不产生任何信息，只是把陀螺**随机的零点**宣布为真北，然后
     * `aligned = true` 开始画一条自信的歪线。陀螺零点每次启动在 0~360° 均匀分布，
     * 只有 ±10° 内的启动看着正常——这正是现场"约 5/6 概率进不去"的机理。
     *
     * ## 现在的两种语义（由 [com.example.xiaofucamera.core.ar.OneTapAlign] 判定）
     *
     * - **未对齐** → 用磁力计真北定基准：`基准 = 磁真北 − 陀螺原始`。这是真的把两路
     *   独立姿态源对上了；拿不到磁罗盘读数就**拒绝**（宁可继续不画环，也不猜）。
     * - **已对齐** → 把手工补偿并入基准：`基准 = 旧基准 − 补偿`，补偿归零。
     *   这样"拧到贴住桥边"的那点量被吸收进基准，**后面继续转手机时依然生效**。
     *
     * 磁力计模式下本操作无意义（磁北是绝对基准，补偿本身就是对齐结果），直接拒绝。
     */
    fun commitOneTapAlign() {
        val mode = headingModePrefs.mode.value
        val source = com.example.xiaofucamera.core.GameRotationSource
        val compass = com.example.xiaofucamera.core.DeviceOrientationSource.orientation.value
        val decision = com.example.xiaofucamera.core.ar.OneTapAlign.decide(
            isGyroMode = mode == com.example.xiaofucamera.core.ar.HeadingMode.GYRO,
            gyroRawDeg = source.rawAzimuthDeg.value,
            // 必须用**真北**（含磁偏角）：投影的 ENU 以真北为 +Y，喂磁北会整层偏一个磁偏角
            compassAzimuthDeg = if (compass.valid) compass.trueAzimuth.toDouble() else Double.NaN,
            compassValid = compass.valid,
            currentOffsetDeg = source.headingOffsetDeg.value,
            compensationDeg = _arCalibration.value.headingDeg
        )
        if (!decision.accepted) {
            Log.w(
                "XC_Render",
                "一键对齐：${decision.note}" +
                    "（陀螺原始=${fmtDeg(decision.gyroRawDeg)}" +
                    " 磁真北=${fmtDeg(decision.compassAzimuthDeg)}" +
                    " 磁偏角=${fmtDeg(compass.declinationDeg.toDouble())}）"
            )
            return
        }
        // 磁罗盘定的基准没有 GNSS 航向参与，这一列必须写空，不能沿用上一次行走校准的值
        val gnssHeading = if (decision.kind ==
            com.example.xiaofucamera.core.ar.OneTapAlign.Kind.FROM_COMPASS
        ) {
            Double.NaN
        } else {
            source.lastGnssHeadingDeg
        }
        source.setHeadingOffset(decision.offsetDeg, gnssHeading)
        if (decision.clearCompensation) {
            _arCalibration.value = _arCalibration.value.copy(headingDeg = 0.0)
        }
        Log.i(
            "XC_Render",
            "一键对齐：${decision.note}" +
                "（磁偏角=${fmtDeg(compass.declinationDeg.toDouble())}°" +
                if (compass.declinationDeg == 0f) "＝尚未拿到定位，基准为磁北" else "" +
                "；此后转 180° 应保持平行，残差以肉眼对桥边为准）"
        )
        com.example.xiaofucamera.core.log.FieldLog.write(
            "XC_Render",
            "一键对齐：${decision.note}"
        )
    }

    /** 日志用的角度格式（NaN 显示成 `—`，避免打印 `NaN°` 让人以为是坏值）。 */
    private fun fmtDeg(v: Double): String =
        if (v.isFinite()) String.format(java.util.Locale.ROOT, "%.1f", v) else "—"

    /**
     * 用当前定位标定 3D 桥面基准点（v0.2.6 / P0-2）。
     *
     * `datum = 相机高程 − 机高`，也就是**脚下地面**；站在桥面上标定即桥面。
     *
     * ⚠️ 站在岸上标定等于把基准标到岸上，整条 3D 线会整体偏移一个岸桥高差——
     * 面板文案必须写明"站到桥面上再标"。
     *
     * @return 是否成功（无海拔 / 无定位时返回 false，由界面提示原因）
     */
    fun calibrateBridgeDatumHere(): Boolean {
        val fix = locationRepository.location.value
        val alt = fix?.altitudeMeters
        if (fix == null) {
            // v0.2.7 / P0-3：失败也必须落现场日志。原来只走 `Log.w` 进 logcat，
            // 现场回来一查日志**什么都没有**——分不清"没点"、"点了没生效"、
            // "点了失败"，第 2 次上桥就卡在这上面（面板里的小字反馈在滚动区外看不见）。
            Log.w("XC_Render", "3D 桥面基准：标定失败——当前无定位")
            com.example.xiaofucamera.core.log.FieldLog.write(
                "XC_Render",
                "3D 桥面基准：标定失败——当前无定位（等定位出现后再点）"
            )
            return false
        }
        if (alt == null || !alt.isFinite()) {
            Log.w("XC_Render", "3D 桥面基准：标定失败——本次定位不含海拔")
            com.example.xiaofucamera.core.log.FieldLog.write(
                "XC_Render",
                "3D 桥面基准：标定失败——本次定位不含海拔" +
                    "（华为 Android 10 常见；换到空旷处等 GPS 拿到海拔再点）"
            )
            return false
        }
        val datumAlt = com.example.xiaofucamera.core.ar.GroundPlane
            .groundElevationForArM(
                alt,
                com.example.xiaofucamera.core.ar.GroundPlane.DEFAULT_HANDHELD_HEIGHT_M
            )
        bridgeDatumPrefs.set(
            com.example.xiaofucamera.core.ar.BridgeDatum(
                altitudeM = datumAlt,
                latDeg = fix.latitude,
                lonDeg = fix.longitude,
                calibratedAtMillis = System.currentTimeMillis()
            )
        )
        com.example.xiaofucamera.core.log.FieldLog.write(
            "XC_Render",
            String.format(
                java.util.Locale.ROOT,
                "3D 桥面基准：已标定 %+.2fm（相机 %.1fm − 机高 %.1fm）",
                datumAlt,
                alt,
                com.example.xiaofucamera.core.ar.GroundPlane.DEFAULT_HANDHELD_HEIGHT_M
            )
        )
        return true
    }

    /** 清除 3D 桥面基准（回到"跟随相机高程"，最稳但不可跨启动对位）。 */
    fun clearBridgeDatum() {
        bridgeDatumPrefs.clear()
        com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", "3D 桥面基准：已清除")
    }

    /**
     * AR 现场微调：按步进改偏移（v0.2.4 批复三）。
     *
     * 夹范围与量化都在
     * [com.example.xiaofucamera.core.ar.ArCalibrationOffset] 里做，
     * 这里只负责换状态，保证"界面能按出的值"与"管线吃的值"永远同一个来源。
     *
     * 朝向轴改完立即落库（见 [arCalibration] 的两个轴生命周期差异）；高度轴只在内存。
     */
    fun stepArCalibration(
        axis: ArCalibrationAxis,
        steps: Int
    ) {
        if (steps == 0) return
        val gyroMode = headingModePrefs.mode.value ==
            com.example.xiaofucamera.core.ar.HeadingMode.GYRO
        _arCalibration.value = when (axis) {
            // 朝向范围与粒度随模式变（v0.2.6 / P0-1）：磁力计读数已是绝对航向，±10 / 0.1° 够用；
            // 陀螺读数是**相对任意零点**，需要时可以差 0~360°，±10 会把人卡死
            // （现场实测需要 +156.1°，步进器上限 10° → 既无一键对齐、手动又不够量）。
            // 粒度同步放到 1°：范围开到 180 却留 0.1° 粒度，等于要按 1560 次，仍然没用。
            ArCalibrationAxis.HEADING -> _arCalibration.value.stepHeading(
                steps,
                if (gyroMode) {
                    ArCalibrationOffset.GYRO_HEADING_RANGE_DEG
                } else {
                    ArCalibrationOffset.HEADING_RANGE_DEG
                },
                if (gyroMode) {
                    ArCalibrationOffset.GYRO_HEADING_STEP_DEG
                } else {
                    ArCalibrationOffset.HEADING_STEP_DEG
                }
            )

            ArCalibrationAxis.HEIGHT ->
                _arCalibration.value.stepHeight(steps)
        }
        if (axis == ArCalibrationAxis.HEADING && !gyroMode) {
            // 无磁模式下这个补偿是"相对当前对齐基准的临时微调"，不是设备常量，
            // 落库只会在下次磁力计模式里变成错误值——所以只在磁模式持久化
            persistHeading(_arCalibration.value.headingDeg)
        }
        stampCalibration(
            "步进 ${axis.name} $steps 步"
        )
    }

    /**
     * AR 水平平移（v0.2.8 / P1-3）：按**世界坐标**叠加一次相机位移（米）。
     *
     * ## 为什么是相机位移而不是"改要素坐标"
     *
     * 投影只看相对位置，"相机左移 1.5m"与"要素右移 1.5m"在数学上完全等价。
     * 改相机只有一处（[ArCalibrationOffset.shiftedLonLat] 在构位姿时调用），
     * 距离读数与视锥剔除会一起跟着变；改要素要动 2D/3D 两条投影路径，
     * 还会让"地图上的位置"与"实景里的位置"分裂。
     *
     * ## 为什么参数是东/北而不是"左右"
     *
     * "左右"依赖当时的朝向，人一掉头就反了；而 GPS 偏差与要素绘制误差都是世界坐标里的
     * 固定量。换算在界面层做（[ArCalibrationOffset.cameraShiftForLateral]），
     * 用当时的渲染航向，换算一次之后转手机仍然对。
     *
     * ## 不落盘
     *
     * 与高度同口径：平移量是"这一场、这一块地的偏差"，换块地必变，存下来只会在下一场
     * 变成新的错误（把线整体推偏 1.5m，现场会直接判成"投影坏了"）。
     */
    fun shiftArHorizontal(eastM: Double, northM: Double) {
        if (!eastM.isFinite() || !northM.isFinite()) return
        if (eastM == 0.0 && northM == 0.0) return
        val before = _arCalibration.value
        val after = before.addShift(eastM, northM)
        if (after == before) return
        _arCalibration.value = after
        Log.i(
            "XC_Render",
            "水平平移：${before.shiftDisplay()} → ${after.shiftDisplay()}" +
                "（增量 东${ArCalibrationOffset.signed(eastM, "m", 2)}" +
                " 北${ArCalibrationOffset.signed(northM, "m", 2)}）"
        )
        stampCalibration("水平平移")
    }

    /**
     * 一键归零（r47 批复二.5：面板角落的「归零」文字按钮）。
     *
     * **同时清掉持久化值**：归零的语义是"这台机器在这个场合不需要修正了"，
     * 若只清内存，下次启动旧值又回来，现场会看到"归零了但重启又偏了"。
     *
     * 只在两项**都**回到 0 时算归零；本来全 0 时不再打日志（界面那时也不显示按钮），
     * 避免"点了没反应"的日志噪声。日志单独一条 `校准偏移归零` 是为了让现场
     * 事后能凭 logcat 对上"这张截图之前有没有归零过"。
     */
    fun resetArCalibration() {
        val before = _arCalibration.value
        _arCalibration.value = ArCalibrationOffset()
        val gyro = headingModePrefs.mode.value ==
            com.example.xiaofucamera.core.ar.HeadingMode.GYRO
        if (!gyro) {
            headingCalibrationPrefs.clear()
        }
        Log.i(
            "XC_Render",
            "校准偏移归零：朝向 ${before.headingDisplay()} → 0.0° 高度 ${before.heightDisplay()} → 0.0m" +
                if (gyro) {
                    "（无磁模式：只清临时微调，对齐基准保留；磁力计持久化值未动）"
                } else {
                    "（持久化值已清）"
                }
        )
        // 归零同时作废锚点：锚点承载的正是这些偏移，偏移没了锚点就是错的
        if (_arAnchor.value != null) {
            _arAnchor.value = null
            _arAnchorFreshness.value = AnchorFreshness.NONE
            Log.i("XC_Render", "手动锚点已作废（随校准归零）")
        }
        stampCalibration("归零")
    }

    /**
     * 应用行走方向校准（D2）解出的朝向偏移。
     *
     * 只写朝向轴，**不动高度**：行走解只能观测到水平方向，对"地面高差"一无所知，
     * 顺手把高度清掉等于丢掉了现场已经拧好的另一轴。
     *
     * 量化与夹范围都在 [ArCalibrationOffset.withHeading] 里（与步进器同一口径）；
     * 这里额外打一条 `XC_Render`，把「解算值 → 实际生效值」一并记下来——
     * 超出 ±10° 被夹取时，日志与界面都能看出差了多少，不会被静默吞掉。
     *
     * @param solution 行走解（含来源/置信度/σ，只用于日志与追溯）
     * @param appliedHeadingDeg 解算出的朝向偏移（度）
     */
    fun applyWalkCalibration(solution: CalibrationSolution, appliedHeadingDeg: Double) {
        // ---- 无磁模式：走线解 = 初始对齐偏移（不是标量补偿）----
        // 陀螺的方位角是"相对零点"的，走线解出的"陀螺均值 − 行进航向"正是让
        // raw + 偏移 = 真北 的那个偏移。写进 GameRotationSource 后**补偿保持 0**，
        // 于是转手机时偏移持续生效（这是"对齐一次、掉头仍准"的关键）。
        if (headingModePrefs.mode.value ==
            com.example.xiaofucamera.core.ar.HeadingMode.GYRO
        ) {
            com.example.xiaofucamera.core.GameRotationSource
                .setHeadingOffset(appliedHeadingDeg)
            _arCalibration.value = _arCalibration.value.copy(headingDeg = 0.0)
            Log.i(
                "XC_Render",
                "无磁对齐应用：${solution.displayText()}" +
                    " → 对齐基准=${ArCalibrationOffset.signed(appliedHeadingDeg, "°", 1)}" +
                    " 补偿=0.0°（不持久化：陀螺零点每次启动都变）"
            )
            return
        }
        val before = _arCalibration.value
        val after = before.withHeading(appliedHeadingDeg)
        _arCalibration.value = after
        // 朝向轴立即落库：走线解算出的主要是设备级偏差，重启后仍应生效
        // （落库同时记下位置与磁档位，供下次启动的作用域判定使用）
        persistHeading(after.headingDeg)
        // 夹取判定看**解算原值**是否越界，不能拿 after 与 quantize 比（两者必然相等）
        // 走线解用独立范围（±30°）而不是人工步进器的 ±10°：解算值有 σ 背书，
        // 而真实罗盘偏差超过 10° 并不罕见，用 10° 夹会把"能算对"的结果夹成"总是差几度"
        val range = ArCalibrationOffset.WALK_HEADING_RANGE_DEG
        val clamped = appliedHeadingDeg < range.start - 1e-9 || appliedHeadingDeg > range.endInclusive + 1e-9
        Log.i(
            "XC_Render",
            "行走校准应用：${solution.displayText()}" +
                " 解算朝向=${ArCalibrationOffset.signed(appliedHeadingDeg, "°", 1)}" +
                " 生效=${after.headingDisplay()}" +
                (if (clamped) "（超出走线解范围 ±30°，已夹取）" else "") +
                " 原=${before.headingDisplay()} 已持久化" +
                "（档位=${solution.tier.label}；单程落位不承诺调头后同样准）"
        )
    }

    // ================= 任务 7：世界原点 / 锚点 / 锁线 =================

    /**
     * 记一次「校准偏移写入」（7.0 日志要求）。
     *
     * 为什么单独一个时间戳：现场事后要回答"这个偏移是什么时候写进去的"。
     * logcat 自带时间，但 CSV 是脱离 logcat 单独导出的——只有把时刻写进 CSV 的
     * `note` 行，分析时才能把"偏移变了"与"位置跳了"对上同一时刻。
     */
    private fun stampCalibration(reason: String) {
        val now = System.currentTimeMillis()
        _arCalibrationStampMillis.value = now
        Log.i(
            "XC_Render",
            "校准写入：$reason 时间=${com.example.xiaofucamera.core.ar.ArSyncLogger.isoTime(now)}" +
                " 偏移=${_arCalibration.value.headingDisplay()}/${_arCalibration.value.heightDisplay()}" +
                "/${_arCalibration.value.shiftDisplay()}"
        )
    }

    /**
     * 以当前定位为世界原点（任务 7.1，手动，单帧）。
     *
     * ## 为什么给"手动"留入口
     *
     * 自动采集要求"静止 + 精度达标 + 连续 10~20 秒"，现场经常不满足（风大、桥面车流、
     * 刚开机还没收敛）。此时用户明知道"我站的地方是准的"，应该能直接按一下。
     * 代价是原点误差 = 单帧误差（±3m），所以日志必须把 `来源=MANUAL 样本=1` 写清楚，
     * 事后判读时才知道这一场的绝对基准有多可信。
     */
    fun setArOriginHere() {
        // 0.8.2-②（§3.6 单一来源）：点击路径与状态行同源——用最新**新解**判门，
        // 缓存重投递期间点击与屏显看到的是同一份解，不再出现"屏上说受阻、
        // 点下去用另一份缓存解过了门"的两个裁判。
        // 0.8.7（R44 G2）：当前位置若为降级帧（网络兜底），点击路径也必须用同一帧判拒，
        // 不能再回落到 lastNewFix 的旧 GPS 绕过（状态行/点击单一来源 §3.6）。
        val currentFlowFix = locationRepository.location.value
        val fix = if (currentFlowFix?.degraded == true) currentFlowFix else displayFix()
        if (fix == null) {
            Log.w("XC_Render", "世界原点设定被拒：当前无定位")
            com.example.xiaofucamera.core.log.FieldLog.write(
                "XC_Render", "世界原点设定被拒：当前无定位"
            )
            // v0.3.7：冷启动前 30 秒大量是这一种（门控压根没参与判定）。
            // 单独记成 rejectNoFix，避免事后被误读成"精度门拦的"。
            logOriginGate(ArOriginGateLog.noFix(coldStartElapsedMs()), warn = true)
            // v0.5.0（TestMode ④）：无定位也算一次"点了原点"，否则 ④ 的
            // "第一次被拒第二次成功"在冷启动场景下会漏掉第一次点击。
            // R2（v0.5.7）：已有原点时这次点击没有写新原点 → 旧原点沿用，显式记下来。
            TestModeRecorder.onMark(
                TestMark.OriginTap(
                    accepted = false,
                    rejectedBy = "NO_FIX",
                    thawJumpM = Double.NaN,
                    fixAgeMillis = -1L,
                    wallMillis = System.currentTimeMillis(),
                    originKept = arOrigin.value != null,
                    originKeptReason = "NO_FIX"
                )
            )
            _errorMessage.update { "原点未设定：还没有定位" }
            return
        }
        // ---- 0.8.2-③（12-16 破案，拍板四条之 ③）：站定采集中再点「原点」= 提示而非重启 ----
        // 12-16 现场：状态行反相闪烁诱导用户 5 分钟连点 12 次，每次走到这里
        // start()=reset() 清零——样本永远 <8、计时永远 <30s（"倒计时不走、样本恒 0"的直接原因）。
        // 采集中要点只提示；要放弃等作废（移动/精度/断解/60s 到点）自然收束。
        if (originSampler.isRunning) {
            val text = "站定采集中再点「原点」：不重启不清零（继续站定即可；" +
                "cachedSkip=${newFixGate.cachedSkip}）"
            Log.i("XC_Render", text)
            com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
            TestModeRecorder.onMark(
                TestMark.OriginTap(
                    accepted = false,
                    rejectedBy = "SAMPLER_RUNNING",
                    thawJumpM = Double.NaN,
                    fixAgeMillis = -1L,
                    wallMillis = System.currentTimeMillis(),
                    originKept = arOrigin.value != null,
                    originKeptReason = "SAMPLER_RUNNING"
                )
            )
            _errorMessage.update { "站定采集中：请继续站定，不要重复点「原点」" }
            return
        }
        // ---- 0.8.5 记录制（R40，12-17 拍板）：点即设，不再审批 ----
        // 12-17 首趟实证（tem/d92/field4_1217/）：门放行 8 次、采集段作废门作废 7 次、
        // 0 次写入——速度判据在多径下不可自救。拍板：手机单点 GPS 不承担绝对精度，
        // 原点门停止参数迭代；单点链路降级为「记录 + 低精度标识」的相对引导/备用；
        // 绝对精度由 RTK 固定解兜底（V2/里程碑 1）。站定采集 30s 流程随之退役。
        // 记录制底线（显示/点击同源，见 ArOriginGate.recordRejection）：自报 acc ≤5m
        // （12-17 修正口径，与质量门同值）+ 0.8.11（R47）补齐缓存解红线——定位源关闭/解龄>30s 陈旧解拒写；
        // 0.8.12（拍板甲）拒因优先级：定位源关闭 → 降级帧（网络降级/AR已冻结）→ 解龄>30s → 精度>5m；
        // 速度/离散/指纹仍不阻断。
        val isReset = arOrigin.value != null
        val age = fixAgeMillisOf(fix)
        // 0.8.11（R47）：点击时查系统定位开关 + 解龄——定位源关闭/解龄>30s 属陈旧解，按缓存解红线拒写。
        val sourceEnabled = locationRepository.isLocationSourceEnabled()
        val recordRej = com.example.xiaofucamera.core.ar.ArOriginGate.recordRejection(
            fix.accuracyMeters.toDouble(),
            degraded = fix.degraded,
            fixAgeMillis = age,
            locationSourceEnabled = sourceEnabled
        )
        if (recordRej != null) {
            val ageText = if (age >= 0) "${age / 1000}s" else "未知"
            val keepText = if (isReset) " · 旧原点沿用（originKept=true）" else ""
            val text = when {
                !sourceEnabled -> String.format(
                    java.util.Locale.ROOT,
                    "世界原点记录被拒：定位已关闭，不能设原点（精度=%.1fm 解龄=%s 定位源=关闭）%s",
                    fix.accuracyMeters.toDouble(), ageText, keepText
                )
                fix.degraded || recordRej == com.example.xiaofucamera.core.ar.OriginRejection.LOCATION_DEGRADED -> String.format(
                    java.util.Locale.ROOT,
                    "世界原点记录被拒：网络降级/AR 线已冻结（provider=%s degraded=true 只供显示，不参与原点判定；精度=%.1fm 解龄=%s）%s",
                    fix.provider ?: "network",
                    fix.accuracyMeters.toDouble(), ageText, keepText
                )
                recordRej == com.example.xiaofucamera.core.ar.OriginRejection.FIX_TOO_OLD -> String.format(
                    java.util.Locale.ROOT,
                    "世界原点记录被拒：超过30秒无新解，不能设原点（精度=%.1fm 解龄=%s 定位源=开）%s",
                    fix.accuracyMeters.toDouble(), ageText, keepText
                )
                else -> String.format(
                    java.util.Locale.ROOT,
                    "世界原点记录被拒：%s（精度=%.1fm 解龄=%s）%s",
                    recordRej.label,
                    fix.accuracyMeters.toDouble(), ageText, keepText
                )
            }
            Log.w("XC_Render", text)
            com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
            logOriginGate(
                ArOriginGateLog.reject(
                    rejection = recordRej,
                    lonDeg = fix.longitude,
                    latDeg = fix.latitude,
                    accuracyM = fix.accuracyMeters.toDouble(),
                    speedMps = fix.speedMps,
                    positionHold = positionHoldTracker.isHolding,
                    holdFrames = positionHoldTracker.consecutiveFrames,
                    coldStartElapsedMs = coldStartElapsedMs(),
                    fixAgeMs = age
                ),
                warn = true
            )
            TestModeRecorder.onMark(
                TestMark.OriginTap(
                    accepted = false,
                    rejectedBy = recordRej.name,
                    thawJumpM = Double.NaN,
                    fixAgeMillis = age,
                    wallMillis = System.currentTimeMillis(),
                    originKept = isReset,
                    originKeptReason = recordRej.name
                )
            )
            _errorMessage.update {
                when {
                    !sourceEnabled ->
                        "原点未记录：定位已关闭，不能设原点 · 请先打开系统定位"
                    fix.degraded || recordRej == com.example.xiaofucamera.core.ar.OriginRejection.LOCATION_DEGRADED ->
                        "原点未记录：网络降级（只供显示，AR 线已冻结）· 等 GPS 新解再点"
                    recordRej == com.example.xiaofucamera.core.ar.OriginRejection.FIX_TOO_OLD ->
                        "原点未记录：超过30秒无新解，不能设原点 · 请等新解或移至开阔处"
                    else ->
                        "原点未记录：精度 " +
                            String.format(java.util.Locale.ROOT, "%.1f", fix.accuracyMeters.toDouble()) +
                            "m（需 ≤5m）· 等好解再点"
                }
            }
            return
        }
        // ---- 记录（12-17 修正口径）：窗口中位数 + 跳变剔除，lowPrecision=true ----
        // 点击解为锚；窗内距锚 >5m 的解不进中位数（跳变剔除保留）；最少 1 解（点即设）。
        // 离散/解龄/速度不再阻断；提示与日志带样本数与解龄（知情字段）。
        val nowMillis = System.currentTimeMillis()
        // 0.8.11（R47）：样本时间 = 解生成时刻（Location.time），不是点击时刻——
        // 否则窗内解龄恒报 0s（12-18 首趟 08:53 CSV/日志 失真）。
        val fixTimeMillis = fix.timeMillis.takeIf { it > 0L } ?: nowMillis
        val anchor = com.example.xiaofucamera.core.ar.OriginRecordWindow.Sample(
            lonDeg = fix.longitude,
            latDeg = fix.latitude,
            altM = fix.altitudeMeters?.toDouble() ?: Double.NaN,
            accuracyM = fix.accuracyMeters.toDouble(),
            atMillis = fixTimeMillis
        )
        originRecordWindow.onFix(anchor)
        val kept = originRecordWindow.keptSamples(anchor)
        val medLon = originRecordWindow.median(kept.map { it.lonDeg })
        val medLat = originRecordWindow.median(kept.map { it.latDeg })
        val medAlt0 = kept.mapNotNull { it.altM.takeIf { a -> a.isFinite() } }
        val medAcc = originRecordWindow.median(kept.map { it.accuracyM })
        val recordAge = originRecordWindow.newestAgeMillis(nowMillis)
        val origin = com.example.xiaofucamera.core.ar.ArOrigin(
            lonDeg = medLon,
            latDeg = medLat,
            altM = if (medAlt0.isNotEmpty()) originRecordWindow.median(medAlt0) else Double.NaN,
            accuracyM = medAcc,
            sampleCount = kept.size,
            establishedAtMillis = nowMillis,
            source = com.example.xiaofucamera.core.ar.ArOriginSource.MANUAL,
            lowPrecision = true
        )
        if (!originManager.updateOriginLocation(origin)) {
            val text = "世界原点记录被拒：坐标无效 ${fix.latitude},${fix.longitude}"
            Log.w("XC_Render", text)
            com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
            return
        }
        // 接受即落库（重启沿用）+ 本次不再是"沿用上次"
        originPrefs.save(origin)
        _arOriginRestored.value = false
        _arOriginReadiness.value = readinessFor(displayFix())
        TestModeRecorder.onMark(
            TestMark.OriginChanged(origin.lonDeg, origin.latDeg, System.currentTimeMillis())
        )
        TestModeRecorder.onMark(
            TestMark.OriginTap(
                accepted = true,
                rejectedBy = "",
                thawJumpM = Double.NaN,
                fixAgeMillis = age,
                wallMillis = System.currentTimeMillis(),
                originReset = isReset,
                originResetReason = if (isReset) com.example.xiaofucamera.core.ar.OriginEditPolicy.RESET_REASON_MANUAL else ""
            )
        )
        val logText = buildString {
            append(if (isReset) "世界原点重设（单点记录）" else "世界原点设定（单点记录）")
            append("：").append(origin.logText())
            append(" 样本=").append(kept.size).append("（10s 窗口分量中位数，跳变剔除>5m）")
            append(" 窗内解龄=").append(if (recordAge >= 0) "${recordAge / 1000}s" else "未知")
            append("（知情字段，记录制不阻断）")
        }
        Log.i("XC_Render", logText)
        com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", logText)
        logOriginGate(
            ArOriginGateLog.accept(
                source = com.example.xiaofucamera.core.ar.ArOriginSource.MANUAL,
                lonDeg = origin.lonDeg,
                latDeg = origin.latDeg,
                accuracyM = origin.accuracyM,
                speedMps = fix.speedMps,
                positionHold = positionHoldTracker.isHolding,
                holdFrames = positionHoldTracker.consecutiveFrames,
                speedGateBypassed = false,
                sampleCount = 1,
                coldStartElapsedMs = coldStartElapsedMs(),
                fixAgeMs = age,
                // v0.6.0（R9）：缺省值一旦省略，事后分不清"不是重设"与"旧版本日志"。
                originReset = isReset,
                originResetReason = if (isReset) com.example.xiaofucamera.core.ar.OriginEditPolicy.RESET_REASON_MANUAL else ""
            )
        )
        // R10：写入成功必须说一句话，且明说低精度兜底路径
        _errorMessage.update {
            "原点已设（低精度 " + kept.size + " 解中位数 精度 " +
                String.format(java.util.Locale.ROOT, "%.1f", medAcc) + "m" +
                (if (recordAge in 0..9999) "" else "，最新解 " + (if (recordAge >= 0) "${recordAge / 1000}s" else "?") + " 前") +
                "）：低精度基准——图斑位置仅供参考，可用「平移锚点」校正"
        }
    }

    /**
     * 站定采集完成（或低精度确认后）写原点（V1.5-004 / P0-2）。
     *
     * 写入值 = 采集窗内合格样本的**分量中位数**（经/纬/海拔各自取中位数；
     * 均值/中位数压随机抖动、压不掉系统偏差——低精度原点写入后状态行会提示
     * 「建议用 7.3 平移锚点微调」）。Q2：不改枚举，仍 `source=MANUAL` + `sampleCount=N`。
     */
    private fun writeStationaryOrigin(
        w: com.example.xiaofucamera.core.ar.StationaryOriginSampler.Result.Write,
        lowPrecision: Boolean
    ) {
        val isReset = arOrigin.value != null
        val origin = ArOrigin(
            lonDeg = w.lonDeg,
            latDeg = w.latDeg,
            altM = w.altM ?: Double.NaN,
            accuracyM = w.accuracyM,
            sampleCount = w.sampleCount,
            establishedAtMillis = System.currentTimeMillis(),
            source = ArOriginSource.MANUAL,
            lowPrecision = lowPrecision
        )
        if (!originManager.updateOriginLocation(origin)) {
            Log.w("XC_Render", "世界原点设定被拒：坐标无效 ${w.latDeg},${w.lonDeg}")
            return
        }
        originSampler.abort()
        _originStationaryHint.value = null
        _arOriginProgress.value = 0.0
        // 任务 1.2：接受即落库（重启沿用）+ 本次不再是"沿用上次"
        originPrefs.save(origin)
        _arOriginRestored.value = false
        _arOriginReadiness.value = readinessFor(displayFix())
        TestModeRecorder.onMark(
            TestMark.OriginChanged(origin.lonDeg, origin.latDeg, System.currentTimeMillis())
        )
        val text = buildString {
            append(if (isReset) "世界原点重设（站定中位数）" else "世界原点设定（站定中位数）")
            append("：").append(origin.logText())
            append(" 样本=").append(w.sampleCount).append("（中位数）")
            append(" maxAcc=").append(
                String.format(java.util.Locale.ROOT, "%.1fm", w.maxAccuracyM)
            )
            append(" 采集时长=").append(w.elapsedMillis / 1000).append("s")
            // 0.8.2-①：本段吃到的缓存重投递帧数（验收口径：缓存解不入样）
            append(" cachedSkip=").append(newFixGate.cachedSkip)
            if (lowPrecision) {
                append(" 低精度原点=true（60s 最长等待到点，用户确认写入）")
            }
        }
        Log.i("XC_Render", text)
        com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
        // v0.3.7：成功也要留一行字段（与点击时那条门放行日志配对）
        logOriginGate(
            ArOriginGateLog.accept(
                source = ArOriginSource.MANUAL,
                lonDeg = origin.lonDeg,
                latDeg = origin.latDeg,
                accuracyM = origin.accuracyM,
                speedMps = locationRepository.location.value?.speedMps,
                positionHold = _arOriginReadiness.value.positionHold,
                holdFrames = _arOriginReadiness.value.holdFrames,
                speedGateBypassed = false,
                sampleCount = origin.sampleCount,
                coldStartElapsedMs = coldStartElapsedMs(),
                coldStartBypassDisabled = _arOriginReadiness.value.coldStartBypassDisabled,
                zeroSpeedFrames = _arOriginReadiness.value.zeroSpeedFrames,
                fixAgeMs = _arOriginReadiness.value.fixAgeMillis
            )
        )
        // v0.5.9（R10）：写入成功必须说一句话；低精度原点必须带补救提示（Q4 注释）
        _errorMessage.update {
            if (lowPrecision) {
                "原点已设（低精度 ${origin.sampleCount} 个解中位数）：建议用「平移锚点」微调"
            } else {
                ArOriginReadiness.acceptedText(origin.accuracyM, reset = isReset)
            }
        }
    }

    /**
     * 低精度原点确认（Q4）：60s 最长等待到点后弹出的确认框里点「仍要设」。
     * ⛔ 这是低精度原点**唯一**的写入路径——不确认不写（禁止静默放行）。
     */
    fun confirmLowPrecisionOrigin() {
        val pending = _pendingLowPrecisionOrigin.value ?: return
        _pendingLowPrecisionOrigin.value = null
        val w = originSampler.medianWrite(pending.elapsedMillis)
        if (w == null) {
            val text = "低精度原点写入失败：样本已不满足下限（样本=${originSampler.sampleCount}）"
            Log.w("XC_Render", text)
            com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
            originSampler.abort()
            _originStationaryHint.value = null
            return
        }
        writeStationaryOrigin(w, lowPrecision = true)
    }

    /** 低精度原点确认框点「取消」：丢弃本次采集（旧原点沿用）。 */
    fun cancelLowPrecisionOrigin() {
        val pending = _pendingLowPrecisionOrigin.value ?: return
        _pendingLowPrecisionOrigin.value = null
        originSampler.abort()
        _originStationaryHint.value = null
        _arOriginProgress.value = 0.0
        val text = "低精度原点：用户取消（样本=${pending.sampleCount} 精度=" +
            String.format(java.util.Locale.ROOT, "%.1fm", pending.accuracyM) +
            "）→ 旧原点沿用"
        Log.i("XC_Render", text)
        com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
    }

    /**
     * 启动恢复：有持久化原点就默认沿用（任务 1.2）。
     *
     * ## 为什么不做自动失效判定（与朝向偏移不同）
     *
     * 朝向偏移是设备/环境属性，换场地必变，所以 `CalibrationRestorePolicy` 给了
     * 12 小时/200m/磁档位三道门槛；原点是**这一场作业的基准**，是否还适用只有现场知道。
     * 用户裁定"默认沿用、手动重设入口保留"，所以这里只恢复 + 在面板写「沿用上次原点」，
     * 把"上次是什么时候、什么精度"如实摆出来，判定交给用户。
     *
     * ## 为什么恢复后不会再出现采原点进度条
     *
     * [feedArOriginCapture] 首行 `origin != null` 即返回——原点一恢复，自动采集整条不启动。
     */
    private fun restoreArOrigin() {
        val saved = originPrefs.load() ?: return
        if (!originManager.updateOriginLocation(saved)) return
        _arOriginRestored.value = true
        _arOriginReadiness.value = readinessFor(displayFix())
        val text = "世界原点沿用上次：${saved.logText()}"
        Log.i("XC_Render", text)
        com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
    }

    /** 清空世界原点 → 退回 v0.2.8 的纯 GPS 行为（可回退，不需要重装旧包）。 */
    fun clearArOrigin() {
        if (originManager.getOriginLocation() == null) return
        originManager.clear()
        _arAnchor.value = null
        _arAnchorFreshness.value = AnchorFreshness.NONE
        originCapture.reset()
        _arOriginProgress.value = 0.0
        // 清原点通常意味着换场地：上一场的"位置保持"状态不能带到新一场来判定
        positionHoldTracker.reset()
        // v0.3.9：指纹与冻结基准同样属于"上一场"，一并清掉
        fixFingerprintTracker.reset()
        freezeThawGuard.reset()
        // 落库也要清：否则下次启动又把刚清掉的原点恢复回来
        originPrefs.clear()
        _arOriginRestored.value = false
        _arOriginReadiness.value = readinessFor(displayFix())
        val text = "世界原点已清空：退回原始 GPS 行为（位置=原始定位+平移）"
        Log.i("XC_Render", text)
        com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
    }

    /**
     * 切换位置锁定模式（任务 7.4 的「锁线」开关）。
     *
     * 一个按钮循环三态（`跟随 → 锁线 → 原始`）：面板只有 136dp 宽，
     * 放三个按钮会把已有的平移步进器挤掉。
     */
    fun cyclePositionLockMode() {
        val before = positionLockPrefs.mode.value
        val after = before.next()
        positionLockPrefs.set(after)
        val text = "位置锁定模式：${before.display()} → ${after.display()}" +
            when (after) {
                PositionLockMode.STAY -> "（位置完全不动，仅手动平移生效）"
                PositionLockMode.ALWAYS -> "（每帧跟随 GPS，用于观察原始抖动）"
                PositionLockMode.HYBRID -> "（静止慢修正 0.05m/s，移动跟随）"
            }
        Log.i("XC_Render", text)
        com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
    }

    /**
     * 采集进度的**定时器驱动**（v0.3.4，1s 一跳）。
     *
     * ## 为什么必须与定位回调解耦
     *
     * 原实现的进度只写在 [feedArOriginCapture] 里，而那个函数由"新定位点到达"触发。
     * 桥上实测的卡 30% 就是：芯片进入位置保持 → 不再产生新解 → 回调不来 →
     * `progress()` 再没被求值 → 界面永远停在 30%，而用户以为还在采。
     * 进度是**时间函数**，就该由时钟驱动，不该寄生在数据事件上。
     *
     * ## 卡死降级出口
     *
     * 超过 [ArOriginCapture.STALL_TIMEOUT_MILLIS]（5 分钟）没有新样本 → 放弃本次采集
     * 并提示换位置。**不能"到点收口"**：此时手上的 3 个样本很可能是同一个粘滞解，
     * 取平均等于把粘滞解焊成原点（误差可达几十米，比不设更糟）。
     */
    private fun tickArOriginCapture() {
        // v0.3.6：位置保持跟踪 + 可设状态**由时钟驱动**，不再寄生在定位回调上。
        //
        // 为什么必须搬过来：`feedArOriginCapture` 挂在 `LaunchedEffect(currentLocation)` 上，
        // 而 StateFlow 只在上游值**不等于**上一帧时才发射。芯片位置保持时连续几十帧的
        // 坐标/精度/速度逐位相同，只在 `timeMillis` 上可能相同也可能不同——
        // 一旦被去重吞掉，采集器与 tracker 都收不到事件：样本不涨（进度卡 13%~63%），
        // tracker 也永远判不出"位置保持"（速度门不跳过 → 站着按 16 次全拒）。
        // 1s 一跳读「当前定位」是数据流无关的，这条链从此不受去重影响。
        refreshArOriginReadiness()
        // V1.5-004 / P0-2：站定采集的**断解提示**由时钟驱动（采样器只在有新解时被喂，
        // 断流期没有回调，STALLED 提示必须靠这里轮询摆出来）。
        if (originSampler.isRunning) {
            val nowElapsed = android.os.SystemClock.elapsedRealtime()
            _originStationaryHint.value = if (originSampler.isStalledAt(nowElapsed)) {
                "没有新解（等好解），计时已暂停"
            } else {
                _originStationaryHint.value ?: originSampler.progressText(
                    com.example.xiaofucamera.core.ar.StationaryOriginSampler.Tick(
                        com.example.xiaofucamera.core.ar.StationaryOriginSampler.Status.COLLECTING,
                        null, originSampler.sampleCount,
                        originSampler.spreadM(), originSampler.elapsedMillis(nowElapsed), 0
                    )
                )
            }
        }
        if (!originCapture.active) {
            // 未在采集：只负责把可能残留的进度归零，不产生任何日志
            if (_arOriginProgress.value != 0.0 && !originSampler.isRunning) {
                _arOriginProgress.value = 0.0
            }
            return
        }
        val now = System.currentTimeMillis()
        _arOriginProgress.value = originCapture.progress(now)
        if (!originCapture.isStalled(now)) return

        val stalledSec = originCapture.stalledForMillis(now) / 1000L
        val samples = originCapture.sampleCount
        originCapture.reset()
        _arOriginProgress.value = 0.0
        val text = "采原点放弃：${stalledSec} 秒无新定位解（已收 $samples 个样本）" +
            " → 位置解算不收敛，请走两步换个位置再点「原点」"
        Log.w("XC_Render", text)
        com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
        _errorMessage.update { "采原点卡住已放弃（${stalledSec}秒无新解）· 请换个位置再点「原点」" }
    }

    /**
     * 距进程启动的毫秒数（v0.3.7）。
     *
     * **唯一来源**是 `BenchProbe.onAppStart()` 存下的 `Application.onCreate` 时刻，
     * 与首屏口径共用同一套时钟。⛔ 这里不许再起"VM 创建时刻"之类的第二个基准：
     * 现场两个"启动耗时"对不上时，没人能判定哪个是对的。
     */
    private fun coldStartElapsedMs(): Long =
        com.example.xiaofucamera.core.bench.BenchProbe.sinceAppStartMs()

    /**
     * 该帧解的年龄（毫秒，v0.3.8）。
     *
     * `Location.time` 是**这份解被算出来的时刻**，重启后系统还回的缓存解带着上一进程的时间
     * ——这是"零速两帧"唯一区分不了、而时间能区分的东西（见 [ColdStartGate]）。
     *
     * - `timeMillis <= 0`（设备没给）→ [ColdStartGate.UNKNOWN_AGE]，不参与判定；
     * - 时钟被往回调导致负值 → 夹到 0（按"新鲜"处理，不能凭一个不合理的负数拒绝现场）。
     */
    private fun fixAgeMillisOf(fix: com.example.xiaofucamera.domain.model.GeoFix?): Long {
        val timeMillis = fix?.timeMillis ?: 0L
        if (timeMillis <= 0L) return ColdStartGate.UNKNOWN_AGE
        val age = System.currentTimeMillis() - timeMillis
        return if (age < 0L) 0L else age
    }

    /** 当前帧的冷启动判据输入（v0.3.8）。 */
    private fun coldStartGateFor(fix: com.example.xiaofucamera.domain.model.GeoFix?): ColdStartGate =
        coldStartGuard.snapshot(
            processAliveMillis = coldStartElapsedMs(),
            fixAgeMillis = fixAgeMillisOf(fix)
        )

    /**
     * 落一行门控结构化日志（v0.3.7）。
     *
     * logcat + 现场日志文件**都写**：外业常常只有事后拿到的 zip，没有当时的 logcat；
     * 只写 logcat 等于把取证面交给"有没有人在电脑前开着终端"。
     */
    private fun logOriginGate(line: String, warn: Boolean = false) {
        if (warn) Log.w(ArOriginGateLog.TAG, line) else Log.i(ArOriginGateLog.TAG, line)
        com.example.xiaofucamera.core.log.FieldLog.write(ArOriginGateLog.TAG, line)
    }

    /**
     * 当前帧的「能不能设原点」判定（**唯一实现**，v0.3.6）。
     *
     * 界面显示与按钮点击都走这里，所以两者不可能给出不同答案。
     * 入参全部取自"这一刻"：定位、速度、位置保持、现原点。
     *
     * 位置保持由 tracker 在 1s 定时器里喂（不在定位回调里喂，见 [tickArOriginCapture]），
     * 因此这里读到的 hold 状态最多滞后一拍——代价是"站着按可能要多等一秒"，
     * 换来的是"不再看运气看芯片是否被去重"。宁可多等一秒，也不要莫名其妙的拒绝。
     *
     * v0.3.8：冷启动窗口判据同样在这里拼进入参（[coldStartGateFor]）——按钮、界面、
     * 日志三处仍然只有一个结论，不会出现"界面说能设、日志说被冷启动拦了"。
     */
    private fun readinessFor(
        fix: com.example.xiaofucamera.domain.model.GeoFix?,
        // 0.8.5 记录制（R40）：两条一次性门随门制退役，参数保留只为不破调用点，恒忽略。
        @Suppress("UNUSED_PARAMETER") withOneShotGates: Boolean = false,
        @Suppress("UNUSED_PARAMETER") skipFingerprint: Boolean = false
    ): ArOriginReadiness {
        val current = originManager.getOriginLocation()
        // 记录制：rejection 只剩唯一底线（自报 acc ≤5m，12-17 修正口径），显示与点击共用
        // [ArOriginGate.recordRejection]（§3.6）——离散/解龄/速度/冷启动/指纹/解冻对
        // "能不能点"不再表态，状态行「受阻」只在 acc>5m 触发。
        // ⛔ [ArOriginReadiness.evaluate]（完整门制）保留给 core 单测与历史回放，不进实机路径。
        // 0.8.7（R44 G2）：降级帧（NETWORK 兜底）即使 acc≤5m 也拒——只供显示，
        // 不参与原点合格判定；状态行同源写「网络降级 · AR 线已冻结」。
        val degraded = fix?.degraded == true
        // 0.8.11（R47）：显示与点击同源——同传解龄与系统定位开关，状态行/点击不会各判各的。
        val recordRej = com.example.xiaofucamera.core.ar.ArOriginGate.recordRejection(
            fix?.accuracyMeters?.toDouble() ?: Double.NaN,
            degraded = degraded,
            fixAgeMillis = fixAgeMillisOf(fix),
            locationSourceEnabled = locationRepository.isLocationSourceEnabled()
        )
        return ArOriginReadiness(
            // ⚠️ 0.8.5 首趟实机抓漏（tem/d92/verify_085/）：漏传 hasOrigin → log 写入
            // 成功而状态行恒「原点:未设」。hasOrigin 必须与 originAge/LowPrecision 同源于
            // current（§3.6），不许默认 false。
            hasOrigin = current != null,
            hasFix = fix != null,
            rejection = recordRej,
            locationDegraded = degraded,
            accuracyM = fix?.accuracyMeters?.toDouble() ?: Double.NaN,
            speedMps = fix?.speedMps,
            positionHold = positionHoldTracker.isHolding,
            holdFrames = positionHoldTracker.consecutiveFrames,
            coldStart = coldStartGateFor(fix).copy(fixAgeMillis = fixAgeMillisOf(fix)),
            originRestored = _arOriginRestored.value,
            originAgeMillis = originAgeMillis(current),
            originLowPrecision = current?.lowPrecision ?: false
        )
    }

    /**
     * 现原点活了多久（毫秒，v0.6.0 / R9）；[ArOriginReadiness.ORIGIN_AGE_UNKNOWN] = 未知。
     *
     * ⛔ `establishedAtMillis <= 0` 一律当未知，**不许当成"刚刚"**：旧版本持久化下来的原点
     * 可能没有这一格，把它读成 0 会让状态行写「已设 0秒前」，比不说更误导。
     */
    private fun originAgeMillis(origin: com.example.xiaofucamera.core.ar.ArOrigin?): Long {
        val established = origin?.establishedAtMillis ?: 0L
        if (established <= 0L) return ArOriginReadiness.ORIGIN_AGE_UNKNOWN
        return (System.currentTimeMillis() - established).coerceAtLeast(0L)
    }

    /**
     * 用当前定位刷新可设状态（1s 定时器 + 每个定位回调都调）。
     *
     * 位置保持跟踪也在这里喂：**只在定时器里喂**，保证一个定位只算一帧（不会因为
     * 回调 + 定时器各喂一次而把 3 帧门槛变成 1.5 秒）。tracker 的语义此时是
     * "坐标连续不变 ≥3 秒"，比"3 个回调"更稳，也更贴近现场理解。
     *
     * v0.3.8：零速计数与"见过新鲜解"同样由这里喂（[ColdStartGuard]），口径与上面一致。
     */
    private fun refreshArOriginReadiness() {
        val fix = locationRepository.location.value
        // 0.8.7（R44 G2）：降级帧只供显示——不喂位置保持/冷启动/指纹/解冻跟踪器，
        // 否则网络 30m 解会触发冻结/解冻判据。仅刷新同源状态行。
        if (fix != null && !com.example.xiaofucamera.domain.location.FixSourcePolicy.qualifiesForGate(fix)) {
            _arOriginReadiness.value = readinessFor(fix)
            return
        }
        if (fix != null) {
            val holding = positionHoldTracker.onFix(fix.longitude, fix.latitude)
            coldStartGuard.onFrame(fix.speedMps, fixAgeMillisOf(fix))
            // v0.3.9：两条新判据的输入同样由这里喂（口径一致：一跳一帧）。
            // 顺序有意义——[freezeThawGuard] 要读**本帧**的 holding 才能判"刚解冻"。
            fixFingerprintTracker.onFrame(
                lonDeg = fix.longitude,
                latDeg = fix.latitude,
                accuracyM = fix.accuracyMeters.toDouble(),
                speedMps = fix.speedMps
            )
            freezeThawGuard.onFrame(
                lonDeg = fix.longitude,
                latDeg = fix.latitude,
                accuracyM = fix.accuracyMeters.toDouble(),
                holding = holding
            )
        }
        _arOriginReadiness.value = readinessFor(fix)
    }

    /**
     * 每帧喂一次原点相关链路（挂在 `LaunchedEffect(currentLocation)` 上）。
     *
     * ## V1.5-004 / Q3（12-15 R30 拍板）：**后台自动写原点停用**
     *
     * 旧链路（[ArOriginCapture] `AUTO_STATIC` 静止 10~20s 均值自动写）绕过了质量门与
     * 站定采集确认——"绕门写入路径不堵，P0-2 整套装了也白装"（拍板原话）。现在
     * **唯一入口 = 点击「原点」过门 → 站定采集**。历史 `AUTO_STATIC` 数据仍可读
     * （枚举保留，旧 CSV/日志不回改）。
     *
     * 本函数现在只做两件事：
     * 1. 每帧刷新可设状态（与按钮同判据）；
     * 2. 若站定采集中（[originSampler.isRunning]）把新解喂给采样器。
     */
    fun feedArOriginCapture(fix: com.example.xiaofucamera.domain.model.GeoFix?) {
        // v0.3.6：可设状态每帧刷一次（与按钮同一判据），放在"已有原点就早退"之前——
        // 已有原点时也要把"沿用上次 / 原点✓"的状态摆出来。
        //
        // ---- 0.8.2-①/②（12-16 破案，拍板四条之 ①②）----
        // GNSS 停产新解后 LocationManager 以 ~2Hz **交替重投递两份冻结缓存解**
        // （A=NETWORK acc30.0 / B=GPS acc4.9，Location.time 冻结）。旧链路每帧都当新解：
        // 采样器吃到缓存解（红线级风险）+ 状态行在「定位:正常↔超过30秒」间 0.35s 反相闪烁。
        // 现在先过 [newFixGate] 判新解：缓存帧只累计 cachedSkip，不喂采样器、不计连击；
        // 状态行/门改用 [displayFix]（最新新解）自然老化——三处同源（§3.6）。
        // 0.8.7（R44 G2，用户确认 1）：降级帧**绝不**进 newFixGate / originRecordWindow /
        // originSampler / lastNewFix；只更新同源状态行（屏显「网络降级 · AR 线已冻结」）。
        if (fix != null && com.example.xiaofucamera.domain.location.FixSourcePolicy.isDegraded(fix)) {
            _arOriginReadiness.value = readinessFor(fix)
            return
        }
        val isNewFix = fix != null && newFixGate.onFix(fix.timeMillis)
        if (isNewFix) {
            lastNewFix = fix
            // 0.8.5 记录制（R40）：新解进记录窗口（跳变剔除的数据源）。⛔ 只喂新解。
            originRecordWindow.onFix(
                com.example.xiaofucamera.core.ar.OriginRecordWindow.Sample(
                    lonDeg = fix.longitude,
                    latDeg = fix.latitude,
                    altM = fix.altitudeMeters?.toDouble() ?: Double.NaN,
                    accuracyM = fix.accuracyMeters.toDouble(),
                    // 0.8.11（R47）：记录解生成时刻（Location.time），窗口老化与"窗内解龄"按真实解龄。
                    atMillis = if (fix.timeMillis > 0L) fix.timeMillis else System.currentTimeMillis()
                )
            )
        }
        _arOriginReadiness.value = readinessFor(displayFix())
        // Q3：旧的自动采集整条停用（不喂 ArOriginCapture、不写原点）。
        if (fix != null) {
            if (isNewFix) {
                feedOriginSampler(fix)
            }
            // 缓存重投递帧：只刷显示，不喂采样器（样本不增长、坏精度连击不累计）。
            // 采样器没在跑时同样静默跳过——无副作用可记，cachedSkip 已在 gate 计数。
        } else {
            feedOriginSampler(null)
        }
    }

    /**
     * 站定采集中作废重来的速度阈值（m/s）：明显在走就不该凑样本。
     * 0.8.4 起与原点门 `ArOriginGate.MAX_SPEED_MPS`（0.5）同口径——原点链路统一 0.5
     * （两处独立常量 + 本注释声明，单测钉数值一致；依据 tem/d91 判读）。
     */
    private val ORIGIN_SAMPLER_ABORT_SPEED_MPS = 0.5

    /**
     * 0.8.2-①（12-16 破案）：新解判据——GNSS 停产新解后 LocationManager 以 ~2Hz
     * 重投递两份冻结缓存解，缓存帧**不喂采样器、不计坏精度连击**（否则站够 30s
     * 会把同一份缓存解以 spread=0 焊进原点）。判据本体在 [NewFixGate]，可测。
     */
    private val newFixGate =
        com.example.xiaofucamera.core.ar.NewFixGate()

    /**
     * 0.8.5 记录制写入窗口（R40 + 12-17 修正口径）：只收**新解**（本函数 isNewFix 分支喂），
     * 点击时取"距点击解 ≤5m"的窗内样本分量中位数（跳变剔除）；不判离散/解龄/速度。
     * 缓存重投递冻结解进不了窗——0.8.2-① 红线在记录制下的落点。
     */
    private val originRecordWindow = com.example.xiaofucamera.core.ar.OriginRecordWindow()

    /**
     * 0.8.2-②（§3.6 单一来源）：门、状态行、采样器共用"最新**新解**"。
     * 缓存重投递期间状态行按新解自然老化——「定位:正常(4.9m)↔超过30秒未更新」
     * 0.35s 反相闪烁（诱导用户连点 12 次、每次 start()=reset() 清零）就此消失。
     */
    private var lastNewFix: com.example.xiaofucamera.domain.model.GeoFix? = null

    private fun displayFix(): com.example.xiaofucamera.domain.model.GeoFix? =
        lastNewFix ?: locationRepository.location.value

    /**
     * 把新解喂给站定采样器（P0-2）：
     * - 达标 → [writeStationaryOrigin]（分量中位数，`lowPrecision=false`）；
     * - 60s 到点且条件够 → 置位低精度**待确认**（UI 弹框；不确认不写）；
     * - 移动 > [ORIGIN_SAMPLER_ABORT_SPEED_MPS] / NO_FIX / 连续 3 帧精度 >5m → 整段作废（§4.2 ⑥）。
     */
    private fun feedOriginSampler(fix: com.example.xiaofucamera.domain.model.GeoFix?) {
        if (!originSampler.isRunning) return
        if (fix == null) {
            originSampler.abort()
            _originStationaryHint.value = null
            _arOriginProgress.value = 0.0
            val text = "站定采集作废：定位丢失（NO_FIX）→ 整段重来" +
                "（cachedSkip=${newFixGate.cachedSkip}）"
            Log.w("XC_Render", text)
            com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
            return
        }
        if ((fix.speedMps ?: 0.0) > ORIGIN_SAMPLER_ABORT_SPEED_MPS) {
            originSampler.abort()
            _originStationaryHint.value = null
            _arOriginProgress.value = 0.0
            val text = String.format(
                java.util.Locale.ROOT,
                "站定采集作废：正在移动 speed=%.2fm/s（阈值 %.1f）→ 请站定后重新点「原点」 cachedSkip=%d",
                fix.speedMps ?: 0.0, ORIGIN_SAMPLER_ABORT_SPEED_MPS, newFixGate.cachedSkip
            )
            Log.w("XC_Render", text)
            com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
            _errorMessage.update { "采集作废：正在移动，站定后重新点「原点」" }
            return
        }
        if (fix.accuracyMeters > com.example.xiaofucamera.core.ar.OriginQualityGate.MAX_ACCURACY_M) {
            samplerBadAccStreak++
        } else {
            samplerBadAccStreak = 0
        }
        if (samplerBadAccStreak >= 3) {
            originSampler.abort()
            _originStationaryHint.value = null
            _arOriginProgress.value = 0.0
            val text = String.format(
                java.util.Locale.ROOT,
                "站定采集作废：连续 %d 帧精度 >%.1fm（当前 %.1fm）→ 请等好解再重新点「原点」 cachedSkip=%d",
                samplerBadAccStreak,
                com.example.xiaofucamera.core.ar.OriginQualityGate.MAX_ACCURACY_M,
                fix.accuracyMeters.toDouble(),
                newFixGate.cachedSkip
            )
            Log.w("XC_Render", text)
            com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
            _errorMessage.update { "采集作废：定位变差，等精度恢复后重新点「原点」" }
            return
        }

        val tick = originSampler.onFix(
            lonDeg = fix.longitude,
            latDeg = fix.latitude,
            altM = fix.altitudeMeters,
            accuracyM = fix.accuracyMeters.toDouble(),
            nowElapsedMillis = android.os.SystemClock.elapsedRealtime()
        )
        when (val result = tick.result) {
            is com.example.xiaofucamera.core.ar.StationaryOriginSampler.Result.Write -> {
                writeStationaryOrigin(result, lowPrecision = false)
            }
            is com.example.xiaofucamera.core.ar.StationaryOriginSampler.Result.ConfirmLowPrecision -> {
                _pendingLowPrecisionOrigin.value = result
                _originStationaryHint.value = null
                _arOriginProgress.value = 1.0
                val text = String.format(
                    java.util.Locale.ROOT,
                "站定采集 60s 到点未达标：弹低精度确认（精度=%.1fm 离散=%.2fm 样本=%d 时长=%ds cachedSkip=%d）",
                result.accuracyM, result.spreadM, result.sampleCount, result.elapsedMillis / 1000,
                newFixGate.cachedSkip
                )
                Log.i("XC_Render", text)
                com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
            }
            null -> {
                _originStationaryHint.value = originSampler.progressText(tick)
                _arOriginProgress.value = (
                    tick.elapsedMillis.toDouble() /
                        com.example.xiaofucamera.core.ar.StationaryOriginSampler.MAX_WAIT_MILLIS
                    ).coerceIn(0.0, 1.0)
            }
        }
    }

    /**
     * 保存手动锚点（任务 7.3，与任务 3 合并交付）。
     *
     * 锚点 = 对齐动作的完整快照：位置 + **GPS 偏差向量**（= −平移量）+ 朝向偏置 + 时刻。
     * 之后位置估计用"校正后测量 = 原始 GPS − 偏差向量"，锚点本身**不被 GPS 帧改写**。
     *
     * 只有真的存在平移或朝向偏置时才落锚：全 0 的锚点没有信息量，
     * 还会让"锚点有效"的提示误导现场以为已经对齐过。
     */
    fun saveArAnchor() {
        val cal = _arCalibration.value
        if (cal.isZero) {
            // v0.3.4：原来是静默 return——现场点了"锚点"按钮毫无反应，
            // 被误判成"按钮坏了 / 采原点期间被锁住"。真实原因是没有可存的内容
            // （锚点记录的是**对齐偏移**，全 0 的锚点没有信息量），必须说出来。
            // v0.3.6：文案改为「锚点用于保存校准偏移，请先校准图斑再存」（唯一定义在
            // [ArAnchorHint]）——原话"还没有任何偏移"读起来像故障，现场据此反复点。
            val text = ArAnchorHint.NEEDS_CALIBRATION_LOG
            Log.i("XC_Render", text)
            com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
            _errorMessage.update { ArAnchorHint.NEEDS_CALIBRATION }
            return
        }
        val fix = locationRepository.location.value
        val anchor = ArAnchorPolicy.fromCalibration(
            calibration = cal,
            lonDeg = fix?.longitude ?: Double.NaN,
            latDeg = fix?.latitude ?: Double.NaN,
            nowMillis = System.currentTimeMillis()
        )
        _arAnchor.value = anchor
        _arAnchorFreshness.value = ArAnchorPolicy.evaluate(
            anchor = anchor,
            nowMillis = anchor.savedAtMillis,
            lonDeg = anchor.lonDeg,
            latDeg = anchor.latDeg
        )
        val text = "手动锚点已保存：${anchor.logText()}"
        Log.i("XC_Render", text)
        com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
    }

    /** 刷新锚点新鲜度（每帧调，内部只在状态变化时写日志）。 */
    fun refreshArAnchorFreshness() {
        val anchor = _arAnchor.value ?: return
        val fix = locationRepository.location.value
        val next = ArAnchorPolicy.evaluate(
            anchor = anchor,
            nowMillis = System.currentTimeMillis(),
            lonDeg = fix?.longitude ?: Double.NaN,
            latDeg = fix?.latitude ?: Double.NaN
        )
        val before = _arAnchorFreshness.value
        if (next == before) return
        _arAnchorFreshness.value = next
        if (next.needsRealign) {
            val dist = ArAnchorPolicy.distanceM(anchor, fix?.longitude ?: Double.NaN, fix?.latitude ?: Double.NaN)
            val text = "锚点失效：${next.display()}" +
                (if (dist.isFinite()) String.format(java.util.Locale.ROOT, "（离锚点 %.0fm）", dist) else "") +
                " → 请重新对齐桥边"
            Log.w("XC_Render", text)
            com.example.xiaofucamera.core.log.FieldLog.write("XC_Render", text)
        }
    }

    fun setAutoSubfolderSettings(autoSubfolderSettings: AutoSubfolderSettings) = persistSetting {
        settingsRepository.setAutoSubfolderSettings(autoSubfolderSettings)
    }

    fun setMapBaseLayer(layer: MapBaseLayer) = persistSetting {
        settingsRepository.setMapBaseLayer(layer)
    }

    fun setWriteGpsCoordinates(enabled: Boolean) = persistSetting {
        settingsRepository.setWriteGpsCoordinates(enabled)
    }

    fun setWriteOrientation(enabled: Boolean) = persistSetting {
        settingsRepository.setWriteOrientation(enabled)
    }

    fun setShowCompass(enabled: Boolean) = persistSetting {
        settingsRepository.setShowCompass(enabled)
    }

    fun setShowGridLines(enabled: Boolean) = persistSetting {
        settingsRepository.setShowGridLines(enabled)
    }

    fun setShowCrosshair(enabled: Boolean) = persistSetting {
        settingsRepository.setShowCrosshair(enabled)
    }

    fun setShowLocationInfo(enabled: Boolean) = persistSetting {
        settingsRepository.setShowLocationInfo(enabled)
    }

    /** 0.6.2（R4）：原点模式开关（默认关；打开后行为不变）。 */
    fun setOriginModeEnabled(enabled: Boolean) = persistSetting {
        settingsRepository.setOriginModeEnabled(enabled)
    }

    fun setShowMiniMap(enabled: Boolean) = persistSetting {
        settingsRepository.setShowMiniMap(enabled)
    }

    fun setShowMiniMapLocationMarker(enabled: Boolean) = persistSetting {
        settingsRepository.setShowMiniMapLocationMarker(enabled)
    }

    // v0.2.2 子项④：全局「相片标记」开关已退役——照片箭头显隐由每层
    // PhotoMarkLayerPrefs（加载照片 / 地图显示）逐组接管，此处不再提供 setter。

    fun setTiandituApiKey(apiKey: String) = persistSetting {
        settingsRepository.setTiandituApiKey(apiKey)
    }

    fun setAmapApiKey(apiKey: String) = persistSetting {
        settingsRepository.setAmapApiKey(apiKey)
    }

    fun setGeocodeProvider(provider: GeocodeProvider) = persistSetting {
        settingsRepository.setGeocodeProvider(provider)
    }

    /**
     * 取水印预览用的地址（经纬度 → 地址），按当前设置里的服务商与 Key 走。
     * 由取景页在定位变化时调用；失败返回 null，界面上该行就不显示。
     */
    suspend fun resolveAddress(latitude: Double, longitude: Double): String? {
        // 冷启动时 Wi-Fi 往往还没连上，首次请求必然超时失败；而定位只在变化时才回调，
        // 不重试就会出现"地址一直显示解析失败"，等用户重启才好。这里再多试两次。
        repeat(3) { attempt ->
            val address = runCatching {
                geocodingRepository.reverseGeocode(latitude, longitude, settings.value)
            }.getOrNull()
            if (!address.isNullOrBlank()) return address
            if (attempt < 2) delay(1200)
        }
        return null
    }

    fun setWatermarkSettings(watermarkSettings: WatermarkSettings) = persistSetting {
        settingsRepository.setWatermarkSettings(watermarkSettings)
    }

    /** 水印开关：基于当前 StateFlow 最新值取反，避免回调闭包持有旧设置。 */
    fun toggleWatermark() = persistSetting {
        val current = settings.value.watermarkSettings
        settingsRepository.setWatermarkSettings(current.copy(enabled = !current.enabled))
    }

    fun updateWatermarkPosition(x: Float, y: Float) = persistSetting {
        settingsRepository.setWatermarkSettings(
            settings.value.watermarkSettings.copy(positionX = x, positionY = y)
        )
    }

    fun updateMapLayers(layers: List<MapLayer>) {
        // r56b：属性列式化（每要素一份 HashMap → 整层共享 pool + Int 下标）。
        // 放在这里是因为**所有**导入路径（KML/KMZ/SHP/任务包/改字段/改名）都汇聚到这一个
        // 入口，改一处即全覆盖；解析器保持"一行一个 Map"的自然形状不动。
        // 阶段 2（P2-05）：主库层显隐记忆存独立 prefs（**不写 map_layers.json**——hotfix10 教训：
        // 落盘前 persistable 过滤照旧，主库层只进内存，显隐跨重启靠 main_db_prefs 的隐藏集恢复）
        val previousLayers = mapLayers.value
        val mainLayers = layers.filter { it.type == LayerType.MAIN_DB }
        mainLayers.forEach { current ->
            val old = previousLayers.firstOrNull { it.id == current.id }
            if (old != null && old.isVisible != current.isVisible) {
                MainDbBridge.setLayerHidden(appContext, current.name, !current.isVisible)
            }
        }
        val previousShpDirs = mapLayers.value.shpDirNames()
        val prepared = MapLayerColumnizer.columnizeAll(layers)
        _mapLayers.update { prepared }
        // 块2a-2：SHP 层增/删（新建、导入、移除）→ 对应 data/<dir>/ 缓存行失效（只删缓存，不碰 data/）
        val touched = (previousShpDirs - layers.shpDirNames()) + (layers.shpDirNames() - previousShpDirs)
        if (touched.isNotEmpty()) {
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { layerCacheManager().also { mgr -> touched.forEach { mgr.invalidateLayer(it) } } }
            }
        }
        // 批复二·5c：再次导入同名 KML 图层后，要素顺序可能变了——
        // 按「图层名+字段值」把选中关系重新对账（下标重算，标识不变）。
        reconcileMapSelection()
        viewModelScope.launch {
            // V-2 真机实证：全量保存会把内存里的主库层（MAIN_DB）写进 map_layers.json 成副本，
            // 下次启动副本 + 库层叠加重复 —— 落盘前过滤 MAIN_DB（库即真相，见 LayerRegistry.persistable）
            runCatching {
                mapLayerRepository.saveLayers(
                    com.example.xiaofucamera.core.layer.LayerRegistry.persistable(layers)
                )
            }.onFailure { failure -> reportFailure("updateMapLayers", failure) }
        }
    }

    private fun List<MapLayer>.shpDirNames(): Set<String> =
        filter { it.type == com.example.xiaofucamera.domain.model.LayerType.SHP }
            .mapNotNull { layer -> layer.filePath?.let { File(it).parentFile?.name } }
            .toSet()

    /**
     * 块3：手绘追加 1 条要素到 SHP 数据层（2026-12-21 拍板）。
     *
     * 链路：IO 调 [ShpLayerAppender.append]（原子交换 + 自检 + 回读）→ 成功则
     * 1) 重建内存层（与启动恢复同一条 [ShapefileImporter.build] 链，新要素立即上屏/可点选）；
     * 2) `shpMeta.featureCount = 新要素数` 并保存（走 [updateMapLayers] 统一入口）；
     * 3) 显式 `invalidateLayer(dir)`（同层目录集合未变，updateMapLayers 的 diff 触达不到本层）。
     * 失败只回调原因（草稿保留由 UI 决定），不碰任何文件。结果在主线程回调。
     */
    fun appendFeatureToShp(
        layer: MapLayer,
        type: FeatureType,
        points: List<GeoCoordinate>,
        onResult: (AppendFeatureResult) -> Unit,
    ) {
        // 阶段 2（P2-01 / 钉死②）：主库层按 type 分流 → MainDbFeatureEditor（SQLite 单事务）；
        // SHP 分支以下一行不动（ShpLayerAppender/Deleter 双轨保留）。
        if (layer.type == LayerType.MAIN_DB) {
            appendFeatureToMainDb(layer, type, points, onResult)
            return
        }
        val path = layer.filePath
        val dirName = path?.let { File(it).parentFile?.name }
        if (path.isNullOrBlank() || dirName.isNullOrBlank()) {
            onResult(AppendFeatureResult.Rejected(EditGeometryCode.NOT_COLLECTABLE.name, "图层文件路径缺失（只读）"))
            return
        }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    // d012：dataRoot 走 ShpDataRoot 双轨（A11+ 无 MANAGE 落私有 layers/）
                    val dataRoot = com.example.xiaofucamera.core.layer.ShpDataRoot.from(appContext)
                    ShpLayerAppender(dataRoot).append(dirName, type, points)
                }.getOrElse { e ->
                    ShpLayerAppender.Outcome.Rejected(
                        EditGeometry(
                            EditGeometryCode.IO_ERROR,
                            "写入失败：${e.message ?: e.javaClass.simpleName}"
                        )
                    )
                }
            }
            when (outcome) {
                is ShpLayerAppender.Outcome.Rejected -> {
                    android.util.Log.w(
                        "XC_Append",
                        "追加失败 layer=${layer.name} code=${outcome.error.code} reason=${outcome.error.message}"
                    )
                    onResult(AppendFeatureResult.Rejected(outcome.error.code.name, outcome.error.message))
                }
                is ShpLayerAppender.Outcome.Appended -> {
                    // 写后重建内存层：几何/属性从磁盘回读（追加在末尾，旧要素下标不变，选中关系不失效）
                    val rebuilt = vectorWorkMutex.withLock {
                        _vectorWorkBusy.update { true }
                        try {
                            withContext(Dispatchers.IO) {
                                val built = com.example.xiaofucamera.data.parser.shp.ShapefileImporter.build(
                                    File(path),
                                    layer.shpMeta?.nameField ?: layer.idField,
                                )
                                if (built.layerName == layer.name) built else VectorSpotLayer(
                                    layerName = layer.name,
                                    sourceName = built.sourceName,
                                    idField = built.idField,
                                    spotIds = built.spotIds,
                                    rawSpotIds = built.rawSpotIds,
                                    store = built.store,
                                    dbfEncoding = built.dbfEncoding,
                                )
                            }
                        } catch (e: Exception) {
                            android.util.Log.w(
                                "XC_Append",
                                "追加后重建内存层失败「${layer.name}」：${e.message}（磁盘已写入，重启可恢复）"
                            )
                            null
                        } finally {
                            _vectorWorkBusy.update { false }
                        }
                    }
                    if (rebuilt != null) {
                        val existing = spotRepository.vectorLayers.value.firstOrNull {
                            it.layerName == layer.name || it.store.shpPath == path
                        }
                        runCatching {
                            if (existing != null && existing.layerName != rebuilt.layerName) {
                                spotRepository.removeVectorLayer(existing.layerName)
                            }
                            spotRepository.importVectorLayer(rebuilt)
                        }.onFailure {
                            android.util.Log.w("XC_Append", "追加后替换运行时图层失败：${it.message}")
                        }
                    }
                    // featureCount+1 + 保存（同层走统一入口；目录集合未变 → 显式失效缓存）
                    val updated = _mapLayers.value.map { l ->
                        if (l.id == layer.id && l.shpMeta != null) {
                            l.copy(shpMeta = l.shpMeta.copy(featureCount = outcome.featureCount))
                        } else {
                            l
                        }
                    }
                    updateMapLayers(updated)
                    withContext(Dispatchers.IO) {
                        runCatching { layerCacheManager().invalidateLayer(outcome.dirName) }
                            .onFailure {
                                android.util.Log.w("XC_Append", "追加后缓存失效失败：${it.message}")
                            }
                    }
                    android.util.Log.i(
                        "XC_Append",
                        "追加后刷新 layer=${layer.name} featureCount=${outcome.featureCount} " +
                            "name=${outcome.nameValue} rebuilt=${rebuilt != null}"
                    )
                    onResult(AppendFeatureResult.Appended(outcome.featureCount, outcome.nameValue))
                }
            }
        }
    }

    /**
     * 12-22 晚拍板：删除选中要素（SHP 直读层，1 条）。
     *
     * 链路与追加同源：IO 调 [ShpLayerDeleter.delete]（写前门 + 指纹双检 + 原子交换 + 回读自检）→
     * 成功则 1) 重建内存层（[ShapefileImporter.build] 同链，剩余要素立即上屏；被删下标之后的
     * 要素下标**前移 1**——调用方必须同步清理选中，本函数不替调用方清）；2) `shpMeta.featureCount`
     * 减一并保存（[updateMapLayers] 统一入口）；3) 显式 `invalidateLayer(dir)`。
     * 失败只回调原因，不碰任何文件。结果在主线程回调。
     */
    fun deleteFeatureFromShp(
        layer: MapLayer,
        featureIndex: Int,
        selection: SelectedSpot,
        onResult: (DeleteFeatureResult) -> Unit,
    ) {
        // 阶段 2（P2-10）：主库层按 JONYID 删（SelectedSpot 带 layerId+jonyid，不靠层名反查）；
        // SHP 分支以下一行不动。
        if (layer.type == LayerType.MAIN_DB) {
            deleteFeatureFromMainDb(layer, selection, onResult)
            return
        }
        val path = layer.filePath
        val dirName = path?.let { File(it).parentFile?.name }
        if (path.isNullOrBlank() || dirName.isNullOrBlank()) {
            onResult(DeleteFeatureResult.Rejected(EditGeometryCode.NOT_COLLECTABLE.name, "图层文件路径缺失（只读）"))
            return
        }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                runCatching {
                    // d012：dataRoot 走 ShpDataRoot 双轨（A11+ 无 MANAGE 落私有 layers/）
                    val dataRoot = com.example.xiaofucamera.core.layer.ShpDataRoot.from(appContext)
                    ShpLayerDeleter(dataRoot).delete(dirName, featureIndex)
                }.getOrElse { e ->
                    ShpLayerDeleter.Outcome.Rejected(
                        EditGeometry(
                            EditGeometryCode.IO_ERROR,
                            "删除失败：${e.message ?: e.javaClass.simpleName}"
                        )
                    )
                }
            }
            when (outcome) {
                is ShpLayerDeleter.Outcome.Rejected -> {
                    android.util.Log.w(
                        "XC_Append",
                        "删除失败 layer=${layer.name} index=$featureIndex code=${outcome.error.code} reason=${outcome.error.message}"
                    )
                    onResult(DeleteFeatureResult.Rejected(outcome.error.code.name, outcome.error.message))
                }
                is ShpLayerDeleter.Outcome.Deleted -> {
                    val rebuilt = vectorWorkMutex.withLock {
                        _vectorWorkBusy.update { true }
                        try {
                            withContext(Dispatchers.IO) {
                                val built = com.example.xiaofucamera.data.parser.shp.ShapefileImporter.build(
                                    File(path),
                                    layer.shpMeta?.nameField ?: layer.idField,
                                )
                                if (built.layerName == layer.name) built else VectorSpotLayer(
                                    layerName = layer.name,
                                    sourceName = built.sourceName,
                                    idField = built.idField,
                                    spotIds = built.spotIds,
                                    rawSpotIds = built.rawSpotIds,
                                    store = built.store,
                                    dbfEncoding = built.dbfEncoding,
                                )
                            }
                        } catch (e: Exception) {
                            android.util.Log.w(
                                "XC_Append",
                                "删除后重建内存层失败「${layer.name}」：${e.message}（磁盘已写入，重启可恢复）"
                            )
                            null
                        } finally {
                            _vectorWorkBusy.update { false }
                        }
                    }
                    if (rebuilt != null) {
                        val existing = spotRepository.vectorLayers.value.firstOrNull {
                            it.layerName == layer.name || it.store.shpPath == path
                        }
                        runCatching {
                            if (existing != null && existing.layerName != rebuilt.layerName) {
                                spotRepository.removeVectorLayer(existing.layerName)
                            }
                            spotRepository.importVectorLayer(rebuilt)
                        }.onFailure {
                            android.util.Log.w("XC_Append", "删除后替换运行时图层失败：${it.message}")
                        }
                    }
                    val updated = _mapLayers.value.map { l ->
                        if (l.id == layer.id && l.shpMeta != null) {
                            l.copy(shpMeta = l.shpMeta.copy(featureCount = outcome.featureCount))
                        } else {
                            l
                        }
                    }
                    updateMapLayers(updated)
                    withContext(Dispatchers.IO) {
                        runCatching { layerCacheManager().invalidateLayer(outcome.dirName) }
                            .onFailure {
                                android.util.Log.w("XC_Append", "删除后缓存失效失败：${it.message}")
                            }
                    }
                    android.util.Log.i(
                        "XC_Append",
                        "删除后刷新 layer=${layer.name} deleted=${outcome.deletedIndex} " +
                            "featureCount=${outcome.featureCount} rebuilt=${rebuilt != null}"
                    )
                    onResult(DeleteFeatureResult.Deleted(outcome.featureCount))
                }
            }
        }
    }

    /**
     * 阶段 2：主库层手绘追加（单事务，见 [MainDbFeatureEditor]）。
     * 写后**只重读该层**（[MainDbBridge.loadMainDbLayer]，稳定 id 替换 → 采集态/选中态不丢），
     * 点层落点即写回后自动选中新要素（`JONY<n>`，P2-01/P2-09）。
     */
    private fun appendFeatureToMainDb(
        layer: MapLayer,
        type: FeatureType,
        points: List<GeoCoordinate>,
        onResult: (AppendFeatureResult) -> Unit,
    ) {
        val meta = layer.mainDbMeta
        if (meta == null) {
            onResult(AppendFeatureResult.Rejected(EditGeometryCode.NOT_COLLECTABLE.name, "主库层元数据缺失（只读）"))
            return
        }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                vectorWorkMutex.withLock {
                    runCatching {
                        val db = MainDbBridge.openMainDb(appContext)
                        try {
                            MainDbFeatureEditor(
                                db = db,
                                appVersion = appVersionName(),
                                device = android.os.Build.MODEL ?: "unknown",
                            ).append(
                                layerId = meta.layerId,
                                expectRev = meta.rev,
                                nameField = meta.nameField,
                                type = type,
                                points = points,
                            )
                        } finally {
                            runCatching { db.close() }
                        }
                    }.getOrElse { failure ->
                        MainDbFeatureEditor.Outcome.Rejected(
                            EditGeometry(
                                EditGeometryCode.IO_ERROR,
                                "写入失败：${failure.message ?: failure.javaClass.simpleName}",
                            )
                        )
                    }
                }
            }
            when (outcome) {
                is MainDbFeatureEditor.Outcome.Rejected -> {
                    Log.w(
                        "XC_Append",
                        "主库追加失败 layer=${layer.name} code=${outcome.error.code} reason=${outcome.error.message}"
                    )
                    onResult(AppendFeatureResult.Rejected(outcome.error.code.name, outcome.error.message))
                }
                is MainDbFeatureEditor.Outcome.Appended -> {
                    val refreshed = withContext(Dispatchers.IO) {
                        runCatching { MainDbBridge.loadMainDbLayer(appContext, layer.name) }.getOrNull()
                    }
                    var autoSelected = false
                    if (refreshed != null) {
                        val idx = refreshed.features.indexOfFirst { it.jonyid == outcome.jonyid }
                        val rawName = if (idx >= 0) MapSpotKey.displayNameOf(refreshed, refreshed.features[idx]) else null
                        updateMapLayers(_mapLayers.value.map { l -> if (l.id == layer.id) refreshed else l })
                        if (idx >= 0) {
                            applySpotSelection(
                                layerName = refreshed.name,
                                spotId = MapSpotKey.jonySpotId(outcome.jonyid),
                                rawSpotId = rawName,
                                featureIndex = idx,
                                persist = true,
                            )
                            autoSelected = true
                        }
                    } else {
                        Log.w("XC_Append", "主库追加后重读层失败「${layer.name}」（库已写入，重启可恢复）")
                    }
                    val count = refreshed?.mainDbMeta?.featureCount ?: outcome.featureCount
                    Log.i(
                        "XC_Append",
                        "主库追加成功 layer=${layer.name} jonyid=${outcome.jonyid} featureCount=$count autoSelected=$autoSelected"
                    )
                    onResult(AppendFeatureResult.Appended(count, outcome.nameValue ?: ""))
                }
                is MainDbFeatureEditor.Outcome.Deleted -> {
                    onResult(AppendFeatureResult.Rejected(EditGeometryCode.IO_ERROR.name, "内部状态异常（追加返回删除结果）"))
                }
                is MainDbFeatureEditor.Outcome.Updated -> {
                    onResult(AppendFeatureResult.Rejected(EditGeometryCode.IO_ERROR.name, "内部状态异常（追加返回更新结果）"))
                }
            }
        }
    }

    /**
     * 阶段 2：主库层删除（按 JONYID，单事务；seq 不回收、照片目录保留、audit DELETE 记取证）。
     */
    private fun deleteFeatureFromMainDb(
        layer: MapLayer,
        selection: SelectedSpot,
        onResult: (DeleteFeatureResult) -> Unit,
    ) {
        val meta = layer.mainDbMeta
        val jonyid = jonyidOf(selection.spotId)
        if (meta == null || jonyid == null) {
            onResult(DeleteFeatureResult.Rejected(EditGeometryCode.NOT_COLLECTABLE.name, "主库层要素身份缺失（只读）"))
            return
        }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                vectorWorkMutex.withLock {
                    runCatching {
                        val db = MainDbBridge.openMainDb(appContext)
                        try {
                            MainDbFeatureEditor(
                                db = db,
                                appVersion = appVersionName(),
                                device = android.os.Build.MODEL ?: "unknown",
                            ).delete(layerId = meta.layerId, expectRev = meta.rev, jonyid = jonyid)
                        } finally {
                            runCatching { db.close() }
                        }
                    }.getOrElse { failure ->
                        MainDbFeatureEditor.Outcome.Rejected(
                            EditGeometry(
                                EditGeometryCode.IO_ERROR,
                                "删除失败：${failure.message ?: failure.javaClass.simpleName}",
                            )
                        )
                    }
                }
            }
            when (outcome) {
                is MainDbFeatureEditor.Outcome.Rejected -> {
                    Log.w(
                        "XC_Append",
                        "主库删除失败 layer=${layer.name} jonyid=$jonyid code=${outcome.error.code} reason=${outcome.error.message}"
                    )
                    onResult(DeleteFeatureResult.Rejected(outcome.error.code.name, outcome.error.message))
                }
                is MainDbFeatureEditor.Outcome.Deleted -> {
                    val refreshed = withContext(Dispatchers.IO) {
                        runCatching { MainDbBridge.loadMainDbLayer(appContext, layer.name) }.getOrNull()
                    }
                    if (refreshed != null) {
                        updateMapLayers(_mapLayers.value.map { l -> if (l.id == layer.id) refreshed else l })
                    } else {
                        Log.w("XC_Append", "主库删除后重读层失败「${layer.name}」（库已写入，重启可恢复）")
                    }
                    val count = refreshed?.mainDbMeta?.featureCount ?: outcome.featureCount
                    Log.i(
                        "XC_Append",
                        "主库删除成功 layer=${layer.name} jonyid=$jonyid fid=${outcome.deletedFid} " +
                            "name=${outcome.deletedName} remaining=$count"
                    )
                    onResult(DeleteFeatureResult.Deleted(count))
                }
                is MainDbFeatureEditor.Outcome.Appended -> {
                    onResult(DeleteFeatureResult.Rejected(EditGeometryCode.IO_ERROR.name, "内部状态异常（删除返回追加结果）"))
                }
                is MainDbFeatureEditor.Outcome.Updated -> {
                    onResult(DeleteFeatureResult.Rejected(EditGeometryCode.IO_ERROR.name, "内部状态异常（删除返回更新结果）"))
                }
            }
        }
    }

    /** 身份键 `JONY<n>` → jonyid；非该形态返回 null。 */
    private fun jonyidOf(spotId: String): Long? =
        spotId.takeIf { it.startsWith(MapSpotKey.JONY_PREFIX) }
            ?.removePrefix(MapSpotKey.JONY_PREFIX)
            ?.toLongOrNull()

    private fun appVersionName(): String = runCatching {
        appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName ?: "?"
    }.getOrDefault("?")

    /**
     * 阶段 3 G1：主库要素属性编辑**读取模型**（只读；选中要素 → 属性页）。
     *
     * 口径：`field_def` 全字段 + `dict` 选项 + 当前值 + `rev:<layerId>`；
     * 可编判定复用 [MapCollectRules.mainDbBlockReason]（只读/混合/Z·M/非 4490 不可编，
     * 仍可看）；字段级只读原因走 [MainDbAttrRules.fieldReadOnlyReason]。
     * 不写库、不碰 `map_layers.json`/`photo_ref`。
     */
    suspend fun loadMainDbAttrModel(layerName: String, spotId: String): MainDbAttrEditModel? {
        val jonyid = jonyidOf(spotId) ?: return null
        val model = withContext(Dispatchers.IO) {
            vectorWorkMutex.withLock {
                runCatching {
                    val db = MainDbBridge.openMainDb(appContext)
                    try {
                        val layer = db.findLayerByName(layerName) ?: return@runCatching null
                        val defs = db.listFieldDefs(layer.layerId)
                        val feature = db.findFeatureByJonyId(layer.layerId, jonyid)
                            ?: return@runCatching null
                        val rev = db.getMeta(MainDbLayerMeta.revMetaKey(layer.layerId))
                            ?.toLongOrNull() ?: 0L
                        MainDbAttrRules.buildEditModel(
                            layer = layer,
                            defs = defs,
                            feature = feature,
                            rev = rev,
                            dictProvider = { id -> db.listDict(id).map { it.label } },
                        )
                    } finally {
                        runCatching { db.close() }
                    }
                }.onFailure { reportFailure("loadMainDbAttrModel", it) }.getOrNull()
            }
        }
        if (model != null) {
            Log.i(
                "XC_Append",
                "主库属性模型加载 layer=${model.layerName} jonyid=${model.jonyid} " +
                    "fields=${model.fields.size} editable=${model.editable}"
            )
        }
        return model
    }

    /**
     * 阶段 3 G1：主库单字段属性保存（单事务，见 [MainDbFeatureEditor.updateField]）。
     *
     * 成功：单层重读同 id 替换（采集态 `collectTargetId` 不丢）+ 刷新 `rev`；
     * 选中态 `spotId` 仍 `JONY<n>`、照片键不变，仅 `rawSpotId` 随业务名新值刷新并持久化
     * （G1-06 甲：改 NAME 后旧 F 号照片目录不再合并展示，JONY 目录不受影响）。
     * 失败：内存/选中态不动，回传原因（可直接展示）。
     */
    fun saveMainDbAttrField(
        layerName: String,
        spotId: String,
        expectRev: Long,
        fieldId: Long,
        rawValue: String?,
        onDone: (Boolean, String?) -> Unit,
    ) {
        val jonyid = jonyidOf(spotId)
        val layer = mapLayers.value.firstOrNull { it.name == layerName }
        val meta = layer?.mainDbMeta
        if (jonyid == null || layer == null || meta == null) {
            Log.w(
                "XC_Append",
                "主库属性更新失败 layer=$layerName jonyid=$jonyid field=$fieldId " +
                    "code=NOT_COLLECTABLE reason=主库层元数据缺失（只读）"
            )
            onDone(false, "主库层元数据缺失（只读）")
            return
        }
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO) {
                vectorWorkMutex.withLock {
                    runCatching {
                        val db = MainDbBridge.openMainDb(appContext)
                        try {
                            MainDbFeatureEditor(
                                db = db,
                                appVersion = appVersionName(),
                                device = android.os.Build.MODEL ?: "unknown",
                            ).updateField(
                                layerId = meta.layerId,
                                expectRev = expectRev,
                                jonyid = jonyid,
                                fieldId = fieldId,
                                rawValue = rawValue,
                            )
                        } finally {
                            runCatching { db.close() }
                        }
                    }.getOrElse { failure ->
                        MainDbFeatureEditor.Outcome.Rejected(
                            EditGeometry(
                                EditGeometryCode.IO_ERROR,
                                "更新失败：${failure.message ?: failure.javaClass.simpleName}",
                            )
                        )
                    }
                }
            }
            when (outcome) {
                is MainDbFeatureEditor.Outcome.Rejected -> {
                    Log.w(
                        "XC_Append",
                        "主库属性更新失败 layer=$layerName jonyid=$jonyid field=$fieldId " +
                            "code=${outcome.error.code} reason=${outcome.error.message}"
                    )
                    onDone(false, outcome.error.message)
                }
                is MainDbFeatureEditor.Outcome.Updated -> {
                    val refreshed = withContext(Dispatchers.IO) {
                        runCatching { MainDbBridge.loadMainDbLayer(appContext, layer.name) }.getOrNull()
                    }
                    if (refreshed != null) {
                        updateMapLayers(_mapLayers.value.map { l -> if (l.id == layer.id) refreshed else l })
                    } else {
                        Log.w("XC_Append", "主库属性更新后重读层失败「${layer.name}」（库已写入，重启可恢复）")
                    }
                    val current = _selectedSpot.value
                    if (current != null && current.packName == layerName && current.spotId == spotId) {
                        val src = refreshed ?: layer
                        val idx = MapSpotKey.featureIndexBySpotId(src, spotId)
                        val rawName = if (idx >= 0) MapSpotKey.displayNameOf(src, src.features[idx]) else current.rawSpotId
                        val next = current.copy(
                            rawSpotId = rawName,
                            featureIndex = if (idx >= 0) idx else current.featureIndex,
                        )
                        _selectedSpot.update { sel ->
                            if (sel != null && sel.packName == layerName && sel.spotId == spotId) next else sel
                        }
                        settingsRepository.saveSelectedSpot(json.encodeToString(next))
                    }
                    val newRev = refreshed?.mainDbMeta?.rev ?: expectRev
                    Log.i(
                        "XC_Append",
                        "主库属性更新成功 layer=$layerName jonyid=$jonyid " +
                            "field=${outcome.fieldName} value=${outcome.newValue} rev=$newRev"
                    )
                    onDone(true, null)
                }
                else -> {
                    Log.w(
                        "XC_Append",
                        "主库属性更新失败 layer=$layerName jonyid=$jonyid field=$fieldId " +
                            "code=INTERNAL reason=内部状态异常"
                    )
                    onDone(false, "内部状态异常（属性更新返回其他结果）")
                }
            }
        }
    }

    /**
     * 移除图层（r54）：配置记录与归档目录一起收。
     *
     * r54 前置调查结论 c：原实现（`MapScreen` 里的
     * `layers.filterNot { it.id == layer.id }`）只过滤内存列表，归档目录与文件夹树
     * 节点全部留下——真机磁盘实证 `DCIM/JONY外业相机/` 下 4 个孤儿空目录。
     *
     * 清理口径**保守**（[LayerRemovalRules]）：
     * - 归档目录**只在空时删除**；有任何文件（照片/附件/`.hwbk`）一律保留并提示；
     * - 不动 `files/vector_import/`：目录名经过 `sanitizeDirName` 清洗，与图层名不同源，
     *   按名匹配删除存在误删风险，本批不做。
     */
    fun removeMapLayer(layer: MapLayer) {
        // 阶段 2（P2-05）：主库层只读——删层禁用（库即真相，删层走导出/重建）
        if (layer.type == LayerType.MAIN_DB) {
            Log.w("XC_MapLayer", "主库层「${layer.name}」只读，禁止移除图层")
            return
        }
        val remaining = mapLayers.value.filterNot { it.id == layer.id }
        _mapLayers.update { remaining }
        reconcileMapSelection()
        viewModelScope.launch {
            runCatching {
                mapLayerRepository.saveLayers(
                    com.example.xiaofucamera.core.layer.LayerRegistry.persistable(remaining)
                )
            }.onFailure { failure -> reportFailure("removeMapLayer", failure) }

            // 块2a-1：SHP 层的数据本体在 JonyMap/data/<图层>/；移除图层即删本层目录
            // （仅限 dataRoot 直接子目录；照片归档目录仍走下面的空目录清理，不连带删照片）。
            if (layer.type == com.example.xiaofucamera.domain.model.LayerType.SHP && !layer.filePath.isNullOrBlank()) {
                // 块2a-3：运行时图层同步移除（否则已加载的数据层仍在内存/地图上）
                val rt = vectorLayers.value.firstOrNull {
                    it.layerName == layer.name ||
                        (it.store.shpPath != null && it.store.shpPath == layer.filePath)
                }
                if (rt != null) {
                    runCatching { spotRepository.removeVectorLayer(rt.layerName) }
                        .onFailure { Log.w("XC_MapLayer", "移除运行时 SHP 层失败：${rt.layerName}", it) }
                    vectorLayerManifest.remove(rt.layerName)
                }
                val removed = withContext(Dispatchers.IO) {
                    runCatching { shpLayerStore.deleteLayer(layer.filePath) }.getOrDefault(false)
                }
                Log.i("XC_MapLayer", "移除 SHP 图层「${layer.name}」：数据目录删除=$removed")
                // 块2a-2：缓存行同步失效（只删缓存，不碰 data/；失败也在下次启动按指纹修复）
                val cacheDirName = runCatching { File(layer.filePath).parentFile?.name }.getOrNull()
                withContext(Dispatchers.IO) {
                    runCatching { layerCacheManager().invalidateLayer(cacheDirName) }
                }
            }

            val archive = withContext(Dispatchers.IO) { disposeArchiveDir(layer.name) }
            LayerRemovalRules.notice(archive, LayerRemovalRules.Disposition.ABSENT)?.let { message ->
                android.widget.Toast.makeText(appContext, message, android.widget.Toast.LENGTH_LONG)
                    .show()
            }
        }
    }

    /** 归档目录处置：没有文件才删，有任何文件一律保留。返回处置结果供提示使用。 */
    private fun disposeArchiveDir(layerName: String): LayerRemovalRules.Disposition {
        val publicRoot = android.os.Environment.getExternalStorageDirectory()
        val dir = SpotPhotoDirectory.spotPhotoDir(publicRoot, layerName)
        if (!dir.exists()) {
            android.util.Log.i("XC_Map", "移除图层「$layerName」：归档目录不存在")
            return LayerRemovalRules.Disposition.ABSENT
        }
        // 必须递归数文件：归档结构是 {图层}/{图斑}/，父目录的直接子项永远非空，
        // 只数一层会把所有目录都判成"有内容"，清理永不生效（真机实证）。
        val fileCount = dir.walkTopDown().count { it.isFile }
        val disposition = LayerRemovalRules.decide(exists = true, fileCount = fileCount)
        if (LayerRemovalRules.shouldDelete(disposition)) {
            // 此时已确认没有任何文件，递归只删空目录；不是"删目录树"，不会误伤文件
            dir.deleteRecursively()
            android.util.Log.i("XC_Map", "移除图层「$layerName」：空归档目录已删除（含空子目录）")
        }
        android.util.Log.i(
            "XC_Map",
            "移除图层「$layerName」：归档目录 ${dir.absolutePath} 文件数=$fileCount → $disposition"
        )
        return disposition
    }

    /**
     * 把当前 KML/KMZ 选中对齐到最新图层数据（批复二·5c / 6）。
     *
     * 恢复口径：**匹配靠"图层名+字段值"**（不靠文件 md5——贴面重导出后字节全变），
     * 命中后重算 `featureIndex`，下标仍然优先传给消费方；名字回退用于两种情况：
     * ①没设 ID 字段（既有降级路径）；②设了字段但该要素字段为空（v0.2.4 真机反馈修复，
     * 真机表现为"三个图斑有一个点不中"）。两者都由
     * [com.example.xiaofucamera.core.KmlSpotIdResolver.spotIdOf] 统一决定。
     *
     * 三条分支：
     * - 未设字段 → 会话内存态，什么都不做（[hasStableSpotId] 已保证它没落库）；
     * - 字段值在本层找不到 → 选中失效，清空并留日志（留着一个指不到图的选中，
     *   AR 环与归档目录都会指错地方，比清掉更糟）；
     * - 找到但下标不同 → 就地更新下标。
     */
    private fun reconcileMapSelection() {
        val selection = _selectedSpot.value ?: return
        val layer = mapLayers.value.firstOrNull { it.name == selection.packName } ?: return
        if (!com.example.xiaofucamera.core.MapSpotKey.isStableKey(layer)) return
        val idx = com.example.xiaofucamera.core.MapSpotKey
            .featureIndexBySpotId(layer, selection.spotId)
        if (idx < 0) {
            android.util.Log.w(
                "XC_SpotTap",
                "选中图斑在最新「${layer.name}」中找不到：" +
                    "spot=${selection.spotId} 字段=${layer.idField} → 清空选中"
            )
            _selectedSpot.update { null }
            return
        }
        if (selection.featureIndex != idx) {
            android.util.Log.i(
                "XC_SpotTap",
                "选中关系已按字段值重算下标：${layer.name}/${selection.spotId} " +
                    "${selection.featureIndex ?: "-"} → $idx"
            )
            _selectedSpot.update { it?.copy(featureIndex = idx) }
        }
    }

    /**
     * KML/KMZ 图层换图斑 ID 字段（v0.2.4 批复三：图层管理「字段」入口）。
     *
     * 与 SHP 的分工一致：落盘 = `map_layers.json` 的 idField + 字段记忆（同一份
     * `v11_spot_id_fields`）；几何不动，选中关系按新字段重算下标（[reconcileMapSelection]）。
     * 校验（唯一值/全空）已在对话框里做过，这里只做"写下去"。
     */
    fun setMapLayerIdField(layer: MapLayer, field: String) {
        // 阶段 2（P2-05）：主库层身份是 JONYID，改 ID 字段禁用（库即真相）
        if (layer.type == LayerType.MAIN_DB) {
            Log.w("XC_MapLayer", "主库层「${layer.name}」只读，禁止改 ID 字段")
            return
        }
        val updated = mapLayers.value.map {
            if (it.id == layer.id) it.copy(idField = field) else it
        }
        spotIdFieldMemory.put(layer.name, field)
        updateMapLayers(updated)
    }

    /**
     * KML/KMZ 图层重命名（批复三）。
     *
     * 图层名同时是归档一级目录名，所以：
     * - 调用方已按 [com.example.xiaofucamera.core.LayerRenameRules] 校验（含"有照片即锁定"）；
     * - 命名字段记忆与「勾选」偏好按新名迁移，否则重命名后点选开关会"自己变回默认开"。
     */
    fun renameMapLayer(layer: MapLayer, newName: String) {
        // 阶段 2（P2-05）：主库层只读，重命名禁用（层名在库 layer.name，改内存会与库分叉）
        if (layer.type == LayerType.MAIN_DB) {
            Log.w("XC_MapLayer", "主库层「${layer.name}」只读，禁止重命名")
            return
        }
        val name = com.example.xiaofucamera.core.LayerRenameRules.sanitize(newName)
        val rejection = com.example.xiaofucamera.core.LayerRenameRules.validate(
            current = layer.name,
            newName = name,
            existingNames = mapLayers.value.map { it.name } + vectorLayers.value.map { it.layerName },
        )
        if (rejection != null) {
            android.util.Log.w("XC_MapLayer", "重命名被拒绝：$rejection（${layer.name} → $name）")
            return
        }
        // 块2a-1（R4 拍板 A）：SHP 层改名只改 sidecar 显示名，不迁移目录、不改文件名。
        if (layer.type == com.example.xiaofucamera.domain.model.LayerType.SHP && !layer.filePath.isNullOrBlank()) {
            viewModelScope.launch {
                val path = layer.filePath ?: return@launch
                val ok = withContext(Dispatchers.IO) {
                    runCatching { shpLayerStore.renameDisplayName(path, name) }.getOrDefault(false)
                }
                if (!ok) {
                    reportFailure("renameShpLayer")
                    return@launch
                }
                // 块2a-2：sidecar 已改 → 该层缓存失效（下次加载按指纹/重扫更新显示名）
                withContext(Dispatchers.IO) {
                    runCatching { layerCacheManager().invalidateLayer(File(path).parentFile?.name) }
                }
                applyMapLayerRename(layer, name)
            }
            return
        }
        applyMapLayerRename(layer, name)
    }

    private fun applyMapLayerRename(layer: MapLayer, name: String) {
        spotIdFieldMemory.get(layer.name)?.let {
            spotIdFieldMemory.put(name, it)
            spotIdFieldMemory.remove(layer.name)
        }
        vectorLayerPrefs.flags.value[layer.name]?.let { vectorLayerPrefs.set(name, it) }
        vectorLayerPrefs.remove(layer.name)
        // 图层名变了，旧选中（若正是这一层）必然失效；按新名对齐一次
        _selectedSpot.update { sel -> sel?.takeIf { it.packName != layer.name } }
        updateMapLayers(
            mapLayers.value.map {
                if (it.id == layer.id) it.copy(name = name) else it
            }
        )
        // 块2a-3：SHP 层改名后运行时图层名同步（= 归档 packName / 面板偏好 key）
        if (layer.type == com.example.xiaofucamera.domain.model.LayerType.SHP) {
            val oldName = layer.name
            val oldPath = layer.filePath
            val rt = vectorLayers.value.firstOrNull {
                it.layerName == oldName || (oldPath != null && it.store.shpPath == oldPath)
            }
            if (rt != null && rt.layerName != name) {
                viewModelScope.launch {
                    runCatching {
                        val renamed = VectorSpotLayer(
                            layerName = name,
                            sourceName = rt.sourceName,
                            idField = rt.idField,
                            spotIds = rt.spotIds,
                            rawSpotIds = rt.rawSpotIds,
                            store = rt.store,
                            dbfEncoding = rt.dbfEncoding,
                        )
                        spotRepository.importVectorLayer(renamed)
                        spotRepository.removeVectorLayer(rt.layerName)
                        vectorLayerManifest.remove(rt.layerName)
                    }.onFailure { reportFailure("renameShpLayer", it) }
                }
            }
        }
        android.util.Log.i("XC_MapLayer", "图层重命名：${layer.name} → $name")
    }

    /**
     * SHP 图层重命名（批复三）。
     *
     * 几何/属性完全复用（同一个 [com.example.xiaofucamera.data.spot.SpotGeometryStore]），
     * 只换名字并迁移三件事：导入清单（manifest）、显示/可选偏好、ID 字段记忆。
     * 归档目录不迁移——按"有照片即锁定"的规则，改名时该层必然没有照片。
     */
    fun renameVectorLayer(layer: VectorSpotLayer, newName: String) {
        val name = com.example.xiaofucamera.core.LayerRenameRules.sanitize(newName)
        val rejection = com.example.xiaofucamera.core.LayerRenameRules.validate(
            current = layer.layerName,
            newName = name,
            existingNames = vectorLayers.value.map { it.layerName } + mapLayers.value.map { it.name },
        )
        if (rejection != null) {
            android.util.Log.w(
                "XC_Import", "SHP 重命名被拒绝：$rejection（${layer.layerName} → $name）"
            )
            return
        }
        viewModelScope.launch {
            vectorWorkMutex.withLock {
                _vectorWorkBusy.update { true }
                try {
                    val renamed = VectorSpotLayer(
                        layerName = name,
                        sourceName = layer.sourceName,
                        idField = layer.idField,
                        spotIds = layer.spotIds,
                        rawSpotIds = layer.rawSpotIds,
                        store = layer.store,
                        dbfEncoding = layer.dbfEncoding,
                    )
                    spotRepository.importVectorLayer(renamed)
                    spotRepository.removeVectorLayer(layer.layerName)
                    layer.store.shpPath?.let { shp ->
                        vectorLayerManifest.upsert(
                            com.example.xiaofucamera.data.spot.VectorLayerManifest.Entry(
                                layerName = name,
                                shpPath = shp,
                                idField = layer.idField,
                                dbfEncoding = layer.dbfEncoding,
                            )
                        )
                    }
                    vectorLayerManifest.remove(layer.layerName)
                    vectorLayerPrefs.flags.value[layer.layerName]
                        ?.let { vectorLayerPrefs.set(name, it) }
                    vectorLayerPrefs.remove(layer.layerName)
                    spotIdFieldMemory.get(layer.layerName)?.let {
                        spotIdFieldMemory.put(name, it)
                        spotIdFieldMemory.remove(layer.layerName)
                    }
                    _selectedSpot.update { sel -> sel?.takeIf { it.packName != layer.layerName } }
                    android.util.Log.i("XC_Import", "SHP 图层重命名：${layer.layerName} → $name")
                } catch (failure: Exception) {
                    reportFailure("renameVectorLayer", failure)
                } finally {
                    _vectorWorkBusy.update { false }
                }
            }
        }
    }

    fun syncFolders() {        viewModelScope.launch {
            // 还原推断：当前 ManageFolderUseCase 未公开同步入口，StateFlow 已持续同步仓储状态。
            manageFolderUseCase.getFoldersFlow().value
        }
    }

    private fun loadMapLayers() {
        viewModelScope.launch {
            runCatching {
                // V-2 真机实证：过滤旧版本误写入 map_layers.json 的主库层副本（库即真相，自愈）
                val persisted = com.example.xiaofucamera.core.layer.LayerRegistry.persistable(
                    mapLayerRepository.loadLayers()
                )
                // 块2a-2：启动走缓存编排（data/ 指纹 → 复用/重扫/删除；坏库自动删库重建并记日志，
                // 任何异常回退 ShpLayerStore.scan() 纯文件扫描）。文件是真相，缓存可删可重建。
                val scanned = withContext(Dispatchers.IO) {
                    runCatching {
                        layerCacheManager().load().layers.map {
                            LayerRegistry.ScannedRef(it.shpPath, it.displayName, it.meta)
                        }
                    }.getOrElse { failure ->
                        Log.w("XC_LayerCache", "缓存加载异常 → 回退纯文件扫描：${failure.message}")
                        runCatching { shpLayerStore.scan() }.getOrDefault(emptyList())
                            .map { LayerRegistry.ScannedRef(it.shpFile.absolutePath, it.sidecar.name, it.meta) }
                    }
                }
                val merged = LayerRegistry.merge(persisted, scanned)
                if (merged != persisted) {
                    runCatching {
                        mapLayerRepository.saveLayers(
                            com.example.xiaofucamera.core.layer.LayerRegistry.persistable(merged)
                        )
                    }
                        .onFailure { Log.w("XC_MapLayer", "合并扫描图层后保存失败", it) }
                }
                merged
            }
                // r56b：v1 旧文件读出来是内联 Map，这里补一次列式化（v2 读出来已经是列式，
                // columnizeAll 幂等直接原样返回）。内存口径因此与 v2 文件一致。
                .onSuccess { layers ->
                    // 主库层（1.1.0 阶段1 工单 §1 接入点）：flag 开时从工程主库读层，
                    // 追加进渲染链（走既有 MapLayer.features 提取）。只进内存 `_mapLayers`、
                    // **不写 map_layers.json**（saveLayers 已在上面完成）——库即真相，与 SHP
                    // 层"文件即真相"分轨。flag 关 / 库不存在 / 打开失败 = 空追加，零行为变化。
                    val mainDbLayers = runCatching {
                        withContext(Dispatchers.IO) {
                            com.example.xiaofucamera.data.store.MainDbBridge
                                .loadMainDbLayers(
                                    appContext,
                                    com.example.xiaofucamera.data.store.MainDbBridge.PROJECT_NAME_DEFAULT
                                )
                        }
                    }.getOrElse { failure ->
                        Log.w(
                            com.example.xiaofucamera.data.store.MainDbBridge.TAG,
                            "主库层加载失败（跳过，不影响 SHP 层）：${failure.message}"
                        )
                        emptyList()
                    }
                    _mapLayers.update {
                        MapLayerColumnizer.columnizeAll(layers) +
                            mainDbLayers.map(MapLayerColumnizer::columnize)
                    }
                    restoreDataShpLayers(layers)
                }
                .onFailure { failure -> reportFailure("loadMapLayers", failure) }
        }
    }

    /**
     * 块2a-3：启动从 `layers` 里的 `MapLayer(SHP)` 解析运行时 `VectorSpotLayer`
     * （路径 = `JonyMap/data/<层>/`，与图层管理/采集选层共用同一份文件，不双份）。
     * 解析失败只记日志（图层仍在列表里只读显示），不崩。
     */
    private fun restoreDataShpLayers(layers: List<MapLayer>) {
        val targets = layers.filter {
            it.type == com.example.xiaofucamera.domain.model.LayerType.SHP && !it.filePath.isNullOrBlank()
        }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            vectorWorkMutex.withLock {
                for (layer in targets) {
                    val path = layer.filePath ?: continue
                    val existing = spotRepository.vectorLayers.value.firstOrNull {
                        it.layerName == layer.name || it.store.shpPath == path
                    }
                    if (existing != null && existing.store.shpPath == path) continue
                    _vectorWorkBusy.update { true }
                    val start = android.os.SystemClock.elapsedRealtime()
                    try {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                val built = com.example.xiaofucamera.data.parser.shp.ShapefileImporter.build(
                                    File(path),
                                    layer.shpMeta?.nameField ?: layer.idField,
                                )
                                if (built.layerName == layer.name) built else VectorSpotLayer(
                                    layerName = layer.name,
                                    sourceName = built.sourceName,
                                    idField = built.idField,
                                    spotIds = built.spotIds,
                                    rawSpotIds = built.rawSpotIds,
                                    store = built.store,
                                    dbfEncoding = built.dbfEncoding,
                                )
                            }
                        }.onSuccess { rt ->
                            if (existing != null && existing.layerName != rt.layerName) {
                                spotRepository.removeVectorLayer(existing.layerName)
                            }
                            spotRepository.importVectorLayer(rt)
                            val ms = android.os.SystemClock.elapsedRealtime() - start
                            android.util.Log.i(
                                "XC_Restore",
                                "恢复数据层「${layer.name}」：${ms}ms，${rt.store.featureCount} 要素，" +
                                    "idField=${rt.idField}"
                            )
                        }.onFailure { e ->
                            android.util.Log.w(
                                "XC_Restore",
                                "恢复数据层「${layer.name}」失败（跳过，列表保持只读）：${e.message}"
                            )
                        }
                    } finally {
                        _vectorWorkBusy.update { false }
                    }
                }
            }
        }
    }

    private fun observeFolderRestoration() {
        viewModelScope.launch {
            combine(folders, settings) { currentFolders, currentSettings ->
                currentFolders to currentSettings
            }.collect { (currentFolders, currentSettings) ->
                if (
                    currentSettings.rememberFolderSelection &&
                    currentFolders.isNotEmpty() &&
                    !hasRestoredFolderSelection
                ) {
                    restoreFolderSelection(currentFolders)
                    hasRestoredFolderSelection = true
                }
            }
        }
    }

    private suspend fun restoreFolderSelection(currentFolders: List<FolderNode>) {
        val saved = settingsRepository.getLastSelectedFolderPath().orEmpty()
        if (saved.isBlank()) return
        // 兼容两种格式：旧=纯 ids 数组（按手选语义恢复）；新=LastFolderSelection{ids,manual}
        val selection = runCatching {
            json.decodeFromString<LastFolderSelection>(saved)
        }.getOrElse {
            val ids = runCatching { json.decodeFromString<List<String>>(saved) }.getOrNull()
                ?: return
            LastFolderSelection(ids, manual = true)
        }
        var candidates = currentFolders
        val path = mutableListOf<FolderNode>()
        selection.ids.forEach { id ->
            val folder = candidates.firstOrNull { it.id == id } ?: return@forEach
            path += folder
            candidates = folder.children
        }
        // 收尾批次第 3 件跨会话对齐：上次是图斑接线（manual=false）选的目录，
        // 而图斑选择已被取消/未持久化（spot=null）→ 该路径属「最近选中残留」，
        // 恢复它必然造成未选图斑拍照误归档——直接不恢复（spot 恢复链
        // restoreSpotSelection 会在 spot 有效时重新接线图斑目录）。
        val spotRestored = settingsRepository.getSelectedSpot() != null
        if (path.isNotEmpty() && (selection.manual || spotRestored)) {
            _selectedFolderPath.update { SelectedFolderPath(path) }
            _selectedFolderManual.value = selection.manual
        }
    }

    private suspend fun refreshPhotos() {
        runCatching { loadPhotosUseCase() }
            .onSuccess { loaded ->
                _photos.update { loaded }
                _latestPhotoUri.update { loaded.maxByOrNull(Photo::timestamp)?.uri }
            }
            .onFailure { failure -> reportFailure("refreshPhotos", failure) }
    }

    private fun persistSetting(block: suspend () -> Unit) {
        viewModelScope.launch {
            runCatching { block() }
                .onFailure { failure -> reportFailure("saveSettings", failure) }
        }
    }

    /**
     * 统一失败上报（第二轮质检 EXC-1/EXC-2）。
     *
     * 旧实现只写 `_errorMessage`，而全库**没有任何 UI 订阅它** → 所有失败都是静默的，
     * 且不留 logcat。现在两件事一起做：
     * 1. **先落 logcat**（tag `XC_App`，带 operation + 完整堆栈）——现场排障的唯一线索；
     * 2. 再给用户**人话文案**（operation 映射）+ 原始 message 作细节，由 AppNavHost 的
     *    Snackbar 呈现（[errorMessage] → `clearError()`）。
     */
    private fun reportFailure(operation: String, failure: Throwable? = null) {
        if (failure != null) {
            android.util.Log.e(LOG_TAG, "$operation 失败", failure)
        } else {
            android.util.Log.e(LOG_TAG, "$operation 失败")
        }
        val human = when {
            operation.startsWith("refreshPhotoMarks") -> "照片扫描失败"
            operation.startsWith("refreshHwbkBackups") || operation.startsWith("deleteHwbkBackups") ->
                "原图备份清理失败（系统可能限制删除公共目录文件，请用文件管理器清理）"
            operation.startsWith("importVectorLayer") || operation.startsWith("importSpotPack") ->
                "图层导入失败"
            operation.startsWith("saveSettings") || operation.startsWith("persistSetting") ->
                "设置保存失败"
            operation.startsWith("selectSpot") -> "图斑目录创建失败"
            operation.startsWith("loadPhotos") || operation.startsWith("refreshPhotos") ->
                "照片加载失败"
            else -> "操作失败"
        }
        val detail = failure?.message?.takeIf { it.isNotBlank() }
        _errorMessage.update { if (detail == null) human else "$human：$detail" }
    }

    /** Snackbar 展示后清空（防旋转/重组时重复弹）。 */
    fun clearError() {
        _errorMessage.value = null
    }

    private fun flattenFolders(nodes: List<FolderNode>): List<FolderNode> = buildList {
        nodes.forEach { node ->
            add(node)
            addAll(flattenFolders(node.children))
        }
    }

    private companion object {
        /** 日志 tag 统一前缀（第二轮质检 LOG-1：`adb logcat -s XC_*` 一条命令抓全应用）。 */
        const val LOG_TAG = "XC_App"

        /**
         * 启动恢复时等首个定位的上限（毫秒）。
         *
         * 30 秒是"冷启动 + 室外首次定位"的常见耗时量级；等不到就按
         * [RestoreReason.POSITION_UNKNOWN] 只预填（不猜"一定是同一场地"）。
         */
        const val RESTORE_WAIT_MILLIS: Long = 30_000L
    }
}
