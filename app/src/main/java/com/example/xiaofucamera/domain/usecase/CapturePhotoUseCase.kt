package com.example.xiaofucamera.domain.usecase

import android.net.Uri
import com.example.xiaofucamera.domain.model.AppSettings
import com.example.xiaofucamera.domain.model.PhotoMetadata
import com.example.xiaofucamera.domain.repository.CameraRepository
import javax.inject.Inject
import kotlinx.coroutines.Deferred

/**
 * 拍照并写入元数据到指定文件夹。
 *
 * [metadata] 传「进行中的采集」（Deferred）：快门不等元数据，实现在后处理时才 await，
 * 见 CameraRepository.capturePhoto 的注释。
 */
class CapturePhotoUseCase @Inject constructor(
    private val cameraRepository: CameraRepository
) {
    suspend operator fun invoke(
        metadata: Deferred<PhotoMetadata>,
        settings: AppSettings,
        folderPath: String,
        spotId: String? = null
    ): Uri? = cameraRepository.capturePhoto(metadata, settings, folderPath, spotId)
}
