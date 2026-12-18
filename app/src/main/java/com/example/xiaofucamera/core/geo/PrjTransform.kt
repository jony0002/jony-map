package com.example.xiaofucamera.core.geo

import org.locationtech.proj4j.CRSFactory
import org.locationtech.proj4j.CoordinateTransformFactory
import org.locationtech.proj4j.ProjCoordinate

/**
 * .prj（ESRI WKT）解析 + 投影坐标 → EPSG:4326 变换。
 *
 * 支持范围（对齐桌面端 to_crs 行为的常用子集）：
 * - GEOGCS（WGS84 / CGCS2000 经纬度）：直通（CGCS2000≈WGS84，亚米级）
 * - PROJCS + Gauss_Kruger / Transverse_Mercator：CGCS2000（EPSG 1043/4490 椭球）、
 *   Beijing54（Krasovsky）、Xian80（IAG75），带号 False_Easting（38500000）或
 *   米制偏移（500000）均可；中央经线取 PARAMETER，缺省时从 PROJCS 名称
 *   Zone_N 推算（3 度带 cm=3N，6 度带 cm=6N-3，名称含 3_Degree 区分）
 * - Web_Mercator（EPSG:3857）
 *
 * 引擎 proj4j（官方 maven，国土云 f4/t.java 同链路的干净版）。
 * 未识别的 WKT 抛 [UnsupportedPrjException]——对齐林地通
 * 「无 prj/不认识拒绝导入」语义，绝不猜。
 */
object PrjTransform {

    class UnsupportedPrjException(reason: String) : Exception("不支持的 .prj：$reason")

    private val crsFactory = CRSFactory()
    private val transformFactory = CoordinateTransformFactory()
    private val wgs84Target by lazy { crsFactory.createFromParameters("WGS84", "+proj=longlat +datum=WGS84 +no_defs") }

    /** 变换器；null = 直通（已是经纬度）。 */
    data class Transformer internal constructor(
        private val proj4jTransform: org.locationtech.proj4j.CoordinateTransform?,
        /** 逆变换（WGS84 → 投影）；直通时 null。v0.2 R1 性能：点选原始环 PIP 用。 */
        private val inverseTransform: org.locationtech.proj4j.CoordinateTransform?,
    ) {
        /**
         * 是否为「经纬度直通」变换器（无投影）。
         *
         * ⚠️ 调用方必须用它判断单位：直通时坐标单位是**度**，抽稀容差也必须是度；
         * 曾因只看 transformer 非空、把米制容差 1.0 当 1.0 度用，导致 1500 个面
         * 全被抽稀成 2 点（ring.size=4 被渲染护栏跳过）→ 图层「0 要素」假象。
         */
        val isPassthrough: Boolean get() = proj4jTransform == null

        /** 投影坐标 (x=easting, y=northing) → (lon, lat)。直通时原样返回。 */
        fun toWgs84(x: Double, y: Double): Pair<Double, Double> {
            if (proj4jTransform == null) return x to y
            val src = ProjCoordinate(x, y)
            val dst = ProjCoordinate()
            proj4jTransform.transform(src, dst)
            return dst.x to dst.y
        }

        /**
         * (lon, lat) → 投影坐标 (x=easting, y=northing)。直通时原样返回。
         * v0.2 R1 性能修复：原始环 PIP 终判由「每顶点 toWgs84」改为「点选点
         * 一次 fromWgs84 + 环平面坐标直判」——O(顶点数) 次变换降为 O(1)，
         * ART 实测大环候选曾拖到 840ms/次点选。包含关系对同一投影下的
         * 点与环是拓扑不变量，判定语义不变。
         */
        fun fromWgs84(lon: Double, lat: Double): Pair<Double, Double> {
            if (inverseTransform == null) return lon to lat
            val src = ProjCoordinate(lon, lat)
            val dst = ProjCoordinate()
            inverseTransform.transform(src, dst)
            return dst.x to dst.y
        }
    }

