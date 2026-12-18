package com.example.xiaofucamera.domain.usecase

import com.example.xiaofucamera.domain.model.Photo
import com.example.xiaofucamera.domain.repository.GalleryRepository
import javax.inject.Inject

/**
 * 加载相册全部照片。
 */
class LoadPhotosUseCase @Inject constructor(
    private val galleryRepository: GalleryRepository
) {
    suspend operator fun invoke(): List<Photo> = galleryRepository.loadAllPhotos()
}
