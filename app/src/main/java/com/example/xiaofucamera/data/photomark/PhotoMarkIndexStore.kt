package com.example.xiaofucamera.data.photomark

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.xiaofucamera.domain.model.PhotoMarkItem
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

private val Context.photoMarkDataStore by preferencesDataStore(name = "photo_mark_index")

/**
 * 照片标记索引缓存（v0.2.1 第 12 件批复 2：DataStore 索引，杜绝全量重扫）。
 *
 * 缓存内容 = 每张照片的 EXIF 定位产物（经纬度/方位角/时间/大小），
 * 以 (path → lastModified+size) 做增量键：重扫时只有「新文件或变了大小/时间戳」
 * 的照片才重新读 EXIF，其余直接取缓存；磁盘上已消失的文件从索引剔除
 * （照片删除走增量失效，无需监听）。索引为 JSON 字符串存 DataStore
 * （preferencesDataStore("photo_mark_index")，与 folder_settings 同模式）。
 */
@Singleton
class PhotoMarkIndexStore @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    @Serializable
    data class CachedEntry(
        val path: String,
        val lastModified: Long,
        val size: Long,
        val latitude: Double? = null,
        val longitude: Double? = null,
        val azimuth: Float? = null,
        val capturedAt: Long = 0L,
    )

    @Serializable
    private data class IndexPayload(
        /** 索引结构版本：字段演进不兼容时 +1 使旧缓存整体作废。 */
        val version: Int = INDEX_VERSION,
        val entries: List<CachedEntry>,
    )

    private val json = Json { ignoreUnknownKeys = true }

    private val key = stringPreferencesKey("photo_mark_index_json")

    /** 读缓存索引（损坏/版本不符 → 空表，等价全量重扫）。 */
    suspend fun load(): Map<String, CachedEntry> = runCatching {
        val raw = context.photoMarkDataStore.data.first()[key] ?: return emptyMap()
        val payload = json.decodeFromString<IndexPayload>(raw)
        if (payload.version != INDEX_VERSION) return emptyMap()
        payload.entries.associateBy { it.path }
    }.getOrDefault(emptyMap())

    /** 全量写回（合并结果；失败不致命——下次重扫再补）。 */
    suspend fun save(entries: Collection<CachedEntry>) {
        runCatching {
            context.photoMarkDataStore.edit { prefs ->
                prefs[key] = json.encodeToString(IndexPayload(entries = entries.toList()))
            }
        }
    }

    companion object {
        private const val INDEX_VERSION = 1

        /**
         * 增量合并核心（纯逻辑，供测试）：磁盘现存的文件 + 旧缓存 →
         * 需要重读 EXIF 的文件列表 + 合并后的新索引。
         *
         * 磁盘已消失的缓存条目一律剔除：r28 起扫描恒为**整盘全扫**，
         * 不存在「本次没管辖到的范围」，故不再有「未验证条目保留」分支。
         */
        fun merge(
            diskFiles: List<File>,
            cached: Map<String, CachedEntry>,
        ): MergeResult {
            val needExif = ArrayList<File>()
            val seen = HashSet<String>(diskFiles.size)
            for (f in diskFiles) {
                seen.add(f.absolutePath)
            }
            val kept = ArrayList<CachedEntry>(diskFiles.size)
            for (f in diskFiles) {
                val path = f.absolutePath
                val hit = cached[path]
                if (hit != null && hit.lastModified == f.lastModified() && hit.size == f.length()) {
                    kept.add(hit)
                } else {
                    needExif.add(f)
                }
            }
            // cached.values 中不在 seen 的条目 = 磁盘已删，直接丢弃（幽灵条目）
            return MergeResult(needExif, kept)
        }

        data class MergeResult(
            val needExifRead: List<File>,
            val carriedOver: List<CachedEntry>,
        )

        /** EXIF 读取产物 → 缓存条目。 */
        fun toEntry(file: File, latitude: Double?, longitude: Double?, azimuth: Float?): CachedEntry =
            CachedEntry(
                path = file.absolutePath,
                lastModified = file.lastModified(),
                size = file.length(),
                latitude = latitude,
                longitude = longitude,
                azimuth = azimuth,
                capturedAt = file.lastModified(),
            )

        fun toItem(entry: CachedEntry): PhotoMarkItem = PhotoMarkItem(
            path = entry.path,
            name = File(entry.path).name,
            latitude = entry.latitude,
            longitude = entry.longitude,
            azimuth = entry.azimuth,
            capturedAt = entry.capturedAt,
            size = entry.size,
        )
    }
}