    /** 解析 WKT 文本并构建变换器。 */
    fun create(wkt: String): Transformer {
        val text = wkt.trim()
        val upper = text.uppercase()

        // 纯地理坐标系（无 PROJCS）：WGS84 / CGCS2000 经纬度直通
        if (!upper.contains("PROJCS[")) {
            if (upper.contains("GEOGCS")) return Transformer(null, null)
            throw UnsupportedPrjException("既无 PROJCS 也无 GEOGCS")
        }

        val projection = parameter(text, "PROJECTION")?.removeSurrounding("\"")
        val spheroid = spheroidParams(text)
        val centralMeridian = parameter(text, "Central_Meridian")?.toDoubleOrNull()
        val falseEasting = parameter(text, "False_Easting")?.toDoubleOrNull()
        val falseNorthing = parameter(text, "False_Northing")?.toDoubleOrNull() ?: 0.0
        val scale = parameter(text, "Scale_Factor")?.toDoubleOrNull() ?: 1.0
        val latOrigin = parameter(text, "Latitude_Of_Origin")?.toDoubleOrNull() ?: 0.0

        return when {
            projection.equals("Gauss_Kruger", true) || projection.equals("Transverse_Mercator", true) -> {
                val cm = centralMeridian ?: inferCentralMeridian(text)
                    ?: throw UnsupportedPrjException("无 Central_Meridian 且无法从名称推算")
                val (a, rf) = spheroid
                // ⚠️ proj4j 1.3.0 对 +rf 参数解析异常（lat 出 1E195 量级垃圾值），
                // 一律换算成 +b（b = a(1-1/rf)），pyproj 对拍实测一致
                val b = a * (1.0 - 1.0 / rf)
                val proj4 = buildString {
                    append("+proj=tmerc +lat_0=").append(fmt(latOrigin))
                    append(" +lon_0=").append(fmt(cm))
                    append(" +k_0=").append(fmt(scale))
                    append(" +x_0=").append(fmt(falseEasting ?: 500000.0))
                    append(" +y_0=").append(fmt(falseNorthing))
                    append(" +a=").append(fmt(a))
                    append(" +b=").append(fmt(b))
                    append(" +units=m +no_defs")
                }
                val srcCrs = crsFactory.createFromParameters("SRC_$cm", proj4)
                    ?: throw UnsupportedPrjException("proj4j 拒绝参数：$proj4")
                Transformer(
                    transformFactory.createTransform(srcCrs, wgs84Target),
                    transformFactory.createTransform(wgs84Target, srcCrs),
                )
            }
            projection?.contains("Mercator", true) == true && upper.contains("WEB") -> {
                val srcCrs = crsFactory.createFromParameters(
                    "WEBMERC",
                    "+proj=merc +a=6378137 +b=6378137 +lat_ts=0 +lon_0=0 +x_0=0 +y_0=0 +k=1 +units=m +nadgrids=@null +no_defs",
                )!!
                Transformer(
                    transformFactory.createTransform(srcCrs, wgs84Target),
                    transformFactory.createTransform(wgs84Target, srcCrs),
                )
            }
            else -> throw UnsupportedPrjException("不支持的投影类型：${projection ?: "<未声明>"}")
        }
    }

    /** 从 PROJCS 名称推算中央经线：3 度带 cm=3N；6 度带 cm=6N-3。 */
    private fun inferCentralMeridian(wkt: String): Double? {
        val name = Regex("PROJCS\\[\"([^\"]+)\"").find(wkt)?.groupValues?.get(1) ?: return null
        val zone = Regex("Zone[_ ]?(\\d+)", RegexOption.IGNORE_CASE).find(name)?.groupValues?.get(1)
            ?.toIntOrNull() ?: return null
        return if (name.contains("3", true) && name.contains("Degree", true)) zone * 3.0
        else zone * 6.0 - 3.0
    }

    /** SPHEROID[name, a, rf] → (a, rf)；缺省按 CGCS2000。 */
    private fun spheroidParams(wkt: String): Pair<Double, Double> {
        val m = Regex("SPHEROID\\[\"[^\"]*\",\\s*([0-9.eE+-]+),\\s*([0-9.eE+-]+)").find(wkt)
            ?: return 6378137.0 to 298.257222101
        return (m.groupValues[1].toDoubleOrNull() ?: 6378137.0) to
            (m.groupValues[2].toDoubleOrNull() ?: 298.257222101)
    }

    /** WKT 名值提取：两种形式 `NAME["value"]`（PROJECTION）与 `NAME",value]`（PARAMETER）。 */
    private fun parameter(wkt: String, name: String): String? {
        val escaped = Regex.escape(name)
        Regex("$escaped\\[\"([^\"]+)\"\\]", RegexOption.IGNORE_CASE).find(wkt)?.let {
            return it.groupValues[1].trim()
        }
        Regex("$escaped\"\\s*,\\s*([^\\]]+)\\]", RegexOption.IGNORE_CASE).find(wkt)?.let {
            return it.groupValues[1].trim().removeSurrounding("\"").trim()
        }
        return null
    }

    private fun fmt(v: Double): String =
        if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()
}
