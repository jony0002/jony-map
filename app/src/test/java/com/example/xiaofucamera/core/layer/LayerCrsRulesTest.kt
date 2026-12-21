package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.domain.model.FeatureType
import com.example.xiaofucamera.domain.model.LayerType
import com.example.xiaofucamera.domain.model.MapFeature
import com.example.xiaofucamera.domain.model.MapLayer
import com.example.xiaofucamera.domain.model.ShpLayerMeta
import com.example.xiaofucamera.domain.model.VectorSpotLayer
import com.example.xiaofucamera.data.spot.SpotGeometryStore
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 坐标系严格 4490 判定单测（块2a-3：R-01 ~ R-06）。 */
class LayerCrsRulesTest {

    @Test
    fun `R-01 CGCS2000 ESRI WKT 判定 EPSG4490`() {
        assertEquals(LayerCrsRules.CrsClass.EPSG_4490, LayerCrsRules.classify(LayerCrs.ESRI_WKT))
        assertEquals(LayerCrsRules.CrsClass.EPSG_4490, LayerCrsRules.classify(LayerCrs.ESRI_WKT.replace("", "")))
    }

    @Test
    fun `R-02 CGCS2000 无AUTHORITY按椭球识别`() {
        val wkt = "GEOGCS[\"GCS_China_Geodetic_Coordinate_System_2000\"," +
            "DATUM[\"D_China_2000\",SPHEROID[\"CGCS2000\",6378137.0,298.257222101]]]"
        assertEquals(LayerCrsRules.CrsClass.EPSG_4490, LayerCrsRules.classify(wkt))
    }

    @Test
    fun `R-03 WGS84 判定 NOT_4490`() {
        val wkt = "GEOGCS[\"GCS_WGS_1984\",DATUM[\"D_WGS_1984\"," +
            "SPHEROID[\"WGS_1984\",6378137.0,298.257223563]],AUTHORITY[\"EPSG\",\"4326\"]]"
        assertEquals(LayerCrsRules.CrsClass.NOT_4490, LayerCrsRules.classify(wkt))
        assertEquals(LayerCrsRules.CrsClass.NOT_4490, LayerCrsRules.classify("GEOGCS[\"WGS 84\"]"))
    }

    @Test
    fun `R-04 投影坐标判定 NOT_4490 不转换`() {
        val gk = "PROJCS[\"CGCS2000_3_Degree_GK_CM_114E\",GEOGCS[\"GCS_China_Geodetic_Coordinate_System_2000\"]]"
        assertEquals(LayerCrsRules.CrsClass.NOT_4490, LayerCrsRules.classify(gk))
        val web = "PROJCS[\"WGS_1984_Web_Mercator_Auxiliary_Sphere\"]"
        assertEquals(LayerCrsRules.CrsClass.NOT_4490, LayerCrsRules.classify(web))
    }

    @Test
    fun `R-05 缺失空乱码判定 UNKNOWN`() {
        assertEquals(LayerCrsRules.CrsClass.UNKNOWN, LayerCrsRules.classify(null))
        assertEquals(LayerCrsRules.CrsClass.UNKNOWN, LayerCrsRules.classify("   "))
        assertEquals(LayerCrsRules.CrsClass.UNKNOWN, LayerCrsRules.classify("not a wkt @@@"))
    }

    @Test
    fun `R-06 导入层只看prj_不因sidecar硬写4490放行`() {
        val wgs = "GEOGCS[\"WGS_1984\"]"
        assertEquals(
            LayerCrsRules.CrsClass.NOT_4490,
            LayerCrsRules.resolveForSidecar(LayerSidecar.ORIGIN_IMPORTED, wgs, LayerCrs.EPSG)
        )
        // 新建层沿用 2a-1 sidecar 兜底
        assertEquals(
            LayerCrsRules.CrsClass.EPSG_4490,
            LayerCrsRules.resolveForSidecar(LayerSidecar.ORIGIN_NEW, null, LayerCrs.EPSG)
        )
        assertEquals(
            LayerCrsRules.CrsClass.UNKNOWN,
            LayerCrsRules.resolveForSidecar(LayerSidecar.ORIGIN_IMPORTED, null, LayerCrs.EPSG)
        )
    }
}
