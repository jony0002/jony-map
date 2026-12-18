package com.example.xiaofucamera.data.spot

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
 * 矢量图层显示/可选偏好（v0.2 R5 图层管理）。
 *
 * 按图层名持久化两个开关：
 * - [Flags.visible] 显示开关（关 = 不渲染 overlay）；
 * - [Flags.selectable] 可选开关（关 = 地图点选跳过该层，多层叠置歧义治理；
 *   抽屉手选不受影响——「可选」只约束点选命中）。
 *
 * 未登记的图层一律默认 visible=true / selectable=true。
 * SharedPreferences 文件名不带版本前缀（存储标识符，非版本表述）。
 */
@Singleton
class VectorLayerPrefs @Inject constructor(
    @ApplicationContext context: Context,
) {

    data class Flags(val visible: Boolean = true, val selectable: Boolean = true)

    private val prefs: SharedPreferences =
        context.getSharedPreferences("vector_layer_display_prefs", Context.MODE_PRIVATE)

    private val _flags = MutableStateFlow(loadAll())
    val flags: StateFlow<Map<String, Flags>> = _flags.asStateFlow()

    private fun loadAll(): Map<String, Flags> {
        val out = mutableMapOf<String, Flags>()
        prefs.all.forEach { (key, value) ->
            // 键格式：{layerName}#visible / {layerName}#selectable
            val idx = key.lastIndexOf('#')
            if (idx <= 0 || value !is Boolean) return@forEach
            val name = key.substring(0, idx)
            val f = out.getOrPut(name) { Flags() }
            out[name] = if (key.endsWith("#visible")) f.copy(visible = value)
            else f.copy(selectable = value)
        }
        return out
    }

    fun set(layerName: String, flags: Flags) {
        prefs.edit()
            .putBoolean("$layerName#visible", flags.visible)
            .putBoolean("$layerName#selectable", flags.selectable)
            .apply()
        _flags.update { it + (layerName to flags) }
    }

    fun remove(layerName: String) {
        prefs.edit()
            .remove("$layerName#visible")
            .remove("$layerName#selectable")
            .apply()
        _flags.update { it - layerName }
    }
}
