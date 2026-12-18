package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.domain.model.FeatureType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** sidecar 编解码单测（块2a-1，S-01 ~ S-06）。 */
class LayerSidecarTest {

    private fun sample() = LayerSidecar(
        schema = LayerSidecar.SCHEMA,
        name = "小班边界",
        geometryType = FeatureType.POLYGON,
        crs = LayerCrs.EPSG,
        dbfEncoding = LayerCrs.DBF_ENCODING,
        files = listOf("小班边界.shp", "小班边界.shx", "小班边界.dbf", "小班边界.prj", "小班边界.cpg"),
        fields = LayerFieldRules.assignDbfNames(
            LayerFieldRules.defaultFields() + listOf(
                LayerFieldDef(displayName = "小班号", type = LayerFieldType.TEXT, length = 50),
                LayerFieldDef(displayName = "面积", type = LayerFieldType.DECIMAL),
                LayerFieldDef(displayName = "调查日期", type = LayerFieldType.DATE),
                LayerFieldDef(displayName = "地类", type = LayerFieldType.DICT, options = listOf("乔木林地", "灌木林地")),
                LayerFieldDef(displayName = "是否公益林", type = LayerFieldType.BOOLEAN),
            )
        ),
        createdAt = "2026-12-18T23:10:00+08:00",
        updatedAt = "2026-12-18T23:10:00+08:00",
    )

    @Test
    fun `S-01 编解码往返_六类型字典系统字段顺序一致`() {
        val original = sample()
        val text = LayerSidecar.encode(original)
        val decoded = LayerSidecar.decode(text)
        assertEquals(original, decoded)
        assertEquals(listOf("名称", "小班号", "面积", "调查日期", "地类", "是否公益林"), decoded.fields.map { it.displayName })
        assertEquals(listOf("NAME", "F001", "F002", "F003", "F004", "F005"), decoded.fields.map { it.dbfName })
        assertEquals(listOf("乔木林地", "灌木林地"), decoded.fields[4].options)
        assertTrue(decoded.fields[0].system)
    }

    @Test
    fun `S-02 未知schema拒绝`() {
        val bad = LayerSidecar.encode(sample()).replace("jony.layer.v1", "jony.layer.v9")
        assertNull(LayerSidecar.decodeOrNull(bad))
        assertNotNull(runCatching { LayerSidecar.decode(bad) }.exceptionOrNull())
    }

    @Test
    fun `S-03 dbfName与displayName映射唯一`() {
        val decoded = LayerSidecar.decode(LayerSidecar.encode(sample()))
        val display = decoded.fields.map { it.displayName }
        val dbf = decoded.fields.map { it.dbfName }
        assertEquals(display.size, display.distinct().size)
        assertEquals(dbf.size, dbf.distinct().size)
        // 重复 dbfName → validate 拒绝
        val dup = sample().let { it.copy(fields = it.fields.map { f -> f.copy(dbfName = "NAME") }) }
        assertNotNull(LayerSidecar.validate(dup))
    }

    @Test
    fun `S-04 crs_encoding_files五件套`() {
        val s = sample()
        assertEquals("EPSG:4490", s.crs)
        assertEquals("UTF-8", s.dbfEncoding)
        assertEquals(5, s.files.size)
        assertNull(LayerSidecar.validate(s))
        assertNotNull(LayerSidecar.validate(s.copy(crs = "EPSG:4326")))
        assertNotNull(LayerSidecar.validate(s.copy(dbfEncoding = "GBK")))
        assertNotNull(LayerSidecar.validate(s.copy(files = s.files.dropLast(1))))
    }

    @Test
    fun `S-05 未知字段忽略_缺必填返回null`() {
        val withExtra = LayerSidecar.encode(sample()).replaceFirst("{", "{\n  \"futureKey\": 123,")
        assertNotNull(LayerSidecar.decodeOrNull(withExtra))
        assertNull(LayerSidecar.decodeOrNull("{}"))
        assertNull(LayerSidecar.decodeOrNull("not json"))
    }

    @Test
    fun `S-06 中文图层名与显示名往返不乱码`() {
        val original = sample().copy(name = "林地保护图层（2026）")
        val decoded = LayerSidecar.decode(LayerSidecar.encode(original))
        assertEquals("林地保护图层（2026）", decoded.name)
        assertEquals("调查日期", decoded.fields[3].displayName)
        assertEquals("地类", decoded.fields[4].displayName)
    }
}
