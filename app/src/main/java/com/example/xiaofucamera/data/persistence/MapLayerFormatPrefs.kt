package com.example.xiaofucamera.data.persistence

import android.content.Context

/**
 * `map_layers.json` 写入格式开关（r56b）。
 *
 * 单独抽出来是因为**两个方向**都要用它：仓储保存时读（决定写 v1 还是 v2），
 * 设置页读写（现场回退按钮）。如果只留在仓储里，设置页就得为了一个字符串
 * 去依赖 `MapLayerRepositoryImpl` 这个实现类。
 *
 * 默认 v2；只有显式写入 `v1` 才回退。读取侧两种格式都认（见 [MapLayerFileCodec]），
 * 所以来回切换不丢数据。
 */
object MapLayerFormatPrefs {

    private const val PREFS_NAME = "app_settings"

    /** 键名：与 r56b 之前仓储里用的同名，升级后旧值照常生效。 */
    const val KEY_WRITE_FORMAT = "map_layers_write_format"

    private const val VALUE_V1 = "v1"

    fun read(context: Context): MapLayerFileCodec.WriteFormat =
        if (isV1(context)) MapLayerFileCodec.WriteFormat.V1 else MapLayerFileCodec.WriteFormat.V2

    fun isV1(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getString(KEY_WRITE_FORMAT, null)
            ?.equals(VALUE_V1, ignoreCase = true) == true

    /** 写开关：`true` 回退到 v1（r55d 裸数组），`false` 回到 v2（默认）。 */
    fun setV1(context: Context, v1: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_WRITE_FORMAT, if (v1) VALUE_V1 else "v2")
            .apply()
    }
}
