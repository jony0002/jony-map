package com.example.xiaofucamera.core.geometry

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.GeometryFactory
import kotlin.math.abs

/**
 * 手绘追加的几何校验与错误码（块3，2026-12-21 拍板 ⑥ / EditGeometry 拒绝口径）。
 *
 * 口径（纯 Kotlin + JTS，不依赖 Android）：
 * - **只校验与规范化，不修复**：不做 `buffer(0)`、不静默删点、不静默改坐标；
 * - 点：恰好 1 个有限坐标（允许与已有要素同坐标，不判重）；
 * - 线：≥2 点、相邻不得重合、JTS `LineString.isSimple` 必须为真（自相交/自接触拒）；
 * - 面：≥3 个不同顶点、自动闭合（首尾相同）、外环**顺时针**（ESRI 规范，输入逆时针时
 *   反转顺序、起点不变）、零面积 / 自相交 / 自接触 / 重复顶点由 JTS `isValid` 拒；
 * - 错误码与文案稳定（单测表驱动钉死）；`NOT_COLLECTABLE/FIELD_INVALID/FILE_CHANGED/BUSY/IO_ERROR`
 *   由写回编排层使用，本校验器只产出几何类错误码。
 */
enum class EditGeometryCode {
    EMPTY,
    INVALID_COORD,
    TOO_FEW_POINTS,
    ZERO_LENGTH,
    SELF_INTERSECTION,
    ZERO_AREA,
    TYPE_MISMATCH,
    NOT_COLLECTABLE,
    FIELD_INVALID,
    FILE_CHANGED,
    BUSY,
    IO_ERROR,

    /** 阶段 2：目标要素不存在（按 JONYID 删除时未命中，可能已被删除）。 */
    NOT_FOUND,

    /** 阶段 2：主库层修订号 CAS 不匹配（并发修改，提示刷新后重试）。 */
    CONCURRENT_MODIFIED,
}

/** 一笔编辑被拒的结构化原因（[message] 可直接展示给用户）。 */
data class EditGeometry(
    val code: EditGeometryCode,
    val message: String,
    val detail: String? = null,
)

/** 几何校验结论：通过时带回规范化后的点列（面已闭合且顺时针）。 */
sealed class GeometryCheck {
    data class Ok(val type: FeatureType, val points: List<GeoCoordinate>) : GeometryCheck()
    data class Rejected(val error: EditGeometry) : GeometryCheck()
}

object EditGeometryValidator {

    private val factory = GeometryFactory()

    /** 有向面积绝对值低于此值视为零面积（度²；1e-15 ≈ 1e-5 m²，远小于任何手绘地块）。 */
    private const val ZERO_AREA_EPS = 1e-15

    fun typeLabel(type: FeatureType): String = when (type) {
        FeatureType.POINT -> "点"
        FeatureType.LINE -> "线"
        FeatureType.POLYGON -> "面"
    }

    /**
     * 校验手绘草稿。
     *
     * @param type 草稿几何类型
     * @param points 顶点（经纬度，lon/lat 顺序由 [GeoCoordinate] 字段语义保证）
     * @param expectedType 目标层几何类型（非 null 时先判类型匹配）
     */
    fun validate(
        type: FeatureType,
        points: List<GeoCoordinate>,
        expectedType: FeatureType? = null,
    ): GeometryCheck {
        if (expectedType != null && expectedType != type) {
            return reject(
                EditGeometryCode.TYPE_MISMATCH,
                "几何类型不匹配（层为${typeLabel(expectedType)}，草稿为${typeLabel(type)}）",
            )
        }
        if (points.isEmpty()) return reject(EditGeometryCode.EMPTY, "空几何：请在地图上落点")
        points.forEachIndexed { index, p ->
            if (!p.latitude.isFinite() || !p.longitude.isFinite() ||
                p.latitude < -90.0 || p.latitude > 90.0 ||
                p.longitude < -180.0 || p.longitude > 180.0
            ) {
                return reject(
                    EditGeometryCode.INVALID_COORD,
                    "坐标非法（超出经纬度范围）",
                    "index=$index lat=${p.latitude} lon=${p.longitude}",
                )
            }
        }
        return when (type) {
            FeatureType.POINT -> {
                if (points.size != 1) {
                    reject(EditGeometryCode.TOO_FEW_POINTS, "点数不足：点要素只能有 1 个点（当前 ${points.size}）")
                } else {
                    GeometryCheck.Ok(FeatureType.POINT, points)
                }
            }
            FeatureType.LINE -> validateLine(points)
            FeatureType.POLYGON -> validatePolygon(points)
        }
    }

