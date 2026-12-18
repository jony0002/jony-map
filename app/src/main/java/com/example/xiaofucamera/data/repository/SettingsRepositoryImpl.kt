package com.example.xiaofucamera.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.xiaofucamera.core.SecureKeys
import com.example.xiaofucamera.domain.model.ARLayerSettings
import com.example.xiaofucamera.domain.model.AppSettings
import com.example.xiaofucamera.domain.model.AutoSubfolderSettings
import com.example.xiaofucamera.domain.model.FlashMode
import com.example.xiaofucamera.domain.model.GeocodeProvider
import com.example.xiaofucamera.domain.model.MapBaseLayer
import com.example.xiaofucamera.domain.model.PhotoNamingRule
import com.example.xiaofucamera.domain.model.SpotFolderNaming
import com.example.xiaofucamera.domain.model.SpotPhotoNaming
import com.example.xiaofucamera.domain.model.WatermarkAlignment
import com.example.xiaofucamera.domain.model.WatermarkSettings
import com.example.xiaofucamera.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 应用设置 DataStore。
 * 还原自 jadx 反编译产物 SettingsRepositoryImplKt.dataStore（preferencesDataStore("settings")）。
 */
private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

/**
 * 应用设置仓储实现。
 *
 * 还原自 jadx 反编译产物 SettingsRepositoryImpl.java：
 * - 开关类设置用 booleanPreferencesKey，枚举用 stringPreferencesKey（存枚举名），
 *   复合对象（水印 / 自动子文件夹 / AR 图层）序列化为 JSON 字符串存放；
 * - getSettingsFlow() 原为 dataStore.data.map { ... }，因 domain 接口要求 StateFlow，
 *   此处按还原要求用 stateIn(scope, SharingStarted.Eagerly, AppSettings()) 转换。
 */
@Singleton
class SettingsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : SettingsRepository {

