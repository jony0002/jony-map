package com.example.xiaofucamera.core.geo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

/**
 * prj 解析与投影变换测试。参考值由 pyproj（与实现同 proj4 语义、
 * 无 datum 转换）离线生成，容差 1e-6 度（≈0.1m）。
 */
class PrjTransformTest {

    private val tol = 1e-6

    /** D:/data/test.prj 原文（CGCS2000 3度带 38 带，CM=114，带号 False_Easting）。 */
    private val testPrj = """PROJCS["GCS_China_Geodetic_Coordinate_System_2000_3_Degree_GK_Zone_38",GEOGCS["GCS_China_Geodetic_Coordinate_System_2000",DATUM["D_China_2000",SPHEROID["CGCS2000",6378137.0,298.257222101]],PRIMEM["Greenwich",0.0],UNIT["Degree",0.0174532925199433]],PROJECTION["Gauss_Kruger"],PARAMETER["False_Easting",38500000.0],PARAMETER["False_Northing",0.0],PARAMETER["Central_Meridian",114.0],PARAMETER["Scale_Factor",1.0],PARAMETER["Latitude_Of_Origin",0.0],UNIT["Meter",1.0]]"""

    private fun assertClose(expected: Pair<Double, Double>, actual: Pair<Double, Double>, tol: Double = this.tol) {
        assertEquals(expected.first, actual.first, tol)
        assertEquals(expected.second, actual.second, tol)
    }

    @Test
    fun `CGCS2000 3度带带号 prj 与 pyproj 参考一致`() {
        val t = PrjTransform.create(testPrj)
        assertClose(114.051497395 to 29.367466742, t.toWgs84(38505000.0, 3250000.0))
        assertClose(114.123790575 to 29.529810594, t.toWgs84(38512000.0, 3268000.0))
        assertClose(113.958831083 to 29.295295045, t.toWgs84(38496000.0, 3242000.0))
        assertClose(114.0 to 0.0, t.toWgs84(38500000.0, 0.0), 1e-9)
    }

    @Test
    fun `Beijing54 3度带带号 prj`() {
        val wkt = """PROJCS["Beijing_1954_3_Degree_GK_Zone_39",GEOGCS["GCS_Beijing_1954",DATUM["D_Beijing_1954",SPHEROID["Krasovsky_1940",6378245.0,298.3]],PRIMEM["Greenwich",0.0],UNIT["Degree",0.0174532925199433]],PROJECTION["Gauss_Kruger"],PARAMETER["False_Easting",39500000.0],PARAMETER["False_Northing",0.0],PARAMETER["Central_Meridian",117.0],PARAMETER["Scale_Factor",1.0],PARAMETER["Latitude_Of_Origin",0.0],UNIT["Meter",1.0]]"""
        val t = PrjTransform.create(wkt)
        assertClose(117.051541766 to 29.457161885, t.toWgs84(39505000.0, 3260000.0))
        assertClose(116.979410559 to 29.321845154, t.toWgs84(39498000.0, 3245000.0))
    }

    @Test
    fun `Xian80 3度带带号 prj`() {
        val wkt = """PROJCS["Xian_1980_3_Degree_GK_Zone_38",GEOGCS["GCS_Xian_1980",DATUM["D_Xian_1980",SPHEROID["IAG_75",6378140.0,298.257]],PRIMEM["Greenwich",0.0],UNIT["Degree",0.0174532925199433]],PROJECTION["Gauss_Kruger"],PARAMETER["False_Easting",38500000.0],PARAMETER["False_Northing",0.0],PARAMETER["Central_Meridian",114.0],PARAMETER["Scale_Factor",1.0],PARAMETER["Latitude_Of_Origin",0.0],UNIT["Meter",1.0]]"""
        val t = PrjTransform.create(wkt)
        assertClose(114.051542866 to 29.457671019, t.toWgs84(38505000.0, 3260000.0))
    }

