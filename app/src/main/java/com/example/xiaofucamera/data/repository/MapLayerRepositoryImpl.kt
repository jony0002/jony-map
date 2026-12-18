package com.example.xiaofucamera.data.repository

import android.content.Context
import android.util.Log
import com.example.xiaofucamera.data.persistence.MapLayerFileCodec
import com.example.xiaofucamera.data.persistence.MapLayerFormatPrefs
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.repository.MapLayerRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * 地图图层仓储实现。
 *
 * 还原自 jadx 反编译产物 MapLayerRepositoryImpl.java：
 * - 图层列表以 JSON 形式保存在 filesDir/map_layers.json；
 * - 加载失败（文件不存在 / 解析异常）时返回空列表并打日志。
 *
 * ## r55d：流式读写（真机 OOM 的第一轮修复）
 *
 * 原实现 `json.encodeToString(layers)` + `writeText(raw)`，现场 `cun.kmz`
 * （190 图斑 / 356,370 顶点）下要拼出约 5000 万字符的 JSON，字符缓冲 2 倍扩容时
 * `Arrays.copyOf` 一次申请 **232,496,016 字节** → 402MB 堆上必 OOM。现在：
 * - 写：`encodeToStream` 直接写到**临时文件**，缓冲 64KB，写完整文件才 rename 覆盖
 *   （中途失败/被杀不会留下半截配置）；
 * - 读：`decodeFromStream` 从 BufferedInputStream 流式解析，不再 `readText()`。
 *
 * ## r56b：格式 v2（列式属性 + 扁平坐标）与回退开关
 *
 * 编解码整体搬到 [MapLayerFileCodec]（那里有完整的 v2 格式说明、`-1` 缺失约定、
 * v1/v2 判别方式）。这里只负责三件事：**选格式、原子落盘、兜底日志**。
 *
 * 回退开关 [writeFormat]：`V2`（默认）/ `V1`。读取侧两种都认，来回切换不丢数据。
 * 取值来源是 SharedPreferences（键 [KEY_WRITE_FORMAT]），现场出问题改一处即可
 * 回到 r55d 的裸数组格式，不需要重新发版。
 */
@Singleton
class MapLayerRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context
) : MapLayerRepository {

    /**
     * 写入格式。每次保存时读一次（不是启动时缓存），改完开关**下一次保存**即生效。
     *
     * 默认 V2；读不到/值不认识一律按 V2（默认走新格式，回退是显式动作）。
     * 开关本体在 [MapLayerFormatPrefs]（设置页也读写它，见「图层文件格式」）。
     */
    val writeFormat: MapLayerFileCodec.WriteFormat
        get() = MapLayerFormatPrefs.read(context)

    fun getLayersFile(): File = File(context.filesDir, "map_layers.json")

    override suspend fun loadLayers(): List<MapLayer> = withContext(Dispatchers.IO) {
        val file = getLayersFile()
        if (!file.exists()) return@withContext emptyList()
        try {
            file.inputStream().buffered(BUFFER_BYTES).use { input ->
                MapLayerFileCodec.decode(input)
            }
        } catch (e: Exception) {
            Log.e("XC_MapLayer", "加载图层失败（${file.length()} B）", e)
            emptyList()
        }
    }

    override suspend fun saveLayers(layers: List<MapLayer>) {
        withContext(Dispatchers.IO) {
            val file = getLayersFile()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            val format = writeFormat
            try {
                com.example.xiaofucamera.core.bench.BenchProbe.markHeap("layer_save_begin")
                val t0 = com.example.xiaofucamera.core.bench.BenchProbe.nowMs()
                FileOutputStream(tmp).buffered(BUFFER_BYTES).use { output ->
                    MapLayerFileCodec.encode(layers, format, output)
                }
                if (!tmp.renameTo(file)) {
                    // rename 失败（极少数文件系统）才退回复制；仍旧不是"先截断再写"
                    tmp.copyTo(file, overwrite = true)
                    tmp.delete()
                }
                com.example.xiaofucamera.core.bench.BenchProbe.markSince("layer_save", t0)
                com.example.xiaofucamera.core.bench.BenchProbe.markHeap("layer_save_end")
                Log.i(
                    "XC_MapLayer",
                    "图层已保存：${layers.size} 层 / ${layers.sumOf { it.features.size }} 要素，" +
                        "${file.length()} B，格式 ${format.name}",
                )
            } catch (e: Exception) {
                tmp.delete()
                Log.e("XC_MapLayer", "保存图层失败（${layers.size} 层，格式 ${format.name}）", e)
            }
        }
    }

    companion object {
        /** 64KB：比默认 8KB 少一个数量级的系统调用，又不至于占内存。 */
        private const val BUFFER_BYTES = 64 * 1024
    }
}
