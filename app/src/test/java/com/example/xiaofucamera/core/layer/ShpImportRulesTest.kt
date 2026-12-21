package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.domain.model.ShpLayerMeta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 导入字段映射/分类/sidecar 导入分支单测（块2a-3：F-01 ~ F-07）。 */
class ShpImportRulesTest {

    private fun src(name: String, type: Char, len: Int, dec: Int = 0) =
        ShpImportRules.SourceField(name, type, len, dec)

    @Test
    fun `F-01 字段类型映射_C_N_F_D_L_未知`() {
        val fields = ShpImportRules.mapFields(
            listOf(
                src("NAME", 'C', 50),
                src("CNT", 'N', 10, 0),
                src("AREA", 'N', 12, 3),
                src("DT", 'D', 8),
                src("OK", 'L', 1),
                src("VAL", 'F', 10, 2),
                src("MEMO", 'M', 10),
            )
        )
        assertEquals(LayerFieldType.TEXT, fields[0].type)
        assertEquals(LayerFieldType.INTEGER, fields[1].type)
        assertEquals(LayerFieldType.DECIMAL, fields[2].type)
        assertEquals(3, fields[2].decimals)
        assertEquals(LayerFieldType.DATE, fields[3].type)
        assertEquals(LayerFieldType.BOOLEAN, fields[4].type)
        assertEquals(LayerFieldType.DECIMAL, fields[5].type)
        assertEquals(LayerFieldType.TEXT, fields[6].type)
        assertTrue(fields.all { it.options.isEmpty() })
        assertTrue(fields.all { !it.system })
        assertTrue(LayerFieldRules.validateImportedFields(fields) == null)
    }

    @Test
    fun `F-02 列名原样_显示名去重_不改DBF结构`() {
        val fields = ShpImportRules.mapFields(
            listOf(src("NAME", 'C', 20), src("name", 'C', 20), src("  ", 'C', 5), src("F001", 'N', 8))
        )
        assertEquals(listOf("NAME", "name", "  ", "F001"), fields.map { it.dbfName })
        assertEquals("NAME", fields[0].displayName)
        assertEquals("name_2", fields[1].displayName)
        assertEquals("字段3", fields[2].displayName)
    }

    @Test
    fun `F-03 字典不产生DICT_值按文本`() {
        val fields = ShpImportRules.mapFields(listOf(src("DL", 'C', 30)))
        assertEquals(LayerFieldType.TEXT, fields.single().type)
        assertTrue(fields.single().options.isEmpty())
    }

    @Test
    fun `F-04 缺名称字段优先首个文本字段_无文本则null`() {
        val source1 = listOf(src("CODE", 'N', 8), src("NAME", 'C', 20), src("OTHER", 'C', 20))
        val f1 = ShpImportRules.mapFields(source1)
        assertEquals("NAME", ShpImportRules.nameFieldOf(f1, source1))

        val source2 = listOf(src("ID", 'N', 8), src("AREA", 'N', 12, 2))
        val f2 = ShpImportRules.mapFields(source2)
        assertNull(ShpImportRules.nameFieldOf(f2, source2))
    }

    @Test
    fun `F-05 导入字段校验_无系统字段可通过_重复超长拒绝`() {
        val ok = ShpImportRules.mapFields(listOf(src("NAME", 'C', 20), src("CNT", 'N', 8)))
        assertNull(LayerFieldRules.validateImportedFields(ok))
        // DBF 列名重复
        val dupDbf = ok.map { it.copy(dbfName = "NAME") }
        assertNotNull(LayerFieldRules.validateImportedFields(dupDbf))
        // 列名超长
        val longDbf = listOf(ok[0].copy(dbfName = "ABCDEFGHIJK"))
        assertNotNull(LayerFieldRules.validateImportedFields(longDbf))
        // 空字段表
        assertNotNull(LayerFieldRules.validateImportedFields(emptyList()))
        // 长度越界
        assertNotNull(LayerFieldRules.validateImportedFields(listOf(ok[0].copy(length = 0))))
        // 小数位 > 长度
        assertNotNull(LayerFieldRules.validateImportedFields(listOf(ok[0].copy(decimals = 5, length = 3))))
        // 字典选项（导入字段不允许）
        assertNotNull(LayerFieldRules.validateImportedFields(listOf(ok[0].copy(options = listOf("a")))))
        // 显示名重复
        assertNotNull(
            LayerFieldRules.validateImportedFields(
                listOf(ok[0].copy(displayName = "同名"), ok[1].copy(displayName = "同名"))
            )
        )
    }

    @Test
    fun `F-06 旧sidecar无origin解码为NEW且校验不变`() {
        val legacy = """{"schema":"jony.layer.v1","name":"旧层","geometryType":"POINT","crs":"EPSG:4490","dbfEncoding":"UTF-8","files":["旧层.shp","旧层.shx","旧层.dbf","旧层.prj","旧层.cpg"],"fields":[{"displayName":"名称","dbfName":"NAME","type":"TEXT","length":254,"decimals":0,"options":[],"system":true}],"createdAt":"","updatedAt":""}"""
        val decoded = LayerSidecar.decode(legacy)
        assertEquals(LayerSidecar.ORIGIN_NEW, decoded.origin)
        assertNull(decoded.nameField)
    }

