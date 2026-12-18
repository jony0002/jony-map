package com.example.xiaofucamera.domain.repository

import com.example.xiaofucamera.domain.model.ARLayerSettings
import com.example.xiaofucamera.domain.model.AppSettings
import com.example.xiaofucamera.domain.model.AutoSubfolderSettings
import com.example.xiaofucamera.domain.model.GeocodeProvider
import com.example.xiaofucamera.domain.model.MapBaseLayer
import com.example.xiaofucamera.domain.model.PhotoNamingRule
import com.example.xiaofucamera.domain.model.SpotFolderNaming
import com.example.xiaofucamera.domain.model.SpotPhotoNaming
import com.example.xiaofucamera.domain.model.WatermarkSettings
import kotlinx.coroutines.flow.StateFlow

/**
 * 应用设置仓储。
 */
interface SettingsRepository {

    fun getSettingsFlow(): StateFlow<AppSettings>

    suspend fun getLastSelectedFolderPath(): String?

    suspend fun saveLastSelectedFolderPath(path: String)

    /** 选定的外业图斑（JSON，SelectedSpot）；未选时为 null。契约见 docs/spotpack_contract_v1.md */
    suspend fun getSelectedSpot(): String?

    suspend fun saveSelectedSpot(payload: String?)

    suspend fun setPhotoNamingRule(rule: PhotoNamingRule)

    /** 图斑文件夹命名方式（v0.2 R4，契约见 docs/spotpack_contract_v1.md §4） */
    suspend fun setSpotFolderNaming(naming: SpotFolderNaming)

    /** 图斑照片命名方式（v0.2 R4，契约见 docs/spotpack_contract_v1.md §7） */
    suspend fun setSpotPhotoNaming(naming: SpotPhotoNaming)

    suspend fun setWriteGpsCoordinates(enabled: Boolean)

    suspend fun setWriteOrientation(enabled: Boolean)

    suspend fun setShowGridLines(enabled: Boolean)

    suspend fun setShowCrosshair(enabled: Boolean)

    suspend fun setShowCompass(enabled: Boolean)

    suspend fun setShowLocationInfo(enabled: Boolean)

    /** 0.6.2（R4）：原点模式开关（默认关；打开后行为不变）。 */
    suspend fun setOriginModeEnabled(enabled: Boolean)

    suspend fun setShowMiniMap(enabled: Boolean)

    suspend fun setShowMiniMapLocationMarker(enabled: Boolean)

    /**
     * v0.2.2 子项④：全局相片标记开关退役。保留方法仅为接口与实现对称
     * （DataStore 键不删 = 存储标识符纪律），**不得新增调用点**。
     */
    @Deprecated("v0.2.2：改用 PhotoMarkLayerPrefs 每层两开关")
    suspend fun setShowMiniMapPhotoMarkers(enabled: Boolean)

    suspend fun setMapBaseLayer(layer: MapBaseLayer)

    suspend fun setARLayerSettings(settings: ARLayerSettings)

    suspend fun setWatermarkSettings(settings: WatermarkSettings)

    suspend fun setAutoSubfolderSettings(settings: AutoSubfolderSettings)

    suspend fun setRememberFolderSelection(enabled: Boolean)

    suspend fun setTiandituApiKey(key: String)

    suspend fun setAmapApiKey(key: String)

    suspend fun setGeocodeProvider(provider: GeocodeProvider)
}