    /** 两点坐标完全相同（含 ±0.0 语义）。 */
    fun samePoint(a: GeoCoordinate, b: GeoCoordinate): Boolean =
        a.latitude == b.latitude && a.longitude == b.longitude

    private fun validateLine(points: List<GeoCoordinate>): GeometryCheck {
        if (points.size < 2) {
            return reject(EditGeometryCode.TOO_FEW_POINTS, "点数不足：线至少 2 点")
        }
        for (i in 1 until points.size) {
            if (samePoint(points[i - 1], points[i])) {
                return reject(EditGeometryCode.ZERO_LENGTH, "相邻顶点重合（零长度段）")
            }
        }
        // 首尾重合 = 闭合环（自接触）：线不收闭合环，面才允许闭合（JTS isSimple
        // 对闭合环返回 true，会漏拦——块3 拍板 ⑥「自接触拒」在编码前先拦）
        if (points.size >= 4 && samePoint(points.first(), points.last())) {
            return reject(EditGeometryCode.SELF_INTERSECTION, "线首尾重合（闭合环），请改用面图层")
        }
        val coords = Array(points.size) { Coordinate(points[it].longitude, points[it].latitude) }
        val line = runCatching { factory.createLineString(coords) }.getOrNull()
            ?: return reject(EditGeometryCode.SELF_INTERSECTION, "线自相交或自接触，请调整顶点")
        val simple = runCatching { line.isSimple }.getOrElse { false }
        if (!simple) {
            return reject(EditGeometryCode.SELF_INTERSECTION, "线自相交或自接触，请调整顶点")
        }
        return GeometryCheck.Ok(FeatureType.LINE, points)
    }

    private fun validatePolygon(rawPoints: List<GeoCoordinate>): GeometryCheck {
        // 已闭合输入（首尾相同）先去掉尾部闭合点；草稿本身是开环点列，这里只做一次归一
        val points = if (rawPoints.size >= 4 && samePoint(rawPoints.first(), rawPoints.last())) {
            rawPoints.dropLast(1)
        } else {
            rawPoints
        }
        if (points.size < 3) {
            return reject(EditGeometryCode.TOO_FEW_POINTS, "点数不足：面至少 3 点")
        }
        for (i in 1 until points.size) {
            if (samePoint(points[i - 1], points[i])) {
                return reject(EditGeometryCode.ZERO_LENGTH, "相邻顶点重合（零长度段）")
            }
        }
        val distinctCount = points.distinctBy { it.latitude to it.longitude }.size
        if (distinctCount < 3) {
            return reject(EditGeometryCode.TOO_FEW_POINTS, "点数不足：面至少 3 个不同顶点")
        }
        val signed = signedArea(points)
        if (abs(signed) < ZERO_AREA_EPS) {
            return reject(EditGeometryCode.ZERO_AREA, "面积为零，无法保存")
        }
        val closed = points + points.first()
        val coords = Array(closed.size) { Coordinate(closed[it].longitude, closed[it].latitude) }
        val polygon = runCatching { factory.createPolygon(coords) }.getOrNull()
            ?: return reject(EditGeometryCode.SELF_INTERSECTION, "几何自相交，请调整顶点")
        val valid = runCatching { polygon.isValid }.getOrElse { false }
        if (!valid) {
            return reject(EditGeometryCode.SELF_INTERSECTION, "几何自相交，请调整顶点")
        }
        // 外环顺时针：有向面积 > 0 = 逆时针 → 反转（保留首个顶点为起点，闭合点补回）
        val oriented = if (signed > 0) {
            listOf(points.first()) + points.drop(1).reversed()
        } else {
            points
        }
        return GeometryCheck.Ok(FeatureType.POLYGON, oriented + oriented.first())
    }

    /** 鞋带公式（输入为开环点列，自动首尾相接）：正 = 逆时针，负 = 顺时针。 */
    fun signedArea(openPoints: List<GeoCoordinate>): Double {
        val n = openPoints.size
        if (n < 3) return 0.0
        var sum = 0.0
        for (i in 0 until n) {
            val j = (i + 1) % n
            sum += openPoints[i].longitude * openPoints[j].latitude -
                openPoints[j].longitude * openPoints[i].latitude
        }
        return sum / 2.0
    }

    private fun reject(code: EditGeometryCode, message: String, detail: String? = null) =
        GeometryCheck.Rejected(EditGeometry(code, message, detail))
}