    @Test
    fun `GEOGCS 经纬度直通`() {
        val wkt = """GEOGCS["GCS_WGS_1984",DATUM["D_WGS_1984",SPHEROID["WGS_1984",6378137.0,298.257223563]],PRIMEM["Greenwich",0.0],UNIT["Degree",0.0174532925199433]]"""
        val t = PrjTransform.create(wkt)
        assertClose(114.5 to 29.4, t.toWgs84(114.5, 29.4), 0.0)
    }

    @Test
    fun `无 Central_Meridian 时从 3 度带名称推算`() {
        // Zone_38 → cm=114（与 testPrj 等价，仅删 Central_Meridian 参数）
        val wkt = testPrj.replace("""PARAMETER["Central_Meridian",114.0],""", "")
        val t = PrjTransform.create(wkt)
        assertClose(114.051497395 to 29.367466742, t.toWgs84(38505000.0, 3250000.0))
    }

    @Test
    fun `6 度带名称推算 cm=6N-3`() {
        // Zone_19（6 度带）→ cm=111
        val wkt = """PROJCS["Beijing_1954_GK_Zone_19",GEOGCS["GCS_Beijing_1954",DATUM["D_Beijing_1954",SPHEROID["Krasovsky_1940",6378245.0,298.3]],PRIMEM["Greenwich",0.0],UNIT["Degree",0.0174532925199433]],PROJECTION["Gauss_Kruger"],PARAMETER["False_Easting",19500000.0],PARAMETER["False_Northing",0.0],PARAMETER["Scale_Factor",1.0],PARAMETER["Latitude_Of_Origin",0.0],UNIT["Meter",1.0]]"""
        val t = PrjTransform.create(wkt)
        val (lon, lat) = t.toWgs84(19505000.0, 3260000.0)
        // pyproj 等价参考（+lon_0=111）：约 111.0515,29.4572
        assertEquals(111.051541766, lon, 1e-5)
        assertEquals(29.457161885, lat, 1e-5)
    }

    @Test
    fun `不认识的投影抛异常拒绝导入`() {
        val wkt = """PROJCS["Lambert_Conformal_Conic",GEOGCS["GCS_WGS_1984",DATUM["D_WGS_1984",SPHEROID["WGS_1984",6378137.0,298.257223563]],PRIMEM["Greenwich",0.0],UNIT["Degree",0.0174532925199433]],PROJECTION["Lambert_Conformal_Conic"],PARAMETER["False_Easting",0.0],UNIT["Meter",1.0]]"""
        assertThrows(PrjTransform.UnsupportedPrjException::class.java) { PrjTransform.create(wkt) }
    }

    @Test
    fun `垃圾文本抛异常`() {
        assertThrows(PrjTransform.UnsupportedPrjException::class.java) { PrjTransform.create("hello world") }
    }

    @Test
    fun `WebMercator 可识别`() {
        val wkt = """PROJCS["WGS_1984_Web_Mercator_Auxiliary_Sphere",GEOGCS["GCS_WGS_1984",DATUM["D_WGS_1984",SPHEROID["WGS_1984",6378137.0,298.257223563]],PRIMEM["Greenwich",0.0],UNIT["Degree",0.0174532925199433]],PROJECTION["Mercator_Auxiliary_Sphere"],PARAMETER["False_Easting",0.0],UNIT["Meter",1.0]]"""
        // Mercator_Auxiliary_Sphere 名称含 Mercator 且 PROJCS 含 WEB → 走 WebMercator 分支
        val t = PrjTransform.create(wkt)
        // 参考点：pyproj EPSG:3857→4326，(12751647.670369487, 3426656.25037027) = (114.55, 29.40)
        val (lon, lat) = t.toWgs84(12751647.670369487, 3426656.25037027)
        assertEquals(114.55, lon, 1e-5)
        assertEquals(29.40, lat, 1e-5)
    }
}
