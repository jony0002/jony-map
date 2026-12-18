package com.example.xiaofucamera.data.spot

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 图斑 ID 字段「按图层名记忆」（v0.2 R3）。
 *
 * 与导入流程（MapScreen 读 [PREFS_NAME]）同一份 SharedPreferences——
 * 图层管理里换字段后，下次导入同名 SHP 自动带出。
 */
@Singleton
class SpotIdFieldMemory @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun get(layerName: String): String? = prefs.getString(layerName, null)

    fun put(layerName: String, field: String) {
        prefs.edit().putString(layerName, field).apply()
    }

    /** 图层被移除/改名后清掉旧名记忆（v0.2.4 批复三：改名迁移用）。 */
    fun remove(layerName: String) {
        prefs.edit().remove(layerName).apply()
    }

    companion object {
        /** SharedPreferences 文件名（历史标识符，勿改：改了丢已有记忆）。 */
        const val PREFS_NAME = "v11_spot_id_fields"
    }
}
