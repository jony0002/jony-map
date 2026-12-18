package com.example.xiaofucamera.domain.repository

import android.net.Uri
import androidx.camera.core.Camera
import androidx.camera.core.ImageCapture
import androidx.camera.core.ZoomState
import com.example.xiaofucamera.core.ar.CameraProfile
import com.example.xiaofucamera.domain.model.AppSettings
import com.example.xiaofucamera.domain.model.PhotoMetadata
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.flow.StateFlow

/**
 * 相机能力仓储。
 * 签名从字节码提取；getZoomState() 原返回 CameraX 的 androidx.camera.core.ZoomState 状态流。
 */
interface CameraRepository {

    /**
     * 拍照并保存。[metadata] 是**进行中**的元数据采集（与拍照并行启动）：
     * 实现在快门走完、进入后处理时才 await 它——快门响应不等定位/地址解析，
     * 见 2026-10-26 的「快门偏长、拍到转动后画面」。
     *
     * [spotId] 选定图斑时传（契约 docs/spotpack_contract_v1.md §7）：
     * 照片命名改走 {spotId}_{yyyyMMdd_HHmmss_SSS}；null 走原命名规则。
     */
    suspend fun capturePhoto(
        metadata: Deferred<PhotoMetadata>,
        settings: AppSettings,
        folderPath: String,
        spotId: String? = null
    ): Uri?

    fun getZoomState(): StateFlow<ZoomState>

    /**
     * 当前相机的 AR 物理档案（焦距 / 传感器物理尺寸 / 传感器安装角）。
     *
     * 与 EXIF 口径的 35mm 等效焦距**不是同一个量**，见 [com.example.xiaofucamera.core.ar.CameraProfile]。
     * 读不到（相机未绑定 / 机型不报特性）返回 null，叠加层据此直接不绘制——
     * 宁可没有叠加，也不要画一条位置算错的线。
     */
    fun cameraProfile(): CameraProfile?

    fun setFlashMode(mode: Int)

    fun setTorchMode(enabled: Boolean)

    fun setZoomRatio(ratio: Float)

    fun startFocusAndMetering(x: Float, y: Float, width: Int, height: Int): Boolean

    fun switchCamera()

    fun updateCamera(camera: Camera?)

    /**
     * 预览流实际分辨率（D2.5 任务 1 FOV 校验用）。
     *
     * CameraX 1.3.1 的 `CameraInfo` 不暴露分辨率，只有 `Preview.getResolutionInfo()`；
     * 而 `Preview` 用例在 UI 层创建，所以由绑定处回报一次。默认空实现——
     * 测试替身与不关心 FOV 的调用方不需要实现。
     */
    fun updatePreviewResolution(width: Int, height: Int) = Unit

    fun updateImageCapture(imageCapture: ImageCapture?)

    /**
     * 仅当当前持有的拍照用例仍是 [capture] 时才清空。
     *
     * 地图页退出时会解绑自己的 ImageCapture，但导航返回瞬间相机页可能已经重新绑定并写入了
     * 新的用例；此时无条件置空会让相机页的拍照静默失效（点了快门没反应）。
     */
    fun clearImageCaptureIf(capture: ImageCapture?)
}
