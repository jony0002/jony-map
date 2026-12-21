package com.example.xiaofucamera.core.layer

import com.example.xiaofucamera.core.geometry.EditGeometryCode
import com.example.xiaofucamera.domain.model.FeatureType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 手绘追加可写门与字段取值规则单测（块3，拍板 ③④⑤；J-01 ~ J-08）。
 *
 * 纯函数，磁盘事实由测试构造 [CollectAppendRules.DiskFacts]。
 */
class CollectAppendRulesTest {

    private val fields = listOf(
        LayerFieldDef(displayName = "名称", dbfName = "NAME", type = LayerFieldType.TEXT, length = 20),
        LayerFieldDef(displayName = "面积", dbfName = "AREA", type = LayerFieldType.DECIMAL, length = 12, decimals = 3),
    )

    private val fieldFacts = listOf(
        CollectAppendRules.FieldFact("NAME", 'C', 20, 0),
        CollectAppendRules.FieldFact("AREA", 'N', 12, 3),
    )

    private val sidecar = LayerSidecar(
        name = "小班",
        geometryType = FeatureType.POINT,
        crs = LayerCrsRules.CRS_NOT_4490,
        dbfEncoding = "UTF-8",
        files = listOf("小班.shp", "小班.shx", "小班.dbf", "小班.prj", "小班.cpg"),
        fields = fields,
        origin = LayerSidecar.ORIGIN_IMPORTED,
        nameField = "NAME",
    )

    private val prj4490 = "GEOGCS[\"CGCS2000\",DATUM[\"China_2000\",SPHEROID[\"CGCS2000\",6378137.0,298.257222101]]]"

    private fun facts(
        prjWkt: String? = prj4490,
        cpgText: String? = "UTF-8",
        dbfCharsetName: String? = "UTF-8",
        diskFiles: List<String> = sidecar.files,
        dbfFields: List<CollectAppendRules.FieldFact> = fieldFacts,
        dbfVersion: Int = 0x03,
        dbfRecordCount: Int = 2,
        hasDeletedRecord: Boolean = false,
        recordCount: Int = 2,
    ) = CollectAppendRules.DiskFacts(
        shapeType = 1,
        recordShapeTypes = setOf(1),
        shpRecordCount = recordCount,
        shxRecordCount = recordCount,
        dbfVersion = dbfVersion,
        dbfRecordCount = dbfRecordCount,
        dbfHeaderLength = LayerFieldRules.headerLengthOf(fields.size),
        dbfRecordLength = LayerFieldRules.recordLengthOf(fields),
        hasDeletedRecord = hasDeletedRecord,
        prjWkt = prjWkt,
        cpgText = cpgText,
        dbfCharsetName = dbfCharsetName,
        diskFiles = diskFiles,
        dbfFields = dbfFields,
    )

    // J-01 全门通过 → 可写
    @Test
    fun `J-01 全门通过可写`() {
        assertNull(CollectAppendRules.checkWritable(sidecar, facts()))
    }

    // J-02 不可采门：非 4490/未知/缺 cpg/非 UTF-8/DBF 读链非 UTF-8（拍板 ⑤：只读拒绝不替补不转码）
    @Test
    fun `J-02 不可采门拒绝`() {
        listOf(
            "缺 prj（UNKNOWN）" to facts(prjWkt = null),
            "非 4490" to facts(prjWkt = "GEOGCS[\"GCS_WGS_1984\",DATUM[\"D_WGS_1984\"]]"),
            "缺 cpg" to facts(cpgText = null),
            "cpg 非 UTF-8" to facts(cpgText = "GBK"),
            "DBF 读链非 UTF-8" to facts(dbfCharsetName = "GBK"),
        ).forEach { (label, f) ->
            val error = CollectAppendRules.checkWritable(sidecar, f)
            assertNotNull(label, error)
            assertEquals(label, EditGeometryCode.NOT_COLLECTABLE, error!!.code)
        }
        assertEquals(
            ShpImportRules.HINT_CPG_MISSING,
            CollectAppendRules.checkWritable(sidecar, facts(cpgText = null))!!.message
        )
        assertEquals(
            ShpImportRules.HINT_CPG_NOT_UTF8,
            CollectAppendRules.checkWritable(sidecar, facts(cpgText = "GBK"))!!.message
        )
    }

    // J-03 文件组/字段表一致性
    @Test
    fun `J-03 文件组与字段表不一致拒绝`() {
        assertNotNull(CollectAppendRules.checkWritable(sidecar, facts(diskFiles = sidecar.files - "小班.shx")))
        assertNotNull(
            CollectAppendRules.checkWritable(
                sidecar,
                facts(diskFiles = listOf("小班.shp", "小班.shx", "小班.dbf", "小班.cpg")),
            )
        )
        assertNotNull(
            CollectAppendRules.checkWritable(sidecar, facts(dbfFields = fieldFacts.dropLast(1)))
        )
        // 字段描述符被外部改动（长度不一致）
        val tampered = listOf(fieldFacts[0].copy(length = 18), fieldFacts[1])
        val error = CollectAppendRules.checkWritable(sidecar, facts(dbfFields = tampered))
        assertNotNull(error)
        assertTrue(error!!.message.contains("不一致"))
    }

