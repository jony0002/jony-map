package com.example.xiaofucamera.data.store

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.GeoCoordinate
import org.locationtech.jts.geom.Coordinate
import org.locationtech.jts.geom.CoordinateSequence
import org.locationtech.jts.geom.Geometry
import org.locationtech.jts.geom.GeometryFactory
import org.locationtech.jts.geom.LineString
import org.locationtech.jts.geom.LinearRing
import org.locationtech.jts.geom.Point
import org.locationtech.jts.geom.Polygon
import org.locationtech.jts.io.WKBReader
import org.locationtech.jts.io.WKBWriter

/**
 * ISO WKB 编解码（拍板：EPSG:4490，无 GPKG 8 字节头、无 SYS_GEO）。
 *
 * JTS WKBWriter/WKBReader（jts-core 1.19，离线缓存已有）：
 * - 2 维（outputDimension=2，不含 SRID 字段——坐标系由工程 meta.crs_epsg 统一声明）；
 * - X 轴=经度、Y 轴=纬度（与 SHP 侧一致，GeoCoordinate(lat, lon) 入口处换序）；
 * - 字节序默认 XDR（WKB 自述字节序字节，GPKG 8 字节头在外层导出器拼接）；
 * - MapFeature.type ↔ 几何：POINT→Point（多点取第一个？不：MultiPoint 场景导入侧已
 *   展开为多要素，这里 POINT 单点）、LINE→LineString、POLYGON→Polygon（单环，
 *   洞在导入侧已按 r57a 口径丢弃）。
 */
object WkbCodec {

    private val factory = GeometryFactory()

    /** 坐标 → WKB。空几何返回 null（调用方决定跳过或报错）。 */
    fun encode(type: FeatureType, coordinates: List<GeoCoordinate>): ByteArray? {
        val geometry: Geometry = when (type) {
            FeatureType.POINT -> {
                val first = coordinates.firstOrNull() ?: return null
                pointOf(first)
            }
            FeatureType.LINE -> {
                if (coordinates.size < 2) return null
                lineOf(coordinates)
            }
            FeatureType.POLYGON -> {
                // 首尾不闭合的按现值写（JTS Polygon 要求闭合环；导入侧 SHP 外环天然闭合）
                // 面至少 3 顶点（闭合后 4）——不足返回 null（导入侧跳过口径）
                if (coordinates.size < 3) return null
                val ring = coordinatesToRing(coordinates)
                if (ring.numPoints < 4) return null
                factory.createPolygon(ring)
            }
        }
        return WkbHolder.writer.write(geometry)
    }

    /** WKB → (类型, 坐标)。不支持的几何类型返回 null。 */
    fun decode(bytes: ByteArray): Pair<FeatureType, List<GeoCoordinate>>? {
        val geometry = runCatching { WkbHolder.reader.read(bytes) }.getOrNull() ?: return null
        return when (geometry) {
            is Point -> FeatureType.POINT to geometry.coordinateSequence.toList()
            is LineString -> FeatureType.LINE to geometry.coordinateSequence.toList()
            is Polygon -> FeatureType.POLYGON to geometry.exteriorRing.coordinateSequence.toList()
            else -> null
        }
    }

    private fun pointOf(c: GeoCoordinate): Point =
        factory.createPoint(Coordinate(c.longitude, c.latitude))

    private fun lineOf(coordinates: List<GeoCoordinate>): LineString =
        factory.createLineString(coordinates.map { Coordinate(it.longitude, it.latitude) }.toTypedArray())

    private fun coordinatesToRing(coordinates: List<GeoCoordinate>): LinearRing {
        val coords = coordinates.map { Coordinate(it.longitude, it.latitude) }
        val first = coords.first()
        val last = coords.last()
        val closed = if (first.x != last.x || first.y != last.y) coords + Coordinate(first.x, first.y) else coords
        return factory.createLinearRing(closed.toTypedArray())
    }

    /** JTS CoordinateSequence → GeoCoordinate（X=lon, Y=lat）。 */
    private fun CoordinateSequence.toList(): List<GeoCoordinate> =
        (0 until this.size()).map { GeoCoordinate(latitude = this.getY(it), longitude = this.getX(it)) }

    /** 单例持有（WKBWriter/WKBReader 无状态可复用）。 */
    private object WkbHolder {
        val writer = WKBWriter(2, false)
        val reader = WKBReader()
    }
}
