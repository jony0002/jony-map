package com.example.xiaofucamera.data.photomark

/**
 * 照片标记层偏好的键名规则（v0.2.2 子项②，纯 JVM 可测——不引 Android 依赖）。
 *
 * 键名：`{层基名}#loadPhotos` / `{层基名}#mapVisible`。
 * 层基名 = [com.example.xiaofucamera.domain.model.PhotoMarkGroup.name]（归档一级目录名），
 * **可能含扩展名/点号**（如 `test.shp`、`林场.v2`），故拆分一律按
 * **最后一个 `#`** 切——不能按第一个，也不能按点号切。
 */
object PhotoMarkLayerKeys {

    const val FIELD_LOAD_PHOTOS = "loadPhotos"
    const val FIELD_MAP_VISIBLE = "mapVisible"

    data class Flags(val loadPhotos: Boolean = false, val mapVisible: Boolean = false)

    fun keyOf(layerName: String, field: String): String = "$layerName#$field"

    /**
     * 解析 SharedPreferences 全量键值 → 层名到 flags。
     * 非法键（无 `#`、`#` 在首位、值非布尔、未知字段）一律忽略。
     */
    fun parseEntries(all: Map<String, *>): Map<String, Flags> {
        val out = mutableMapOf<String, Flags>()
        all.forEach { (key, value) ->
            if (value !is Boolean) return@forEach
            val idx = key.lastIndexOf('#')
            if (idx <= 0) return@forEach
            val name = key.substring(0, idx)
            when (key.substring(idx + 1)) {
                FIELD_LOAD_PHOTOS -> out[name] = (out[name] ?: Flags()).copy(loadPhotos = value)
                FIELD_MAP_VISIBLE -> out[name] = (out[name] ?: Flags()).copy(mapVisible = value)
                else -> return@forEach
            }
        }
        return out
    }
}
