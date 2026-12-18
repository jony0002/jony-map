package com.example.xiaofucamera.domain.usecase

import com.example.xiaofucamera.domain.model.Photo
import com.example.xiaofucamera.domain.repository.GalleryRepository
import javax.inject.Inject

/**
 * 照片管理（删除 / 批量删除 / 重命名）。
 */
class ManagePhotoUseCase @Inject constructor(
    private val galleryRepository: GalleryRepository
) {
    suspend fun deletePhoto(photo: Photo): Boolean = galleryRepository.deletePhoto(photo)

    suspend fun deletePhotos(photos: List<Photo>): Boolean = galleryRepository.deletePhotos(photos)

    suspend fun renamePhoto(photo: Photo, newName: String): Boolean =
        galleryRepository.renamePhoto(photo, newName)
}
