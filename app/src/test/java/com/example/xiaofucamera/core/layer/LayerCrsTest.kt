package com.example.xiaofucamera.core.layer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 坐标系声明规则单测（块2a-1，R4 补条 4：sidecar 兜底、不静默当 WGS84）。 */
class LayerCrsTest {

    @Test
    fun `C-01 常量与ESRI_WKT`() {
        assertEquals("CGCS2000经纬度 EPSG:4490", LayerCrs.DISPLAY)
        assertEquals("EPSG:4490", LayerCrs.EPSG)
        assertEquals("UTF-8", LayerCrs.DBF_ENCODING)
        assertEquals("UTF-8", LayerCrs.CPG_TEXT)
        assertEquals(0, LayerCrs.LDID)
        assertTrue(LayerCrs.ESRI_WKT.startsWith("GEOGCS["))
        assertTrue(LayerCrs.ESRI_WKT.contains("CGCS2000"))
        assertFalse(LayerCrs.ESRI_WKT.contains("PROJCS"))
    }

    @Test
    fun `C-02 合法CGCS2000_WKT_识别为GEOGCS直通`() {
        val r = LayerCrs.resolve(LayerCrs.ESRI_WKT, LayerCrs.EPSG)
        assertEquals(LayerCrs.Source.PRJ_GEOGCS, r.source)
        assertTrue(r.accepted)
        assertEquals(true, r.passthrough)
        assertEquals("EPSG:4490", r.crs)
    }

    @Test
    fun `C-03 prj不可识别_sidecar为4490时兜底`() {
        val r = LayerCrs.resolve("GARBAGE_NOT_WKT", LayerCrs.EPSG)
        assertEquals(LayerCrs.Source.SIDECAR_FALLBACK, r.source)
        assertTrue(r.accepted)
        assertEquals(true, r.passthrough)
        assertEquals("EPSG:4490", r.crs)
    }

    @Test
    fun `C-04 prj缺失_sidecar为4490时兜底`() {
        val r = LayerCrs.resolve(null, LayerCrs.EPSG)
        assertEquals(LayerCrs.Source.SIDECAR_FALLBACK, r.source)
        assertTrue(r.accepted)
        assertEquals(LayerCrs.Source.SIDECAR_FALLBACK, LayerCrs.resolve("  ", LayerCrs.EPSG).source)
    }

    @Test
    fun `C-05 prj不可识别且sidecar缺失或非4490_不静默当WGS84`() {
        val noSidecar = LayerCrs.resolve("GARBAGE", null)
        assertEquals(LayerCrs.Source.UNKNOWN, noSidecar.source)
        assertFalse(noSidecar.accepted)
        assertNull(noSidecar.crs)
        assertNull(noSidecar.passthrough)

        val other = LayerCrs.resolve("GARBAGE", "EPSG:4326")
        assertEquals(LayerCrs.Source.UNKNOWN, other.source)
        assertFalse(other.accepted)
        assertNull(other.crs)
    }

    @Test
    fun `C-06 投影prj_识别为投影非直通`() {
        val wkt = "PROJCS[\"CGCS2000_3_Degree_GK_CM_114E\",GEOGCS[\"GCS_China_Geodetic_Coordinate_System_2000\"," +
            "DATUM[\"D_China_2000\",SPHEROID[\"CGCS2000\",6378137.0,298.257222101]],PRIMEM[\"Greenwich\",0.0]," +
            "UNIT[\"Degree\",0.0174532925199433]],PROJECTION[\"Gauss_Kruger\"]," +
            "PARAMETER[\"Central_Meridian\",114.0],PARAMETER[\"False_Easting\",500000.0],UNIT[\"Meter\",1.0]]"
        val r = LayerCrs.resolve(wkt, LayerCrs.EPSG)
        assertEquals(LayerCrs.Source.PRJ_PROJECTED, r.source)
        assertEquals(false, r.passthrough)
        assertTrue(r.accepted)
    }
}
