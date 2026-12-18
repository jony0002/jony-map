package com.example.xiaofucamera.core

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * spotpack 契约 v1 的图斑 ID / 任务包名清洗规则（单一来源）。
 *
 * 规则见 docs/spotpack_contract_v1.md §4：
 * 1. `` \ / : * ? " < > | `` 逐个替换为 `_`；
 * 2. 控制字符（U+0000–U+001F 及 U+007F）替换为 `_`；
 * 3. 截断至 80 字符（Kotlin String 代码单元）；
 * 4. 清洗后为空白时兜底：spotId → "SPOT"，packName → "PACK"。
 *
 * 两端（桌面导出端、手机解析端）都必须实现同一规则；手机端对读入值
 * 再清洗一次属防御性（桌面端已清洗时结果不变）。
 */
object SpotIdSanitizer {

    /** 契约 v1：目录/文件名片段的最大长度。 */
    const val MAX_LENGTH = 80

    private const val FALLBACK_SPOT_ID = "SPOT"
    private const val FALLBACK_PACK_NAME = "PACK"

    /** 清洗图斑唯一值。 */
    fun sanitizeSpotId(raw: String): String =
        sanitize(raw, fallback = FALLBACK_SPOT_ID)

    /** 清洗任务包名。 */
    fun sanitizePackName(raw: String): String =
        sanitize(raw, fallback = FALLBACK_PACK_NAME)

    /**
     * 清洗单个归档路径段（不做空白兜底，空段由调用方过滤）。
     * [com.example.xiaofucamera.data.repository.CameraRepositoryImpl] 的
     * sanitizeFolderPath 逐段调用本函数——归档目录里的任何一段
     * （含用户手建的文件夹名）都必须过同一套契约规则。
     */
    fun sanitizeSegment(raw: String): String {
        if (raw.isEmpty()) return raw
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            sb.append(if (isIllegal(ch)) '_' else ch)
        }
        var result = sb.toString()
        if (result.length > MAX_LENGTH) result = result.substring(0, MAX_LENGTH)
        return result
    }

    /**
     * 归档文件名（不含扩展名）：`{spotId}_{yyyyMMdd_HHmmss_SSS}`。
     * 时间取拍摄时刻（契约 §7）；[millis] 为 epoch millis。
     */
    fun spotPhotoName(spotId: String, millis: Long): String {
        val cleaned = sanitizeSpotId(spotId)
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.CHINA).format(Date(millis))
        return "${cleaned}_$stamp"
    }

    private fun sanitize(raw: String, fallback: String): String =
        sanitizeSegment(raw).ifBlank { fallback }

    private fun isIllegal(ch: Char): Boolean = when (ch) {
        '\\', '/', ':', '*', '?', '"', '<', '>', '|' -> true
        else -> ch < ' ' || ch == '\u007F'
    }
}
