package com.example.xiaofucamera.domain.usecase

import com.example.xiaofucamera.domain.model.PhotoExif
import com.example.xiaofucamera.domain.repository.ExifRepository
import javax.inject.Inject

/**
 * 读取指定照片的 EXIF 信息。
 */
class ReadExifUseCase @Inject constructor(
    private val exifRepository: ExifRepository
) {
    suspend operator fun invoke(path: String): PhotoExif? = exifRepository.readExif(path)
}
