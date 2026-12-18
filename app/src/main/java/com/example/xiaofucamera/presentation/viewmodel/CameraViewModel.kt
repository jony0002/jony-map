package com.example.xiaofucamera.presentation.viewmodel

import android.net.Uri
import androidx.camera.core.Camera
import androidx.camera.core.ImageCapture
import androidx.camera.core.ZoomState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.xiaofucamera.core.ar.CameraProfile
import com.example.xiaofucamera.domain.model.AppSettings
import com.example.xiaofucamera.domain.model.CameraFacing
import com.example.xiaofucamera.domain.model.CameraState
import com.example.xiaofucamera.domain.model.FlashMode
import com.example.xiaofucamera.domain.repository.CameraRepository
import com.example.xiaofucamera.domain.repository.LocationRepository
import com.example.xiaofucamera.domain.usecase.CapturePhotoUseCase
import com.example.xiaofucamera.data.repository.CaptureMetadataProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class CameraViewModel @Inject constructor(
    private val cameraRepository: CameraRepository,
    private val capturePhotoUseCase: CapturePhotoUseCase,
    private val metadataProvider: CaptureMetadataProvider,
    /**
     * 实时定位的唯一来源。
     *
     * 暴露给视图层（而不是在这里 init/onCleared 自动订阅）是因为**订阅时机与权限绑定**：
     * 权限「拒绝 → 授予」后必须重新 acquire，而 ViewModel 的生命周期跨不过这个变化。
     * 视图层用 `DisposableEffect(定位权限)` 订阅，权限一变就重订阅。
     */
    val locationRepository: LocationRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(CameraState())
    val uiState: StateFlow<CameraState> = _uiState.asStateFlow()

    private val _lastCapturedUri = MutableStateFlow<Uri?>(null)
    val lastCapturedUri: StateFlow<Uri?> = _lastCapturedUri.asStateFlow()

    /**
     * AR 叠加用的相机物理档案（焦距 / 传感器尺寸 / 安装角）。
     *
     * 单独开一个流而不是塞进 [CameraState]：它只在相机重新绑定时变一次，
     * 跟「拍照中 / 闪光模式 / 变焦」这些高频状态没有关系；
     * 混在一起会让每次变焦都触发叠加层重算相机档案。
     */
    private val _cameraProfile = MutableStateFlow<CameraProfile?>(null)
    val cameraProfile: StateFlow<CameraProfile?> = _cameraProfile.asStateFlow()

    fun capturePhoto(
        settings: AppSettings? = null,
        folderPath: String = "",
        /** 选定图斑时传（照片命名走契约 {spotId}_{yyyyMMdd_HHmmss_SSS}，见 docs/spotpack_contract_v1.md） */
        spotId: String? = null
    ) {
        if (_uiState.value.isTakingPhoto) return
        _uiState.update { state -> state.copy(isTakingPhoto = true, errorMessage = null) }
        viewModelScope.launch {
            // 拍照时实时采集 GPS/罗盘元数据（修复反编译缺口 A1：原为空 PhotoMetadata()）
            // 传 settings 以便按需解析地址（地址信息水印）
            val effectiveSettings = settings ?: AppSettings()
            // 元数据采集与拍照**并行**：原先 await 完整采集（定位 3s 超时 + 姿态 500ms +
            // 地址网络请求）才调 takePicture，快门延迟全在这——按下快门到真正成像隔着
            // 一大截，期间转动手机就拍到转动后的画面。现在立即快门，元数据在后处理时才收口。
            // 采集失败由保存链路降级为空元数据（照片不丢），见 CameraRepositoryImpl。
            val metadataDeferred = async { metadataProvider.collect(effectiveSettings) }
            runCatching {
                capturePhotoUseCase(
                    metadataDeferred,
                    effectiveSettings,
                    folderPath,
                    spotId
                )
            }.onSuccess { uri ->
                if (uri != null) {
                    _lastCapturedUri.update { uri }
                    _uiState.update { state ->
                        state.copy(isTakingPhoto = false, errorMessage = null)
                    }
                } else {
                    _uiState.update { state ->
                        state.copy(
                            isTakingPhoto = false,
                            errorMessage = "相机未就绪或缺少存储权限"
                        )
                    }
                    // 拍照没发生，元数据采集没有消费者了，别让地址解析等继续跑
                    metadataDeferred.cancel()
                }
            }.onFailure { failure ->
                metadataDeferred.cancel()
                _uiState.update { state ->
                    state.copy(
                        isTakingPhoto = false,
                        errorMessage = failure.message ?: "未知错误"
                    )
                }
            }
        }
    }

    fun switchCamera() {
        val facing = if (_uiState.value.cameraFacing == CameraFacing.BACK) {
            CameraFacing.FRONT
        } else {
            CameraFacing.BACK
        }
        _uiState.update { state -> state.copy(cameraFacing = facing) }
        cameraRepository.switchCamera()
    }

    fun setFlashMode(mode: FlashMode) {
        val cameraXMode = when (mode) {
            FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
            FlashMode.FLASH, FlashMode.TORCH -> ImageCapture.FLASH_MODE_ON
            FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
        }
        cameraRepository.setFlashMode(cameraXMode)
        cameraRepository.setTorchMode(mode == FlashMode.TORCH)
        _uiState.update { state -> state.copy(flashMode = mode) }
    }

    fun setTorchMode(enabled: Boolean) {
        cameraRepository.setTorchMode(enabled)
        _uiState.update { state ->
            state.copy(flashMode = if (enabled) FlashMode.TORCH else FlashMode.OFF)
        }
    }

    fun setZoomRatio(ratio: Float) {
        val zoomState = getZoomState().value
        val clamped = ratio.coerceIn(zoomState.minZoomRatio, zoomState.maxZoomRatio)
        cameraRepository.setZoomRatio(clamped)
        _uiState.update { state -> state.copy(zoomRatio = clamped) }
    }

    fun startFocusAndMetering(x: Float, y: Float, width: Int, height: Int): Boolean =
        cameraRepository.startFocusAndMetering(x, y, width, height)

    fun updateCamera(camera: Camera?) {
        cameraRepository.updateCamera(camera)
        // 档案随相机绑定一起刷新（切换前后摄 / 重新进入页面都会走这里）
        _cameraProfile.value = cameraRepository.cameraProfile()
        updateZoomState()
    }

    /** 预览流实际分辨率（D2.5 任务 1）：由绑定处回报，供 FOV 校验判"是否被裁切"。 */
    fun updatePreviewResolution(width: Int, height: Int) {
        cameraRepository.updatePreviewResolution(width, height)
    }

    fun updateImageCapture(imageCapture: ImageCapture?) {
        cameraRepository.updateImageCapture(imageCapture)
    }

    /** 退出地图页时用：只清掉自己那张用例，别误伤相机页刚绑定的新用例。 */
    fun clearImageCaptureIf(imageCapture: ImageCapture?) {
        cameraRepository.clearImageCaptureIf(imageCapture)
    }

    fun getZoomState(): StateFlow<ZoomState> = cameraRepository.getZoomState()

    fun toggleFlashMode() {
        val nextMode = when (_uiState.value.flashMode) {
            FlashMode.OFF -> FlashMode.FLASH
            FlashMode.FLASH -> FlashMode.TORCH
            FlashMode.TORCH -> FlashMode.AUTO
            FlashMode.AUTO -> FlashMode.OFF
        }
        setFlashMode(nextMode)
    }

    fun onCameraReady() {
        _uiState.update { state -> state.copy(isReady = true) }
        updateZoomState()
    }

    fun onImageCaptureReady(imageCapture: ImageCapture) {
        updateImageCapture(imageCapture)
    }

    fun updateZoomState() {
        val zoomState = getZoomState().value
        _uiState.update { state ->
            state.copy(
                zoomRatio = zoomState.zoomRatio,
                minZoomRatio = zoomState.minZoomRatio,
                maxZoomRatio = zoomState.maxZoomRatio
            )
        }
    }
}
