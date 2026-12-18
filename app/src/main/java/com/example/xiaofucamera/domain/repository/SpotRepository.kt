package com.example.xiaofucamera.domain.repository

import com.example.xiaofucamera.domain.model.GeoCoordinate
import com.example.xiaofucamera.domain.model.Spot
import com.example.xiaofucamera.domain.model.SpotPack
import com.example.xiaofucamera.domain.model.VectorSpotLayer
import kotlinx.coroutines.flow.StateFlow

/**
 * 图斑任务包仓储。
 *
 * 两类图斑来源并存：
 * - spotpack（v1.0 测试格式）：[packs]，properties 全量镜像；
 * - SHP 直读矢量图层（v0.2）：[vectorLayers]，紧凑几何 + 选定 ID 字段。
 * 归档结构一致：DCIM/JONY外业相机/{packName|layerName}/{spotId}/。
 */
interface SpotRepository {

    /** 已导入的任务包（后导入的同名包替换先导入的）。 */
    val packs: StateFlow<List<SpotPack>>

    /** 已导入的 SHP 直读图层（同名替换）。 */
    val vectorLayers: StateFlow<List<VectorSpotLayer>>

    /** 导入/替换任务包。 */
    suspend fun importPack(pack: SpotPack)

    /** 导入/替换 SHP 直读图层。 */
    suspend fun importVectorLayer(layer: VectorSpotLayer)

    /** 移除 SHP 直读图层（v0.2 R5 图层管理删除；未导入时无操作）。 */
    suspend fun removeVectorLayer(layerName: String)

    /** 清空全部任务包与矢量图层（切换外业批次用）。 */
    suspend fun clearPacks()

    /** 按 包名 + spotId 找 spotpack 图斑。 */
    fun findSpot(packName: String, spotId: String): Spot?

    /** 按 图层名 + spotId 找 SHP 直读要素下标（首个匹配；-1 = 无）。 */
    fun findVectorFeatureIndex(layerName: String, spotId: String): Int

    fun findVectorLayer(layerName: String): VectorSpotLayer?

    /**
     * 某图斑目录下已拍照片数（DCIM/JONY外业相机/{packName}/{spotId}/ 内图片文件数）。
     * 目录不存在时为 0。
     */
    fun getSpotPhotoCount(packName: String, spotId: String): Int
}
