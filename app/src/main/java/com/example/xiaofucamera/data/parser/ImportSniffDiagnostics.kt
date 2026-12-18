package com.example.xiaofucamera.data.parser

/**
 * 导入嗅探失败的**分诊文案**（v0.2.2 / r22 修复项 2）。
 *
 * 背景（2026-11-26 现场）：Mate 9 上导入 t1500 只得到一句
 * 「无法识别的图层文件（支持 KML/KMZ/SHP/ZIP/SPOTPACK）」——用户无法判断
 * 是「发过来时后缀丢了」「只发了 .dbf 没发 .shp」还是「zip 里缺件」，
 * 只能反复重发。这里把嗅探失败拆成可执行的几类，**每类都带实际证据**
 * （收到的后缀 / 包内件名 / 缺失件名）。
 *
 * 纯 JVM 无 Android 依赖，单测直接覆盖。
 */
object ImportSniffDiagnostics {

    /** 可以直接导入的扩展名（其余一律走「不支持」分诊）。 */
    val DIRECT_EXTENSIONS = setOf("shp", "kml", "kmz", "zip", "spotpack", "geojson", "json")

    /** SHP 的附属文件：单独选中它们永远建不了层，必须点名指路。 */
    val SIDECAR_EXTENSIONS =
        setOf("dbf", "shx", "prj", "cpg", "sbn", "sbx", "qix", "fix", "xml")

    /** zip 内条目清单最多展示几个（防 200 个文件刷屏）。 */
    const val NAME_PREVIEW_LIMIT = 8

    /** 传输提示：IM 直发 .shp 常丢同名兄弟文件，zip 是唯一可靠形态。 */
    private const val ZIP_HINT = "SHP 数据请把同名的 .shp/.shx/.dbf 打包成 zip 再导入。"

    /** 文件名 → 小写扩展名（不含点）。无扩展名返回空串。 */
    fun extensionOf(fileName: String): String {
        val name = baseNameOf(fileName)
        val dot = name.lastIndexOf('.')
        if (dot <= 0 || dot == name.length - 1) return ""
        return name.substring(dot + 1).lowercase()
    }

    /** 去掉目录与扩展名的基名（诊断文案用）。 */
    fun baseNameOf(fileName: String): String =
        fileName.substringAfterLast('/').substringAfterLast('\\')

    /** 扩展名不在白名单：报出**实际收到的后缀**。 */
    fun unsupportedMessage(fileName: String): String {
        val name = baseNameOf(fileName)
        val ext = extensionOf(fileName)
        return if (ext.isEmpty()) {
            "无法识别的文件「$name」：没有扩展名，传输时可能被改名。$ZIP_HINT"
        } else {
            "无法识别的文件类型「.$ext」（收到「$name」）。" +
                "支持 .kml / .kmz / .shp / .zip / .geojson / .spotpack。$ZIP_HINT"
        }
    }

    /** 选中了 .dbf/.shx/.prj 这类附属文件。 */
    fun sidecarMessage(ext: String): String =
        "「.${ext.lowercase()}」是 SHP 的附属文件，单独导入建不了图层。" +
            "请选择同名的 .shp 文件，或把 .shp/.shx/.dbf 打包成 zip 导入。"

    /** zip 内没有 .shp：列出包内实际件名。 */
    fun zipNoShpMessage(entryNames: List<String>): String {
        if (entryNames.isEmpty()) {
            return "压缩包是空的（没有任何文件）。请把同名 .shp/.shx/.dbf 打包成 zip 再导入。"
        }
        val shown = entryNames.take(NAME_PREVIEW_LIMIT).joinToString("、")
        val more = if (entryNames.size > NAME_PREVIEW_LIMIT) " 等 ${entryNames.size} 个文件" else ""
        return "压缩包内没有 .shp 文件（包内：$shown$more）。" +
            "请确认压缩的是同名 .shp/.shx/.dbf 三件套。"
    }

    /**
     * zip 内有 .shp，但缺同名 .shx / .dbf → 返回提示文案；不缺返回 null。
     *
     * ⚠️ 刻意**不阻断导入**：本机解析链按记录偏移流式读 shp（见
     * [com.example.xiaofucamera.data.spot.SpotGeometryStore] 注释），不读 .shx；
     * .dbf 缺失本来就走「纯渲染图层」分支。缺件只降低与其他 GIS 软件的互通性，
     * 硬拦会让「本来能用」的数据导不进来。
     */
    fun zipMissingPartsNote(entryNames: List<String>): String? {
        val shp = entryNames.firstOrNull { it.lowercase().endsWith(".shp") } ?: return null
        // 条目名可能带子目录前缀：配对一律用 basename（zip 内 out/t9.shp 与 t9.dbf 属同一套）
        val base = shp.substringAfterLast('/').substringBeforeLast('.').lowercase()
        val missing = listOf("shx", "dbf").filter { ext ->
            entryNames.none { it.substringAfterLast('/').lowercase() == "$base.$ext" }
        }
        if (missing.isEmpty()) return null
        return "压缩包缺少同名：${missing.joinToString("、") { ".$it" }}" +
            "（本机可继续解析；建议补全三件套，否则其他 GIS 软件可能不认）"
    }

    /** zip 内有 .shp 但缺同名 .dbf：列出包内件名，说明只能纯渲染。 */
    fun zipNoDbfMessage(entryNames: List<String>): String {
        val shown = entryNames.take(NAME_PREVIEW_LIMIT).joinToString("、")
        val more = if (entryNames.size > NAME_PREVIEW_LIMIT) " 等 ${entryNames.size} 个文件" else ""
        return "压缩包内的 SHP 缺少同名 .dbf 属性文件" +
            (if (shown.isEmpty()) "" else "（包内：$shown$more）") +
            "：只能地图展示，无法点选拍摄/归档。请补上 .dbf 后重新打包导入。"
    }

    /** 压缩包打不开（传输截断 / 加密 / 无权限）。 */
    fun zipUnreadableMessage(reason: String): String =
        "压缩包无法读取：$reason。可能是传输不完整或被加密，请重新打包后重发。"

    /** 走到 KML/KMZ/SPOTPACK 解析但没解析出内容。 */
    fun parseFailureMessage(fileName: String): String {
        val ext = extensionOf(fileName)
        val name = baseNameOf(fileName)
        return when (ext) {
            "kml" -> "KML 解析失败：「$name」内容为空或格式损坏。"
            "kmz" -> "KMZ 解析失败：「$name」内没有可用的 KML/图层。"
            "spotpack" -> "任务包解析失败：「$name」格式不受支持或内容为空。"
            else -> "文件「$name」里没有可用的要素（空图层或全部要素被跳过）。"
        }
    }

    /**
     * 修复项 1 的用户可见文案（ID 字段降级）。
     *
     * 抽成纯函数是为了让「文案与字段名」可单测——现场验收就看这句
     * 话有没有把**原字段**和**实际字段**都点名。
     */
    fun idFieldFallbackNote(requested: String, used: String): String =
        "原 ID 字段 $requested 不存在于本图层，已改用 $used"
}