    companion object {
        private val WRITE_GPS_COORDINATES = booleanPreferencesKey("write_gps_coordinates")
        private val WRITE_ORIENTATION = booleanPreferencesKey("write_orientation")
        private val SHOW_COMPASS = booleanPreferencesKey("show_compass")
        private val SHOW_LOCATION_INFO = booleanPreferencesKey("show_location_info")
        private val ORIGIN_MODE_ENABLED = booleanPreferencesKey("origin_mode_enabled")   // 0.6.2（R4）
        private val SHOW_GRID_LINES = booleanPreferencesKey("show_grid_lines")
        private val SHOW_CROSSHAIR = booleanPreferencesKey("show_crosshair")
        private val SHOW_MINI_MAP = booleanPreferencesKey("show_mini_map")
        private val SHOW_MINI_MAP_LOCATION_MARKER =
            booleanPreferencesKey("show_mini_map_location_marker")
        private val SHOW_MINI_MAP_PHOTO_MARKERS =
            booleanPreferencesKey("show_mini_map_photo_markers")
        private val MAP_BASE_LAYER = stringPreferencesKey("map_base_layer")
        private val TIANDITU_API_KEY = stringPreferencesKey("tianditu_api_key")
        private val AMAP_API_KEY = stringPreferencesKey("amap_api_key")
        private val GEOCODE_PROVIDER = stringPreferencesKey("geocode_provider")
        private val REMEMBER_FOLDER_SELECTION = booleanPreferencesKey("remember_folder_selection")
        private val LAST_SELECTED_FOLDER_PATH = stringPreferencesKey("last_selected_folder_path")
        private val SELECTED_SPOT = stringPreferencesKey("selected_spot")
        private val PHOTO_NAMING_RULE = stringPreferencesKey("photo_naming_rule")
        private val DEFAULT_FLASH_MODE = stringPreferencesKey("default_flash_mode")
        private val WATERMARK_SETTINGS = stringPreferencesKey("watermark_settings")
        private val AUTO_SUBFOLDER_SETTINGS = stringPreferencesKey("auto_subfolder_settings")
        private val WATERMARK_LAYOUT_VERSION = intPreferencesKey("watermark_layout_version")
        private val SPOT_FOLDER_NAMING = stringPreferencesKey("spot_folder_naming")
        private val SPOT_PHOTO_NAMING = stringPreferencesKey("spot_photo_naming")

        /**
         * 4 = positionY 语义改为「整块底边」后，把旧版遗留的基线坐标、以及缺字段的
         * 老 JSON（showLocation 默认 false）一并纠正。
         */
        /**
         * 5 = 真机联调时发现旧 JSON 里可能留着「首行基线」时代的坐标（0.6~0.9），
         * 在底边语义下会把水印拽到画面中部；这一版统一归位到默认底边。
         */
        /**
         * 7 = positionX 默认 0.05 → 0.0333（12dp/360dp），与相机页缩略图面板
         * （小地图）左边框 12dp 对齐。老数据里存的 0.05 会比小地图靠右 18px，
         * 用户要求两者以小地图左边框为准对齐，故此版把 positionX 一次性归位。
         */
        /**
         * 8 = 水印「方位 / 方位角」行由**磁北**改为**真北**口径（与十字标/方位读数统一，
         * 消除同屏 7.5° 分裂）。
         *
         * ⚠️ 本版**没有数据迁移动作**：方位口径是渲染时算的，不落盘，所以旧值不需要改。
         * 升版本号是为了让这个字段如实记录"这张水印是哪一版语义渲染出来的"——
         * 日后有人拿老照片核对水印与 EXIF（EXIF 仍存磁北）时，能靠版本号判断差在哪。
         * 迁移会落到 v3 以上那个分支，只补 showLocation，绝不触碰位置（见下）。
         */
        private const val WATERMARK_LAYOUT_VERSION_VALUE = 8
        private val AR_LAYER_SETTINGS = stringPreferencesKey("ar_layer_settings")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * 还原自 json$lambda$0 的 ignoreUnknownKeys，另加 coerceInputValues。
     *
     * coerceInputValues 的边界（已实测，别指望它解决 itemOrder）：它只在「属性有默认值」
     * 时把非法值替换为默认值，**对集合元素不生效** —— `{"itemOrder":["A","已删除的值"]}`
     * 在 List<WatermarkItemType> 与 List<WatermarkItemType?> 下都照样抛异常。
     * itemOrder 的未知枚举值改由 WatermarkItemType.kt 里的 LenientWatermarkItemTypes
     * 逐个元素剔除。
     */
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    init {
        // 一次性水印布局迁移：v1 的老默认是「居中 + 贴底 0.9」，勾上经纬度/地址后
        // 整块会一直长到画面最下缘。v2 改成「每行左对齐 + 0.85 + 底部安全边距」。
        // 只跑一次，之后用户自己在面板里改的对齐/位置不会被覆盖。
        scope.launch { migrateWatermarkLayoutIfNeeded() }
    }

    private suspend fun migrateWatermarkLayoutIfNeeded() {
        val current = context.settingsDataStore.data.first()[WATERMARK_LAYOUT_VERSION] ?: 1
        if (current >= WATERMARK_LAYOUT_VERSION_VALUE) return
        context.settingsDataStore.edit { preferences ->
            val raw = preferences[WATERMARK_SETTINGS]
            if (raw == null) {
                // 从未写过水印设置：没有旧数据需要迁移，直接标记完成。
                preferences[WATERMARK_LAYOUT_VERSION] = WATERMARK_LAYOUT_VERSION_VALUE
                return@edit
            }

            val decoded = runCatching { json.decodeFromString<WatermarkSettings>(raw) }.getOrNull()
            if (decoded == null) {
                // 解析失败时**不写版本号**，保持低版本，下次启动重试。
                //
                // 死循环风险（结论：可以接受，不要为了「只跑一次」把版本号写回去）：
                // 每次启动多付一次 DataStore 读取 + 一次 decodeFromString。水印设置
                // 是几百字节的 JSON，耗时在微秒级，且迁移跑在 init 的 IO 协程里，
                // 不阻塞 UI、不产生用户可感知的启动延迟。
                //
                // 反过来若这里写版本号，等于把「这次解析失败」永久固化成「已迁移完成」，
                // 之后即使数据被修好（或换用能容错的新解析器）也再不会重写 —— 那才是真丢数据。
                return@edit
            }

            // 老版本写出来的 JSON 里根本没有 showLocation 这个键，反序列化时
            // 用的是 data class 默认值 false，于是「经纬度水印」在升级后凭空消失。
            // 只有真正缺键的老数据才补 true；用户自己关掉的会保留 false。
            val legacyMissingLocation = !raw.contains("showLocation")

            // 位置重置（alignment / positionX / positionY）只对 v1、v2 的旧语义数据做。
            //
            // 为什么必须加 current < 3 这个条件：改之前只要版本号低于目标值就无条件
            // 重置，于是每次升版本都会把**全体用户**手动调好的水印位置抹掉，且用户
            // 完全无感（下次升到 7 就会重演一次）。v3 起 positionY 已是「整块底边」
            // 语义、positionX/alignment 也已是现行默认，数据本身没有旧语义残留，
            // 再重置只剩副作用。故 v3 及以后只做字段补齐，绝不触碰位置。
            val migrated = if (current < 3) {
                decoded.copy(
                    alignment = WatermarkAlignment.LEFT,
                    // v1/v2：positionY 是「首行基线」，取值 0.6~0.9；
                    // 在底边语义下会把整块拽到画面中部，统一归位到默认底边，
                    // positionX 同样归位（老值多是拖动残留）。
                    positionX = WatermarkSettings.DEFAULT_POSITION_X,
                    positionY = 0.84f,
                    showLocation = if (legacyMissingLocation) true else decoded.showLocation
                )
            } else if (current < 7) {
                // v7：只把 positionX 归位到与缩略图面板左边框对齐的新默认值，
                // positionY / alignment 等用户自己的数据一概不动。
                // （一次性偏离「v3+ 绝不触碰位置」的原则：这是主动的默认值变更，
                //   不是旧语义修复；v7 之后仍绝不触碰位置。）
                decoded.copy(
                    positionX = WatermarkSettings.DEFAULT_POSITION_X,
                    showLocation = if (legacyMissingLocation) true else decoded.showLocation
                )
            } else {
                decoded.copy(
                    showLocation = if (legacyMissingLocation) true else decoded.showLocation
                )
            }
            preferences[WATERMARK_SETTINGS] = json.encodeToString(migrated)
            preferences[WATERMARK_LAYOUT_VERSION] = WATERMARK_LAYOUT_VERSION_VALUE
        }
    }

    private val settingsFlow: StateFlow<AppSettings> = context.settingsDataStore.data
        .map { preferences -> buildAppSettings(preferences) }
        .stateIn(scope, SharingStarted.Eagerly, AppSettings())

    override fun getSettingsFlow(): StateFlow<AppSettings> = settingsFlow

    override suspend fun getLastSelectedFolderPath(): String? =
        context.settingsDataStore.data.map { it[LAST_SELECTED_FOLDER_PATH] }.first()

    override suspend fun saveLastSelectedFolderPath(path: String) {
        context.settingsDataStore.edit { preferences ->
            preferences[LAST_SELECTED_FOLDER_PATH] = path
        }
    }

    override suspend fun getSelectedSpot(): String? =
        context.settingsDataStore.data.map { it[SELECTED_SPOT] }.first()

    override suspend fun saveSelectedSpot(payload: String?) {
        context.settingsDataStore.edit { preferences ->
            if (payload == null) preferences.remove(SELECTED_SPOT)
            else preferences[SELECTED_SPOT] = payload
        }
    }

    override suspend fun setPhotoNamingRule(rule: PhotoNamingRule) {
        context.settingsDataStore.edit { preferences ->
            preferences[PHOTO_NAMING_RULE] = rule.name
        }
    }

    override suspend fun setSpotFolderNaming(naming: SpotFolderNaming) {
        context.settingsDataStore.edit { preferences ->
            preferences[SPOT_FOLDER_NAMING] = naming.name
        }
    }

    override suspend fun setSpotPhotoNaming(naming: SpotPhotoNaming) {
        context.settingsDataStore.edit { preferences ->
            preferences[SPOT_PHOTO_NAMING] = naming.name
        }
    }

    override suspend fun setWriteGpsCoordinates(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[WRITE_GPS_COORDINATES] = enabled
        }
    }

