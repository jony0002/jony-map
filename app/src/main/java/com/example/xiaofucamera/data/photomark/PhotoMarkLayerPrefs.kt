package com.example.xiaofucamera.data.photomark

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 照片标记层（按图层）偏好（v0.2.2 子项②：图层化，照抄
 * [com.example.xiaofucamera.data.spot.VectorLayerPrefs] 模式）。
 *
 * 每个图层组两个开关：
 * - [PhotoMarkLayerKeys.Flags.loadPhotos] 加载照片：关 = 该层照片不参与索引/不扫描
 *   （面板显示空壳，地图不出箭头）——按需加载的显式入口；
 * - [PhotoMarkLayerKeys.Flags.mapVisible] 地图显示：关 = 已加载也不画箭头
 *   （只看列表，不进地图）。
 *
 * 键名规则见 [PhotoMarkLayerKeys]：`{层基名}#loadPhotos` / `{层基名}#mapVisible`，
 * 层基名以 [com.example.xiaofucamera.domain.model.PhotoMarkGroup.name] 为准
 * （= 归档一级目录名，可能含扩展名/点号）。
 *
 * 直接拍照组不落键（常驻加载 + 常驻显示，无开关）；未登记图层默认
 * loadPhotos=false / mapVisible=false，由 AppViewModel 在「导入完成时」按
 * 最近拍照/最近选中算一次并落键（v0.2.2 子项③）。
 * SharedPreferences 文件名不带版本前缀（存储标识符，非版本表述）。
 */
@Singleton
class PhotoMarkLayerPrefs @Inject constructor(
    @ApplicationContext context: Context,
) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("photo_mark_layer_prefs", Context.MODE_PRIVATE)

    private val _flags = MutableStateFlow(PhotoMarkLayerKeys.parseEntries(prefs.all))
    val flags: StateFlow<Map<String, PhotoMarkLayerKeys.Flags>> = _flags.asStateFlow()

    /** 读单层 flags（未登记返回默认 false/false）。 */
    fun flagsOf(layerName: String): PhotoMarkLayerKeys.Flags =
        _flags.value[layerName] ?: PhotoMarkLayerKeys.Flags()

    fun set(layerName: String, flags: PhotoMarkLayerKeys.Flags) {
        prefs.edit()
            .putBoolean(PhotoMarkLayerKeys.keyOf(layerName, PhotoMarkLayerKeys.FIELD_LOAD_PHOTOS), flags.loadPhotos)
            .putBoolean(PhotoMarkLayerKeys.keyOf(layerName, PhotoMarkLayerKeys.FIELD_MAP_VISIBLE), flags.mapVisible)
            .apply()
        _flags.update { it + (layerName to flags) }
    }

    /** 局部更新（单开关改变时用，避免调用方拼 Flags 覆盖另一开关）。 */
    fun setLoadPhotos(layerName: String, enabled: Boolean) {
        set(layerName, flagsOf(layerName).copy(loadPhotos = enabled))
    }

    /**
     * 批量落键（第二轮质检 CONC-2）：一次 `edit{}` + 一次流发射。
     *
     * 单选切层时「关其余 N 层 + 开目标层」必须一次写完：逐层调 [set] 会产生
     * N 次磁盘写 + N 次 UI 重组（面板开关会逐层闪）。
     */
    fun setMany(updates: Map<String, PhotoMarkLayerKeys.Flags>) {
        if (updates.isEmpty()) return
        val editor = prefs.edit()
        updates.forEach { (layerName, flags) ->
            editor.putBoolean(
                PhotoMarkLayerKeys.keyOf(layerName, PhotoMarkLayerKeys.FIELD_LOAD_PHOTOS),
                flags.loadPhotos
            )
            editor.putBoolean(
                PhotoMarkLayerKeys.keyOf(layerName, PhotoMarkLayerKeys.FIELD_MAP_VISIBLE),
                flags.mapVisible
            )
        }
        editor.apply()
        _flags.update { it + updates }
    }

    fun setMapVisible(layerName: String, visible: Boolean) {
        set(layerName, flagsOf(layerName).copy(mapVisible = visible))
    }

    fun remove(layerName: String) {
        prefs.edit()
            .remove(PhotoMarkLayerKeys.keyOf(layerName, PhotoMarkLayerKeys.FIELD_LOAD_PHOTOS))
            .remove(PhotoMarkLayerKeys.keyOf(layerName, PhotoMarkLayerKeys.FIELD_MAP_VISIBLE))
            .apply()
        _flags.update { it - layerName }
    }
}
