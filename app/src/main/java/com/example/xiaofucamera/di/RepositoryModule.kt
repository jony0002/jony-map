package com.example.xiaofucamera.di

import com.example.xiaofucamera.data.repository.CameraRepositoryImpl
import com.example.xiaofucamera.data.repository.ExifRepositoryImpl
import com.example.xiaofucamera.data.repository.FolderRepositoryImpl
import com.example.xiaofucamera.data.repository.GalleryRepositoryImpl
import com.example.xiaofucamera.data.repository.GallerySettingsRepositoryImpl
import com.example.xiaofucamera.data.repository.GeocodingRepositoryImpl
import com.example.xiaofucamera.data.repository.LocationRepositoryImpl
import com.example.xiaofucamera.data.repository.MapLayerRepositoryImpl
import com.example.xiaofucamera.data.repository.SettingsRepositoryImpl
import com.example.xiaofucamera.data.repository.SpotRepositoryImpl
import com.example.xiaofucamera.domain.repository.CameraRepository
import com.example.xiaofucamera.domain.repository.ExifRepository
import com.example.xiaofucamera.domain.repository.FolderRepository
import com.example.xiaofucamera.domain.repository.GalleryRepository
import com.example.xiaofucamera.domain.repository.GallerySettingsRepository
import com.example.xiaofucamera.domain.repository.GeocodingRepository
import com.example.xiaofucamera.domain.repository.LocationRepository
import com.example.xiaofucamera.domain.repository.MapLayerRepository
import com.example.xiaofucamera.domain.repository.SettingsRepository
import com.example.xiaofucamera.domain.repository.SpotRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/**
 * 把 domain 层的仓储接口绑定到 data 层实现。
 * 原 APK 中这些绑定由 Hilt 生成，此处按 Clean Architecture 重建。
 */
@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindCameraRepository(impl: CameraRepositoryImpl): CameraRepository

    @Binds
    @Singleton
    abstract fun bindGalleryRepository(impl: GalleryRepositoryImpl): GalleryRepository

    @Binds
    @Singleton
    abstract fun bindFolderRepository(impl: FolderRepositoryImpl): FolderRepository

    @Binds
    @Singleton
    abstract fun bindSettingsRepository(impl: SettingsRepositoryImpl): SettingsRepository

    @Binds
    @Singleton
    abstract fun bindGallerySettingsRepository(
        impl: GallerySettingsRepositoryImpl
    ): GallerySettingsRepository

    @Binds
    @Singleton
    abstract fun bindMapLayerRepository(impl: MapLayerRepositoryImpl): MapLayerRepository

    @Binds
    @Singleton
    abstract fun bindExifRepository(impl: ExifRepositoryImpl): ExifRepository

    @Binds
    @Singleton
    abstract fun bindGeocodingRepository(impl: GeocodingRepositoryImpl): GeocodingRepository

    @Binds
    @Singleton
    abstract fun bindLocationRepository(impl: LocationRepositoryImpl): LocationRepository

    @Binds
    @Singleton
    abstract fun bindSpotRepository(impl: SpotRepositoryImpl): SpotRepository
}
