package com.example.xiaofucamera.data.repository

import android.content.Context
import android.os.Environment
import com.example.xiaofucamera.domain.model.Spot
import com.example.xiaofucamera.domain.model.SpotPack
import com.example.xiaofucamera.domain.model.VectorSpotLayer
import com.example.xiaofucamera.domain.repository.SpotRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import com.example.xiaofucamera.core.SpotPhotoDirectory
import java.io.File
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/**
 * 图斑任务包仓储实现：任务包本体在内存（见接口注释），照片计数走磁盘目录。
 */
@Singleton
class SpotRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : SpotRepository {

    companion object {
        /** P2 HARD-1：唯一来源 [SpotPhotoDirectory.ROOT_FOLDER]。 */
        private const val ROOT_FOLDER = SpotPhotoDirectory.ROOT_FOLDER
        private val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp")
    }

    private val _packs = MutableStateFlow<List<SpotPack>>(emptyList())
    override val packs: StateFlow<List<SpotPack>> = _packs.asStateFlow()

    private val _vectorLayers = MutableStateFlow<List<VectorSpotLayer>>(emptyList())
    override val vectorLayers: StateFlow<List<VectorSpotLayer>> = _vectorLayers.asStateFlow()

    override suspend fun importPack(pack: SpotPack) = withContext(Dispatchers.IO) {
        _packs.update { current ->
            // 同名包替换（重新导出后再次导入的场景），其余追加
            listOf(pack) + current.filterNot { it.packName == pack.packName }
        }
    }

    override suspend fun importVectorLayer(layer: VectorSpotLayer) = withContext(Dispatchers.IO) {
        _vectorLayers.update { current ->
            listOf(layer) + current.filterNot { it.layerName == layer.layerName }
        }
    }

    override suspend fun removeVectorLayer(layerName: String) = withContext(Dispatchers.IO) {
        _vectorLayers.update { current -> current.filterNot { it.layerName == layerName } }
    }

    override suspend fun clearPacks() {
        _packs.update { emptyList() }
        _vectorLayers.update { emptyList() }
    }

    override fun findSpot(packName: String, spotId: String): Spot? =
        _packs.value.firstOrNull { it.packName == packName }
            ?.spots?.firstOrNull { it.spotId == spotId }

    override fun findVectorLayer(layerName: String): VectorSpotLayer? =
        _vectorLayers.value.firstOrNull { it.layerName == layerName }

    override fun findVectorFeatureIndex(layerName: String, spotId: String): Int {
        val layer = findVectorLayer(layerName) ?: return -1
        return layer.spotIds.indexOfFirst { it == spotId }
    }

    override fun getSpotPhotoCount(packName: String, spotId: String): Int {
        val dir = File(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM),
            listOf(ROOT_FOLDER, packName, spotId).joinToString(File.separator)
        )
        if (!dir.isDirectory) return 0
        return dir.listFiles()?.count { file ->
            file.isFile && file.extension.lowercase(Locale.ROOT) in IMAGE_EXTENSIONS
        } ?: 0
    }
}
