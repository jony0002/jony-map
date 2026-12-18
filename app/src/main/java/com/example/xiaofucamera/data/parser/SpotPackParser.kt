package com.example.xiaofucamera.data.parser

import com.example.xiaofucamera.core.SpotIdSanitizer
import com.example.xiaofucamera.domain.model.SpotPack
import java.io.InputStream
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

/** 契约当前支持版本（docs/spotpack_contract_v1.md）。 */
const val SPOT_PACK_SUPPORTED_VERSION = 1

/** spotpack 解析失败（JSON 非法 / 缺字段 / 空包结构）。 */
open class SpotPackParseException(message: String) : Exception(message)

/** 任务包版本高于当前 App 支持（契约 §5：必须明确报错，禁止静默处理）。 */
class SpotPackVersionException(version: Int) :
    SpotPackParseException("任务包版本 v$version 高于当前 App 支持的 v$SPOT_PACK_SUPPORTED_VERSION，请升级 App")

/**
 * .spotpack 任务包解析器（契约 v1，docs/spotpack_contract_v1.md）。
 *
 * - JSON 原生解析（kotlinx.serialization），未知字段静默跳过 + debug 日志；
 * - version 只接受 [SUPPORTED_VERSION]，更高版本抛 [SpotPackVersionException]；
 * - spotId / packName 做防御性再清洗（桌面端已清洗时结果不变），
 *   文件内值与清洗结果不同且缺 rawSpotId 时，用文件内值补 rawSpotId（保留前后对照）。
 */
object SpotPackParser {

    const val SUPPORTED_VERSION = SPOT_PACK_SUPPORTED_VERSION

    private val json = Json { ignoreUnknownKeys = true }

    /** @throws SpotPackParseException JSON 非法 / 缺 version / 版本过高 */
    fun parse(input: InputStream): SpotPack = parse(input.readBytes().decodeToString())

    fun parse(text: String): SpotPack {
        val root = try {
            json.parseToJsonElement(text)
        } catch (e: SerializationException) {
            throw SpotPackParseException("任务包不是合法 JSON：${e.message}")
        }
        val obj = root as? JsonObject
            ?: throw SpotPackParseException("任务包顶层必须是 JSON 对象")

        val version = obj["version"]?.jsonPrimitive?.intOrNull
            ?: throw SpotPackParseException("任务包缺少 version 字段或不是整数")
        if (version > SUPPORTED_VERSION) throw SpotPackVersionException(version)
        if (version < SUPPORTED_VERSION) {
            throw SpotPackParseException("任务包版本 v$version 无效（当前支持 v$SUPPORTED_VERSION）")
        }

        val rawPackName = obj["packName"]?.jsonPrimitive?.content
            ?: throw SpotPackParseException("任务包缺少 packName 字段")

        val pack = try {
            json.decodeFromString<SpotPack>(text)
        } catch (e: SerializationException) {
            throw SpotPackParseException("任务包结构不符合契约：${e.message}")
        }

        return sanitizePack(pack, rawPackName)
    }

    /** 防御性再清洗 + 前后对照补全（契约 §4）。 */
    private fun sanitizePack(pack: SpotPack, rawPackName: String): SpotPack {
        val cleanPackName = SpotIdSanitizer.sanitizePackName(rawPackName)
        if (cleanPackName != rawPackName) {
            log("packName 已按契约清洗：\"$rawPackName\" -> \"$cleanPackName\"")
        }
        val spots = pack.spots.map { spot ->
            val rawSpotId = spot.spotId
            val cleanSpotId = SpotIdSanitizer.sanitizeSpotId(rawSpotId)
            if (cleanSpotId == rawSpotId) {
                spot
            } else {
                log("spotId 已按契约清洗：\"$rawSpotId\" -> \"$cleanSpotId\"")
                spot.copy(
                    spotId = cleanSpotId,
                    // 文件内没带对照时，用文件内原值补上（对照必须保留）
                    rawSpotId = spot.rawSpotId ?: rawSpotId
                )
            }
        }
        return pack.copy(packName = cleanPackName, spots = spots)
    }

    private fun log(message: String) {
        android.util.Log.i("XC_SpotPack", message)
    }
}