    override suspend fun setWriteOrientation(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[WRITE_ORIENTATION] = enabled
        }
    }

    override suspend fun setShowGridLines(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[SHOW_GRID_LINES] = enabled
        }
    }

    override suspend fun setShowCrosshair(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[SHOW_CROSSHAIR] = enabled
        }
    }

    override suspend fun setShowCompass(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[SHOW_COMPASS] = enabled
        }
    }

    override suspend fun setShowLocationInfo(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[SHOW_LOCATION_INFO] = enabled
        }
    }

    override suspend fun setOriginModeEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[ORIGIN_MODE_ENABLED] = enabled
        }
    }

    override suspend fun setShowMiniMap(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[SHOW_MINI_MAP] = enabled
        }
    }

    override suspend fun setShowMiniMapLocationMarker(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[SHOW_MINI_MAP_LOCATION_MARKER] = enabled
        }
    }

    /** v0.2.2 子项④：全局开关退役（键 SHOW_MINI_MAP_PHOTO_MARKERS 保留，见 [buildAppSettings] 读取端）。 */
    @Deprecated("v0.2.2：改用 PhotoMarkLayerPrefs 每层两开关")
    override suspend fun setShowMiniMapPhotoMarkers(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[SHOW_MINI_MAP_PHOTO_MARKERS] = enabled
        }
    }

    override suspend fun setMapBaseLayer(layer: MapBaseLayer) {
        context.settingsDataStore.edit { preferences ->
            preferences[MAP_BASE_LAYER] = layer.name
        }
    }

    override suspend fun setARLayerSettings(settings: ARLayerSettings) {
        context.settingsDataStore.edit { preferences ->
            preferences[AR_LAYER_SETTINGS] = json.encodeToString(settings)
        }
    }

    override suspend fun setWatermarkSettings(settings: WatermarkSettings) {
        context.settingsDataStore.edit { preferences ->
            preferences[WATERMARK_SETTINGS] = json.encodeToString(settings)
        }
    }

    override suspend fun setAutoSubfolderSettings(settings: AutoSubfolderSettings) {
        context.settingsDataStore.edit { preferences ->
            preferences[AUTO_SUBFOLDER_SETTINGS] = json.encodeToString(settings)
        }
    }

    override suspend fun setRememberFolderSelection(enabled: Boolean) {
        context.settingsDataStore.edit { preferences ->
            preferences[REMEMBER_FOLDER_SELECTION] = enabled
        }
    }

    /** 用户自填 Key 一律加密后再落盘（`v1:` 前缀的 Base64+XOR），不存明文。 */
    override suspend fun setTiandituApiKey(key: String) {
        context.settingsDataStore.edit { preferences ->
            preferences[TIANDITU_API_KEY] = SecureKeys.obfuscate(key)
        }
    }

    override suspend fun setAmapApiKey(key: String) {
        context.settingsDataStore.edit { preferences ->
            preferences[AMAP_API_KEY] = SecureKeys.obfuscate(key)
        }
    }

    override suspend fun setGeocodeProvider(provider: GeocodeProvider) {
        context.settingsDataStore.edit { preferences ->
            preferences[GEOCODE_PROVIDER] = provider.name
        }
    }

    @Suppress("DEPRECATION") // v0.2.2：showMiniMapPhotoMarkers 退役但键照读（存储标识符兼容）
    private fun buildAppSettings(preferences: Preferences): AppSettings = AppSettings(
        writeGpsCoordinates = preferences[WRITE_GPS_COORDINATES] ?: true,
        writeOrientation = preferences[WRITE_ORIENTATION] ?: true,
        showCompass = preferences[SHOW_COMPASS] ?: true,
        showLocationInfo = preferences[SHOW_LOCATION_INFO] ?: true,
        originModeEnabled = preferences[ORIGIN_MODE_ENABLED] ?: false,   // 0.6.2（R4）：默认关
        showGridLines = preferences[SHOW_GRID_LINES] ?: false,
        showCrosshair = preferences[SHOW_CROSSHAIR] ?: false,
        showMiniMap = preferences[SHOW_MINI_MAP] ?: true,
        showMiniMapLocationMarker = preferences[SHOW_MINI_MAP_LOCATION_MARKER] ?: true,
        showMiniMapPhotoMarkers = preferences[SHOW_MINI_MAP_PHOTO_MARKERS] ?: true,
        mapBaseLayer = preferences[MAP_BASE_LAYER]?.let { MapBaseLayer.fromString(it) }
            ?: MapBaseLayer.TIANDITU_IMAGERY,
        // 用户未填（或清空）时回落：本机 BuildConfig 覆盖 → 代码内混淆内置值。
        // 落盘的是密文，读出来先解密；没有 `v1:` 前缀的老数据按明文兼容。
        tiandituApiKey = preferences[TIANDITU_API_KEY]
            ?.let { SecureKeys.deobfuscate(it) }
            ?.takeIf { it.isNotBlank() }
            ?: SecureKeys.tiandituDefault,
        amapApiKey = preferences[AMAP_API_KEY]?.let { SecureKeys.deobfuscate(it) } ?: "",
        geocodeProvider = GeocodeProvider.fromString(preferences[GEOCODE_PROVIDER]),
        rememberFolderSelection = preferences[REMEMBER_FOLDER_SELECTION] ?: true,
        photoNamingRule = preferences[PHOTO_NAMING_RULE]?.let { PhotoNamingRule.fromString(it) }
            ?: PhotoNamingRule.DATE_TIME,
        defaultFlashMode = preferences[DEFAULT_FLASH_MODE]?.let { name ->
            runCatching { FlashMode.valueOf(name) }.getOrDefault(FlashMode.OFF)
        } ?: FlashMode.OFF,
        watermarkSettings = preferences[WATERMARK_SETTINGS]?.let { raw ->
            runCatching { json.decodeFromString<WatermarkSettings>(raw) }.getOrNull()
        } ?: WatermarkSettings(),
        autoSubfolderSettings = preferences[AUTO_SUBFOLDER_SETTINGS]?.let { raw ->
            runCatching { json.decodeFromString<AutoSubfolderSettings>(raw) }.getOrNull()
        } ?: AutoSubfolderSettings(),
        arLayerSettings = preferences[AR_LAYER_SETTINGS]?.let { raw ->
            runCatching { json.decodeFromString<ARLayerSettings>(raw) }.getOrNull()
        } ?: ARLayerSettings(),
        spotFolderNaming = preferences[SPOT_FOLDER_NAMING]?.let { SpotFolderNaming.fromString(it) }
            ?: SpotFolderNaming.SPOT_ID,
        spotPhotoNaming = preferences[SPOT_PHOTO_NAMING]?.let { SpotPhotoNaming.fromString(it) }
            ?: SpotPhotoNaming.SPOT_ID_TIME
    )
}
