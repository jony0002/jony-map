package com.example.xiaofucamera.domain.repository

import com.example.xiaofucamera.domain.model.MapLayer

/**
 * 地图图层持久化仓储。
 */
interface MapLayerRepository {

    suspend fun loadLayers(): List<MapLayer>

    suspend fun saveLayers(layers: List<MapLayer>)
}