    @Test
    fun `F-07 导入层允许少prj或cpg_NEW仍必须五件`() {
        val fields = ShpImportRules.mapFields(listOf(src("NAME", 'C', 20)))
        val base = LayerSidecar(
            name = "导入层",
            geometryType = com.example.xiaofucamera.domain.model.FeatureType.POINT,
            crs = "NOT_4490",
            files = listOf("a.shp", "a.shx", "a.dbf"),
            fields = fields,
            origin = LayerSidecar.ORIGIN_IMPORTED,
            nameField = "NAME",
        )
        assertNull(LayerSidecar.validate(base))
        // 缺 shx → 拒绝
        assertNotNull(LayerSidecar.validate(base.copy(files = listOf("a.shp", "a.dbf", "a.prj"))))
        // 导入层 crs 三值合法，其它值拒绝
        assertNull(LayerSidecar.validate(base.copy(crs = "UNKNOWN")))
        assertNotNull(LayerSidecar.validate(base.copy(crs = "EPSG:4326")))
        // nameField 不在字段表 → 拒绝
        assertNotNull(LayerSidecar.validate(base.copy(nameField = "NOPE")))
        // NEW 仍必须五件套 + EPSG:4490
        val newLike = base.copy(origin = LayerSidecar.ORIGIN_NEW, crs = "EPSG:4490", nameField = null)
        assertNotNull(LayerSidecar.validate(newLike))
    }

    @Test
    fun `分类_空层放开_混合_ZM_非4490_缺名称_缺cpg`() {
        val ok = ShpImportRules.classify(
            shapeType = 5, recordShapeTypes = setOf(5), featureCount = 3,
            crsClass = LayerCrsRules.CrsClass.EPSG_4490, nameField = "NAME", cpgText = "UTF-8"
        )
        assertTrue(ok.collectable)
        assertNull(ok.blockReason)

        // 块3 拍板 ②：空层放开——其余门全过即可选（手绘追加首要素）
        val empty = ok.copyPrototype(featureCount = 0, recordShapeTypes = emptySet())
        assertTrue(empty.collectable)
        assertNull(empty.blockReason)
        assertTrue(empty.homogeneous2D)

        // 空层仍受几何/坐标系/名称/cpg 门约束
        val emptyZm = ok.copyPrototype(featureCount = 0, shapeType = 15, recordShapeTypes = emptySet())
        assertFalse(emptyZm.collectable)
        assertEquals(ShpImportRules.HINT_GEOM_ZM, emptyZm.blockReason)

        val emptyUnsupported = ok.copyPrototype(featureCount = 0, shapeType = 8, recordShapeTypes = emptySet())
        assertFalse(emptyUnsupported.collectable)
        assertEquals(ShpImportRules.HINT_GEOM_MIXED, emptyUnsupported.blockReason)

        val not4490 = ok.copyPrototype(crsClass = LayerCrsRules.CrsClass.NOT_4490)
        assertEquals(ShpImportRules.HINT_CRS_NOT_4490, not4490.blockReason)

        val unknown = ok.copyPrototype(crsClass = LayerCrsRules.CrsClass.UNKNOWN)
        assertEquals(ShpImportRules.HINT_CRS_UNKNOWN, unknown.blockReason)

        val noName = ok.copyPrototype(nameField = null)
        assertEquals(ShpImportRules.HINT_NO_NAME_FIELD, noName.blockReason)

        val zm = ok.copyPrototype(shapeType = 15, recordShapeTypes = setOf(15))
        assertFalse(zm.collectable)
        assertEquals(ShpImportRules.HINT_GEOM_ZM, zm.blockReason)

        val mixed = ok.copyPrototype(recordShapeTypes = setOf(5, 3))
        assertFalse(mixed.collectable)
        assertEquals(ShpImportRules.HINT_GEOM_MIXED, mixed.blockReason)

        val nullMixed = ok.copyPrototype(recordShapeTypes = setOf(0, 5))
        assertEquals(ShpImportRules.HINT_GEOM_MIXED, nullMixed.blockReason)

        // 块3 拍板 ⑤：缺 cpg / 非 UTF-8 只读拒绝（不替补、不转码）
        val cpgMissing = ok.copyPrototype(cpgText = null)
        assertFalse(cpgMissing.collectable)
        assertEquals(ShpImportRules.HINT_CPG_MISSING, cpgMissing.blockReason)

        val cpgNotUtf8 = ok.copyPrototype(cpgText = "GBK")
        assertFalse(cpgNotUtf8.collectable)
        assertEquals(ShpImportRules.HINT_CPG_NOT_UTF8, cpgNotUtf8.blockReason)

        val cpgUtf8NoDash = ok.copyPrototype(cpgText = "utf8")
        assertTrue(cpgUtf8NoDash.collectable)
        assertNull(cpgUtf8NoDash.blockReason)

        val meta: ShpLayerMeta = ok.toMeta(LayerSidecar.ORIGIN_IMPORTED)
        assertEquals(3, meta.featureCount)
        assertEquals("EPSG:4490", meta.crsClass)
        assertEquals("NAME", meta.nameField)
        assertTrue(meta.collectable)
    }

    private fun ShpImportRules.ImportClassification.copyPrototype(
        shapeType: Int = this.shapeType,
        recordShapeTypes: Set<Int> = setOf(this.shapeType),
        featureCount: Int = this.featureCount,
        crsClass: LayerCrsRules.CrsClass = this.crsClass,
        nameField: String? = this.nameField,
        cpgText: String? = "UTF-8",
    ): ShpImportRules.ImportClassification = ShpImportRules.classify(
        shapeType = shapeType,
        recordShapeTypes = recordShapeTypes,
        featureCount = featureCount,
        crsClass = crsClass,
        nameField = nameField,
        cpgText = cpgText,
    )
}
