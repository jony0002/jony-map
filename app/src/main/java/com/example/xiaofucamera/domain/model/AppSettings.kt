package com.example.xiaofucamera.domain.model

/**
 * 应用全局设置。
 * 还原自 jadx 反编译产物 AppSettings.java（componentN 顺序即字段顺序）。
 */
data class AppSettings(
    val writeGpsCoordinates: Boolean = true,
    val writeOrientation: Boolean = true,
    val showCompass: Boolean = true,
    val showLocationInfo: Boolean = true,
    /** 0.6.2（R4）：原点模式开关。**默认关**；打开后行为与 0.6.1 完全一致（门/弹窗/R9 计数均不动）。 */
    val originModeEnabled: Boolean = false,
    val showGridLines: Boolean = false,
    val showCrosshair: Boolean = false,
    val showMiniMap: Boolean = true,
    val showMiniMapLocationMarker: Boolean = true,
    /**
     * v0.2.2 子项④ **退役字段**：全局「相片标记」开关已由按图层的
     * [com.example.xiaofucamera.data.photomark.PhotoMarkLayerPrefs] 取代，本字段
     * 无任何业务消费点。**保留仅为 DataStore 键空间稳定**（存储标识符纪律：
     * 删字段即删键，升版会丢老用户既有值），不要再用它做任何显隐判断。
     */
    @Deprecated("v0.2.2：全局相片标记开关退役，改用 PhotoMarkLayerPrefs 每层两开关")
    val showMiniMapPhotoMarkers: Boolean = true,
    val mapBaseLayer: MapBaseLayer = MapBaseLayer.TIANDITU_IMAGERY,
    val tiandituApiKey: String = "",
    /** 高德 Web 服务 Key（逆地理编码用，注意不是 Android 端 Key）。 */
    val amapApiKey: String = "",
    val geocodeProvider: GeocodeProvider = GeocodeProvider.AUTO,
    val rememberFolderSelection: Boolean = true,
    val photoNamingRule: PhotoNamingRule = PhotoNamingRule.DATE_TIME,
    /**
     * 12-05 **退役字段**：相机页自 `4369da0` 起每次进入一律 `FlashMode.OFF`，
     * 不再读该键；设置页入口与写入链路（VM / 仓储 `setDefaultFlashMode`）已删除。
     *
     * 保留字段与读取只为**键空间稳定**（同 [showMiniMapPhotoMarkers] 的先例）：
     * 设备上残留的 `default_flash_mode=FLASH` 不清理——无消费点，已失效无害。
     * 不要再用它做任何初始值/显隐判断。
     */
    @Deprecated("12-05：默认闪光灯模式退役，相机页每次进入固定 OFF")
    val defaultFlashMode: FlashMode = FlashMode.OFF,
    val watermarkSettings: WatermarkSettings = WatermarkSettings(),
    val autoSubfolderSettings: AutoSubfolderSettings = AutoSubfolderSettings(),
    val arLayerSettings: ARLayerSettings = ARLayerSettings(),
    /** 图斑文件夹命名方式（v0.2 R4；契约见 docs/spotpack_contract_v1.md §4） */
    val spotFolderNaming: SpotFolderNaming = SpotFolderNaming.SPOT_ID,
    /** 图斑照片命名方式（v0.2 R4；契约见 docs/spotpack_contract_v1.md §7） */
    val spotPhotoNaming: SpotPhotoNaming = SpotPhotoNaming.SPOT_ID_TIME
)
