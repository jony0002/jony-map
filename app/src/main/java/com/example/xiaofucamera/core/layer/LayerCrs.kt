package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.core.geo.PrjTransform

/**
 * 坐标系声明（块2a-1，R3 拍板 4 / R4 补条 4）。
 *
 * 口径：**只声明不转换**。内部坐标契约沿用既有约定（经纬度 4326 视图），
 * `.prj` 与 sidecar 只写声明；38 带不重开、投影/配准另立项。
 *
 * - `.prj` 写 ESRI WKT（供 QGIS/ArcGIS 等外部工具识别）；
 * - sidecar `crs = "EPSG:4490"` 为**权威**；
 * - `PrjTransform` 不识别 `.prj` 时用 sidecar 兜底（[Resolution.Source.SIDECAR_FALLBACK]），
 *   ⛔ 不静默当成 WGS84：sidecar 也拿不到明确声明时返回 [Resolution.Source.UNKNOWN]。
 */
object LayerCrs {

    const val EPSG = "EPSG:4490"
    const val DISPLAY = "CGCS2000经纬度 EPSG:4490"

    const val DBF_ENCODING = "UTF-8"
    const val CPG_TEXT = "UTF-8"
    const val LDID = 0

    /** CGCS2000 经纬度 ESRI WKT（只声明，不投影、不带号）。 */
    const val ESRI_WKT =
        "GEOGCS[\"GCS_China_Geodetic_Coordinate_System_2000\"," +
            "DATUM[\"D_China_2000\",SPHEROID[\"CGCS2000\",6378137.0,298.257222101]]," +
            "PRIMEM[\"Greenwich\",0.0],UNIT[\"Degree\",0.0174532925199433]]"

    enum class Source {
        /** `.prj` 可识别且为 GEOGCS（经纬度直通）。 */
        PRJ_GEOGCS,

        /** `.prj` 可识别且为投影（由 PrjTransform 转换，本块不产生）。 */
        PRJ_PROJECTED,

        /** `.prj` 缺失/不可识别 → 以 sidecar `crs` 兜底（仅 EPSG:4490 认可）。 */
        SIDECAR_FALLBACK,

        /** 两者都拿不到可信声明 → 不认（不静默当 WGS84）。 */
        UNKNOWN,
    }

    data class Resolution(
        val source: Source,
        val crs: String?,
        /** true = 经纬度直通；false = 投影；null = 未知。 */
        val passthrough: Boolean?,
    ) {
        /** 是否可进入图层列表（UNKNOWN 一律不进，避免把未知坐标系当 WGS84 用）。 */
        val accepted: Boolean get() = source != Source.UNKNOWN
    }

    /**
     * `.prj` 优先、sidecar 兜底。
     *
     * @param prjWkt `.prj` 文本（null/空 = 无声明）
     * @param sidecarCrs sidecar 的 `crs` 字段（权威）
     */
    fun resolve(prjWkt: String?, sidecarCrs: String?): Resolution {
        val sidecar = sidecarCrs?.trim()?.takeIf { it.isNotEmpty() }
        if (!prjWkt.isNullOrBlank()) {
            val created = runCatching { PrjTransform.create(prjWkt) }
            created.onSuccess { transformer ->
                return if (transformer.isPassthrough) {
                    Resolution(Source.PRJ_GEOGCS, sidecar ?: EPSG, passthrough = true)
                } else {
                    Resolution(Source.PRJ_PROJECTED, sidecar ?: EPSG, passthrough = false)
                }
            }
        }
        // .prj 缺失或 PrjTransform 不识别：sidecar 明确声明 EPSG:4490 才兜底
        if (sidecar == EPSG) {
            return Resolution(Source.SIDECAR_FALLBACK, EPSG, passthrough = true)
        }
        return Resolution(Source.UNKNOWN, null, passthrough = null)
    }
}
