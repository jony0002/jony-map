package com.example.xiaofucamera.domain.repository

import com.example.xiaofucamera.domain.model.Photo

/**
 * 相册数据仓储。
 */
interface GalleryRepository {

    suspend fun loadAllPhotos(): List<Photo>

    suspend fun getLatestPhoto(): Photo?

    suspend fun deletePhoto(photo: Photo): Boolean

    suspend fun deletePhotos(photos: List<Photo>): Boolean

    suspend fun renamePhoto(photo: Photo, newName: String): Boolean
}
