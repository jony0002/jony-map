package com.example.xiaofucamera.presentation.viewmodel

import androidx.lifecycle.ViewModel
import com.example.xiaofucamera.domain.repository.LocationRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 点击照片箭头瞬间的地图视角，供从照片详情返回时恢复。 */
data class MapFocus(
    val latitude: Double,
    val longitude: Double,
    val zoomLevel: Double
)

/**
 * 地图页的依赖宿主（定位订阅 + 视角恢复）。
 *
 * v0.2.1 第 12 件：照片标记的 EXIF 读取职责移出——改由 PhotoMarkRepository
 * （磁盘扫描 + DataStore 索引缓存 + 增量失效）统一承担，本类不再逐张读 EXIF。
 *
 * 定位订阅用引用计数（[LocationRepository.acquire] / [release]）：
 * 地图页与相机页同时订阅时只注册一份系统监听，谁都不订阅时才真正停掉。
 */
@HiltViewModel
class MapViewModel @Inject constructor(
    val locationRepository: LocationRepository
) : ViewModel() {

    // ---- 视角恢复：从照片详情返回时回到点开的那个箭头 ----
    // MapScreen 的 Composable 在 navigate(PhotoViewer) 时销毁（remember 的 MapView、
    // hasCenteredOnLocation 等全部重建），而这个 ViewModel 归导航栈里还活着的
    // MapView entry 所有，返回时仍在——正好把「点击箭头瞬间的视角」带到重建后的地图页，
    // 压掉重建后「首次定位居中」把视图拽回定位点的行为。
    private val _pendingFocus = MutableStateFlow<MapFocus?>(null)
    val pendingFocus: StateFlow<MapFocus?> = _pendingFocus.asStateFlow()

    /** 点击照片箭头时记录当时视角，供返回后恢复。 */
    fun recordFocus(latitude: Double, longitude: Double, zoomLevel: Double) {
        _pendingFocus.value = MapFocus(latitude, longitude, zoomLevel)
    }

    /** 视角已恢复，清掉（不清的话下次进地图页会无端跳一次）。 */
    fun consumeFocus() {
        _pendingFocus.value = null
    }
}