    // J-04 DBF 头/版本/记录长度/记录数一致/删除标记
    @Test
    fun `J-04 DBF结构异常拒绝`() {
        assertNotNull(CollectAppendRules.checkWritable(sidecar, facts(dbfVersion = 0x30)))
        assertNotNull(
            CollectAppendRules.checkWritable(
                sidecar,
                facts().copy(dbfHeaderLength = LayerFieldRules.headerLengthOf(fields.size) + 1),
            )
        )
        assertNotNull(
            CollectAppendRules.checkWritable(
                sidecar,
                facts().copy(dbfRecordLength = LayerFieldRules.recordLengthOf(fields) - 1),
            )
        )
        // shp/dbf 记录数不一致
        assertNotNull(CollectAppendRules.checkWritable(sidecar, facts(recordCount = 2, dbfRecordCount = 1)))
        // 含删除记录
        val deleted = CollectAppendRules.checkWritable(sidecar, facts(hasDeletedRecord = true))
        assertNotNull(deleted)
        assertTrue(deleted!!.message.contains("删除记录"))
    }

    // J-05 名称字段缺失/非文本 → 拒绝（不猜）
    @Test
    fun `J-05 名称字段缺失或非文本拒绝`() {
        val noName = sidecar.copy(nameField = null)
        val error = CollectAppendRules.checkWritable(noName, facts())
        assertNotNull(error)
        assertEquals(ShpImportRules.HINT_NO_NAME_FIELD, error!!.message)

        val numericName = sidecar.copy(nameField = "AREA")
        val error2 = CollectAppendRules.checkWritable(numericName, facts())
        assertNotNull(error2)
        assertTrue(error2!!.message.contains("文本"))
    }

    // J-06 新记录取值：仅名称字段有值，其余全空；编号 = max(最大 F 号, 已有数) + 1
    @Test
    fun `J-06 新记录取值_名称自动编号`() {
        val ok = CollectAppendRules.newRecordValues(fields, "NAME", listOf("甲", "乙")) as CollectAppendRules.NewRecordResult.Ok
        // 已有名称非 F 号 → max(0, 2) + 1 = 3
        assertEquals("F0003", ok.nameValue)
        assertEquals(listOf("F0003", null), ok.values)

        val bump = CollectAppendRules.newRecordValues(fields, "NAME", listOf("F0001", "F0007", "其它")) as CollectAppendRules.NewRecordResult.Ok
        assertEquals("F0008", bump.nameValue)

        val first = CollectAppendRules.newRecordValues(fields, "NAME", emptyList()) as CollectAppendRules.NewRecordResult.Ok
        assertEquals("F0001", first.nameValue)

        // 碰撞（忽略大小写）递增
        val collide = CollectAppendRules.newRecordValues(fields, "NAME", listOf("f0001")) as CollectAppendRules.NewRecordResult.Ok
        assertEquals("F0002", collide.nameValue)
    }

    // J-07 候选名按 UTF-8 字节 ≤ 列宽；F%04d 放不下退 F%d
    @Test
    fun `J-07 候选名按列宽收窄`() {
        val narrow = fields[0].copy(length = 3)
        assertEquals("F1", CollectAppendRules.formatName(1, 3))
        assertEquals("F12", CollectAppendRules.formatName(12, 3))
        assertNull(CollectAppendRules.formatName(123, 3))
        val c = CollectAppendRules.nextNameCandidate(emptyList(), narrow)
        assertEquals("F1", c)
    }

    // J-08 列宽全满 → FIELD_INVALID 拒绝（不截断、不猜）
    @Test
    fun `J-08 列宽全满拒绝`() {
        val tooNarrow = fields[0].copy(length = 1)
        val result = CollectAppendRules.newRecordValues(listOf(tooNarrow, fields[1]), "NAME", emptyList())
        assertTrue(result is CollectAppendRules.NewRecordResult.Invalid)
        val error = (result as CollectAppendRules.NewRecordResult.Invalid).error
        assertEquals(EditGeometryCode.FIELD_INVALID, error.code)
        assertTrue(error.message.contains("列宽"))
    }

    // J-09 名称字段解析：显式优先；NEW 系统字段兜底 NAME；IMPORTED 无显式 → null
    @Test
    fun `J-09 名称字段解析`() {
        assertEquals("NAME", CollectAppendRules.nameFieldOf(sidecar))
        val newSidecar = LayerSidecar(
            name = "新建层",
            geometryType = FeatureType.POINT,
            fields = LayerFieldRules.defaultFields(),
            origin = LayerSidecar.ORIGIN_NEW,
        )
        assertEquals("NAME", CollectAppendRules.nameFieldOf(newSidecar))
        val importedNoName = sidecar.copy(nameField = null)
        assertNull(CollectAppendRules.nameFieldOf(importedNoName))
        // 显式声明不存在于字段表 → null（由 checkWritable 拒）
        assertNull(CollectAppendRules.nameFieldOf(sidecar.copy(nameField = "NOPE")))
    }
}
