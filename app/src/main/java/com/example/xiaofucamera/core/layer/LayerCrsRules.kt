package com.example.xiaofucamera.core.layer

import java.util.Locale

/**
 * 坐标系严格 EPSG:4490 判定（块2a-3，2026-12-21 拍板 B / C / R-01~R-07）。
 *
 * 口径：**只声明不转换**。
 * - `EPSG_4490`：`.prj` 为 GEOGCS 且命中 CGCS2000（datum/椭球/authority）；
 * - `NOT_4490`：可识别但非 4490——WGS84（4326）、投影（PROJCS）、其他地理坐标系；
 * - `UNKNOWN`：无 `.prj` / 空 / 乱码 / 识别不出；
 * - 导入层（`origin=IMPORTED`）**只看 `.prj`**，不因 sidecar 硬写 4490 而放行；
 * - 新建层（`origin=NEW`）沿用 2a-1 的 sidecar 兜底（`.prj` 不可识别且 sidecar=EPSG:4490）。
 */
object LayerCrsRules {

    enum class CrsClass(val sidecarValue: String, val label: String) {
        EPSG_4490(LayerCrs.EPSG, "CGCS2000 经纬度（EPSG:4490）"),
        NOT_4490(CRS_NOT_4490, "非 EPSG:4490（只读，不转换）"),
        UNKNOWN(CRS_UNKNOWN, "坐标系无法识别（只读）");

        companion object {
            fun fromSidecar(value: String?): CrsClass? =
                entries.firstOrNull { it.sidecarValue.equals(value?.trim(), ignoreCase = true) }
        }
    }

    const val CRS_NOT_4490 = "NOT_4490"
    const val CRS_UNKNOWN = "UNKNOWN"

    /** sidecar `crs` 允许值：新建层仅 EPSG:4490；导入层可为三值。 */
    fun isValidSidecarCrs(value: String): Boolean = CrsClass.fromSidecar(value) != null

    /**
     * `.prj` WKT → 三值结论（纯字符串判定，不做任何坐标转换）。
     */
    fun classify(prjWkt: String?): CrsClass {
        val raw = prjWkt?.trim().orEmpty()
        if (raw.isEmpty()) return CrsClass.UNKNOWN
        val up = raw.uppercase(Locale.ROOT)
        val recognized = up.contains("PROJCS") || up.contains("GEOGCS") || up.contains("GEOCS")
        if (!recognized) return CrsClass.UNKNOWN
        // 投影（含 CGCS2000 高斯-克吕格 / WebMercator / 38 带）→ 非 4490 经纬度
        if (up.contains("PROJCS")) return CrsClass.NOT_4490
        val cgcs2000 = up.contains("CGCS2000") ||
            up.contains("CHINA_GEODETIC_COORDINATE_SYSTEM_2000") ||
            up.contains("D_CHINA_2000") ||
            up.contains("298.257222101") ||
            up.contains("AUTHORITY[\"EPSG\",\"4490\"]") ||
            up.contains("EPSG\",\"4490")
        if (cgcs2000) return CrsClass.EPSG_4490
        // WGS84 / 其他地理坐标系（北京54、西安80 等）→ 可识别但非 4490
        return CrsClass.NOT_4490
    }

    /** 按 origin 分流（导入层只看 `.prj`；新建层保留 sidecar 兜底）。 */
    fun resolveForSidecar(origin: String, prjWkt: String?, sidecarCrs: String?): CrsClass {
        val fromPrj = classify(prjWkt)
        if (origin == LayerSidecar.ORIGIN_IMPORTED) return fromPrj
        if (fromPrj == CrsClass.EPSG_4490) return CrsClass.EPSG_4490
        if (fromPrj == CrsClass.UNKNOWN && sidecarCrs?.trim() == LayerCrs.EPSG) {
            return CrsClass.EPSG_4490
        }
        return fromPrj
    }

    /** 转成既有 [LayerCrs.Resolution]（兼容 2a-1 扫描结果字段）。 */
    fun toResolution(crsClass: CrsClass): LayerCrs.Resolution = when (crsClass) {
        CrsClass.EPSG_4490 -> LayerCrs.Resolution(LayerCrs.Source.PRJ_GEOGCS, LayerCrs.EPSG, passthrough = true)
        CrsClass.NOT_4490 -> LayerCrs.Resolution(LayerCrs.Source.PRJ_GEOGCS, null, passthrough = false)
        CrsClass.UNKNOWN -> LayerCrs.Resolution(LayerCrs.Source.UNKNOWN, null, passthrough = null)
    }
}
