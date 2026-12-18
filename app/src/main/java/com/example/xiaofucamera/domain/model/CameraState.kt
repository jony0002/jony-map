package com.example.xiaofucamera.domain.model

/**
 * 相机运行时状态。
 * 还原自 jadx 反编译产物 CameraState.java（componentN 顺序即字段顺序）。
 */
data class CameraState(
    val isReady: Boolean = false,
    val isTakingPhoto: Boolean = false,
    val flashMode: FlashMode = FlashMode.OFF,
    val cameraFacing: CameraFacing = CameraFacing.BACK,
    val errorMessage: String? = null,
    val zoomRatio: Float = 1.0f,
    val minZoomRatio: Float = 1.0f,
    val maxZoomRatio: Float = 10.0f
)
