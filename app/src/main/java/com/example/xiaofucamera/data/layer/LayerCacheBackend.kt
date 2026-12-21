package com.example.xiaofucamera.data.layer

import com.example.xiaofucamera.core.layer.CachedFeatureRef
import com.example.xiaofucamera.core.layer.CachedField
import com.example.xiaofucamera.core.layer.CachedLayer
import com.example.xiaofucamera.core.layer.LayerCache
import com.example.xiaofucamera.core.layer.LayerCachePlanner
import com.example.xiaofucamera.core.layer.LayerCacheState
import java.io.Closeable

/**
 * 缓存后端抽象（块2a-2）：让 [LayerCacheManager] 的编排/回退逻辑可在 JVM 单测里用假后端验证
 * （真实 SQLite 依赖 Android 框架，JVM 无 Robolectric/sqlite-jdbc，只能模拟器/真机实跑）。
 */
interface LayerCacheBackend : LayerCache, Closeable {

    /** 打开/建库/校验；返回 [LayerCacheState.MISSING] 表示新建（需全量重建）、[LayerCacheState.OK] 可复用。 */
    fun open(): LayerCacheState

    fun state(): LayerCacheState

    fun rtreeAvailable(): Boolean

    fun readFingerprints(): List<LayerCachePlanner.Previous>

    fun deleteLayer(dirName: String)

    fun upsertLayer(layer: CachedLayer, fields: List<CachedField>, features: List<CachedFeatureRef>)
}
