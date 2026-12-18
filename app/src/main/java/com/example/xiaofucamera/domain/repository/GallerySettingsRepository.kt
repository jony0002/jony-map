package com.example.xiaofucamera.domain.repository

import com.example.xiaofucamera.domain.model.GalleryViewMode
import com.example.xiaofucamera.domain.model.PhotoSortOrder
import kotlinx.coroutines.flow.StateFlow

/**
 * 相册偏好设置（排序方式 / 浏览模式）仓储。
 */
interface GallerySettingsRepository {

    fun getSortOrderFlow(): StateFlow<PhotoSortOrder>

    fun getViewModeFlow(): StateFlow<GalleryViewMode>

    suspend fun setSortOrder(order: PhotoSortOrder)

    suspend fun setViewMode(mode: GalleryViewMode)
}
