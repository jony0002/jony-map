package com.example.xiaofucamera.data.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.xiaofucamera.domain.model.GalleryViewMode
import com.example.xiaofucamera.domain.model.PhotoSortOrder
import com.example.xiaofucamera.domain.repository.GallerySettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 相册偏好 DataStore。
 * 还原自 jadx 反编译产物 GallerySettingsRepositoryImplKt.galleryDataStore
 * （preferencesDataStore("gallery_settings")）。
 */
private val Context.galleryDataStore: DataStore<Preferences> by preferencesDataStore(name = "gallery_settings")

/**
 * 相册偏好（排序方式 / 浏览模式）仓储实现。
 *
 * 还原自 jadx 反编译产物 GallerySettingsRepositoryImpl.java：
 * - 两个偏好均以枚举名字符串存放，读取失败时回退 GRID / DATE_DESC；
 * - 原产物的两个 Flow 由 dataStore.data.map { } 得到，因 domain 接口要求 StateFlow，
 *   此处按还原要求用 stateIn(scope, SharingStarted.Eagerly, 默认值) 转换。
 */
@Singleton
class GallerySettingsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : GallerySettingsRepository {

    companion object {
        private val VIEW_MODE = stringPreferencesKey("view_mode")
        private val SORT_ORDER = stringPreferencesKey("sort_order")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val viewModeFlow: StateFlow<GalleryViewMode> = context.galleryDataStore.data
        .map { preferences ->
            val raw = preferences[VIEW_MODE] ?: GalleryViewMode.GRID.name
            runCatching { GalleryViewMode.valueOf(raw) }.getOrDefault(GalleryViewMode.GRID)
        }
        .stateIn(scope, SharingStarted.Eagerly, GalleryViewMode.GRID)

    private val sortOrderFlow: StateFlow<PhotoSortOrder> = context.galleryDataStore.data
        .map { preferences ->
            val raw = preferences[SORT_ORDER] ?: PhotoSortOrder.DATE_DESC.name
            runCatching { PhotoSortOrder.valueOf(raw) }.getOrDefault(PhotoSortOrder.DATE_DESC)
        }
        .stateIn(scope, SharingStarted.Eagerly, PhotoSortOrder.DATE_DESC)

    override fun getSortOrderFlow(): StateFlow<PhotoSortOrder> = sortOrderFlow

    override fun getViewModeFlow(): StateFlow<GalleryViewMode> = viewModeFlow

    override suspend fun setSortOrder(order: PhotoSortOrder) {
        context.galleryDataStore.edit { preferences ->
            preferences[SORT_ORDER] = order.name
        }
    }

    override suspend fun setViewMode(mode: GalleryViewMode) {
        context.galleryDataStore.edit { preferences ->
            preferences[VIEW_MODE] = mode.name
        }
    }
}
