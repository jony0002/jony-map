package com.example.xiaofucamera.domain.repository

import com.example.xiaofucamera.domain.model.PhotoExif

/**
 * EXIF 读取仓储。
 */
interface ExifRepository {

    suspend fun readExif(path: String): PhotoExif?
}
