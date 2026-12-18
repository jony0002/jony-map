package com.example.xiaofucamera.data.spot

import android.content.Context
import android.content.SharedPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

/**
 * SHP 直读图层导入清单持久化（v0.2 持久化项）。
 *
 * 策略：不持久化几何/属性本体（18 万要素全量序列化既慢又占空间），
 * 只存「从哪来」（shp 绝对路径 + 选定 ID 字段），重启后后台重解析恢复——
 * 几何/原始环访问能力完整还原，selected_spot 经 SettingsRepository 单独恢复。
 *
 * 同名图层覆盖（与 SpotRepository.importVectorLayer 的替换语义一致）；
 * 重解析失败（文件被移动/删除）时静默移除清单项。
 */
@Singleton
class VectorLayerManifest @Inject constructor(
    @ApplicationContext context: Context,
) {

    @Serializable
    data class Entry(
        val layerName: String,
        val shpPath: String,
        val idField: String,
        /** v0.2.1 乱码修复：导入期一次性解析的 DBF 编码（null = 旧条目，运行时走降级链）。 */
        val dbfEncoding: String? = null,
    )

    private val prefs: SharedPreferences =
        context.getSharedPreferences("v11_vector_manifest", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun loadAll(): List<Entry> = runCatching {
        json.decodeFromString<List<Entry>>(prefs.getString("entries", "[]") ?: "[]")
    }.getOrDefault(emptyList())

    /** 登记/替换（同 layerName 覆盖）。 */
    fun upsert(entry: Entry) {
        val next = loadAll().filterNot { it.layerName == entry.layerName } + entry
        prefs.edit().putString("entries", json.encodeToString(next)).apply()
    }

    fun remove(layerName: String) {
        val next = loadAll().filterNot { it.layerName == layerName }
        prefs.edit().putString("entries", json.encodeToString(next)).apply()
    }

    fun clear() {
        prefs.edit().remove("entries").apply()
    }
}
